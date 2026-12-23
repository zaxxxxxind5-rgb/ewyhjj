package com.example.voice

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.audiofx.Visualizer
import android.os.Build
import android.os.Bundle
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice as AndroidTtsVoice
import android.util.Log
import androidx.core.content.ContextCompat
import com.example.android.foreground.NyvoraAssistantService
import com.example.core.common.FemaleVoiceCatalog
import com.example.core.database.ApiUsageDao
import com.example.core.database.ApiUsageRecordEntity
import com.example.voice.cloning.CustomVoiceRepository
import com.example.voice.cloning.SynthesizedVoiceAudio
import com.google.firebase.Firebase
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.AudioTranscriptionConfig
import com.google.firebase.ai.type.FunctionCallPart
import com.google.firebase.ai.type.FunctionDeclaration
import com.google.firebase.ai.type.FunctionResponsePart
import com.google.firebase.ai.type.GenerativeBackend
import com.google.firebase.ai.type.LiveSession
import com.google.firebase.ai.type.PublicPreviewAPI
import com.google.firebase.ai.type.ResponseModality
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.SessionResumptionConfig
import com.google.firebase.ai.type.SpeechConfig
import com.google.firebase.ai.type.Tool
import com.google.firebase.ai.type.Transcription
import com.google.firebase.ai.type.Voice
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.liveGenerationConfig
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import java.util.Collections
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

enum class VoiceTransportMode {
    IDLE,
    GEMINI_LIVE,
    FALLBACK_SPEECH_TTS
}

data class VoiceSessionState(
    val isConnected: Boolean = false,
    val isListening: Boolean = false,
    val isSpeaking: Boolean = false,
    val isMuted: Boolean = false,
    val isMicrophoneMuted: Boolean = isMuted,
    val isMicrophoneRecording: Boolean = isListening,
    val isAssistantSpeaking: Boolean = isSpeaking,
    val isTtsPlaying: Boolean = false,
    val isTtsPaused: Boolean = false,
    val isAvatarAnimating: Boolean = false,
    val continuousConversationEnabled: Boolean = false,
    val micStatusLabel: String = "Standby",
    val transportMode: VoiceTransportMode = VoiceTransportMode.IDLE,
    val activeVoiceId: String = FemaleVoiceCatalog.DEFAULT_VOICE_ID,
    val activeSpokenMessageId: Long? = null,
    val lastSttLatencyMs: Long? = null,
    val lastFirstAudioMs: Long? = null,
    val inputTranscript: String = "",
    val outputTranscript: String = "",
    val statusNote: String = "Voice standby",
    val lastError: String? = null
)

interface TtsListenerCallbacks {
    fun onStart(utteranceId: String?)
    fun onDone(utteranceId: String?)
    fun onError(utteranceId: String?)
}

interface TtsPlaybackBackend {
    val isReady: Boolean
    val activeVoiceName: String?
    val supportsFileSynthesis: Boolean
        get() = false
    fun configure(rate: Float, pitch: Float, locale: Locale): Boolean
    fun speak(chunk: String, queueMode: Int, utteranceId: String): Int
    fun playSilence(durationMs: Long, queueMode: Int, utteranceId: String)
    suspend fun synthesizeToWavFile(chunk: String, outputFile: File, utteranceId: String): Boolean = false
    fun stop()
    fun shutdown()
}

private class AndroidTtsPlaybackBackend(
    context: Context,
    private val voicePicker: (TextToSpeech) -> AndroidTtsVoice?,
    private val callbacks: TtsListenerCallbacks
) : TtsPlaybackBackend {
    private var tts: TextToSpeech? = null
    @Volatile
    override var isReady: Boolean = false
        private set
    private var verifiedVoice: AndroidTtsVoice? = null
    private val synthesisWaiters = ConcurrentHashMap<String, CompletableDeferred<Boolean>>()

    override val activeVoiceName: String?
        get() = verifiedVoice?.name

    override val supportsFileSynthesis: Boolean
        get() = true

    init {
        try {
            tts = TextToSpeech(context.applicationContext) { status ->
                if (status == TextToSpeech.SUCCESS) {
                    val engine = tts ?: return@TextToSpeech
                    verifiedVoice = voicePicker(engine)
                    verifiedVoice?.let { engine.voice = it }
                    isReady = true
                    engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                        override fun onStart(utteranceId: String?) {
                            if (utteranceId != null && synthesisWaiters.containsKey(utteranceId)) return
                            callbacks.onStart(utteranceId)
                        }

                        override fun onDone(utteranceId: String?) {
                            if (utteranceId != null && synthesisWaiters.remove(utteranceId)?.complete(true) == true) return
                            callbacks.onDone(utteranceId)
                        }

                        @Deprecated("Deprecated in API 21")
                        override fun onError(utteranceId: String?) {
                            if (utteranceId != null && synthesisWaiters.remove(utteranceId)?.complete(false) == true) return
                            callbacks.onError(utteranceId)
                        }

                        override fun onError(utteranceId: String?, errorCode: Int) {
                            if (utteranceId != null && synthesisWaiters.remove(utteranceId)?.complete(false) == true) return
                            callbacks.onError(utteranceId)
                        }
                    })
                }
            }
        } catch (e: Exception) {
            Log.w("NyvoraVoiceEngine", "TextToSpeech unavailable in current runtime", e)
        }
    }

    override fun configure(rate: Float, pitch: Float, locale: Locale): Boolean {
        val engine = tts ?: return false
        if (!isReady) return false
        verifiedVoice?.let { engine.voice = it } ?: run {
            val candidate = voicePicker(engine)
            if (candidate != null) {
                verifiedVoice = candidate
                engine.voice = candidate
            }
        }
        runCatching { engine.language = locale }
        engine.setSpeechRate(rate)
        engine.setPitch(pitch)
        return true
    }

    override fun speak(chunk: String, queueMode: Int, utteranceId: String): Int {
        return tts?.speak(chunk, queueMode, null, utteranceId) ?: TextToSpeech.ERROR
    }

    override fun playSilence(durationMs: Long, queueMode: Int, utteranceId: String) {
        tts?.playSilentUtterance(durationMs, queueMode, utteranceId)
    }

    override suspend fun synthesizeToWavFile(chunk: String, outputFile: File, utteranceId: String): Boolean {
        val engine = tts ?: return false
        if (!isReady) return false
        val waiter = CompletableDeferred<Boolean>()
        synthesisWaiters[utteranceId] = waiter
        return try {
            outputFile.parentFile?.mkdirs()
            val result = engine.synthesizeToFile(chunk, Bundle(), outputFile, utteranceId)
            if (result != TextToSpeech.SUCCESS) {
                synthesisWaiters.remove(utteranceId)
                false
            } else {
                val ok = withTimeoutOrNull(12_000L) { waiter.await() } ?: false
                ok && outputFile.exists() && outputFile.length() > 44L
            }
        } catch (_: Exception) {
            synthesisWaiters.remove(utteranceId)
            false
        }
    }

    override fun stop() {
        synthesisWaiters.values.forEach { it.complete(false) }
        synthesisWaiters.clear()
        runCatching { tts?.stop() }
    }

    override fun shutdown() {
        synthesisWaiters.values.forEach { it.complete(false) }
        synthesisWaiters.clear()
        runCatching { tts?.shutdown() }
        tts = null
        isReady = false
    }
}

/**
 * Manages NYVORA's female-only voice session with strict independence between
 * microphone capture state (`isMicrophoneMuted`, `isMicrophoneRecording`) and
 * assistant TTS output state (`isAssistantSpeaking`, `isTtsPaused`, `isAvatarAnimating`).
 */
