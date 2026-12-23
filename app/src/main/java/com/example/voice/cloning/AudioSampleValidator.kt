package com.example.voice.cloning

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import java.io.File
import java.util.Locale

/**
 * Validates user-recorded or uploaded audio samples for custom voice generation.
 * Accepts short and standard durations (10s, 20s, 25s, 30s, 60s, up to provider max)
 * without imposing an artificial 60-second minimum.
 */
object AudioSampleValidator {

    val SUPPORTED_EXTENSIONS = setOf("wav", "mp3", "m4a", "aac", "ogg", "flac", "webm")

    val EXTENSION_TO_MIME = mapOf(
        "wav" to "audio/wav",
        "mp3" to "audio/mpeg",
        "m4a" to "audio/mp4",
        "aac" to "audio/aac",
        "ogg" to "audio/ogg",
        "flac" to "audio/flac",
        "webm" to "audio/webm"
    )

    /**
     * Copies a picked SAF audio [Uri] into app-private cache (zero broad storage permissions needed).
     */
    fun copyUriToPrivateCache(context: Context, uri: Uri, maxBytes: Long): Result<Pair<File, String>> = runCatching {
        val resolver = context.contentResolver
        val displayName = resolveDisplayName(context, uri)
        val mime = resolver.getType(uri).orEmpty()
        val ext = inferExtension(displayName, mime).ifBlank { "m4a" }
        require(ext in SUPPORTED_EXTENSIONS) {
            "Unsupported audio format (.$ext). Use WAV, MP3, M4A, AAC, OGG, FLAC, or WebM."
        }

        val dir = File(context.cacheDir, "nyvora_voice_samples").apply { mkdirs() }
        val target = File(dir, "sample_${System.currentTimeMillis()}.$ext")
        var total = 0L
        resolver.openInputStream(uri)?.use { input ->
            target.outputStream().use { output ->
                val buf = ByteArray(16 * 1024)
                while (true) {
                    val read = input.read(buf)
                    if (read <= 0) break
                    total += read
                    if (total > maxBytes) {
                        output.close()
                        runCatching { target.delete() }
                        error("Audio file exceeds the ${maxBytes / (1024 * 1024)} MB provider limit.")
                    }
                    output.write(buf, 0, read)
                }
            }
        } ?: error("Could not read the selected audio file.")

        if (total == 0L) {
            runCatching { target.delete() }
            error("The selected audio file is empty.")
        }
        val resolvedMime = EXTENSION_TO_MIME[ext] ?: mime.ifBlank { "audio/mpeg" }
        target to resolvedMime
    }

    /**
     * Validates an audio file against provider duration, format, and size rules.
     * Supports injecting [durationOverrideMs] for pure JVM / Robolectric unit tests.
     */
    fun validateSampleFile(
        file: File,
        spec: VoiceCloneProviderSpec,
        durationOverrideMs: Long? = null
    ): AudioSampleValidationResult {
        if (!file.exists() || !file.isFile) {
            return AudioSampleValidationResult(
                isValid = false,
                errorMessage = "Audio file was not found. Record or upload a sample again."
            )
        }
        val sizeBytes = file.length()
        if (sizeBytes <= 0L) {
            return AudioSampleValidationResult(
                isValid = false,
                errorMessage = "Audio sample is empty. Please record or pick a valid file."
            )
        }
        if (sizeBytes > spec.maxFileSizeBytes) {
            val maxMb = spec.maxFileSizeBytes / (1024 * 1024)
            return AudioSampleValidationResult(
                isValid = false,
                sizeBytes = sizeBytes,
                errorMessage = "File is too large (${sizeBytes / 1024} KB). Maximum allowed is ${maxMb} MB."
            )
        }

        val ext = file.extension.lowercase(Locale.ROOT)
        if (ext !in spec.supportedFormats) {
            return AudioSampleValidationResult(
                isValid = false,
                formatExt = ext,
                sizeBytes = sizeBytes,
                errorMessage = "Unsupported format '.$ext'. Supported formats: ${spec.supportedFormats.joinToString { it.uppercase(Locale.ROOT) }}."
            )
        }

        val durationMs = durationOverrideMs ?: extractDurationMs(file)
        if (durationMs <= 0L) {
            return AudioSampleValidationResult(
                isValid = false,
                formatExt = ext,
                mimeType = EXTENSION_TO_MIME[ext] ?: "audio/mpeg",
                sizeBytes = sizeBytes,
                errorMessage = "Could not read audio duration. The file may be corrupted or use an unsupported codec."
            )
        }

        val minMs = spec.minDurationSec * 1000L
        val maxMs = spec.maxDurationSec * 1000L
        if (durationMs < minMs) {
            return AudioSampleValidationResult(
                isValid = false,
                durationMs = durationMs,
                formatExt = ext,
                mimeType = EXTENSION_TO_MIME[ext] ?: "audio/mpeg",
                sizeBytes = sizeBytes,
                errorMessage = "Sample is too short (${durationMs / 1000L}s). Record at least ${spec.minDurationSec} seconds of clear speech."
            )
        }
        if (durationMs > maxMs) {
            return AudioSampleValidationResult(
                isValid = false,
                durationMs = durationMs,
                formatExt = ext,
                mimeType = EXTENSION_TO_MIME[ext] ?: "audio/mpeg",
                sizeBytes = sizeBytes,
                errorMessage = "Sample is too long (${durationMs / 1000L}s). Maximum duration is ${spec.maxDurationSec} seconds."
            )
        }

        val note = when {
            durationMs < 20_000L -> "Accepted (${durationMs / 1000L}s). Clear, quiet speech works well; 25–60s gives richer voice detail."
            durationMs <= 65_000L -> "Great duration (${durationMs / 1000L}s) for instant voice cloning."
            else -> "Accepted (${durationMs / 1000L}s). Long samples will take slightly longer to upload."
        }

        return AudioSampleValidationResult(
            isValid = true,
            durationMs = durationMs,
            formatExt = ext,
            mimeType = EXTENSION_TO_MIME[ext] ?: "audio/mpeg",
            sizeBytes = sizeBytes,
            note = note
        )
    }

    fun deleteSampleFile(file: File?) {
        if (file == null) return
        runCatching { if (file.exists()) file.delete() }
    }

    fun clearSampleCache(context: Context) {
        runCatching {
            val dir = File(context.cacheDir, "nyvora_voice_samples")
            dir.listFiles()?.forEach { runCatching { it.delete() } }
        }
    }

    private fun extractDurationMs(file: File): Long {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(file.absolutePath)
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
        } catch (_: Throwable) {
            0L
        } finally {
            runCatching { retriever.release() }
        }
    }

    private fun resolveDisplayName(context: Context, uri: Uri): String {
        return runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst()) cursor.getString(0) else null
                }
        }.getOrNull() ?: uri.lastPathSegment.orEmpty()
    }

    private fun inferExtension(displayName: String, mimeType: String): String {
        val fromName = displayName.substringAfterLast('.', "").lowercase(Locale.ROOT)
        if (fromName in SUPPORTED_EXTENSIONS) return fromName
        return when (mimeType.lowercase(Locale.ROOT)) {
            "audio/wav", "audio/x-wav", "audio/wave" -> "wav"
            "audio/mpeg", "audio/mp3" -> "mp3"
            "audio/mp4", "audio/m4a", "audio/x-m4a" -> "m4a"
            "audio/aac" -> "aac"
            "audio/ogg", "application/ogg" -> "ogg"
            "audio/flac", "audio/x-flac" -> "flac"
            "audio/webm" -> "webm"
            else -> ""
        }
    }
}
