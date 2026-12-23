package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.android.capabilities.AppCapabilityAdapter
import com.example.android.capabilities.AppCapabilityRegistry
import com.example.android.capabilities.BrowserAutomationManager
import com.example.android.capabilities.CommunicationWorkflowManager
import com.example.android.files.FileAndDownloadManager
import com.example.android.launcher.AppCatalogManager
import com.example.android.media.MediaControlManager
import com.example.core.common.DetectedLanguage
import com.example.core.database.NyvoraDatabase
import com.example.data.ai.NyvoraAiClient
import com.example.domain.agent.TaskDecompositionEngine
import com.example.domain.models.ActiveTaskState
import com.example.domain.models.AgentToolCall
import com.example.domain.models.ConversationTaskContext
import com.example.domain.models.InstalledAppCapability
import com.example.domain.models.ScreenObservationSnapshot
import com.example.domain.models.TaskExecutionMethod
import com.example.domain.models.UiNodeSnapshot
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

@RunWith(RobolectricTestRunner::class)
class NyvoraPart1UniversalAgentTest {

    private lateinit var context: Context
    private lateinit var db: NyvoraDatabase
    private lateinit var appCatalog: AppCatalogManager
    private lateinit var registry: AppCapabilityRegistry

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, NyvoraDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        registry = AppCapabilityRegistry()
        appCatalog = AppCatalogManager(context, registry)
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun capabilityRegistry_resolvesGenericAndCustomAdaptersForAnyApp() {
        val customApp = InstalledAppCapability(
            packageName = "org.videolan.vlc",
            appName = "VLC",
            supportsSearchIntent = true,
            supportsViewIntent = true,
            supportsSendIntent = false,
            categoryHint = "Video",
            capabilities = listOf("open", "media_view", "search"),
            supportsMediaContentView = true,
            supportsMediaPlaySearch = true
        )

        val adapterIds = registry.resolveAdapterIds(customApp)
        assertTrue(adapterIds.contains("media_adapter"))
        assertTrue(adapterIds.contains("generic_ui_adapter"))

        val customAdapter = object : AppCapabilityAdapter {
            override val adapterId = "custom_vlc_adapter"
            override val displayName = "VLC Custom"
            override fun supports(app: InstalledAppCapability) = app.packageName == "org.videolan.vlc"
            override fun describeCapabilities(app: InstalledAppCapability) = listOf("vlc_stream")
        }
        registry.registerAdapter(customAdapter)

        val updatedIds = registry.resolveAdapterIds(customApp)
        assertTrue(updatedIds.contains("custom_vlc_adapter"))
        assertTrue(updatedIds.indexOf("custom_vlc_adapter") < updatedIds.indexOf("generic_ui_adapter"))
    }

    @Test
    fun taskDecomposition_handlesArbitraryAppsUrduRomanUrduAndContext() {
        // Non-hardcoded app search
        val vlcPlan = TaskDecompositionEngine.decompose("Open VLC and search jazz")
        assertNotNull(vlcPlan)
        assertEquals("VLC", vlcPlan!!.steps.first().targetApp)
        assertEquals(TaskExecutionMethod.APP_SEARCH_INTENT, vlcPlan.steps.first().executionMethod)
        assertEquals("jazz", vlcPlan.steps.first().params["query"])

        // Non-hardcoded messaging app with exact text preservation
        val signalPlan = TaskDecompositionEngine.decompose("Open Signal and message Tariq saying 'I am on my way'")
        assertNotNull(signalPlan)
        val inputStep = signalPlan!!.steps.first { it.executionMethod == TaskExecutionMethod.ACCESSIBILITY_INPUT }
        assertEquals("I am on my way", inputStep.params["text"])
        val sendStep = signalPlan.steps.first { it.executionMethod == TaskExecutionMethod.ACCESSIBILITY_SEND_MESSAGE }
        assertTrue(sendStep.requiresConfirmation)

        // Roman Urdu & Urdu commands
        val romanOpen = TaskDecompositionEngine.decompose("VLC khol do")
        assertNotNull(romanOpen)
        assertEquals(TaskExecutionMethod.PACKAGE_LAUNCH, romanOpen!!.steps.first().executionMethod)
        assertEquals("VLC", romanOpen.steps.first().targetApp)

        val urduOpen = TaskDecompositionEngine.decompose("یوٹیوب کھولو")
        assertNotNull(urduOpen)
        assertEquals(TaskExecutionMethod.PACKAGE_LAUNCH, urduOpen!!.steps.first().executionMethod)

        val correctionPause = TaskDecompositionEngine.decompose("no, rok do")
        assertNotNull(correctionPause)
        assertEquals(TaskExecutionMethod.MEDIA_CONTROL, correctionPause!!.steps.first().executionMethod)
        assertEquals("pause", correctionPause.steps.first().params["action"])

        val romanScroll = TaskDecompositionEngine.decompose("neeche scroll karo")
        assertNotNull(romanScroll)
        assertEquals("DOWN", romanScroll!!.steps.first().params["direction"])

        // Context resolves pronoun ambiguity when lastRecipient is known
        val ambigWithoutCtx = TaskDecompositionEngine.detectAmbiguity("send message to him")
        assertTrue(ambigWithoutCtx.needsClarification)
        val ambigWithCtx = TaskDecompositionEngine.detectAmbiguity(
            "send message to him",
            ConversationTaskContext(lastRecipient = "Tariq")
        )
        assertFalse(ambigWithCtx.needsClarification)
    }

