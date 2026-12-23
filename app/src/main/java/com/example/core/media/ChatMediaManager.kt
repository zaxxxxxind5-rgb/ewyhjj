package com.example.core.media

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import java.io.File
import java.util.Locale

class ChatMediaManager(private val context: Context) {

    companion object {
        const val MAX_FILE_BYTES = 15L * 1024L * 1024L
        const val MAX_INLINE_BINARY_BYTES = 8L * 1024L * 1024L
        const val MAX_TEXT_PREVIEW_CHARS = 16_000
        const val MAX_MULTI_PHOTOS = 5

        private val BLOCKED_EXTENSIONS = setOf("apk", "dex", "so", "exe", "bat", "sh")
        private val TEXT_MIME_PREFIXES = listOf("text/")
        private val TEXT_MIME_EXACT = setOf(
            "application/json",
            "application/xml",
            "application/javascript",
            "application/x-yaml",
            "application/yaml",
            "application/csv",
            "application/x-subrip"
        )
        private val TEXT_EXTENSIONS = setOf(
            "txt", "md", "json", "xml", "csv", "log", "kt", "java",
            "py", "js", "ts", "tsx", "jsx", "yaml", "yml", "gradle",
            "kts", "properties", "html", "css", "sql", "c", "cpp", "h"
        )

        fun validateAttachmentCandidate(
            displayName: String,
            mimeType: String,
            sizeBytes: Long
        ): String? {
            val ext = displayName.substringAfterLast('.', "").lowercase(Locale.US)
            if (ext in BLOCKED_EXTENSIONS || mimeType == "application/vnd.android.package-archive") {
                return "Unsupported or executable file format (.$ext) cannot be attached directly for security."
            }
            if (sizeBytes == 0L) {
                return "Selected file \"$displayName\" is empty (0 bytes)."
            }
            if (sizeBytes > MAX_FILE_BYTES) {
                return "\"$displayName\" is ${formatReadableFileSize(sizeBytes)}, exceeding the 15.0 MB chat attachment limit."
            }
            return null
        }

        fun isLikelyTextFile(displayName: String, mimeType: String): Boolean {
            val mime = mimeType.lowercase(Locale.US)
            if (TEXT_MIME_PREFIXES.any { mime.startsWith(it) } || mime in TEXT_MIME_EXACT) return true
            val ext = displayName.substringAfterLast('.', "").lowercase(Locale.US)
            return ext in TEXT_EXTENSIONS
        }
    }

    fun loadPhotos(uris: List<Uri>): MediaLoadOutcome<PendingChatAttachment.Photos> {
        if (uris.isEmpty()) return MediaLoadOutcome.Error("No photos selected.")
        val items = mutableListOf<PhotoPreviewItem>()
        for (uri in uris.take(MAX_MULTI_PHOTOS)) {
            val bmp = decodeScaledBitmap(uri, maxDimension = 1280)
            if (bmp != null) {
                val (name, _) = queryDisplayNameAndSize(uri, fallbackName = "Photo ${items.size + 1}")
                items += PhotoPreviewItem(uri = uri, bitmap = bmp, displayName = name)
            }
        }
        return if (items.isEmpty()) {
            MediaLoadOutcome.Error("Unable to decode the selected photo(s).")
        } else {
            MediaLoadOutcome.Success(PendingChatAttachment.Photos(items = items))
        }
    }

