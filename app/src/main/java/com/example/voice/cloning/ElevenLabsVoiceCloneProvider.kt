package com.example.voice.cloning

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Real ElevenLabs Instant Voice Cloning (IVC) + Multilingual v2 TTS REST integration.
 * - Uses official documented endpoints:
 *   - GET    /v1/user                                      (key verification)
 *   - POST   /v1/voices/add                                (instant voice cloning)
 *   - POST   /v1/text-to-speech/{voice_id}?output_format=pcm_24000
 *   - DELETE /v1/voices/{voice_id}                         (profile deletion)
 * - Never fabricates voice IDs or simulates cloning with local pitch/speed tweaks.
 */
class ElevenLabsVoiceCloneProvider(
    private val baseUrl: String = "https://api.elevenlabs.io",
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .build()
) : CustomVoiceProvider {

    override val spec: VoiceCloneProviderSpec = VoiceCloneProviderSpec(
        id = CustomVoiceProviderRegistry.ID_ELEVENLABS,
        displayName = "ElevenLabs Instant Voice Cloning",
        description = "Creates a reusable custom voice ID from an authorized voice recording and synthesizes natural speech in English, Urdu, Hindi, Arabic, and 25+ other languages.",
        supportedLanguages = listOf("English", "Urdu (اردو)", "Hindi", "Arabic", "Spanish", "French", "German", "Turkish", "25+ more"),
        minDurationSec = 10,
        maxDurationSec = 300,
        recommendedDurationsSec = listOf(10, 20, 25, 30, 60),
        supportedFormats = listOf("wav", "mp3", "m4a", "aac", "ogg", "flac", "webm"),
        maxFileSizeBytes = 10L * 1024L * 1024L,
        retentionPolicySummary = "Uploaded voice samples are transmitted over HTTPS to ElevenLabs to build your voice model and remain in your ElevenLabs account until you tap Delete Custom Voice (which calls DELETE /v1/voices/{id}) or remove it from your ElevenLabs dashboard. NYVORA deletes local temporary recordings after processing.",
        modelId = "eleven_multilingual_v2",
        requiresApiKey = true,
        keyLabel = "ElevenLabs API Key (xi-api-key)"
    )

    override suspend fun verifyApiKey(apiKey: String): Result<String> = withContext(Dispatchers.IO) {
        val cleanKey = apiKey.trim()
        if (cleanKey.isBlank()) {
            return@withContext Result.failure(IllegalArgumentException("Enter your ElevenLabs API key first."))
        }
        try {
            val req = Request.Builder()
                .url("$baseUrl/v1/user")
                .header("xi-api-key", cleanKey)
                .get()
                .build()
            httpClient.newCall(req).execute().use { res ->
                val body = res.body?.string().orEmpty()
                if (!res.isSuccessful) {
                    return@withContext Result.failure(IllegalStateException(extractErrorMessage(res.code, body)))
                }
                val json = runCatching { JSONObject(body) }.getOrNull()
                val sub = json?.optJSONObject("subscription")
                val tier = sub?.optString("tier", "connected")?.replaceFirstChar { it.uppercase() } ?: "Connected"
                val used = sub?.optLong("character_count", 0L) ?: 0L
                val limit = sub?.optLong("character_limit", 0L) ?: 0L
                val summary = if (limit > 0L) {
                    "Verified ($tier • ${used}/${limit} chars used)"
                } else {
                    "Verified ($tier plan)"
                }
                Result.success(summary)
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            Result.failure(IllegalStateException("Network error verifying key: ${e.message ?: "unreachable"}", e))
        }
    }

    override suspend fun createVoiceProfile(
        apiKey: String,
        name: String,
        description: String,
        sampleFile: File,
        mimeType: String,
        removeBackgroundNoise: Boolean
    ): Result<String> = withContext(Dispatchers.IO) {
        val cleanKey = apiKey.trim()
        if (cleanKey.isBlank()) {
            return@withContext Result.failure(IllegalStateException("ElevenLabs API key is required to generate a custom voice."))
        }
        if (!sampleFile.exists() || sampleFile.length() == 0L) {
            return@withContext Result.failure(IllegalArgumentException("Voice sample file is missing or empty."))
        }

        try {
            val mediaType = mimeType.toMediaTypeOrNull() ?: "audio/mpeg".toMediaType()
            val body = MultipartBody.Builder()
                .setType(MultipartBody.FORM)
                .addFormDataPart("name", name.trim().ifBlank { "NYVORA Custom Voice" }.take(80))
                .addFormDataPart("description", description.trim().ifBlank { "User-authorized custom voice for NYVORA" }.take(300))
                .addFormDataPart("remove_background_noise", removeBackgroundNoise.toString())
                .addFormDataPart("files", sampleFile.name, sampleFile.asRequestBody(mediaType))
                .build()

            val req = Request.Builder()
                .url("$baseUrl/v1/voices/add")
                .header("xi-api-key", cleanKey)
                .post(body)
                .build()

            httpClient.newCall(req).execute().use { res ->
                val raw = res.body?.string().orEmpty()
                if (!res.isSuccessful) {
                    return@withContext Result.failure(IllegalStateException(extractErrorMessage(res.code, raw)))
                }
                val json = JSONObject(raw)
                val voiceId = json.optString("voice_id", "").trim()
                if (voiceId.isBlank()) {
                    return@withContext Result.failure(
                        IllegalStateException("Provider responded without a voice_id. Voice was NOT created.")
                    )
                }
                Result.success(voiceId)
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            Result.failure(IllegalStateException("Voice generation failed: ${e.message ?: "network error"}", e))
        }
    }

    override suspend fun synthesizeSpeech(
        apiKey: String,
        voiceId: String,
        text: String,
        languageCode: String,
        speed: Float,
        stability: Float,
        similarityBoost: Float
    ): Result<SynthesizedVoiceAudio> = withContext(Dispatchers.IO) {
        val cleanKey = apiKey.trim()
        val cleanVoiceId = voiceId.trim()
        val cleanText = text.trim()
        if (cleanKey.isBlank()) {
            return@withContext Result.failure(IllegalStateException("ElevenLabs API key is not configured."))
        }
        if (cleanVoiceId.isBlank()) {
            return@withContext Result.failure(IllegalArgumentException("No custom voice ID selected."))
        }
        if (cleanText.isBlank()) {
            return@withContext Result.failure(IllegalArgumentException("Text to synthesize is empty."))
        }

        try {
            val payload = JSONObject().apply {
                put("text", cleanText.take(2500))
                put("model_id", spec.modelId)
                put(
                    "voice_settings",
                    JSONObject().apply {
                        put("stability", stability.coerceIn(0f, 1f).toDouble())
                        put("similarity_boost", similarityBoost.coerceIn(0f, 1f).toDouble())
                        put("speed", speed.coerceIn(0.7f, 1.2f).toDouble())
                    }
                )
            }

            val req = Request.Builder()
                .url("$baseUrl/v1/text-to-speech/$cleanVoiceId?output_format=pcm_24000")
                .header("xi-api-key", cleanKey)
                .header("Accept", "audio/pcm")
                .header("Content-Type", "application/json")
                .post(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
                .build()

            httpClient.newCall(req).execute().use { res ->
                if (!res.isSuccessful) {
                    val errBody = res.body?.string().orEmpty()
                    return@withContext Result.failure(IllegalStateException(extractErrorMessage(res.code, errBody)))
                }
                val bytes = res.body?.bytes()
                if (bytes == null || bytes.size < 64) {
                    return@withContext Result.failure(IllegalStateException("Provider returned empty audio data."))
                }
                Result.success(
                    SynthesizedVoiceAudio(
                        pcmBytes = bytes,
                        sampleRateHz = 24_000,
                        providerId = spec.id,
                        voiceId = cleanVoiceId,
                        format = "pcm_24000"
                    )
                )
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            Result.failure(IllegalStateException("Custom speech synthesis failed: ${e.message ?: "network error"}", e))
        }
    }

    override suspend fun deleteVoiceProfile(apiKey: String, voiceId: String): Result<Unit> = withContext(Dispatchers.IO) {
        val cleanKey = apiKey.trim()
        val cleanVoiceId = voiceId.trim()
        if (cleanKey.isBlank()) {
            return@withContext Result.failure(IllegalStateException("API key is required to delete remote voice profile."))
        }
        if (cleanVoiceId.isBlank()) return@withContext Result.success(Unit)

        try {
            val req = Request.Builder()
                .url("$baseUrl/v1/voices/$cleanVoiceId")
                .header("xi-api-key", cleanKey)
                .delete()
                .build()
            httpClient.newCall(req).execute().use { res ->
                if (res.isSuccessful || res.code == 404) {
                    Result.success(Unit)
                } else {
                    val errBody = res.body?.string().orEmpty()
                    Result.failure(IllegalStateException(extractErrorMessage(res.code, errBody)))
                }
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            Result.failure(IllegalStateException("Failed to delete remote voice: ${e.message ?: "network error"}", e))
        }
    }

    private fun extractErrorMessage(code: Int, rawBody: String): String {
        val parsed = runCatching {
            val obj = JSONObject(rawBody)
            when (val detail = obj.opt("detail")) {
                is JSONObject -> detail.optString("message").ifBlank { detail.optString("status") }
                is String -> detail
                else -> obj.optString("error").ifBlank { obj.optString("message") }
            }
        }.getOrNull().orEmpty()

        return when {
            code == 401 -> "Unauthorized (401): Invalid ElevenLabs API key."
            code == 403 -> "Forbidden (403): Instant Voice Cloning may require a paid ElevenLabs plan or voices_write permission."
            code == 429 -> "Rate limit / quota reached (429): ${parsed.ifBlank { "Check your ElevenLabs character quota." }}"
            parsed.isNotBlank() -> "Provider error ($code): $parsed"
            else -> "Provider request failed with HTTP $code."
        }
    }
}
