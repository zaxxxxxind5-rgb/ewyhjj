package com.example.core.media

import android.graphics.Bitmap
import android.net.Uri
import java.util.Locale
import java.util.UUID

enum class ChatAttachmentKind(val label: String) {
    SCREENSHOT("Screenshot"),
    PHOTO_SET("Photos"),
    DOCUMENT("Document"),
    VIDEO("Video"),
    AUDIO("Audio")
}

data class PhotoPreviewItem(
    val uri: Uri?,
    val bitmap: Bitmap,
    val displayName: String
)

sealed interface PendingChatAttachment {
    val id: String
    val kind: ChatAttachmentKind
    val displayTitle: String
    val subtitle: String

    data class Screenshot(
        override val id: String = UUID.randomUUID().toString(),
        val label: String = "Screen Capture",
        val bitmap: Bitmap,
        val sourceNote: String = "Active screen frame",
        val capturedAtMs: Long = System.currentTimeMillis()
    ) : PendingChatAttachment {
        override val kind = ChatAttachmentKind.SCREENSHOT
        override val displayTitle: String = label
        override val subtitle: String = "${bitmap.width}x${bitmap.height} • $sourceNote"
    }

    data class Photos(
        override val id: String = UUID.randomUUID().toString(),
        val items: List<PhotoPreviewItem>
    ) : PendingChatAttachment {
        override val kind = ChatAttachmentKind.PHOTO_SET
        override val displayTitle: String = if (items.size == 1) {
            items.first().displayName
        } else {
            "${items.size} Photos Attached"
        }
        override val subtitle: String = if (items.size == 1) {
            val bmp = items.first().bitmap
            "Image • ${bmp.width}x${bmp.height}"
        } else {
            items.joinToString(", ") { it.displayName }.take(72)
        }
    }

    data class Document(
        override val id: String = UUID.randomUUID().toString(),
        val uri: Uri?,
        val displayName: String,
        val mimeType: String,
        val sizeBytes: Long,
        val extractedTextPreview: String,
        val isTextReadable: Boolean,
        val inlinePdfBytes: ByteArray? = null
    ) : PendingChatAttachment {
        override val kind = ChatAttachmentKind.DOCUMENT
        override val displayTitle: String = displayName
        override val subtitle: String = buildString {
            append(formatReadableFileSize(sizeBytes))
            append(" • ")
            append(mimeType.substringAfterLast('/').uppercase(Locale.US))
            if (isTextReadable) append(" • Text extracted")
            else if (inlinePdfBytes != null) append(" • PDF ready")
        }
    }

    data class Video(
        override val id: String = UUID.randomUUID().toString(),
        val uri: Uri?,
        val displayName: String,
        val mimeType: String,
        val sizeBytes: Long,
        val durationMs: Long,
        val width: Int,
        val height: Int,
        val keyframes: List<Bitmap>
    ) : PendingChatAttachment {
        override val kind = ChatAttachmentKind.VIDEO
        override val displayTitle: String = displayName
        override val subtitle: String = buildString {
            append(formatDurationMmSs(durationMs))
            if (width > 0 && height > 0) append(" • ${width}x${height}")
            if (sizeBytes > 0L) append(" • ${formatReadableFileSize(sizeBytes)}")
            append(" • ${keyframes.size} keyframe(s)")
        }
    }

    data class Audio(
        override val id: String = UUID.randomUUID().toString(),
        val uri: Uri?,
        val filePath: String?,
        val displayName: String,
        val mimeType: String,
        val sizeBytes: Long,
        val durationMs: Long,
        val isRecordedVoiceNote: Boolean
    ) : PendingChatAttachment {
        override val kind = ChatAttachmentKind.AUDIO
        override val displayTitle: String = displayName
        override val subtitle: String = buildString {
            append(if (isRecordedVoiceNote) "Voice Note" else "Audio File")
            if (durationMs > 0L) append(" • ${formatDurationMmSs(durationMs)}")
            if (sizeBytes > 0L) append(" • ${formatReadableFileSize(sizeBytes)}")
        }
    }
}

sealed interface MediaLoadOutcome<out T> {
    data class Success<T>(val value: T) : MediaLoadOutcome<T>
    data class Error(val message: String) : MediaLoadOutcome<Nothing>
}

fun formatDurationMmSs(durationMs: Long): String {
    val totalSec = (durationMs.coerceAtLeast(0L) / 1000L)
    val mins = totalSec / 60L
    val secs = totalSec % 60L
    return String.format(Locale.US, "%02d:%02d", mins, secs)
}

fun formatReadableFileSize(bytes: Long): String {
    if (bytes < 0L) return "Unknown size"
    if (bytes < 1024L) return "$bytes B"
    val kb = bytes / 1024.0
    if (kb < 1024.0) return String.format(Locale.US, "%.1f KB", kb)
    val mb = kb / 1024.0
    return String.format(Locale.US, "%.1f MB", mb)
}
