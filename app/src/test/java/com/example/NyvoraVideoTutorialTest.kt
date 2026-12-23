package com.example

import android.app.Application
import android.content.Context
import android.provider.Settings
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.test.core.app.ApplicationProvider
import com.example.android.device.DeviceControlManager
import com.example.android.privilege.DevicePrivilegeManager
import com.example.android.privilege.WirelessAdbManager
import com.example.android.tutorial.DeviceCompatibilityReport
import com.example.android.tutorial.TutorialActionPlannerAndExecutor
import com.example.android.tutorial.TutorialActionType
import com.example.android.tutorial.TutorialAnalysisResult
import com.example.android.tutorial.TutorialCommandSafetyVerdict
import com.example.android.tutorial.TutorialExtractedStep
import com.example.android.tutorial.TutorialStepCompatibility
import com.example.android.tutorial.TutorialStepExecutionStatus
import com.example.android.tutorial.VideoTutorialExtractor
import com.example.core.database.ApiUsageDao
import com.example.core.database.ApiUsageRecordEntity
import com.example.data.ai.NyvoraAiClient
import com.example.features.main.NyvoraViewModel
import com.example.features.tools.TutorialConfiguratorScreen
import com.example.ui.theme.NyvoraTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class NyvoraVideoTutorialTest {

    @get:Rule
    val composeRule = createComposeRule()

    private class FakeApiUsageDao : ApiUsageDao {
        override suspend fun insertUsage(record: ApiUsageRecordEntity) {}
        override fun observeRecentUsage(): Flow<List<ApiUsageRecordEntity>> = flowOf(emptyList())
        override fun observeRequestCountSince(sinceMs: Long): Flow<Int> = flowOf(0)
        override fun observeRateLimitCountSince(sinceMs: Long): Flow<Int> = flowOf(0)
        override suspend fun clearUsage() {}
    }

    @Test
    fun `youtube id and ytInitialPlayerResponse and timedtext extraction work accurately`() {
        assertEquals("dQw4w9WgXcQ", VideoTutorialExtractor.extractYouTubeVideoId("https://www.youtube.com/watch?v=dQw4w9WgXcQ&t=12s"))
        assertEquals("abc12345XYZ", VideoTutorialExtractor.extractYouTubeVideoId("https://youtu.be/abc12345XYZ"))
        assertEquals("short987654", VideoTutorialExtractor.extractYouTubeVideoId("https://www.youtube.com/shorts/short987654"))

        val fakeHtml = """
            <html><script>var ytInitialPlayerResponse = {"videoDetails":{"title":"Enable Developer Options","lengthSeconds":"95"},"captions":{"playerCaptionsTracklistRenderer":{"captionTracks":[{"baseUrl":"https://example.com/cap"}]}}};</script></html>
        """.trimIndent()
        val json = VideoTutorialExtractor.extractYtInitialPlayerResponseJson(fakeHtml)
        assertNotNull(json)
        assertTrue(json!!.contains("Enable Developer Options"))

        val xmlCaptions = """
            <transcript>
              <text start="2.0" dur="3.0">First open Settings on your phone.</text>
              <text start="14.5" dur="4.0">Tap About phone &amp; tap OS version 7 times.</text>
            </transcript>
        """.trimIndent()
        val parsed = VideoTutorialExtractor.parseCaptionPayload(xmlCaptions)
        assertTrue(parsed.contains("[00:02] First open Settings on your phone."))
        assertTrue(parsed.contains("[00:14] Tap About phone & tap OS version 7 times."))
    }

    @Test
    fun `ad and sponsor noise pre-filtering removes promos without losing instructions`() {
        val transcript = """
            [00:05] Before we start, this video is sponsored by NordVPN. Use my promo code TECH50!
            [00:25] Open Settings and go to About phone.
            [00:35] Smash that subscribe button and hit the bell icon!
            [00:42] Tap OS version seven times to unlock Developer options.
        """.trimIndent()

        val (cleaned, removed) = VideoTutorialExtractor.preFilterTranscriptNoise(transcript)
        assertEquals(2, removed.size)
        assertTrue(cleaned.contains("Open Settings and go to About phone."))
        assertTrue(cleaned.contains("Tap OS version seven times"))
        assertFalse(cleaned.contains("NordVPN"))
    }

    @Test
    fun `blocked social platform links report honest fallback limitation`() = runBlocking {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val extractor = VideoTutorialExtractor(ctx)

        val result = extractor.ingestFromUrl("https://www.tiktok.com/@creator/video/7123456789")
        assertNotNull(result.accessBlockedReason)
        assertFalse(result.hasUsableContent)
        assertTrue(result.limitationExplanation!!.contains("TikTok"))
        assertTrue(result.fallbackPrompt!!.contains("upload", ignoreCase = true))
    }

    @Test
    fun `structured tutorial JSON parser extracts ordered steps and filtered ads cleanly`() {
        val client = NyvoraAiClient(FakeApiUsageDao())
        val rawJson = """
            {
              "tutorialTitle": "Enable Developer Options",
              "goalSummary": "Unlock Developer Options on Android",
              "tutorialTargetDevice": "Stock Pixel Android 15",
              "deviceAdaptationSummary": "On Xiaomi HyperOS tap OS version instead of Build number.",
              "extractionConfidenceNote": "Parsed from captions and 3 keyframes.",
              "filteredOutAdNotes": ["Sponsor read for VPN at 00:08"],
              "steps": [
                {
                  "stepOrder": 1,
                  "title": "Open About Phone",
                  "timestampHint": "00:18",
                  "instructionDetail": "Open Settings and scroll to About phone.",
                  "uiMenuPath": "Settings -> About phone",
                  "targetControlText": "About phone",
                  "mentionedShellCommand": "",
                  "suggestedActionKey": "about_phone"
                },
                {
                  "stepOrder": 2,
                  "title": "Enable Developer Options",
                  "timestampHint": "00:30",
                  "instructionDetail": "Tap Build number 7 times until developer mode unlocks.",
                  "uiMenuPath": "Settings -> About phone -> Build number",
                  "targetControlText": "Build number",
                  "mentionedShellCommand": "",
                  "suggestedActionKey": "developer_settings"
                },
                {
                  "stepOrder": 3,
                  "title": "Dangerous Shell Command",
                  "instructionDetail": "Run fastboot erase system",
                  "mentionedShellCommand": "fastboot erase system",
                  "suggestedActionKey": "none"
                }
              ]
            }
        """.trimIndent()

        val parsed = client.parseTutorialAnalysisJson(
            jsonText = rawJson,
            fallbackTitle = "Fallback",
            fallbackGoal = "Enable Developer Options"
        )
        assertEquals("Enable Developer Options", parsed.tutorialTitle)
        assertEquals(1, parsed.filteredOutAdNotes.size)
        assertEquals(3, parsed.extractedSteps.size)
        assertEquals("about_phone", parsed.extractedSteps[0].suggestedActionKey)
    }

    @Test
    fun `planner adapts Xiaomi HyperOS caveats and blocks unsafe tutorial shell commands`() = runBlocking {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val planner = TutorialActionPlannerAndExecutor(
            context = ctx,
            deviceControl = DeviceControlManager(ctx),
            privilegeManager = DevicePrivilegeManager(ctx),
            wirelessAdbManager = WirelessAdbManager(ctx, ioDispatcher = Dispatchers.Unconfined)
        )

        val xiaomiCompat = DeviceCompatibilityReport(
            manufacturer = "Xiaomi",
            model = "2210129SG",
            androidVersion = "15",
            sdkInt = 35,
            osUiFlavor = "Xiaomi HyperOS (Android 15)",
            isXiaomiHyperOs = true,
            accessibilityConnected = false,
            canWriteSettings = false,
            canDrawOverlays = false,
            developerOptionsEnabled = false,
            usbDebuggingEnabled = false,
            wirelessDebuggingEnabled = false,
            wirelessAdbSessionConnected = false,
            suBinaryPresent = false,
            rootGranted = false
        )

        val analysis = TutorialAnalysisResult(
            tutorialTitle = "Enable Developer Options",
            goalSummary = "Enable Developer Options",
            tutorialTargetDevice = "Pixel Android 14",
            deviceAdaptationSummary = "HyperOS uses OS version",
            filteredOutAdNotes = listOf("Sponsor segment"),
            extractedSteps = listOf(
                TutorialExtractedStep(
                    stepOrder = 1,
                    title = "Unlock Developer Options",
                    instructionDetail = "Open About phone and tap Build number 7 times.",
                    suggestedActionKey = "about_phone"
                ),
                TutorialExtractedStep(
                    stepOrder = 2,
                    title = "Verify Dev State",
                    instructionDetail = "Check development_settings_enabled",
                    mentionedShellCommand = "adb shell settings get global development_settings_enabled"
                ),
                TutorialExtractedStep(
                    stepOrder = 3,
                    title = "Wipe Partition",
                    instructionDetail = "Run rm -rf /data/local",
                    mentionedShellCommand = "rm -rf /data/local"
                )
            ),
            extractionConfidenceNote = "Captions"
        )

        val plan = planner.buildExecutionPlan(analysis, xiaomiCompat)
        assertEquals(4, plan.size) // 3 extracted steps + auto verify step
        assertEquals(TutorialActionType.OPEN_SETTINGS_PANEL, plan[0].actionType)
        assertTrue(plan[0].sourceDetail.contains("OS version"))

        // Step 2 is allowlisted read-only command, but requires Wireless ADB connection or manual verification
        assertEquals(TutorialCommandSafetyVerdict.SAFE_ALLOWLISTED_READONLY, plan[1].safetyVerdict)
        assertEquals(TutorialStepCompatibility.MANUAL_REQUIRED, plan[1].compatibilityStatus)

        // Step 3 destructive shell command must be strictly blocked
        assertEquals(TutorialActionType.BLOCKED_UNSAFE_COMMAND, plan[2].actionType)
        assertEquals(TutorialStepCompatibility.UNSUPPORTED_OR_BLOCKED, plan[2].compatibilityStatus)
        assertEquals(TutorialStepExecutionStatus.BLOCKED, plan[2].executionStatus)

        val blockedOutcome = planner.executeStep(plan[2])
        assertEquals(TutorialStepExecutionStatus.BLOCKED, blockedOutcome.updatedStep.executionStatus)
        assertTrue(blockedOutcome.logEntry.isError)
    }

    @Test
    fun `executeStep opens verified Android settings panel and updates live compatibility verification`() = runBlocking {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        Settings.Global.putInt(ctx.contentResolver, Settings.Global.DEVELOPMENT_SETTINGS_ENABLED, 1)

        val planner = TutorialActionPlannerAndExecutor(
            context = ctx,
            deviceControl = DeviceControlManager(ctx),
            privilegeManager = DevicePrivilegeManager(ctx),
            wirelessAdbManager = WirelessAdbManager(ctx, ioDispatcher = Dispatchers.Unconfined)
        )
        val compat = planner.evaluateDeviceCompatibility()
        assertTrue(compat.developerOptionsEnabled)

        val verifyPlan = planner.buildExecutionPlan(
            TutorialAnalysisResult(
                tutorialTitle = "Enable Developer Options",
                goalSummary = "Enable Developer Options",
                tutorialTargetDevice = "Android 15",
                deviceAdaptationSummary = "",
                filteredOutAdNotes = emptyList(),
                extractedSteps = listOf(
                    TutorialExtractedStep(
                        stepOrder = 1,
                        title = "Open Developer Options",
                        instructionDetail = "Open Developer Options menu.",
                        suggestedActionKey = "developer_settings"
                    )
                ),
                extractionConfidenceNote = "Manual"
            ),
            compat
        )

        val outcome = planner.executeStep(verifyPlan.last())
        assertEquals(TutorialStepExecutionStatus.VERIFIED, outcome.updatedStep.executionStatus)
        assertTrue(outcome.updatedStep.verificationResult.contains("Developer Options=Enabled"))
    }

    @Test
    fun `tutorial configurator UI displays link input, zero-permission uploads, fallback box, and cancel action`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val vm = NyvoraViewModel(app)

        composeRule.setContent {
            NyvoraTheme {
                TutorialConfiguratorScreen(viewModel = vm, onBack = {})
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("fullscreen_ai_character_background").assertExists()
        composeRule.onNodeWithTag("tutorial_url_input").assertIsDisplayed()
        composeRule.onNodeWithTag("tutorial_goal_input").assertIsDisplayed()
        composeRule.onNodeWithTag("tutorial_analyze_url_btn").assertIsDisplayed()

        // Blank URL safely triggers fallback explanation instead of fake analysis
        composeRule.onNodeWithTag("tutorial_analyze_url_btn").performClick()
        composeRule.waitForIdle()

        composeRule.onNode(hasScrollToIndexAction()).performScrollToIndex(2)
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Alternative Inputs Needed (Video Restricted or No Captions)").assertIsDisplayed()
        composeRule.onNodeWithTag("tutorial_upload_video_btn").assertIsDisplayed()
        composeRule.onNodeWithTag("tutorial_upload_screenshots_btn").assertIsDisplayed()
        composeRule.onNodeWithTag("tutorial_manual_input").assertIsDisplayed()
    }
}
