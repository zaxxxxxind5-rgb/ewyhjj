package com.example.voice

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.os.Build
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File

enum class VoiceRecorderPhase(val label: String) {
    IDLE("Ready"),
    RECORDING("Recording"),
    PAUSED("Paused"),
    READY("Recorded"),
    PLAYING("Playing Preview")
}

data class VoiceRecorderUiState(
    val phase: VoiceRecorderPhase = VoiceRecorderPhase.IDLE,
    val durationMs: Long = 0L,
    val amplitudeRatio: Float = 0f,
    val outputFilePath: String? = null,
    val playbackPositionMs: Long = 0L,
    val errorMessage: String? = null
) {
    val hasSendableRecording: Boolean
        get() = (phase == VoiceRecorderPhase.READY || phase == VoiceRecorderPhase.PLAYING) &&
            !outputFilePath.isNullOrBlank()
}

interface RecorderBackend {
    fun start(outputFile: File): Boolean
    fun pause(): Boolean
    fun resume(): Boolean
    fun stop(): Boolean
    fun release()
    fun maxAmplitude(): Int
}

interface PlayerBackend {
    fun start(file: File, onCompleted: () -> Unit): Boolean
    fun stop()
    fun currentPositionMs(): Long
    fun release()
}

private class AndroidRecorderBackend(private val context: Context) : RecorderBackend {
    private var recorder: MediaRecorder? = null

    override fun start(outputFile: File): Boolean {
        release()
        outputFile.parentFile?.mkdirs()
        val mr = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            MediaRecorder(context)
        } else {
            @Suppress("DEPRECATION")
            MediaRecorder()
        }
        return try {
            mr.setAudioSource(MediaRecorder.AudioSource.MIC)
            mr.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            mr.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            mr.setAudioEncodingBitRate(96_000)
            mr.setAudioSamplingRate(44_100)
            mr.setOutputFile(outputFile.absolutePath)
            mr.prepare()
            mr.start()
            recorder = mr
            true
        } catch (_: Throwable) {
            runCatching { mr.release() }
            recorder = null
            false
        }
    }

    override fun pause(): Boolean {
        val mr = recorder ?: return false
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            runCatching { mr.pause(); true }.getOrDefault(false)
        } else {
            false
        }
    }

    override fun resume(): Boolean {
        val mr = recorder ?: return false
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            runCatching { mr.resume(); true }.getOrDefault(false)
        } else {
            false
        }
    }

    override fun stop(): Boolean {
        val mr = recorder ?: return false
        return try {
            mr.stop()
            true
        } catch (_: Throwable) {
            false
        } finally {
            runCatching { mr.release() }
            recorder = null
        }
    }

    override fun release() {
        runCatching { recorder?.release() }
        recorder = null
    }

    override fun maxAmplitude(): Int {
        return runCatching { recorder?.maxAmplitude ?: 0 }.getOrDefault(0)
    }
}

private class AndroidPlayerBackend : PlayerBackend {
    private var player: MediaPlayer? = null

    override fun start(file: File, onCompleted: () -> Unit): Boolean {
        stop()
        val mp = MediaPlayer()
        return try {
            mp.setDataSource(file.absolutePath)
            mp.setOnCompletionListener {
                stop()
                onCompleted()
            }
            mp.prepare()
            mp.start()
            player = mp
            true
        } catch (_: Throwable) {
            runCatching { mp.release() }
            player = null
            false
        }
    }

    override fun stop() {
        runCatching {
            player?.let { mp ->
                if (mp.isPlaying) mp.stop()
                mp.release()
            }
        }
        player = null
    }

    override fun currentPositionMs(): Long {
        return runCatching { player?.currentPosition?.toLong() ?: 0L }.getOrDefault(0L)
    }

    override fun release() = stop()
}

/**
 * Full-control voice message recorder supporting:
 * - Start
 * - Pause & Resume (API 24+)
 * - Stop -> Ready for Preview / Send
 * - Cancel -> stops immediately & deletes partial file so nothing incomplete is ever sent
 * - Delete completed recording
 * - Preview playback before sending
 */
