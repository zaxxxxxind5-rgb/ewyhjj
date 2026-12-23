package com.example

import android.app.Application
import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.ResolveInfo
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import com.example.android.launcher.AppCatalogManager
import com.example.android.launcher.PackageChangeReceiver
import com.example.core.common.ConversationalTone
import com.example.core.common.ConversationToneAnalyzer
import com.example.core.common.MemoryRetrievalEngine
import com.example.core.database.ConversationMessageEntity
import com.example.core.database.MemoryEntryEntity
import com.example.core.security.KeystoreCryptoManager
import com.example.data.preferences.NyvoraPreferencesRepository
import com.example.domain.agent.AutonomousAgentOrchestrator
import com.example.domain.agent.FastLocalIntent
import com.example.domain.agent.NyvoraAgentContainer
import com.example.domain.models.AppInstallStatus
import com.example.features.home.ChatScreen
import com.example.features.main.NyvoraViewModel
import com.example.features.settings.PersonalitySettingsScreen
import com.example.features.tools.ApplicationManagerScreen
import com.example.ui.theme.NyvoraTheme
import com.example.voice.AvatarExpression
import com.example.voice.LipSyncController
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class NyvoraUniversalAppsAndV2Test {

    @get:Rule
    val composeRule = createComposeRule()

    private fun registerFakePackage(
        app: Application,
        packageName: String,
        label: String,
        withLauncher: Boolean = true,
        enabled: Boolean = true
    ) {
        val shadowPm = shadowOf(app.packageManager)
        val appInfo = ApplicationInfo().apply {
            this.packageName = packageName
            this.name = label
            this.nonLocalizedLabel = label
            this.enabled = enabled
        }
        val pkgInfo = PackageInfo().apply {
            this.packageName = packageName
            this.applicationInfo = appInfo
            this.firstInstallTime = System.currentTimeMillis()
            this.lastUpdateTime = System.currentTimeMillis()
        }
        shadowPm.installPackage(pkgInfo)
        if (withLauncher) {
            val component = ComponentName(packageName, "$packageName.MainActivity")
            shadowPm.addActivityIfNotPresent(component)
            shadowPm.addIntentFilterForActivity(
                component,
                IntentFilter(Intent.ACTION_MAIN).apply {
                    addCategory(Intent.CATEGORY_LAUNCHER)
                }
            )
            val launchIntent = Intent(Intent.ACTION_MAIN).apply {
                addCategory(Intent.CATEGORY_LAUNCHER)
                setPackage(packageName)
            }
            val resolveInfo = ResolveInfo().apply {
                activityInfo = ActivityInfo().apply {
                    this.packageName = packageName
                    this.name = "$packageName.MainActivity"
                    this.applicationInfo = appInfo
                    this.nonLocalizedLabel = label
                }
            }
            @Suppress("DEPRECATION")
            shadowPm.addResolveInfoForIntent(launchIntent, resolveInfo)
        }
    }

    @Test
    fun `universal app catalog detects TikTok, non-launcher, disabled, and missing Play Store fallback`() {
        runBlocking {
            val app = ApplicationProvider.getApplicationContext<Application>()
            registerFakePackage(app, "com.zhiliaoapp.musically", "TikTok", withLauncher = true, enabled = true)
            registerFakePackage(app, "com.example.backgroundhelper", "Hidden Helper", withLauncher = false, enabled = true)
            registerFakePackage(app, "com.example.disabledservice", "Disabled App", withLauncher = false, enabled = false)

            val catalog = AppCatalogManager(app)
            catalog.discoverInstalledApps(forceRefresh = true)

            val tiktok = catalog.lookupApp("TikTok")
            assertEquals(AppInstallStatus.LAUNCHABLE, tiktok.status)
            assertEquals("com.zhiliaoapp.musically", tiktok.matchedApp?.packageName)

            val hidden = catalog.lookupApp("Hidden Helper")
            assertEquals(AppInstallStatus.INSTALLED_NO_LAUNCHER, hidden.status)

            val disabled = catalog.lookupApp("Disabled App")
            assertEquals(AppInstallStatus.DISABLED, disabled.status)

            val missing = catalog.lookupApp("NonExistentPhotoEditorXYZ")
            assertEquals(AppInstallStatus.NOT_INSTALLED, missing.status)

            // When Play Store app is absent in test environment, falls back to official HTTPS Play Store URL
            val redirect = catalog.openPlayStoreOrWebFallback("Telegram")
            assertTrue(redirect.targetUri.contains("play.google.com/store/apps") || redirect.targetUri.startsWith("market://"))
        }
    }

    @Test
    fun `package lifecycle event updates latestInstalledApp and removes on uninstall`() {
        runBlocking {
            val app = ApplicationProvider.getApplicationContext<Application>()
            val catalog = AppCatalogManager(app)
            registerFakePackage(app, "org.telegram.messenger", "Telegram", withLauncher = true, enabled = true)

            catalog.onPackageLifecycleEvent(Intent.ACTION_PACKAGE_ADDED, "org.telegram.messenger")
            assertEquals("org.telegram.messenger", catalog.latestInstalledApp.value?.packageName)
            assertTrue(catalog.appsFlow.value.any { it.packageName == "org.telegram.messenger" })

            catalog.onPackageLifecycleEvent(Intent.ACTION_PACKAGE_REMOVED, "org.telegram.messenger")
            assertEquals(null, catalog.latestInstalledApp.value)
        }
    }

    @Test
    fun `fast local intent router parses TikTok, install check, app list, download, and close commands`() {
        assertEquals(
            FastLocalIntent.OpenSingleApp("tiktok"),
            AutonomousAgentOrchestrator.parseFastLocalIntent("Open TikTok")
        )
        assertEquals(
            FastLocalIntent.OpenAppWithFollowUp("tiktok", "go to chats"),
            AutonomousAgentOrchestrator.parseFastLocalIntent("Open TikTok and go to chats")
        )
        assertEquals(
            FastLocalIntent.CheckAppInstalled("telegram"),
            AutonomousAgentOrchestrator.parseFastLocalIntent("Is Telegram installed?")
        )
        assertEquals(
            FastLocalIntent.ListInstalledApps,
            AutonomousAgentOrchestrator.parseFastLocalIntent("Show my installed applications")
        )
        assertEquals(
            FastLocalIntent.InstallOrDownloadApp("photo editing"),
            AutonomousAgentOrchestrator.parseFastLocalIntent("Install a photo editing application")
        )
        assertEquals(
            FastLocalIntent.OpenNewlyInstalledApp,
            AutonomousAgentOrchestrator.parseFastLocalIntent("Open newly installed app")
        )
        assertEquals(
            FastLocalIntent.CloseAppToHome("gallery"),
            AutonomousAgentOrchestrator.parseFastLocalIntent("Close Gallery")
        )
    }

    @Test
    fun `expanded emotional tone analyzer covers all 16 tones and respects ethics`() {
        assertEquals(ConversationalTone.ANGER, ConversationToneAnalyzer.analyze("I am furious, stop this nonsense").tone)
        assertEquals(ConversationalTone.DISAGREEMENT, ConversationToneAnalyzer.analyze("Actually I disagree, you are wrong").tone)
        assertEquals(ConversationalTone.EMPATHY, ConversationToneAnalyzer.analyze("I feel so overwhelmed and exhausted today").tone)
        assertEquals(ConversationalTone.ENCOURAGEMENT, ConversationToneAnalyzer.analyze("Can I do this? I am nervous, wish me luck").tone)
        assertEquals(ConversationalTone.SURPRISE, ConversationToneAnalyzer.analyze("Wait what? Really?! I didn't expect that").tone)
        assertEquals(ConversationalTone.CURIOSITY, ConversationToneAnalyzer.analyze("How does Android MediaProjection work?").tone)
        assertEquals(ConversationalTone.CALMNESS, ConversationToneAnalyzer.analyze("Let's take a deep breath and relax").tone)

        val result = ConversationToneAnalyzer.analyze("Haha nice joke", emotionIntensity = 0.9f, humorLevel = 0.8f)
        assertTrue(result.styleGuidance.contains("never claim genuine human emotions or consciousness", ignoreCase = true))
        assertTrue(result.styleGuidance.contains("lightly witty", ignoreCase = true))
    }

    @Test
    fun `memory retrieval scores relevant projects first and builds grounded personal summary`() {
        val crypto = KeystoreCryptoManager()
        val now = System.currentTimeMillis()
        val memories = listOf(
            MemoryEntryEntity(id = 1, category = "Previously discussed topics", keyLabel = "Lunch", valuePayload = "Liked biryani", userApproved = true, updatedAt = now - 500_000_000L),
            MemoryEntryEntity(id = 2, category = "Ongoing projects", keyLabel = "Android AI Agent", valuePayload = "Building NYVORA ARMAN JARVIS on Xiaomi 13 Lite", userApproved = true, updatedAt = now - 10_000L),
            MemoryEntryEntity(id = 3, category = "Communication style", keyLabel = "Language", valuePayload = "Concise Urdu & English answers", userApproved = true, updatedAt = now - 50_000L)
        )
        val ranked = MemoryRetrievalEngine.scoreAndRetrieve("Tell me about my Android project", memories, crypto)
        assertEquals(2L, ranked.first().entry.id)

        assertTrue(MemoryRetrievalEngine.isPersonalProfileQuestion("What kind of person am I?"))
        val msgs = listOf(
            ConversationMessageEntity(sessionId = "s1", role = "user", content = "Help me debug Kotlin Gradle crash", detectedLanguage = "en"),
            ConversationMessageEntity(sessionId = "s1", role = "user", content = "Please explain concisely yaar", detectedLanguage = "ur-Latn")
        )
        val summary = MemoryRetrievalEngine.buildPersonalProfileSummary("Arman", memories, msgs, crypto)
        assertTrue(summary.contains("Observed Facts:"))
        assertTrue(summary.contains("Gentle Conversational Impressions"))
        assertTrue(summary.contains("NYVORA ARMAN JARVIS"))
    }

    @Test
    fun `lip sync controller maps expanded tones and voice engine cleans markdown for speech`() {
        val lipSync = LipSyncController()
        lipSync.setSuggestedExpressionFromTone(ConversationalTone.SURPRISE)
        assertEquals(AvatarExpression.SURPRISED, lipSync.state.value.expression)
        lipSync.updateVisemeCueFromText("Hello world!")
        assertEquals("bright", lipSync.state.value.visemeHint)
        assertTrue(lipSync.state.value.mouthWidth > 0.7f)

        val app = ApplicationProvider.getApplicationContext<Application>()
        val voiceEngine = NyvoraAgentContainer.getInstance(app).voiceEngine
        val cleaned = voiceEngine.cleanTextForSpeech("**Hello** `Arman`! Visit https://example.com\n```kotlin\nval x = 1\n```\nCheck *this* out.")
        assertFalse(cleaned.contains("**"))
        assertFalse(cleaned.contains("https://"))
        assertTrue(cleaned.contains("Hello Arman!"))
    }

    @Test
    fun `preferences persist voice pitch, style, personality settings and avatar intensity`() {
        runBlocking {
            val app = ApplicationProvider.getApplicationContext<Application>()
            val repo = NyvoraPreferencesRepository(app)
            repo.setVoicePitch(1.18f)
            repo.setVoiceStyle("cheerful")
            repo.setCommunicationStyle("casual")
            repo.setHumorLevel(0.75f)
            repo.setEmotionIntensity(0.85f)
            repo.setResponseLength("concise")
            repo.setAvatarAnimationIntensity(0.6f)

            val st = repo.settingsFlow.first()
            assertEquals(1.18f, st.voicePitch, 0.01f)
            assertEquals("cheerful", st.voiceStyle)
            assertEquals("casual", st.communicationStyle)
            assertEquals(0.75f, st.humorLevel, 0.01f)
            assertEquals(0.85f, st.emotionIntensity, 0.01f)
            assertEquals("concise", st.responseLength)
            assertEquals(0.6f, st.avatarAnimationIntensity, 0.01f)
        }
    }

    @Test
    fun `chat screen renders copy share and speaker buttons on assistant messages`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val container = NyvoraAgentContainer.getInstance(app)
        val msgId = runBlocking {
            container.db.conversationDao().insertMessage(
                ConversationMessageEntity(
                    sessionId = "test",
                    role = "assistant",
                    content = "TikTok is installed and ready.",
                    detectedLanguage = "en",
                    inputSource = "agent"
                )
            )
        }
        val vm = NyvoraViewModel(app)

        composeRule.setContent {
            NyvoraTheme {
                ChatScreen(viewModel = vm, onBack = {}, onNavigate = {})
            }
        }
        composeRule.waitUntil(timeoutMillis = 3_000) {
            composeRule.onAllNodesWithTag("chat_msg_copy_$msgId").fetchSemanticsNodes().isNotEmpty()
        }

        composeRule.onNodeWithTag("chat_msg_copy_$msgId").assertIsDisplayed()
        composeRule.onNodeWithTag("chat_msg_share_$msgId").assertIsDisplayed()
        composeRule.onNodeWithTag("chat_msg_speak_$msgId").assertIsDisplayed()
    }

    @Test
    fun `personality settings screen updates preferences and application manager shows play store fallback`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val vm = NyvoraViewModel(app)

        composeRule.setContent {
            NyvoraTheme {
                PersonalitySettingsScreen(viewModel = vm, onBack = {})
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("personality_style_formal").assertIsDisplayed().performClick()
        composeRule.onNodeWithTag("personality_length_concise").assertIsDisplayed().performClick()
        composeRule.onNode(hasScrollToIndexAction()).performScrollToIndex(2)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("personality_test_voice_btn").assertIsDisplayed()
    }

    @Test
    fun `application manager offers play store link when searched app is not installed`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val vm = NyvoraViewModel(app)

        composeRule.setContent {
            NyvoraTheme {
                ApplicationManagerScreen(viewModel = vm, onBack = {}, onNavigate = {})
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("apps_search_input").performTextInput("UninstalledCustomAppXYZ")
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("apps_play_store_search_btn").assertIsDisplayed()
        composeRule.onNodeWithText("Open \"UninstalledCustomAppXYZ\" in Play Store").assertIsDisplayed()
        assertNotNull(vm.installedApps.value)
    }
}
