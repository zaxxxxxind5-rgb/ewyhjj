package com.example.android.overlay

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.Outline
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.text.TextUtils
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewOutlineProvider
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.android.accessibility.AccessibilityBridge
import com.example.android.projection.ScreenCaptureCoordinator
import com.example.android.projection.ScreenCaptureService
import com.example.domain.agent.AgentRuntimeHub
import com.example.domain.agent.NyvoraAgentContainer
import com.example.voice.VoiceSessionState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import com.example.android.foreground.NyvoraAssistantService
import kotlin.math.abs

/**
 * Gemini-Live-inspired compact floating overlay assistant for NYVORA / ARMAN JARVIS.
 * - Small movable circular bubble with live Mic / Speaking / Screen-Sharing ring & dot.
 * - Snaps gently to left or right screen edges on release and stays clamped inside screen bounds.
 * - Expandable non-blocking panel (`FLAG_NOT_TOUCH_MODAL`) with Voice, Mute/Unmute,
 *   Screen Share toggle/trigger, "Ask Screen", quick text input, Minimize, and Close.
 * - Automatically collapses panel when a sensitive screen (password/PIN/banking) is detected.
 */
class FloatingAssistantService : Service() {
    companion object {
        private const val CHANNEL_ID = "nyvora_agent_foreground"
        private const val NOTIFICATION_ID = 4201
        const val ACTION_START = "com.example.action.BUBBLE_START"
        const val ACTION_STOP = "com.example.action.BUBBLE_STOP"
        const val ACTION_STOP_TASK = "com.example.action.BUBBLE_STOP_TASK"
    }

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var windowManager: WindowManager
    private lateinit var container: NyvoraAgentContainer

    private var bubbleView: FrameLayout? = null
    private var bubbleStatusDot: View? = null
    private var panelView: View? = null
    private var bubbleParams: WindowManager.LayoutParams? = null
    private var isExpanded = false

