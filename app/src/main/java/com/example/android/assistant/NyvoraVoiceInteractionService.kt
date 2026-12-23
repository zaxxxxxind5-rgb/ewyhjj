package com.example.android.assistant

import android.app.role.RoleManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.service.voice.VoiceInteractionService
import android.service.voice.VoiceInteractionSession
import android.service.voice.VoiceInteractionSessionService
import android.speech.RecognitionListener
import android.speech.RecognitionService
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.view.Gravity
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.example.MainActivity
import com.example.domain.agent.AgentRuntimeHub

data class AssistantRoleStatus(
    val isDefaultAssistant: Boolean,
    val currentAssistantComponent: String?,
    val roleSupported: Boolean,
    val summary: String
)

object AssistantSystemHelper {
    fun evaluateDefaultAssistantStatus(context: Context): AssistantRoleStatus {
        val roleSupported = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
        var isRoleHeld = false
        if (roleSupported) {
            runCatching {
                val rm = context.getSystemService(RoleManager::class.java)
                if (rm != null && rm.isRoleAvailable(RoleManager.ROLE_ASSISTANT)) {
                    isRoleHeld = rm.isRoleHeld(RoleManager.ROLE_ASSISTANT)
                }
            }
        }
        val secureSetting = runCatching {
            Settings.Secure.getString(context.contentResolver, "assistant")
        }.getOrNull()
        val matchesSecure = !secureSetting.isNullOrBlank() &&
            ComponentName.unflattenFromString(secureSetting)?.packageName == context.packageName
        val active = isRoleHeld || matchesSecure
        val summary = if (active) {
            "NYVORA is set as Android's Default Digital Assistant. Power-button / gesture assist triggers NYVORA's compact overlay."
        } else {
            "NYVORA is not currently the Default Digital Assistant (current: ${secureSetting ?: "System / Unset"}). Open Default Assistant Settings to select NYVORA."
        }
        return AssistantRoleStatus(
            isDefaultAssistant = active,
            currentAssistantComponent = secureSetting,
            roleSupported = roleSupported,
            summary = summary
        )
    }

