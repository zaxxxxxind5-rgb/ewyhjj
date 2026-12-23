package com.example

import android.content.Context
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.example.core.database.NyvoraDatabase
import com.example.data.ai.MultiProviderCatalog
import com.example.data.ai.ProviderRuntimeState
import com.example.domain.orchestration.AgentMessage
import com.example.domain.orchestration.AgentMessageType
import com.example.domain.orchestration.DynamicTaskDecomposer
import com.example.domain.orchestration.ResultVerifierAndConflictDetector
import com.example.domain.orchestration.SharedTaskContext
import com.example.domain.orchestration.SpecialistAgentRegistry
import com.example.domain.orchestration.SpecialistCapabilityTier
import com.example.domain.orchestration.TaskComplexity
import com.example.domain.orchestration.TaskNode
import com.example.domain.orchestration.TaskNodeStatus
import com.example.domain.orchestration.UniversalExecutionEngine
import com.example.domain.orchestration.UniversalModelRouter
import com.example.domain.orchestration.UniversalTaskStore
import com.example.domain.orchestration.WorkspaceRunSnapshot
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class NyvoraUniversalOrchestrationTest {

    private lateinit var context: Context
    private lateinit var db: NyvoraDatabase
    private lateinit var registry: SpecialistAgentRegistry
    private lateinit var decomposer: DynamicTaskDecomposer

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, NyvoraDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        registry = SpecialistAgentRegistry()
        decomposer = DynamicTaskDecomposer(registry)
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun registryContainsAll19RequiredSpecialistsAndHonestMediaGates() {
        val requiredIds = listOf(
            "research", "web_search", "planning", "reasoning", "writing",
            "coding_tech", "debugging", "android_dev", "app_testing",
            "data_analysis", "document_analysis", "image_generation", "video_generation",
            "media_processing", "voice", "memory", "verification", "security", "task_automation"
        )
        val allIds = registry.allSpecialists().map { it.id }.toSet()
        requiredIds.forEach { id ->
            assertTrue("Missing specialist: $id", id in allIds)
        }
        assertEquals(SpecialistCapabilityTier.API_KEY_REQUIRED, registry.findById("image_generation")?.capabilityTier)
        assertEquals(SpecialistCapabilityTier.UNAVAILABLE_ON_DEVICE, registry.findById("video_generation")?.capabilityTier)

        val dyn = registry.createDynamicSpecialist("Legal Compliance Advisor", "Review policy terms", "Dynamic role")
        assertTrue(dyn.isDynamic)
        assertNotNull(registry.findById(dyn.id))
    }

    @Test
    fun decomposerUsesDirectPathForSimpleAndMultiWaveDagForComplexRequests() {
        val simple = decomposer.buildDeterministicPlan("What is Kotlin?")
        assertEquals(TaskComplexity.DIRECT, simple.complexity)
        assertTrue(simple.usedDirectPath)
        assertEquals(1, simple.nodes.size)

        val complex = decomposer.buildDeterministicPlan(
            "Search the latest Android 15 security updates, research alternatives, analyze trade-offs, design a roadmap plan, write Kotlin Compose code, debug potential crash, create Robolectric unit tests, audit permissions and privacy, review data metrics, and write a final report"
        )
        assertFalse(complex.usedDirectPath)
        assertTrue("Expected >= 8 nodes for deep request, got ${complex.nodes.size}", complex.nodes.size >= 8)
        assertTrue("Expected Verification Agent node automatically added", complex.nodes.any { it.isVerificationNode })

        val waves = decomposer.computeExecutionWaves(complex.nodes)
        assertTrue("Expected multiple dependency waves", waves.size >= 2)
        // Last wave must contain verification node
        assertTrue(waves.last().any { it.isVerificationNode })
    }

    @Test
    fun aiPlanJsonParserHandlesCyclesSafelyWithoutInfiniteLoop() {
        val cyclicJson = """
            ```json
            {
              "rationale": "Test cycle safety",
              "expected_deliverable": "Safe DAG",
              "nodes": [
                {"id": "a", "agent_id": "research", "title": "A", "objective": "Do A", "depends_on": ["b"], "priority": 7},
                {"id": "b", "agent_id": "reasoning", "title": "B", "objective": "Do B", "depends_on": ["a"], "priority": 8},
                {"id": "c", "agent_id": "custom_quantum_analyst", "dynamic_agent_name": "Quantum Analyst", "title": "C", "objective": "Do C", "depends_on": ["a"], "priority": 6}
              ]
            }
            ```
        """.trimIndent()
        val plan = decomposer.parseAiPlanJson("p_cyc", "Test", cyclicJson)
        assertNotNull(plan)
        assertEquals(3, plan!!.nodes.size)
        assertEquals(1, plan.dynamicAgentsCreated.size)
        val waves = decomposer.computeExecutionWaves(plan.nodes)
        assertEquals(3, waves.flatten().size)
    }

    @Test
    fun sharedContextAndConflictDetectorSurfaceEvidenceBackedDisagreements() {
        val ctx = SharedTaskContext("p1", "Evaluate feature feasibility")
        val n1 = TaskNode(
            nodeId = "n1", planId = "p1", title = "A", objective = "Obj A",
            agentId = "research", agentName = "Research Agent", selectionReason = "R",
            status = TaskNodeStatus.COMPLETED, outputText = "This approach is supported and uses 20% overhead.",
            verificationNotes = "Backed by live tool evidence."
        )
        val n2 = TaskNode(
            nodeId = "n2", planId = "p1", title = "B", objective = "Obj B",
            agentId = "security", agentName = "Security Analysis Agent", selectionReason = "S",
            status = TaskNodeStatus.COMPLETED, outputText = "This approach is not supported and adds 80% overhead.",
            verificationNotes = "Model synthesis."
        )
        ctx.recordNodeUpdate(n1)
        ctx.postMessage(AgentMessage(planId = "p1", fromAgentId = "research", fromAgentName = "Research Agent", toAgentId = "verification", relatedNodeId = "n1", type = AgentMessageType.RESULT, summary = "Shared research"))

        val dependent = TaskNode(
            nodeId = "n3", planId = "p1", title = "Verify", objective = "Verify",
            agentId = "verification", agentName = "Verification Agent", selectionReason = "V",
            dependsOn = listOf("n1")
        )
        val handoff = ctx.buildUpstreamContextFor(dependent)
        assertTrue(handoff.contains("Research Agent"))
        assertTrue(handoff.contains("Shared research"))

        val conflicts = ResultVerifierAndConflictDetector.detectConflicts("p1", listOf(n1, n2))
        assertTrue("Expected verdict conflict", conflicts.any { it.topic.contains("verdict", ignoreCase = true) })
        assertTrue("Expected numeric spread conflict", conflicts.any { it.topic.contains("percentage", ignoreCase = true) })
        val verdictConflict = conflicts.first { it.topic.contains("verdict", ignoreCase = true) }
        assertTrue(verdictConflict.resolved)
        assertTrue(verdictConflict.resolution.contains("Research Agent"))
    }

    @Test
    fun modelRouterSkipsRateLimitedProviderUsingCooldownCircuitBreaker() {
        var fakeNow = 1_000_000L
        val router = UniversalModelRouter(clockMs = { fakeNow })
        val states = listOf(
            ProviderRuntimeState(MultiProviderCatalog.specById("firebase_gemini")!!, isEnabled = true, isTestedConnected = true),
            ProviderRuntimeState(MultiProviderCatalog.specById("openai")!!, hasKeyConfigured = true, isEnabled = true, isTestedConnected = true, selectedModelId = "o3-mini")
        )

        val before = router.routeForNode(registry.findById("coding_tech"), "coding", states, preferredProviderId = "openai")
        assertEquals("openai", before.primaryProviderId)

        router.recordFailure("openai", "HTTP 429 rate limit", isRateLimit = true)
        assertTrue(router.isInCooldown("openai"))

        val duringCooldown = router.routeForNode(registry.findById("coding_tech"), "coding", states, preferredProviderId = "openai")
        assertEquals("firebase_gemini", duringCooldown.primaryProviderId)

        fakeNow += 65_000L
        assertFalse(router.isInCooldown("openai"))
    }

    @Test
    fun engineRunsParallelWavesRetriesWithFallbackAndBlocksUnavailableMediaHonestly() = runBlocking {
        val store = UniversalTaskStore(db.orchestrationDao())
        val attemptsByPrompt = AtomicInteger(0)
        val states = listOf(
            ProviderRuntimeState(MultiProviderCatalog.specById("firebase_gemini")!!, isEnabled = true, isTestedConnected = true),
            ProviderRuntimeState(MultiProviderCatalog.specById("openai")!!, hasKeyConfigured = true, isEnabled = true, isTestedConnected = true)
        )

        val engine = UniversalExecutionEngine(
            registry = registry,
            decomposer = decomposer,
            taskStore = store,
            customModelInvoker = { req, _, _ ->
                val count = attemptsByPrompt.incrementAndGet()
                // Force first attempt on first node to fail transiently so fallback reassignment runs
                if (count == 1) {
                    Result.failure(IllegalStateException("HTTP 429 temporary rate limit"))
                } else {
                    delay(15L)
                    Result.success("Verified response via ${req.providerId}/${req.modelId}")
                }
            }
        )

        val snap = engine.runSynchronously(
            objective = "Generate video clip and research Android 15 security and plan architecture",
            providerStates = states,
            useAiPlanner = false
        )

        assertTrue(snap.nodes.isNotEmpty())
        val videoNode = snap.nodes.firstOrNull { it.agentId == "video_generation" }
        assertNotNull(videoNode)
        assertEquals(TaskNodeStatus.BLOCKED, videoNode!!.status)
        assertTrue(videoNode.capabilityBlocker.orEmpty().contains("video", ignoreCase = true))

        assertTrue("Expected retry/fallback after initial 429", snap.nodes.any { it.retryCount >= 1 && it.status == TaskNodeStatus.COMPLETED })
        assertTrue("Expected persisted messages", store.loadRun(snap.planId)!!.messages.isNotEmpty())
        assertEquals(1.0f, snap.realProgressFraction, 0.001f)
    }

    @Test
    fun taskStoreRecoversUnfinishedRunsWithoutReExecutingCompletedNodes() = runBlocking {
        val store = UniversalTaskStore(db.orchestrationDao())
        val executedNodeIds = mutableListOf<String>()

        val interrupted = WorkspaceRunSnapshot(
            planId = "rec_plan_1",
            objective = "Test crash recovery",
            complexity = TaskComplexity.STANDARD,
            expectedDeliverable = "Recovered output",
            rationale = "Test",
            usedDirectPath = false,
            overallStatus = TaskNodeStatus.RUNNING,
            nodes = listOf(
                TaskNode(
                    nodeId = "n1", planId = "rec_plan_1", title = "Already Done", objective = "Step 1",
                    agentId = "research", agentName = "Research Agent", selectionReason = "R",
                    status = TaskNodeStatus.COMPLETED, outputText = "Saved step 1 output"
                ),
                TaskNode(
                    nodeId = "n2", planId = "rec_plan_1", title = "Interrupted", objective = "Step 2",
                    agentId = "reasoning", agentName = "Reasoning Agent", selectionReason = "R",
                    dependsOn = listOf("n1"), status = TaskNodeStatus.RUNNING
                )
            ),
            messages = emptyList(),
            decisions = emptyList(),
            conflicts = emptyList()
        )
        store.saveSnapshot(interrupted)

        val recoverable = store.loadUnfinishedRunsForRecovery()
        assertEquals(1, recoverable.size)
        assertEquals(TaskNodeStatus.COMPLETED, recoverable.first().nodes.first { it.nodeId == "n1" }.status)
        assertEquals(TaskNodeStatus.WAITING, recoverable.first().nodes.first { it.nodeId == "n2" }.status)

        val engine = UniversalExecutionEngine(
            registry = registry,
            decomposer = decomposer,
            taskStore = store,
            customModelInvoker = { req, _, _ ->
                executedNodeIds.add(req.userPrompt)
                Result.success("Finished step 2 cleanly")
            }
        )

        val job = engine.resumeOrRetryRun(
            planId = "rec_plan_1",
            providerStates = listOf(ProviderRuntimeState(MultiProviderCatalog.specById("firebase_gemini")!!, isEnabled = true, isTestedConnected = true))
        )
        job.join()

        // Step 1 must NOT have been re-executed!
        assertEquals(1, executedNodeIds.size)
        assertTrue(executedNodeIds.first().contains("Step 2"))
        val finalRun = store.loadRun("rec_plan_1")!!
        assertEquals(TaskNodeStatus.COMPLETED, finalRun.overallStatus)
        assertEquals("Saved step 1 output", finalRun.nodes.first { it.nodeId == "n1" }.outputText)
    }

    @Test
    fun roomMigration4To5PreservesExistingCustomAgents() {
        val dbName = "nyvora_mig_4_5_test.db"
        context.deleteDatabase(dbName)
        val helperConfig = SupportSQLiteOpenHelper.Configuration.builder(context)
            .name(dbName)
            .callback(object : SupportSQLiteOpenHelper.Callback(4) {
                override fun onCreate(db: SupportSQLiteDatabase) {
                    db.execSQL("CREATE TABLE IF NOT EXISTS `custom_agents` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `syncId` TEXT NOT NULL, `name` TEXT NOT NULL)")
                    db.execSQL("INSERT INTO `custom_agents` (`syncId`, `name`) VALUES ('s1', 'Keep Custom Agent')")
                }

                override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) {}
            })
            .build()
        val helper = FrameworkSQLiteOpenHelperFactory().create(helperConfig)
        val rawDb = helper.writableDatabase
        NyvoraDatabase.MIGRATION_4_5.migrate(rawDb)

        val agentCursor = rawDb.query("SELECT name FROM custom_agents")
        assertTrue(agentCursor.moveToFirst())
        assertEquals("Keep Custom Agent", agentCursor.getString(0))
        agentCursor.close()

        listOf("orchestration_runs", "orchestration_nodes", "agent_messages").forEach { tbl ->
            val c = rawDb.query("SELECT name FROM sqlite_master WHERE type='table' AND name='$tbl'")
            assertTrue("Expected table $tbl after migration 4->5", c.moveToFirst())
            c.close()
        }

        rawDb.close()
        helper.close()
        context.deleteDatabase(dbName)
    }
}
