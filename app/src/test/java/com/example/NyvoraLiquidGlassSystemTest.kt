package com.example

import androidx.compose.foundation.layout.Column
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.TaskAlt
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.example.features.home.SplashScreen
import com.example.ui.components.GlassMaterial
import com.example.ui.components.LiquidGlassButton
import com.example.ui.components.LiquidGlassDock
import com.example.ui.components.LiquidGlassNavItem
import com.example.ui.components.LiquidGlassSurface
import com.example.ui.components.LiquidGlassTonalButton
import com.example.ui.components.NyvoraAvatarBackgroundShell
import com.example.ui.components.NyvoraCard
import com.example.ui.components.NyvoraScreenTopBar
import com.example.ui.components.PillTone
import com.example.ui.components.StatusPill
import com.example.ui.components.nyvoraGlassDialogContainerColor
import com.example.ui.navigation.NyvoraRoutes
import com.example.ui.theme.DarkLiquidGlassPalette
import com.example.ui.theme.LightLiquidGlassPalette
import com.example.ui.theme.LocalNyvoraDarkTheme
import com.example.ui.theme.LocalNyvoraGlassPalette
import com.example.ui.theme.NyvoraTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class NyvoraLiquidGlassSystemTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun palettes_exposeDistinctHighContrastDarkAndLightTokens() {
        assertTrue(DarkLiquidGlassPalette.isDark)
        assertFalse(LightLiquidGlassPalette.isDark)
        assertNotEquals(DarkLiquidGlassPalette.textPrimary, LightLiquidGlassPalette.textPrimary)
        assertNotEquals(DarkLiquidGlassPalette.surfaceCard, LightLiquidGlassPalette.surfaceCard)
        assertNotEquals(DarkLiquidGlassPalette.surfaceDialog, LightLiquidGlassPalette.surfaceDialog)
        assertNotEquals(DarkLiquidGlassPalette.surfaceNav, LightLiquidGlassPalette.surfaceNav)
        // Dialog surfaces must stay readable (high alpha) while keeping subtle translucency
        assertTrue(DarkLiquidGlassPalette.surfaceDialog.alpha in 0.72f..0.95f)
        assertTrue(LightLiquidGlassPalette.surfaceDialog.alpha in 0.85f..0.98f)
        // Card glass stays genuinely translucent so background character shines through
        assertTrue(DarkLiquidGlassPalette.surfaceCard.alpha < 0.65f)
    }

    @Test
    fun theme_switchesGlassPaletteAndDialogContainerColor() {
        var darkDialogBg = androidx.compose.ui.graphics.Color.Transparent
        var lightDialogBg = androidx.compose.ui.graphics.Color.Transparent
        var mode by mutableStateOf("dark")

        composeRule.setContent {
            NyvoraTheme(themeMode = mode) {
                val bg = nyvoraGlassDialogContainerColor()
                if (LocalNyvoraDarkTheme.current) darkDialogBg = bg else lightDialogBg = bg
                assertEquals(LocalNyvoraDarkTheme.current, LocalNyvoraGlassPalette.current.isDark)
            }
        }
        composeRule.waitForIdle()
        mode = "light"
        composeRule.waitForIdle()

        assertEquals(DarkLiquidGlassPalette.surfaceDialog, darkDialogBg)
        assertEquals(LightLiquidGlassPalette.surfaceDialog, lightDialogBg)
    }

    @Test
    fun avatarBackgroundShell_rendersSharpCharacterBackdropWithoutBlur() {
        composeRule.setContent {
            NyvoraTheme(themeMode = "dark") {
                NyvoraAvatarBackgroundShell(forceRenderBackdrop = true) {
                    Text("Foreground")
                }
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("fullscreen_ai_character_background").assertIsDisplayed()
        composeRule.onNodeWithText("Foreground").assertIsDisplayed()
    }

    @Test
    fun liquidGlassDock_rendersAllTabsAndUpdatesSelection() {
        var current by mutableStateOf(NyvoraRoutes.HOME)
        val items = listOf(
            LiquidGlassNavItem(NyvoraRoutes.HOME, "Home", Icons.Default.Home),
            LiquidGlassNavItem(NyvoraRoutes.LIVE_VOICE, "Voice", Icons.Default.Mic),
            LiquidGlassNavItem(NyvoraRoutes.CHAT, "Chat", Icons.AutoMirrored.Filled.Chat),
            LiquidGlassNavItem(NyvoraRoutes.TASK_PROGRESS, "Tasks", Icons.Default.TaskAlt),
            LiquidGlassNavItem(NyvoraRoutes.SETTINGS_HUB, "More", Icons.Default.MoreHoriz)
        )
        composeRule.setContent {
            NyvoraTheme(themeMode = "dark") {
                LiquidGlassDock(
                    items = items,
                    currentRoute = current,
                    onSelect = { current = it }
                )
            }
        }
        composeRule.onNodeWithTag("liquid_glass_dock").assertIsDisplayed()
        composeRule.onNodeWithTag("bottom_nav_${NyvoraRoutes.HOME}").assertIsSelected()
        composeRule.onNodeWithTag("bottom_nav_${NyvoraRoutes.CHAT}").performClick()
        composeRule.waitForIdle()
        assertEquals(NyvoraRoutes.CHAT, current)
        composeRule.onNodeWithTag("bottom_nav_${NyvoraRoutes.CHAT}").assertIsSelected()
    }

    @Test
    fun glassComponents_renderCleanlyInLightGlassMode() {
        composeRule.setContent {
            NyvoraTheme(themeMode = "light") {
                Column {
                    NyvoraScreenTopBar(title = "Appearance", subtitle = "Light Liquid Glass", onBack = {})
                    NyvoraCard {
                        Text("Crystal Clear Typography ABC 123 اردو")
                        StatusPill(label = "Connected", tone = PillTone.SUCCESS)
                    }
                    LiquidGlassSurface(material = GlassMaterial.FLOATING) {
                        Text("Floating Tier")
                    }
                    LiquidGlassButton(onClick = {}) { Text("Apply Glass") }
                    LiquidGlassTonalButton(onClick = {}) { Text("Cancel") }
                }
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Appearance").assertIsDisplayed()
        composeRule.onNodeWithText("Crystal Clear Typography ABC 123 اردو").assertIsDisplayed()
        composeRule.onNodeWithText("Connected").assertIsDisplayed()
        composeRule.onNodeWithText("Floating Tier").assertIsDisplayed()
        composeRule.onNodeWithText("Apply Glass").assertIsDisplayed()
        composeRule.onNodeWithText("Cancel").assertIsDisplayed()
    }

    @Test
    fun splashScreen_usesTransparentLiquidGlassOverAvatar() {
        composeRule.setContent {
            NyvoraTheme(themeMode = "dark") {
                NyvoraAvatarBackgroundShell(forceRenderBackdrop = true) {
                    SplashScreen(onboardingCompleted = true, onContinue = {})
                }
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("fullscreen_ai_character_background").assertIsDisplayed()
        composeRule.onNodeWithTag("liquid_glass_splash").assertIsDisplayed()
        composeRule.onNodeWithText("NYVORA").assertIsDisplayed()
    }
}