    fun buildDefaultAssistantSettingsIntent(): Intent {
        return Intent(Settings.ACTION_VOICE_INPUT_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    fun openDefaultAssistantSettings(context: Context): Boolean {
        val primary = buildDefaultAssistantSettingsIntent()
        val ok = runCatching { context.startActivity(primary); true }.getOrDefault(false)
        if (ok) return true
        val fallback = Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching { context.startActivity(fallback); true }.getOrDefault(false)
    }

    fun openCompactAssistantOverlay(context: Context): Boolean {
        val intent = Intent(context, NyvoraCompactAssistActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        return runCatching { context.startActivity(intent); true }.getOrDefault(false)
    }

    fun buildXiaomiPowerButtonGuide(): String = """
        Xiaomi 13 Lite (HyperOS / Android 15) Assistant Setup:
        1. Tap "Default Digital Assistant Settings" above and choose "NYVORA Assistant".
        2. Enable Power Button Assist in HyperOS: Settings -> Additional settings -> Gesture shortcuts -> Launch Google Assistant -> turn ON "Press and hold the Power button for 0.5s".
        3. Android routes Power-button assist ONLY to the user-selected Default Digital Assistant app. NYVORA never overrides the power button without your explicit Android settings selection.
    """.trimIndent()
}

class NyvoraVoiceInteractionService : VoiceInteractionService() {
    override fun onReady() {
        super.onReady()
    }
}

class NyvoraVoiceInteractionSessionService : VoiceInteractionSessionService() {
    override fun onNewSession(args: Bundle?): VoiceInteractionSession {
        return NyvoraVoiceInteractionSession(this)
    }
}

/**
 * System VoiceInteractionSession invoked when NYVORA is selected as Android's Default Digital Assistant
 * and triggered via Power-button hold or corner/assist gesture. Renders a bottom compact panel
 * keeping the underlying application visible, with outside-tap and Back dismissal.
 */
class NyvoraVoiceInteractionSession(context: Context) : VoiceInteractionSession(context) {

    override fun onCreateContentView(): View {
        val ctx = context
        val dp = ctx.resources.displayMetrics.density
        val container = FrameLayout(ctx).apply {
            setBackgroundColor(Color.parseColor("#55000000"))
            setOnClickListener { hide() }
        }

        val card = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                cornerRadius = 24 * dp
                setColor(Color.parseColor("#EA0C1628"))
                setStroke((1.5f * dp).toInt(), Color.parseColor("#5588CCFF"))
            }
            val p = (16 * dp).toInt()
            setPadding(p, p, p, p)
            setOnClickListener { /* Consume taps inside card so outside tap dismisses cleanly */ }
        }

        val title = TextView(ctx).apply {
            text = "ARMAN JARVIS • Compact Assistant"
            textSize = 15f
            setTextColor(Color.WHITE)
        }
        card.addView(title)

        val status = TextView(ctx).apply {
            val cur = AgentRuntimeHub.activeTask.value
            text = if (cur.isRunning) cur.statusMessage else "Ask a question, speak, or attach media without leaving your screen."
            textSize = 12.5f
            setTextColor(Color.parseColor("#BDD4F2"))
            setPadding(0, (4 * dp).toInt(), 0, (10 * dp).toInt())
        }
        card.addView(status)

        val input = EditText(ctx).apply {
            hint = "Ask Jarvis or run a multi-step task..."
            textSize = 14f
            setTextColor(Color.WHITE)
            setHintTextColor(Color.parseColor("#94A3B8"))
            imeOptions = EditorInfo.IME_ACTION_SEND
            setSingleLine(true)
            background = GradientDrawable().apply {
                cornerRadius = 12 * dp
                setColor(Color.parseColor("#22FFFFFF"))
            }
            val pad = (10 * dp).toInt()
            setPadding(pad, pad, pad, pad)
        }
        card.addView(input)

        val btnRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, (10 * dp).toInt(), 0, 0)
        }
        val runBtn = Button(ctx).apply {
            text = "Send"
            setOnClickListener {
                val cmd = input.text?.toString().orEmpty().trim()
                if (cmd.isNotEmpty()) {
                    AgentRuntimeHub.submitCommandFromOverlay(cmd)
                    hide()
                }
            }
        }
        val micBtn = Button(ctx).apply {
            text = "Mic"
            setOnClickListener {
                hide()
                ctx.startActivity(
                    Intent(ctx, MainActivity::class.java).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                        putExtra("action_request", "start_live_voice")
                    }
                )
            }
        }
        val attachBtn = Button(ctx).apply {
            text = "Attach"
            setOnClickListener {
                hide()
                ctx.startActivity(
                    Intent(ctx, MainActivity::class.java).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                        putExtra("action_request", "open_chat_attachments")
                    }
                )
            }
        }
        val expandBtn = Button(ctx).apply {
            text = "Expand"
            setOnClickListener {
                hide()
                ctx.startActivity(
                    Intent(ctx, MainActivity::class.java).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                    }
                )
            }
        }
        btnRow.addView(runBtn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        btnRow.addView(micBtn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        btnRow.addView(attachBtn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        btnRow.addView(expandBtn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        card.addView(btnRow)

        val cardParams = FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.WRAP_CONTENT,
            Gravity.BOTTOM
        ).apply {
            val m = (14 * dp).toInt()
            setMargins(m, m, m, (24 * dp).toInt())
        }
        container.addView(card, cardParams)
        return container
    }

    override fun onBackPressed() {
        hide()
    }
}

/**
 * Lightweight RecognitionService declaration required by Android/HyperOS so NYVORA appears
 * reliably in the system Default Digital Assistant picker.
 */
class NyvoraSpeechRecognitionService : RecognitionService() {
    private var delegate: SpeechRecognizer? = null

    override fun onStartListening(recognizerIntent: Intent?, listener: Callback?) {
        val ctx = applicationContext
        if (!SpeechRecognizer.isRecognitionAvailable(ctx)) {
            listener?.error(SpeechRecognizer.ERROR_CLIENT)
            return
        }
        val sr = delegate ?: SpeechRecognizer.createSpeechRecognizer(ctx).also { delegate = it }
        sr.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) { listener?.readyForSpeech(params) }
            override fun onBeginningOfSpeech() { listener?.beginningOfSpeech() }
            override fun onRmsChanged(rmsdB: Float) { listener?.rmsChanged(rmsdB) }
            override fun onBufferReceived(buffer: ByteArray?) { listener?.bufferReceived(buffer) }
            override fun onEndOfSpeech() { listener?.endOfSpeech() }
            override fun onError(error: Int) { listener?.error(error) }
            override fun onResults(results: Bundle?) { listener?.results(results) }
            override fun onPartialResults(partialResults: Bundle?) { listener?.partialResults(partialResults) }
            override fun onEvent(eventType: Int, params: Bundle?) {}
        })
        sr.startListening(recognizerIntent ?: Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH))
    }

    override fun onCancel(listener: Callback?) {
        delegate?.cancel()
    }

    override fun onStopListening(listener: Callback?) {
        delegate?.stopListening()
    }

    override fun onDestroy() {
        delegate?.destroy()
        delegate = null
        super.onDestroy()
    }
}