    private var panelStatusText: TextView? = null
    private var panelBadgesText: TextView? = null
    private var panelVoiceBtn: Button? = null
    private var panelMuteBtn: Button? = null
    private var panelPauseResumeTtsBtn: Button? = null
    private var panelStopTtsBtn: Button? = null
    private var panelShareBtn: Button? = null
    private var panelStopBtn: Button? = null
    private var observerJob: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        container = NyvoraAgentContainer.getInstance(applicationContext)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                removeOverlays()
                AgentRuntimeHub.setOverlayRunning(false)
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_STOP_TASK -> {
                AgentRuntimeHub.requestStopActiveTask()
                return START_STICKY
            }
            else -> {
                if (!Settings.canDrawOverlays(this)) {
                    AgentRuntimeHub.setOverlayRunning(false)
                    stopSelf()
                    return START_NOT_STICKY
                }
                createNotificationChannel()
                val notif = buildNotification("Floating assistant ready")
                val started = try {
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
                    true
                } catch (t: Throwable) {
                    // Android 14/15/HyperOS may block FGS starts from restricted background states
                    android.util.Log.w("FloatingAssistantSvc", "Unable to start foreground bubble service: ${t.message}")
                    false
                }
                if (!started) {
                    AgentRuntimeHub.setOverlayRunning(false)
                    stopSelf()
                    return START_NOT_STICKY
                }
                attachBubbleIfNeeded()
                AgentRuntimeHub.setOverlayRunning(true)
                observeAgentState()
            }
        }
        return START_STICKY
    }

    private fun observeAgentState() {
        observerJob?.cancel()
        observerJob = serviceScope.launch {
            combine(
                AgentRuntimeHub.activeTask,
                container.voiceEngine.voiceState,
                ScreenCaptureCoordinator.state,
                AccessibilityBridge.latestObservation
            ) { task, voice, capture, obs ->
                OverlaySnapshot(task, voice, capture, obs.isSensitivePaused)
            }.collectLatest { snap ->
                if (snap.isSensitiveScreen && isExpanded) {
                    removePanelOnly()
                }

                updateBubbleAppearance(snap.voice, snap.capture.isActive && !snap.capture.isPaused)

                val taskText = when {
                    snap.task.isRunning -> "Step ${snap.task.currentStep}/${snap.task.maxSteps}: ${snap.task.statusMessage}"
                    snap.voice.isListening && snap.voice.inputTranscript.isNotBlank() ->
                        "You: ${snap.voice.inputTranscript}"
                    snap.voice.isSpeaking && snap.voice.outputTranscript.isNotBlank() ->
                        "NYVORA: ${snap.voice.outputTranscript}"
                    else -> snap.task.statusMessage
                }

                panelStatusText?.text = taskText
                panelBadgesText?.text = buildString {
                    append("Mic: ${snap.voice.micStatusLabel}")
                    append("  •  ")
                    append(
                        when {
                            snap.capture.isActive && !snap.capture.isPaused -> "Screen: Sharing"
                            snap.capture.isActive && snap.capture.isPaused -> "Screen: Paused"
                            else -> "Screen: Off"
                        }
                    )
                }

                val isVoiceActive = snap.voice.isConnected ||
                    snap.voice.isMicrophoneRecording ||
                    snap.voice.continuousConversationEnabled
                panelVoiceBtn?.text = if (isVoiceActive) "Stop Mic" else "Voice"
                panelMuteBtn?.text = if (snap.voice.isMicrophoneMuted) "Unmute" else "Mute"
                val hasTts = snap.voice.isAssistantSpeaking || snap.voice.isTtsPaused
                panelPauseResumeTtsBtn?.apply {
                    visibility = if (hasTts) View.VISIBLE else View.GONE
                    text = if (snap.voice.isTtsPaused) "Resume TTS" else "Pause TTS"
                }
                panelStopTtsBtn?.visibility = if (hasTts) View.VISIBLE else View.GONE
                panelShareBtn?.text = if (snap.capture.isActive) "Stop Share" else "Share Screen"
                panelStopBtn?.visibility = if (snap.task.isRunning) View.VISIBLE else View.GONE

                val nm = getSystemService(NotificationManager::class.java)
                nm?.notify(NOTIFICATION_ID, buildNotification(taskText))
            }
        }
    }

    private data class OverlaySnapshot(
        val task: com.example.domain.models.ActiveTaskState,
        val voice: VoiceSessionState,
        val capture: com.example.android.projection.ScreenCaptureState,
        val isSensitiveScreen: Boolean
    )

    private fun updateBubbleAppearance(voice: VoiceSessionState, isSharingActive: Boolean) {
        val dp = resources.displayMetrics.density
        val ringColor = when {
            voice.isMuted -> Color.parseColor("#F59E0B")
            voice.isListening -> Color.parseColor("#10B981")
            voice.isSpeaking -> Color.parseColor("#0EA5E9")
            isSharingActive -> Color.parseColor("#EF4444")
            else -> Color.parseColor("#1A6FEF")
        }
        (bubbleView?.background as? GradientDrawable)?.setStroke((3 * dp).toInt(), ringColor)

        val dot = bubbleStatusDot ?: return
        val showDot = voice.isListening || voice.isSpeaking || voice.isMuted || isSharingActive
        dot.visibility = if (showDot) View.VISIBLE else View.GONE
        if (showDot) {
            (dot.background as? GradientDrawable)?.setColor(ringColor)
        }
    }

    private fun attachBubbleIfNeeded() {
        if (bubbleView != null) return
        val dm = resources.displayMetrics
        val dp = dm.density
        val sizePx = (56 * dp).toInt()

        val rootFrame = FrameLayout(this).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor("#FFFFFF"))
                setStroke((3 * dp).toInt(), Color.parseColor("#1A6FEF"))
            }
            elevation = 10 * dp
            val p = (3 * dp).toInt()
            setPadding(p, p, p, p)
        }

        val avatar = ImageView(this).apply {
            setImageResource(R.drawable.img_nyvora_avatar)
            scaleType = ImageView.ScaleType.CENTER_CROP
            clipToOutline = true
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) {
                    outline.setOval(0, 0, view.width, view.height)
                }
            }
            contentDescription = "NYVORA floating assistant bubble"
        }
        rootFrame.addView(
            avatar,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )

        val dotSize = (13 * dp).toInt()
        val statusDot = View(this).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor("#10B981"))
                setStroke((2 * dp).toInt(), Color.WHITE)
            }
            visibility = View.GONE
        }
        rootFrame.addView(
            statusDot,
            FrameLayout.LayoutParams(dotSize, dotSize, Gravity.BOTTOM or Gravity.END)
        )
        bubbleStatusDot = statusDot

        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        val marginPx = (12 * dp).toInt()
        val params = WindowManager.LayoutParams(
            sizePx,
            sizePx,
            type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = dm.widthPixels - sizePx - marginPx
            y = (220 * dp).toInt()
        }
        bubbleParams = params

        var initialX = 0
        var initialY = 0
        var initialTouchX = 0f
        var initialTouchY = 0f
        var moved = false

        rootFrame.setOnTouchListener { _, event ->
            val maxX = (resources.displayMetrics.widthPixels - sizePx - marginPx).coerceAtLeast(marginPx)
            val maxY = (resources.displayMetrics.heightPixels - sizePx - (48 * dp).toInt()).coerceAtLeast((32 * dp).toInt())
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    initialX = params.x
                    initialY = params.y
                    initialTouchX = event.rawX
                    initialTouchY = event.rawY
                    moved = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - initialTouchX).toInt()
                    val dy = (event.rawY - initialTouchY).toInt()
                    if (abs(dx) > 6 || abs(dy) > 6) moved = true
                    params.x = (initialX + dx).coerceIn(0, resources.displayMetrics.widthPixels - sizePx)
                    params.y = (initialY + dy).coerceIn((24 * dp).toInt(), maxY)
                    runCatching { windowManager.updateViewLayout(rootFrame, params) }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!moved) {
                        togglePanel()
                    } else {
                        // Snap horizontally to nearest screen edge so bubble never covers center app controls
                        val centerX = params.x + sizePx / 2
                        params.x = if (centerX < resources.displayMetrics.widthPixels / 2) marginPx else maxX
                        runCatching { windowManager.updateViewLayout(rootFrame, params) }
                    }
                    true
                }
                else -> false
            }
        }

        bubbleView = rootFrame
        runCatching { windowManager.addView(rootFrame, params) }
    }

    private fun togglePanel() {
        if (isExpanded) {
            removePanelOnly()
        } else {
            showPanel()
        }
    }

    private fun handleVoiceToggleFromOverlay() {
        val voiceState = container.voiceEngine.voiceState.value
        val active = voiceState.isConnected || voiceState.isMicrophoneRecording || voiceState.continuousConversationEnabled
        if (active) {
            container.voiceEngine.stopMicrophoneInputOnly()
            return
        }
        val micGranted = ContextCompat.checkSelfPermission(
            this, Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        if (!micGranted) {
            removePanelOnly()
            startActivity(
                Intent(this, MainActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                    putExtra("navigate_to", "live_voice")
                }
            )
            return
        }

        NyvoraAssistantService.ensureStarted(this, withMicrophone = true)
        serviceScope.launch {
            val preferred = runCatching { container.prefsRepo.settingsFlow.first().preferredLanguage }
                .getOrDefault("auto")
            val bcp47 = when (preferred) {
                "ur", "ur-Latn" -> "ur-PK"
                "hi" -> "hi-IN"
                else -> "en-US"
            }
            container.voiceEngine.startContinuousConversation(bcp47) { recognized ->
                AgentRuntimeHub.submitCommandFromOverlay(recognized)
            }
        }
    }

    private fun handleScreenShareFromOverlay() {
        val capture = ScreenCaptureCoordinator.state.value
        if (capture.isActive) {
            runCatching {
                startService(Intent(this, ScreenCaptureService::class.java).setAction(ScreenCaptureService.ACTION_STOP))
            }
        } else {
            removePanelOnly()
            startActivity(
                Intent(this, MainActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                    putExtra("action_request", "start_screen_share")
                }
            )
        }
    }

    private fun showPanel() {
        if (panelView != null) return
        val dp = resources.displayMetrics.density
        val cardWidth = (316 * dp).toInt()

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(Color.parseColor("#6E1B3154"), Color.parseColor("#5C0B1629"))
            ).apply {
                cornerRadius = 24 * dp
                setStroke((1.5f * dp).toInt(), Color.parseColor("#99FFFFFF"))
            }
            elevation = 16 * dp
            val p = (14 * dp).toInt()
            setPadding(p, p, p, p)
        }

        fun styleGlassButton(btn: Button, accent: Boolean = false) {
            btn.setTextColor(Color.parseColor("#F8FAFC"))
            btn.background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(
                    Color.parseColor(if (accent) "#8C2563EB" else "#48FFFFFF"),
                    Color.parseColor(if (accent) "#661D4ED8" else "#221E293B")
                )
            ).apply {
                cornerRadius = 16 * dp
                setStroke((1f * dp).toInt(), Color.parseColor("#99FFFFFF"))
            }
            val hp = (8 * dp).toInt()
            val vp = (6 * dp).toInt()
            btn.setPadding(hp, vp, hp, vp)
            btn.isAllCaps = false
        }

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val title = TextView(this).apply {
            text = "ARMAN JARVIS • NYVORA"
            textSize = 15f
            setTextColor(Color.parseColor("#FFFFFF"))
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val minimizeBtn = Button(this).apply {
            text = "Hide"
            textSize = 11f
            styleGlassButton(this)
            setOnClickListener { removePanelOnly() }
        }
        header.addView(title)
        header.addView(minimizeBtn)
        root.addView(header)

        val voiceSnap = container.voiceEngine.voiceState.value
        val captureSnap = ScreenCaptureCoordinator.state.value
        val badgesView = TextView(this).apply {
            text = "Mic: ${voiceSnap.micStatusLabel}  •  ${if (captureSnap.isActive) "Screen: Sharing" else "Screen: Off"}"
            textSize = 11.5f
            setTextColor(Color.parseColor("#93C5FD"))
            setPadding(0, (4 * dp).toInt(), 0, (4 * dp).toInt())
        }
        panelBadgesText = badgesView
        root.addView(badgesView)

        val statusView = TextView(this).apply {
            val st = AgentRuntimeHub.activeTask.value
            text = if (st.isRunning) "Step ${st.currentStep}/${st.maxSteps}: ${st.statusMessage}" else st.statusMessage
            textSize = 13f
            setTextColor(Color.parseColor("#E2E8F0"))
            maxLines = 3
            ellipsize = TextUtils.TruncateAt.END
            setPadding(0, (2 * dp).toInt(), 0, (8 * dp).toInt())
        }
        panelStatusText = statusView
        root.addView(statusView)

        val input = EditText(this).apply {
            hint = "Command (Urdu / English)..."
            textSize = 14f
            setTextColor(Color.parseColor("#FFFFFF"))
            setHintTextColor(Color.parseColor("#CBD5E1"))
            imeOptions = EditorInfo.IME_ACTION_SEND
            setSingleLine(true)
            background = GradientDrawable().apply {
                cornerRadius = 14 * dp
                setColor(Color.parseColor("#3D081222"))
                setStroke((1f * dp).toInt(), Color.parseColor("#80FFFFFF"))
            }
            val p = (10 * dp).toInt()
            setPadding(p, p, p, p)
        }
        root.addView(input)

        val row1 = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, (8 * dp).toInt(), 0, 0)
        }

        val sendBtn = Button(this).apply {
            text = "Run"
            textSize = 12f
            styleGlassButton(this, accent = true)
            setOnClickListener {
                val cmd = input.text?.toString().orEmpty().trim()
                if (cmd.isNotEmpty()) {
                    AgentRuntimeHub.submitCommandFromOverlay(cmd)
                    input.setText("")
                }
            }
        }
        val voiceBtn = Button(this).apply {
            val active = voiceSnap.isConnected || voiceSnap.isMicrophoneRecording || voiceSnap.continuousConversationEnabled
            text = if (active) "Stop Mic" else "Voice"
            textSize = 12f
            styleGlassButton(this)
            setOnClickListener { handleVoiceToggleFromOverlay() }
        }
        panelVoiceBtn = voiceBtn

        val muteBtn = Button(this).apply {
            text = if (voiceSnap.isMicrophoneMuted) "Unmute" else "Mute"
            textSize = 12f
            styleGlassButton(this)
            setOnClickListener { container.voiceEngine.toggleMute() }
        }
        panelMuteBtn = muteBtn

        val pauseResumeTtsBtn = Button(this).apply {
            text = if (voiceSnap.isTtsPaused) "Resume TTS" else "Pause TTS"
            textSize = 11f
            styleGlassButton(this)
            visibility = if (voiceSnap.isAssistantSpeaking || voiceSnap.isTtsPaused) View.VISIBLE else View.GONE
            setOnClickListener { container.voiceEngine.togglePauseResumeSpeaking() }
        }
        panelPauseResumeTtsBtn = pauseResumeTtsBtn

        val stopTtsBtn = Button(this).apply {
            text = "Stop TTS"
            textSize = 11f
            styleGlassButton(this)
            visibility = if (voiceSnap.isAssistantSpeaking || voiceSnap.isTtsPaused) View.VISIBLE else View.GONE
            setOnClickListener { container.voiceEngine.stopSpeaking() }
        }
        panelStopTtsBtn = stopTtsBtn

        row1.addView(sendBtn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        row1.addView(voiceBtn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        row1.addView(muteBtn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        row1.addView(pauseResumeTtsBtn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        row1.addView(stopTtsBtn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        root.addView(row1)

        val row2 = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, (4 * dp).toInt(), 0, 0)
        }

        val shareBtn = Button(this).apply {
            text = if (captureSnap.isActive) "Stop Share" else "Share Screen"
            textSize = 11f
            styleGlassButton(this)
            setOnClickListener { handleScreenShareFromOverlay() }
        }
        panelShareBtn = shareBtn

        val askScreenBtn = Button(this).apply {
            text = "Ask Screen"
            textSize = 11f
            styleGlassButton(this)
            setOnClickListener {
                AgentRuntimeHub.submitCommandFromOverlay("What is on my screen right now?")
            }
        }
        val openChatBtn = Button(this).apply {
            text = "Chat"
            textSize = 11f
            styleGlassButton(this)
            setOnClickListener {
                removePanelOnly()
                startActivity(
                    Intent(this@FloatingAssistantService, MainActivity::class.java).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                        putExtra("navigate_to", "chat")
                    }
                )
            }
        }
        val openBtn = Button(this).apply {
            text = "Open Jarvis"
            textSize = 11f
            styleGlassButton(this)
            setOnClickListener {
                removePanelOnly()
                startActivity(
                    Intent(this@FloatingAssistantService, MainActivity::class.java).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                    }
                )
            }
        }
        row2.addView(shareBtn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        row2.addView(askScreenBtn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        row2.addView(openChatBtn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 0.8f))
        row2.addView(openBtn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        root.addView(row2)

        val actionsRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, (4 * dp).toInt(), 0, 0)
        }
        val stopTaskBtn = Button(this).apply {
            text = "Stop Task"
            textSize = 11f
            styleGlassButton(this)
            visibility = if (AgentRuntimeHub.activeTask.value.isRunning) View.VISIBLE else View.GONE
            setOnClickListener { AgentRuntimeHub.requestStopActiveTask() }
        }
        panelStopBtn = stopTaskBtn

        val dismissBtn = Button(this).apply {
            text = "Close Bubble"
            textSize = 11f
            styleGlassButton(this)
            setOnClickListener {
                removeOverlays()
                AgentRuntimeHub.setOverlayRunning(false)
                stopSelf()
            }
        }
        actionsRow.addView(stopTaskBtn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        actionsRow.addView(dismissBtn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        root.addView(actionsRow)

        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        val params = WindowManager.LayoutParams(
            cardWidth,
            WindowManager.LayoutParams.WRAP_CONTENT,
            type,
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.CENTER_HORIZONTAL or Gravity.TOP
            y = (110 * dp).toInt()
        }

        panelView = root
        isExpanded = true
        runCatching { windowManager.addView(root, params) }
    }

    private fun removePanelOnly() {
        panelView?.let { runCatching { windowManager.removeView(it) } }
        panelView = null
        panelStatusText = null
        panelBadgesText = null
        panelVoiceBtn = null
        panelMuteBtn = null
        panelPauseResumeTtsBtn = null
        panelStopTtsBtn = null
        panelShareBtn = null
        panelStopBtn = null
        isExpanded = false
    }

    private fun removeOverlays() {
        removePanelOnly()
        bubbleView?.let { runCatching { windowManager.removeView(it) } }
        bubbleView = null
        bubbleStatusDot = null
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(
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

    private fun buildNotification(statusText: String): Notification {
        val openIntent = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE
        )
        val stopBubbleIntent = PendingIntent.getService(
            this, 10,
            Intent(this, FloatingAssistantService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val stopTaskIntent = PendingIntent.getService(
            this, 11,
            Intent(this, FloatingAssistantService::class.java).setAction(ACTION_STOP_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher_round)
            .setContentTitle("NYVORA Assistant")
            .setContentText(statusText)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openIntent)
            .addAction(0, "Stop Task", stopTaskIntent)
            .addAction(0, "Close Bubble", stopBubbleIntent)
            .build()
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        removeOverlays()
        AgentRuntimeHub.setOverlayRunning(false)
        runCatching { ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE) }
        stopSelf()
    }

    override fun onDestroy() {
        removeOverlays()
        AgentRuntimeHub.setOverlayRunning(false)
        serviceScope.cancel()
        super.onDestroy()
    }
}
