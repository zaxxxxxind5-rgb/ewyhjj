package com.example

import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performTextInput
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.android.accessibility.AccessibilityBridge
import com.example.android.assistant.AssistantSystemHelper
import com.example.android.assistant.CompactAssistOverlaySheet
import com.example.android.device.DeviceControlManager
import com.example.android.foreground.NyvoraAssistantService
import com.example.android.launcher.AppCatalogManager
import com.example.core.database.NyvoraDatabase
import com.example.core.database.TaskHistoryEntity
import com.example.core.media.ChatMediaManager
import com.example.core.security.KeystoreCryptoManager
import com.example.data.ai.NyvoraAiClient
import com.example.data.preferences.NyvoraUserSettings
import com.example.data.research.WebResearchEngine
import com.example.domain.agent.AgentRuntimeHub
import com.example.domain.agent.AutonomousAgentOrchestrator
import com.example.domain.agent.NyvoraAgentContainer
import com.example.domain.agent.TaskDecompositionEngine
import com.example.domain.models.AgentPhase
import com.example.domain.models.TaskExecutionMethod
import com.example.features.home.ChatScreen
import com.example.features.home.VoiceNoteRecorderControlBar
import com.example.features.main.NyvoraViewModel
import com.example.features.tools.FloatingBubbleSettingsScreen
import com.example.ui.theme.NyvoraTheme
import com.example.voice.PlayerBackend
import com.example.voice.RecorderBackend
import com.example.voice.VoiceNoteRecorder
import com.example.voice.VoiceRecorderPhase
import com.example.voice.VoiceRecorderUiState
import kotlinx.coroutines.test.runTest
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
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class NyvoraUltimateAssistantTest {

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
        AccessibilityBridge.detach("Test setup reset")
        Settings.Secure.putString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, "")
    }

    @After
    fun tearDown() {
        AccessibilityBridge.detach("Test teardown")
        runCatching {
            val container = NyvoraAgentContainer.getInstance(context)
            container.voiceEngine.toggleMute(forceMute = false)
            container.voiceEngine.stopAllVoice()
        }
        AgentRuntimeHub.requestStopActiveTask()
        db.close()
    }

    @Test
    fun `chat media manager validates limits, blocks executables, and loads UTF-8 text documents`() {
        assertNotNull(ChatMediaManager.validateAttachmentCandidate("payload.apk", "application/vnd.android.package-archive", 1024L))
        assertNotNull(ChatMediaManager.validateAttachmentCandidate("native.so", "application/octet-stream", 2048L))
        assertNotNull(ChatMediaManager.validateAttachmentCandidate("empty.txt", "text/plain", 0L))
        assertNotNull(ChatMediaManager.validateAttachmentCandidate("huge.pdf", "application/pdf", ChatMediaManager.MAX_FILE_BYTES + 1L))
        assertNull(ChatMediaManager.validateAttachmentCandidate("notes.md", "text/markdown", 512L))

        val manager = ChatMediaManager(context)
        val tmpTxt = File(context.cacheDir, "unit_test_doc.txt").apply {
            writeText("Line 1: Kotlin task graph\nLine 2: Accessibility verification")
        }
        try {
            val outcome = manager.loadDocument(Uri.fromFile(tmpTxt))
            assertTrue(outcome is com.example.core.media.MediaLoadOutcome.Success)
            val doc = (outcome as com.example.core.media.MediaLoadOutcome.Success).value
            assertTrue(doc.isTextReadable)
            assertTrue(doc.extractedTextPreview.contains("Accessibility verification"))
        } finally {
            tmpTxt.delete()
        }
    }

    @Test
    fun `chat screen opens unified attachment menu with all 5 attachment categories`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val vm = NyvoraViewModel(app)

        composeRule.setContent {
            NyvoraTheme {
                ChatScreen(viewModel = vm, onBack = {}, onNavigate = {})
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("chat_attach_image_btn").assertIsDisplayed().performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("attach_opt_screenshot").assertIsDisplayed()
        composeRule.onNodeWithTag("attach_opt_photo").assertIsDisplayed()
        composeRule.onNodeWithTag("attach_opt_document").assertIsDisplayed()
        composeRule.onNodeWithTag("attach_opt_video").assertIsDisplayed()
        composeRule.onNodeWithTag("attach_opt_audio_record").assertIsDisplayed()
        composeRule.onNodeWithTag("attach_opt_audio_file").assertIsDisplayed()
    }

    @Test
    fun `voice note recorder supports start pause resume stop preview send and cancel deletes file`() {
        var nowMs = 1_000L
        var activeFile: File? = null
        var pausedCalls = 0
        var resumedCalls = 0
        var previewStarted = false
        var previewStopped = false

        val fakeRecorder = object : RecorderBackend {
            override fun start(outputFile: File): Boolean {
                activeFile = outputFile
                outputFile.parentFile?.mkdirs()
                outputFile.writeBytes(byteArrayOf(1, 2, 3, 4))
                return true
            }

            override fun pause(): Boolean {
                pausedCalls++
                return true
            }

            override fun resume(): Boolean {
                resumedCalls++
                return true
            }

            override fun stop(): Boolean = true
            override fun release() {}
            override fun maxAmplitude(): Int = 8_000
        }

        val fakePlayer = object : PlayerBackend {
            override fun start(file: File, onCompleted: () -> Unit): Boolean {
                previewStarted = true
                return true
            }

            override fun stop() {
                previewStopped = true
            }

            override fun currentPositionMs(): Long = 500L
            override fun release() {}
        }

        val recorder = VoiceNoteRecorder(
            context = context,
            recorderBackendFactory = { fakeRecorder },
            playerBackendFactory = { fakePlayer },
            clockMs = { nowMs },
            permissionChecker = { true }
        )

        // 1. Start -> Pause -> Resume -> Stop -> Preview -> Send
        assertTrue(recorder.startRecording())
        assertEquals(VoiceRecorderPhase.RECORDING, recorder.state.value.phase)

        nowMs += 1_200L
        assertTrue(recorder.pauseRecording())
        assertEquals(VoiceRecorderPhase.PAUSED, recorder.state.value.phase)
        assertEquals(1, pausedCalls)

        nowMs += 5_000L // Paused time must NOT add to duration
        assertTrue(recorder.resumeRecording())
        assertEquals(VoiceRecorderPhase.RECORDING, recorder.state.value.phase)
        assertEquals(1, resumedCalls)

        nowMs += 800L
        val recordedFile = recorder.stopRecording()
        assertNotNull(recordedFile)
        assertEquals(VoiceRecorderPhase.READY, recorder.state.value.phase)
        assertEquals(2_000L, recorder.state.value.durationMs)

        assertTrue(recorder.togglePreviewPlayback())
        assertEquals(VoiceRecorderPhase.PLAYING, recorder.state.value.phase)
        assertTrue(previewStarted)

        val consumed = recorder.consumeRecordedFileForSending()
        assertNotNull(consumed)
        assertTrue(previewStopped)
        assertEquals(2_000L, consumed!!.second)
        assertEquals(VoiceRecorderPhase.IDLE, recorder.state.value.phase)
        consumed.first.delete()

        // 2. Start -> Pause -> Cancel deletes partial file cleanly
        assertTrue(recorder.startRecording())
        val partialPath = activeFile!!.absolutePath
        assertTrue(File(partialPath).exists())
        nowMs += 600L
        assertTrue(recorder.pauseRecording())
        recorder.cancelAndDeleteRecording()
        assertEquals(VoiceRecorderPhase.IDLE, recorder.state.value.phase)
        assertFalse(File(partialPath).exists())
        assertNull(recorder.consumeRecordedFileForSending())
    }

    @Test
    fun `voice note recorder control bar renders pause resume stop cancel preview delete attach send controls`() {
        var actionHit = ""
        val recordingState = VoiceRecorderUiState(
            phase = VoiceRecorderPhase.RECORDING,
            durationMs = 3000L,
            amplitudeRatio = 0.5f,
            outputFilePath = "/tmp/sample.m4a"
        )
        val pausedState = recordingState.copy(phase = VoiceRecorderPhase.PAUSED)
        val readyState = recordingState.copy(phase = VoiceRecorderPhase.READY)

        val currentState = androidx.compose.runtime.mutableStateOf(recordingState)

        composeRule.setContent {
            NyvoraTheme {
                VoiceNoteRecorderControlBar(
                    state = currentState.value,
                    onPause = { actionHit = "pause" },
                    onResume = { actionHit = "resume" },
                    onStop = { actionHit = "stop" },
                    onTogglePreview = { actionHit = "preview" },
                    onCancelOrDelete = { actionHit = "cancel_or_delete" },
                    onAttach = { actionHit = "attach" },
                    onSend = { actionHit = "send" }
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("recorder_pause_btn").assertIsDisplayed().performClick()
        assertEquals("pause", actionHit)
        composeRule.onNodeWithTag("recorder_stop_btn").assertIsDisplayed().performClick()
        assertEquals("stop", actionHit)
        composeRule.onNodeWithTag("recorder_cancel_btn").assertIsDisplayed().performClick()
        assertEquals("cancel_or_delete", actionHit)

        composeRule.runOnUiThread { currentState.value = pausedState }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("recorder_resume_btn").assertIsDisplayed().performClick()
        assertEquals("resume", actionHit)

        composeRule.runOnUiThread { currentState.value = readyState }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("recorder_preview_btn").assertIsDisplayed().performClick()
        assertEquals("preview", actionHit)
        composeRule.onNodeWithTag("recorder_delete_btn").assertIsDisplayed().performClick()
        assertEquals("cancel_or_delete", actionHit)
        composeRule.onNodeWithTag("recorder_attach_btn").assertIsDisplayed().performClick()
        assertEquals("attach", actionHit)
        composeRule.onNodeWithTag("recorder_send_btn").assertIsDisplayed().performClick()
        assertEquals("send", actionHit)
    }

    @Test
    fun `task decomposition handles multi-step TikTok Instagram YouTube and Telegram workflows`() {
        val tiktokPlan = TaskDecompositionEngine.decompose("Open TikTok and scroll to the first video")
        assertNotNull(tiktokPlan)
        assertEquals(3, tiktokPlan!!.steps.size)
        assertEquals(TaskExecutionMethod.PACKAGE_LAUNCH, tiktokPlan.steps[0].executionMethod)
        assertEquals(TaskExecutionMethod.WAIT_FOREGROUND, tiktokPlan.steps[1].executionMethod)
        assertEquals(TaskExecutionMethod.ACCESSIBILITY_SCROLL, tiktokPlan.steps[2].executionMethod)
        assertEquals("DOWN", tiktokPlan.steps[2].params["direction"])

        val instaPlan = TaskDecompositionEngine.decompose("Open Instagram and scroll to the next video")
        assertNotNull(instaPlan)
        assertEquals("Instagram", instaPlan!!.steps.first().targetApp)
        assertEquals(TaskExecutionMethod.ACCESSIBILITY_SCROLL, instaPlan.steps.last().executionMethod)

        val ytPlan = TaskDecompositionEngine.decompose("Open YouTube, search for Dr Sahib's video, and play the selected result")
        assertNotNull(ytPlan)
        assertEquals(3, ytPlan!!.steps.size)
        assertEquals(TaskExecutionMethod.APP_SEARCH_INTENT, ytPlan.steps[0].executionMethod)
        assertEquals("Dr Sahib", ytPlan.steps[0].params["query"])
        assertEquals(TaskExecutionMethod.ACCESSIBILITY_PLAY_VIDEO, ytPlan.steps[2].executionMethod)

        val chainPlan = TaskDecompositionEngine.decompose("Open Telegram, message Ali 'Hello', and then open YouTube")
        assertNotNull(chainPlan)
        assertEquals(6, chainPlan!!.steps.size)
        assertEquals("Telegram", chainPlan.steps[0].targetApp)
        assertEquals(TaskExecutionMethod.ACCESSIBILITY_FIND_CONTACT, chainPlan.steps[2].executionMethod)
        assertEquals("Ali", chainPlan.steps[2].params["recipient"])
        assertEquals(TaskExecutionMethod.ACCESSIBILITY_INPUT, chainPlan.steps[3].executionMethod)
        assertEquals("Hello", chainPlan.steps[3].params["text"])
        assertTrue(chainPlan.steps[4].requiresConfirmation)
        assertEquals("YouTube", chainPlan.steps[5].targetApp)
        assertEquals(TaskExecutionMethod.PACKAGE_LAUNCH, chainPlan.steps[5].executionMethod)
    }

    @Test
    fun `clarification engine asks concise questions and substitutes user answers cleanly`() {
        val personAmbiguity = TaskDecompositionEngine.detectAmbiguity("Send him the message")
        assertTrue(personAmbiguity.needsClarification)
        assertEquals("Which person do you mean?", personAmbiguity.question)

        val videoAmbiguity = TaskDecompositionEngine.detectAmbiguity("Open that video")
        assertTrue(videoAmbiguity.needsClarification)
        assertEquals("Which video would you like me to open?", videoAmbiguity.question)

        val settingAmbiguity = TaskDecompositionEngine.detectAmbiguity("Change this setting")
        assertTrue(settingAmbiguity.needsClarification)
        assertEquals("Which device setting would you like to change?", settingAmbiguity.question)

        val compoundAmbiguity = TaskDecompositionEngine.detectAmbiguity("Open Telegram, message this person, and then open YouTube")
        assertTrue(compoundAmbiguity.needsClarification)
        assertEquals("Which person do you mean?", compoundAmbiguity.question)

        val app = ApplicationProvider.getApplicationContext<Application>()
        val vm = NyvoraViewModel(app)
        assertEquals(
            "Send Ali the message",
            vm.resolveClarificationPrompt("Send him the message", "Which person do you mean?", "Ali")
        )
        assertEquals(
            "Open Dr Sahib",
            vm.resolveClarificationPrompt("Open that video", "Which video would you like me to open?", "Dr Sahib")
        )
    }

    @Test
    fun `orchestrator refuses false completion when accessibility is off during multi-step command`() {
        val orchestrator = AutonomousAgentOrchestrator(
            context = context,
            aiClient = NyvoraAiClient(db.apiUsageDao()),
            appCatalog = AppCatalogManager(context),
            deviceControl = DeviceControlManager(context),
            researchEngine = WebResearchEngine(context, NyvoraAiClient(db.apiUsageDao())),
            taskHistoryDao = db.taskHistoryDao(),
            memoryDao = db.memoryDao(),
            cryptoManager = KeystoreCryptoManager()
        )

        AccessibilityBridge.detach("Accessibility disabled for test")
        var finalResult: String? = null
        orchestrator.startAutonomousTask(
            userPrompt = "Open TikTok and scroll to the first video",
            settings = NyvoraUserSettings(),
            onStatusSpeak = { _, _ -> },
            onTaskFinished = { msg -> finalResult = msg }
        )

        val deadline = System.currentTimeMillis() + 5_000L
        while (finalResult == null && System.currentTimeMillis() < deadline) {
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            Thread.sleep(20L)
        }

        val resultText = finalResult ?: ""
        assertTrue("Task finished cleanly without hanging", finalResult != null)
        assertTrue(AgentRuntimeHub.activeTask.value.phase != AgentPhase.COMPLETED)
        assertTrue(
            resultText.contains("not installed", ignoreCase = true) ||
                resultText.contains("Accessibility", ignoreCase = true) ||
                resultText.contains("Could not", ignoreCase = true)
        )
    }

    @Test
    fun `room task history tracks latest unfinished task for safe resumption`() = runTest {
        assertNull(db.taskHistoryDao().findLatestUnfinishedTask())

        db.taskHistoryDao().insertTask(
            TaskHistoryEntity(
                userPrompt = "Open Telegram and message Ali",
                goalSummary = "Message Ali on Telegram",
                status = "WAITING_FOR_PERMISSION",
                stepsJson = "[]",
                stepCount = 1,
                resultSummary = "Waiting for Accessibility permission",
                startedAt = 1_000L
            )
        )
        db.taskHistoryDao().insertTask(
            TaskHistoryEntity(
                userPrompt = "Check battery",
                goalSummary = "Check battery",
                status = "COMPLETED",
                stepsJson = "[]",
                stepCount = 1,
                resultSummary = "Battery 85%",
                startedAt = 2_000L
            )
        )

        val unfinished = db.taskHistoryDao().findLatestUnfinishedTask()
        assertNotNull(unfinished)
        assertEquals("Open Telegram and message Ali", unfinished!!.userPrompt)
        assertEquals("WAITING_FOR_PERMISSION", unfinished.status)
    }

    @Test
    fun `assistant foreground service toggles mute and stops cleanly on STOP action`() {
        val controller = Robolectric.buildService(NyvoraAssistantService::class.java).create()
        val svc = controller.get()

        svc.onStartCommand(Intent(context, NyvoraAssistantService::class.java).setAction(NyvoraAssistantService.ACTION_ENSURE_RUNNING), 0, 1)
        assertTrue(NyvoraAssistantService.isServiceRunning)

        val container = NyvoraAgentContainer.getInstance(context)
        assertFalse(container.voiceEngine.voiceState.value.isMuted)

        svc.onStartCommand(Intent(context, NyvoraAssistantService::class.java).setAction(NyvoraAssistantService.ACTION_TOGGLE_MUTE), 0, 2)
        assertTrue(container.voiceEngine.voiceState.value.isMuted)

        svc.onStartCommand(Intent(context, NyvoraAssistantService::class.java).setAction(NyvoraAssistantService.ACTION_STOP_SERVICE), 0, 3)
        assertFalse(NyvoraAssistantService.isServiceRunning)
    }

    @Test
    fun `default assistant status evaluation, settings card, and compact overlay interactions work`() {
        Settings.Secure.putString(context.contentResolver, "assistant", "")
        val initialStatus = AssistantSystemHelper.evaluateDefaultAssistantStatus(context)
        assertFalse(initialStatus.isDefaultAssistant)

        val selfComponent = ComponentName(context.packageName, "com.example.android.assistant.NyvoraVoiceInteractionService").flattenToString()
        Settings.Secure.putString(context.contentResolver, "assistant", selfComponent)
        val activeStatus = AssistantSystemHelper.evaluateDefaultAssistantStatus(context)
        assertTrue(activeStatus.isDefaultAssistant)

        val app = ApplicationProvider.getApplicationContext<Application>()
        val vm = NyvoraViewModel(app)
        composeRule.setContent {
            NyvoraTheme {
                FloatingBubbleSettingsScreen(viewModel = vm, onBack = {}, onRequestOverlayPermission = {})
            }
        }
        composeRule.waitForIdle()
        composeRule.onNode(hasScrollToIndexAction()).performScrollToIndex(1)
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Default Digital Assistant & Power Button").assertIsDisplayed()
        composeRule.onNodeWithTag("assist_open_default_settings_btn").assertIsDisplayed()
        composeRule.onNodeWithTag("assist_preview_compact_overlay_btn").assertIsDisplayed()
    }

    @Test
    fun `compact assist overlay sheet submits text, handles actions, and dismisses cleanly`() {
        var dismissed = false
        var submittedCmd = ""
        var micClicked = false
        var attachClicked = false
        var expandedClicked = false

        composeRule.setContent {
            NyvoraTheme {
                CompactAssistOverlaySheet(
                    statusText = "Ready over current screen",
                    onDismiss = { dismissed = true },
                    onSubmitText = { submittedCmd = it },
                    onStartMic = { micClicked = true },
                    onOpenAttachments = { attachClicked = true },
                    onExpandToApp = { expandedClicked = true }
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("compact_assist_input").performTextInput("Open YouTube and search Dr Sahib")
        composeRule.onNodeWithTag("compact_assist_send_btn").performClick()
        assertEquals("Open YouTube and search Dr Sahib", submittedCmd)

        composeRule.onNodeWithTag("compact_assist_mic_btn").performClick()
        assertTrue(micClicked)

        composeRule.onNodeWithTag("compact_assist_attach_btn").performClick()
        assertTrue(attachClicked)

        composeRule.onNodeWithTag("compact_assist_expand_btn").performClick()
        assertTrue(expandedClicked)

        composeRule.onNodeWithTag("compact_assist_close_btn").performClick()
        assertTrue(dismissed)
    }
}
