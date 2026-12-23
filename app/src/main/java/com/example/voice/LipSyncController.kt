package com.example.voice

import com.example.core.common.ConversationalTone
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.abs
import kotlin.math.sin
import kotlin.math.sqrt

enum class AvatarExpression {
    IDLE,
    LISTENING,
    THINKING,
    SPEAKING,
    HAPPY,
    LAUGHING,
    EXCITED,
    SAD,
    SURPRISED,
    SERIOUS,
    ANGRY,
    FRUSTRATED,
    ERROR,
    PLAYFUL,
    EMPATHETIC,
    COMPASSIONATE,
    CONCERNED,
    CONFUSED,
    CURIOUS,
    CALM,
    CONFIDENT,
    THOUGHTFUL
}

enum class LipSyncSourceMode(val label: String) {
    INACTIVE("Inactive"),
    AUDIO_PCM_VISUALIZER("PCM16 RMS+ZCR Heuristic"),
    TIMED_PHONEME_CADENCE("Timed Text-Cadence Fallback")
}

enum class VisemeShape {
    REST,
    AA,
    EE,
    OO,
    MM,
    TH
}

enum class AvatarGestureCue {
    NONE,
    NOD_ATTENTIVE,
    HAND_EXPLAIN,
    CHEERFUL_WAVE,
    LAUGH_BOUNCE,
    GENTLE_COMFORT,
    SERIOUS_STEADY,
    THINKING_CHIN,
    ERROR_ALERT
}

/**
 * Contract describing the exact Rive / bone-rigged State Machine inputs if an external
 * rigged `.riv` asset matching the existing character is bundled under `res/raw/`.
 */
object RiveAvatarRigContract {
    const val STATE_MACHINE_NAME = "NyvoraCharacterSM"
    val REQUIRED_INPUTS = listOf(
        "emotionState (Number: 0=Idle..9=Error)",
        "isSpeaking (Boolean)",
        "mouthOpen (Number 0..1)",
        "visemeId (Number 0..5)",
        "gazeX (Number -1..1)",
        "gazeY (Number -1..1)",
        "blinkTrigger (Trigger)",
        "gestureId (Number)"
    )
    const val STATIC_FALLBACK_NOTICE =
        "2D Canvas facial overlay on static portrait (img_nyvora_avatar.jpg) — NOT a skeletal or 3D rig. Lip sync uses PCM16 RMS + zero-crossing rate heuristic approximation (not phoneme-exact visemes), falling back to timed text cadence when WAV synthesis is unavailable. Supply a rigged .riv file with $STATE_MACHINE_NAME for native skeletal animation."
}

data class AvatarVisualState(
    val expression: AvatarExpression = AvatarExpression.IDLE,
    val baseMoodExpression: AvatarExpression = AvatarExpression.IDLE,
    val mouthOpenness: Float = 0.0f, // 0f..1f driven by real audio RMS/Visualizer or timed cadence fallback
    val mouthWidth: Float = 0.5f, // 0.25f..0.95f shaped by viseme & emotion
    val visemeHint: String = "rest",
    val visemeShape: VisemeShape = VisemeShape.REST,
    val lipSyncSourceMode: LipSyncSourceMode = LipSyncSourceMode.INACTIVE,
    val gestureCue: AvatarGestureCue = AvatarGestureCue.NONE,
    val waveformLevels: List<Float> = List(24) { 0.08f },
    val isAudioSynced: Boolean = false,
    val isAnimating: Boolean = false,
    val isPaused: Boolean = false,
    val voiceEngineLabel: String = "Standby",
    val postureLean: Float = 0f, // -1f..1f head/shoulder tilt cue
    val eyeGazeX: Float = 0f, // -1f..1f
    val eyeGazeY: Float = 0f, // -1f..1f
    val rigNote: String = RiveAvatarRigContract.STATIC_FALLBACK_NOTICE
)