@OptIn(PublicPreviewAPI::class)
class NyvoraVoiceEngine(
    private val context: Context,
    private val apiUsageDao: ApiUsageDao,
    val lipSyncController: LipSyncController,
    private val customTtsBackendFactory: ((TtsListenerCallbacks) -> TtsPlaybackBackend)? = null
) {
    companion object {
        private const val TAG = "NyvoraVoiceEngine"
        private const val GEMINI_LIVE_MODEL = "gemini-2.5-flash-native-audio-preview-12-2025"
        private const val DUPLICATE_SPEECH_WINDOW_MS = 2600L
        private const val MAX_CONSECUTIVE_SILENCE_RETRIES = 3
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager

    private val _voiceState = MutableStateFlow(VoiceSessionState())
    val voiceState: StateFlow<VoiceSessionState> = _voiceState.asStateFlow()

    private var liveSession: LiveSession? = null
    private var liveSessionJob: Job? = null
    private var activeSessionHandle: String? = null
    private var reconnectAttempts = 0

    private var speechRecognizer: SpeechRecognizer? = null
    private lateinit var ttsBackend: TtsPlaybackBackend
    private var audioFocusRequest: AudioFocusRequest? = null
    private var outputVisualizer: Visualizer? = null
    @Volatile
    private var visualizerUnavailable: Boolean = false
    private var speechSpeed = 1.0f
    private var voicePitch = 1.0f
    private var voiceStyle = "warm"
    private var emotionIntensity = 0.65f
    private var contextualRateMultiplier = 1.0f
    private var contextualPitchMultiplier = 1.0f
    private var contextualPauseAfterSentenceMs = 135L
    private var sttStartedAtMs = 0L
    private var speechRequestedAtMs = 0L

    private var onAgentInstructionFromVoice: (suspend (String) -> String)? = null
    private var onTranscriptionPair: ((String?, String?) -> Unit)? = null

    private var activeRecognitionLanguageTag: String = "en-US"
    private var activeRecognitionCallback: ((String) -> Unit)? = null
    private var resumeListenJob: Job? = null
    private var ttsCadenceJob: Job? = null
    private var pcmPlaybackJob: Job? = null
    private var pendingTtsRetryJob: Job? = null
    private val pcmAudioPlayer = PcmTtsAudioPlayer(lipSyncController)
    private var usingPcmPlayerForCurrentSpeech: Boolean = false
    private var pausedSpeechText: String? = null
    private var pausedSpeechLanguageCode: String = "en"
    @Volatile
    var customVoiceSynthesizer: (suspend (text: String, languageCode: String, speed: Float, agentId: String?) -> Result<SynthesizedVoiceAudio>)? = null
    @Volatile
    var activeCustomVoiceLabel: (() -> String?)? = null
    private var silenceRetryCount = 0

    @Volatile
    private var userManuallyStopped = false

    @Volatile
    private var wasLiveActiveBeforeMute = false
    private var lastLiveUserName = "Arman"

    private val activeUtteranceIds: MutableSet<String> = Collections.synchronizedSet(mutableSetOf())
    private val utteranceTexts = ConcurrentHashMap<String, String>()
    private var lastSpokenNormalized: String = ""
    private var lastSpokenAtMs: Long = 0L

    init {
        initFemaleTextToSpeech()
    }

    fun setInstructionBridge(
        onInstruction: suspend (String) -> String,
        onTranscript: (String?, String?) -> Unit
    ) {
        onAgentInstructionFromVoice = onInstruction
        onTranscriptionPair = onTranscript
    }

    fun setSpeechSpeed(speed: Float) {
        speechSpeed = speed.coerceIn(0.6f, 1.8f)
    }

    fun setOutputVolume(volume: Float) {
        pcmAudioPlayer.setVolume(volume)
    }

    fun setVoiceParameters(
        speed: Float,
        pitch: Float,
        style: String,
        emotionLevel: Float
    ) {
        speechSpeed = speed.coerceIn(0.6f, 1.8f)
        voicePitch = pitch.coerceIn(0.75f, 1.35f)
        voiceStyle = style
        emotionIntensity = emotionLevel.coerceIn(0f, 1f)
    }

    fun setContextualProsody(
        rateMultiplier: Float,
        pitchMultiplier: Float,
        pauseAfterSentenceMs: Long
    ) {
        contextualRateMultiplier = rateMultiplier.coerceIn(0.84f, 1.18f)
        contextualPitchMultiplier = pitchMultiplier.coerceIn(0.88f, 1.12f)
        contextualPauseAfterSentenceMs = pauseAfterSentenceMs.coerceIn(75L, 260L)
    }

    fun getEffectiveSpeechRate(): Float = (speechSpeed * contextualRateMultiplier).coerceIn(0.6f, 1.8f)
    fun getEffectiveVoicePitch(): Float = (voicePitch * contextualPitchMultiplier).coerceIn(0.75f, 1.35f)
    fun getEffectivePauseMs(): Long = contextualPauseAfterSentenceMs

    fun cleanTextForSpeech(rawText: String): String {
        return rawText
            .replace(Regex("```[\\s\\S]*?```"), " code snippet ")
            .replace(Regex("[*_`#~]+"), "")
            .replace(Regex("\\[(.*?)\\]\\((.*?)\\)"), "$1")
            .replace(Regex("https?://\\S+"), "link")
            .replace("—", ", ")
            .replace("•", ". ")
            .replace(Regex("\\s*;\\s*"), ", ")
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    private fun startTtsCadenceDriver(spokenText: String) {
        ttsCadenceJob?.cancel()
        val durationMs = (spokenText.length * (58f / speechSpeed.coerceIn(0.6f, 1.8f))).toLong().coerceIn(700L, 14_000L)
        ttsCadenceJob = scope.launch {
            val started = System.currentTimeMillis()
            while (_voiceState.value.isSpeaking) {
                val elapsed = System.currentTimeMillis() - started
                val ratio = (elapsed.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
                lipSyncController.updateFromSpokenTextCadence(spokenText, ratio)
                if (ratio >= 1f) break
                delay(75L)
            }
        }
    }

    private fun initFemaleTextToSpeech() {
        val callbacks = object : TtsListenerCallbacks {
            override fun onStart(utteranceId: String?) {
                val spoken = utteranceId?.let { utteranceTexts[it] }.orEmpty()
                scope.launch {
                    val firstAudio = if (speechRequestedAtMs > 0L) {
                        (System.currentTimeMillis() - speechRequestedAtMs).coerceAtLeast(1L)
                    } else _voiceState.value.lastFirstAudioMs
                    val current = _voiceState.value
                    _voiceState.value = current.copy(
                        isSpeaking = true,
                        isAssistantSpeaking = true,
                        isTtsPlaying = true,
                        isTtsPaused = false,
                        isAvatarAnimating = true,
                        micStatusLabel = if (current.isMicrophoneMuted) "Muted (Speaking)" else "Speaking...",
                        lastFirstAudioMs = firstAudio
                    )
                    lipSyncController.setExpression(
                        AvatarExpression.SPEAKING,
                        if (current.transportMode == VoiceTransportMode.GEMINI_LIVE) "Gemini Live" else "Female TTS"
                    )
                    if (!usingPcmPlayerForCurrentSpeech) {
                        attachOutputVisualizer()
                    }
                    if (spoken.isNotBlank()) {
                        lipSyncController.updateVisemeCueFromText(spoken)
                        startTtsCadenceDriver(spoken)
                    }
                }
            }

            override fun onDone(utteranceId: String?) {
                if (utteranceId != null) {
                    activeUtteranceIds.remove(utteranceId)
                    utteranceTexts.remove(utteranceId)
                }
                if (activeUtteranceIds.isNotEmpty()) return
                scope.launch {
                    if (_voiceState.value.isTtsPaused) return@launch
                    ttsCadenceJob?.cancel()
                    detachOutputVisualizer()
                    pausedSpeechText = null
                    val current = _voiceState.value
                    _voiceState.value = current.copy(
                        isSpeaking = false,
                        isAssistantSpeaking = false,
                        isTtsPlaying = false,
                        isTtsPaused = false,
                        isAvatarAnimating = false,
                        activeSpokenMessageId = null,
                        micStatusLabel = when {
                            current.isMicrophoneMuted -> "Muted"
                            current.continuousConversationEnabled -> "Resuming Mic..."
                            else -> "Standby"
                        }
                    )
                    lipSyncController.onSpeechCompleted(preserveMoodBriefly = false)
                    maybeScheduleContinuousListeningAfterSpeech()
                }
            }

            override fun onError(utteranceId: String?) {
                if (utteranceId != null) {
                    activeUtteranceIds.remove(utteranceId)
                    utteranceTexts.remove(utteranceId)
                }
                scope.launch {
                    if (_voiceState.value.isTtsPaused) return@launch
                    ttsCadenceJob?.cancel()
                    detachOutputVisualizer()
                    pausedSpeechText = null
                    val current = _voiceState.value
                    _voiceState.value = current.copy(
                        isSpeaking = false,
                        isAssistantSpeaking = false,
                        isTtsPlaying = false,
                        isTtsPaused = false,
                        isAvatarAnimating = true,
                        activeSpokenMessageId = null,
                        micStatusLabel = if (current.isMicrophoneMuted) "Muted" else if (current.continuousConversationEnabled) "Resuming Mic..." else "Standby"
                    )
                    lipSyncController.setExpression(AvatarExpression.ERROR)
                    maybeScheduleContinuousListeningAfterSpeech()
                }
            }
        }
        ttsBackend = customTtsBackendFactory?.invoke(callbacks)
            ?: AndroidTtsPlaybackBackend(context, ::pickVerifiedFemaleTtsVoice, callbacks)
    }

    private fun maybeScheduleContinuousListeningAfterSpeech() {
        val state = _voiceState.value
        if (userManuallyStopped ||
            state.isMuted ||
            !state.continuousConversationEnabled ||
            state.transportMode == VoiceTransportMode.GEMINI_LIVE
        ) {
            return
        }
        val callback = activeRecognitionCallback ?: return
        resumeListenJob?.cancel()
        resumeListenJob = scope.launch {
            delay(360L)
            val current = _voiceState.value
            if (!userManuallyStopped &&
                !current.isMuted &&
                current.continuousConversationEnabled &&
                !current.isSpeaking &&
                !current.isListening
            ) {
                startSpeechRecognizerInternal(
                    languageTag = activeRecognitionLanguageTag,
                    continuous = true,
                    onResultText = callback
                )
            }
        }
    }

    /**
     * Strictly chooses the highest-quality local female-sounding / female-labeled TTS voice.
     * Prefers neural/high-quality offline female voices and never picks male identifiers.
     */
    fun pickVerifiedFemaleTtsVoice(tts: TextToSpeech): AndroidTtsVoice? {
        val voices = runCatching { tts.voices }.getOrNull().orEmpty()
        val maleTokens = listOf("male", "-m-", "_m_", "man", "boy", "iom", "rjs", "gbd", "iod", "iol", "tob")
        val femaleTokens = listOf("female", "-f-", "_f_", "sfg", "tpf", "sfb", "iob", "gba", "fis", "woman", "sara", "aria", "jenny", "zira")

        val supportedLocales = voices.filter { v ->
            val lang = v.locale?.language.orEmpty()
            lang == "en" || lang == "ur" || lang == "hi"
        }

        val candidates = supportedLocales.filter { v ->
            val name = v.name.lowercase()
            maleTokens.none { it in name }
        }
        if (candidates.isEmpty()) return null

        return candidates.maxByOrNull { v ->
            val name = v.name.lowercase()
            var score = 0
            if (femaleTokens.any { it in name }) score += 100
            if (!v.isNetworkConnectionRequired) score += 35
            if (v.quality >= AndroidTtsVoice.QUALITY_VERY_HIGH) score += 30
            else if (v.quality >= AndroidTtsVoice.QUALITY_HIGH) score += 20
            if ("local" in name || "neural" in name || "wavenet" in name) score += 15
            if (v.locale?.language == "en" && v.locale?.country == "US") score += 10
            score
        }
    }

    fun hasMicrophonePermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            context, Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
    }

    private fun hasModifyAudioSettingsPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            context, Manifest.permission.MODIFY_AUDIO_SETTINGS
        ) == PackageManager.PERMISSION_GRANTED
    }

    private fun requestAudioFocus(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE)
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ASSISTANT)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                .setAcceptsDelayedFocusGain(false)
                .setOnAudioFocusChangeListener { change ->
                    if (change == AudioManager.AUDIOFOCUS_LOSS || change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) {
                        interruptPlayback(resumeListeningIfContinuous = false)
                    }
                }
                .build()
            audioFocusRequest = req
            audioManager.requestAudioFocus(req) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        } else {
            true
        }
    }

    private fun abandonAudioFocus() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            audioFocusRequest?.let { audioManager.abandonAudioFocusRequest(it) }
            audioFocusRequest = null
        }
    }

    private fun attachOutputVisualizer() {
        if (visualizerUnavailable || outputVisualizer != null || usingPcmPlayerForCurrentSpeech) return
        if (!hasMicrophonePermission() || !hasModifyAudioSettingsPermission()) return
        var created: Visualizer? = null
        try {
            val sizeRange = Visualizer.getCaptureSizeRange()
            val minSize = sizeRange.getOrNull(0)?.coerceAtLeast(128) ?: 128
            val captureRate = (Visualizer.getMaxCaptureRate() / 2).coerceAtLeast(1000)
            created = Visualizer(0)
            val sizeStatus = created.setCaptureSize(minSize)
            if (sizeStatus != Visualizer.SUCCESS) {
                visualizerUnavailable = true
                runCatching { created.release() }
                Log.w(TAG, "Output Visualizer capture size rejected (status=$sizeStatus); using PCM/cadence lip-sync.")
                return
            }
            val listenerStatus = created.setDataCaptureListener(
                object : Visualizer.OnDataCaptureListener {
                    override fun onWaveFormDataCapture(
                        visualizer: Visualizer?,
                        waveform: ByteArray?,
                        samplingRate: Int
                    ) {
                        if (waveform != null && _voiceState.value.isSpeaking) {
                            lipSyncController.updateFromPcmBytes(waveform, isSpeaking = true)
                        }
                    }

                    override fun onFftDataCapture(
                        visualizer: Visualizer?,
                        fft: ByteArray?,
                        samplingRate: Int
                    ) = Unit
                },
                captureRate,
                true,
                false
            )
            if (listenerStatus != Visualizer.SUCCESS) {
                visualizerUnavailable = true
                runCatching { created.release() }
                Log.w(TAG, "Output Visualizer listener rejected (status=$listenerStatus); using PCM/cadence lip-sync.")
                return
            }
            val enableStatus = created.setEnabled(true)
            if (enableStatus != Visualizer.SUCCESS) {
                visualizerUnavailable = true
                runCatching { created.release() }
                Log.w(TAG, "Output Visualizer could not be enabled (status=$enableStatus); using PCM/cadence lip-sync.")
                return
            }
            outputVisualizer = created
        } catch (e: Exception) {
            visualizerUnavailable = true
            runCatching { created?.release() }
            Log.d(TAG, "Output Visualizer unavailable on this device: ${e.message}; using PCM/cadence lip-sync.")
        }
    }

    private fun detachOutputVisualizer() {
        try {
            outputVisualizer?.enabled = false
            outputVisualizer?.release()
        } catch (_: Exception) {
        } finally {
            outputVisualizer = null
        }
    }

    /**
     * Starts ONE managed Gemini Live female voice session. Falls back cleanly to continuous
     * SpeechRecognizer + female TTS if Gemini Live WebSocket is unavailable or fails.
     */
    fun startLiveSession(requestedVoiceId: String, userName: String) {
        if (!hasMicrophonePermission()) {
            _voiceState.value = _voiceState.value.copy(
                micStatusLabel = "Mic Permission Needed",
                lastError = "Microphone permission is required to start live voice."
            )
            return
        }
        if (_voiceState.value.isMuted) {
            _voiceState.value = _voiceState.value.copy(
                isListening = false,
                micStatusLabel = "Muted",
                statusNote = "Microphone is muted — tap Unmute Mic to speak."
            )
            return
        }
        if (_voiceState.value.isConnected && _voiceState.value.transportMode == VoiceTransportMode.GEMINI_LIVE) {
            return
        }

        lastLiveUserName = userName
        userManuallyStopped = false
        silenceRetryCount = 0
        val safeVoice = FemaleVoiceCatalog.resolveSafeFemaleVoice(requestedVoiceId)
        stopAllVoice(resetTranscripts = false)
        userManuallyStopped = false
        requestAudioFocus()
        NyvoraAssistantService.ensureStarted(context, withMicrophone = true)

        // Communication mode activates hardware AcousticEchoCanceler on Android devices
        audioManager.mode = AudioManager.MODE_IN_COMMUNICATION

        _voiceState.value = VoiceSessionState(
            isConnected = false,
            isListening = true,
            isSpeaking = false,
            isMuted = false,
            continuousConversationEnabled = true,
            micStatusLabel = "Connecting...",
            transportMode = VoiceTransportMode.GEMINI_LIVE,
            activeVoiceId = safeVoice.id,
            statusNote = "Connecting Gemini Live (${safeVoice.displayName})...",
            lastError = null
        )
        lipSyncController.setExpression(AvatarExpression.LISTENING, "Gemini Live (${safeVoice.displayName})")

        liveSessionJob = scope.launch {
            try {
                val executeTaskTool = FunctionDeclaration(
                    name = "execute_phone_task",
                    description = "Executes a real Android action or multi-step task on the user's phone (opening apps, searching/playing YouTube videos, preparing WhatsApp messages, device settings, files, screen control).",
                    parameters = mapOf(
                        "instruction" to Schema.string("The user's complete natural-language request or goal.")
                    )
                )

                val liveModel = Firebase.ai(backend = GenerativeBackend.googleAI()).liveModel(
                    modelName = GEMINI_LIVE_MODEL,
                    generationConfig = liveGenerationConfig {
                        responseModality = ResponseModality.AUDIO
                        speechConfig = SpeechConfig(voice = Voice(safeVoice.id))
                        inputAudioTranscription = AudioTranscriptionConfig()
                        outputAudioTranscription = AudioTranscriptionConfig()
                    },
                    tools = listOf(Tool.functionDeclarations(listOf(executeTaskTool))),
                    systemInstruction = content {
                        text(
                            """
                            You are NYVORA, a warm, calm, intelligent female personal AI agent helping $userName on their Xiaomi 13 Lite.
                            My developer's name is Arman. Whenever $userName asks who developed, built, created, or made you, state clearly: "My developer's name is Arman."
                            You speak with a natural female voice (${safeVoice.displayName}), speaking style: $voiceStyle, expressiveness: ${"%.0f".format(emotionIntensity * 100)}%.
                            Understand Urdu, Roman Urdu, Hindi, and English naturally, and reply concisely in the user's spoken language.
                            Never claim genuine human emotions, consciousness, or romantic attachment.
                            Whenever $userName asks to open an app, play a YouTube video, check installed apps, send a WhatsApp message, control settings, manage files, lock the screen, or automate anything on the phone, call the `execute_phone_task` tool immediately and report the real result.
                            """.trimIndent()
                        )
                    }
                )

                val session = withContext(Dispatchers.IO) {
                    val handle = activeSessionHandle
                    if (handle != null) {
                        liveModel.connect(sessionResumption = SessionResumptionConfig(handle = handle))
                    } else {
                        liveModel.connect(sessionResumption = SessionResumptionConfig())
                    }
                }
                liveSession = session
                reconnectAttempts = 0

                apiUsageDao.insertUsage(
                    ApiUsageRecordEntity(
                        modelName = GEMINI_LIVE_MODEL,
                        operationType = "live_voice",
                        statusCode = 200,
                        usedFallbackModel = false
                    )
                )

                _voiceState.value = _voiceState.value.copy(
                    isConnected = true,
                    isListening = true,
                    continuousConversationEnabled = true,
                    micStatusLabel = "Listening (Live)",
                    transportMode = VoiceTransportMode.GEMINI_LIVE,
                    statusNote = "Gemini Live active (${safeVoice.displayName}, Female)"
                )
                attachOutputVisualizer()

                session.startAudioConversation(
                    functionCallHandler = { callPart -> handleLiveToolCall(callPart) },
                    transcriptHandler = { input: Transcription?, output: Transcription? ->
                        val inText = input?.text
                        val outText = output?.text
                        if (!inText.isNullOrBlank()) {
                            _voiceState.value = _voiceState.value.copy(
                                inputTranscript = inText,
                                isListening = true,
                                isSpeaking = false,
                                micStatusLabel = "Listening (Live)"
                            )
                            lipSyncController.setExpression(AvatarExpression.LISTENING, "Gemini Live")
                        }
                        if (!outText.isNullOrBlank()) {
                            _voiceState.value = _voiceState.value.copy(
                                outputTranscript = outText,
                                isSpeaking = true,
                                micStatusLabel = "Speaking (Live)"
                            )
                            lipSyncController.setExpression(AvatarExpression.SPEAKING, "Gemini Live")
                        }
                        onTranscriptionPair?.invoke(inText, outText)
                    }
                )
            } catch (e: Exception) {
                Log.e(TAG, "Gemini Live session error", e)
                apiUsageDao.insertUsage(
                    ApiUsageRecordEntity(
                        modelName = GEMINI_LIVE_MODEL,
                        operationType = "live_voice",
                        statusCode = 503,
                        usedFallbackModel = true,
                        errorMessage = e.localizedMessage?.take(200)
                    )
                )
                handleLiveFailureAndFallback(safeVoice.id, e.localizedMessage ?: "Live connection unavailable")
            }
        }
    }

    private fun handleLiveToolCall(callPart: FunctionCallPart): FunctionResponsePart {
        if (callPart.name == "execute_phone_task") {
            val instruction = callPart.args["instruction"]?.jsonPrimitive?.contentOrNull.orEmpty()
            var resultMsg = "Task started."
            val bridge = onAgentInstructionFromVoice
            if (bridge != null && instruction.isNotBlank()) {
                val deferred = CompletableDeferred<String>()
                scope.launch {
                    try {
                        deferred.complete(bridge.invoke(instruction))
                    } catch (e: Exception) {
                        deferred.complete(e.localizedMessage ?: "Task execution error")
                    }
                }
                if (Looper.myLooper() != Looper.getMainLooper()) {
                    resultMsg = runBlocking {
                        withTimeoutOrNull(14_000L) { deferred.await() }
                            ?: "Task is continuing in the background."
                    }
                }
            }
            return FunctionResponsePart(
                name = callPart.name,
                response = JsonObject(
                    mapOf(
                        "status" to JsonPrimitive("executed"),
                        "summary" to JsonPrimitive(resultMsg)
                    )
                )
            )
        }
        return FunctionResponsePart(
            name = callPart.name,
            response = JsonObject(mapOf("error" to JsonPrimitive("Unsupported tool: ${callPart.name}")))
        )
    }

    private fun handleLiveFailureAndFallback(voiceId: String, reason: String) {
        detachOutputVisualizer()
        if (reconnectAttempts < 1 && reason.contains("network", ignoreCase = true)) {
            reconnectAttempts++
            scope.launch {
                _voiceState.value = _voiceState.value.copy(
                    micStatusLabel = "Reconnecting...",
                    statusNote = "Reconnecting Gemini Live..."
                )
                delay(1200)
                if (!userManuallyStopped && !_voiceState.value.isMuted) {
                    startLiveSession(voiceId, lastLiveUserName)
                }
            }
            return
        }

        // Honest fallback: SpeechRecognizer + verified female Android TTS
        _voiceState.value = _voiceState.value.copy(
            isConnected = false,
            isListening = false,
            isSpeaking = false,
            continuousConversationEnabled = false,
            micStatusLabel = if (_voiceState.value.isMuted) "Muted" else "Fallback Ready",
            transportMode = VoiceTransportMode.FALLBACK_SPEECH_TTS,
            activeVoiceId = voiceId,
            statusNote = "Fallback ready: Continuous Mic + Female TTS (Gemini Live unavailable)",
            lastError = reason
        )
        lipSyncController.setExpression(AvatarExpression.CONCERNED, "SpeechRecognizer + Female TTS")
        NyvoraAssistantService.stopIfIdle(context)
    }

    /**
     * Starts continuous hands-free voice conversation using Android SpeechRecognizer + Female TTS:
     * Listen -> Recognize -> Process -> Speak -> Auto-Resume Listening.
     */
    fun startContinuousConversation(languageTag: String = "en-US", onResultText: (String) -> Unit) {
        startSpeechRecognizerFallback(
            languageTag = languageTag,
            continuous = true,
            onResultText = onResultText
        )
    }

    fun startSpeechRecognizerFallback(
        languageTag: String = "en-US",
        continuous: Boolean = false,
        onResultText: (String) -> Unit
    ) {
        if (!hasMicrophonePermission()) {
            _voiceState.value = _voiceState.value.copy(
                micStatusLabel = "Mic Permission Needed",
                lastError = "Microphone permission is required for speech recognition."
            )
            return
        }
        if (_voiceState.value.isMuted) {
            _voiceState.value = _voiceState.value.copy(
                isListening = false,
                micStatusLabel = "Muted",
                statusNote = "Microphone is muted — tap Unmute Mic to listen."
            )
            return
        }
        if (!SpeechRecognizer.isRecognitionAvailable(context)) {
            _voiceState.value = _voiceState.value.copy(
                micStatusLabel = "Mic Unavailable",
                lastError = "On-device SpeechRecognizer is not available on this system image."
            )
            return
        }

        userManuallyStopped = false
        silenceRetryCount = 0
        activeRecognitionLanguageTag = languageTag
        activeRecognitionCallback = onResultText

        // Prevent mic resource conflicts: stop Gemini Live & current TTS before acquiring mic
        closeLiveSessionAsync()
        interruptPlayback(resumeListeningIfContinuous = false)
        NyvoraAssistantService.ensureStarted(context, withMicrophone = true)

        startSpeechRecognizerInternal(languageTag, continuous, onResultText)
    }

    private fun startSpeechRecognizerInternal(
        languageTag: String,
        continuous: Boolean,
        onResultText: (String) -> Unit
    ) {
        if (userManuallyStopped || _voiceState.value.isMuted || !hasMicrophonePermission()) return
        stopSpeechRecognizer()
        requestAudioFocus()

        val recognizer = SpeechRecognizer.createSpeechRecognizer(context).apply {
            setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {
                    val cur = _voiceState.value
                    _voiceState.value = cur.copy(
                        isListening = true,
                        isMicrophoneRecording = true,
                        continuousConversationEnabled = continuous,
                        micStatusLabel = if (continuous) "Listening (Continuous)" else "Listening...",
                        transportMode = VoiceTransportMode.FALLBACK_SPEECH_TTS,
                        statusNote = if (continuous) "Continuous listening active ($languageTag)..." else "Listening ($languageTag)...",
                        lastError = null
                    )
                    if (!cur.isAssistantSpeaking) {
                        lipSyncController.setExpression(AvatarExpression.LISTENING, "SpeechRecognizer")
                    }
                }

                override fun onBeginningOfSpeech() {
                    silenceRetryCount = 0
                    sttStartedAtMs = System.currentTimeMillis()
                }

                override fun onRmsChanged(rmsdB: Float) {
                    if (!_voiceState.value.isAssistantSpeaking && !_voiceState.value.isMicrophoneMuted) {
                        val normalized = ((rmsdB + 2f) / 12f).coerceIn(0f, 1f)
                        lipSyncController.updateFromNormalizedAmplitude(normalized, isSpeaking = false)
                    }
                }

                override fun onBufferReceived(buffer: ByteArray?) = Unit

                override fun onEndOfSpeech() {
                    val cur = _voiceState.value
                    _voiceState.value = cur.copy(
                        isListening = false,
                        isMicrophoneRecording = false,
                        micStatusLabel = if (cur.isAssistantSpeaking) "Speaking..." else "Processing..."
                    )
                    if (!cur.isAssistantSpeaking) {
                        lipSyncController.setExpression(AvatarExpression.THINKING)
                    }
                }

                override fun onError(error: Int) {
                    val cur = _voiceState.value
                    val isSilence = error == SpeechRecognizer.ERROR_NO_MATCH ||
                        error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT
                    if (isSilence && continuous && !userManuallyStopped && !cur.isMicrophoneMuted) {
                        silenceRetryCount++
                        if (silenceRetryCount <= MAX_CONSECUTIVE_SILENCE_RETRIES) {
                            _voiceState.value = cur.copy(
                                isListening = false,
                                isMicrophoneRecording = false,
                                micStatusLabel = if (cur.isAssistantSpeaking) "Speaking..." else "Listening (Standby)",
                                statusNote = "No speech heard — listening again...",
                                lastError = null
                            )
                            resumeListenJob?.cancel()
                            resumeListenJob = scope.launch {
                                delay(420L)
                                val latest = _voiceState.value
                                if (!userManuallyStopped && !latest.isMicrophoneMuted && latest.continuousConversationEnabled && !latest.isAssistantSpeaking) {
                                    startSpeechRecognizerInternal(languageTag, true, onResultText)
                                }
                            }
                            return
                        }
                        // Pause cleanly after extended silence without affecting any TTS output
                        _voiceState.value = cur.copy(
                            isListening = false,
                            isMicrophoneRecording = false,
                            continuousConversationEnabled = false,
                            micStatusLabel = if (cur.isAssistantSpeaking) "Speaking..." else "Paused (Silence)",
                            statusNote = "Paused after extended silence — tap Mic to continue",
                            lastError = null
                        )
                        if (!cur.isAssistantSpeaking) {
                            lipSyncController.setExpression(AvatarExpression.IDLE)
                        }
                        NyvoraAssistantService.stopIfIdle(context)
                        return
                    }

                    val errorText = when (error) {
                        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Microphone permission is required."
                        SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "Speech recognition network unavailable."
                        SpeechRecognizer.ERROR_RECOGNIZER_BUSY, SpeechRecognizer.ERROR_AUDIO -> "Microphone busy — retrying or tap Mic again."
                        else -> "Speech recognition error ($error)"
                    }
                    _voiceState.value = cur.copy(
                        isListening = false,
                        isMicrophoneRecording = false,
                        continuousConversationEnabled = false,
                        micStatusLabel = if (cur.isAssistantSpeaking) "Speaking..." else "Stopped",
                        lastError = errorText
                    )
                    // NEVER reset speaking avatar animation if TTS is actively speaking!
                    if (!cur.isAssistantSpeaking) {
                        lipSyncController.setExpression(AvatarExpression.IDLE)
                    }
                    NyvoraAssistantService.stopIfIdle(context)
                }

                override fun onResults(results: Bundle?) {
                    val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty().trim()
                    val sttElapsed = if (sttStartedAtMs > 0L) (System.currentTimeMillis() - sttStartedAtMs).coerceAtLeast(1L) else null
                    silenceRetryCount = 0
                    // Release SpeechRecognizer cleanly before processing
                    stopSpeechRecognizer()
                    _voiceState.value = _voiceState.value.copy(
                        isListening = false,
                        isMicrophoneRecording = false,
                        inputTranscript = text,
                        lastSttLatencyMs = sttElapsed,
                        micStatusLabel = if (text.isNotBlank()) "Processing..." else "Listening...",
                        lastError = null
                    )
                    if (text.isNotBlank()) {
                        when (classifyVoiceControlCommand(text)) {
                            "stop_speaking" -> stopSpeaking()
                            "stop_listening" -> stopMicrophoneInputOnly()
                            "mute_mic" -> toggleMute(forceMute = true)
                            else -> onResultText(text)
                        }
                    } else if (continuous && !userManuallyStopped && !_voiceState.value.isMuted) {
                        resumeListenJob?.cancel()
                        resumeListenJob = scope.launch {
                            delay(350L)
                            startSpeechRecognizerInternal(languageTag, true, onResultText)
                        }
                    }
                }

                override fun onPartialResults(partialResults: Bundle?) {
                    val partial = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                    if (!partial.isNullOrBlank()) {
                        _voiceState.value = _voiceState.value.copy(inputTranscript = partial)
                    }
                }

                override fun onEvent(eventType: Int, params: Bundle?) = Unit
            })
        }
        speechRecognizer = recognizer
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, languageTag)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 1400L)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 1200L)
        }
        recognizer.startListening(intent)
    }

    /**
     * Prevents the same response text from being spoken twice within a short window
     * (e.g. from status + completion callbacks or rapid duplicate triggers).
     */
    fun shouldSkipDuplicateSpeech(text: String, nowMs: Long = System.currentTimeMillis()): Boolean {
        val normalized = text.trim().lowercase().replace(Regex("\\s+"), " ")
        if (normalized.isEmpty()) return true
        if (normalized == lastSpokenNormalized && (nowMs - lastSpokenAtMs) < DUPLICATE_SPEECH_WINDOW_MS) {
            return true
        }
        lastSpokenNormalized = normalized
        lastSpokenAtMs = nowMs
        return false
    }

    fun speakWithFemaleFallbackTts(text: String, languageCode: String = "en", agentId: String? = null) {
        if (shouldSkipDuplicateSpeech(text)) return
        speakSegmentQueued(segment = text, languageCode = languageCode, flushFirst = true, agentId = agentId)
    }

    /**
     * Speaks streaming response segments early using custom voice synthesis when active and enabled,
     * falling back cleanly and honestly to verified female Android TTS if unavailable or failed.
     */
    fun speakSegmentQueued(
        segment: String,
        languageCode: String = "en",
        flushFirst: Boolean,
        agentId: String? = null
    ) {
        val clean = segment.trim()
        if (clean.isEmpty()) return

        val synthesizer = customVoiceSynthesizer
        val customLabel = activeCustomVoiceLabel?.invoke()
        if (synthesizer != null && !customLabel.isNullOrBlank()) {
            speakViaCustomVoiceWithFallback(
                clean = clean,
                languageCode = languageCode,
                flushFirst = flushFirst,
                agentId = agentId,
                customLabel = customLabel,
                synthesizer = synthesizer
            )
            return
        }

        speakSegmentViaFemaleTtsBackend(clean = clean, languageCode = languageCode, flushFirst = flushFirst, fallbackReason = null)
    }

    private fun speakViaCustomVoiceWithFallback(
        clean: String,
        languageCode: String,
        flushFirst: Boolean,
        agentId: String?,
        customLabel: String,
        synthesizer: suspend (text: String, languageCode: String, speed: Float, agentId: String?) -> Result<SynthesizedVoiceAudio>
    ) {
        stopSpeechRecognizer()
        requestAudioFocus()
        speechRequestedAtMs = System.currentTimeMillis()
        pausedSpeechText = clean
        pausedSpeechLanguageCode = languageCode

        if (flushFirst) {
            pcmPlaybackJob?.cancel()
            pcmAudioPlayer.stop()
            ttsCadenceJob?.cancel()
            activeUtteranceIds.clear()
            utteranceTexts.clear()
            ttsBackend.stop()
        }

        val accumulated = if (flushFirst || _voiceState.value.outputTranscript.isBlank()) {
            clean
        } else {
            "${_voiceState.value.outputTranscript} $clean"
        }

        val cur = _voiceState.value
        _voiceState.value = cur.copy(
            outputTranscript = accumulated,
            isListening = false,
            isMicrophoneRecording = false,
            isSpeaking = true,
            isAssistantSpeaking = true,
            isTtsPlaying = true,
            isTtsPaused = false,
            isAvatarAnimating = true,
            micStatusLabel = if (cur.isMicrophoneMuted) "Muted (Custom Voice)" else "Synthesizing...",
            statusNote = "Synthesizing via custom voice ($customLabel)..."
        )
        lipSyncController.setExpression(AvatarExpression.SPEAKING, "Custom Voice ($customLabel)")
        usingPcmPlayerForCurrentSpeech = true

        val priorJob = pcmPlaybackJob
        pcmPlaybackJob = scope.launch {
            if (!flushFirst && priorJob?.isActive == true) {
                priorJob.join()
            }
            val result = synthesizer(clean, languageCode, getEffectiveSpeechRate().coerceIn(0.7f, 1.2f), agentId)
            val audio = result.getOrNull()
            if (audio == null || audio.pcmBytes.size < 2) {
                val reason = result.exceptionOrNull()?.message ?: "Custom voice synthesis unavailable."
                usingPcmPlayerForCurrentSpeech = false
                speakSegmentViaFemaleTtsBackend(
                    clean = clean,
                    languageCode = languageCode,
                    flushFirst = true,
                    fallbackReason = "Custom voice unavailable — using female fallback TTS ($reason)"
                )
                return@launch
            }

            val samples = CustomVoiceRepository.pcm16LeBytesToShortArray(audio.pcmBytes)
            val wavData = WavPcmData(
                sampleRateHz = audio.sampleRateHz,
                channels = 1,
                bitsPerSample = 16,
                samples = samples
            )
            _voiceState.value = _voiceState.value.copy(
                micStatusLabel = if (_voiceState.value.isMicrophoneMuted) "Muted (Speaking)" else "Speaking...",
                statusNote = "Speaking via custom voice ($customLabel)"
            )
            val completed = pcmAudioPlayer.playWavData(wavData) { isPaused ->
                val now = _voiceState.value
                _voiceState.value = now.copy(
                    isSpeaking = !isPaused,
                    isTtsPlaying = !isPaused,
                    isTtsPaused = isPaused,
                    isAssistantSpeaking = true,
                    isAvatarAnimating = !isPaused,
                    micStatusLabel = when {
                        isPaused && now.isMicrophoneMuted -> "Muted (Paused)"
                        isPaused -> "TTS Paused"
                        now.isMicrophoneMuted -> "Muted (Speaking)"
                        else -> "Speaking..."
                    }
                )
            }
            if (completed) {
                usingPcmPlayerForCurrentSpeech = false
                pausedSpeechText = null
                val latest = _voiceState.value
                _voiceState.value = latest.copy(
                    isSpeaking = false,
                    isAssistantSpeaking = false,
                    isTtsPlaying = false,
                    isTtsPaused = false,
                    isAvatarAnimating = false,
                    activeSpokenMessageId = null,
                    micStatusLabel = when {
                        latest.isMicrophoneMuted -> "Muted"
                        latest.continuousConversationEnabled -> "Resuming Mic..."
                        else -> "Standby"
                    }
                )
                lipSyncController.onSpeechCompleted(preserveMoodBriefly = false)
                maybeScheduleContinuousListeningAfterSpeech()
            }
        }
    }

    /**
     * Direct playback of a synthesized custom voice preview (English/Urdu test) with real-time lip-sync.
     */
    suspend fun playSynthesizedPreview(audio: SynthesizedVoiceAudio, label: String): Boolean {
        if (audio.pcmBytes.size < 2) return false
        stopSpeechRecognizer()
        requestAudioFocus()
        pcmPlaybackJob?.cancel()
        pcmAudioPlayer.stop()
        ttsCadenceJob?.cancel()
        activeUtteranceIds.clear()
        utteranceTexts.clear()
        ttsBackend.stop()
        usingPcmPlayerForCurrentSpeech = true

        val samples = CustomVoiceRepository.pcm16LeBytesToShortArray(audio.pcmBytes)
        val wavData = WavPcmData(
            sampleRateHz = audio.sampleRateHz,
            channels = 1,
            bitsPerSample = 16,
            samples = samples
        )
        _voiceState.value = _voiceState.value.copy(
            isListening = false,
            isSpeaking = true,
            isAssistantSpeaking = true,
            isTtsPlaying = true,
            isTtsPaused = false,
            isAvatarAnimating = true,
            statusNote = "Previewing custom voice ($label)"
        )
        lipSyncController.setExpression(AvatarExpression.SPEAKING, "Custom Voice Preview")
        val completed = pcmAudioPlayer.playWavData(wavData)
        usingPcmPlayerForCurrentSpeech = false
        _voiceState.value = _voiceState.value.copy(
            isSpeaking = false,
            isAssistantSpeaking = false,
            isTtsPlaying = false,
            isTtsPaused = false,
            isAvatarAnimating = false
        )
        lipSyncController.onSpeechCompleted(preserveMoodBriefly = false)
        return completed
    }

    private fun speakSegmentViaFemaleTtsBackend(
        clean: String,
        languageCode: String,
        flushFirst: Boolean,
        fallbackReason: String?
    ) {
        if (!ttsBackend.isReady) {
            _voiceState.value = _voiceState.value.copy(
                outputTranscript = clean,
                statusNote = "Preparing female voice engine..."
            )
            pendingTtsRetryJob?.cancel()
            pendingTtsRetryJob = scope.launch {
                val deadline = System.currentTimeMillis() + 1500L
                while (!ttsBackend.isReady && System.currentTimeMillis() < deadline) {
                    delay(80L)
                }
                if (ttsBackend.isReady) {
                    speakSegmentViaFemaleTtsBackend(clean, languageCode, flushFirst, fallbackReason)
                } else {
                    _voiceState.value = _voiceState.value.copy(
                        outputTranscript = clean,
                        statusNote = "Text response ready (TTS unavailable)"
                    )
                    maybeScheduleContinuousListeningAfterSpeech()
                }
            }
            return
        }

        // Stop active SpeechRecognizer before speaking so the mic never echoes assistant speech
        stopSpeechRecognizer()
        requestAudioFocus()

        val locale = when (languageCode) {
            "ur", "ur-Latn" -> Locale("ur", "PK")
            "hi" -> Locale("hi", "IN")
            else -> Locale.US
        }
        val effectiveRate = getEffectiveSpeechRate()
        val effectivePitch = getEffectiveVoicePitch()
        val configured = ttsBackend.configure(effectiveRate, effectivePitch, locale)
        if (!configured) {
            _voiceState.value = _voiceState.value.copy(
                outputTranscript = clean,
                statusNote = "Text-only response (no verified female TTS voice installed)"
            )
            maybeScheduleContinuousListeningAfterSpeech()
            return
        }
        speechRequestedAtMs = System.currentTimeMillis()
        pausedSpeechText = clean
        pausedSpeechLanguageCode = languageCode

        val chunks = clean
            .split(Regex("(?<=[.!?])\\s+"))
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .ifEmpty { listOf(clean) }

        val accumulated = if (flushFirst || _voiceState.value.outputTranscript.isBlank()) {
            clean
        } else {
            "${_voiceState.value.outputTranscript} $clean"
        }

        val cur = _voiceState.value
        _voiceState.value = cur.copy(
            outputTranscript = accumulated,
            isListening = false,
            isMicrophoneRecording = false,
            isSpeaking = true,
            isAssistantSpeaking = true,
            isTtsPlaying = true,
            isTtsPaused = false,
            isAvatarAnimating = true,
            micStatusLabel = if (cur.isMicrophoneMuted) "Muted (Speaking)" else "Speaking...",
            statusNote = fallbackReason ?: "Speaking via verified female TTS (${ttsBackend.activeVoiceName ?: "default"})"
        )
        lipSyncController.setExpression(AvatarExpression.SPEAKING, "Female TTS")

        if (ttsBackend.supportsFileSynthesis) {
            if (flushFirst) {
                pcmPlaybackJob?.cancel()
                pcmAudioPlayer.stop()
                ttsCadenceJob?.cancel()
                activeUtteranceIds.clear()
                utteranceTexts.clear()
                ttsBackend.stop()
            }
            usingPcmPlayerForCurrentSpeech = true
            val priorJob = pcmPlaybackJob
            pcmPlaybackJob = scope.launch {
                if (!flushFirst && priorJob?.isActive == true) {
                    priorJob.join()
                }
                val tempFiles = mutableListOf<File>()
                try {
                    val cacheRoot = File(context.cacheDir, "nyvora_tts")
                    var anyPlaybackSucceeded = false
                    for ((idx, chunk) in chunks.withIndex()) {
                        val outFile = File(cacheRoot, "tts_${System.nanoTime()}_$idx.wav")
                        tempFiles.add(outFile)
                        val synthId = "nyvora_wav_${System.nanoTime()}_$idx"
                        val synthesized = ttsBackend.synthesizeToWavFile(chunk, outFile, synthId)
                        val wavData = if (synthesized) PcmLipSyncAnalyzer.parseWavFile(outFile) else null
                        if (wavData != null) {
                            anyPlaybackSucceeded = true
                            val completed = pcmAudioPlayer.playWavData(wavData) { isPaused ->
                                val now = _voiceState.value
                                _voiceState.value = now.copy(
                                    isSpeaking = !isPaused,
                                    isTtsPlaying = !isPaused,
                                    isTtsPaused = isPaused,
                                    isAssistantSpeaking = true,
                                    isAvatarAnimating = !isPaused,
                                    micStatusLabel = when {
                                        isPaused && now.isMicrophoneMuted -> "Muted (Paused)"
                                        isPaused -> "TTS Paused"
                                        now.isMicrophoneMuted -> "Muted (Speaking)"
                                        else -> "Speaking..."
                                    }
                                )
                            }
                            if (!completed) break
                            if (idx < chunks.lastIndex) {
                                delay(contextualPauseAfterSentenceMs)
                            }
                        } else {
                            // Fallback cleanly to standard TextToSpeech.speak if device TTS blocked file output
                            usingPcmPlayerForCurrentSpeech = false
                            val fallbackQueue = if (idx == 0 && !anyPlaybackSucceeded) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD
                            speakViaStandardBackend(chunks.drop(idx), fallbackQueue)
                            return@launch
                        }
                    }

                    if (anyPlaybackSucceeded) {
                        usingPcmPlayerForCurrentSpeech = false
                        pausedSpeechText = null
                        val latest = _voiceState.value
                        _voiceState.value = latest.copy(
                            isSpeaking = false,
                            isAssistantSpeaking = false,
                            isTtsPlaying = false,
                            isTtsPaused = false,
                            isAvatarAnimating = false,
                            activeSpokenMessageId = null,
                            micStatusLabel = when {
                                latest.isMicrophoneMuted -> "Muted"
                                latest.continuousConversationEnabled -> "Resuming Mic..."
                                else -> "Standby"
                            }
                        )
                        lipSyncController.onSpeechCompleted(preserveMoodBriefly = false)
                        maybeScheduleContinuousListeningAfterSpeech()
                    }
                } finally {
                    tempFiles.forEach { runCatching { it.delete() } }
                }
            }
            return
        }

        usingPcmPlayerForCurrentSpeech = false
        val queueMode = if (flushFirst) {
            activeUtteranceIds.clear()
            utteranceTexts.clear()
            TextToSpeech.QUEUE_FLUSH
        } else {
            TextToSpeech.QUEUE_ADD
        }
        speakViaStandardBackend(chunks, queueMode)
    }

    private fun speakViaStandardBackend(chunks: List<String>, initialQueueMode: Int) {
        chunks.forEachIndexed { idx, chunk ->
            val utteranceId = "nyvora_${System.nanoTime()}_$idx"
            activeUtteranceIds.add(utteranceId)
            utteranceTexts[utteranceId] = chunk
            ttsBackend.speak(
                chunk,
                if (idx == 0) initialQueueMode else TextToSpeech.QUEUE_ADD,
                utteranceId
            )
            if (idx < chunks.lastIndex) {
                ttsBackend.playSilence(contextualPauseAfterSentenceMs, TextToSpeech.QUEUE_ADD, "nyvora_pause_${System.nanoTime()}_$idx")
            }
        }
    }

    /**
     * Plays ONLY the selected chat assistant message via female TTS, cleaning markdown/metadata,
     * OR stops playback immediately if the same message is already playing.
     */
    fun toggleMessagePlayback(messageId: Long, rawText: String, languageCode: String = "en") {
        val st = _voiceState.value
        if (st.activeSpokenMessageId == messageId && (st.isTtsPlaying || st.isSpeaking || st.isTtsPaused)) {
            if (st.isTtsPaused) {
                resumeSpeaking()
            } else {
                interruptPlayback(resumeListeningIfContinuous = false)
            }
            return
        }
        val cleanSpeech = cleanTextForSpeech(rawText)
        if (cleanSpeech.isBlank()) return
        interruptPlayback(resumeListeningIfContinuous = false)
        _voiceState.value = _voiceState.value.copy(activeSpokenMessageId = messageId)
        speakSegmentQueued(segment = cleanSpeech, languageCode = languageCode, flushFirst = true)
    }

    fun previewVoice(voiceId: String) {
        val safe = FemaleVoiceCatalog.resolveSafeFemaleVoice(voiceId)
        _voiceState.value = _voiceState.value.copy(
            activeVoiceId = safe.id,
            statusNote = "Previewing ${safe.displayName} (${safe.tone}, Female)"
        )
        speakSegmentViaFemaleTtsBackend(
            clean = "Assalam-o-Alaikum, I am NYVORA using the ${safe.displayName} female voice profile in a $voiceStyle tone.",
            languageCode = "en",
            flushFirst = true,
            fallbackReason = "Previewing built-in female voice (${safe.displayName})"
        )
    }

    /**
     * Pauses ONLY TTS audio output and closes avatar mouth cleanly WITHOUT muting,
     * stopping, or interfering with microphone state.
     */
    fun pauseSpeaking() {
        val current = _voiceState.value
        if (!current.isTtsPlaying && !current.isSpeaking) return
        ttsCadenceJob?.cancel()
        if (usingPcmPlayerForCurrentSpeech && pcmPlaybackJob?.isActive == true) {
            pcmAudioPlayer.pause()
        } else {
            activeUtteranceIds.clear()
            utteranceTexts.clear()
            ttsBackend.stop()
            detachOutputVisualizer()
        }
        _voiceState.value = current.copy(
            isSpeaking = false,
            isTtsPlaying = false,
            isTtsPaused = true,
            isAssistantSpeaking = true,
            isAvatarAnimating = false,
            micStatusLabel = if (current.isMicrophoneMuted) "Muted (Paused)" else "TTS Paused",
            statusNote = "Assistant voice paused"
        )
        lipSyncController.onSpeechPaused()
    }

    /**
     * Resumes paused TTS audio playback cleanly WITHOUT changing microphone mute/capture state.
     */
    fun resumeSpeaking() {
        val current = _voiceState.value
        if (!current.isTtsPaused) return
        if (usingPcmPlayerForCurrentSpeech && pcmPlaybackJob?.isActive == true) {
            _voiceState.value = current.copy(
                isSpeaking = true,
                isTtsPlaying = true,
                isTtsPaused = false,
                isAssistantSpeaking = true,
                isAvatarAnimating = true,
                micStatusLabel = if (current.isMicrophoneMuted) "Muted (Speaking)" else "Speaking...",
                statusNote = "Resumed assistant speech"
            )
            lipSyncController.setExpression(AvatarExpression.SPEAKING, "Female TTS")
            pcmAudioPlayer.resume()
        } else {
            val savedText = pausedSpeechText
            if (!savedText.isNullOrBlank()) {
                val msgId = current.activeSpokenMessageId
                speakSegmentQueued(savedText, pausedSpeechLanguageCode, flushFirst = true)
                if (msgId != null) {
                    _voiceState.value = _voiceState.value.copy(activeSpokenMessageId = msgId)
                }
            }
        }
    }

    fun togglePauseResumeSpeaking() {
        val cur = _voiceState.value
        if (cur.isTtsPaused) {
            resumeSpeaking()
        } else if (cur.isTtsPlaying || cur.isSpeaking) {
            pauseSpeaking()
        }
    }

    /**
     * Explicit, separate control to stop assistant TTS output without changing microphone mute state.
     */
    fun stopSpeaking() {
        interruptPlayback(resumeListeningIfContinuous = !_voiceState.value.isMicrophoneMuted)
    }

    fun interruptPlayback(resumeListeningIfContinuous: Boolean = true) {
        pendingTtsRetryJob?.cancel()
        pendingTtsRetryJob = null
        pcmPlaybackJob?.cancel()
        pcmPlaybackJob = null
        pcmAudioPlayer.stop()
        usingPcmPlayerForCurrentSpeech = false
        pausedSpeechText = null
        ttsCadenceJob?.cancel()
        ttsCadenceJob = null
        activeUtteranceIds.clear()
        utteranceTexts.clear()
        ttsBackend.stop()
        detachOutputVisualizer()
        val current = _voiceState.value
        val keepContinuous = resumeListeningIfContinuous &&
            !userManuallyStopped &&
            !current.isMicrophoneMuted &&
            current.continuousConversationEnabled
        _voiceState.value = current.copy(
            isSpeaking = false,
            isAssistantSpeaking = false,
            isTtsPlaying = false,
            isTtsPaused = false,
            isAvatarAnimating = false,
            activeSpokenMessageId = null,
            micStatusLabel = when {
                current.isMicrophoneMuted -> "Muted"
                keepContinuous -> "Resuming Mic..."
                else -> "Standby"
            }
        )
        lipSyncController.onSpeechCompleted(preserveMoodBriefly = false)
        if (keepContinuous) {
            maybeScheduleContinuousListeningAfterSpeech()
        }
    }

    /**
     * Stops ONLY microphone recording/recognition without stopping, pausing, or altering TTS playback.
     */
    fun stopMicrophoneInputOnly() {
        resumeListenJob?.cancel()
        resumeListenJob = null
        stopSpeechRecognizer()
        val current = _voiceState.value
        if (current.transportMode == VoiceTransportMode.GEMINI_LIVE && current.isConnected && !current.isAssistantSpeaking) {
            closeLiveSessionAsync()
        }
        _voiceState.value = current.copy(
            isListening = false,
            isMicrophoneRecording = false,
            continuousConversationEnabled = false,
            isConnected = if (current.isAssistantSpeaking) current.isConnected else false,
            micStatusLabel = when {
                current.isAssistantSpeaking && current.isMicrophoneMuted -> "Muted (Speaking)"
                current.isAssistantSpeaking -> "Speaking..."
                current.isMicrophoneMuted -> "Muted"
                else -> "Stopped"
            },
            statusNote = if (current.isAssistantSpeaking) current.statusNote else "Microphone stopped"
        )
        if (!current.isAssistantSpeaking) {
            lipSyncController.setExpression(AvatarExpression.IDLE)
            NyvoraAssistantService.stopIfIdle(context)
        }
    }

    private fun stopSpeechRecognizer() {
        try {
            speechRecognizer?.cancel()
            speechRecognizer?.destroy()
        } catch (_: Exception) {
        } finally {
            speechRecognizer = null
        }
    }

    private fun closeLiveSessionAsync() {
        liveSessionJob?.cancel()
        liveSessionJob = null
        val existing = liveSession
        liveSession = null
        if (existing != null) {
            scope.launch(Dispatchers.IO) {
                runCatching {
                    existing.stopAudioConversation()
                    existing.close()
                }
            }
        }
    }

    fun classifyVoiceControlCommand(text: String): String? {
        val norm = text.trim().lowercase().replace(Regex("\\s+"), " ")
        if (norm in setOf(
                "stop speaking", "stop talking", "be quiet", "quiet", "shut up",
                "chup", "chup ho jao", "bas karo", "bolna band karo"
            )
        ) {
            return "stop_speaking"
        }
        if (norm in setOf(
                "stop listening", "band karo listening", "turn off mic", "mic off"
            )
        ) {
            return "stop_listening"
        }
        if (norm in setOf("mute", "mute mic", "mute microphone", "mic mute")) {
            return "mute_mic"
        }
        return null
    }

    /**
     * Independent Microphone Mute/Unmute control.
     * - Muting stops live microphone input & hardware mic capture, updates mic status to Muted,
     *   and NEVER stops, pauses, or cancels active TTS speech or the avatar's Speaking lip-sync.
     * - Unmuting restores microphone readiness WITHOUT interrupting active TTS playback or
     *   re-triggering already completed voice recordings.
     */
    fun toggleMute(forceMute: Boolean? = null) {
        val current = _voiceState.value
        val targetMute = forceMute ?: !current.isMicrophoneMuted
        val isActivelySpeaking = current.isTtsPlaying || (current.isAssistantSpeaking && !current.isTtsPaused)
        val hasPausedSpeech = current.isTtsPaused
        if (targetMute) {
            resumeListenJob?.cancel()
            resumeListenJob = null
            stopSpeechRecognizer()
            if (current.transportMode == VoiceTransportMode.GEMINI_LIVE && current.isConnected) {
                wasLiveActiveBeforeMute = true
                if (!isActivelySpeaking) {
                    closeLiveSessionAsync()
                }
            }
            runCatching { audioManager.isMicrophoneMute = true }

            // Preserve SPEAKING or PAUSED TTS state untouched if assistant speech is open!
            if (!current.isAssistantSpeaking && !hasPausedSpeech) {
                lipSyncController.setExpression(AvatarExpression.IDLE, "Mic Muted")
            }

            _voiceState.value = current.copy(
                isMuted = true,
                isMicrophoneMuted = true,
                isListening = false,
                isMicrophoneRecording = false,
                isConnected = if (isActivelySpeaking) current.isConnected else false,
                micStatusLabel = when {
                    isActivelySpeaking -> "Muted (Speaking)"
                    hasPausedSpeech -> "Muted (Paused)"
                    else -> "Muted"
                },
                statusNote = when {
                    isActivelySpeaking -> "Microphone muted — assistant continues speaking."
                    hasPausedSpeech -> "Microphone muted — assistant voice remains paused."
                    else -> "Microphone muted — audio capture paused. Tap Unmute to resume."
                }
            )
        } else {
            runCatching { audioManager.isMicrophoneMute = false }
            val canResumeSpeechNow = !userManuallyStopped &&
                !isActivelySpeaking &&
                current.continuousConversationEnabled &&
                current.transportMode == VoiceTransportMode.FALLBACK_SPEECH_TTS &&
                activeRecognitionCallback != null &&
                hasMicrophonePermission()

            val shouldResumeLiveNow = !userManuallyStopped &&
                !isActivelySpeaking &&
                wasLiveActiveBeforeMute &&
                current.transportMode == VoiceTransportMode.GEMINI_LIVE &&
                hasMicrophonePermission()

            if (!isActivelySpeaking) {
                wasLiveActiveBeforeMute = false
            }

            _voiceState.value = current.copy(
                isMuted = false,
                isMicrophoneMuted = false,
                isListening = false,
                isMicrophoneRecording = false,
                micStatusLabel = when {
                    isActivelySpeaking && current.continuousConversationEnabled -> "Speaking (Mic Ready)"
                    isActivelySpeaking -> "Speaking..."
                    hasPausedSpeech -> "TTS Paused"
                    shouldResumeLiveNow -> "Connecting..."
                    canResumeSpeechNow -> "Resuming Mic..."
                    else -> "Standby"
                },
                statusNote = when {
                    isActivelySpeaking -> "Microphone unmuted — will listen automatically after speech finishes."
                    hasPausedSpeech -> "Microphone unmuted — assistant voice remains paused."
                    else -> "Microphone unmuted"
                }
            )
            // NEVER interrupt active or paused TTS when unmuting!
            if (shouldResumeLiveNow) {
                startLiveSession(current.activeVoiceId, lastLiveUserName)
            } else if (canResumeSpeechNow) {
                startSpeechRecognizerInternal(
                    languageTag = activeRecognitionLanguageTag,
                    continuous = true,
                    onResultText = activeRecognitionCallback!!
                )
            }
        }
    }

    fun stopAllVoice(resetTranscripts: Boolean = true) {
        userManuallyStopped = true
        wasLiveActiveBeforeMute = false
        resumeListenJob?.cancel()
        resumeListenJob = null
        ttsCadenceJob?.cancel()
        ttsCadenceJob = null
        closeLiveSessionAsync()
        stopSpeechRecognizer()
        interruptPlayback(resumeListeningIfContinuous = false)
        abandonAudioFocus()
        runCatching {
            audioManager.isMicrophoneMute = false
            audioManager.mode = AudioManager.MODE_NORMAL
        }
        lipSyncController.resetToIdle()
        _voiceState.value = _voiceState.value.copy(
            isConnected = false,
            isListening = false,
            isSpeaking = false,
            isMuted = false,
            isMicrophoneMuted = false,
            isMicrophoneRecording = false,
            isAssistantSpeaking = false,
            isTtsPlaying = false,
            isTtsPaused = false,
            isAvatarAnimating = false,
            continuousConversationEnabled = false,
            micStatusLabel = "Stopped",
            transportMode = VoiceTransportMode.IDLE,
            inputTranscript = if (resetTranscripts) "" else _voiceState.value.inputTranscript,
            outputTranscript = if (resetTranscripts) "" else _voiceState.value.outputTranscript,
            statusNote = "Voice stopped"
        )
        NyvoraAssistantService.stopIfIdle(context)
    }

    fun resetToStandby() {
        stopAllVoice(resetTranscripts = true)
        contextualRateMultiplier = 1.0f
        contextualPitchMultiplier = 1.0f
        contextualPauseAfterSentenceMs = 135L
        _voiceState.value = VoiceSessionState(activeVoiceId = _voiceState.value.activeVoiceId)
    }

    fun release() {
        stopAllVoice()
        ttsBackend.shutdown()
    }
}
