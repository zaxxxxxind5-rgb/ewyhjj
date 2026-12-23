package com.example.voice.cloning

import java.io.File
import java.util.UUID

/**
 * Persisted metadata for an authorized custom voice profile returned by a real voice provider.
 * Raw uploaded audio is never stored permanently here — only the provider's confirmed voice ID.
 */
data class CustomVoiceProfile(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val providerId: String,
    val providerVoiceId: String,
    val languageHint: String = "multilingual", // "en", "ur", "multilingual"
    val sampleDurationMs: Long = 0L,
    val sampleFormat: String = "",
    val consentConfirmedAtMs: Long = 0L,
    val createdAtMs: Long = System.currentTimeMillis(),
    val isVerified: Boolean = false
)

data class VoiceCloneProviderSpec(
    val id: String,
    val displayName: String,
    val description: String,
    val supportedLanguages: List<String>,
    val minDurationSec: Int,
    val maxDurationSec: Int,
    val recommendedDurationsSec: List<Int>,
    val supportedFormats: List<String>,
    val maxFileSizeBytes: Long,
    val retentionPolicySummary: String,
    val modelId: String,
    val requiresApiKey: Boolean = true,
    val keyLabel: String = "API Key"
)

data class AudioSampleValidationResult(
    val isValid: Boolean,
    val durationMs: Long = 0L,
    val formatExt: String = "",
    val mimeType: String = "",
    val sizeBytes: Long = 0L,
    val errorMessage: String? = null,
    val note: String? = null
) {
    val durationSeconds: Int get() = (durationMs / 1000L).toInt()
}

sealed interface VoiceCloneUiPhase {
    data object Idle : VoiceCloneUiPhase
    data class Validating(val label: String) : VoiceCloneUiPhase
    data class Processing(val label: String) : VoiceCloneUiPhase
    data class Testing(val languageLabel: String) : VoiceCloneUiPhase
    data class Success(val message: String) : VoiceCloneUiPhase
    data class Error(val message: String) : VoiceCloneUiPhase
}

/**
 * Raw synthesized audio returned by a custom voice provider.
 * Typically 16-bit signed little-endian mono PCM matching [sampleRateHz].
 */
data class SynthesizedVoiceAudio(
    val pcmBytes: ByteArray,
    val sampleRateHz: Int = 24_000,
    val providerId: String,
    val voiceId: String,
    val format: String = "pcm_24000"
)

/**
 * Modular interface for authorized third-party voice-cloning and custom-voice TTS providers.
 * Implementations must call real provider APIs and never simulate cloning via pitch/speed tweaks.
 */
interface CustomVoiceProvider {
    val spec: VoiceCloneProviderSpec

    /** Verifies the user's API key against the provider without consuming synthesis credits. */
    suspend fun verifyApiKey(apiKey: String): Result<String>

    /** Uploads an authorized voice sample and returns the provider's real generated voice ID. */
    suspend fun createVoiceProfile(
        apiKey: String,
        name: String,
        description: String,
        sampleFile: File,
        mimeType: String,
        removeBackgroundNoise: Boolean = true
    ): Result<String>

    /** Synthesizes real speech audio using the provider's confirmed custom voice ID. */
    suspend fun synthesizeSpeech(
        apiKey: String,
        voiceId: String,
        text: String,
        languageCode: String = "en",
        speed: Float = 1.0f,
        stability: Float = 0.5f,
        similarityBoost: Float = 0.78f
    ): Result<SynthesizedVoiceAudio>

    /** Permanently deletes a custom voice profile from the external provider. */
    suspend fun deleteVoiceProfile(apiKey: String, voiceId: String): Result<Unit>
}

object CustomVoiceProviderRegistry {
    const val ID_ELEVENLABS = "elevenlabs_ivc"

    private val providers: List<CustomVoiceProvider> = listOf(
        ElevenLabsVoiceCloneProvider()
    )

    fun allProviders(): List<CustomVoiceProvider> = providers

    fun findById(id: String): CustomVoiceProvider =
        providers.firstOrNull { it.spec.id == id } ?: providers.first()
}