    @Test
    fun appManagement_strictlyDistinguishesOpenRecentsUninstallAndForceStop() = runBlocking {
        val uninstallPlan = TaskDecompositionEngine.decompose("uninstall SomeApp")
        assertNotNull(uninstallPlan)
        assertEquals(TaskExecutionMethod.APP_MANAGEMENT, uninstallPlan!!.steps.first().executionMethod)
        assertTrue(uninstallPlan.steps.first().requiresConfirmation)

        val recentsPlan = TaskDecompositionEngine.decompose("open recents")
        assertNotNull(recentsPlan)
        assertEquals(TaskExecutionMethod.GLOBAL_NAVIGATION, recentsPlan!!.steps.first().executionMethod)
        assertEquals("recents", recentsPlan.steps.first().params["action"])

        val forceStopOutcome = appCatalog.executeAppManagement("force_stop", "ExampleApp", "com.example.missing")
        assertFalse(forceStopOutcome.success)
        assertTrue(forceStopOutcome.requiresUserAction)
        assertNotNull(forceStopOutcome.limitationNote)
        assertTrue(forceStopOutcome.limitationNote!!.contains("Android 14/15"))
    }

    @Test
    fun mediaControl_reportsHonestPlaybackAndSeekBoundaries() = runBlocking {
        val media = MediaControlManager(context, appCatalog)
        val seekOutcome = media.executeMediaAction("seek", value = 60)
        assertFalse(seekOutcome.success)
        assertFalse(seekOutcome.playbackVerified)
        assertNotNull(seekOutcome.limitationNote)

        val status = media.getPlaybackStatus()
        assertTrue(status.success)
        assertNull(status.activeTrackInfo) // No Notification Listener granted in unit test env
    }

    @Test
    fun fileManager_enforcesScopedStorageHonestyAndVerifiesRealFiles() {
        val fm = FileAndDownloadManager(context, db.downloadDao())
        val androidDataLimit = fm.describeStorageAccessLimitation("/storage/emulated/0/Android/data/com.example/files")
        assertNotNull(androidDataLimit)
        assertTrue(androidDataLimit!!.contains("scoped storage"))

        val tempFile = File(context.cacheDir, "nyvora_part1_verify.txt")
        tempFile.writeText("verified content")
        try {
            val verified = fm.verifyFileExistsAndSize(tempFile.absolutePath, expectedMinBytes = 5L)
            assertTrue(verified.success)
            assertTrue(verified.verified)
            assertTrue(verified.sizeBytes >= 5L)

            val missing = fm.verifyFileExistsAndSize(File(context.cacheDir, "does_not_exist.txt").absolutePath)
            assertFalse(missing.success)
            assertFalse(missing.verified)
        } finally {
            tempFile.delete()
        }
    }

    @Test
    fun communicationWorkflow_blocksAmbiguousRecipientsAndPreservesExactText() = runBlocking {
        val comm = CommunicationWorkflowManager(context, appCatalog)
        val ambiguous = comm.prepareDraft("sms", "someone", "Exact meeting at 5:30 PM!")
        assertFalse(ambiguous.success)
        assertTrue(ambiguous.requiresConfirmation)
        assertEquals("Exact meeting at 5:30 PM!", ambiguous.exactMessagePreserved)
    }

