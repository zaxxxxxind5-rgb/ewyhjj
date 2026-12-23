package com.example.core.media

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.util.Log
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.AspectRatio
import com.google.firebase.ai.type.ImageConfig
import com.google.firebase.ai.type.ImagePart
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.ResponseModality
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

enum class MediaAspectOption(val label: String, val ratio: AspectRatio) {
    SQUARE("1:1", AspectRatio.SQUARE_1x1),
    LANDSCAPE("16:9", AspectRatio.LANDSCAPE_16x9),
    PORTRAIT("9:16", AspectRatio.PORTRAIT_9x16)
}

sealed interface ImageStudioUiState {
    data object Idle : ImageStudioUiState
    data class Loading(val statusText: String) : ImageStudioUiState
    data class Success(
        val bitmap: Bitmap,
        val prompt: String,
        val modelUsed: String,
        val usedReferenceImage: Boolean,
        val savedUri: String? = null
    ) : ImageStudioUiState
    data class Error(val message: String, val retryPrompt: String? = null) : ImageStudioUiState
}

data class VideoMetadataReport(
    val displayName: String,
    val sizeBytes: Long,
    val durationMs: Long,
    val width: Int,
    val height: Int,
    val mimeType: String,
    val bitrateBps: Long,
    val eligibleForInlineAi: Boolean
) {
    val sizeMb: Double get() = sizeBytes / (1024.0 * 1024.0)
    val durationFormatted: String
        get() {
            val totalSec = (durationMs / 1000L).coerceAtLeast(0L)
            return "%d:%02d".format(totalSec / 60L, totalSec % 60L)
        }
}

sealed interface VideoAnalysisUiState {
    data object Idle : VideoAnalysisUiState
    data class Analyzing(val message: String) : VideoAnalysisUiState
    data class Success(val summary: String, val metadata: VideoMetadataReport) : VideoAnalysisUiState
    data class Error(val message: String) : VideoAnalysisUiState
}

sealed interface ImageAnalysisUiState {
    data object Idle : ImageAnalysisUiState
    data class Analyzing(val message: String) : ImageAnalysisUiState
    data class Success(val summary: String) : ImageAnalysisUiState
    data class Error(val message: String) : ImageAnalysisUiState
}

sealed interface AudioAnalysisUiState {
    data object Idle : AudioAnalysisUiState
    data class Analyzing(val message: String) : AudioAnalysisUiState
    data class Success(
        val summary: String,
        val displayName: String,
        val sizeBytes: Long,
        val mimeType: String
    ) : AudioAnalysisUiState
    data class Error(val message: String) : AudioAnalysisUiState
}

/**
 * Modular Image Generation & Video Processing engine backed by Firebase AI Logic.
 * - Image Generation uses `gemini-nano-banana-2.1` (ResponseModality.IMAGE) with 60s timeout.
 * - Strict anti-mock guarantee: errors/quota/Blaze limits are always surfaced verbatim;
 *   never generates procedural Canvas placeholders or fake outputs.
 * - Video metadata extraction runs locally via MediaMetadataRetriever; inline AI video
 *   analysis enforces the 20MB limit; cloud video generation (e.g. Veo) is honestly
 *   reported as unavailable without a connected external video-gen API.
 */
