package com.example.android.projection

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.Log
import android.view.WindowManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.example.MainActivity
import com.example.R
import com.example.android.accessibility.AccessibilityBridge
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.atomic.AtomicBoolean

data class ScreenCaptureState(
    val isActive: Boolean = false,
    val isStarting: Boolean = false,
    val isPaused: Boolean = false,
    val width: Int = 0,
    val height: Int = 0,
    val lastCapturedAt: Long? = null,
    val latestBitmap: Bitmap? = null,
    val statusNote: String = "Screen observation inactive",
    val lastError: String? = null
)

object ScreenCaptureCoordinator {
    private val _state = MutableStateFlow(ScreenCaptureState())
    val state: StateFlow<ScreenCaptureState> = _state.asStateFlow()

    internal fun update(transform: (ScreenCaptureState) -> ScreenCaptureState) {
        _state.value = transform(_state.value)
    }

    fun markPermissionDenied() {
        _state.value = _state.value.copy(
            isActive = false,
            isStarting = false,
            isPaused = false,
            latestBitmap = null,
            statusNote = "Screen sharing permission was declined",
            lastError = null
        )
    }

    fun getSafeSnapshotBitmap(): Bitmap? {
        val st = _state.value
        if (!st.isActive || st.isPaused) return null
        if (AccessibilityBridge.latestObservation.value.isSensitivePaused) return null
        val bmp = st.latestBitmap ?: return null
        return if (bmp.isRecycled) null else bmp
    }
}

class ScreenCaptureService : Service() {
    companion object {
        private const val TAG = "ScreenCaptureService"
        private const val CHANNEL_ID = "nyvora_screen_projection"
        private const val NOTIFICATION_ID = 4202
        const val ACTION_START = "com.example.action.PROJECTION_START"
        const val ACTION_PAUSE_TOGGLE = "com.example.action.PROJECTION_PAUSE"
        const val ACTION_STOP = "com.example.action.PROJECTION_STOP"
        const val EXTRA_RESULT_CODE = "result_code"
        const val EXTRA_RESULT_DATA = "result_data"
    }

