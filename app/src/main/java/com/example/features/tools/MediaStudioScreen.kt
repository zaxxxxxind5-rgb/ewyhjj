package com.example.features.tools

import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.ImageSearch
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.core.media.AudioAnalysisUiState
import com.example.core.media.ImageAnalysisUiState
import com.example.core.media.ImageStudioUiState
import com.example.core.media.MediaAspectOption
import com.example.core.media.MediaStudioEngine
import com.example.core.media.VideoAnalysisUiState
import com.example.core.media.VideoMetadataReport
import com.example.features.main.NyvoraViewModel
import com.example.ui.components.LiquidGlassButton
import com.example.ui.components.LiquidGlassTonalButton
import com.example.ui.components.NyvoraAvatarBackgroundShell
import com.example.ui.components.NyvoraCard
import com.example.ui.components.NyvoraScreenTopBar
import com.example.ui.components.PillTone
import com.example.ui.components.StatusPill
import com.example.ui.components.nyvoraGlassTextFieldColors
import com.example.ui.theme.NyvoraError
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MediaStudioScreen(
    viewModel: NyvoraViewModel,
    onBack: () -> Unit
) {
    BackHandler { onBack() }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val engine = remember(context) { MediaStudioEngine(context) }

    var selectedTab by remember { mutableIntStateOf(0) } // 0 = Image Studio, 1 = Video & Media
    var prompt by remember { mutableStateOf("") }
    var aspect by remember { mutableStateOf(MediaAspectOption.SQUARE) }
    var refBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var imageState by remember { mutableStateOf<ImageStudioUiState>(ImageStudioUiState.Idle) }
    var imageAnalysisState by remember { mutableStateOf<ImageAnalysisUiState>(ImageAnalysisUiState.Idle) }

    var selectedVideoUri by remember { mutableStateOf<Uri?>(null) }
    var videoMeta by remember { mutableStateOf<VideoMetadataReport?>(null) }
    var videoQuestion by remember { mutableStateOf("Summarize this video, key moments, and any visible text.") }
    var videoState by remember { mutableStateOf<VideoAnalysisUiState>(VideoAnalysisUiState.Idle) }

    var selectedAudioUri by remember { mutableStateOf<Uri?>(null) }
    var audioQuestion by remember { mutableStateOf("Transcribe key speech and summarize the main points and action items.") }
    var audioState by remember { mutableStateOf<AudioAnalysisUiState>(AudioAnalysisUiState.Idle) }

    val imagePicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            scope.launch {
                val decoded = withContext(Dispatchers.IO) {
                    runCatching {
                        val maxDim = 1536
                        val raw = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                            ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { dec, info, _ ->
                                dec.isMutableRequired = false
                                dec.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                                val w = info.size.width
                                val h = info.size.height
                                val longest = maxOf(w, h)
                                if (longest > maxDim && longest > 0) {
                                    val scale = maxDim.toFloat() / longest.toFloat()
                                    dec.setTargetSize(
                                        (w * scale).toInt().coerceAtLeast(1),
                                        (h * scale).toInt().coerceAtLeast(1)
                                    )
                                }
                            }
                        } else {
                            @Suppress("DEPRECATION")
                            MediaStore.Images.Media.getBitmap(context.contentResolver, uri)
                        }
                        val longest = maxOf(raw.width, raw.height)
                        if (longest > maxDim && longest > 0) {
                            val scale = maxDim.toFloat() / longest.toFloat()
                            Bitmap.createScaledBitmap(
                                raw,
                                (raw.width * scale).toInt().coerceAtLeast(1),
                                (raw.height * scale).toInt().coerceAtLeast(1),
                                true
                            )
                        } else {
                            raw
                        }
                    }.getOrNull()
                }
                if (decoded != null) refBitmap = decoded
                else Toast.makeText(context, "Could not decode selected image.", Toast.LENGTH_SHORT).show()
            }
        }
    }

    val videoPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            selectedVideoUri = uri
            videoState = VideoAnalysisUiState.Idle
            scope.launch {
                engine.inspectVideoMetadata(uri)
                    .onSuccess { videoMeta = it }
                    .onFailure { videoState = VideoAnalysisUiState.Error("Failed reading video metadata: ${it.message}") }
            }
        }
    }

    val audioPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            selectedAudioUri = uri
            audioState = AudioAnalysisUiState.Idle
        }
    }

    fun runImageGeneration(targetPrompt: String) {
        scope.launch {
            imageState = ImageStudioUiState.Loading("Generating with ${MediaStudioEngine.IMAGE_MODEL_NAME} (typically 30–60s)...")
            imageState = engine.generateOrEditImage(targetPrompt, aspect, refBitmap)
        }
    }

    NyvoraAvatarBackgroundShell {
        Column(modifier = Modifier.fillMaxSize()) {
            NyvoraScreenTopBar(
                title = "Image & Video Studio",
                subtitle = "Real Gemini media tools with honest capability status",
                onBack = onBack
            )
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = selectedTab == 0,
                            onClick = { selectedTab = 0 },
                            label = { Text("Image Studio") },
                            modifier = Modifier.testTag("media_tab_image")
                        )
                        FilterChip(
                            selected = selectedTab == 1,
                            onClick = { selectedTab = 1 },
                            label = { Text("Video & Media") },
                            modifier = Modifier.testTag("media_tab_video")
                        )
                    }
                }

                if (selectedTab == 0) {
                    item {
                        NyvoraCard {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("Generate or Edit Image", style = MaterialTheme.typography.titleMedium)
                                StatusPill(label = MediaStudioEngine.IMAGE_MODEL_NAME, tone = PillTone.BLUE)
                            }
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = "Uses Firebase AI Logic (no API key required in app; Blaze billing & App Check apply). Errors are reported honestly with zero placeholder images.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(modifier = Modifier.height(10.dp))
                            OutlinedTextField(
                                value = prompt,
                                onValueChange = { prompt = it },
                                label = { Text("Describe the image or edit instruction") },
                                colors = nyvoraGlassTextFieldColors(),
                                minLines = 2,
                                modifier = Modifier.fillMaxWidth().testTag("media_image_prompt_input")
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                MediaAspectOption.entries.forEach { opt ->
                                    FilterChip(
                                        selected = aspect == opt,
                                        onClick = { aspect = opt },
                                        label = { Text(opt.label) }
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.height(8.dp))
                            if (refBitmap != null) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Image(
                                        bitmap = refBitmap!!.asImageBitmap(),
                                        contentDescription = "Reference image",
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.size(56.dp).clip(RoundedCornerShape(10.dp))
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text("Reference attached (Image-to-Image mode)", style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                                    IconButton(onClick = {
                                        refBitmap = null
                                        imageAnalysisState = ImageAnalysisUiState.Idle
                                    }) {
                                        Icon(Icons.Default.Close, contentDescription = "Remove reference image")
                                    }
                                }
                                Spacer(modifier = Modifier.height(6.dp))
                                LiquidGlassTonalButton(
                                    onClick = {
                                        val bmp = refBitmap ?: return@LiquidGlassTonalButton
                                        scope.launch {
                                            imageAnalysisState = ImageAnalysisUiState.Analyzing("Analyzing reference image via ${MediaStudioEngine.VIDEO_ANALYSIS_MODEL_NAME}...")
                                            imageAnalysisState = engine.analyzeImage(bmp, prompt)
                                        }
                                    },
                                    enabled = imageAnalysisState !is ImageAnalysisUiState.Analyzing,
                                    modifier = Modifier.fillMaxWidth().testTag("media_analyze_ref_image_btn")
                                ) {
                                    Icon(Icons.Default.ImageSearch, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Analyze Reference Image")
                                }
                                Spacer(modifier = Modifier.height(8.dp))
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                LiquidGlassTonalButton(
                                    onClick = {
                                        imagePicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                                    },
                                    modifier = Modifier.testTag("media_pick_ref_image_btn")
                                ) {
                                    Icon(Icons.Default.AddPhotoAlternate, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Reference")
                                }
                                LiquidGlassButton(
                                    onClick = { runImageGeneration(prompt) },
                                    enabled = imageState !is ImageStudioUiState.Loading,
                                    modifier = Modifier.weight(1f).testTag("media_generate_image_btn")
                                ) {
                                    Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(if (refBitmap != null) "Edit Image" else "Generate")
                                }
                            }
                        }
                    }

                    item {
                        when (val st = imageState) {
                            is ImageStudioUiState.Idle -> {
                                NyvoraCard {
                                    Text("Ready to generate", style = MaterialTheme.typography.titleSmall)
                                    Text(
                                        "Enter a prompt above or attach a reference photo using the zero-permission Android Photo Picker.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            is ImageStudioUiState.Loading -> {
                                NyvoraCard {
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                        CircularProgressIndicator(modifier = Modifier.size(28.dp))
                                        Column {
                                            Text("Synthesizing image...", style = MaterialTheme.typography.titleSmall)
                                            Text(st.statusText, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        }
                                    }
                                }
                            }
                            is ImageStudioUiState.Success -> {
                                NyvoraCard {
                                    Image(
                                        bitmap = st.bitmap.asImageBitmap(),
                                        contentDescription = "Generated image for ${st.prompt}",
                                        contentScale = ContentScale.Fit,
                                        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
                                    )
                                    Spacer(modifier = Modifier.height(10.dp))
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        LiquidGlassButton(
                                            onClick = {
                                                scope.launch {
                                                    engine.saveBitmapToGallery(st.bitmap, st.prompt)
                                                        .onSuccess { uri ->
                                                            imageState = st.copy(savedUri = uri.toString())
                                                            Toast.makeText(context, "Saved to Pictures/NYVORA", Toast.LENGTH_SHORT).show()
                                                        }
                                                        .onFailure {
                                                            Toast.makeText(context, "Save failed: ${it.message}", Toast.LENGTH_SHORT).show()
                                                        }
                                                }
                                            },
                                            modifier = Modifier.weight(1f).testTag("media_save_image_btn")
                                        ) {
                                            Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Text(if (st.savedUri != null) "Saved" else "Save to Gallery")
                                        }
                                        LiquidGlassTonalButton(
                                            onClick = { runImageGeneration(st.prompt) }
                                        ) {
                                            Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                                            Spacer(modifier = Modifier.width(4.dp))
                                            Text("Retry")
                                        }
                                    }
                                }
                            }
                            is ImageStudioUiState.Error -> {
                                NyvoraCard {
                                    StatusPill(label = "Generation Failed", tone = PillTone.ERROR)
                                    Spacer(modifier = Modifier.height(6.dp))
                                    Text(st.message, style = MaterialTheme.typography.bodySmall, color = NyvoraError)
                                    if (!st.retryPrompt.isNullOrBlank()) {
                                        Spacer(modifier = Modifier.height(8.dp))
                                        LiquidGlassTonalButton(onClick = { runImageGeneration(st.retryPrompt) }) {
                                            Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Text("Retry")
                                        }
                                    }
                                }
                            }
                        }
                    }

                    when (val iast = imageAnalysisState) {
                        is ImageAnalysisUiState.Analyzing -> item {
                            NyvoraCard {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    CircularProgressIndicator(modifier = Modifier.size(24.dp))
                                    Text(iast.message, style = MaterialTheme.typography.bodySmall)
                                }
                            }
                        }
                        is ImageAnalysisUiState.Success -> item {
                            NyvoraCard(modifier = Modifier.testTag("media_image_analysis_result")) {
                                StatusPill(label = "Image Analysis Complete", tone = PillTone.SUCCESS)
                                Spacer(modifier = Modifier.height(8.dp))
                                Text(iast.summary, style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                        is ImageAnalysisUiState.Error -> item {
                            NyvoraCard {
                                StatusPill(label = "Analysis Notice", tone = PillTone.WARNING)
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(iast.message, style = MaterialTheme.typography.bodySmall, color = NyvoraError)
                            }
                        }
                        ImageAnalysisUiState.Idle -> Unit
                    }
                } else {
                    item {
                        NyvoraCard {
                            Text("Local Video Inspection & AI Summarization", style = MaterialTheme.typography.titleMedium)
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = "Local: inspects video metadata (duration, resolution, size, bitrate). Cloud AI (Firebase Gemini): summarizes clips up to 20 MB.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(modifier = Modifier.height(10.dp))
                            LiquidGlassTonalButton(
                                onClick = {
                                    videoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
                                },
                                modifier = Modifier.testTag("media_pick_video_btn")
                            ) {
                                Icon(Icons.Default.Videocam, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Select Video (Photo Picker)")
                            }
                            videoMeta?.let { meta ->
                                Spacer(modifier = Modifier.height(10.dp))
                                Text(meta.displayName, style = MaterialTheme.typography.titleSmall)
                                Text(
                                    text = "${meta.width}x${meta.height} • ${meta.durationFormatted} • %.2f MB • ${meta.mimeType}".format(meta.sizeMb),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Spacer(modifier = Modifier.height(6.dp))
                                StatusPill(
                                    label = if (meta.eligibleForInlineAi) "Ready for AI Analysis (<= 20 MB)" else "Exceeds 20 MB Inline Limit",
                                    tone = if (meta.eligibleForInlineAi) PillTone.SUCCESS else PillTone.WARNING
                                )
                                Spacer(modifier = Modifier.height(10.dp))
                                OutlinedTextField(
                                    value = videoQuestion,
                                    onValueChange = { videoQuestion = it },
                                    label = { Text("What should NYVORA analyze or summarize?") },
                                    colors = nyvoraGlassTextFieldColors(),
                                    modifier = Modifier.fillMaxWidth()
                                )
                                Spacer(modifier = Modifier.height(8.dp))
                                LiquidGlassButton(
                                    onClick = {
                                        val uri = selectedVideoUri ?: return@LiquidGlassButton
                                        scope.launch {
                                            videoState = VideoAnalysisUiState.Analyzing("Analyzing video via ${MediaStudioEngine.VIDEO_ANALYSIS_MODEL_NAME}...")
                                            videoState = engine.summarizeVideo(uri, videoQuestion, meta)
                                        }
                                    },
                                    enabled = meta.eligibleForInlineAi && videoState !is VideoAnalysisUiState.Analyzing,
                                    modifier = Modifier.fillMaxWidth().testTag("media_analyze_video_btn")
                                ) {
                                    Text("Analyze & Summarize Video")
                                }
                            }
                        }
                    }

                    when (val vst = videoState) {
                        is VideoAnalysisUiState.Analyzing -> item {
                            NyvoraCard {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    CircularProgressIndicator(modifier = Modifier.size(24.dp))
                                    Text(vst.message, style = MaterialTheme.typography.bodySmall)
                                }
                            }
                        }
                        is VideoAnalysisUiState.Success -> item {
                            NyvoraCard {
                                StatusPill(label = "Analysis Complete", tone = PillTone.SUCCESS)
                                Spacer(modifier = Modifier.height(8.dp))
                                Text(vst.summary, style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                        is VideoAnalysisUiState.Error -> item {
                            NyvoraCard {
                                StatusPill(label = "Notice", tone = PillTone.WARNING)
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(vst.message, style = MaterialTheme.typography.bodySmall, color = NyvoraError)
                            }
                        }
                        VideoAnalysisUiState.Idle -> Unit
                    }

                    item {
                        NyvoraCard(modifier = Modifier.testTag("media_audio_analysis_card")) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("Audio Transcription & Analysis", style = MaterialTheme.typography.titleMedium)
                                StatusPill(label = MediaStudioEngine.VIDEO_ANALYSIS_MODEL_NAME, tone = PillTone.BLUE)
                            }
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = "Select an audio file (<= 20 MB) to transcribe key speech and summarize takeaways via Firebase Gemini.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(modifier = Modifier.height(10.dp))
                            LiquidGlassTonalButton(
                                onClick = { audioPicker.launch(arrayOf("audio/*")) },
                                modifier = Modifier.testTag("media_pick_audio_btn")
                            ) {
                                Icon(Icons.Default.GraphicEq, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(if (selectedAudioUri != null) "Change Audio File" else "Select Audio File")
                            }
                            if (selectedAudioUri != null) {
                                Spacer(modifier = Modifier.height(8.dp))
                                Text(
                                    text = selectedAudioUri?.lastPathSegment ?: "Audio attached",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Spacer(modifier = Modifier.height(8.dp))
                                OutlinedTextField(
                                    value = audioQuestion,
                                    onValueChange = { audioQuestion = it },
                                    label = { Text("What should NYVORA extract from this audio?") },
                                    colors = nyvoraGlassTextFieldColors(),
                                    modifier = Modifier.fillMaxWidth()
                                )
                                Spacer(modifier = Modifier.height(8.dp))
                                LiquidGlassButton(
                                    onClick = {
                                        val uri = selectedAudioUri ?: return@LiquidGlassButton
                                        scope.launch {
                                            audioState = AudioAnalysisUiState.Analyzing("Analyzing audio via ${MediaStudioEngine.VIDEO_ANALYSIS_MODEL_NAME}...")
                                            audioState = engine.analyzeAudio(uri, audioQuestion)
                                        }
                                    },
                                    enabled = audioState !is AudioAnalysisUiState.Analyzing,
                                    modifier = Modifier.fillMaxWidth().testTag("media_analyze_audio_btn")
                                ) {
                                    Text("Analyze Audio")
                                }
                            }
                            when (val ast = audioState) {
                                is AudioAnalysisUiState.Analyzing -> {
                                    Spacer(modifier = Modifier.height(10.dp))
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                        CircularProgressIndicator(modifier = Modifier.size(22.dp))
                                        Text(ast.message, style = MaterialTheme.typography.bodySmall)
                                    }
                                }
                                is AudioAnalysisUiState.Success -> {
                                    Spacer(modifier = Modifier.height(10.dp))
                                    StatusPill(label = "Audio Analysis Complete", tone = PillTone.SUCCESS)
                                    Spacer(modifier = Modifier.height(4.dp))
                                    Text(
                                        text = "${ast.displayName} • %.2f MB • ${ast.mimeType}".format(ast.sizeBytes / (1024.0 * 1024.0)),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Spacer(modifier = Modifier.height(6.dp))
                                    Text(ast.summary, style = MaterialTheme.typography.bodyMedium)
                                }
                                is AudioAnalysisUiState.Error -> {
                                    Spacer(modifier = Modifier.height(10.dp))
                                    StatusPill(label = "Audio Notice", tone = PillTone.WARNING)
                                    Spacer(modifier = Modifier.height(4.dp))
                                    Text(ast.message, style = MaterialTheme.typography.bodySmall, color = NyvoraError)
                                }
                                AudioAnalysisUiState.Idle -> Unit
                            }
                        }
                    }

                    item {
                        NyvoraCard(modifier = Modifier.testTag("video_generation_capability_card")) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("Video Generation & Editing Status", style = MaterialTheme.typography.titleSmall)
                                StatusPill(label = "External API Needed", tone = PillTone.WARNING)
                            }
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = "• Local on-device: Video metadata inspection & Photo Picker import.\n• Cloud AI (connected): Multimodal video & audio summarization (<= 20 MB) via Firebase Gemini.\n• Unavailable without external API: Text-to-video, image-to-video (e.g. Veo / Runway), and timeline video rendering.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }
    }
}
