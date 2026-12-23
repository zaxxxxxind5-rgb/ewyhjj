package com.example.features.tools

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.Brush
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Devices
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Http
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.NoteAlt
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material.icons.filled.SmartDisplay
import androidx.compose.material.icons.filled.TravelExplore
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.features.main.NyvoraViewModel
import com.example.ui.components.GlassMaterial
import com.example.ui.components.LiquidGlassButton
import com.example.ui.components.LiquidGlassSurface
import com.example.ui.components.LiquidGlassTonalButton
import com.example.ui.components.NyvoraAvatarBackgroundShell
import com.example.ui.components.NyvoraCard
import com.example.ui.components.NyvoraScreenTopBar
import com.example.ui.components.PillTone
import com.example.ui.components.StatusPill
import com.example.ui.components.nyvoraGlassTextFieldColors
import com.example.ui.navigation.NyvoraRoutes
import com.example.ui.theme.NyvoraError
import com.example.ui.theme.NyvoraSuccess
import com.example.ui.theme.NyvoraWarning
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL

data class ModeEntry(
    val id: String,
    val title: String,
    val description: String,
    val icon: ImageVector,
    val route: String,
    val statusBadge: String? = null,
    val badgeTone: PillTone = PillTone.BLUE
)

data class HttpCheckResult(
    val url: String,
    val statusCode: Int,
    val statusMessage: String,
    val contentType: String,
    val contentLengthBytes: Long,
    val server: String,
    val latencyMs: Long,
    val isReachable: Boolean,
    val error: String? = null
)

/**
 * Performs a real HTTP/HTTPS HEAD check (falling back to GET when HEAD is blocked).
 */
suspend fun performRealHttpCheck(rawUrl: String): HttpCheckResult = withContext(Dispatchers.IO) {
    val trimmed = rawUrl.trim()
    val normalized = if (trimmed.startsWith("http://", true) || trimmed.startsWith("https://", true)) {
        trimmed
    } else {
        "https://$trimmed"
    }
    val parsed = runCatching { URL(normalized) }.getOrElse { ex ->
        return@withContext HttpCheckResult(
            url = normalized,
            statusCode = 0,
            statusMessage = "Invalid URL",
            contentType = "",
            contentLengthBytes = -1L,
            server = "",
            latencyMs = 0L,
            isReachable = false,
            error = ex.message ?: "URL could not be parsed."
        )
    }
    if (parsed.protocol != "http" && parsed.protocol != "https") {
        return@withContext HttpCheckResult(
            url = normalized,
            statusCode = 0,
            statusMessage = "Unsupported Protocol",
            contentType = "",
            contentLengthBytes = -1L,
            server = "",
            latencyMs = 0L,
            isReachable = false,
            error = "Only http:// and https:// URLs are supported."
        )
    }

    val startMs = System.currentTimeMillis()
    var conn: HttpURLConnection? = null
    try {
        conn = (parsed.openConnection() as HttpURLConnection).apply {
            requestMethod = "HEAD"
            connectTimeout = 10_000
            readTimeout = 10_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "NYVORA-HttpChecker/1.0")
        }
        var code = conn.responseCode
        if (code == HttpURLConnection.HTTP_BAD_METHOD || code == HttpURLConnection.HTTP_FORBIDDEN) {
            conn.disconnect()
            conn = (parsed.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 10_000
                readTimeout = 10_000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "NYVORA-HttpChecker/1.0")
                setRequestProperty("Range", "bytes=0-0")
            }
            code = conn.responseCode
        }
        val latency = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
        HttpCheckResult(
            url = conn.url?.toString() ?: normalized,
            statusCode = code,
            statusMessage = conn.responseMessage ?: "",
            contentType = conn.contentType ?: "Unknown",
            contentLengthBytes = conn.contentLengthLong,
            server = conn.getHeaderField("Server") ?: "Not reported",
            latencyMs = latency,
            isReachable = code in 200..399
        )
    } catch (ex: Exception) {
        HttpCheckResult(
            url = normalized,
            statusCode = 0,
            statusMessage = "Connection Failed",
            contentType = "",
            contentLengthBytes = -1L,
            server = "",
            latencyMs = (System.currentTimeMillis() - startMs).coerceAtLeast(0L),
            isReachable = false,
            error = ex.message ?: "Unable to reach host."
        )
    } finally {
        conn?.disconnect()
    }
}

