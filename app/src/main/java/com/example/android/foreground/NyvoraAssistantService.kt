package com.example.android.foreground

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.domain.agent.AgentRuntimeHub
import com.example.domain.agent.NyvoraAgentContainer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/**
 * Persistent foreground service keeping NYVORA alive across app switching during voice
 * conversations and autonomous multi-step screen control.
 * - Uses FOREGROUND_SERVICE_TYPE_MICROPHONE only when mic is active and RECORD_AUDIO is granted.
 * - Uses FOREGROUND_SERVICE_TYPE_DATA_SYNC otherwise.
 * - Avoids repeatedly restarting itself if already running with the same foreground type.
 * - Implements Android 15 onTimeout() cleanly.
 */
class NyvoraAssistantService : Service() {

    companion object {
        private const val TAG = "NyvoraAssistantService"
        private const val CHANNEL_ID = "nyvora_background_assistant"
        private const val NOTIFICATION_ID = 4203

        const val ACTION_ENSURE_RUNNING = "com.example.action.ASSISTANT_ENSURE"
        const val ACTION_STOP_VOICE = "com.example.action.ASSISTANT_STOP_VOICE"
        const val ACTION_STOP_SPEAKING = "com.example.action.ASSISTANT_STOP_SPEAKING"
        const val ACTION_PAUSE_RESUME_SPEAKING = "com.example.action.ASSISTANT_PAUSE_RESUME_SPEAKING"
        const val ACTION_TOGGLE_MUTE = "com.example.action.ASSISTANT_TOGGLE_MUTE"
        const val ACTION_STOP_TASK = "com.example.action.ASSISTANT_STOP_TASK"
        const val ACTION_STOP_SERVICE = "com.example.action.ASSISTANT_STOP_SERVICE"
        const val EXTRA_WITH_MICROPHONE = "extra_with_microphone"

        @Volatile
        var isServiceRunning: Boolean = false
            private set

        @Volatile
        private var activeWithMicrophone: Boolean = false

        fun ensureStarted(context: Context, withMicrophone: Boolean) {
            val micGranted = ContextCompat.checkSelfPermission(
                context, Manifest.permission.RECORD_AUDIO
            ) == PackageManager.PERMISSION_GRANTED
            val effectiveMic = withMicrophone && micGranted

            // Do not repeatedly restart service if already active with matching or broader type
            if (isServiceRunning && (!effectiveMic || activeWithMicrophone)) {
                return
            }

            val intent = Intent(context, NyvoraAssistantService::class.java).apply {
                action = ACTION_ENSURE_RUNNING
                putExtra(EXTRA_WITH_MICROPHONE, effectiveMic)
            }
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(intent)
                } else {
                    context.startService(intent)
                }
            } catch (t: Throwable) {
                Log.w(TAG, "Unable to start foreground service from current context state: ${t.message}")
            }
        }

        fun stopIfIdle(context: Context) {
            if (!isServiceRunning) return
            val container = NyvoraAgentContainer.getInstance(context)
            val voice = container.voiceEngine.voiceState.value
            val task = AgentRuntimeHub.activeTask.value
            if (!task.isRunning &&
                !voice.isConnected &&
                !voice.isListening &&
                !voice.isMicrophoneRecording &&
                !voice.isAssistantSpeaking &&
                !voice.isSpeaking &&
                !voice.continuousConversationEnabled
            ) {
                runCatching {
                    context.startService(
                        Intent(context, NyvoraAssistantService::class.java).setAction(ACTION_STOP_SERVICE)
                    )
                }
            }
        }
    }

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var observerJob: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP_SERVICE -> {
                runCatching {
                    NyvoraAgentContainer.getInstance(applicationContext).voiceEngine.stopAllVoice()
                }
                AgentRuntimeHub.requestStopActiveTask()
                stopForegroundAndSelf()
                return START_NOT_STICKY
            }
            ACTION_TOGGLE_MUTE -> {
                runCatching {
                    NyvoraAgentContainer.getInstance(applicationContext).voiceEngine.toggleMute()
                }
                return START_STICKY
            }
            ACTION_STOP_VOICE -> {
                runCatching {
                    NyvoraAgentContainer.getInstance(applicationContext).voiceEngine.stopMicrophoneInputOnly()
                }
                stopIfIdle(applicationContext)
                return START_STICKY
            }
            ACTION_STOP_SPEAKING -> {
                runCatching {
                    NyvoraAgentContainer.getInstance(applicationContext).voiceEngine.stopSpeaking()
                }
                stopIfIdle(applicationContext)
                return START_STICKY
            }
            ACTION_PAUSE_RESUME_SPEAKING -> {
                runCatching {
                    NyvoraAgentContainer.getInstance(applicationContext).voiceEngine.togglePauseResumeSpeaking()
                }
                return START_STICKY
            }
            ACTION_STOP_TASK -> {
                AgentRuntimeHub.requestStopActiveTask()
                return START_STICKY
            }
            else -> {
                val wantMic = intent?.getBooleanExtra(EXTRA_WITH_MICROPHONE, false) ?: false
                val micGranted = ContextCompat.checkSelfPermission(
                    this, Manifest.permission.RECORD_AUDIO
                ) == PackageManager.PERMISSION_GRANTED
                val useMic = wantMic && micGranted

                createChannel()
                val ok = promoteToForeground(useMic, "NYVORA assistant active in background")
                if (!ok) {
                    stopSelf()
                    return START_NOT_STICKY
                }
                isServiceRunning = true
                activeWithMicrophone = useMic
                startObservingState()
                return START_STICKY
            }
        }
    }

    private fun promoteToForeground(useMic: Boolean, statusText: String): Boolean {
        val notif = buildNotification(statusText)
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                var fgsType = ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
                if (useMic && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    fgsType = fgsType or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
                }
                ServiceCompat.startForeground(this, NOTIFICATION_ID, notif, fgsType)
            } else {
                startForeground(NOTIFICATION_ID, notif)
            }
            true
        } catch (se: SecurityException) {
            // Fallback to dataSync if Android 14+ blocks microphone FGS upgrade from background
            Log.w(TAG, "Microphone FGS upgrade blocked by OS state; falling back to dataSync: ${se.message}")
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    ServiceCompat.startForeground(
                        this,
                        NOTIFICATION_ID,
                        notif,
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
                    )
                } else {
                    startForeground(NOTIFICATION_ID, notif)
                }
                activeWithMicrophone = false
                true
            } catch (t: Throwable) {
                Log.e(TAG, "Failed to start dataSync foreground service", t)
                false
            }
        } catch (t: Throwable) {
            Log.e(TAG, "Foreground promotion failed", t)
            false
        }
    }

    private fun startObservingState() {
        if (observerJob?.isActive == true) return
        val container = NyvoraAgentContainer.getInstance(applicationContext)
        observerJob = serviceScope.launch {
            combine(
                AgentRuntimeHub.activeTask,
                container.voiceEngine.voiceState
            ) { task, voice ->
                task to voice
            }.collectLatest { (task, voice) ->
                val statusLabel = buildString {
                    append("Mic: ${voice.micStatusLabel} • ")
                    append(
                        when {
                            task.isRunning -> "Step ${task.currentStep}/${task.maxSteps}: ${task.statusMessage}"
                            voice.isAssistantSpeaking && voice.isMicrophoneMuted -> "Speaking (${voice.activeVoiceId}) • Mic Muted"
                            voice.isAssistantSpeaking -> "Speaking (${voice.activeVoiceId})"
                            voice.isMicrophoneMuted -> "Audio capture muted"
                            voice.isMicrophoneRecording || voice.isListening -> "Listening (${voice.activeVoiceId})"
                            voice.isConnected || voice.continuousConversationEnabled -> voice.statusNote
                            else -> "Standby — ready across apps"
                        }
                    )
                }
                val nm = getSystemService(NotificationManager::class.java)
                nm?.notify(
                    NOTIFICATION_ID,
                    buildNotification(
                        statusText = statusLabel,
                        isMuted = voice.isMicrophoneMuted,
                        isMicActive = voice.isMicrophoneRecording || voice.isListening || voice.isConnected,
                        isAssistantSpeaking = voice.isAssistantSpeaking,
                        isTtsPaused = voice.isTtsPaused
                    )
                )
            }
        }
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        Log.w(TAG, "Android 15 foreground service timeout reached (fgsType=$fgsType); stopping cleanly")
        stopForegroundAndSelf()
    }

    private fun stopForegroundAndSelf() {
        isServiceRunning = false
        activeWithMicrophone = false
        observerJob?.cancel()
        observerJob = null
        runCatching { ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE) }
        runCatching { stopSelf() }
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NotificationManager::class.java)
            nm?.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    getString(R.string.notification_channel_agent_name),
                    NotificationManager.IMPORTANCE_LOW
                ).apply {
                    description = getString(R.string.notification_channel_agent_desc)
                }
            )
        }
    }

    private fun buildNotification(
        statusText: String,
        isMuted: Boolean = false,
        isMicActive: Boolean = false,
        isAssistantSpeaking: Boolean = false,
        isTtsPaused: Boolean = false
    ): Notification {
        val openIntent = PendingIntent.getActivity(
            this, 20,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val muteIntent = PendingIntent.getService(
            this, 24,
            Intent(this, NyvoraAssistantService::class.java).setAction(ACTION_TOGGLE_MUTE),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val stopVoiceIntent = PendingIntent.getService(
            this, 21,
            Intent(this, NyvoraAssistantService::class.java).setAction(ACTION_STOP_VOICE),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val stopSpeakingIntent = PendingIntent.getService(
            this, 25,
            Intent(this, NyvoraAssistantService::class.java).setAction(ACTION_STOP_SPEAKING),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val pauseResumeSpeakingIntent = PendingIntent.getService(
            this, 26,
            Intent(this, NyvoraAssistantService::class.java).setAction(ACTION_PAUSE_RESUME_SPEAKING),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val stopServiceIntent = PendingIntent.getService(
            this, 23,
            Intent(this, NyvoraAssistantService::class.java).setAction(ACTION_STOP_SERVICE),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val title = when {
            isTtsPaused && isMuted -> "NYVORA • TTS Paused (Mic Muted)"
            isTtsPaused -> "NYVORA • TTS Paused"
            isAssistantSpeaking && isMuted -> "NYVORA • Speaking (Mic Muted)"
            isAssistantSpeaking -> "NYVORA • Speaking"
            isMicActive && !isMuted -> "NYVORA Assistant • Mic Active"
            isMuted -> "NYVORA Assistant • Mic Muted"
            else -> "NYVORA Active Assistant"
        }

        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher_round)
            .setContentTitle(title)
            .setContentText(statusText)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openIntent)
            .addAction(0, if (isMuted) "Unmute Mic" else "Mute Mic", muteIntent)
            .addAction(
                0,
                when {
                    isTtsPaused -> "Resume TTS"
                    isAssistantSpeaking -> "Pause TTS"
                    else -> "Stop Mic"
                },
                if (isAssistantSpeaking || isTtsPaused) pauseResumeSpeakingIntent else stopVoiceIntent
            )
            .addAction(
                0,
                if (isAssistantSpeaking || isTtsPaused) "Stop TTS" else "Stop Assistant",
                if (isAssistantSpeaking || isTtsPaused) stopSpeakingIntent else stopServiceIntent
            )

        return builder.build()
    }

    override fun onDestroy() {
        isServiceRunning = false
        activeWithMicrophone = false
        serviceScope.cancel()
        super.onDestroy()
    }
}
