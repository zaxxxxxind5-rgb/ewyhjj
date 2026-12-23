package com.example

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.filled.Apartment
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.TaskAlt
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ApplicationProvider
import com.example.domain.orchestration.SpecialistAgentSpec
import com.example.domain.orchestration.TaskComplexity
import com.example.domain.orchestration.TaskNode
import com.example.domain.orchestration.TaskNodeStatus
import com.example.domain.orchestration.WorkspaceRunSnapshot
import com.example.features.main.NyvoraViewModel
import com.example.features.office.LiveAgentOfficePreviewCard
import com.example.features.office.OfficeAgentState
import com.example.features.office.buildLiveOfficeSnapshots
import com.example.features.office.buildUrduOfficeStatus
import com.example.features.settings.SettingsHubScreen
import com.example.features.tools.ModesScreen
import com.example.ui.components.LiquidGlassDock
import com.example.ui.components.LiquidGlassNavItem
import com.example.ui.navigation.NyvoraRoutes
import com.example.ui.theme.NyvoraTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h915dp-xhdpi")
class NyvoraOfficeAndSevenNavTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun sampleSpec(id: String, name: String, category: String) = SpecialistAgentSpec(
        id = id,
        name = name,
        category = category,
        role = "$name specialist",
        description = "Handles $category tasks",
        responsibilities = listOf("Execute $category tasks"),
        toolIds = emptyList(),
        inputsDescription = "Prompt",
        outputsDescription = "Result",
        instructions = "Be accurate"
    )

    @Test
    fun bottomNavRoutes_hasExactSevenSectionsInOrder() {
        assertEquals(
            listOf(
                NyvoraRoutes.HOME,
                NyvoraRoutes.LIVE_VOICE,
                NyvoraRoutes.AGENTS,
                NyvoraRoutes.MODES,
                NyvoraRoutes.CHAT,
                NyvoraRoutes.TASK_PROGRESS,
                NyvoraRoutes.SETTINGS_HUB
            ),
            NyvoraRoutes.bottomNavRoutes.toList()
        )
    }

    @Test
    fun urduOfficeStatus_mapsAllRealStatesAndRoles() {
        assertTrue(buildUrduOfficeStatus("research_agent", "Research", OfficeAgentState.WORKING, "Android 15").contains("تحقیق کر رہا ہے"))
        assertTrue(buildUrduOfficeStatus("coding_tech", "Engineering", OfficeAgentState.WORKING, "Fix Nav").contains("کوڈ لکھ رہا ہے"))
        assertTrue(buildUrduOfficeStatus("data_analysis", "Analysis", OfficeAgentState.WORKING).contains("معلومات کا تجزیہ کر رہا ہے"))
        assertTrue(buildUrduOfficeStatus("qa_verifier", "Quality", OfficeAgentState.WORKING).contains("نتائج کی جانچ کر رہا ہے"))
        assertEquals("کام کا انتظار کر رہا ہے", buildUrduOfficeStatus("research", "Research", OfficeAgentState.WAITING))
        assertEquals("اجازت یا اے پی آئی درکار ہے", buildUrduOfficeStatus("android", "Device", OfficeAgentState.BLOCKED))
        assertEquals("اپنا کام مکمل کر چکا ہے", buildUrduOfficeStatus("memory", "Memory", OfficeAgentState.COMPLETED))
        assertEquals("کام مکمل نہ ہو سکا", buildUrduOfficeStatus("coding", "Engineering", OfficeAgentState.FAILED))
        assertEquals("کام منسوخ کر دیا گیا", buildUrduOfficeStatus("voice", "Voice", OfficeAgentState.CANCELLED))
        assertEquals("اپنی میز پر بیٹھا ہے", buildUrduOfficeStatus("personal", "General", OfficeAgentState.IDLE))
    }

    @Test
    fun buildLiveOfficeSnapshots_reflectsRealRunWithoutFakeActivity() {
        val research = sampleSpec("research", "Research Agent", "Research")
        val coding = sampleSpec("coding_tech", "Coding Agent", "Engineering")
        val memory = sampleSpec("memory", "Memory Agent", "Memory")

        val activeRun = WorkspaceRunSnapshot(
            planId = "plan_live_1",
            objective = "Analyze Compose performance",
            complexity = TaskComplexity.STANDARD,
            expectedDeliverable = "Report",
            rationale = "Test run",
            usedDirectPath = false,
            overallStatus = TaskNodeStatus.RUNNING,
            nodes = listOf(
                TaskNode(
                    nodeId = "n1",
                    planId = "plan_live_1",
                    title = "Gather benchmarks",
                    objective = "Benchmarks",
                    agentId = "research",
                    agentName = "Research Agent",
                    selectionReason = "Research",
                    status = TaskNodeStatus.RUNNING
                ),
                TaskNode(
                    nodeId = "n2",
                    planId = "plan_live_1",
                    title = "Patch recomposition",
                    objective = "Patch",
                    agentId = "coding_tech",
                    agentName = "Coding Agent",
                    selectionReason = "Code",
                    status = TaskNodeStatus.COMPLETED
                )
            ),
            messages = emptyList(),
            decisions = emptyList(),
            conflicts = emptyList()
        )

        val snapshots = buildLiveOfficeSnapshots(
            specialists = listOf(research, coding, memory),
            activeRun = activeRun,
            runHistory = emptyList(),
            agentStatuses = emptyMap(),
            agentTasks = emptyList()
        )

        val researchSnap = snapshots.first { it.spec.id == "research" }
        val codingSnap = snapshots.first { it.spec.id == "coding_tech" }
        val memorySnap = snapshots.first { it.spec.id == "memory" }

        assertEquals(OfficeAgentState.WORKING, researchSnap.state)
        assertTrue(researchSnap.urduStatus.contains("تحقیق کر رہا ہے"))
        assertEquals(OfficeAgentState.COMPLETED, codingSnap.state)
        assertEquals(1, codingSnap.completedCount)
        assertEquals(OfficeAgentState.IDLE, memorySnap.state)
        assertEquals("اپنی میز پر بیٹھا ہے", memorySnap.urduStatus)
        assertEquals(0, memorySnap.totalRuns)
    }

    @Test
    fun liquidGlassDock_rendersAllSevenTabsAndSwitchesSelection() {
        val items = listOf(
            LiquidGlassNavItem(NyvoraRoutes.HOME, "Home", Icons.Default.Home),
            LiquidGlassNavItem(NyvoraRoutes.LIVE_VOICE, "Live", Icons.Default.Mic),
            LiquidGlassNavItem(NyvoraRoutes.AGENTS, "Agents", Icons.Default.Apartment),
            LiquidGlassNavItem(NyvoraRoutes.MODES, "Modes", Icons.Default.AutoAwesome),
            LiquidGlassNavItem(NyvoraRoutes.CHAT, "Chat", Icons.AutoMirrored.Filled.Chat),
            LiquidGlassNavItem(NyvoraRoutes.TASK_PROGRESS, "Tasks", Icons.Default.TaskAlt),
            LiquidGlassNavItem(NyvoraRoutes.SETTINGS_HUB, "Settings", Icons.Default.Settings)
        )
        var selected by mutableStateOf(NyvoraRoutes.HOME)

        composeRule.setContent {
            NyvoraTheme(themeMode = "dark") {
                LiquidGlassDock(items = items, currentRoute = selected, onSelect = { selected = it })
            }
        }

        items.forEach { item ->
            composeRule.onNodeWithTag("bottom_nav_${item.route}").assertIsDisplayed()
        }
        composeRule.onNodeWithTag("bottom_nav_${NyvoraRoutes.AGENTS}").performClick()
        composeRule.waitForIdle()
        assertEquals(NyvoraRoutes.AGENTS, selected)
        composeRule.onNodeWithTag("bottom_nav_${NyvoraRoutes.AGENTS}").assertIsSelected()

        composeRule.onNodeWithTag("bottom_nav_${NyvoraRoutes.MODES}").performClick()
        composeRule.waitForIdle()
        assertEquals(NyvoraRoutes.MODES, selected)
    }

    @Test
    fun officePreviewCard_rendersUrduBubbleAndOpensOffice() {
        var opened = false
        val snapshots = buildLiveOfficeSnapshots(
            specialists = listOf(sampleSpec("research", "Research Agent", "Research")),
            activeRun = null,
            runHistory = emptyList(),
            agentStatuses = emptyMap(),
            agentTasks = emptyList()
        )

        composeRule.setContent {
            NyvoraTheme(themeMode = "dark") {
                LiveAgentOfficePreviewCard(
                    snapshots = snapshots,
                    onOpenOffice = { opened = true }
                )
            }
        }

        composeRule.onNodeWithTag("home_live_office_preview").assertIsDisplayed()
        composeRule.onNodeWithTag("office_desk_research").assertIsDisplayed()
        composeRule.onNodeWithTag("office_urdu_bubble_research", useUnmergedTree = true).assertExists()
        composeRule.onNodeWithTag("home_open_office_btn").performClick()
        assertTrue(opened)
    }

    @Test
    fun settingsHub_displaysOrganizedCategoriesAndPreservesHubTags() {
        composeRule.setContent {
            NyvoraTheme(themeMode = "dark") {
                SettingsHubScreen(
                    themeMode = "dark",
                    onThemeModeChange = {},
                    onNavigate = {}
                )
            }
        }

        composeRule.onNodeWithTag("theme_mode_selector_card").assertIsDisplayed()
        composeRule.onNodeWithTag("settings_section_general_settings").assertIsDisplayed()
        composeRule.onNode(hasScrollToIndexAction())
            .performScrollToNode(hasTestTag("settings_section_about_nyvora"))
        composeRule.onNodeWithTag("settings_section_about_nyvora").assertIsDisplayed()
        composeRule.onNode(hasScrollToIndexAction())
            .performScrollToNode(hasTestTag("hub_item_${NyvoraRoutes.AGENTS}"))
        composeRule.onNodeWithTag("hub_item_${NyvoraRoutes.AGENTS}").assertIsDisplayed()
    }

    @Test
    fun modesScreen_displaysAllFourCategoriesAndHttpChecker() {
        val app = ApplicationProvider.getApplicationContext<android.app.Application>()
        val vm = NyvoraViewModel(app)

        composeRule.setContent {
            NyvoraTheme(themeMode = "dark") {
                ModesScreen(viewModel = vm, onNavigate = {})
            }
        }

        composeRule.onNodeWithTag("modes_section_image_modes").assertIsDisplayed()
        composeRule.onNode(hasScrollToIndexAction())
            .performScrollToNode(hasTestTag("modes_section_video_modes"))
        composeRule.onNodeWithTag("modes_section_video_modes").assertIsDisplayed()
        assertTrue(
            composeRule.onAllNodes(
                androidx.compose.ui.test.hasText("External API Needed", substring = true)
            ).fetchSemanticsNodes().size >= 3
        )

        composeRule.onNode(hasScrollToIndexAction())
            .performScrollToNode(hasTestTag("modes_http_checker_card"))
        composeRule.onNodeWithTag("modes_http_checker_card").assertIsDisplayed()

        composeRule.onNode(hasScrollToIndexAction())
            .performScrollToNode(hasTestTag("modes_section_other_modes"))
        composeRule.onNodeWithTag("modes_section_other_modes").assertIsDisplayed()
    }
}