class MediaStudioEngine(
    private val context: Context
) {
    companion object {
        private const val TAG = "MediaStudioEngine"
        const val IMAGE_MODEL_NAME = "gemini-nano-banana-2.1"
        const val VIDEO_ANALYSIS_MODEL_NAME = "gemini-4-hydrogen"
        const val MAX_INLINE_MEDIA_BYTES = 20L * 1024L * 1024L // 20 MB Firebase AI inline cap
        private const val IMAGE_TIMEOUT_MS = 60_000L
        private const val VIDEO_ANALYSIS_TIMEOUT_MS = 45_000L

        fun validateImagePrompt(prompt: String): String? {
            val trimmed = prompt.trim()
            if (trimmed.isEmpty()) return "Please enter a clear image prompt."
            if (trimmed.length < 3) return "Prompt is too short — describe the scene, subject, or edit."
            return null
        }
    }

    private fun buildImageModel(aspect: MediaAspectOption): GenerativeModel {
        val config = generationConfig {
            responseModalities = listOf(ResponseModality.IMAGE)
            imageConfig = ImageConfig.builder()
                .setAspectRatio(aspect.ratio)
                .build()
        }
        return Firebase.ai.generativeModel(
            modelName = IMAGE_MODEL_NAME,
            generationConfig = config
        )
    }

    private val videoSummaryModel: GenerativeModel by lazy {
        Firebase.ai.generativeModel(
            modelName = VIDEO_ANALYSIS_MODEL_NAME,
            generationConfig = generationConfig {
                thinkingConfig = thinkingConfig { thinkingLevel = ThinkingLevel.LOW }
            }
        )
    }

    suspend fun generateOrEditImage(
        prompt: String,
        aspect: MediaAspectOption,
        referenceBitmap: Bitmap? = null
    ): ImageStudioUiState {
        validateImagePrompt(prompt)?.let { return ImageStudioUiState.Error(it, prompt) }
        val cleanPrompt = prompt.trim()
        return try {
            val model = buildImageModel(aspect)
            val bitmap = withTimeout(IMAGE_TIMEOUT_MS) {
                val response = if (referenceBitmap != null) {
                    model.generateContent(
                        content {
                            image(referenceBitmap)
                            text(cleanPrompt)
                        }
                    )
                } else {
                    model.generateContent(cleanPrompt)
                }
                response.candidates.firstOrNull()
                    ?.content?.parts?.filterIsInstance<ImagePart>()
                    ?.firstOrNull()
                    ?.image
            }
            if (bitmap != null) {
                ImageStudioUiState.Success(
                    bitmap = bitmap,
                    prompt = cleanPrompt,
                    modelUsed = IMAGE_MODEL_NAME,
                    usedReferenceImage = referenceBitmap != null
                )
            } else {
                ImageStudioUiState.Error(
                    message = "Model ($IMAGE_MODEL_NAME) returned no image output. Verify Firebase Blaze plan, quota, and App Check status.",
                    retryPrompt = cleanPrompt
                )
            }
        } catch (e: TimeoutCancellationException) {
            ImageStudioUiState.Error("Image generation timed out after 60 seconds. Please retry.", cleanPrompt)
        } catch (e: QuotaExceededException) {
            ImageStudioUiState.Error(
                "Quota exceeded or Firebase Blaze billing is required for $IMAGE_MODEL_NAME. ${e.localizedMessage.orEmpty()}".trim(),
                cleanPrompt
            )
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            Log.e(TAG, "Image generation failed", e)
            ImageStudioUiState.Error(
                message = "Image generation failed: ${e.localizedMessage ?: e.javaClass.simpleName}. (Requires Firebase AI Logic Blaze plan & valid App Check.)",
                retryPrompt = cleanPrompt
            )
        }
    }

    suspend fun saveBitmapToGallery(bitmap: Bitmap, labelHint: String): Result<Uri> = withContext(Dispatchers.IO) {
        runCatching {
            val safeName = "NYVORA_${labelHint.take(24).replace(Regex("[^a-zA-Z0-9_]"), "_")}_${System.currentTimeMillis()}.png"
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, safeName)
                put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/NYVORA")
                    put(MediaStore.Images.Media.IS_PENDING, 1)
                }
            }
            val resolver = context.contentResolver
            val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                ?: throw IllegalStateException("Could not create MediaStore entry.")
            resolver.openOutputStream(uri)?.use { out ->
                if (!bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)) {
                    throw IllegalStateException("Failed compressing PNG bitmap.")
                }
            } ?: throw IllegalStateException("Could not open MediaStore output stream.")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                values.clear()
                values.put(MediaStore.Images.Media.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
            }
            uri
        }
    }

    suspend fun inspectVideoMetadata(uri: Uri): Result<VideoMetadataReport> = withContext(Dispatchers.IO) {
        runCatching {
            val resolver = context.contentResolver
            var name = "selected_video"
            var sizeBytes = 0L
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    val nameIdx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val sizeIdx = c.getColumnIndex(OpenableColumns.SIZE)
                    if (nameIdx >= 0) name = c.getString(nameIdx) ?: name
                    if (sizeIdx >= 0) sizeBytes = c.getLong(sizeIdx)
                }
            }
            val mimeType = resolver.getType(uri) ?: "video/mp4"
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(context, uri)
                val durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
                val width = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
                val height = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
                val bitrate = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)?.toLongOrNull() ?: 0L
                VideoMetadataReport(
                    displayName = name,
                    sizeBytes = sizeBytes,
                    durationMs = durationMs,
                    width = width,
                    height = height,
                    mimeType = mimeType,
                    bitrateBps = bitrate,
                    eligibleForInlineAi = sizeBytes <= MAX_INLINE_MEDIA_BYTES
                )
            } finally {
                runCatching { retriever.release() }
            }
        }
    }

    private fun readBytesBounded(input: java.io.InputStream, maxBytes: Long): ByteArray? {
        val buffer = ByteArray(16 * 1024)
        val out = java.io.ByteArrayOutputStream()
        var total = 0L
        while (true) {
            val read = input.read(buffer)
            if (read <= 0) break
            total += read
            if (total > maxBytes) return null
            out.write(buffer, 0, read)
        }
        return out.toByteArray()
    }

    suspend fun summarizeVideo(uri: Uri, userQuestion: String, metadata: VideoMetadataReport): VideoAnalysisUiState {
        if (metadata.sizeBytes > MAX_INLINE_MEDIA_BYTES) {
            return VideoAnalysisUiState.Error(
                "Video is %.1f MB — exceeds the 20 MB inline analysis cap. Trim or pick a shorter clip to analyze with AI.".format(metadata.sizeMb)
            )
        }
        return try {
            var exceededLimit = false
            val bytes = withContext(Dispatchers.IO) {
                context.contentResolver.openInputStream(uri)?.use { stream ->
                    readBytesBounded(stream, MAX_INLINE_MEDIA_BYTES).also {
                        if (it == null) exceededLimit = true
                    }
                }
            }
            if (exceededLimit) {
                return VideoAnalysisUiState.Error("Video exceeds the 20 MB inline analysis limit.")
            }
            if (bytes == null || bytes.isEmpty()) {
                return VideoAnalysisUiState.Error("Could not read video stream from Android Photo Picker.")
            }
            val prompt = content {
                inlineData(bytes, metadata.mimeType)
                text(userQuestion.trim().ifBlank { "Summarize what happens in this video, any visible text, and key takeaways." })
            }
            val text = withTimeout(VIDEO_ANALYSIS_TIMEOUT_MS) {
                val sb = StringBuilder()
                videoSummaryModel.generateContentStream(prompt).collect { chunk ->
                    chunk.text?.let { sb.append(it) }
                }
                sb.toString().trim()
            }
            if (text.isBlank()) {
                VideoAnalysisUiState.Error("Model returned an empty video summary.")
            } else {
                VideoAnalysisUiState.Success(text, metadata)
            }
        } catch (e: TimeoutCancellationException) {
            VideoAnalysisUiState.Error("Video analysis timed out after 45 seconds.")
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            Log.e(TAG, "Video analysis failed", e)
            VideoAnalysisUiState.Error("Video analysis failed: ${e.localizedMessage ?: e.javaClass.simpleName}")
        }
    }

    suspend fun analyzeImage(bitmap: Bitmap, userQuestion: String): ImageAnalysisUiState {
        return try {
            val question = userQuestion.trim().ifBlank {
                "Describe this image clearly, including any visible text, objects, layout, or technical details."
            }
            val prompt = content {
                image(bitmap)
                text(question)
            }
            val text = withTimeout(VIDEO_ANALYSIS_TIMEOUT_MS) {
                val sb = StringBuilder()
                videoSummaryModel.generateContentStream(prompt).collect { chunk ->
                    chunk.text?.let { sb.append(it) }
                }
                sb.toString().trim()
            }
            if (text.isBlank()) {
                ImageAnalysisUiState.Error("Model returned an empty image analysis.")
            } else {
                ImageAnalysisUiState.Success(text)
            }
        } catch (e: TimeoutCancellationException) {
            ImageAnalysisUiState.Error("Image analysis timed out after 45 seconds.")
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            Log.e(TAG, "Image analysis failed", e)
            ImageAnalysisUiState.Error("Image analysis failed: ${e.localizedMessage ?: e.javaClass.simpleName}")
        }
    }

    suspend fun analyzeAudio(uri: Uri, userQuestion: String): AudioAnalysisUiState {
        return try {
            var displayName = "selected_audio"
            var sizeBytes = 0L
            val resolver = context.contentResolver
            withContext(Dispatchers.IO) {
                resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
                    if (c.moveToFirst()) {
                        val nameIdx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        val sizeIdx = c.getColumnIndex(OpenableColumns.SIZE)
                        if (nameIdx >= 0) displayName = c.getString(nameIdx) ?: displayName
                        if (sizeIdx >= 0) sizeBytes = c.getLong(sizeIdx)
                    }
                }
            }
            if (sizeBytes > MAX_INLINE_MEDIA_BYTES) {
                val mb = sizeBytes / (1024.0 * 1024.0)
                return AudioAnalysisUiState.Error(
                    "Audio file is %.1f MB — exceeds the 20 MB inline analysis cap. Select a shorter clip.".format(mb)
                )
            }
            val mimeType = resolver.getType(uri)?.takeIf { it.startsWith("audio/") } ?: "audio/mpeg"
            var exceededLimit = false
            val bytes = withContext(Dispatchers.IO) {
                resolver.openInputStream(uri)?.use { stream ->
                    readBytesBounded(stream, MAX_INLINE_MEDIA_BYTES).also {
                        if (it == null) exceededLimit = true
                    }
                }
            }
            if (exceededLimit) {
                return AudioAnalysisUiState.Error("Audio exceeds the 20 MB inline analysis limit.")
            }
            if (bytes == null || bytes.isEmpty()) {
                return AudioAnalysisUiState.Error("Could not read audio stream from selected document.")
            }
            val effectiveSize = if (sizeBytes > 0L) sizeBytes else bytes.size.toLong()
            val question = userQuestion.trim().ifBlank {
                "Transcribe key speech and summarize the main points, tone cues, and action items in this audio."
            }
            val prompt = content {
                inlineData(bytes, mimeType)
                text(question)
            }
            val text = withTimeout(VIDEO_ANALYSIS_TIMEOUT_MS) {
                val sb = StringBuilder()
                videoSummaryModel.generateContentStream(prompt).collect { chunk ->
                    chunk.text?.let { sb.append(it) }
                }
                sb.toString().trim()
            }
            if (text.isBlank()) {
                AudioAnalysisUiState.Error("Model returned an empty audio analysis.")
            } else {
                AudioAnalysisUiState.Success(
                    summary = text,
                    displayName = displayName,
                    sizeBytes = effectiveSize,
                    mimeType = mimeType
                )
            }
        } catch (e: TimeoutCancellationException) {
            AudioAnalysisUiState.Error("Audio analysis timed out after 45 seconds.")
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            Log.e(TAG, "Audio analysis failed", e)
            AudioAnalysisUiState.Error("Audio analysis failed: ${e.localizedMessage ?: e.javaClass.simpleName}")
        }
    }
}