/**
 * Event-driven character animation & lip-sync controller.
 * - Maintains distinct emotional context (`baseMoodExpression`) across speech turns so Funny/Laughing,
 *   Happy, Sad, Serious, Angry, or Error expressions govern gestures/eyelids while speaking.
 * - Synchronizes mouth movement to real Android `Visualizer` PCM audio when available, explicitly
 *   reporting `TIMED_PHONEME_CADENCE` when falling back to timed spoken-text cadence.
 * - Microphone mute events NEVER clear active speaking animation while TTS is still playing.
 */
class LipSyncController {
    private val _state = MutableStateFlow(AvatarVisualState())
    val state: StateFlow<AvatarVisualState> = _state.asStateFlow()

    private var smoothedLevel = 0f

    @Volatile
    var lastHardwareSampleAtMs: Long = 0L
        private set

    fun setExpression(
        expression: AvatarExpression,
        voiceEngineLabel: String = _state.value.voiceEngineLabel
    ) {
        val isSpeaking = expression == AvatarExpression.SPEAKING
        val resetMouth = if (isSpeaking) _state.value.mouthOpenness else 0f
        val nextBaseMood = when (expression) {
            AvatarExpression.SPEAKING,
            AvatarExpression.LISTENING,
            AvatarExpression.THINKING -> _state.value.baseMoodExpression
            else -> expression
        }
        val activeMoodForMetrics = if (isSpeaking) nextBaseMood else expression

        val defaultWidth = when (activeMoodForMetrics) {
            AvatarExpression.LAUGHING, AvatarExpression.EXCITED -> 0.86f
            AvatarExpression.HAPPY, AvatarExpression.PLAYFUL, AvatarExpression.CONFIDENT -> 0.76f
            AvatarExpression.SURPRISED -> 0.36f
            AvatarExpression.ANGRY, AvatarExpression.FRUSTRATED, AvatarExpression.SERIOUS, AvatarExpression.CONCERNED -> 0.44f
            AvatarExpression.SAD, AvatarExpression.COMPASSIONATE, AvatarExpression.ERROR -> 0.40f
            AvatarExpression.CONFUSED -> 0.46f
            AvatarExpression.CURIOUS -> 0.58f
            AvatarExpression.CALM, AvatarExpression.THOUGHTFUL -> 0.52f
            else -> 0.54f
        }
        val lean = when (expression) {
            AvatarExpression.LISTENING, AvatarExpression.EMPATHETIC, AvatarExpression.COMPASSIONATE -> 0.65f
            AvatarExpression.CURIOUS -> 0.48f
            AvatarExpression.SURPRISED -> -0.35f
            AvatarExpression.PLAYFUL, AvatarExpression.HAPPY, AvatarExpression.LAUGHING -> 0.52f
            AvatarExpression.CONFIDENT -> 0.25f
            AvatarExpression.THINKING, AvatarExpression.THOUGHTFUL -> -0.55f
            AvatarExpression.CONFUSED -> -0.38f
            AvatarExpression.SAD -> -0.25f
            AvatarExpression.ANGRY, AvatarExpression.FRUSTRATED, AvatarExpression.SERIOUS -> 0.12f
            AvatarExpression.CALM -> 0.08f
            else -> 0f
        }
        val (gazeX, gazeY) = when (expression) {
            AvatarExpression.THINKING, AvatarExpression.THOUGHTFUL -> -0.55f to -0.45f
            AvatarExpression.CONFUSED -> 0.32f to -0.22f
            AvatarExpression.CURIOUS -> 0.24f to -0.10f
            AvatarExpression.SAD, AvatarExpression.COMPASSIONATE -> 0f to 0.35f
            AvatarExpression.LISTENING, AvatarExpression.SPEAKING, AvatarExpression.CONFIDENT, AvatarExpression.CALM -> 0f to 0f
            AvatarExpression.ERROR -> 0.25f to 0.1f
            else -> 0f to 0f
        }
        val gesture = when (expression) {
            AvatarExpression.LISTENING, AvatarExpression.CURIOUS -> AvatarGestureCue.NOD_ATTENTIVE
            AvatarExpression.THINKING, AvatarExpression.THOUGHTFUL, AvatarExpression.CONFUSED -> AvatarGestureCue.THINKING_CHIN
            AvatarExpression.LAUGHING -> AvatarGestureCue.LAUGH_BOUNCE
            AvatarExpression.HAPPY, AvatarExpression.EXCITED, AvatarExpression.PLAYFUL -> AvatarGestureCue.CHEERFUL_WAVE
            AvatarExpression.SAD, AvatarExpression.EMPATHETIC, AvatarExpression.COMPASSIONATE -> AvatarGestureCue.GENTLE_COMFORT
            AvatarExpression.SERIOUS, AvatarExpression.ANGRY, AvatarExpression.FRUSTRATED, AvatarExpression.CONFIDENT -> AvatarGestureCue.SERIOUS_STEADY
            AvatarExpression.ERROR -> AvatarGestureCue.ERROR_ALERT
            AvatarExpression.SPEAKING -> gestureForMood(nextBaseMood)
            else -> AvatarGestureCue.NONE
        }

        _state.value = _state.value.copy(
            expression = expression,
            baseMoodExpression = nextBaseMood,
            mouthOpenness = resetMouth,
            mouthWidth = defaultWidth,
            visemeShape = if (isSpeaking) _state.value.visemeShape else VisemeShape.REST,
            lipSyncSourceMode = if (isSpeaking) _state.value.lipSyncSourceMode else LipSyncSourceMode.INACTIVE,
            gestureCue = gesture,
            voiceEngineLabel = voiceEngineLabel,
            isAudioSynced = isSpeaking,
            isPaused = false,
            isAnimating = expression != AvatarExpression.IDLE,
            postureLean = lean,
            eyeGazeX = gazeX,
            eyeGazeY = gazeY
        )
    }

