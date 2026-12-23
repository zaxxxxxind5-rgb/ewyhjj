package com.example.features.vision

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Cameraswitch
import androidx.compose.material.icons.filled.FlashOff
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.features.main.NyvoraViewModel
import com.example.ui.components.LiquidGlassButton
import com.example.ui.components.LiquidGlassIconButton
import com.example.ui.components.LiquidGlassSurface
import com.example.ui.components.LiquidGlassTonalButton
import com.example.ui.components.NyvoraAvatarBackgroundShell
import com.example.ui.components.NyvoraCard
import com.example.ui.components.NyvoraScreenTopBar
import com.example.ui.components.PillTone
import com.example.ui.components.StatusPill
import com.example.ui.components.nyvoraGlassTextFieldColors
import com.example.ui.components.nyvoraGlassDialogContainerColor
import com.example.ui.components.nyvoraGlassDialogTitleColor
import com.example.ui.components.nyvoraGlassDialogTextColor
import com.example.ui.components.nyvoraGlassDialogShape

/**
 * On-demand CameraX Visual Lens screen.
 *
 * Privacy & honesty guarantees:
 * - Requires explicit runtime CAMERA permission.
 * - Captures a frame ONLY when the user taps Capture & Analyze.
 * - No hidden background recording and NO facial recognition.
 * - Images are saved to Visual Memory ONLY when the user explicitly confirms Save.
 */
