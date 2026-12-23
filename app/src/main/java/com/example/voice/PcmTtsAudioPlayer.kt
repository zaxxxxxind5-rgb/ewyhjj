package com.example.voice

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs
import kotlin.math.sqrt

data class WavPcmData(
    val sampleRateHz: Int,
    val channels: Int,
    val bitsPerSample: Int,
    val samples: ShortArray
)

data class PcmFrameAnalysis(
    val normalizedAmplitude: Float,
    val peakAmplitude: Float,
    val zeroCrossingRate: Float,
    val isSilent: Boolean,
    val visemeShape: VisemeShape
)

/**
 * Pure JVM-safe WAV PCM16 parser and real-time acoustic envelope/viseme analyzer.
 * Computes frame RMS energy, noise-gate silence detection, and zero-crossing rate
 * directly from synthesized PCM16 speech samples.
 */
object PcmLipSyncAnalyzer {
    private const val SILENCE_RAW_RMS_THRESHOLD = 0.014f

    fun parseWavFile(file: File): WavPcmData? {
        if (!file.exists() || !file.isFile) return null
        val bytes = runCatching { file.readBytes() }.getOrNull() ?: return null
        return parseWavBytes(bytes)
    }

    fun parseWavBytes(bytes: ByteArray): WavPcmData? {
        if (bytes.size < 44) return null
        val riff = String(bytes, 0, 4, Charsets.US_ASCII)
        val wave = String(bytes, 8, 4, Charsets.US_ASCII)
        if (riff != "RIFF" || wave != "WAVE") return null

        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        var offset = 12
        var audioFormat = -1
        var channels = 1
        var sampleRate = 22050
        var bitsPerSample = 16
        var dataOffset = -1
        var dataSize = 0

        while (offset + 8 <= bytes.size) {
            val chunkId = String(bytes, offset, 4, Charsets.US_ASCII)
            val chunkSize = buf.getInt(offset + 4)
            val safeChunkSize = if (chunkSize < 0) 0 else chunkSize
            val bodyStart = offset + 8

            if (chunkId == "fmt " && bodyStart + 16 <= bytes.size) {
                audioFormat = buf.getShort(bodyStart).toInt() and 0xFFFF
                channels = buf.getShort(bodyStart + 2).toInt() and 0xFFFF
                sampleRate = buf.getInt(bodyStart + 4)
                bitsPerSample = buf.getShort(bodyStart + 14).toInt() and 0xFFFF
            } else if (chunkId == "data" && bodyStart <= bytes.size) {
                dataOffset = bodyStart
                dataSize = safeChunkSize.coerceAtMost(bytes.size - bodyStart)
                break
            }

            // RIFF chunks are word-aligned (padded to even byte boundary)
            val paddedSize = safeChunkSize + (safeChunkSize and 1)
            val next = bodyStart + paddedSize
            if (next <= offset) break
            offset = next
        }

        if (audioFormat != 1 || bitsPerSample != 16 || dataOffset < 0 || dataSize < 2 || channels < 1 || sampleRate <= 0) {
            return null
        }

        val frameByteSize = channels * 2
        val totalFrames = dataSize / frameByteSize
        if (totalFrames <= 0) return null

        val monoSamples = ShortArray(totalFrames)
        var cursor = dataOffset
        for (i in 0 until totalFrames) {
            if (channels == 1) {
                monoSamples[i] = buf.getShort(cursor)
            } else {
                var sum = 0
                for (ch in 0 until channels) {
                    sum += buf.getShort(cursor + ch * 2).toInt()
                }
                monoSamples[i] = (sum / channels).toShort()
            }
            cursor += frameByteSize
        }

        return WavPcmData(
            sampleRateHz = sampleRate,
            channels = 1,
            bitsPerSample = 16,
            samples = monoSamples
        )
    }

    fun analyzePcm16Frame(samples: ShortArray, sampleRateHz: Int): PcmFrameAnalysis {
        if (samples.isEmpty()) {
            return PcmFrameAnalysis(0f, 0f, 0f, isSilent = true, visemeShape = VisemeShape.REST)
        }
        var sumSq = 0.0
        var maxAbs = 0
        var zeroCrossings = 0
        var prevSign = samples[0] >= 0

        for (i in samples.indices) {
            val s = samples[i].toInt()
            val absVal = abs(s)
            if (absVal > maxAbs) maxAbs = absVal
            val norm = s / 32768.0
            sumSq += norm * norm
            val sign = s >= 0
            if (i > 0 && sign != prevSign && absVal > 180) {
                zeroCrossings++
            }
            prevSign = sign
        }

        val rawRms = sqrt(sumSq / samples.size).toFloat()
        val peak = (maxAbs / 32768f).coerceIn(0f, 1f)
        val zcr = if (samples.size > 1) zeroCrossings.toFloat() / (samples.size - 1).toFloat() else 0f

        if (rawRms < SILENCE_RAW_RMS_THRESHOLD) {
            return PcmFrameAnalysis(
                normalizedAmplitude = 0f,
                peakAmplitude = peak,
                zeroCrossingRate = zcr,
                isSilent = true,
                visemeShape = VisemeShape.REST
            )
        }

        // Dynamic speech envelope curve so conversational speech articulates clearly without clipping
        val scaledAmp = ((rawRms - SILENCE_RAW_RMS_THRESHOLD) * 4.4f).coerceIn(0.08f, 1f)
        val viseme = when {
            zcr > 0.22f && scaledAmp < 0.72f -> VisemeShape.TH
            scaledAmp >= 0.48f && zcr <= 0.16f -> VisemeShape.AA
            scaledAmp >= 0.18f && zcr < 0.10f -> VisemeShape.OO
            scaledAmp >= 0.18f -> VisemeShape.EE
            else -> VisemeShape.MM
        }

        return PcmFrameAnalysis(
            normalizedAmplitude = scaledAmp,
            peakAmplitude = peak,
            zeroCrossingRate = zcr,
            isSilent = false,
            visemeShape = viseme
        )
    }
}

