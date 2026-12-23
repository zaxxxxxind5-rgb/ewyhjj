package com.example

import android.app.Application
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.android.foreground.NyvoraAssistantService
import com.example.core.common.ConversationToneAnalyzer
import com.example.core.database.NyvoraDatabase
import com.example.domain.agent.AgentRuntimeHub
import com.example.domain.agent.NyvoraAgentContainer
import com.example.features.home.AnimatedAvatarScreen
import com.example.features.home.ChatScreen
import com.example.features.home.HomeScreen
import com.example.features.home.LiveVoiceScreen
import com.example.features.home.TaskProgressScreen
import com.example.features.main.NyvoraViewModel
import com.example.features.settings.SettingsHubScreen
import com.example.ui.components.LiquidGlassButton
import com.example.ui.components.LocalNyvoraBackgroundProvided
import com.example.ui.components.NyvoraAvatarBackgroundShell
import com.example.ui.navigation.NyvoraRoutes
import com.example.ui.theme.NyvoraGlassBorder
import com.example.ui.theme.NyvoraGlassSurface
import com.example.ui.theme.NyvoraGlassSurfaceSoft
import com.example.ui.theme.NyvoraTheme
import com.example.voice.AvatarExpression
import com.example.voice.AvatarGestureCue
import com.example.voice.LipSyncController
import com.example.voice.LipSyncSourceMode
import com.example.voice.NyvoraVoiceEngine
import com.example.voice.TtsListenerCallbacks
import com.example.voice.TtsPlaybackBackend
import com.example.voice.VisemeShape
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.util.Locale

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class NyvoraAnimatedGlassAndIndependenceTest {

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
        var lastSpokenUtteranceId: String? = null
        val spokenChunks = mutableListOf<String>()

        override fun configure(rate: Float, pitch: Float, locale: Locale): Boolean = true

        override fun speak(chunk: String, queueMode: Int, utteranceId: String): Int {
            spokenChunks += chunk
            lastSpokenUtteranceId = utteranceId
            callbacks.onStart(utteranceId)
            return android.speech.tts.TextToSpeech.SUCCESS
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

    @Test
    fun testA_normalSpeaking_animatesMouthWithAudioAndReturnsToIdle() {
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

        engine.speakWithFemaleFallbackTts("Hello Arman, opening your workspace now.", "en")
        Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()

        assertTrue(engine.voiceState.value.isAssistantSpeaking)
        assertTrue(engine.voiceState.value.isAvatarAnimating)
        assertEquals(AvatarExpression.SPEAKING, lipSync.state.value.expression)
        assertEquals(AvatarGestureCue.HAND_EXPLAIN, lipSync.state.value.gestureCue)

        // Drive live PCM samples & verify mouth movement tracks audio
        val loudPcm = ByteArray(128) { idx -> if (idx % 2 == 0) 40 else 216.toByte() }
        lipSync.updateFromPcmBytes(loudPcm, isSpeaking = true)
        assertTrue(lipSync.state.value.mouthOpenness > 0.25f)
        assertEquals(LipSyncSourceMode.AUDIO_PCM_VISUALIZER, lipSync.state.value.lipSyncSourceMode)

        // Verify fallback cadence updates viseme shapes when hardware PCM hasn't pulsed
        Thread.sleep(260)
        lipSync.updateFromSpokenTextCadence("Hello Arman!", 0.55f)
        assertEquals(LipSyncSourceMode.TIMED_PHONEME_CADENCE, lipSync.state.value.lipSyncSourceMode)
        assertEquals(VisemeShape.AA, lipSync.state.value.visemeShape)

        // Complete TTS utterance -> returns cleanly to IDLE with mouth closed
        backend.finishLastUtterance()
        Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()

        assertFalse(engine.voiceState.value.isAssistantSpeaking)
        assertFalse(engine.voiceState.value.isAvatarAnimating)
        assertEquals(AvatarExpression.IDLE, lipSync.state.value.expression)
        assertEquals(0f, lipSync.state.value.mouthOpenness, 0.01f)
        engine.release()
    }

    @Test
    fun testB_funnyResponse_triggersLaughingExpressionAndJoyfulGesture() {
        val lipSync = LipSyncController()

        val funnyResult = ConversationToneAnalyzer.analyzeResponseContext(
            userInput = "Tell me something funny",
            assistantReply = "Haha! Why did the developer go broke? Because he used up all his cache! 😄",
            emotionIntensity = 0.8f,
            humorLevel = 0.7f
        )
        assertEquals("LAUGHING", funnyResult.suggestedAvatarExpression)

        lipSync.setSuggestedExpressionFromTone(funnyResult.tone, funnyResult.suggestedAvatarExpression)
        assertEquals(AvatarExpression.LAUGHING, lipSync.state.value.expression)
        assertEquals(AvatarGestureCue.LAUGH_BOUNCE, lipSync.state.value.gestureCue)
        assertTrue(lipSync.state.value.mouthWidth >= 0.8f)

        // Verify other context-driven emotions update accurately too
        val sadResult = ConversationToneAnalyzer.analyzeResponseContext(
            userInput = "My build failed",
            assistantReply = "I'm sorry that happened — unfortunately the Gradle cache was corrupted.",
            emotionIntensity = 0.7f,
            humorLevel = 0.2f
        )
        lipSync.setSuggestedExpressionFromTone(sadResult.tone, sadResult.suggestedAvatarExpression)
        assertEquals(AvatarExpression.SAD, lipSync.state.value.expression)
        assertEquals(AvatarGestureCue.GENTLE_COMFORT, lipSync.state.value.gestureCue)

        val errResult = ConversationToneAnalyzer.analyzeResponseContext(
            userInput = "Check API",
            assistantReply = "Error: Permission denied when opening camera service.",
            emotionIntensity = 0.7f,
            humorLevel = 0.2f
        )
        lipSync.setSuggestedExpressionFromTone(errResult.tone, errResult.suggestedAvatarExpression)
        assertEquals(AvatarExpression.ERROR, lipSync.state.value.expression)
        assertEquals(AvatarGestureCue.ERROR_ALERT, lipSync.state.value.gestureCue)
    }

    @Test
    fun testC_micMuteDuringActiveTts_stopsMicOnlyWithoutStoppingTtsOrAvatarSpeaking() {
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

        // Begin assistant TTS output
        engine.speakWithFemaleFallbackTts(
            "I am reading a long detailed explanation for you while you toggle the microphone.",
            "en"
        )
        Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        assertTrue(engine.voiceState.value.isAssistantSpeaking)
        assertEquals(AvatarExpression.SPEAKING, lipSync.state.value.expression)
        val initialStopCount = backend.stopCallCount

        // Mute mic while speaking -> MUST mute mic without cancelling TTS or resetting avatar SPEAKING
        engine.toggleMute(forceMute = true)
        Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()

        assertTrue(engine.voiceState.value.isMicrophoneMuted)
        assertTrue(engine.voiceState.value.isMuted)
        assertFalse(engine.voiceState.value.isMicrophoneRecording)
        assertEquals("Muted (Speaking)", engine.voiceState.value.micStatusLabel)
        assertTrue(engine.voiceState.value.isAssistantSpeaking)
        assertTrue(engine.voiceState.value.isAvatarAnimating)
        assertEquals(initialStopCount, backend.stopCallCount)
        assertEquals(AvatarExpression.SPEAKING, lipSync.state.value.expression)

        // Character mouth continues animating with audio while mic is muted
        lipSync.updateFromPcmBytes(ByteArray(64) { 210.toByte() }, isSpeaking = true)
        assertTrue(lipSync.state.value.mouthOpenness > 0.2f)
        assertEquals(AvatarExpression.SPEAKING, lipSync.state.value.expression)

        // Stopping mic input only also does NOT stop active TTS
        engine.stopMicrophoneInputOnly()
        assertTrue(engine.voiceState.value.isAssistantSpeaking)
        assertEquals(initialStopCount, backend.stopCallCount)

        // Dedicated Stop Speaking stops TTS explicitly while leaving mic mute intact
        engine.stopSpeaking()
        Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        assertFalse(engine.voiceState.value.isAssistantSpeaking)
        assertEquals(initialStopCount + 1, backend.stopCallCount)
        assertTrue(engine.voiceState.value.isMicrophoneMuted)
        assertEquals(AvatarExpression.IDLE, lipSync.state.value.expression)

        engine.release()
    }

    @Test
    fun testC_foregroundServiceStopMicAction_keepsSpeakingAlive() {
        val controller = Robolectric.buildService(NyvoraAssistantService::class.java).create()
        val svc = controller.get()
        svc.onStartCommand(Intent(context, NyvoraAssistantService::class.java).setAction(NyvoraAssistantService.ACTION_ENSURE_RUNNING), 0, 1)

        // Verify ACTION_STOP_VOICE does not clear mic mute or crash when called independently
        val container = NyvoraAgentContainer.getInstance(context)
        container.voiceEngine.toggleMute(forceMute = true)
        svc.onStartCommand(Intent(context, NyvoraAssistantService::class.java).setAction(NyvoraAssistantService.ACTION_STOP_VOICE), 0, 2)
        assertTrue(container.voiceEngine.voiceState.value.isMicrophoneMuted)

        svc.onStartCommand(Intent(context, NyvoraAssistantService::class.java).setAction(NyvoraAssistantService.ACTION_STOP_SERVICE), 0, 3)
        assertFalse(NyvoraAssistantService.isServiceRunning)
    }

    @Test
    fun testD_micUnmuteDuringActiveTts_restoresMicReadinessWithoutInterruptingTts() {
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

        engine.speakWithFemaleFallbackTts("Continuing to speak smoothly after you unmute.", "en")
        Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        val stopsAfterSpeak = backend.stopCallCount

        engine.toggleMute(forceMute = true)
        assertTrue(engine.voiceState.value.isMicrophoneMuted)
        assertTrue(engine.voiceState.value.isAssistantSpeaking)

        // Unmute during ongoing TTS -> restores mic readiness, NEVER interrupts active TTS
        engine.toggleMute(forceMute = false)
        Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()

        assertFalse(engine.voiceState.value.isMicrophoneMuted)
        assertFalse(engine.voiceState.value.isMuted)
        assertTrue(engine.voiceState.value.isAssistantSpeaking)
        assertEquals(stopsAfterSpeak, backend.stopCallCount)
        assertEquals(AvatarExpression.SPEAKING, lipSync.state.value.expression)

        // Completion still transitions gracefully to IDLE
        backend.finishLastUtterance()
        Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        assertFalse(engine.voiceState.value.isAssistantSpeaking)
        assertEquals(AvatarExpression.IDLE, lipSync.state.value.expression)

        engine.release()
    }

    @Test
    fun testE_liquidGlassUiAndSharpCharacterBackdrop_visibleAcrossScreens() {
        // Verify Liquid Glass palette keeps background sharp (low surface alpha + crisp border)
        assertTrue(NyvoraGlassSurface.alpha <= 0.28f)
        assertTrue(NyvoraGlassSurfaceSoft.alpha <= 0.20f)
        assertTrue(NyvoraGlassBorder.alpha >= 0.45f)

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

        composeRule.onNodeWithTag("fullscreen_ai_character_background").assertIsDisplayed()
        composeRule.onNodeWithTag("home_main_mic_button").assertIsDisplayed()
        composeRule.onNodeWithTag("home_mic_mute_btn").assertIsDisplayed()
    }

    @Test
    fun testF_navigationAcrossAllScreens_preservesAvatarAndVoiceStateWithoutCrash() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val vm = NyvoraViewModel(app)

        // Set expressive character state before navigating between screens
        vm.lipSyncController.setExpression(AvatarExpression.LAUGHING, "Female TTS")
        vm.lipSyncController.updateFromPcmBytes(ByteArray(64) { 215.toByte() }, isSpeaking = true)

        composeRule.setContent {
            NyvoraTheme {
                val navController = rememberNavController()
                val avatarState by vm.avatarState.collectAsStateWithLifecycle()

                NyvoraAvatarBackgroundShell(
                    avatarState = avatarState,
                    animationIntensity = 0.85f,
                    forceRenderBackdrop = true
                ) {
                    CompositionLocalProvider(LocalNyvoraBackgroundProvided provides true) {
                        Scaffold(
                            containerColor = Color.Transparent,
                            bottomBar = {
                                androidx.compose.foundation.layout.Row {
                                    listOf(
                                        NyvoraRoutes.HOME,
                                        NyvoraRoutes.LIVE_VOICE,
                                        NyvoraRoutes.CHAT,
                                        NyvoraRoutes.TASK_PROGRESS,
                                        NyvoraRoutes.SETTINGS_HUB
                                    ).forEach { route ->
                                        LiquidGlassButton(
                                            onClick = { navController.navigate(route) { launchSingleTop = true } },
                                            modifier = Modifier.testTag("nav_tab_$route")
                                        ) { Text(route) }
                                    }
                                }
                            }
                        ) { pad ->
                            Box(modifier = Modifier.fillMaxSize().padding(pad)) {
                                NavHost(navController = navController, startDestination = NyvoraRoutes.HOME) {
                                    composable(NyvoraRoutes.HOME) {
                                        HomeScreen(vm, { r -> navController.navigate(r) }, {}, {})
                                    }
                                    composable(NyvoraRoutes.LIVE_VOICE) {
                                        LiveVoiceScreen(vm, { navController.popBackStack() }, { r -> navController.navigate(r) }, {})
                                    }
                                    composable(NyvoraRoutes.CHAT) {
                                        ChatScreen(vm, { navController.popBackStack() }, { r -> navController.navigate(r) })
                                    }
                                    composable(NyvoraRoutes.TASK_PROGRESS) {
                                        TaskProgressScreen(vm, { navController.popBackStack() })
                                    }
                                    composable(NyvoraRoutes.SETTINGS_HUB) {
                                        SettingsHubScreen { r -> navController.navigate(r) }
                                    }
                                    composable(NyvoraRoutes.AVATAR) {
                                        AnimatedAvatarScreen(vm) { navController.popBackStack() }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        composeRule.waitForIdle()

        // Navigate across every primary section and verify no crash + state preserved
        composeRule.onNodeWithTag("fullscreen_ai_character_background").assertIsDisplayed()

        composeRule.onNodeWithTag("nav_tab_${NyvoraRoutes.LIVE_VOICE}").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Live Voice").assertIsDisplayed()
        assertEquals(AvatarExpression.LAUGHING, vm.avatarState.value.expression)

        composeRule.onNodeWithTag("nav_tab_${NyvoraRoutes.CHAT}").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("chat_message_input").assertIsDisplayed()
        assertEquals(AvatarExpression.LAUGHING, vm.avatarState.value.expression)

        composeRule.onNodeWithTag("nav_tab_${NyvoraRoutes.TASK_PROGRESS}").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("task_prompt_input").assertIsDisplayed()

        composeRule.onNodeWithTag("nav_tab_${NyvoraRoutes.SETTINGS_HUB}").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Control & Settings").assertIsDisplayed()

        composeRule.onNodeWithTag("nav_tab_${NyvoraRoutes.HOME}").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("home_main_mic_button").assertIsDisplayed()
        assertEquals(AvatarExpression.LAUGHING, vm.avatarState.value.expression)
        assertTrue(composeRule.onAllNodesWithTag("fullscreen_ai_character_background").fetchSemanticsNodes().isNotEmpty())
    }
}
