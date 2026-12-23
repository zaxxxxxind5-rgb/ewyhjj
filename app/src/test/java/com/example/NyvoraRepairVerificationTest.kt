package com.example

import android.app.Application
import android.content.Context
import android.os.Looper
import android.speech.tts.TextToSpeech
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.android.device.DeviceControlManager
import com.example.core.common.ConversationToneAnalyzer
import com.example.core.common.ConversationalTone
import com.example.core.common.MemoryRetrievalEngine
import com.example.core.database.NyvoraDatabase
import com.example.domain.agent.AgentRuntimeHub
import com.example.domain.agent.NyvoraAgentContainer
import com.example.features.home.ChatScreen
import com.example.features.home.HomeScreen
import com.example.features.home.LiveVoiceScreen
import com.example.features.main.NyvoraViewModel
import com.example.features.settings.AboutNyvoraScreen
import com.example.features.tools.DeviceControlScreen
import com.example.ui.theme.NyvoraTheme
import com.example.voice.AvatarExpression
import com.example.voice.LipSyncController
import com.example.voice.LipSyncSourceMode
import com.example.voice.NyvoraVoiceEngine
import com.example.voice.PcmLipSyncAnalyzer
import com.example.voice.TtsListenerCallbacks
import com.example.voice.TtsPlaybackBackend
import com.example.voice.VisemeShape
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import kotlin.math.PI
import kotlin.math.sin

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class NyvoraRepairVerificationTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var context: Context
    private lateinit var db: NyvoraDatabase

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, NyvoraDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun tearDown() {
        runCatching {
            val container = NyvoraAgentContainer.getInstance(context)
            container.voiceEngine.resetToStandby()
            container.lipSyncController.resetToIdle()
        }
        AgentRuntimeHub.requestStopActiveTask()
        db.close()
    }

    private class FakeTtsBackend(
        private val callbacks: TtsListenerCallbacks
    ) : TtsPlaybackBackend {
        override var isReady: Boolean = true
        override val activeVoiceName: String = "en-us-x-sfg-female-local"
        var stopCallCount: Int = 0
        var speakCallCount: Int = 0
        var lastSpokenUtteranceId: String? = null

        override fun configure(rate: Float, pitch: Float, locale: Locale): Boolean = true

        override fun speak(chunk: String, queueMode: Int, utteranceId: String): Int {
            speakCallCount++
            lastSpokenUtteranceId = utteranceId
            callbacks.onStart(utteranceId)
            return TextToSpeech.SUCCESS
        }

        override fun playSilence(durationMs: Long, queueMode: Int, utteranceId: String) = Unit

        override fun stop() {
            stopCallCount++
        }

        override fun shutdown() = Unit

        fun finishLastUtterance() {
            callbacks.onDone(lastSpokenUtteranceId)
        }
    }

    private fun buildTestWavBytes(
        sampleRate: Int,
        channels: Int,
        samplesPerChannel: ShortArray,
        includeJunkChunk: Boolean = false
    ): ByteArray {
        val junkPayload = if (includeJunkChunk) ByteArray(6) { 0x42 } else ByteArray(0)
        val junkSize = if (includeJunkChunk) 8 + junkPayload.size else 0
        val dataBytes = samplesPerChannel.size * channels * 2
        val totalSize = 4 + 24 + junkSize + 8 + dataBytes
        val out = ByteBuffer.allocate(8 + totalSize).order(ByteOrder.LITTLE_ENDIAN)

        out.put("RIFF".toByteArray(Charsets.US_ASCII))
        out.putInt(totalSize)
        out.put("WAVE".toByteArray(Charsets.US_ASCII))

        // fmt chunk
        out.put("fmt ".toByteArray(Charsets.US_ASCII))
        out.putInt(16)
        out.putShort(1) // PCM
        out.putShort(channels.toShort())
        out.putInt(sampleRate)
        out.putInt(sampleRate * channels * 2)
        out.putShort((channels * 2).toShort())
        out.putShort(16)

        if (includeJunkChunk) {
            out.put("JUNK".toByteArray(Charsets.US_ASCII))
            out.putInt(junkPayload.size)
            out.put(junkPayload)
        }

        // data chunk
        out.put("data".toByteArray(Charsets.US_ASCII))
        out.putInt(dataBytes)
        for (sample in samplesPerChannel) {
            repeat(channels) { out.putShort(sample) }
        }
        return out.array()
    }

    private fun generateSineSamples(
        sampleRate: Int,
        count: Int,
        frequencyHz: Double,
        amplitude: Double
    ): ShortArray = ShortArray(count) { i ->
        (sin(2.0 * PI * frequencyHz * i / sampleRate) * amplitude * 32767.0).toInt().toShort()
    }

    @Test
    fun pcmAnalyzer_parsesMonoAndStereoWavIncludingExtraChunks() {
        val sr = 22050
        val samples = generateSineSamples(sr, 512, 440.0, 0.5)

        val monoWav = buildTestWavBytes(sr, 1, samples, includeJunkChunk = true)
        val parsedMono = PcmLipSyncAnalyzer.parseWavBytes(monoWav)
        assertNotNull(parsedMono)
        assertEquals(sr, parsedMono!!.sampleRateHz)
        assertEquals(1, parsedMono.channels)
        assertEquals(512, parsedMono.samples.size)

        val stereoWav = buildTestWavBytes(sr, 2, samples, includeJunkChunk = false)
        val parsedStereo = PcmLipSyncAnalyzer.parseWavBytes(stereoWav)
        assertNotNull(parsedStereo)
        assertEquals(1, parsedStereo!!.channels)
        assertEquals(512, parsedStereo.samples.size)
        assertEquals(samples[128].toInt(), parsedStereo.samples[128].toInt())

        assertNull(PcmLipSyncAnalyzer.parseWavBytes(ByteArray(12)))
    }

    @Test
    fun pcmAnalyzer_silenceGateAndVisemeClassificationWorkAccurately() {
        val sr = 22050
        val quiet = ShortArray(512) { 120 } // below silence threshold
        val quietFrame = PcmLipSyncAnalyzer.analyzePcm16Frame(quiet, sr)
        assertTrue(quietFrame.isSilent)
        assertEquals(0f, quietFrame.normalizedAmplitude, 0.001f)
        assertEquals(VisemeShape.REST, quietFrame.visemeShape)

        val loudLow = generateSineSamples(sr, 512, 450.0, 0.65)
        val aaFrame = PcmLipSyncAnalyzer.analyzePcm16Frame(loudLow, sr)
        assertFalse(aaFrame.isSilent)
        assertTrue(aaFrame.normalizedAmplitude >= 0.48f)
        assertEquals(VisemeShape.AA, aaFrame.visemeShape)

        val softLow = generateSineSamples(sr, 512, 260.0, 0.14)
        val ooFrame = PcmLipSyncAnalyzer.analyzePcm16Frame(softLow, sr)
        assertFalse(ooFrame.isSilent)
        assertEquals(VisemeShape.OO, ooFrame.visemeShape)

        val midFreq = generateSineSamples(sr, 512, 1600.0, 0.14)
        val eeFrame = PcmLipSyncAnalyzer.analyzePcm16Frame(midFreq, sr)
        assertFalse(eeFrame.isSilent)
        assertEquals(VisemeShape.EE, eeFrame.visemeShape)

        val highFricative = generateSineSamples(sr, 512, 4200.0, 0.12)
        val thFrame = PcmLipSyncAnalyzer.analyzePcm16Frame(highFricative, sr)
        assertFalse(thFrame.isSilent)
        assertEquals(VisemeShape.TH, thFrame.visemeShape)
    }

    @Test
    fun lipSyncController_confusedExpressionAndSpeechPauseSilenceCloseMouth() {
        val lipSync = LipSyncController()

        val toneResult = ConversationToneAnalyzer.analyzeResponseContext(
            userInput = "I'm confused, I don't understand this error",
            assistantReply = "Let's break it down step by step.",
            emotionIntensity = 0.7f,
            humorLevel = 0.2f
        )
        assertEquals(ConversationalTone.CONFUSED, toneResult.tone)
        assertEquals("CONFUSED", toneResult.suggestedAvatarExpression)

        lipSync.setSuggestedExpressionFromTone(toneResult.tone, toneResult.suggestedAvatarExpression)
        assertEquals(AvatarExpression.CONFUSED, lipSync.state.value.expression)

        // Drive loud PCM16 speech frame -> mouth opens
        val loud = generateSineSamples(22050, 512, 500.0, 0.7)
        lipSync.updateFromPcm16Samples(loud, 22050, isSpeaking = true)
        assertTrue(lipSync.state.value.mouthOpenness > 0.35f)
        assertEquals(LipSyncSourceMode.AUDIO_PCM_VISUALIZER, lipSync.state.value.lipSyncSourceMode)

        // Pause speech -> mouth closes immediately and isPaused flag becomes true
        lipSync.onSpeechPaused()
        assertTrue(lipSync.state.value.isPaused)
        assertEquals(0f, lipSync.state.value.mouthOpenness, 0.001f)
        assertEquals(VisemeShape.REST, lipSync.state.value.visemeShape)

        // Silent PCM16 frame while speaking decays mouth cleanly to REST
        val silence = ShortArray(512) { 0 }
        repeat(8) { lipSync.updateFromPcm16Samples(silence, 22050, isSpeaking = true) }
        assertFalse(lipSync.state.value.isPaused)
        assertEquals(0f, lipSync.state.value.mouthOpenness, 0.02f)
        assertEquals(VisemeShape.REST, lipSync.state.value.visemeShape)
    }

    @Test
    fun voiceEngine_pauseResumeStopStayIndependentFromMicMute() {
        lateinit var backend: FakeTtsBackend
        val lipSync = LipSyncController()
        val engine = NyvoraVoiceEngine(
            context = context,
            apiUsageDao = db.apiUsageDao(),
            lipSyncController = lipSync,
            customTtsBackendFactory = { callbacks ->
                FakeTtsBackend(callbacks).also { backend = it }
            }
        )

        engine.speakWithFemaleFallbackTts("Testing independent pause and resume for female speech.", "en")
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        assertTrue(engine.voiceState.value.isTtsPlaying)
        assertFalse(engine.voiceState.value.isTtsPaused)
        assertTrue(engine.voiceState.value.isAssistantSpeaking)

        // Pause TTS -> closes avatar mouth, does NOT mute mic
        engine.pauseSpeaking()
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        assertFalse(engine.voiceState.value.isTtsPlaying)
        assertTrue(engine.voiceState.value.isTtsPaused)
        assertTrue(engine.voiceState.value.isAssistantSpeaking)
        assertFalse(engine.voiceState.value.isMicrophoneMuted)
        assertTrue(lipSync.state.value.isPaused)
        assertEquals(0f, lipSync.state.value.mouthOpenness, 0.001f)

        // Muting mic while paused keeps TTS paused (does not stop or clear paused state)
        engine.toggleMute(forceMute = true)
        assertTrue(engine.voiceState.value.isMicrophoneMuted)
        assertTrue(engine.voiceState.value.isTtsPaused)
        assertEquals("Muted (Paused)", engine.voiceState.value.micStatusLabel)

        // Resume TTS via togglePauseResumeSpeaking while mic stays muted
        engine.togglePauseResumeSpeaking()
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        assertTrue(engine.voiceState.value.isTtsPlaying)
        assertFalse(engine.voiceState.value.isTtsPaused)
        assertTrue(engine.voiceState.value.isMicrophoneMuted)
        assertTrue(backend.speakCallCount >= 2)

        // Stop Speaking resets TTS cleanly without unmuting mic
        engine.stopSpeaking()
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        assertFalse(engine.voiceState.value.isTtsPlaying)
        assertFalse(engine.voiceState.value.isTtsPaused)
        assertFalse(engine.voiceState.value.isAssistantSpeaking)
        assertTrue(engine.voiceState.value.isMicrophoneMuted)
        assertEquals(AvatarExpression.IDLE, lipSync.state.value.expression)

        engine.release()
    }

    @Test
    fun developerIdentity_returnsExactAnswerInEnglishAndRomanUrdu() {
        assertTrue(MemoryRetrievalEngine.isDeveloperIdentityQuestion("Who developed you?"))
        assertTrue(MemoryRetrievalEngine.isDeveloperIdentityQuestion("What is your developer's name?"))
        assertTrue(MemoryRetrievalEngine.isDeveloperIdentityQuestion("Tumhe kisne banaya hai?"))
        assertTrue(MemoryRetrievalEngine.isDeveloperIdentityQuestion("Aapke developer ka naam kya hai?"))
        assertFalse(MemoryRetrievalEngine.isDeveloperIdentityQuestion("What is the weather today?"))
        assertEquals("My developer's name is Arman.", MemoryRetrievalEngine.DEVELOPER_IDENTITY_RESPONSE)

        val app = ApplicationProvider.getApplicationContext<Application>()
        val vm = NyvoraViewModel(app)

        composeRule.setContent {
            NyvoraTheme {
                ChatScreen(vm, onBack = {}, onNavigate = {})
            }
        }
        composeRule.waitForIdle()

        vm.submitTaskOrChat("Who is your developer?", runAsAgentTask = true, speakReply = false)
        composeRule.waitUntil(timeoutMillis = 5_000) {
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            vm.chatMessages.value.any { it.role == "assistant" && it.content == "My developer's name is Arman." }
        }
        composeRule.waitForIdle()

        val assistantReply = vm.chatMessages.value.lastOrNull { it.role == "assistant" }
        assertNotNull(assistantReply)
        assertEquals("My developer's name is Arman.", assistantReply!!.content)
        composeRule.onNodeWithText("My developer's name is Arman.").assertIsDisplayed()
    }

    @Test
    fun deviceControlManager_lockScreenAndRecentsFailGracefullyWithoutAccessibility() {
        val manager = DeviceControlManager(context)
        val lockOutcome = manager.executeAction("lock_screen")
        assertFalse(lockOutcome.success)
        assertTrue(lockOutcome.message.contains("Accessibility", ignoreCase = true))

        val recentsOutcome = manager.executeAction("open_recents")
        assertFalse(recentsOutcome.success)
        assertTrue(recentsOutcome.message.contains("Accessibility", ignoreCase = true))
    }

    @Test
    fun aboutScreen_displaysDeveloperArman() {
        composeRule.setContent {
            NyvoraTheme {
                AboutNyvoraScreen(onBack = {})
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("about_developer_name").assertIsDisplayed()
        composeRule.onNodeWithText("Developer: Arman", substring = true).assertIsDisplayed()
    }

    @Test
    fun deviceControlScreen_displaysLockScreenGlassButton() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val vm = NyvoraViewModel(app)

        composeRule.setContent {
            NyvoraTheme {
                DeviceControlScreen(viewModel = vm, onBack = {})
            }
        }
        composeRule.waitForIdle()
        composeRule.onNode(hasScrollAction()).performScrollToNode(hasTestTag("device_lock_screen_btn"))
        val lockBtn = composeRule.onNodeWithTag("device_lock_screen_btn")
        lockBtn.assertIsDisplayed()
        lockBtn.performClick()
        composeRule.waitForIdle()
    }

    @Test
    fun homeScreen_rendersLiquidGlassControls() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val vm = NyvoraViewModel(app)

        composeRule.setContent {
            NyvoraTheme {
                HomeScreen(
                    viewModel = vm,
                    onNavigate = {},
                    onRequestMicPermission = {},
                    onRequestOverlayPermission = {}
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("home_main_mic_button").assertIsDisplayed()
        composeRule.onNodeWithTag("home_mic_mute_btn").assertIsDisplayed()
    }

    @Test
    fun liveVoiceScreen_rendersLiquidGlassControls() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val vm = NyvoraViewModel(app)

        composeRule.setContent {
            NyvoraTheme {
                LiveVoiceScreen(vm, onBack = {}, onNavigate = {}, onRequestMicPermission = {})
            }
        }
        composeRule.waitForIdle()
        composeRule.onNode(hasScrollAction()).performScrollToNode(hasTestTag("live_voice_mute_btn"))
        composeRule.onNodeWithTag("live_voice_mute_btn").assertIsDisplayed()
    }

    @Test
    fun chatScreen_rendersLiquidGlassControls() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val vm = NyvoraViewModel(app)

        composeRule.setContent {
            NyvoraTheme {
                ChatScreen(vm, onBack = {}, onNavigate = {})
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("chat_message_input").assertIsDisplayed()
        composeRule.onNodeWithTag("chat_send_button").assertIsDisplayed()
    }
}
