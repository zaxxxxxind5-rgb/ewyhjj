package com.example.android.tutorial

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.URLDecoder
import java.util.concurrent.TimeUnit

/**
 * Retrieves real video tutorial captions/transcripts, metadata, web step guides, or video keyframes.
 * Never fabricates unseen video contents: if access is blocked or captions are missing, reports the exact
 * limitation and returns an explicit fallback prompt for local video, screenshots, or instructions.
 */
class VideoTutorialExtractor(
    private val context: Context,
    private val httpClient: OkHttpClient = defaultClient()
) {
    companion object {
        private const val TAG = "VideoTutorialExtractor"
        private const val MAX_DIRECT_VIDEO_BYTES = 18L * 1024L * 1024L
        private const val MAX_TRANSCRIPT_CHARS = 16_000
        private const val DESKTOP_UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

        private val YOUTUBE_ID_PATTERNS = listOf(
            Regex("(?:youtube\\.com/watch\\?.*?v=|youtu\\.be/|youtube\\.com/shorts/|youtube\\.com/embed/)([A-Za-z0-9_-]{11})"),
            Regex("^[A-Za-z0-9_-]{11}$")
        )

        private val AD_SPONSOR_INDICATORS = listOf(
            "this video is sponsored by",
            "thanks to our sponsor",
            "sponsored segment",
            "use my promo code",
            "use code ",
            "link in the description below to get",
            "nordvpn", "surfshark", "squarespace", "raid shadow", "audible", "skillshare",
            "don't forget to like and subscribe",
            "smash that subscribe button",
            "hit the bell icon"
        )

        fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(18, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()

        fun extractYouTubeVideoId(url: String): String? {
            val trimmed = url.trim()
            YOUTUBE_ID_PATTERNS.forEach { regex ->
                val match = regex.find(trimmed)
                if (match != null) {
                    return match.groupValues.lastOrNull()?.takeIf { it.length == 11 }
                }
            }
            return null
        }

        fun detectPlatformName(url: String): String {
            val lower = url.lowercase()
            return when {
                "youtube.com" in lower || "youtu.be" in lower -> "YouTube"
                "tiktok.com" in lower -> "TikTok"
                "instagram.com" in lower -> "Instagram"
                "facebook.com" in lower || "fb.watch" in lower -> "Facebook"
                "vimeo.com" in lower -> "Vimeo"
                lower.endsWith(".mp4") || lower.endsWith(".webm") || lower.endsWith(".mov") || lower.endsWith(".mkv") -> "Direct Video"
                else -> "Web Tutorial"
            }
        }

        /**
         * Extracts `ytInitialPlayerResponse` JSON object text from YouTube watch HTML using brace balancing.
         */
        fun extractYtInitialPlayerResponseJson(html: String): String? {
            val markers = listOf(
                "var ytInitialPlayerResponse = ",
                "ytInitialPlayerResponse = ",
                "\"ytInitialPlayerResponse\":"
            )
            for (marker in markers) {
                val startMarkerIdx = html.indexOf(marker)
                if (startMarkerIdx < 0) continue
                val jsonStart = html.indexOf('{', startMarkerIdx + marker.length)
                if (jsonStart < 0) continue
                var depth = 0
                var inString = false
                var escaped = false
                for (i in jsonStart until html.length) {
                    val c = html[i]
                    if (inString) {
                        if (escaped) {
                            escaped = false
                        } else if (c == '\\') {
                            escaped = true
                        } else if (c == '"') {
                            inString = false
                        }
                    } else {
                        when (c) {
                            '"' -> inString = true
                            '{' -> depth++
                            '}' -> {
                                depth--
                                if (depth == 0) {
                                    return html.substring(jsonStart, i + 1)
                                }
                            }
                        }
                    }
                }
            }
            return null
        }

        /**
         * Parses timedtext XML (`<text start="12.3" dur="2.1">...</text>`) or JSON3 caption track payloads.
         */
        fun parseCaptionPayload(rawPayload: String): String {
            val trimmed = rawPayload.trim()
            if (trimmed.isEmpty()) return ""

            // JSON3 support
            if (trimmed.startsWith("{")) {
                return runCatching {
                    val obj = JSONObject(trimmed)
                    val events = obj.optJSONArray("events") ?: return@runCatching ""
                    val lines = mutableListOf<String>()
                    for (i in 0 until events.length()) {
                        val ev = events.optJSONObject(i) ?: continue
                        val startMs = ev.optLong("tStartMs", -1L)
                        val segs = ev.optJSONArray("segs") ?: continue
                        val sb = StringBuilder()
                        for (j in 0 until segs.length()) {
                            sb.append(segs.optJSONObject(j)?.optString("utf8").orEmpty())
                        }
                        val cue = cleanCueText(sb.toString())
                        if (cue.isNotBlank()) {
                            lines += formatTimestampPrefix(startMs.coerceAtLeast(0L) / 1000.0) + cue
                        }
                    }
                    lines.joinToString("\n").take(MAX_TRANSCRIPT_CHARS)
                }.getOrDefault("")
            }

            // XML timedtext support
            val textRegex = Regex("<text\\b([^>]*)>(.*?)</text>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
            val startAttrRegex = Regex("start=\"([0-9.]+)\"")
            val cues = mutableListOf<String>()
            textRegex.findAll(trimmed).forEach { match ->
                val attrs = match.groupValues[1]
                val body = cleanCueText(match.groupValues[2])
                if (body.isNotBlank()) {
                    val startSec = startAttrRegex.find(attrs)?.groupValues?.getOrNull(1)?.toDoubleOrNull() ?: -1.0
                    cues += if (startSec >= 0.0) {
                        formatTimestampPrefix(startSec) + body
                    } else {
                        body
                    }
                }
            }
            if (cues.isNotEmpty()) {
                return cues.joinToString("\n").take(MAX_TRANSCRIPT_CHARS)
            }

            // WebVTT support
            if (trimmed.contains("WEBVTT", ignoreCase = true)) {
                return trimmed.lines()
                    .filter { line ->
                        val l = line.trim()
                        l.isNotBlank() && !l.equals("WEBVTT", ignoreCase = true) && !l.startsWith("Kind:") && !l.startsWith("Language:")
                    }
                    .joinToString("\n")
                    .take(MAX_TRANSCRIPT_CHARS)
            }
            return ""
        }

        /**
         * Filters obvious sponsor/subscribe fluff lines out of raw captions while keeping timestamps & actions intact,
         * and returns Pair(filteredTranscript, removedLines).
         */
        fun preFilterTranscriptNoise(transcript: String): Pair<String, List<String>> {
            val kept = mutableListOf<String>()
            val removed = mutableListOf<String>()
            transcript.lines().forEach { line ->
                val lower = line.lowercase()
                if (AD_SPONSOR_INDICATORS.any { it in lower }) {
                    removed += line.trim()
                } else if (line.isNotBlank()) {
                    kept += line
                }
            }
            return kept.joinToString("\n") to removed
        }

        private fun formatTimestampPrefix(seconds: Double): String {
            val totalSec = seconds.toInt().coerceAtLeast(0)
            val mins = totalSec / 60
            val secs = totalSec % 60
            return String.format("[%02d:%02d] ", mins, secs)
        }

        private fun cleanCueText(raw: String): String {
            return raw
                .replace("&amp;", "&")
                .replace("&quot;", "\"")
                .replace("&#39;", "'")
                .replace("&apos;", "'")
                .replace("&lt;", "<")
                .replace("&gt;", ">")
                .replace(Regex("<[^>]+>"), " ")
                .replace(Regex("\\s+"), " ")
                .trim()
        }

        fun formatDuration(seconds: Long): String {
            if (seconds <= 0L) return ""
            val h = seconds / 3600
            val m = (seconds % 3600) / 60
            val s = seconds % 60
            return if (h > 0) String.format("%d:%02d:%02d", h, m, s) else String.format("%d:%02d", m, s)
        }

        fun scaleBitmap(raw: Bitmap, maxDim: Int = 800): Bitmap {
            val w = raw.width
            val h = raw.height
            if (w <= maxDim && h <= maxDim) return raw
            val scale = maxDim.toFloat() / maxOf(w, h).toFloat()
            val targetW = (w * scale).toInt().coerceAtLeast(1)
            val targetH = (h * scale).toInt().coerceAtLeast(1)
            return Bitmap.createScaledBitmap(raw, targetW, targetH, true)
        }
    }

    suspend fun ingestFromUrl(
        rawUrl: String,
        preferredLanguage: String = "en"
    ): VideoIngestionResult = withContext(Dispatchers.IO) {
        val url = rawUrl.trim()
        if (!url.startsWith("http://", ignoreCase = true) && !url.startsWith("https://", ignoreCase = true)) {
            return@withContext VideoIngestionResult(
                sourceType = TutorialSourceType.VIDEO_URL,
                sourceUrlOrLabel = url,
                platformName = "Invalid URL",
                title = "",
                accessBlockedReason = "Invalid link format",
                limitationExplanation = "Please enter a full http:// or https:// tutorial link.",
                fallbackPrompt = "Enter a valid tutorial link or upload the video/screenshots/instructions directly."
            )
        }

        val platform = detectPlatformName(url)
        val youtubeId = extractYouTubeVideoId(url)
        if (youtubeId != null) {
            return@withContext ingestYouTubeVideo(url, youtubeId, preferredLanguage)
        }

        if (platform == "TikTok" || platform == "Instagram" || platform == "Facebook") {
            return@withContext attemptSocialOrHtmlFetch(url, platform)
        }

        // Probe HTTP headers to see if URL points directly to a downloadable video file or an HTML guide page
        val headOrGet = runCatching {
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", DESKTOP_UA)
                .build()
            httpClient.newCall(req).execute()
        }

        headOrGet.fold(
            onSuccess = { response ->
                response.use { resp ->
                    if (!resp.isSuccessful) {
                        val code = resp.code
                        return@withContext VideoIngestionResult(
                            sourceType = TutorialSourceType.VIDEO_URL,
                            sourceUrlOrLabel = url,
                            platformName = platform,
                            title = url,
                            accessBlockedReason = "HTTP $code from $platform",
                            limitationExplanation = "$platform returned HTTP $code and did not allow automated transcript or video retrieval.",
                            fallbackPrompt = "Please download/save the video clip and upload it here, attach screenshots of the tutorial steps, or paste the instructions below."
                        )
                    }

                    val contentType = resp.header("Content-Type").orEmpty().lowercase()
                    val contentLength = resp.header("Content-Length")?.toLongOrNull() ?: -1L

                    if (contentType.startsWith("video/") || platform == "Direct Video") {
                        if (contentLength > MAX_DIRECT_VIDEO_BYTES) {
                            return@withContext VideoIngestionResult(
                                sourceType = TutorialSourceType.VIDEO_URL,
                                sourceUrlOrLabel = url,
                                platformName = platform,
                                title = url.substringAfterLast('/').ifBlank { "Remote Video" },
                                accessBlockedReason = "Remote video exceeds 18 MB mobile fetch limit",
                                limitationExplanation = "Direct remote video download is ${contentLength / (1024 * 1024)} MB, which exceeds safe on-device preview download limits.",
                                fallbackPrompt = "Upload a local video file from Photo Picker, attach key screenshots, or paste the instructions."
                            )
                        }

                        val tempFile = File(context.cacheDir, "tutorial_dl_${System.currentTimeMillis()}.mp4")
                        try {
                            val bodyStream = resp.body?.byteStream()
                                ?: return@withContext blockedResult(url, platform, "Empty media stream", "The server returned no video bytes.")
                            var totalRead = 0L
                            bodyStream.use { input ->
                                FileOutputStream(tempFile).use { out ->
                                    val buffer = ByteArray(16 * 1024)
                                    while (true) {
                                        val read = input.read(buffer)
                                        if (read <= 0) break
                                        totalRead += read
                                        if (totalRead > MAX_DIRECT_VIDEO_BYTES) {
                                            return@withContext blockedResult(
                                                url,
                                                platform,
                                                "Remote video exceeds 18 MB download cap",
                                                "Stopped downloading above 18 MB to protect device storage & memory."
                                            )
                                        }
                                        out.write(buffer, 0, read)
                                    }
                                }
                            }
                            return@withContext extractFromLocalFile(
                                file = tempFile,
                                sourceType = TutorialSourceType.VIDEO_URL,
                                label = url,
                                platformName = platform
                            )
                        } finally {
                            runCatching { tempFile.delete() }
                        }
                    }

                    // HTML guide or video page
                    val html = resp.body?.string().orEmpty()
                    parseHtmlTutorialOrFail(url, platform, html)
                }
            },
            onFailure = { err ->
                blockedResult(
                    url = url,
                    platform = platform,
                    reason = "Network retrieval failed: ${err.localizedMessage ?: err.javaClass.simpleName}",
                    explanation = "Could not connect to $platform from this device (${err.localizedMessage ?: "network error"})."
                )
            }
        )
    }

    private fun ingestYouTubeVideo(
        originalUrl: String,
        videoId: String,
        preferredLanguage: String
    ): VideoIngestionResult {
        val watchUrl = "https://www.youtube.com/watch?v=$videoId&hl=en"
        val htmlResult = runCatching {
            val req = Request.Builder()
                .url(watchUrl)
                .header("User-Agent", DESKTOP_UA)
                .header("Accept-Language", "en-US,en;q=0.9")
                .header("Cookie", "CONSENT=YES+cb.20210328-17-p0.en+FX+678")
                .build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    return@runCatching Result.failure<String>(IllegalStateException("YouTube returned HTTP ${resp.code}"))
                }
                Result.success(resp.body?.string().orEmpty())
            }
        }.getOrElse { Result.failure(it) }

        val html = htmlResult.getOrElse { err ->
            return blockedResult(
                url = originalUrl,
                platform = "YouTube",
                reason = err.localizedMessage ?: "YouTube watch page could not be retrieved",
                explanation = "YouTube blocked or timed out while loading the video metadata (${err.localizedMessage ?: "network error"})."
            )
        }

        val playerJsonStr = extractYtInitialPlayerResponseJson(html)
        if (playerJsonStr.isNullOrBlank()) {
            return blockedResult(
                url = originalUrl,
                platform = "YouTube",
                reason = "YouTube sign-in / consent wall or player metadata unavailable",
                explanation = "YouTube did not expose playable metadata or captions for this link directly."
            )
        }

        val playerJson = runCatching { JSONObject(playerJsonStr) }.getOrNull()
            ?: return blockedResult(originalUrl, "YouTube", "Malformed YouTube player JSON", "Unable to parse video metadata.")

        val playabilityStatus = playerJson.optJSONObject("playabilityStatus")?.optString("status").orEmpty()
        val playabilityReason = playerJson.optJSONObject("playabilityStatus")?.optString("reason").orEmpty()
        val videoDetails = playerJson.optJSONObject("videoDetails")
        val title = videoDetails?.optString("title").orEmpty().ifBlank { "YouTube Video ($videoId)" }
        val description = videoDetails?.optString("shortDescription").orEmpty().take(3000)
        val lengthSec = videoDetails?.optString("lengthSeconds")?.toLongOrNull() ?: 0L

        // Try fetching caption tracks
        val captionTracks = playerJson
            .optJSONObject("captions")
            ?.optJSONObject("playerCaptionsTracklistRenderer")
            ?.optJSONArray("captionTracks")

        var transcriptText = ""
        if (captionTracks != null && captionTracks.length() > 0) {
            val langPriority = listOf(preferredLanguage.lowercase(), "en", "en-us", "en-gb", "ur", "hi")
            var chosenBaseUrl: String? = null
            var bestScore = Int.MAX_VALUE
            for (i in 0 until captionTracks.length()) {
                val track = captionTracks.optJSONObject(i) ?: continue
                val baseUrl = track.optString("baseUrl")
                if (baseUrl.isBlank()) continue
                val langCode = track.optString("languageCode").lowercase()
                val kind = track.optString("kind").lowercase()
                val idx = langPriority.indexOfFirst { langCode.startsWith(it) }.let { if (it < 0) 50 else it }
                val asrPenalty = if (kind == "asr") 5 else 0
                val score = idx + asrPenalty
                if (score < bestScore) {
                    bestScore = score
                    chosenBaseUrl = baseUrl
                }
            }
            if (!chosenBaseUrl.isNullOrBlank()) {
                val cleanCaptionUrl = URLDecoder.decode(chosenBaseUrl.replace("\\u0026", "&"), "UTF-8")
                transcriptText = runCatching {
                    val req = Request.Builder()
                        .url(cleanCaptionUrl)
                        .header("User-Agent", DESKTOP_UA)
                        .build()
                    httpClient.newCall(req).execute().use { capResp ->
                        if (capResp.isSuccessful) parseCaptionPayload(capResp.body?.string().orEmpty()) else ""
                    }
                }.getOrDefault("")
            }
        }

        // Fetch thumbnail preview frame(s) from YouTube CDN (public storyboard/thumbnail preview)
        val thumbFrames = fetchPublicThumbnails(videoId)

        if (transcriptText.isBlank() && description.length < 40) {
            val statusDetail = if (playabilityReason.isNotBlank()) " ($playabilityStatus: $playabilityReason)" else ""
            return VideoIngestionResult(
                sourceType = TutorialSourceType.VIDEO_URL,
                sourceUrlOrLabel = originalUrl,
                platformName = "YouTube",
                title = title,
                durationLabel = formatDuration(lengthSec),
                transcriptOrText = "",
                descriptionNotes = description,
                frames = thumbFrames,
                accessBlockedReason = "No captions/transcript available on YouTube video$statusDetail",
                limitationExplanation = "This YouTube video does not expose captions or step-by-step instructions publicly, so spoken tutorial details cannot be read accurately from the link alone.",
                fallbackPrompt = "Upload the saved video clip, attach screenshots of the settings screens, or paste the instructions."
            )
        }

        val combinedText = buildString {
            if (transcriptText.isNotBlank()) {
                appendLine("=== VIDEO CAPTIONS / SPOKEN TRANSCRIPT ===")
                appendLine(transcriptText)
            }
            if (description.isNotBlank()) {
                appendLine("=== VIDEO DESCRIPTION / CHAPTER NOTES ===")
                appendLine(description)
            }
        }.trim()

        return VideoIngestionResult(
            sourceType = TutorialSourceType.VIDEO_URL,
            sourceUrlOrLabel = originalUrl,
            platformName = "YouTube",
            title = title,
            durationLabel = formatDuration(lengthSec),
            transcriptOrText = combinedText,
            descriptionNotes = description,
            frames = thumbFrames
        )
    }

    private fun fetchPublicThumbnails(videoId: String): List<Bitmap> {
        val urls = listOf(
            "https://i.ytimg.com/vi/$videoId/hqdefault.jpg",
            "https://i.ytimg.com/vi/$videoId/1.jpg",
            "https://i.ytimg.com/vi/$videoId/2.jpg",
            "https://i.ytimg.com/vi/$videoId/3.jpg"
        )
        val bitmaps = mutableListOf<Bitmap>()
        urls.forEach { thumbUrl ->
            runCatching {
                val req = Request.Builder().url(thumbUrl).build()
                httpClient.newCall(req).execute().use { resp ->
                    if (resp.isSuccessful) {
                        val bytes = resp.body?.bytes()
                        if (bytes != null && bytes.size > 1500) {
                            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.let { bmp ->
                                bitmaps += scaleBitmap(bmp, 720)
                            }
                        }
                    }
                }
            }
        }
        return bitmaps
    }

    private fun attemptSocialOrHtmlFetch(url: String, platform: String): VideoIngestionResult {
        return VideoIngestionResult(
            sourceType = TutorialSourceType.VIDEO_URL,
            sourceUrlOrLabel = url,
            platformName = platform,
            title = "$platform Video Link",
            accessBlockedReason = "$platform blocks automated video & transcript retrieval",
            limitationExplanation = "$platform requires authenticated in-app playback and does not allow automated frame or caption extraction from a shared link.",
            fallbackPrompt = "Save or screen-record the tutorial and upload the video clip here, attach screenshots of each step, or paste the steps below."
        )
    }

    private fun parseHtmlTutorialOrFail(url: String, platform: String, html: String): VideoIngestionResult {
        if (html.isBlank()) {
            return blockedResult(url, platform, "Empty page response", "The tutorial web page returned no readable content.")
        }
        val title = Regex("<title[^>]*>(.*?)</title>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
            .find(html)?.groupValues?.getOrNull(1)
            ?.replace(Regex("\\s+"), " ")
            ?.trim()
            .orEmpty()
            .ifBlank { "Web Tutorial" }

        val stripped = html
            .replace(Regex("<script[^>]*>.*?</script>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)), " ")
            .replace(Regex("<style[^>]*>.*?</style>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)), " ")
            .replace(Regex("<noscript[^>]*>.*?</noscript>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)), " ")
            .replace(Regex("</?(?:li|p|h[1-6]|div|br|tr)[^>]*>", RegexOption.IGNORE_CASE), "\n")
            .replace(Regex("<[^>]+>"), " ")
            .replace("&amp;", "&")
            .replace("&nbsp;", " ")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace(Regex("[ \\t]+"), " ")
            .lines()
            .map { it.trim() }
            .filter { it.length >= 12 }
            .distinct()
            .joinToString("\n")
            .take(MAX_TRANSCRIPT_CHARS)

        if (stripped.length < 80 || "enable javascript" in stripped.lowercase() || "captcha" in stripped.lowercase()) {
            return blockedResult(
                url = url,
                platform = platform,
                reason = "Tutorial page requires JavaScript or login",
                explanation = "The linked page did not return plain-text tutorial instructions ($platform blocked/script-only)."
            )
        }

        return VideoIngestionResult(
            sourceType = TutorialSourceType.VIDEO_URL,
            sourceUrlOrLabel = url,
            platformName = platform,
            title = title,
            transcriptOrText = stripped
        )
    }

    suspend fun ingestFromLocalVideoUri(uri: Uri, label: String): VideoIngestionResult = withContext(Dispatchers.IO) {
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(context, uri)
            extractWithRetriever(
                retriever = retriever,
                sourceType = TutorialSourceType.LOCAL_VIDEO_FILE,
                label = label,
                platformName = "Local Video"
            )
        } catch (e: Exception) {
            Log.e(TAG, "Failed extracting frames from local video URI", e)
            blockedResult(
                url = label,
                platform = "Local Video",
                reason = "Could not decode video file: ${e.localizedMessage ?: e.javaClass.simpleName}",
                explanation = "Android could not read frames from the selected video file."
            )
        } finally {
            runCatching { retriever.release() }
        }
    }

    private fun extractFromLocalFile(
        file: File,
        sourceType: TutorialSourceType,
        label: String,
        platformName: String
    ): VideoIngestionResult {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(file.absolutePath)
            extractWithRetriever(retriever, sourceType, label, platformName)
        } catch (e: Exception) {
            blockedResult(
                url = label,
                platform = platformName,
                reason = "Video decode error: ${e.localizedMessage}",
                explanation = "Downloaded video codec is unsupported by Android MediaMetadataRetriever."
            )
        } finally {
            runCatching { retriever.release() }
        }
    }

    private fun extractWithRetriever(
        retriever: MediaMetadataRetriever,
        sourceType: TutorialSourceType,
        label: String,
        platformName: String
    ): VideoIngestionResult {
        val durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
        val rawTitle = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE).orEmpty().ifBlank { label }
        val sampleCount = if (durationMs > 20_000L) 6 else 4
        val frames = mutableListOf<Bitmap>()

        if (durationMs > 0L) {
            for (i in 0 until sampleCount) {
                val timeUs = (((i + 0.5) / sampleCount.toDouble()) * durationMs * 1000.0).toLong().coerceAtLeast(0L)
                val frame = runCatching {
                    retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                }.getOrNull()
                if (frame != null) {
                    frames += scaleBitmap(frame, 800)
                }
            }
        } else {
            runCatching { retriever.frameAtTime }?.getOrNull()?.let { frame ->
                frames += scaleBitmap(frame, 800)
            }
        }

        if (frames.isEmpty()) {
            return blockedResult(
                url = label,
                platform = platformName,
                reason = "No video frames decoded",
                explanation = "No keyframes could be sampled from this video file."
            )
        }

        return VideoIngestionResult(
            sourceType = sourceType,
            sourceUrlOrLabel = label,
            platformName = platformName,
            title = rawTitle,
            durationLabel = formatDuration(durationMs / 1000L),
            transcriptOrText = "Visual keyframes sampled (${frames.size} frames across ${formatDuration(durationMs / 1000L).ifBlank { "clip" }}). Analyze visible settings menus, toggles, buttons, and on-screen instructions sequentially.",
            frames = frames
        )
    }

    suspend fun ingestFromScreenshots(uris: List<Uri>): VideoIngestionResult = withContext(Dispatchers.IO) {
        val frames = mutableListOf<Bitmap>()
        uris.take(5).forEach { uri ->
            runCatching {
                val bmp = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { decoder, _, _ ->
                        decoder.isMutableRequired = false
                    }
                } else {
                    context.contentResolver.openInputStream(uri)?.use { stream ->
                        BitmapFactory.decodeStream(stream)
                    }
                }
                if (bmp != null) {
                    frames += scaleBitmap(bmp, 960)
                }
            }
        }

        if (frames.isEmpty()) {
            return@withContext VideoIngestionResult(
                sourceType = TutorialSourceType.SCREENSHOTS,
                sourceUrlOrLabel = "${uris.size} screenshot(s)",
                platformName = "Screenshots",
                title = "Uploaded Tutorial Screenshots",
                accessBlockedReason = "Unable to decode selected screenshots",
                limitationExplanation = "None of the selected screenshots could be loaded.",
                fallbackPrompt = "Select PNG/JPEG screenshots or enter the tutorial instructions directly."
            )
        }

        VideoIngestionResult(
            sourceType = TutorialSourceType.SCREENSHOTS,
            sourceUrlOrLabel = "${frames.size} screenshot(s)",
            platformName = "Screenshots",
            title = "Uploaded Tutorial Screenshots (${frames.size})",
            transcriptOrText = "User uploaded ${frames.size} sequential tutorial screenshot(s). Inspect all UI labels, settings menus, switches, and error prompts in order.",
            frames = frames
        )
    }

    fun ingestFromManualInstructions(instructionsText: String, goal: String): VideoIngestionResult {
        val cleaned = instructionsText.trim()
        return if (cleaned.isBlank()) {
            VideoIngestionResult(
                sourceType = TutorialSourceType.MANUAL_TRANSCRIPT,
                sourceUrlOrLabel = "Manual Input",
                platformName = "Manual Instructions",
                title = goal.ifBlank { "Manual Tutorial Instructions" },
                accessBlockedReason = "Instructions are empty",
                limitationExplanation = "Please paste tutorial steps, transcript, or upload screenshots/video.",
                fallbackPrompt = "Paste instructions or upload screenshots/video."
            )
        } else {
            VideoIngestionResult(
                sourceType = TutorialSourceType.MANUAL_TRANSCRIPT,
                sourceUrlOrLabel = "Manual Input",
                platformName = "Manual Instructions",
                title = goal.ifBlank { "Manual Tutorial Instructions" },
                transcriptOrText = cleaned.take(MAX_TRANSCRIPT_CHARS)
            )
        }
    }

    private fun blockedResult(
        url: String,
        platform: String,
        reason: String,
        explanation: String
    ): VideoIngestionResult = VideoIngestionResult(
        sourceType = TutorialSourceType.VIDEO_URL,
        sourceUrlOrLabel = url,
        platformName = platform,
        title = url,
        accessBlockedReason = reason,
        limitationExplanation = explanation,
        fallbackPrompt = "Cannot automatically extract full content from this $platform link. Upload the video file, attach screenshots of the steps, or paste the instructions."
    )
}
