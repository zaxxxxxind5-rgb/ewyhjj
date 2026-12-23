package com.example

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.test.core.app.ApplicationProvider
import com.example.android.accessibility.AccessibilityBridge
import com.example.features.home.ChatScreen
import com.example.features.home.LiveVoiceScreen
import com.example.features.main.NyvoraViewModel
import com.example.features.settings.AdvancedSettingsScreen
import com.example.features.settings.PermissionsScreen
import com.example.features.settings.VoiceSettingsScreen
import com.example.features.tools.MemoryAndHistoryScreen
import com.example.features.tools.ScreenObservationScreen
import com.example.ui.theme.NyvoraTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class NyvoraRobolectricUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun `voice settings displays female-only voices with Sulafat default`() {
        val app = ApplicationProvider.getApplicationContext<android.app.Application>()
        val vm = NyvoraViewModel(app)

        composeRule.setContent {
            NyvoraTheme {
                VoiceSettingsScreen(viewModel = vm, onBack = {})
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("voice_option_Sulafat").assertIsDisplayed()
        composeRule.onNodeWithText("Female Voice Settings").assertIsDisplayed()
        composeRule.onNodeWithTag("voice_option_Fenrir").assertDoesNotExist()
    }

    @Test
    fun `permissions screen shows real status pills and clickable controls`() {
        val app = ApplicationProvider.getApplicationContext<android.app.Application>()
        val vm = NyvoraViewModel(app)
        var requested = false

        composeRule.setContent {
            NyvoraTheme {
                PermissionsScreen(
                    viewModel = vm,
                    onBack = {},
                    onRequestRuntimePermission = { requested = true },
                    onRequestScreenShare = {}
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Microphone").assertIsDisplayed()
        composeRule.onNodeWithTag("perm_grant_microphone").performClick()
        assert(requested)
    }

    @Test
    fun `screen observation monitor shows truthful accessibility state and settings button`() {
        val app = ApplicationProvider.getApplicationContext<android.app.Application>()
        AccessibilityBridge.detach("UI test reset")
        val vm = NyvoraViewModel(app)
        var openedSettings = false

        composeRule.setContent {
            NyvoraTheme {
                ScreenObservationScreen(
                    viewModel = vm,
                    onBack = {},
                    onRequestScreenShare = {},
                    onOpenAccessibilitySettings = { openedSettings = true }
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("A. Accessibility Status Monitor").assertIsDisplayed()
        composeRule.onNodeWithText("Accessibility Permission Required").assertIsDisplayed()
        composeRule.onNodeWithTag("screen_enable_accessibility_btn").performClick()
        assert(openedSettings)
    }

    @Test
    fun `live voice screen shows mic status indicator, continuous voice and mute control`() {
        val app = ApplicationProvider.getApplicationContext<android.app.Application>()
        val vm = NyvoraViewModel(app)

        composeRule.setContent {
            NyvoraTheme {
                LiveVoiceScreen(
                    viewModel = vm,
                    onBack = {},
                    onNavigate = {},
                    onRequestMicPermission = {}
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Mic: Standby").assertIsDisplayed()
        composeRule.onNode(hasScrollToIndexAction()).performScrollToIndex(4)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("live_voice_primary_btn").assertIsDisplayed()
        composeRule.onNodeWithTag("live_voice_fallback_btn").assertIsDisplayed()
        composeRule.onNodeWithText("Continuous Voice").assertIsDisplayed()

        composeRule.onNode(hasScrollToIndexAction()).performScrollToIndex(5)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("live_voice_mute_btn").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Unmute Mic").assertIsDisplayed()
        vm.voiceEngine.stopAllVoice()
    }

    @Test
    fun `chat screen displays attach image button, message input, and send button`() {
        val app = ApplicationProvider.getApplicationContext<android.app.Application>()
        val vm = NyvoraViewModel(app)

        composeRule.setContent {
            NyvoraTheme {
                ChatScreen(viewModel = vm, onBack = {}, onNavigate = {})
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("chat_attach_image_btn").assertIsDisplayed()
        composeRule.onNodeWithTag("chat_message_input").assertIsDisplayed()
        composeRule.onNodeWithTag("chat_send_button").assertIsDisplayed()
    }

    @Test
    fun `memory screen exposes structured categories and blocks secret storage`() {
        val app = ApplicationProvider.getApplicationContext<android.app.Application>()
        val vm = NyvoraViewModel(app)

        composeRule.setContent {
            NyvoraTheme {
                MemoryAndHistoryScreen(viewModel = vm, onBack = {}, onNavigate = {})
            }
        }
        composeRule.waitForIdle()

        composeRule.onAllNodes(hasScrollToIndexAction())[0].performScrollToIndex(1)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("memory_cat_user_preferences").assertIsDisplayed()
        composeRule.onNodeWithTag("memory_save_btn").assertIsDisplayed()

        // Programmatic secret guard check reflected in UI
        val saved = vm.saveMemory("User preferences", "Bank Password", "123456", isSensitive = true)
        assert(!saved)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("memory_feedback_error").assertExists()
    }

    @Test
    fun `advanced settings screen renders AI speed modes, model choice, debug toggle, and telemetry`() {
        val app = ApplicationProvider.getApplicationContext<android.app.Application>()
        val vm = NyvoraViewModel(app)

        composeRule.setContent {
            NyvoraTheme {
                AdvancedSettingsScreen(viewModel = vm, onBack = {})
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("AI Response Speed Mode").assertIsDisplayed()
        composeRule.onNodeWithTag("adv_speed_fast").assertIsDisplayed()
        composeRule.onNodeWithTag("adv_model_gemini-3.5-flash-lite").assertIsDisplayed()

        composeRule.onNode(hasScrollToIndexAction()).performScrollToIndex(3)
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Live Service, Battery & Sensor Telemetry").assertIsDisplayed()
    }
}