    private var mediaProjection: MediaProjection? = null
    private var projectionCallback: MediaProjection.Callback? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null
    private val handler = Handler(Looper.getMainLooper())
    private val isProcessingStart = AtomicBoolean(false)
    @Volatile
    private var lastFrameSampleMs = 0L

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopCaptureSession("Screen observation stopped by user", error = null)
                stopSelfSafely()
                return START_NOT_STICKY
            }
            ACTION_PAUSE_TOGGLE -> {
                if (!ScreenCaptureCoordinator.state.value.isActive) {
                    stopSelfSafely()
                    return START_NOT_STICKY
                }
                val nextPaused = !ScreenCaptureCoordinator.state.value.isPaused
                ScreenCaptureCoordinator.update {
                    it.copy(
                        isPaused = nextPaused,
                        statusNote = if (nextPaused) "Screen sharing paused by user" else "Observing permitted screen"
                    )
                }
                updateNotification()
                return START_NOT_STICKY
            }
            ACTION_START -> {
                if (!isProcessingStart.compareAndSet(false, true)) {
                    Log.w(TAG, "Ignoring duplicate ACTION_START while projection initialization is in progress")
                    return START_NOT_STICKY
                }
                try {
                    val resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, Int.MIN_VALUE)
                    val resultData = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        intent.getParcelableExtra(EXTRA_RESULT_DATA, Intent::class.java)
                    } else {
                        @Suppress("DEPRECATION")
                        intent.getParcelableExtra(EXTRA_RESULT_DATA)
                    }

                    if (resultCode != Activity.RESULT_OK || resultData == null) {
                        Log.w(TAG, "Invalid MediaProjection result (resultCode=$resultCode, hasData=${resultData != null})")
                        ScreenCaptureCoordinator.markPermissionDenied()
                        stopSelfSafely()
                        return START_NOT_STICKY
                    }

                    // Tear down any previous projection cleanly BEFORE requesting a new foreground projection
                    if (mediaProjection != null || virtualDisplay != null) {
                        Log.i(TAG, "Cleaning up existing projection session before starting new session")
                        stopCaptureSession("Replacing previous screen sharing session", error = null)
                    }

                    createChannel()
                    val notif = buildNotification(isPaused = false)
                    try {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                            ServiceCompat.startForeground(
                                this,
                                NOTIFICATION_ID,
                                notif,
                                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
                            )
                        } else {
                            startForeground(NOTIFICATION_ID, notif)
                        }
                    } catch (t: Throwable) {
                        Log.e(TAG, "Failed to enter mediaProjection foreground state", t)
                        ScreenCaptureCoordinator.update {
                            ScreenCaptureState(
                                isActive = false,
                                isStarting = false,
                                statusNote = "Screen sharing could not start foreground service",
                                lastError = t.localizedMessage ?: "Foreground service permission required"
                            )
                        }
                        stopSelfSafely()
                        return START_NOT_STICKY
                    }

                    ScreenCaptureCoordinator.update {
                        it.copy(isStarting = true, lastError = null, statusNote = "Starting screen sharing...")
                    }
                    startMediaProjection(resultCode, resultData)
                } finally {
                    isProcessingStart.set(false)
                }
            }
            else -> {
                stopSelfSafely()
            }
        }
        return START_NOT_STICKY
    }

    private fun startMediaProjection(resultCode: Int, data: Intent) {
        try {
            val mpm = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as? MediaProjectionManager
            if (mpm == null) {
                failProjection("MediaProjectionManager unavailable on this device")
                return
            }
            val projection = mpm.getMediaProjection(resultCode, data)
            if (projection == null) {
                failProjection("Android did not grant a valid screen projection token")
                return
            }
            mediaProjection = projection

            val callback = object : MediaProjection.Callback() {
                override fun onStop() {
                    Log.i(TAG, "MediaProjection.Callback.onStop() received")
                    stopCaptureSession("Screen observation stopped", error = null)
                    stopSelfSafely()
                }

                override fun onCapturedContentResize(width: Int, height: Int) {
                    if (width > 0 && height > 0) {
                        Log.d(TAG, "Captured content resized to ${width}x$height")
                        resizeCaptureSurface(width, height)
                    }
                }

                override fun onCapturedContentVisibilityChanged(isVisible: Boolean) {
                    Log.d(TAG, "Captured content visibility changed: $isVisible")
                }
            }
            projectionCallback = callback
            projection.registerCallback(callback, handler)

            val (w, h) = computeTargetCaptureSize()
            setupInitialVirtualDisplay(projection, w, h)
        } catch (se: SecurityException) {
            Log.e(TAG, "SecurityException starting MediaProjection", se)
            failProjection("Screen sharing permission rejected or expired (${se.localizedMessage ?: "SecurityException"}). Please tap Start Screen Sharing again.")
        } catch (t: Throwable) {
            Log.e(TAG, "Unexpected error starting MediaProjection", t)
            failProjection(t.localizedMessage ?: "Failed to initialize screen observation")
        }
    }

    private fun failProjection(reason: String) {
        stopCaptureSession(statusNote = "Screen sharing stopped", error = reason)
        stopSelfSafely()
    }

    private fun computeTargetCaptureSize(): Pair<Int, Int> {
        val wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val bounds = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            wm.maximumWindowMetrics.bounds
        } else {
            val dm = resources.displayMetrics
            android.graphics.Rect(0, 0, dm.widthPixels, dm.heightPixels)
        }
        val rawW = bounds.width().coerceAtLeast(360)
        val rawH = bounds.height().coerceAtLeast(640)
        val scale = if (rawW > 720) 720f / rawW else 1f
        return (rawW * scale).toInt().coerceAtLeast(360) to (rawH * scale).toInt().coerceAtLeast(480)
    }

    private fun normalizeCaptureSize(rawWidth: Int, rawHeight: Int): Pair<Int, Int> {
        val scale = if (rawWidth > 768) 768f / rawWidth else 1f
        val targetW = (rawWidth * scale).toInt().coerceAtLeast(320)
        val targetH = (rawHeight * scale).toInt().coerceAtLeast(480)
        return targetW to targetH
    }

    private fun setupInitialVirtualDisplay(projection: MediaProjection, rawWidth: Int, rawHeight: Int) {
        val (targetW, targetH) = normalizeCaptureSize(rawWidth, rawHeight)
        val density = resources.configuration.densityDpi.coerceAtLeast(160)
        val reader = createConfiguredImageReader(targetW, targetH)
        imageReader = reader

        val vd = projection.createVirtualDisplay(
            "NyvoraScreenObservation",
            targetW,
            targetH,
            density,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            reader.surface,
            null,
            handler
        )
        if (vd == null) {
            failProjection("Unable to create VirtualDisplay for screen capture")
            return
        }
        virtualDisplay = vd

        ScreenCaptureCoordinator.update {
            it.copy(
                isActive = true,
                isStarting = false,
                isPaused = false,
                width = targetW,
                height = targetH,
                lastError = null,
                statusNote = "Observing screen (${targetW}x${targetH})"
            )
        }
    }

    /**
     * Android 14+ safe resize: updates the existing VirtualDisplay surface and dimensions
     * instead of calling createVirtualDisplay() a second time on the same MediaProjection token.
     */
    private fun resizeCaptureSurface(rawWidth: Int, rawHeight: Int) {
        try {
            val vd = virtualDisplay ?: return
            val (targetW, targetH) = normalizeCaptureSize(rawWidth, rawHeight)
            val currentState = ScreenCaptureCoordinator.state.value
            if (currentState.width == targetW && currentState.height == targetH) return

            val density = resources.configuration.densityDpi.coerceAtLeast(160)
            val newReader = createConfiguredImageReader(targetW, targetH)
            val oldReader = imageReader
            imageReader = newReader
            vd.resize(targetW, targetH, density)
            vd.setSurface(newReader.surface)
            runCatching { oldReader?.close() }

            ScreenCaptureCoordinator.update {
                it.copy(
                    width = targetW,
                    height = targetH,
                    statusNote = "Observing screen (${targetW}x${targetH})"
                )
            }
        } catch (t: Throwable) {
            Log.w(TAG, "Non-fatal resizeCaptureSurface error: ${t.message}")
        }
    }

    private fun createConfiguredImageReader(targetW: Int, targetH: Int): ImageReader {
        val reader = ImageReader.newInstance(targetW, targetH, PixelFormat.RGBA_8888, 2)
        reader.setOnImageAvailableListener({ r ->
            val image = try {
                r.acquireLatestImage()
            } catch (t: Throwable) {
                Log.d(TAG, "acquireLatestImage skipped: ${t.message}")
                null
            } ?: return@setOnImageAvailableListener

            try {
                val st = ScreenCaptureCoordinator.state.value
                if (st.isPaused || AccessibilityBridge.latestObservation.value.isSensitivePaused) {
                    return@setOnImageAvailableListener
                }
                val now = System.currentTimeMillis()
                if (now - lastFrameSampleMs < 900L) {
                    return@setOnImageAvailableListener
                }
                lastFrameSampleMs = now

                val plane = image.planes.firstOrNull() ?: return@setOnImageAvailableListener
                val pixelStride = plane.pixelStride
                val rowStride = plane.rowStride
                val imgW = image.width
                val imgH = image.height
                if (pixelStride <= 0 || imgW <= 0 || imgH <= 0) return@setOnImageAvailableListener

                val buffer = plane.buffer
                val rowPadding = (rowStride - pixelStride * imgW).coerceAtLeast(0)
                val paddedW = imgW + rowPadding / pixelStride
                if (paddedW <= 0) return@setOnImageAvailableListener

                val padded = Bitmap.createBitmap(paddedW, imgH, Bitmap.Config.ARGB_8888)
                padded.copyPixelsFromBuffer(buffer)
                val finalBmp = if (paddedW == imgW) {
                    padded
                } else {
                    Bitmap.createBitmap(padded, 0, 0, imgW, imgH).also {
                        padded.recycle()
                    }
                }

                ScreenCaptureCoordinator.update {
                    it.copy(
                        isActive = true,
                        isStarting = false,
                        width = imgW,
                        height = imgH,
                        lastCapturedAt = now,
                        latestBitmap = finalBmp,
                        lastError = null,
                        statusNote = "Observing screen (${imgW}x${imgH})"
                    )
                }
            } catch (t: Throwable) {
                Log.w(TAG, "Frame decode skipped cleanly: ${t.message}")
            } finally {
                runCatching { image.close() }
            }
        }, handler)
        return reader
    }

    private fun stopCaptureSession(statusNote: String, error: String?) {
        runCatching {
            projectionCallback?.let { cb -> mediaProjection?.unregisterCallback(cb) }
        }
        projectionCallback = null
        runCatching { virtualDisplay?.release() }
        virtualDisplay = null
        runCatching { imageReader?.close() }
        imageReader = null
        runCatching { mediaProjection?.stop() }
        mediaProjection = null
        ScreenCaptureCoordinator.update {
            ScreenCaptureState(
                isActive = false,
                isStarting = false,
                isPaused = false,
                latestBitmap = null,
                statusNote = statusNote,
                lastError = error
            )
        }
    }

    private fun stopSelfSafely() {
        runCatching { ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE) }
        runCatching { stopSelf() }
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NotificationManager::class.java)
            nm?.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    getString(R.string.notification_channel_projection_name),
                    NotificationManager.IMPORTANCE_LOW
                ).apply {
                    description = getString(R.string.notification_channel_projection_desc)
                }
            )
        }
    }

    private fun updateNotification() {
        val nm = getSystemService(NotificationManager::class.java)
        nm?.notify(NOTIFICATION_ID, buildNotification(ScreenCaptureCoordinator.state.value.isPaused))
    }

    private fun buildNotification(isPaused: Boolean): Notification {
        val openIntent = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE
        )
        val pauseIntent = PendingIntent.getService(
            this, 1,
            Intent(this, ScreenCaptureService::class.java).setAction(ACTION_PAUSE_TOGGLE),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val stopIntent = PendingIntent.getService(
            this, 2,
            Intent(this, ScreenCaptureService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher_round)
            .setContentTitle("NYVORA Screen Observation")
            .setContentText(if (isPaused) "Screen sharing paused" else "Observing permitted screen content")
            .setOngoing(true)
            .setContentIntent(openIntent)
            .addAction(0, if (isPaused) "Resume" else "Pause", pauseIntent)
            .addAction(0, "Stop", stopIntent)
            .build()
    }

    override fun onDestroy() {
        stopCaptureSession("Screen observation stopped", error = null)
        super.onDestroy()
    }
}
