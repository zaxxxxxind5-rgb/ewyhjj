package com.example

import android.app.Application
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ApplicationProvider
import com.example.domain.orchestration.AgentToolRegistry
import com.example.domain.orchestration.SpecialistAgentRegistry
import com.example.domain.orchestration.SpecialistCapabilityTier
import com.example.domain.orchestration.UniversalModelRouter
import com.example.features.agents.LiveAgentWorkspaceScreen
import com.example.features.main.NyvoraViewModel
import com.example.features.tools.MediaStudioScreen
import com.example.ui.theme.NyvoraTheme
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
class NyvoraEcosystemIntegrationTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val app: Application
        get() = ApplicationProvider.getApplicationContext()

    @Test
    fun toolRegistry_all17ToolsHaveCompleteContracts() {
        val tools = AgentToolRegistry.allTools
        assertEquals(17, tools.size)
        for (tool in tools) {
            assertTrue("Blank id", tool.id.isNotBlank())
            assertTrue("Blank displayName for ${tool.id}", tool.displayName.isNotBlank())
            assertTrue("Blank description for ${tool.id}", tool.description.isNotBlank())
            assertTrue("Blank inputFormat for ${tool.id}", tool.inputFormat.isNotBlank())
            assertTrue("Blank outputFormat for ${tool.id}", tool.outputFormat.isNotBlank())
            assertTrue("Blank executionHandler for ${tool.id}", tool.executionHandler.isNotBlank())
            assertTrue("Blank errorBehavior for ${tool.id}", tool.errorBehavior.isNotBlank())
        }
    }

    @Test
    fun toolRegistry_mediaCapabilitiesReportAccurately() {
        val imageTool = AgentToolRegistry.find(AgentToolRegistry.TOOL_IMAGE_GENERATION)
        assertNotNull(imageTool)
        assertEquals(SpecialistCapabilityTier.AVAILABLE, imageTool!!.capabilityTier)
        assertTrue(imageTool.description.contains("gemini-nano-banana-2.1"))
        assertTrue(imageTool.executionHandler.contains("MediaStudioEngine"))
        assertFalse(imageTool.description.contains("Imagen", ignoreCase = true))

        val videoTool = AgentToolRegistry.find(AgentToolRegistry.TOOL_VIDEO_GENERATION)
        assertNotNull(videoTool)
        assertEquals(SpecialistCapabilityTier.UNAVAILABLE_ON_DEVICE, videoTool!!.capabilityTier)
        assertTrue(videoTool.executionHandler.contains("Unconnected", ignoreCase = true))

        val mediaTool = AgentToolRegistry.find(AgentToolRegistry.TOOL_MEDIA_PROCESSING)
        assertNotNull(mediaTool)
        assertEquals(SpecialistCapabilityTier.AVAILABLE, mediaTool!!.capabilityTier)
        assertTrue(mediaTool.description.contains("audio", ignoreCase = true))
        assertTrue(mediaTool.description.contains("image", ignoreCase = true))
        assertTrue(mediaTool.description.contains("video", ignoreCase = true))
    }

    @Test
    fun securitySpecialist_enforcesDefensiveScopeAndTools() {
        val registry = SpecialistAgentRegistry()
        assertEquals(22, registry.coreSpecialists.size)
        val security = registry.findById("security")
        assertNotNull(security)
        assertTrue(security!!.toolIds.contains(AgentToolRegistry.TOOL_SECURITY_AUDIT))
        assertTrue(security.toolIds.contains(AgentToolRegistry.TOOL_CODE_ANALYSIS))
        assertTrue(security.instructions.contains("Defensive", ignoreCase = true))
        assertTrue(security.instructions.contains("Never provide malware", ignoreCase = true))
        assertTrue(security.role.contains("threat modeling", ignoreCase = true))
    }

    @Test
    fun modelRouter_healthSnapshotTracksCooldownAndRecovery() {
        var nowMs = 1_000_000L
        val router = UniversalModelRouter(clockMs = { nowMs })

        assertTrue(router.healthSnapshot().isEmpty())

        router.recordFailure("openai", "HTTP 429 rate limit", isRateLimit = true)
        val duringCooldown = router.healthSnapshot()
        assertEquals(1, duringCooldown.size)
        assertEquals("openai", duringCooldown.first().providerId)
        assertEquals(1, duringCooldown.first().consecutiveFailures)
        assertTrue(duringCooldown.first().inCooldown)
        assertTrue(duringCooldown.first().lastError.contains("429"))

        nowMs += 65_000L
        val afterCooldown = router.healthSnapshot()
        assertFalse(afterCooldown.first().inCooldown)

        router.recordSuccess("openai")
        assertTrue(router.healthSnapshot().isEmpty())
    }

    @Test
    fun liveAgentWorkspace_toolsTabDisplaysRegisteredToolContracts() {
        val viewModel = NyvoraViewModel(app)
        composeRule.setContent {
            NyvoraTheme(themeMode = "dark") {
                LiveAgentWorkspaceScreen(viewModel = viewModel, onBack = {})
            }
        }
        composeRule.waitForIdle()
        composeRule.onNode(hasScrollToIndexAction())
            .performScrollToNode(hasTestTag("workspace_tab_5"))
        composeRule.onNodeWithTag("workspace_tab_5").performClick()
        composeRule.waitForIdle()

        composeRule.onNode(hasScrollToIndexAction())
            .performScrollToNode(androidx.compose.ui.test.hasText("Registered Tool Contracts (17)"))
        composeRule.onNodeWithText("Registered Tool Contracts (17)").assertIsDisplayed()
        composeRule.onNode(hasScrollToIndexAction())
            .performScrollToNode(hasTestTag("workspace_tool_card_${AgentToolRegistry.TOOL_IMAGE_GENERATION}"))
        composeRule.onNodeWithTag("workspace_tool_card_${AgentToolRegistry.TOOL_IMAGE_GENERATION}").assertIsDisplayed()
        composeRule.onNodeWithText("Image Generation & Editing").assertIsDisplayed()

        composeRule.onNode(hasScrollToIndexAction())
            .performScrollToNode(hasTestTag("workspace_tool_card_${AgentToolRegistry.TOOL_SECURITY_AUDIT}"))
        composeRule.onNodeWithTag("workspace_tool_card_${AgentToolRegistry.TOOL_SECURITY_AUDIT}").assertIsDisplayed()
        composeRule.onNodeWithText("Defensive Security Audit").assertIsDisplayed()
    }

    @Test
    fun mediaStudio_videoTabShowsAudioAnalysisCard() {
        val viewModel = NyvoraViewModel(app)
        composeRule.setContent {
            NyvoraTheme(themeMode = "dark") {
                MediaStudioScreen(viewModel = viewModel, onBack = {})
            }
        }
        composeRule.onNodeWithTag("media_tab_video").performClick()
        composeRule.waitForIdle()
        composeRule.onNode(hasScrollToIndexAction())
            .performScrollToNode(hasTestTag("media_audio_analysis_card"))
        composeRule.onNodeWithTag("media_audio_analysis_card").assertIsDisplayed()
        composeRule.onNodeWithTag("media_pick_audio_btn").assertIsDisplayed()
    }
}