    @Test
    fun browserAutomation_validatesUrlSafetyAndDetectsAuthAndPaymentScreens() {
        val browser = BrowserAutomationManager(context, appCatalog)
        assertEquals("https://example.com", browser.normalizeAndValidateUrl("example.com"))
        assertEquals("https://openai.com/docs", browser.normalizeAndValidateUrl("https://openai.com/docs"))
        assertNull(browser.normalizeAndValidateUrl("javascript:alert(1)"))
        assertNull(browser.normalizeAndValidateUrl("file:///etc/passwd"))
        assertNull(browser.normalizeAndValidateUrl("content://com.android.contacts/data"))
        assertNull(browser.normalizeAndValidateUrl("intent://evil#Intent;end"))

        val captchaSnap = ScreenObservationSnapshot(
            accessibilityConnected = true,
            nodes = listOf(
                UiNodeSnapshot(0, null, "TextView", "Verify you are human", null, null, false, false, false, null, "0,0,100,100")
            )
        )
        assertNotNull(browser.detectRestrictedPageSignals(captchaSnap))

        val paymentSnap = ScreenObservationSnapshot(
            accessibilityConnected = true,
            nodes = listOf(
                UiNodeSnapshot(0, null, "EditText", "Card number", null, null, false, true, false, null, "0,0,100,100")
            )
        )
        assertNotNull(browser.detectRestrictedPageSignals(paymentSnap))
    }

    @Test
    fun aiClient_parsesAllNewUniversalAgentToolCalls() {
        val client = NyvoraAiClient(db.apiUsageDao())

        val mediaDecision = client.parsePlannerDecision(
            """{"goalSummary":"Pause music","phaseNote":"Pausing","toolName":"media_control","mediaAction":"pause","spokenResponse":"Pausing."}""",
            DetectedLanguage.ENGLISH
        )
        assertTrue(mediaDecision.toolCall is AgentToolCall.MediaControl)
        assertEquals("pause", (mediaDecision.toolCall as AgentToolCall.MediaControl).action)

        val fileDecision = client.parsePlannerDecision(
            """{"goalSummary":"Verify download","phaseNote":"Check size","toolName":"file_operation","fileOperation":"verify","pathOrUri":"/tmp/a.pdf","spokenResponse":"Checking."}""",
            DetectedLanguage.ENGLISH
        )
        assertTrue(fileDecision.toolCall is AgentToolCall.FileOperation)
        assertEquals("verify", (fileDecision.toolCall as AgentToolCall.FileOperation).operation)

        val browserDecision = client.parsePlannerDecision(
            """{"goalSummary":"Open docs","phaseNote":"Launch URL","toolName":"browser_action","browserAction":"open_url","openUrl":"https://kotlinlang.org","spokenResponse":"Opening."}""",
            DetectedLanguage.ENGLISH
        )
        assertTrue(browserDecision.toolCall is AgentToolCall.BrowserAction)
        assertEquals("https://kotlinlang.org", (browserDecision.toolCall as AgentToolCall.BrowserAction).url)

        val appMgmtDecision = client.parsePlannerDecision(
            """{"goalSummary":"Force stop app","phaseNote":"Honest handling","toolName":"app_management","appManagementOp":"force_stop","appNameQuery":"Demo","spokenResponse":"Checking."}""",
            DetectedLanguage.ENGLISH
        )
        assertTrue(appMgmtDecision.toolCall is AgentToolCall.AppManagement)
        assertEquals("force_stop", (appMgmtDecision.toolCall as AgentToolCall.AppManagement).operation)

        val commDecision = client.parsePlannerDecision(
            """{"goalSummary":"Draft email","phaseNote":"Prepare draft","toolName":"prepare_communication","commChannel":"email","recipient":"a@b.com","messageText":"Hi there","subject":"Hello","spokenResponse":"Preparing."}""",
            DetectedLanguage.ENGLISH
        )
        assertTrue(commDecision.toolCall is AgentToolCall.PrepareCommunication)
        val commCall = commDecision.toolCall as AgentToolCall.PrepareCommunication
        assertEquals("email", commCall.channel)
        assertEquals("Hi there", commCall.messageText)

        // ActiveTaskState checkpoint defaults verify cleanly
        val checkpoint = ActiveTaskState(completedStepIndices = listOf(0, 1), lastSuccessfulStepIndex = 1, canResume = true)
        assertTrue(checkpoint.canResume)
        assertEquals(1, checkpoint.lastSuccessfulStepIndex)
    }
}
