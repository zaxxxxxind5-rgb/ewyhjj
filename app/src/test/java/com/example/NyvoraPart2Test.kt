package com.example

import android.app.Application
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.example.android.device.DeviceControlManager
import com.example.core.media.MediaStudioEngine
import com.example.core.media.VideoMetadataReport
import com.example.data.preferences.NyvoraPreferencesRepository
import com.example.domain.agent.AutonomousAgentOrchestrator
import com.example.domain.agent.FastLocalIntent
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import com.example.domain.agents.BuiltInAgents
import com.example.domain.orchestration.SpecialistAgentRegistry
import com.example.features.main.NyvoraViewModel
import com.example.features.settings.PermissionsScreen
import com.example.features.settings.SettingsHubScreen
import com.example.features.tools.CodingTaskMode
import com.example.features.tools.MediaStudioScreen
import com.example.ui.navigation.NyvoraRoutes
import com.example.ui.theme.LocalNyvoraDarkTheme
import com.example.ui.theme.NyvoraTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class NyvoraPart2Test {

    @get:Rule
    val composeRule = createComposeRule()

    private val app: Application
        get() = ApplicationProvider.getApplicationContext()

    @Test
    fun themeMode_persistsInDataStore_andDefaultsCleanly() = runBlocking {
        val repo = NyvoraPreferencesRepository(app)
        repo.setThemeMode("light")
        assertEquals("light", repo.settingsFlow.first().themeMode)

        repo.setThemeMode("system")
        assertEquals("system", repo.settingsFlow.first().themeMode)

        repo.setThemeMode("dark")
        assertEquals("dark", repo.settingsFlow.first().themeMode)
    }

    @Test
    fun closeChrome_parsesSafely_andDoesNotMinimizeNyvora() {
        val parsedChrome = AutonomousAgentOrchestrator.parseFastLocalIntent("close chrome")
        assertTrue(parsedChrome is FastLocalIntent.CloseAppToHome)
        assertEquals("chrome", (parsedChrome as FastLocalIntent.CloseAppToHome).appQuery.lowercase())

        val parsedHome = AutonomousAgentOrchestrator.parseFastLocalIntent("go home")
        assertTrue(parsedHome is FastLocalIntent.CloseAppToHome)
        assertEquals("current app", (parsedHome as FastLocalIntent.CloseAppToHome).appQuery.lowercase())

        val deviceControl = DeviceControlManager(app)
        val result = deviceControl.executeAction("close_app_guidance", "chrome")
        assertTrue(result.success)
        assertTrue(
            "Expected honest Android restriction message mentioning NYVORA staying open",
            result.message.contains("NYVORA", ignoreCase = true) &&
                result.message.contains("chrome", ignoreCase = true)
        )
    }

    @Test
    fun mediaStudio_validationAndVideoMetadataFormatting_workAccurately() {
        assertNotNull(MediaStudioEngine.validateImagePrompt(""))
        assertNotNull(MediaStudioEngine.validateImagePrompt("hi"))
        assertNull(MediaStudioEngine.validateImagePrompt("A crystal glass lotus in studio lighting"))

        val report = VideoMetadataReport(
            displayName = "demo.mp4",
            sizeBytes = 5L * 1024L * 1024L,
            durationMs = 125_000L,
            width = 1920,
            height = 1080,
            mimeType = "video/mp4",
            bitrateBps = 2_000_000L,
            eligibleForInlineAi = true
        )
        assertEquals("2:05", report.durationFormatted)
        assertEquals(5.0, report.sizeMb, 0.01)
        assertTrue(report.eligibleForInlineAi)
    }

    @Test
    fun codingWorkspaceModes_reuseValidPart1BuiltInAgents() {
        assertEquals(9, BuiltInAgents.all.size)
        val specialistIds = SpecialistAgentRegistry().coreSpecialists.map { it.id }.toSet()
        for (mode in CodingTaskMode.entries) {
            assertTrue(
                "CodingTaskMode.${mode.name} maps to unknown specialistId=${mode.agentId}",
                mode.agentId in specialistIds
            )
            assertTrue(mode.promptPrefix.isNotBlank())
        }
    }

    @Test
    fun nyvoraTheme_switchesLightAndDarkCompositionLocal() {
        var resolvedDark = true
        composeRule.setContent {
            NyvoraTheme(themeMode = "light") {
                resolvedDark = LocalNyvoraDarkTheme.current
            }
        }
        composeRule.waitForIdle()
        assertFalse("Light mode must resolve LocalNyvoraDarkTheme to false", resolvedDark)
    }

    @Test
    fun settingsHub_displaysThemeSwitcherAndPart2Entries() {
        var selectedTheme = "dark"
        val navigated = mutableListOf<String>()

        composeRule.setContent {
            NyvoraTheme(themeMode = selectedTheme) {
                SettingsHubScreen(
                    onNavigate = { navigated += it },
                    themeMode = selectedTheme,
                    onThemeModeChange = { selectedTheme = it }
                )
            }
        }
        composeRule.onNodeWithTag("theme_mode_selector_card").assertIsDisplayed()
        composeRule.onNodeWithTag("theme_mode_btn_light").performClick()
        assertEquals("light", selectedTheme)

        composeRule.onNode(hasScrollToIndexAction())
            .performScrollToNode(hasTestTag("hub_item_${NyvoraRoutes.MEDIA_STUDIO}"))
        composeRule.onNodeWithTag("hub_item_${NyvoraRoutes.MEDIA_STUDIO}").performClick()
        composeRule.onNode(hasScrollToIndexAction())
            .performScrollToNode(hasTestTag("hub_item_${NyvoraRoutes.CODING_WORKSPACE}"))
        composeRule.onNodeWithTag("hub_item_${NyvoraRoutes.CODING_WORKSPACE}").performClick()
        composeRule.onNode(hasScrollToIndexAction())
            .performScrollToNode(hasTestTag("hub_item_${NyvoraRoutes.AGENT_WORKSPACE}"))
        composeRule.onNodeWithTag("hub_item_${NyvoraRoutes.AGENT_WORKSPACE}").performClick()
        assertEquals(
            listOf(
                NyvoraRoutes.MEDIA_STUDIO,
                NyvoraRoutes.CODING_WORKSPACE,
                NyvoraRoutes.AGENT_WORKSPACE
            ),
            navigated
        )
    }

    @Test
    fun mediaStudio_videoTabShowsHonestCapabilityNotice() {
        val viewModel = NyvoraViewModel(app)
        composeRule.setContent {
            NyvoraTheme(themeMode = "dark") {
                MediaStudioScreen(viewModel = viewModel, onBack = {})
            }
        }
        composeRule.onNodeWithTag("media_tab_video").performClick()
        composeRule.waitForIdle()
        composeRule.onNode(hasScrollToIndexAction())
            .performScrollToNode(hasTestTag("video_generation_capability_card"))
        composeRule.onNodeWithTag("video_generation_capability_card").assertIsDisplayed()
    }

    @Test
    fun permissionsScreen_exposesDefaultAssistantSetupCard() {
        val viewModel = NyvoraViewModel(app)
        composeRule.setContent {
            NyvoraTheme(themeMode = "dark") {
                PermissionsScreen(
                    viewModel = viewModel,
                    onBack = {},
                    onRequestRuntimePermission = {},
                    onRequestScreenShare = {}
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNode(hasScrollToIndexAction())
            .performScrollToNode(hasTestTag("default_assistant_setup_card"))
        composeRule.onNodeWithTag("default_assistant_setup_card").assertIsDisplayed()
        composeRule.onNodeWithTag("open_default_assistant_settings_btn").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Default Digital Assistant", substring = true).assertIsDisplayed()
    }
}
