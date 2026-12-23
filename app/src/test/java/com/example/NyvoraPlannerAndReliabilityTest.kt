package com.example

import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.os.Environment
import android.provider.Settings
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.android.accessibility.AccessibilityBridge
import com.example.android.accessibility.AccessibilityStatusState
import com.example.android.accessibility.NyvoraAccessibilityService
import com.example.android.device.DeviceControlManager
import com.example.android.launcher.AppCatalogManager
import com.example.android.projection.ScreenCaptureCoordinator
import com.example.android.projection.ScreenCaptureState
import com.example.core.common.DetectedLanguage
import com.example.core.database.NyvoraDatabase
import com.example.core.database.TaskHistoryEntity
import com.example.core.permissions.PermissionMonitor
import com.example.data.ai.NyvoraAiClient
import com.example.domain.agent.AgentRuntimeHub
import com.example.domain.models.ActiveTaskState
import com.example.domain.models.AgentPhase
import com.example.domain.models.AgentToolCall
import com.example.domain.models.RiskLevel
import com.example.voice.LipSyncController
import com.example.voice.NyvoraVoiceEngine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowStatFs

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class NyvoraPlannerAndReliabilityTest {

    private lateinit var context: Context
    private lateinit var db: NyvoraDatabase
    private lateinit var aiClient: NyvoraAiClient

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, NyvoraDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        aiClient = NyvoraAiClient(db.apiUsageDao())
        AccessibilityBridge.detach("Test reset")
        Settings.Secure.putString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, "")
    }

    @After
    fun tearDown() {
        AccessibilityBridge.detach("Test cleanup")
        db.close()
    }

    @Test
    fun `semantic planner parses YouTube search and play_video_result workflow`() {
        val searchJson = """
            {
              "goalSummary": "Play Dr Sahib video on YouTube",
              "phaseNote": "Using YouTube search intent with clean extracted entity",
              "extractedSearchQuery": "Dr Sahib",
              "targetAppQuery": "YouTube",
              "toolName": "open_app_search",
              "appNameQuery": "YouTube",
              "searchQuery": "Dr Sahib",
              "expectedOutcome": "YouTube opens showing videos for Dr Sahib",
              "spokenResponse": "Searching YouTube for Dr Sahib."
            }
        """.trimIndent()

        val searchDecision = aiClient.parsePlannerDecision(searchJson, DetectedLanguage.ENGLISH)
        assertTrue(searchDecision.toolCall is AgentToolCall.OpenAppSearch)
        val searchTool = searchDecision.toolCall as AgentToolCall.OpenAppSearch
        assertEquals("YouTube", searchTool.appNameQuery)
        assertEquals("Dr Sahib", searchTool.searchQuery)
        assertFalse(searchTool.searchQuery.contains("Open YouTube", ignoreCase = true))

        val playJson = """
            {
              "goalSummary": "Tap and play first relevant Dr Sahib video",
              "phaseNote": "Tapping top YouTube video result",
              "toolName": "play_video_result",
              "query": "Dr Sahib",
              "spokenResponse": "Opening Dr Sahib's video."
            }
        """.trimIndent()
        val playDecision = aiClient.parsePlannerDecision(playJson, DetectedLanguage.ENGLISH)
        assertTrue(playDecision.toolCall is AgentToolCall.PlayVideoResult)
        assertEquals("Dr Sahib", (playDecision.toolCall as AgentToolCall.PlayVideoResult).queryHint)
        assertEquals(RiskLevel.LOW, playDecision.toolCall.riskLevel)
    }

    @Test
    fun `WhatsApp send requires high-risk confirmation only on press_send_button`() {
        val prepJson = """
            {
              "goalSummary": "Open WhatsApp and prepare message to Ahmed",
              "toolName": "send_message_workflow",
              "appNameQuery": "WhatsApp",
              "recipient": "Ahmed",
              "message": "Hello",
              "spokenResponse": "Opening Ahmed's chat in WhatsApp."
            }
        """.trimIndent()
        val prepDecision = aiClient.parsePlannerDecision(prepJson, DetectedLanguage.ENGLISH)
        assertTrue(prepDecision.toolCall is AgentToolCall.SendMessageWorkflow)
        assertEquals(RiskLevel.LOW, prepDecision.toolCall.riskLevel)

        val sendJson = """
            {
              "goalSummary": "Send typed message to Ahmed",
              "toolName": "press_send_button",
              "recipient": "Ahmed",
              "message": "Hello",
              "spokenResponse": "Ready to send Hello to Ahmed. Please confirm."
            }
        """.trimIndent()
        val sendDecision = aiClient.parsePlannerDecision(sendJson, DetectedLanguage.ENGLISH)
        assertTrue(sendDecision.toolCall is AgentToolCall.PressSendButton)
        assertEquals(RiskLevel.HIGH, sendDecision.toolCall.riskLevel)
    }

    @Test
    fun `accessibility monitor distinguishes states and survives onInterrupt without detaching`() {
        // 1. Disabled in Android Settings -> PERMISSION_REQUIRED
        val reqReport = AccessibilityBridge.evaluateSystemStatus(context)
        assertEquals(AccessibilityStatusState.PERMISSION_REQUIRED, reqReport.state)
        assertFalse(reqReport.isEnabledInSettings)

        // 2. Enabled in Android Settings, not yet bound -> ENABLED (before first connect) or DISCONNECTED (if previously connected)
        val component = ComponentName(context, NyvoraAccessibilityService::class.java).flattenToString()
        Settings.Secure.putString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, component)

        val controller = Robolectric.buildService(NyvoraAccessibilityService::class.java).create()
        val svc = controller.get()
        AccessibilityBridge.attach(svc)
        val connectedReport = AccessibilityBridge.evaluateSystemStatus(context)
        assertEquals(AccessibilityStatusState.CONNECTED, connectedReport.state)
        assertTrue(AccessibilityBridge.isConnected.value)

        // 3. onInterrupt must NOT disconnect or clear service binding
        svc.onInterrupt()
        val afterInterrupt = AccessibilityBridge.evaluateSystemStatus(context)
        assertEquals(AccessibilityStatusState.CONNECTED, afterInterrupt.state)
        assertTrue(AccessibilityBridge.isConnected.value)
        assertTrue(afterInterrupt.diagnostics.any { it.eventType == "INTERRUPTED" })

        // 4. onUnbind marks DISCONNECTED while permission remains enabled
        svc.onUnbind(null)
        val disconnectedReport = AccessibilityBridge.evaluateSystemStatus(context)
        assertEquals(AccessibilityStatusState.DISCONNECTED, disconnectedReport.state)
        assertFalse(AccessibilityBridge.isConnected.value)
    }

    @Test
    fun `screen capture coordinator guards recycled bitmaps and permission denial cleanly`() {
        val bmp = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888)
        ScreenCaptureCoordinator.update {
            ScreenCaptureState(
                isActive = true,
                isPaused = false,
                latestBitmap = bmp
            )
        }
        assertTrue(ScreenCaptureCoordinator.getSafeSnapshotBitmap() != null)

        bmp.recycle()
        assertNull(ScreenCaptureCoordinator.getSafeSnapshotBitmap())

        ScreenCaptureCoordinator.markPermissionDenied()
        assertFalse(ScreenCaptureCoordinator.state.value.isActive)
        assertNull(ScreenCaptureCoordinator.state.value.latestBitmap)
    }

    @Test
    fun `voice engine suppresses duplicate speech within window and stops cleanly`() {
        val voiceEngine = NyvoraVoiceEngine(context, db.apiUsageDao(), LipSyncController())
        assertFalse(voiceEngine.shouldSkipDuplicateSpeech("Opening YouTube now", nowMs = 1000L))
        assertTrue(voiceEngine.shouldSkipDuplicateSpeech("  opening   youtube now ", nowMs = 2000L))
        assertFalse(voiceEngine.shouldSkipDuplicateSpeech("Opening YouTube now", nowMs = 5000L))

        voiceEngine.stopAllVoice()
        assertFalse(voiceEngine.voiceState.value.continuousConversationEnabled)
        assertEquals("Stopped", voiceEngine.voiceState.value.micStatusLabel)
        voiceEngine.release()
    }

    @Test
    fun `API reliability distinguishes transient 429 and 503 from non-transient 403`() {
        assertTrue(aiClient.isTransientServerMessage("429 Resource Exhausted"))
        assertTrue(aiClient.isTransientServerMessage("Deadline exceeded"))
        assertTrue(aiClient.isTransientServerMessage("HTTP 503 service unavailable"))
        assertFalse(aiClient.isTransientServerMessage("HTTP 403 App Check token invalid"))
        assertFalse(aiClient.isTransientServerMessage("HTTP 400 Invalid thinking level"))
        assertFalse(aiClient.isTransientAiFailure(IllegalStateException("HTTP 403 forbidden")))

        assertEquals(429, aiClient.extractHttpStatusCodeFromMessage("HTTP 429 Too Many Requests"))
        assertEquals(403, aiClient.extractHttpStatusCodeFromMessage("HTTP 403 App Check invalid"))

        val retryAfterDelay = aiClient.computeBackoffDelayMs(0, "HTTP 429 Retry-After: 4")
        assertEquals(4000L, retryAfterDelay)
    }

    @Test
    fun `permission monitor reports truthful denied defaults in clean test environment`() {
        val monitor = PermissionMonitor(context)
        val snap = monitor.readCurrentSnapshot(screenCaptureActive = false)
        assertFalse(snap.microphoneGranted)
        assertFalse(snap.overlayGranted)
        assertFalse(snap.accessibilityEnabled)
        assertFalse(snap.screenCaptureActive)
    }

    @Test
    fun `device control reads telemetry and guards unauthorized brightness writes`() {
        ShadowStatFs.registerStats(Environment.getDataDirectory().path, 256_000, 128_000, 128_000)
        val deniedControl = DeviceControlManager(context, canWriteSettingsProvider = { false })
        val telemetry = deniedControl.readTelemetry()
        assertTrue(telemetry.storageTotalGb > 0.0)
        assertTrue(telemetry.storageFreeGb > 0.0)
        assertFalse(telemetry.canWriteBrightness)
        val deniedRes = deniedControl.executeAction("brightness_set", "180")
        assertFalse(deniedRes.success)

        val grantedControl = DeviceControlManager(context, canWriteSettingsProvider = { true })
        val grantedRes = grantedControl.executeAction("brightness_set", "180")
        assertTrue(grantedRes.success)
    }

    @Test
    fun `room task history persistence and runtime hub cancellation`() = runTest {
        val id = db.taskHistoryDao().insertTask(
            TaskHistoryEntity(
                userPrompt = "YouTube khol do",
                goalSummary = "Open YouTube",
                status = "COMPLETED",
                stepsJson = "[]",
                stepCount = 1,
                resultSummary = "Launched YouTube"
            )
        )
        assertTrue(id > 0)
        val tasks = db.taskHistoryDao().observeAllTasks().first()
        assertEquals(1, tasks.size)
        assertEquals("YouTube khol do", tasks.first().userPrompt)

        AgentRuntimeHub.updateTaskState(ActiveTaskState(isRunning = true, phase = AgentPhase.EXECUTING))
        assertTrue(AgentRuntimeHub.activeTask.value.isRunning)
        AgentRuntimeHub.updateTaskState(ActiveTaskState(isRunning = false, phase = AgentPhase.CANCELLED))
        assertEquals(AgentPhase.CANCELLED, AgentRuntimeHub.activeTask.value.phase)
    }

    @Test
    fun `app catalog initializes cleanly without crash`() = runTest {
        val catalog = AppCatalogManager(context)
        val apps = catalog.discoverInstalledApps()
        assertTrue(apps.isEmpty() || apps.isNotEmpty())
    }

    @Test
    fun `planner parses analyze_screen tool and AccessibilityBridge detects screen diff`() {
        val analyzeJson = """
            {
              "goalSummary": "Inspect user screen and explain error",
              "phaseNote": "Using analyze_screen tool",
              "toolName": "analyze_screen",
              "question": "Explain this error dialog",
              "spokenResponse": "Checking your current screen now."
            }
        """.trimIndent()
        val decision = aiClient.parsePlannerDecision(analyzeJson, DetectedLanguage.ENGLISH)
        assertTrue(decision.toolCall is AgentToolCall.AnalyzeScreen)
        assertEquals("Explain this error dialog", (decision.toolCall as AgentToolCall.AnalyzeScreen).question)
        assertEquals(RiskLevel.LOW, decision.toolCall.riskLevel)

        val before = com.example.domain.models.ScreenObservationSnapshot(
            packageName = "com.google.android.youtube",
            windowTitle = "Search results page",
            nodes = listOf(
                com.example.domain.models.UiNodeSnapshot(
                    index = 0, viewId = "title", className = "android.widget.TextView",
                    text = "Search Dr Sahib", contentDescription = null, hintText = null,
                    isClickable = true, isEditable = false, isScrollable = false,
                    isChecked = null, boundsString = "0,0,100,50"
                )
            )
        )
        val after = before.copy(windowTitle = "Video playing Dr Sahib")
        assertTrue(AccessibilityBridge.hasScreenChanged(before, after))
        assertFalse(AccessibilityBridge.hasScreenChanged(before, before))
    }

    @Test
    fun `voice engine toggles mute state and classifies spoken stop or mute commands`() {
        val voiceEngine = NyvoraVoiceEngine(context, db.apiUsageDao(), LipSyncController())
        assertEquals("stop_speaking", voiceEngine.classifyVoiceControlCommand("Stop speaking"))
        assertEquals("stop_speaking", voiceEngine.classifyVoiceControlCommand("chup ho jao"))
        assertEquals("stop_listening", voiceEngine.classifyVoiceControlCommand("stop listening"))
        assertEquals("mute_mic", voiceEngine.classifyVoiceControlCommand("mute mic"))
        assertNull(voiceEngine.classifyVoiceControlCommand("Open YouTube"))

        assertFalse(voiceEngine.voiceState.value.isMuted)
        voiceEngine.toggleMute(forceMute = true)
        assertTrue(voiceEngine.voiceState.value.isMuted)
        assertEquals("Muted", voiceEngine.voiceState.value.micStatusLabel)

        voiceEngine.toggleMute(forceMute = false)
        assertFalse(voiceEngine.voiceState.value.isMuted)
        voiceEngine.release()
    }

    @Test
    fun `preferences repository persists AI speed mode, model choice, continuous voice, and debug mode`() = runTest {
        val repo = com.example.data.preferences.NyvoraPreferencesRepository(context)
        repo.setAiSpeedMode("fast")
        repo.setPreferredAiModel("gemini-3.5-flash-lite")
        repo.setContinuousVoiceDefault(true)
        repo.setDebugModeEnabled(true)

        val st = repo.settingsFlow.first()
        assertEquals("fast", st.aiSpeedMode)
        assertEquals("gemini-3.5-flash-lite", st.preferredAiModel)
        assertTrue(st.continuousVoiceDefault)
        assertTrue(st.debugModeEnabled)
    }
}