    fun loadDocument(uri: Uri): MediaLoadOutcome<PendingChatAttachment.Document> {
        val (displayName, queriedSize) = queryDisplayNameAndSize(uri, fallbackName = "document")
        val mimeType = context.contentResolver.getType(uri) ?: guessMimeFromName(displayName)
        val validationErr = validateAttachmentCandidate(displayName, mimeType, queriedSize)
        if (validationErr != null) {
            return MediaLoadOutcome.Error(validationErr)
        }

        val rawBytes = runCatching {
            context.contentResolver.openInputStream(uri)?.use { input ->
                val buffer = java.io.ByteArrayOutputStream()
                val chunk = ByteArray(8192)
                var total = 0L
                while (true) {
                    val read = input.read(chunk)
                    if (read <= 0) break
                    total += read
                    if (total > MAX_FILE_BYTES) {
                        return MediaLoadOutcome.Error("\"$displayName\" exceeds the 15.0 MB attachment limit.")
                    }
                    buffer.write(chunk, 0, read)
                }
                buffer.toByteArray()
            }
        }.getOrNull() ?: return MediaLoadOutcome.Error("Could not read \"$displayName\" from storage.")

        val actualSize = if (queriedSize > 0L) queriedSize else rawBytes.size.toLong()
        if (rawBytes.isEmpty()) {
            return MediaLoadOutcome.Error("\"$displayName\" appears to be empty (0 bytes).")
        }

        val ext = displayName.substringAfterLast('.', "").lowercase(Locale.US)
        if (mimeType.startsWith("image/")) {
            return MediaLoadOutcome.Error("\"$displayName\" is an image. Use Photo / Image for full visual inspection or preview.")
        }

        val readableText = isLikelyTextFile(displayName, mimeType) || looksMostlyUtf8Text(rawBytes)
        return if (readableText) {
            val fullText = String(rawBytes, Charsets.UTF_8)
            val truncated = if (fullText.length > MAX_TEXT_PREVIEW_CHARS) {
                fullText.take(MAX_TEXT_PREVIEW_CHARS) + "\n\n[Truncated after $MAX_TEXT_PREVIEW_CHARS characters]"
            } else {
                fullText
            }
            MediaLoadOutcome.Success(
                PendingChatAttachment.Document(
                    uri = uri,
                    displayName = displayName,
                    mimeType = mimeType,
                    sizeBytes = actualSize,
                    extractedTextPreview = truncated,
                    isTextReadable = true,
                    inlinePdfBytes = null
                )
            )
        } else if (mimeType == "application/pdf" || ext == "pdf") {
            val inlinePdf = if (rawBytes.size <= MAX_INLINE_BINARY_BYTES) rawBytes else null
            val previewMsg = if (inlinePdf != null) {
                "PDF document attached (${formatReadableFileSize(actualSize)}) — Gemini will read its contents directly."
            } else {
                "PDF document is ${formatReadableFileSize(actualSize)} (above 8 MB inline upload cap); metadata only will be sent unless you share screenshots of key pages."
            }
            MediaLoadOutcome.Success(
                PendingChatAttachment.Document(
                    uri = uri,
                    displayName = displayName,
                    mimeType = "application/pdf",
                    sizeBytes = actualSize,
                    extractedTextPreview = previewMsg,
                    isTextReadable = false,
                    inlinePdfBytes = inlinePdf
                )
            )
        } else {
            MediaLoadOutcome.Error(
                "Unsupported binary document \"$displayName\" ($mimeType). Attach plain text, code, JSON/CSV/logs, or PDF files (<= 8 MB)."
            )
        }
    }