/**
 * Dedicated MODES screen (Main Navigation Tab #4) organizing Image, Video, Downloading/Internet
 * (with real HTTP Checker), and Other AI tools into clean Liquid Glass categories.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ModesScreen(
    viewModel: NyvoraViewModel,
    onNavigate: (String) -> Unit
) {
    val scope = rememberCoroutineScope()
    var httpUrlInput by remember { mutableStateOf("") }
    var httpChecking by remember { mutableStateOf(false) }
    var httpResult by remember { mutableStateOf<HttpCheckResult?>(null) }
    var downloadNotice by remember { mutableStateOf<String?>(null) }

    val imageModes = remember {
        listOf(
            ModeEntry("img_create", "Image Creation", "Generate images from prompts in Media Studio", Icons.Default.Image, NyvoraRoutes.MEDIA_STUDIO, "Real AI", PillTone.SUCCESS),
            ModeEntry("img_text", "Text to Image", "Describe a scene, poster, or graphic concept", Icons.Default.Brush, NyvoraRoutes.MEDIA_STUDIO),
            ModeEntry("img_edit", "Image Editing", "Edit and transform selected gallery images", Icons.Default.AutoFixHigh, NyvoraRoutes.MEDIA_STUDIO),
            ModeEntry("img_i2i", "Image to Image", "Re-style and iterate on reference photos", Icons.Default.PhotoLibrary, NyvoraRoutes.MEDIA_STUDIO),
            ModeEntry("img_enhance", "Image Enhancement", "Analyze quality and enhance visual detail", Icons.Default.AutoFixHigh, NyvoraRoutes.MEDIA_STUDIO)
        )
    }

    val videoModes = remember {
        listOf(
            ModeEntry("vid_create", "Video Creation", "Cloud video generation requires an external API", Icons.Default.Movie, NyvoraRoutes.MEDIA_STUDIO, "External API Needed", PillTone.WARNING),
            ModeEntry("vid_t2v", "Text to Video", "Not bundled on-device; configure external provider", Icons.Default.Videocam, NyvoraRoutes.AI_PROVIDERS, "External API Needed", PillTone.WARNING),
            ModeEntry("vid_i2v", "Image to Video", "Not bundled on-device; configure external provider", Icons.Default.SmartDisplay, NyvoraRoutes.AI_PROVIDERS, "External API Needed", PillTone.WARNING),
            ModeEntry("vid_edit", "Video Editing", "Inspect clips and get guided editing steps", Icons.Default.Movie, NyvoraRoutes.MEDIA_STUDIO, "Analysis Ready", PillTone.BLUE),
            ModeEntry("vid_analysis", "Video Analysis", "Analyze uploaded videos inside Media Studio", Icons.Default.SmartDisplay, NyvoraRoutes.MEDIA_STUDIO, "Available", PillTone.SUCCESS),
            ModeEntry("vid_summary", "Video Summarization", "Extract key points & tutorial steps from videos", Icons.Default.Description, NyvoraRoutes.TUTORIAL_CONFIG, "Available", PillTone.SUCCESS)
        )
    }

    val downloadModes = remember {
        listOf(
            ModeEntry("dl_image", "Image Downloader", "Download image URLs safely to app storage", Icons.Default.Image, NyvoraRoutes.FILES),
            ModeEntry("dl_file", "File Downloader", "Resumable HTTP/HTTPS download manager", Icons.Default.Download, NyvoraRoutes.FILES),
            ModeEntry("dl_url", "URL Downloader", "Paste direct links & inspect progress", Icons.Default.Public, NyvoraRoutes.FILES)
        )
    }

    val otherModes = remember {
        listOf(
            ModeEntry("oth_audio", "Audio Processing", "Analyze audio files & recordings via AI", Icons.Default.GraphicEq, NyvoraRoutes.MEDIA_STUDIO),
            ModeEntry("oth_voice", "Voice Generation", "Female TTS & custom voice cloning workspace", Icons.Default.RecordVoiceOver, NyvoraRoutes.CUSTOM_VOICE),
            ModeEntry("oth_coding", "Coding Workspace", "Kotlin, Compose, Gradle & code assistance", Icons.Default.Code, NyvoraRoutes.CODING_WORKSPACE),
            ModeEntry("oth_research", "Research Mode", "Multi-agent research & cited synthesis", Icons.Default.TravelExplore, NyvoraRoutes.AGENT_WORKSPACE),
            ModeEntry("oth_docs", "Document Analysis", "Inspect images, PDFs & structured notes", Icons.Default.Description, NyvoraRoutes.MEDIA_STUDIO),
            ModeEntry("oth_lens", "Visual Lens", "On-demand CameraX visual AI inspection", Icons.Default.CameraAlt, NyvoraRoutes.VISUAL_LENS),
            ModeEntry("oth_notes", "Notes & Reminders", "Local Room notes, checklists & alarms", Icons.Default.NoteAlt, NyvoraRoutes.NOTES_REMINDERS),
            ModeEntry("oth_memory", "Memory & History", "Saved facts, summaries & search history", Icons.Default.Memory, NyvoraRoutes.MEMORY),
            ModeEntry("oth_device", "Device Control", "Battery, brightness, volume & system panels", Icons.Default.Devices, NyvoraRoutes.DEVICE_CONTROL)
        )
    }

    NyvoraAvatarBackgroundShell {
        Column(modifier = Modifier.fillMaxSize()) {
            NyvoraScreenTopBar(
                title = "AI Modes & Tools",
                subtitle = "Image, Video, Internet & Specialist Utilities"
            )

            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .testTag("modes_list"),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                item(key = "section_image_modes") {
                    ModeSectionHeader("Image Modes", "Creation, editing & visual enhancement")
                }
                items(imageModes, key = { it.id }) { entry ->
                    ModeEntryCard(entry = entry, onClick = { onNavigate(entry.route) })
                }

                item(key = "section_video_modes") {
                    Spacer(modifier = Modifier.height(6.dp))
                    ModeSectionHeader(
                        "Video Modes",
                        "Video analysis is available; generative video requires an external API"
                    )
                }
                items(videoModes, key = { it.id }) { entry ->
                    ModeEntryCard(entry = entry, onClick = { onNavigate(entry.route) })
                }

                item(key = "section_download_tools") {
                    Spacer(modifier = Modifier.height(6.dp))
                    ModeSectionHeader("Downloading & Internet Tools", "HTTP status checker & real file downloads")
                }

                // Real Interactive HTTP Checker & Link Analysis Card
                item(key = "http_checker_card") {
                    NyvoraCard(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("modes_http_checker_card")
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Http, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Spacer(modifier = Modifier.width(8.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    "HTTP Checker & Link Analysis",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    "Real HTTP HEAD/GET check for reachability, type & size",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(10.dp))
                        OutlinedTextField(
                            value = httpUrlInput,
                            onValueChange = { httpUrlInput = it },
                            placeholder = { Text("https://example.com/file.pdf") },
                            singleLine = true,
                            colors = nyvoraGlassTextFieldColors(),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("modes_http_url_input")
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            LiquidGlassButton(
                                onClick = {
                                    if (httpUrlInput.isNotBlank() && !httpChecking) {
                                        httpChecking = true
                                        downloadNotice = null
                                        scope.launch {
                                            httpResult = performRealHttpCheck(httpUrlInput)
                                            httpChecking = false
                                        }
                                    }
                                },
                                enabled = httpUrlInput.isNotBlank() && !httpChecking,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("modes_http_check_btn")
                            ) {
                                if (httpChecking) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(16.dp),
                                        strokeWidth = 2.dp
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                }
                                Text(if (httpChecking) "Checking..." else "Check URL")
                            }
                            LiquidGlassTonalButton(
                                onClick = {
                                    val target = httpResult?.url ?: httpUrlInput.trim()
                                    if (target.isNotBlank()) {
                                        viewModel.fileManager.startDownload(target)
                                        downloadNotice = "Queued download in Files & Downloads."
                                    }
                                },
                                enabled = httpUrlInput.isNotBlank(),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("modes_http_download_btn")
                            ) {
                                Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Download")
                            }
                        }

                        downloadNotice?.let { note ->
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = note,
                                style = MaterialTheme.typography.bodySmall,
                                color = NyvoraSuccess
                            )
                        }

                        httpResult?.let { res ->
                            Spacer(modifier = Modifier.height(10.dp))
                            LiquidGlassSurface(
                                material = GlassMaterial.SECONDARY,
                                shape = RoundedCornerShape(14.dp),
                                borderColor = (if (res.isReachable) NyvoraSuccess else NyvoraError).copy(alpha = 0.55f),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("modes_http_result")
                            ) {
                                Column(
                                    verticalArrangement = Arrangement.spacedBy(4.dp),
                                    modifier = Modifier.padding(10.dp)
                                ) {
                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        StatusPill(
                                            label = if (res.statusCode > 0) "HTTP ${res.statusCode} ${res.statusMessage}" else res.statusMessage,
                                            tone = if (res.isReachable) PillTone.SUCCESS else PillTone.ERROR
                                        )
                                        StatusPill("${res.latencyMs} ms", PillTone.NEUTRAL)
                                    }
                                    if (res.error != null) {
                                        Text(
                                            text = res.error,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = NyvoraError
                                        )
                                    } else {
                                        Text("Content-Type: ${res.contentType}", style = MaterialTheme.typography.bodySmall)
                                        Text(
                                            "Content-Length: ${if (res.contentLengthBytes >= 0) "${res.contentLengthBytes} bytes" else "Not specified"}",
                                            style = MaterialTheme.typography.bodySmall
                                        )
                                        Text("Server: ${res.server}", style = MaterialTheme.typography.bodySmall)
                                    }
                                }
                            }
                        }
                    }
                }

                items(downloadModes, key = { it.id }) { entry ->
                    ModeEntryCard(entry = entry, onClick = { onNavigate(entry.route) })
                }

                item(key = "section_other_modes") {
                    Spacer(modifier = Modifier.height(6.dp))
                    ModeSectionHeader("Other Modes", "Voice, coding, research, vision & personal tools")
                }
                items(otherModes, key = { it.id }) { entry ->
                    ModeEntryCard(entry = entry, onClick = { onNavigate(entry.route) })
                }

                item(key = "modes_footer") {
                    Spacer(modifier = Modifier.height(12.dp))
                }
            }
        }
    }
}

@Composable
private fun ModeSectionHeader(title: String, subtitle: String) {
    Column(modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.testTag("modes_section_${title.lowercase().replace(" ", "_").replace("&", "and")}")
        )
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun ModeEntryCard(entry: ModeEntry, onClick: () -> Unit) {
    NyvoraCard(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .testTag("mode_item_${entry.id}")
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth()
        ) {
            LiquidGlassSurface(
                tintColor = MaterialTheme.colorScheme.surfaceVariant,
                shape = RoundedCornerShape(12.dp),
                borderColor = MaterialTheme.colorScheme.outline,
                modifier = Modifier.size(42.dp)
            ) {
                Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                    Icon(
                        imageVector = entry.icon,
                        contentDescription = entry.title,
                        tint = MaterialTheme.colorScheme.tertiary,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = entry.title,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = entry.description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                entry.statusBadge?.let { badge ->
                    Spacer(modifier = Modifier.height(4.dp))
                    StatusPill(label = badge, tone = entry.badgeTone)
                }
            }
            Icon(
                Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