@Composable
fun VisualLensScreen(
    viewModel: NyvoraViewModel,
    onBack: () -> Unit,
    onRequestCameraPermission: () -> Unit,
    onOpenVisualMemories: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val perms by viewModel.permissions.collectAsStateWithLifecycle()
    val lensUiState by viewModel.visualLensState.collectAsStateWithLifecycle()

    var lensFacing by remember { mutableIntStateOf(CameraSelector.LENS_FACING_BACK) }
    var torchEnabled by remember { mutableStateOf(false) }
    var promptInput by remember { mutableStateOf("What is shown in this frame? Read any visible text, error messages, or objects clearly.") }
    var cameraError by remember { mutableStateOf<String?>(null) }
    var cameraInstance by remember { mutableStateOf<Camera?>(null) }
    var imageCapture by remember { mutableStateOf<ImageCapture?>(null) }
    var showSaveDialog by remember { mutableStateOf(false) }
    var saveCaption by remember { mutableStateOf("") }
    var saveTags by remember { mutableStateOf("lens") }
    val captureExecutor = remember { java.util.concurrent.Executors.newSingleThreadExecutor() }

    DisposableEffect(captureExecutor) {
        onDispose { captureExecutor.shutdown() }
    }

    NyvoraAvatarBackgroundShell {
        Column(modifier = Modifier.fillMaxSize()) {
            NyvoraScreenTopBar(
                title = "Visual Lens",
                subtitle = "On-demand CameraX AI vision (no hidden capture)",
                onBack = onBack,
                actions = {
                    LiquidGlassIconButton(
                        onClick = onOpenVisualMemories,
                        modifier = Modifier.testTag("visual_lens_open_memories_btn")
                    ) {
                        Icon(
                            imageVector = Icons.Default.PhotoLibrary,
                            contentDescription = "Open Visual Memories",
                            tint = MaterialTheme.colorScheme.tertiary
                        )
                    }
                }
            )

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (!perms.cameraGranted) {
                    NyvoraCard {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            StatusPill(label = "Camera Permission Required", tone = PillTone.WARNING)
                            Text(
                                text = "Visual Lens uses your camera strictly on demand when you tap Capture & Analyze. No hidden recording or facial recognition is performed.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            LiquidGlassButton(
                                onClick = onRequestCameraPermission,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("visual_lens_grant_camera_btn")
                            ) {
                                Icon(Icons.Default.CameraAlt, contentDescription = null)
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Allow Camera Access")
                            }
                        }
                    }
                } else {
                    val captured = lensUiState.capturedBitmap
                    LiquidGlassSurface(
                        shape = RoundedCornerShape(24.dp),
                        tintColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                        borderColor = MaterialTheme.colorScheme.outline,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(300.dp)
                    ) {
                        Box(modifier = Modifier.fillMaxSize()) {
                            if (captured != null && !captured.isRecycled) {
                                Image(
                                    bitmap = captured.asImageBitmap(),
                                    contentDescription = "Captured Visual Lens frame",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .clip(RoundedCornerShape(24.dp))
                                )
                            } else {
                                CameraXPreviewBox(
                                    lensFacing = lensFacing,
                                    torchEnabled = torchEnabled,
                                    lifecycleOwner = lifecycleOwner,
                                    onCameraReady = { cam, capture ->
                                        cameraInstance = cam
                                        imageCapture = capture
                                        cameraError = null
                                    },
                                    onError = { err ->
                                        cameraInstance = null
                                        imageCapture = null
                                        torchEnabled = false
                                        cameraError = err
                                    }
                                )
                            }

                            // Top overlay controls (flip + flash)
                            if (captured == null) {
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .padding(10.dp)
                                ) {
                                    LiquidGlassIconButton(
                                        onClick = {
                                            val cam = cameraInstance
                                            if (cam == null || !cam.cameraInfo.hasFlashUnit()) {
                                                torchEnabled = false
                                                cameraError = "Flash/torch is not available on this lens."
                                            } else {
                                                val next = !torchEnabled
                                                torchEnabled = next
                                                runCatching { cam.cameraControl.enableTorch(next) }
                                                    .onFailure {
                                                        torchEnabled = false
                                                        cameraError = "Unable to toggle flash."
                                                    }
                                            }
                                        },
                                        modifier = Modifier.testTag("visual_lens_flash_btn")
                                    ) {
                                        Icon(
                                            imageVector = if (torchEnabled) Icons.Default.FlashOn else Icons.Default.FlashOff,
                                            contentDescription = if (torchEnabled) "Turn flash off" else "Turn flash on",
                                            tint = Color.White
                                        )
                                    }
                                    LiquidGlassIconButton(
                                        onClick = {
                                            torchEnabled = false
                                            lensFacing = if (lensFacing == CameraSelector.LENS_FACING_BACK) {
                                                CameraSelector.LENS_FACING_FRONT
                                            } else {
                                                CameraSelector.LENS_FACING_BACK
                                            }
                                        },
                                        modifier = Modifier.testTag("visual_lens_flip_btn")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Cameraswitch,
                                            contentDescription = "Switch camera lens",
                                            tint = Color.White
                                        )
                                    }
                                }
                            }

                            if (lensUiState.isAnalyzing) {
                                Surface(
                                    color = Color(0x99000000),
                                    modifier = Modifier.fillMaxSize()
                                ) {
                                    Column(
                                        verticalArrangement = Arrangement.Center,
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        modifier = Modifier.fillMaxSize()
                                    ) {
                                        CircularProgressIndicator(color = MaterialTheme.colorScheme.tertiary)
                                        Spacer(modifier = Modifier.height(8.dp))
                                        Text(
                                            "Analyzing frame with Gemini...",
                                            color = Color.White,
                                            style = MaterialTheme.typography.bodyMedium
                                        )
                                    }
                                }
                            }
                        }
                    }

                    if (!cameraError.isNullOrBlank()) {
                        StatusPill(label = cameraError!!, tone = PillTone.ERROR)
                    }

                    OutlinedTextField(
                        value = promptInput,
                        onValueChange = { promptInput = it },
                        label = { Text("What should I inspect?") },
                        minLines = 2,
                        maxLines = 4,
                        shape = RoundedCornerShape(16.dp),
                        colors = nyvoraGlassTextFieldColors(),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("visual_lens_prompt_input")
                    )

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        if (captured == null) {
                            LiquidGlassButton(
                                onClick = {
                                    val capture = imageCapture
                                    if (capture == null) {
                                        cameraError = "Camera is still initializing."
                                    } else {
                                        val mainExec = ContextCompat.getMainExecutor(context)
                                        capture.takePicture(
                                            captureExecutor,
                                            object : ImageCapture.OnImageCapturedCallback() {
                                                override fun onCaptureSuccess(image: ImageProxy) {
                                                    val bitmap = try {
                                                        imageProxyToRotatedBitmap(image, maxDim = 1600)
                                                    } finally {
                                                        image.close()
                                                    }
                                                    mainExec.execute {
                                                        if (bitmap != null) {
                                                            cameraError = null
                                                            viewModel.analyzeVisualLensFrame(bitmap, promptInput)
                                                        } else {
                                                            cameraError = "Could not decode captured frame."
                                                        }
                                                    }
                                                }

                                                override fun onError(exception: ImageCaptureException) {
                                                    mainExec.execute {
                                                        cameraError = exception.localizedMessage ?: "Capture failed."
                                                    }
                                                }
                                            }
                                        )
                                    }
                                },
                                enabled = !lensUiState.isAnalyzing,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(50.dp)
                                    .testTag("visual_lens_capture_btn")
                            ) {
                                Icon(Icons.Default.CameraAlt, contentDescription = null)
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Capture & Analyze")
                            }
                        } else {
                            LiquidGlassTonalButton(
                                onClick = { viewModel.clearVisualLensFrame() },
                                modifier = Modifier
                                    .weight(1f)
                                    .height(50.dp)
                                    .testTag("visual_lens_retake_btn")
                            ) {
                                Icon(Icons.Default.Refresh, contentDescription = null)
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Retake")
                            }
                            LiquidGlassButton(
                                onClick = {
                                    saveCaption = lensUiState.analysisText.take(60).ifBlank { "Visual Lens capture" }
                                    showSaveDialog = true
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .height(50.dp)
                                    .testTag("visual_lens_save_memory_btn")
                            ) {
                                Icon(Icons.Default.BookmarkAdd, contentDescription = null)
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Save Memory")
                            }
                        }
                    }

                    if (!lensUiState.errorMessage.isNullOrBlank()) {
                        NyvoraCard {
                            StatusPill(label = "Analysis Error", tone = PillTone.ERROR)
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = lensUiState.errorMessage!!,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    if (lensUiState.analysisText.isNotBlank()) {
                        NyvoraCard {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        "AI Visual Analysis",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    if (lensUiState.savedSuccess) {
                                        StatusPill(label = "Saved to Memory", tone = PillTone.SUCCESS)
                                    }
                                }
                                Text(
                                    text = lensUiState.analysisText,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }

                    NyvoraCard {
                        Text(
                            text = "Privacy Note: Camera frames are captured only on button tap and analyzed via Firebase AI Logic (Gemini). Nothing is saved to Visual Memories unless you tap Save Memory. Facial recognition is not used.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }

    if (showSaveDialog) {
        AlertDialog(
            containerColor = nyvoraGlassDialogContainerColor(),
            titleContentColor = nyvoraGlassDialogTitleColor(),
            textContentColor = nyvoraGlassDialogTextColor(),
            shape = nyvoraGlassDialogShape(),
            tonalElevation = 0.dp,
            onDismissRequest = { showSaveDialog = false },
            title = { Text("Save to Visual Memory") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = saveCaption,
                        onValueChange = { saveCaption = it },
                        label = { Text("Caption") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("visual_memory_caption_input")
                    )
                    OutlinedTextField(
                        value = saveTags,
                        onValueChange = { saveTags = it },
                        label = { Text("Tags (comma separated)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("visual_memory_tags_input")
                    )
                    Text(
                        "Stored privately inside app storage on this device.",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.saveCurrentVisualLensToMemory(
                            caption = saveCaption,
                            tags = saveTags
                        )
                        showSaveDialog = false
                    },
                    modifier = Modifier.testTag("visual_memory_confirm_save_btn")
                ) {
                    Text("Save")
                }
            },
            dismissButton = {
                TextButton(onClick = { showSaveDialog = false }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun CameraXPreviewBox(
    lensFacing: Int,
    torchEnabled: Boolean,
    lifecycleOwner: androidx.lifecycle.LifecycleOwner,
    onCameraReady: (Camera, ImageCapture) -> Unit,
    onError: (String) -> Unit
) {
    val context = LocalContext.current
    val previewView = remember {
        PreviewView(context).apply {
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
            scaleType = PreviewView.ScaleType.FILL_CENTER
        }
    }

    DisposableEffect(lensFacing, lifecycleOwner) {
        val providerFuture = ProcessCameraProvider.getInstance(context)
        val executor = ContextCompat.getMainExecutor(context)
        var boundProvider: ProcessCameraProvider? = null
        var disposed = false

        val listener = Runnable {
            if (disposed) return@Runnable
            runCatching {
                val provider = providerFuture.get()
                if (disposed) {
                    runCatching { provider.unbindAll() }
                    return@Runnable
                }
                boundProvider = provider
                val preview = Preview.Builder().build().also {
                    it.setSurfaceProvider(previewView.surfaceProvider)
                }
                val capture = ImageCapture.Builder()
                    .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                    .build()
                val selector = CameraSelector.Builder()
                    .requireLensFacing(lensFacing)
                    .build()
                provider.unbindAll()
                val camera = provider.bindToLifecycle(lifecycleOwner, selector, preview, capture)
                if (torchEnabled && camera.cameraInfo.hasFlashUnit()) {
                    camera.cameraControl.enableTorch(true)
                }
                onCameraReady(camera, capture)
            }.onFailure { err ->
                if (!disposed) {
                    onError(err.localizedMessage ?: "Camera preview unavailable on this device.")
                }
            }
        }
        providerFuture.addListener(listener, executor)

        onDispose {
            disposed = true
            runCatching { boundProvider?.unbindAll() }
        }
    }

    AndroidView(
        factory = { previewView },
        modifier = Modifier
            .fillMaxSize()
            .clip(RoundedCornerShape(24.dp))
    )
}

private fun imageProxyToRotatedBitmap(image: ImageProxy, maxDim: Int = 1600): Bitmap? {
    return runCatching {
        val buffer = image.planes.firstOrNull()?.buffer ?: return null
        val bytes = ByteArray(buffer.remaining())
        buffer.get(bytes)

        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        var sampleSize = 1
        val largest = maxOf(bounds.outWidth, bounds.outHeight)
        while (largest / sampleSize > maxDim * 2) {
            sampleSize *= 2
        }

        val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
        val raw = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, decodeOpts) ?: return null
        val rotation = image.imageInfo.rotationDegrees
        val rotated = if (rotation == 0) {
            raw
        } else {
            val matrix = Matrix().apply { postRotate(rotation.toFloat()) }
            Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, matrix, true).also {
                if (it !== raw) raw.recycle()
            }
        }
        val finalLargest = maxOf(rotated.width, rotated.height)
        if (finalLargest > maxDim && finalLargest > 0) {
            val scale = maxDim.toFloat() / finalLargest.toFloat()
            val tw = (rotated.width * scale).toInt().coerceAtLeast(1)
            val th = (rotated.height * scale).toInt().coerceAtLeast(1)
            Bitmap.createScaledBitmap(rotated, tw, th, true).also {
                if (it !== rotated) rotated.recycle()
            }
        } else {
            rotated
        }
    }.getOrNull()
}