    fun loadVideo(uri: Uri): MediaLoadOutcome<PendingChatAttachment.Video> {
        val (displayName, sizeBytes) = queryDisplayNameAndSize(uri, fallbackName = "video.mp4")
        val mimeType = context.contentResolver.getType(uri) ?: "video/mp4"
        if (sizeBytes > MAX_FILE_BYTES * 6L) { // up to ~90MB video ok since we sample keyframes locally
            return MediaLoadOutcome.Error("Video \"$displayName\" is very large (${formatReadableFileSize(sizeBytes)}). Please select a clip under 90 MB.")
        }
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(context, uri)
            val durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            val width = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
            val height = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0

            val sampleTimestampsUs = if (durationMs > 0L) {
                listOf(0.10f, 0.35f, 0.60f, 0.85f).map { ratio ->
                    (durationMs * ratio * 1000f).toLong().coerceAtLeast(0L)
                }
            } else {
                listOf(0L)
            }
            val frames = mutableListOf<Bitmap>()
            for (timeUs in sampleTimestampsUs) {
                val frame = retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                if (frame != null) {
                    frames += scaleBitmap(frame, maxDim = 960)
                }
            }
            if (frames.isEmpty()) {
                MediaLoadOutcome.Error("Could not extract video frames from \"$displayName\".")
            } else {
                MediaLoadOutcome.Success(
                    PendingChatAttachment.Video(
                        uri = uri,
                        displayName = displayName,
                        mimeType = mimeType,
                        sizeBytes = sizeBytes,
                        durationMs = durationMs,
                        width = width,
                        height = height,
                        keyframes = frames
                    )
                )
            }
        } catch (t: Throwable) {
            MediaLoadOutcome.Error("Failed to inspect video \"$displayName\": ${t.localizedMessage ?: "Unsupported codec"}")
        } finally {
            runCatching { retriever.release() }
        }
    }

    fun loadAudioFile(uri: Uri): MediaLoadOutcome<PendingChatAttachment.Audio> {
        val (displayName, queriedSize) = queryDisplayNameAndSize(uri, fallbackName = "audio_clip.m4a")
        val mimeType = context.contentResolver.getType(uri) ?: guessAudioMimeFromName(displayName)
        val validationErr = validateAttachmentCandidate(displayName, mimeType, queriedSize)
        if (validationErr != null) {
            return MediaLoadOutcome.Error(validationErr)
        }
        if (!mimeType.startsWith("audio/") && mimeType != "application/ogg") {
            return MediaLoadOutcome.Error("\"$displayName\" ($mimeType) is not a supported audio format.")
        }
        val durationMs = run {
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(context, uri)
                retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            } catch (_: Throwable) {
                0L
            } finally {
                runCatching { retriever.release() }
            }
        }
        return MediaLoadOutcome.Success(
            PendingChatAttachment.Audio(
                uri = uri,
                filePath = null,
                displayName = displayName,
                mimeType = mimeType,
                sizeBytes = queriedSize,
                durationMs = durationMs,
                isRecordedVoiceNote = false
            )
        )
    }

    fun createRecordedAudioAttachment(file: File, durationMs: Long): PendingChatAttachment.Audio {
        return PendingChatAttachment.Audio(
            uri = null,
            filePath = file.absolutePath,
            displayName = "Voice Note (${formatDurationMmSs(durationMs)})",
            mimeType = "audio/mp4",
            sizeBytes = file.length(),
            durationMs = durationMs,
            isRecordedVoiceNote = true
        )
    }

    fun readAudioBytes(audio: PendingChatAttachment.Audio): Pair<ByteArray, String>? {
        val bytes = when {
            !audio.filePath.isNullOrBlank() -> runCatching {
                val f = File(audio.filePath)
                if (f.exists() && f.length() <= MAX_INLINE_BINARY_BYTES) f.readBytes() else null
            }.getOrNull()
            audio.uri != null -> runCatching {
                context.contentResolver.openInputStream(audio.uri)?.use { input ->
                    val raw = input.readBytes()
                    if (raw.size <= MAX_INLINE_BINARY_BYTES) raw else null
                }
            }.getOrNull()
            else -> null
        } ?: return null
        if (bytes.isEmpty()) return null
        return bytes to audio.mimeType
    }

    private fun decodeScaledBitmap(uri: Uri, maxDimension: Int): Bitmap? {
        return runCatching {
            val raw = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val src = ImageDecoder.createSource(context.contentResolver, uri)
                ImageDecoder.decodeBitmap(src) { decoder, _, _ ->
                    decoder.isMutableRequired = false
                }
            } else {
                context.contentResolver.openInputStream(uri)?.use { stream ->
                    BitmapFactory.decodeStream(stream)
                }
            } ?: return@runCatching null
            scaleBitmap(raw, maxDimension)
        }.getOrNull()
    }

    fun scaleBitmap(raw: Bitmap, maxDim: Int): Bitmap {
        val w = raw.width
        val h = raw.height
        if (w <= maxDim && h <= maxDim) return raw
        val scale = maxDim.toFloat() / maxOf(w, h).toFloat()
        return Bitmap.createScaledBitmap(
            raw,
            (w * scale).toInt().coerceAtLeast(1),
            (h * scale).toInt().coerceAtLeast(1),
            true
        )
    }

    private fun queryDisplayNameAndSize(uri: Uri, fallbackName: String): Pair<String, Long> {
        var name = uri.lastPathSegment?.substringAfterLast('/') ?: fallbackName
        var size = -1L
        runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (nameIdx >= 0) {
                        cursor.getString(nameIdx)?.takeIf { it.isNotBlank() }?.let { name = it }
                    }
                    if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) {
                        size = cursor.getLong(sizeIdx)
                    }
                }
            }
        }
        return name to size
    }

    private fun looksMostlyUtf8Text(bytes: ByteArray): Boolean {
        val sampleLen = minOf(bytes.size, 512)
        if (sampleLen == 0) return false
        var printable = 0
        for (i in 0 until sampleLen) {
            val b = bytes[i].toInt() and 0xFF
            if (b == 0) return false
            if (b in 9..13 || b in 32..126 || b >= 128) printable++
        }
        return printable.toFloat() / sampleLen.toFloat() > 0.88f
    }

    private fun guessMimeFromName(name: String): String {
        return when (name.substringAfterLast('.', "").lowercase(Locale.US)) {
            "pdf" -> "application/pdf"
            "json" -> "application/json"
            "csv" -> "text/csv"
            "xml" -> "application/xml"
            "txt", "md", "log", "kt", "java", "py", "js", "ts" -> "text/plain"
            else -> "application/octet-stream"
        }
    }

    private fun guessAudioMimeFromName(name: String): String {
        return when (name.substringAfterLast('.', "").lowercase(Locale.US)) {
            "mp3" -> "audio/mpeg"
            "wav" -> "audio/wav"
            "ogg" -> "audio/ogg"
            "aac" -> "audio/aac"
            "flac" -> "audio/flac"
            else -> "audio/mp4"
        }
    }
}