    /**
     * Updates the contextual mood (e.g., Laughing, Happy, Sad, Serious, Angry, Error) without
     * disrupting an ongoing SPEAKING state or mouth openness.
     */
    fun applyContextualMood(expression: AvatarExpression) {
        val current = _state.value
        if (current.expression == AvatarExpression.SPEAKING) {
            _state.value = current.copy(
                baseMoodExpression = expression,
                gestureCue = gestureForMood(expression)
            )
        } else {
            setExpression(expression)
        }
    }

    fun setSuggestedExpressionFromTone(tone: ConversationalTone, suggestedHint: String? = null) {
        val expr = when (suggestedHint?.uppercase()) {
            "LAUGHING" -> AvatarExpression.LAUGHING
            "PLAYFUL" -> AvatarExpression.PLAYFUL
            "HAPPY" -> AvatarExpression.HAPPY
            "EXCITED" -> AvatarExpression.EXCITED
            "SAD" -> AvatarExpression.SAD
            "SERIOUS" -> AvatarExpression.SERIOUS
            "ANGRY" -> AvatarExpression.ANGRY
            "FRUSTRATED" -> AvatarExpression.FRUSTRATED
            "ERROR" -> AvatarExpression.ERROR
            "EMPATHETIC" -> AvatarExpression.EMPATHETIC
            "COMPASSIONATE" -> AvatarExpression.COMPASSIONATE
            "CONCERNED" -> AvatarExpression.CONCERNED
            "CONFIDENT" -> AvatarExpression.CONFIDENT
            "THOUGHTFUL" -> AvatarExpression.THOUGHTFUL
            "THINKING" -> AvatarExpression.THINKING
            "SURPRISED" -> AvatarExpression.SURPRISED
            "CONFUSED" -> AvatarExpression.CONFUSED
            "CURIOUS" -> AvatarExpression.CURIOUS
            "CALM" -> AvatarExpression.CALM
            else -> when (tone) {
                ConversationalTone.HAPPY_APPRECIATIVE, ConversationalTone.ENCOURAGEMENT -> AvatarExpression.HAPPY
                ConversationalTone.EXCITED -> AvatarExpression.EXCITED
                ConversationalTone.HUMOR -> AvatarExpression.LAUGHING
                ConversationalTone.PLAYFUL -> AvatarExpression.PLAYFUL
                ConversationalTone.SAD_DISAPPOINTED -> AvatarExpression.SAD
                ConversationalTone.COMPASSION -> AvatarExpression.COMPASSIONATE
                ConversationalTone.CONCERN -> AvatarExpression.CONCERNED
                ConversationalTone.SURPRISE -> AvatarExpression.SURPRISED
                ConversationalTone.SERIOUS_TECHNICAL, ConversationalTone.URGENT, ConversationalTone.DISAGREEMENT -> AvatarExpression.SERIOUS
                ConversationalTone.ANGER -> AvatarExpression.ANGRY
                ConversationalTone.FRUSTRATED -> AvatarExpression.FRUSTRATED
                ConversationalTone.CONFUSED -> AvatarExpression.CONFUSED
                ConversationalTone.CONFIDENCE -> AvatarExpression.CONFIDENT
                ConversationalTone.THOUGHTFULNESS -> AvatarExpression.THOUGHTFUL
                ConversationalTone.CURIOSITY -> AvatarExpression.CURIOUS
                ConversationalTone.EMPATHY -> AvatarExpression.EMPATHETIC
                ConversationalTone.CALMNESS -> AvatarExpression.CALM
                ConversationalTone.NEUTRAL -> AvatarExpression.IDLE
            }
        }
        applyContextualMood(expr)
    }