/**
 * Streams synthesized PCM16 WAV speech through `AudioTrack` while feeding exact currently-playing
 * PCM frames to [LipSyncController] and supporting true sample-offset Pause / Resume / Stop.
 */
class PcmTtsAudioPlayer(
    private val lipSyncController: LipSyncController
) {
    private val pausedFlag = AtomicBoolean(false)
    private val stoppedFlag = AtomicBoolean(false)
    @Volatile
    private var activeTrack: AudioTrack? = null
    @Volatile
    private var outputVolume: Float = 1.0f

    val isPaused: Boolean
        get() = pausedFlag.get()

    fun setVolume(volume: Float) {
        val clamped = volume.coerceIn(0f, 1f)
        outputVolume = clamped
        runCatching { activeTrack?.setVolume(clamped) }
    }

    suspend fun playWavData(
        wav: WavPcmData,
        onPausedChanged: (Boolean) -> Unit = {}
    ): Boolean = withContext(Dispatchers.IO) {
        stoppedFlag.set(false)
        pausedFlag.set(false)

        val channelMask = AudioFormat.CHANNEL_OUT_MONO
        val encoding = AudioFormat.ENCODING_PCM_16BIT
        val minBuf = AudioTrack.getMinBufferSize(wav.sampleRateHz, channelMask, encoding)
            .coerceAtLeast(wav.sampleRateHz / 10 * 2)

        val track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANT)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(encoding)
                    .setSampleRate(wav.sampleRateHz)
                    .setChannelMask(channelMask)
                    .build()
            )
            .setBufferSizeInBytes(minBuf * 2)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()

        activeTrack = track
        runCatching { track.setVolume(outputVolume) }
        try {
            track.play()
            // ~28ms frame size for smooth 35fps lip-sync matching output audio
            val frameSamples = (wav.sampleRateHz / 36).coerceIn(256, 2048)
            var index = 0
            while (index < wav.samples.size && !stoppedFlag.get()) {
                if (pausedFlag.get()) {
                    runCatching { track.pause() }
                    lipSyncController.onSpeechPaused()
                    onPausedChanged(true)
                    while (pausedFlag.get() && !stoppedFlag.get()) {
                        delay(25L)
                    }
                    if (stoppedFlag.get()) break
                    onPausedChanged(false)
                    runCatching { track.play() }
                }

                val end = (index + frameSamples).coerceAtMost(wav.samples.size)
                val chunk = wav.samples.copyOfRange(index, end)
                lipSyncController.updateFromPcm16Samples(chunk, wav.sampleRateHz, isSpeaking = true)

                val written = track.write(chunk, 0, chunk.size, AudioTrack.WRITE_BLOCKING)
                if (written < 0) {
                    return@withContext false
                }
                index = end
            }

            if (!stoppedFlag.get()) {
                // Allow AudioTrack buffered tail to finish cleanly
                val tailDelayMs = ((minBuf.toFloat() / (wav.sampleRateHz * 2f)) * 450f).toLong().coerceIn(40L, 180L)
                delay(tailDelayMs)
            }
            !stoppedFlag.get()
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Exception) {
            false
        } finally {
            runCatching {
                if (track.playState == AudioTrack.PLAYSTATE_PLAYING || track.playState == AudioTrack.PLAYSTATE_PAUSED) {
                    track.stop()
                }
            }
            runCatching { track.release() }
            if (activeTrack === track) {
                activeTrack = null
            }
            pausedFlag.set(false)
        }
    }

    fun pause() {
        pausedFlag.set(true)
        runCatching { activeTrack?.pause() }
        lipSyncController.onSpeechPaused()
    }

    fun resume() {
        pausedFlag.set(false)
        runCatching { activeTrack?.play() }
    }

    fun stop() {
        stoppedFlag.set(true)
        pausedFlag.set(false)
        runCatching {
            activeTrack?.pause()
            activeTrack?.flush()
            activeTrack?.stop()
        }
    }
}