class VoiceNoteRecorder(
    private val context: Context,
    private val recorderBackendFactory: (Context) -> RecorderBackend = { AndroidRecorderBackend(it) },
    private val playerBackendFactory: () -> PlayerBackend = { AndroidPlayerBackend() },
    private val clockMs: () -> Long = { System.currentTimeMillis() },
    private val permissionChecker: (Context) -> Boolean = { ctx ->
        ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
    }
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val _state = MutableStateFlow(VoiceRecorderUiState())
    val state: StateFlow<VoiceRecorderUiState> = _state.asStateFlow()

    private var recorderBackend: RecorderBackend? = null
    private var playerBackend: PlayerBackend? = null
    private var currentFile: File? = null
    private var accumulatedDurationMs = 0L
    private var segmentStartedAtMs = 0L
    private var tickerJob: Job? = null

    fun startRecording(onPrepareAudioFocusAndStopSpeech: () -> Unit = {}): Boolean {
        if (!permissionChecker(context)) {
            _state.value = _state.value.copy(errorMessage = "Microphone permission is required to record a voice note.")
            return false
        }
        cancelAndDeleteRecording()
        onPrepareAudioFocusAndStopSpeech()

        val dir = File(context.cacheDir, "nyvora_voice_notes").apply { mkdirs() }
        val file = File(dir, "voice_note_${clockMs()}.m4a")
        val backend = recorderBackendFactory(context)
        if (!backend.start(file)) {
            backend.release()
            runCatching { file.delete() }
            _state.value = VoiceRecorderUiState(
                phase = VoiceRecorderPhase.IDLE,
                errorMessage = "Could not open microphone for recording."
            )
            return false
        }

        recorderBackend = backend
        currentFile = file
        accumulatedDurationMs = 0L
        segmentStartedAtMs = clockMs()
        _state.value = VoiceRecorderUiState(
            phase = VoiceRecorderPhase.RECORDING,
            durationMs = 0L,
            amplitudeRatio = 0.08f,
            outputFilePath = file.absolutePath,
            errorMessage = null
        )
        startTicker()
        return true
    }

    fun pauseRecording(): Boolean {
        val cur = _state.value
        if (cur.phase != VoiceRecorderPhase.RECORDING) return false
        val backend = recorderBackend ?: return false
        if (!backend.pause()) {
            _state.value = cur.copy(errorMessage = "Pause is unavailable on this Android version.")
            return false
        }
        accumulatedDurationMs += (clockMs() - segmentStartedAtMs).coerceAtLeast(0L)
        tickerJob?.cancel()
        _state.value = cur.copy(
            phase = VoiceRecorderPhase.PAUSED,
            durationMs = accumulatedDurationMs,
            amplitudeRatio = 0f,
            errorMessage = null
        )
        return true
    }

    fun resumeRecording(): Boolean {
        val cur = _state.value
        if (cur.phase != VoiceRecorderPhase.PAUSED) return false
        val backend = recorderBackend ?: return false
        if (!backend.resume()) {
            _state.value = cur.copy(errorMessage = "Unable to resume voice recording.")
            return false
        }
        segmentStartedAtMs = clockMs()
        _state.value = cur.copy(
            phase = VoiceRecorderPhase.RECORDING,
            errorMessage = null
        )
        startTicker()
        return true
    }

    fun stopRecording(): File? {
        val cur = _state.value
        if (cur.phase != VoiceRecorderPhase.RECORDING && cur.phase != VoiceRecorderPhase.PAUSED) {
            return null
        }
        tickerJob?.cancel()
        if (cur.phase == VoiceRecorderPhase.RECORDING) {
            accumulatedDurationMs += (clockMs() - segmentStartedAtMs).coerceAtLeast(0L)
        }
        val stoppedCleanly = recorderBackend?.stop() ?: false
        recorderBackend = null

        val file = currentFile
        val hasValidFile = file != null && file.exists() && file.length() > 0L
        if (!stoppedCleanly || !hasValidFile || accumulatedDurationMs < 250L) {
            runCatching { file?.delete() }
            currentFile = null
            _state.value = VoiceRecorderUiState(
                phase = VoiceRecorderPhase.IDLE,
                errorMessage = if (accumulatedDurationMs < 250L) {
                    "Recording too short — discarded cleanly."
                } else {
                    "Recording stopped without valid audio."
                }
            )
            return null
        }

        _state.value = VoiceRecorderUiState(
            phase = VoiceRecorderPhase.READY,
            durationMs = accumulatedDurationMs,
            amplitudeRatio = 0f,
            outputFilePath = file!!.absolutePath,
            errorMessage = null
        )
        return file
    }

    fun togglePreviewPlayback(): Boolean {
        val cur = _state.value
        val file = currentFile ?: return false
        if (cur.phase == VoiceRecorderPhase.PLAYING) {
            playerBackend?.stop()
            tickerJob?.cancel()
            _state.value = cur.copy(phase = VoiceRecorderPhase.READY, playbackPositionMs = 0L)
            return true
        }
        if (cur.phase != VoiceRecorderPhase.READY || !file.exists()) return false

        val pb = playerBackend ?: playerBackendFactory().also { playerBackend = it }
        val ok = pb.start(file) {
            scope.launch {
                tickerJob?.cancel()
                val latest = _state.value
                if (latest.phase == VoiceRecorderPhase.PLAYING) {
                    _state.value = latest.copy(phase = VoiceRecorderPhase.READY, playbackPositionMs = 0L)
                }
            }
        }
        if (!ok) {
            _state.value = cur.copy(errorMessage = "Unable to play voice note preview.")
            return false
        }
        _state.value = cur.copy(phase = VoiceRecorderPhase.PLAYING, playbackPositionMs = 0L, errorMessage = null)
        startPlaybackTicker()
        return true
    }

    fun cancelAndDeleteRecording() {
        tickerJob?.cancel()
        runCatching { recorderBackend?.stop() }
        recorderBackend?.release()
        recorderBackend = null
        playerBackend?.stop()
        playerBackend?.release()
        playerBackend = null
        currentFile?.let { f -> runCatching { if (f.exists()) f.delete() } }
        currentFile = null
        accumulatedDurationMs = 0L
        _state.value = VoiceRecorderUiState(phase = VoiceRecorderPhase.IDLE)
    }

    fun consumeRecordedFileForSending(): Pair<File, Long>? {
        val cur = _state.value
        if (cur.phase == VoiceRecorderPhase.PLAYING) {
            playerBackend?.stop()
            tickerJob?.cancel()
        }
        if (!cur.hasSendableRecording) return null
        val file = currentFile ?: return null
        if (!file.exists() || file.length() == 0L) {
            cancelAndDeleteRecording()
            return null
        }
        val duration = cur.durationMs
        currentFile = null
        accumulatedDurationMs = 0L
        _state.value = VoiceRecorderUiState(phase = VoiceRecorderPhase.IDLE)
        return file to duration
    }

    fun clearError() {
        _state.value = _state.value.copy(errorMessage = null)
    }

    private fun startTicker() {
        tickerJob?.cancel()
        tickerJob = scope.launch {
            while (_state.value.phase == VoiceRecorderPhase.RECORDING) {
                val elapsed = accumulatedDurationMs + (clockMs() - segmentStartedAtMs).coerceAtLeast(0L)
                val rawAmp = recorderBackend?.maxAmplitude() ?: 0
                val normAmp = (rawAmp.toFloat() / 22_000f).coerceIn(0.06f, 1f)
                _state.value = _state.value.copy(
                    durationMs = elapsed,
                    amplitudeRatio = normAmp
                )
                delay(100L)
            }
        }
    }

    private fun startPlaybackTicker() {
        tickerJob?.cancel()
        tickerJob = scope.launch {
            while (_state.value.phase == VoiceRecorderPhase.PLAYING) {
                val pos = playerBackend?.currentPositionMs() ?: 0L
                _state.value = _state.value.copy(playbackPositionMs = pos)
                delay(120L)
            }
        }
    }
}