    fun onSpeechPaused() {
        smoothedLevel = 0f
        val current = _state.value
        _state.value = current.copy(
            mouthOpenness = 0f,
            visemeHint = "paused",
            visemeShape = VisemeShape.REST,
            lipSyncSourceMode = LipSyncSourceMode.INACTIVE,
            waveformLevels = List(24) { 0.08f },
            isAudioSynced = false,
            isPaused = true,
            isAnimating = false
        )
    }

    fun onSpeechCompleted(preserveMoodBriefly: Boolean = false) {
        smoothedLevel = 0f
        val current = _state.value
        val nextExpr = if (preserveMoodBriefly && current.baseMoodExpression != AvatarExpression.IDLE) {
            current.baseMoodExpression
        } else {
            AvatarExpression.IDLE
        }
        _state.value = current.copy(
            expression = nextExpr,
            mouthOpenness = 0f,
            visemeHint = "rest",
            visemeShape = VisemeShape.REST,
            lipSyncSourceMode = LipSyncSourceMode.INACTIVE,
            gestureCue = if (nextExpr == AvatarExpression.IDLE) AvatarGestureCue.NONE else gestureForMood(nextExpr),
            waveformLevels = List(24) { 0.08f },
            isAudioSynced = false,
            isPaused = false,
            isAnimating = nextExpr != AvatarExpression.IDLE
        )
    }

    fun updateVisemeCueFromText(segment: String) {
        val trimmed = segment.trim()
        if (trimmed.isEmpty()) return
        val lower = trimmed.lowercase()
        val wideVowels = lower.count { it in setOf('a', 'e', 'i') }
        val roundVowels = lower.count { it in setOf('o', 'u') }
        val (hint, shape, targetWidth) = when {
            trimmed.endsWith("!") -> Triple("bright", VisemeShape.AA, 0.80f)
            trimmed.endsWith("?") -> Triple("open_curious", VisemeShape.AA, 0.64f)
            roundVowels > wideVowels -> Triple("round", VisemeShape.OO, 0.38f)
            wideVowels > 0 -> Triple("wide", VisemeShape.EE, 0.78f)
            else -> Triple("neutral", VisemeShape.MM, 0.54f)
        }
        _state.value = _state.value.copy(
            visemeHint = hint,
            visemeShape = shape,
            mouthWidth = targetWidth
        )
    }

    /**
     * Drives timed syllable/viseme cadence ONLY when hardware AudioSession Visualizer PCM
     * has not delivered live audio frames within 240ms. Never pretends to be phoneme-exact.
     */
    fun updateFromSpokenTextCadence(text: String, progressRatio: Float) {
        if (System.currentTimeMillis() - lastHardwareSampleAtMs < 240L) return
        if (text.isBlank()) return
        val idx = (progressRatio.coerceIn(0f, 1f) * (text.length - 1)).toInt()
        val ch = text[idx].lowercaseChar()
        val (targetAmp, hint, shape) = when {
            ch in setOf('.', '!', '?', ',', ';', ':', ' ') -> Triple(0.08f, "rest", VisemeShape.REST)
            ch in setOf('m', 'b', 'p') -> Triple(0.14f, "closed_labial", VisemeShape.MM)
            ch in setOf('f', 'v', 't', 'd', 's', 'z') -> Triple(0.40f, "dental", VisemeShape.TH)
            ch in setOf('o', 'u') -> Triple(0.68f, "round", VisemeShape.OO)
            ch in setOf('a') -> Triple(0.84f, "open_wide", VisemeShape.AA)
            ch in setOf('e', 'i') -> Triple(0.62f, "wide", VisemeShape.EE)
            ch.isLetter() -> Triple(0.45f + 0.24f * abs(sin(progressRatio * 24f)), "neutral", VisemeShape.AA)
            else -> Triple(0.22f, "neutral", VisemeShape.REST)
        }
        _state.value = _state.value.copy(
            visemeHint = hint,
            visemeShape = shape,
            lipSyncSourceMode = LipSyncSourceMode.TIMED_PHONEME_CADENCE
        )
        updateFromNormalizedAmplitude(targetAmp, isSpeaking = true, fromHardware = false)
    }

    fun updateFromPcm16Samples(
        pcmSamples: ShortArray,
        sampleRateHz: Int,
        isSpeaking: Boolean
    ) {
        if (!isSpeaking || pcmSamples.isEmpty()) {
            smoothedLevel = 0f
            _state.value = _state.value.copy(
                mouthOpenness = 0f,
                visemeHint = "rest",
                visemeShape = VisemeShape.REST,
                lipSyncSourceMode = LipSyncSourceMode.INACTIVE,
                waveformLevels = List(24) { 0.08f },
                isAudioSynced = false,
                isPaused = false
            )
            return
        }
        val analysis = PcmLipSyncAnalyzer.analyzePcm16Frame(pcmSamples, sampleRateHz)
        lastHardwareSampleAtMs = System.currentTimeMillis()
        if (analysis.isSilent) {
            smoothedLevel = (smoothedLevel * 0.2f).let { if (it < 0.03f) 0f else it }
            _state.value = _state.value.copy(
                mouthOpenness = smoothedLevel,
                visemeHint = "rest",
                visemeShape = VisemeShape.REST,
                lipSyncSourceMode = LipSyncSourceMode.AUDIO_PCM_VISUALIZER,
                waveformLevels = (_state.value.waveformLevels.drop(1) + 0.08f),
                isAudioSynced = true,
                isPaused = false,
                isAnimating = true
            )
            return
        }

        val hint = when (analysis.visemeShape) {
            VisemeShape.AA -> "open_wide"
            VisemeShape.OO -> "round"
            VisemeShape.EE -> "wide"
            VisemeShape.TH -> "dental"
            VisemeShape.MM -> "closed_labial"
            VisemeShape.REST -> "rest"
        }
        _state.value = _state.value.copy(
            visemeHint = hint,
            visemeShape = analysis.visemeShape,
            isPaused = false
        )
        updateFromNormalizedAmplitude(analysis.normalizedAmplitude, isSpeaking = true, fromHardware = true)
    }

    fun updateFromPcmBytes(pcmSamples: ByteArray, isSpeaking: Boolean) {
        if (pcmSamples.isEmpty()) return
        var sumSquares = 0.0
        val count = pcmSamples.size.coerceAtMost(1024)
        for (i in 0 until count) {
            val normalized = (pcmSamples[i].toInt() and 0xFF) - 128
            sumSquares += (normalized * normalized).toDouble()
        }
        val rms = sqrt(sumSquares / count.coerceAtLeast(1)) / 90.0
        val raw = rms.toFloat().coerceIn(0f, 1f)
        val gated = if (raw < 0.035f) 0f else raw
        updateFromNormalizedAmplitude(gated, isSpeaking, fromHardware = true)
    }

    fun updateFromNormalizedAmplitude(
        rawAmplitude: Float,
        isSpeaking: Boolean,
        fromHardware: Boolean = true
    ) {
        if (fromHardware) {
            lastHardwareSampleAtMs = System.currentTimeMillis()
        }
        val clamped = rawAmplitude.coerceIn(0f, 1f)
        smoothedLevel = if (clamped == 0f) {
            (smoothedLevel * 0.25f).let { if (it < 0.025f) 0f else it }
        } else {
            smoothedLevel * 0.35f + clamped * 0.65f
        }

        val currentBars = _state.value.waveformLevels
        val shifted = currentBars.drop(1) + (0.08f + smoothedLevel * 0.92f).coerceIn(0.08f, 1f)
        val shaped = shifted.mapIndexed { idx, value ->
            val centerDist = abs(idx - (shifted.size / 2f)) / (shifted.size / 2f)
            (value * (1f - centerDist * 0.35f)).coerceIn(0.06f, 1f)
        }

        val nextMode = when {
            !isSpeaking -> LipSyncSourceMode.INACTIVE
            fromHardware -> LipSyncSourceMode.AUDIO_PCM_VISUALIZER
            else -> LipSyncSourceMode.TIMED_PHONEME_CADENCE
        }

        _state.value = _state.value.copy(
            mouthOpenness = if (isSpeaking) smoothedLevel else 0f,
            mouthWidth = if (isSpeaking) (_state.value.mouthWidth * 0.65f + (0.44f + smoothedLevel * 0.42f) * 0.35f) else _state.value.mouthWidth,
            lipSyncSourceMode = nextMode,
            waveformLevels = shaped,
            isAudioSynced = isSpeaking,
            isPaused = false,
            isAnimating = isSpeaking || _state.value.expression != AvatarExpression.IDLE
        )
    }

    fun setEyeGaze(gazeX: Float, gazeY: Float) {
        _state.value = _state.value.copy(
            eyeGazeX = gazeX.coerceIn(-1f, 1f),
            eyeGazeY = gazeY.coerceIn(-1f, 1f)
        )
    }

    fun resetToIdle() {
        smoothedLevel = 0f
        _state.value = AvatarVisualState(
            expression = AvatarExpression.IDLE,
            baseMoodExpression = AvatarExpression.IDLE,
            mouthOpenness = 0f,
            mouthWidth = 0.5f,
            visemeHint = "rest",
            visemeShape = VisemeShape.REST,
            lipSyncSourceMode = LipSyncSourceMode.INACTIVE,
            gestureCue = AvatarGestureCue.NONE,
            waveformLevels = List(24) { 0.08f },
            isAudioSynced = false,
            isAnimating = false,
            isPaused = false,
            voiceEngineLabel = "Standby",
            postureLean = 0f
        )
    }

    private fun gestureForMood(mood: AvatarExpression): AvatarGestureCue = when (mood) {
        AvatarExpression.LAUGHING -> AvatarGestureCue.LAUGH_BOUNCE
        AvatarExpression.HAPPY, AvatarExpression.EXCITED, AvatarExpression.PLAYFUL -> AvatarGestureCue.CHEERFUL_WAVE
        AvatarExpression.SAD, AvatarExpression.EMPATHETIC, AvatarExpression.COMPASSIONATE -> AvatarGestureCue.GENTLE_COMFORT
        AvatarExpression.SERIOUS, AvatarExpression.ANGRY, AvatarExpression.FRUSTRATED, AvatarExpression.CONFIDENT -> AvatarGestureCue.SERIOUS_STEADY
        AvatarExpression.ERROR -> AvatarGestureCue.ERROR_ALERT
        AvatarExpression.CONFUSED, AvatarExpression.THOUGHTFUL -> AvatarGestureCue.THINKING_CHIN
        AvatarExpression.CURIOUS -> AvatarGestureCue.NOD_ATTENTIVE
        else -> AvatarGestureCue.HAND_EXPLAIN
    }
}
