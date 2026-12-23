package com.example.domain.orchestration

import android.content.Context
import android.util.Log
import com.example.android.accessibility.AccessibilityBridge
import com.example.android.launcher.AppCatalogManager
import com.example.core.database.MemoryRepository
import com.example.core.database.PersonalAssistantRepository
import com.example.core.diagnostics.SystemDiagnostics
import com.example.core.permissions.PermissionMonitor
import com.example.data.ai.MultiProviderAiEngine
import com.example.data.ai.ProviderApiFormat
import com.example.data.ai.ProviderRuntimeState
import com.example.data.ai.ResponseOrchestrationMode
import com.example.data.research.WebResearchEngine
import com.example.domain.agents.AgentDefinition
import com.example.voice.VoiceSessionState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.ConcurrentHashMap

data class ModelInvocationRequest(
    val providerId: String,
    val modelId: String,
    val systemRolePrompt: String,
    val userPrompt: String,
    val allowMemory: Boolean,
    val objectiveForMemory: String
)

/**
 * Central Universal Multi-Agent Execution Engine managing:
 * - AI-assisted & deterministic DAG decomposition (with direct fast path for simple requests)
 * - Parallel execution waves in topological dependency order
 * - Shared collaboration context & structured inter-agent messages
 * - Smart Model Router with fallback provider reassignment & cooldown circuit breaking
 * - Evidence verification & cross-agent conflict detection
 * - Room v5 persistence, crash recovery (preserving COMPLETED nodes), cancellation & retry
 */
class UniversalExecutionEngine(
    val registry: SpecialistAgentRegistry = SpecialistAgentRegistry(),
    val decomposer: DynamicTaskDecomposer = DynamicTaskDecomposer(registry),
    val modelRouter: UniversalModelRouter = UniversalModelRouter(),
    private val taskStore: UniversalTaskStore? = null,
    private val customModelInvoker: (suspend (ModelInvocationRequest, List<ProviderRuntimeState>, Map<String, String>) -> Result<String>)? = null,
    private val context: Context? = null,
    private val multiProviderEngine: MultiProviderAiEngine? = null,
    private val researchEngine: WebResearchEngine? = null,
    private val memoryRepository: MemoryRepository? = null,
    private val personalRepository: PersonalAssistantRepository? = null,
    private val permissionMonitor: PermissionMonitor? = null,
    private val appCatalog: AppCatalogManager? = null
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val activeJobs = ConcurrentHashMap<String, Job>()

    private val _activeRun = MutableStateFlow<WorkspaceRunSnapshot?>(null)
    val activeRun: StateFlow<WorkspaceRunSnapshot?> = _activeRun.asStateFlow()

    private val _runHistory = MutableStateFlow<List<WorkspaceRunSnapshot>>(emptyList())
    val runHistory: StateFlow<List<WorkspaceRunSnapshot>> = _runHistory.asStateFlow()

    private val _recoverableRuns = MutableStateFlow<List<WorkspaceRunSnapshot>>(emptyList())
    val recoverableRuns: StateFlow<List<WorkspaceRunSnapshot>> = _recoverableRuns.asStateFlow()

    private val _workspaceError = MutableStateFlow<String?>(null)
    val workspaceError: StateFlow<String?> = _workspaceError.asStateFlow()

    private val nodeTimeoutMs = 45_000L

    suspend fun loadHistoryAndRecoverable() {
        val store = taskStore ?: return
        val recent = runCatching { store.loadRecentRuns() }.getOrDefault(emptyList())
        val recoverable = runCatching { store.loadUnfinishedRunsForRecovery() }.getOrDefault(emptyList())
        _runHistory.value = recent
        _recoverableRuns.value = recoverable
        if (_activeRun.value == null && recent.isNotEmpty()) {
            _activeRun.value = recent.first()
        }
    }

    fun selectRun(planId: String) {
        _runHistory.value.firstOrNull { it.planId == planId }?.let { _activeRun.value = it }
    }

    fun clearError() {
        _workspaceError.value = null
    }

    fun deleteRun(planId: String) {
        scope.launch {
            activeJobs[planId]?.cancel()
            activeJobs.remove(planId)
            taskStore?.deleteRun(planId)
            _runHistory.value = _runHistory.value.filterNot { it.planId == planId }
            _recoverableRuns.value = _recoverableRuns.value.filterNot { it.planId == planId }
            if (_activeRun.value?.planId == planId) {
                _activeRun.value = _runHistory.value.firstOrNull()
            }
        }
    }

    fun cancelRun(planId: String) {
        activeJobs[planId]?.cancel()
        activeJobs.remove(planId)
        val cur = _activeRun.value?.takeIf { it.planId == planId }
            ?: _runHistory.value.firstOrNull { it.planId == planId }
            ?: return
        val now = System.currentTimeMillis()
        val updatedNodes = cur.nodes.map { n ->
            if (!n.status.isTerminal) n.copy(status = TaskNodeStatus.CANCELLED, updatedAtMs = now) else n
        }
        val cancelled = cur.copy(
            overallStatus = TaskNodeStatus.CANCELLED,
            nodes = updatedNodes,
            verificationSummary = "Cancelled cleanly by user. ${updatedNodes.count { it.status == TaskNodeStatus.COMPLETED }} completed node(s) preserved.",
            updatedAtMs = now,
            completedAtMs = now
        )
        publishSnapshot(cancelled)
        scope.launch { taskStore?.saveSnapshot(cancelled) }
    }

    fun startNewTask(
        objective: String,
        customDefinitions: List<AgentDefinition> = emptyList(),
        providerStates: List<ProviderRuntimeState> = emptyList(),
        apiKeysByProvider: Map<String, String> = emptyMap(),
        forcedAgentId: String? = null,
        forceDirect: Boolean = false,
        useAiPlanner: Boolean = true,
        voiceState: VoiceSessionState = VoiceSessionState(),
        assistantRunning: Boolean = false,
        appLockActive: Boolean = false,
        deviceCredentialSecure: Boolean = false,
        onCompleted: (WorkspaceRunSnapshot) -> Unit = {}
    ): Job {
        val clean = objective.trim()
        if (clean.isBlank()) {
            _workspaceError.value = "Enter a task objective to run."
            return scope.launch {}
        }
        _workspaceError.value = null

        val job = scope.launch {
            val planningSnapshot = WorkspaceRunSnapshot(
                planId = "planning_tmp",
                objective = clean,
                complexity = TaskComplexity.DIRECT,
                expectedDeliverable = "Analyzing request...",
                rationale = "Central Orchestrator is analyzing complexity, dependencies, and specialists.",
                usedDirectPath = forceDirect,
                overallStatus = TaskNodeStatus.PLANNING,
                nodes = emptyList(),
                messages = emptyList(),
                decisions = emptyList(),
                conflicts = emptyList()
            )
            _activeRun.value = planningSnapshot

            val plan = buildAdaptivePlan(
                objective = clean,
                customDefinitions = customDefinitions,
                providerStates = providerStates,
                apiKeysByProvider = apiKeysByProvider,
                forcedAgentId = forcedAgentId,
                forceDirect = forceDirect,
                useAiPlanner = useAiPlanner
            )
            kotlin.coroutines.coroutineContext[Job]?.let { activeJobs[plan.planId] = it }

            val sharedCtx = SharedTaskContext(plan.planId, plan.objective)
            sharedCtx.recordDecision(
                stage = "Decomposition",
                summary = if (plan.usedDirectPath) "Direct single-agent path selected" else "Decomposed into ${plan.nodes.size}-node DAG (${plan.complexity.label})",
                rationale = plan.rationale
            )
            plan.dynamicAgentsCreated.forEach { dyn ->
                sharedCtx.recordDecision(
                    stage = "Dynamic Specialist",
                    summary = "Created ${dyn.name}",
                    rationale = dyn.description
                )
            }

            val initialSnapshot = WorkspaceRunSnapshot(
                planId = plan.planId,
                objective = plan.objective,
                complexity = plan.complexity,
                expectedDeliverable = plan.expectedDeliverable,
                rationale = plan.rationale,
                usedDirectPath = plan.usedDirectPath,
                overallStatus = TaskNodeStatus.RUNNING,
                nodes = plan.nodes,
                messages = sharedCtx.snapshotMessages(),
                decisions = sharedCtx.snapshotDecisions(),
                conflicts = emptyList()
            )
            publishSnapshot(initialSnapshot)
            taskStore?.saveSnapshot(initialSnapshot)

            val finalSnapshot = executePlanNodes(
                baseSnapshot = initialSnapshot,
                sharedCtx = sharedCtx,
                customDefinitions = customDefinitions,
                providerStates = providerStates,
                apiKeysByProvider = apiKeysByProvider,
                preferSpeed = forceDirect || plan.usedDirectPath,
                voiceState = voiceState,
                assistantRunning = assistantRunning,
                appLockActive = appLockActive,
                deviceCredentialSecure = deviceCredentialSecure
            )
            onCompleted(finalSnapshot)
        }
        job.invokeOnCompletion { activeJobs.values.remove(job) }
        return job
    }

    /**
     * Resumes an unfinished run or retries FAILED nodes while strictly skipping already-COMPLETED nodes
     * (zero duplicate execution!).
     */
    fun resumeOrRetryRun(
        planId: String,
        retryFailedOnly: Boolean = false,
        customDefinitions: List<AgentDefinition> = emptyList(),
        providerStates: List<ProviderRuntimeState> = emptyList(),
        apiKeysByProvider: Map<String, String> = emptyMap(),
        voiceState: VoiceSessionState = VoiceSessionState(),
        assistantRunning: Boolean = false,
        appLockActive: Boolean = false,
        deviceCredentialSecure: Boolean = false,
        onCompleted: (WorkspaceRunSnapshot) -> Unit = {}
    ): Job {
        val job = scope.launch {
            val base = taskStore?.loadRun(planId, markRecovered = true)
                ?: _runHistory.value.firstOrNull { it.planId == planId }
                ?: _recoverableRuns.value.firstOrNull { it.planId == planId }
                ?: run {
                    _workspaceError.value = "Could not load run $planId."
                    return@launch
                }

            val sharedCtx = SharedTaskContext(base.planId, base.objective)
            base.nodes.forEach { sharedCtx.recordNodeUpdate(it) }
            base.messages.forEach { sharedCtx.postMessage(it) }
            sharedCtx.replaceConflicts(base.conflicts)
            sharedCtx.recordDecision(
                stage = if (retryFailedOnly) "Retry" else "Recovery",
                summary = if (retryFailedOnly) "Retrying failed node(s)" else "Resuming interrupted run",
                rationale = "Preserving ${base.completedCount} completed node(s) to avoid duplicate execution."
            )

            val resetNodes = base.nodes.map { n ->
                when {
                    n.status == TaskNodeStatus.COMPLETED -> n // NEVER re-execute completed work!
                    retryFailedOnly && n.status == TaskNodeStatus.FAILED -> n.copy(status = TaskNodeStatus.WAITING, errorMessage = null)
                    !retryFailedOnly && (n.status == TaskNodeStatus.FAILED || n.status == TaskNodeStatus.RUNNING || n.status == TaskNodeStatus.PLANNING || n.status == TaskNodeStatus.REVIEWING) ->
                        n.copy(status = TaskNodeStatus.WAITING, errorMessage = null)
                    else -> n
                }
            }
            val resumedBase = base.copy(
                overallStatus = TaskNodeStatus.RUNNING,
                nodes = resetNodes,
                decisions = sharedCtx.snapshotDecisions(),
                updatedAtMs = System.currentTimeMillis()
            )
            publishSnapshot(resumedBase)
            taskStore?.saveSnapshot(resumedBase)
            _recoverableRuns.value = _recoverableRuns.value.filterNot { it.planId == planId }

            val finalSnapshot = executePlanNodes(
                baseSnapshot = resumedBase,
                sharedCtx = sharedCtx,
                customDefinitions = customDefinitions,
                providerStates = providerStates,
                apiKeysByProvider = apiKeysByProvider,
                preferSpeed = base.usedDirectPath,
                voiceState = voiceState,
                assistantRunning = assistantRunning,
                appLockActive = appLockActive,
                deviceCredentialSecure = deviceCredentialSecure
            )
            onCompleted(finalSnapshot)
        }
        activeJobs[planId] = job
        job.invokeOnCompletion { activeJobs.remove(planId, job) }
        return job
    }

    /**
     * Retries a single failed node (plus any verification node downstream if needed).
     */
    fun retrySingleNode(
        planId: String,
        nodeId: String,
        customDefinitions: List<AgentDefinition> = emptyList(),
        providerStates: List<ProviderRuntimeState> = emptyList(),
        apiKeysByProvider: Map<String, String> = emptyMap(),
        onCompleted: (WorkspaceRunSnapshot) -> Unit = {}
    ): Job {
        val job = scope.launch {
            val base = taskStore?.loadRun(planId)
                ?: _runHistory.value.firstOrNull { it.planId == planId }
                ?: return@launch
            val sharedCtx = SharedTaskContext(base.planId, base.objective)
            base.nodes.forEach { sharedCtx.recordNodeUpdate(it) }
            base.messages.forEach { sharedCtx.postMessage(it) }
            val updatedNodes = base.nodes.map { n ->
                if (n.nodeId == nodeId || (n.isVerificationNode && nodeId in n.dependsOn)) {
                    n.copy(status = TaskNodeStatus.WAITING, errorMessage = null)
                } else n
            }
            val next = base.copy(
                overallStatus = TaskNodeStatus.RUNNING,
                nodes = updatedNodes,
                updatedAtMs = System.currentTimeMillis()
            )
            publishSnapshot(next)
            val finalSnapshot = executePlanNodes(
                baseSnapshot = next,
                sharedCtx = sharedCtx,
                customDefinitions = customDefinitions,
                providerStates = providerStates,
                apiKeysByProvider = apiKeysByProvider,
                preferSpeed = base.usedDirectPath,
                voiceState = VoiceSessionState(),
                assistantRunning = false,
                appLockActive = false,
                deviceCredentialSecure = false
            )
            onCompleted(finalSnapshot)
        }
        activeJobs[planId] = job
        job.invokeOnCompletion { activeJobs.remove(planId, job) }
        return job
    }

    /**
     * Direct suspend execution entrypoint (handy for tests & chained callers).
     */
    suspend fun runSynchronously(
        objective: String,
        customDefinitions: List<AgentDefinition> = emptyList(),
        providerStates: List<ProviderRuntimeState> = emptyList(),
        apiKeysByProvider: Map<String, String> = emptyMap(),
        forcedAgentId: String? = null,
        forceDirect: Boolean = false,
        useAiPlanner: Boolean = false
    ): WorkspaceRunSnapshot {
        val plan = buildAdaptivePlan(
            objective = objective,
            customDefinitions = customDefinitions,
            providerStates = providerStates,
            apiKeysByProvider = apiKeysByProvider,
            forcedAgentId = forcedAgentId,
            forceDirect = forceDirect,
            useAiPlanner = useAiPlanner
        )
        val sharedCtx = SharedTaskContext(plan.planId, plan.objective)
        sharedCtx.recordDecision("Decomposition", "Plan created (${plan.nodes.size} nodes)", plan.rationale)
        val init = WorkspaceRunSnapshot(
            planId = plan.planId,
            objective = plan.objective,
            complexity = plan.complexity,
            expectedDeliverable = plan.expectedDeliverable,
            rationale = plan.rationale,
            usedDirectPath = plan.usedDirectPath,
            overallStatus = TaskNodeStatus.RUNNING,
            nodes = plan.nodes,
            messages = emptyList(),
            decisions = sharedCtx.snapshotDecisions(),
            conflicts = emptyList()
        )
        publishSnapshot(init)
        taskStore?.saveSnapshot(init)
        return executePlanNodes(
            baseSnapshot = init,
            sharedCtx = sharedCtx,
            customDefinitions = customDefinitions,
            providerStates = providerStates,
            apiKeysByProvider = apiKeysByProvider,
            preferSpeed = forceDirect || plan.usedDirectPath,
            voiceState = VoiceSessionState(),
            assistantRunning = false,
            appLockActive = false,
            deviceCredentialSecure = false
        )
    }

    private suspend fun buildAdaptivePlan(
        objective: String,
        customDefinitions: List<AgentDefinition>,
        providerStates: List<ProviderRuntimeState>,
        apiKeysByProvider: Map<String, String>,
        forcedAgentId: String?,
        forceDirect: Boolean,
        useAiPlanner: Boolean
    ): ExecutionPlan {
        if (!forcedAgentId.isNullOrBlank() || decomposer.isSimpleDirectRequest(objective, forceDirect)) {
            return decomposer.buildDeterministicPlan(objective, customDefinitions, forcedAgentId, forceDirect)
        }
        if (useAiPlanner) {
            val plannerPrompt = decomposer.buildAiPlannerPrompt(objective, customDefinitions)
            val route = modelRouter.routeForNode(
                specialist = null,
                categoryKey = "reasoning",
                availableStates = providerStates,
                preferSpeed = true
            )
            val aiRaw = withTimeoutOrNull(14_000L) {
                invokeModel(
                    ModelInvocationRequest(
                        providerId = route.primaryProviderId,
                        modelId = route.primaryModelId,
                        systemRolePrompt = "You output strictly valid JSON DAG plans.",
                        userPrompt = plannerPrompt,
                        allowMemory = false,
                        objectiveForMemory = ""
                    ),
                    providerStates,
                    apiKeysByProvider
                ).getOrNull()
            }
            if (!aiRaw.isNullOrBlank()) {
                val planId = "uplan_${java.util.UUID.randomUUID().toString().take(8)}"
                decomposer.parseAiPlanJson(planId, objective, aiRaw, customDefinitions)?.let { return it }
            }
        }
        return decomposer.buildDeterministicPlan(objective, customDefinitions, forcedAgentId, forceDirect)
    }

    private suspend fun executePlanNodes(
        baseSnapshot: WorkspaceRunSnapshot,
        sharedCtx: SharedTaskContext,
        customDefinitions: List<AgentDefinition>,
        providerStates: List<ProviderRuntimeState>,
        apiKeysByProvider: Map<String, String>,
        preferSpeed: Boolean,
        voiceState: VoiceSessionState,
        assistantRunning: Boolean,
        appLockActive: Boolean,
        deviceCredentialSecure: Boolean
    ): WorkspaceRunSnapshot {
        val nodesById = ConcurrentHashMap<String, TaskNode>().apply {
            baseSnapshot.nodes.forEach { put(it.nodeId, it) }
        }
        val waves = decomposer.computeExecutionWaves(baseSnapshot.nodes)

        suspend fun syncUi(overallStatus: TaskNodeStatus = TaskNodeStatus.RUNNING) {
            val ordered = baseSnapshot.nodes.map { nodesById[it.nodeId] ?: it }
            val snap = baseSnapshot.copy(
                overallStatus = overallStatus,
                nodes = ordered,
                messages = sharedCtx.snapshotMessages(),
                decisions = sharedCtx.snapshotDecisions(),
                conflicts = sharedCtx.snapshotConflicts(),
                updatedAtMs = System.currentTimeMillis()
            )
            publishSnapshot(snap)
            taskStore?.saveSnapshot(snap)
        }

        try {
            for (wave in waves) {
                val pendingInWave = wave.filter { node ->
                    (nodesById[node.nodeId]?.status ?: node.status) != TaskNodeStatus.COMPLETED
                }
                if (pendingInWave.isEmpty()) continue

                coroutineScope {
                    pendingInWave.map { rawNode ->
                        async(Dispatchers.IO) {
                            val current = nodesById[rawNode.nodeId] ?: rawNode
                            val resultNode = executeSingleNode(
                                node = current,
                                allNodesSnapshot = nodesById.values.toList(),
                                sharedCtx = sharedCtx,
                                customDefinitions = customDefinitions,
                                providerStates = providerStates,
                                apiKeysByProvider = apiKeysByProvider,
                                preferSpeed = preferSpeed,
                                voiceState = voiceState,
                                assistantRunning = assistantRunning,
                                appLockActive = appLockActive,
                                deviceCredentialSecure = deviceCredentialSecure,
                                onNodeChanged = { updated ->
                                    nodesById[updated.nodeId] = updated
                                    sharedCtx.recordNodeUpdate(updated)
                                    scope.launch { taskStore?.saveNode(updated) }
                                }
                            )
                            nodesById[resultNode.nodeId] = resultNode
                            sharedCtx.recordNodeUpdate(resultNode)
                        }
                    }.awaitAll()
                }
                syncUi(TaskNodeStatus.RUNNING)
            }

            // Detect real conflicts across substantive completed nodes
            val orderedAfterWaves = baseSnapshot.nodes.map { nodesById[it.nodeId] ?: it }
            val conflicts = ResultVerifierAndConflictDetector.detectConflicts(baseSnapshot.planId, orderedAfterWaves)
            if (conflicts.isNotEmpty()) {
                sharedCtx.replaceConflicts(conflicts)
                conflicts.forEach { c ->
                    val msg = AgentMessage(
                        planId = baseSnapshot.planId,
                        fromAgentId = "verification",
                        fromAgentName = "Verification Agent",
                        toAgentId = "central_orchestrator",
                        type = AgentMessageType.CONFLICT,
                        summary = "${c.topic}: ${c.resolution}",
                        payload = c.conflictingClaims.joinToString(" | ")
                    )
                    sharedCtx.postMessage(msg)
                    taskStore?.saveMessage(msg)
                }
                sharedCtx.recordDecision(
                    stage = "Conflict Resolution",
                    summary = "Detected ${conflicts.size} conflict(s)",
                    rationale = conflicts.joinToString("; ") { it.resolution }
                )
            }

            val finalDeliverable = orderedAfterWaves.firstOrNull { it.isVerificationNode && it.outputText.isNotBlank() }?.outputText
                ?: ResultVerifierAndConflictDetector.buildFallbackConsolidatedDeliverable(
                    objective = baseSnapshot.objective,
                    nodes = orderedAfterWaves,
                    conflicts = conflicts
                )

            val completedCount = orderedAfterWaves.count { it.status == TaskNodeStatus.COMPLETED }
            val failedCount = orderedAfterWaves.count { it.status == TaskNodeStatus.FAILED }
            val blockedCount = orderedAfterWaves.count { it.status == TaskNodeStatus.BLOCKED }
            val finalStatus = when {
                completedCount == orderedAfterWaves.size -> TaskNodeStatus.COMPLETED
                completedCount > 0 -> TaskNodeStatus.COMPLETED // Partial notes documented transparently in summary
                blockedCount > 0 && failedCount == 0 -> TaskNodeStatus.BLOCKED
                else -> TaskNodeStatus.FAILED
            }

            val verificationSummary = buildString {
                append("$completedCount/${orderedAfterWaves.size} completed")
                if (blockedCount > 0) append(", $blockedCount blocked")
                if (failedCount > 0) append(", $failedCount failed")
                if (conflicts.isNotEmpty()) append(", ${conflicts.size} conflict(s) flagged")
            }

            val finalSnap = baseSnapshot.copy(
                overallStatus = finalStatus,
                nodes = orderedAfterWaves,
                messages = sharedCtx.snapshotMessages(),
                decisions = sharedCtx.snapshotDecisions(),
                conflicts = sharedCtx.snapshotConflicts(),
                finalDeliverable = finalDeliverable,
                verificationSummary = verificationSummary,
                updatedAtMs = System.currentTimeMillis(),
                completedAtMs = System.currentTimeMillis()
            )
            publishSnapshot(finalSnap)
            taskStore?.saveSnapshot(finalSnap)
            return finalSnap
        } catch (ce: CancellationException) {
            val now = System.currentTimeMillis()
            val cancelledNodes = baseSnapshot.nodes.map { orig ->
                val cur = nodesById[orig.nodeId] ?: orig
                if (!cur.status.isTerminal) cur.copy(status = TaskNodeStatus.CANCELLED, updatedAtMs = now) else cur
            }
            val cancelledSnap = baseSnapshot.copy(
                overallStatus = TaskNodeStatus.CANCELLED,
                nodes = cancelledNodes,
                messages = sharedCtx.snapshotMessages(),
                decisions = sharedCtx.snapshotDecisions(),
                conflicts = sharedCtx.snapshotConflicts(),
                verificationSummary = "Cancelled cleanly. ${cancelledNodes.count { it.status == TaskNodeStatus.COMPLETED }} completed node(s) preserved.",
                updatedAtMs = now,
                completedAtMs = now
            )
            publishSnapshot(cancelledSnap)
            taskStore?.saveSnapshot(cancelledSnap)
            throw ce
        }
    }

    private suspend fun executeSingleNode(
        node: TaskNode,
        allNodesSnapshot: List<TaskNode>,
        sharedCtx: SharedTaskContext,
        customDefinitions: List<AgentDefinition>,
        providerStates: List<ProviderRuntimeState>,
        apiKeysByProvider: Map<String, String>,
        preferSpeed: Boolean,
        voiceState: VoiceSessionState,
        assistantRunning: Boolean,
        appLockActive: Boolean,
        deviceCredentialSecure: Boolean,
        onNodeChanged: (TaskNode) -> Unit
    ): TaskNode {
        // Never duplicate already-completed work
        if (node.status == TaskNodeStatus.COMPLETED) return node

        val specialist = registry.findById(node.agentId, customDefinitions)
        val now = System.currentTimeMillis()

        // Reuse cached result within same shared context if identical objective ran already
        val cached = sharedCtx.findReusableResult(node.agentId, node.objective)
        if (!cached.isNullOrBlank() && !node.isVerificationNode) {
            val reused = node.copy(
                status = TaskNodeStatus.COMPLETED,
                outputText = cached,
                verificationNotes = "Reused verified result from shared context (saved redundant API call).",
                reusedFromCache = true,
                completedAtMs = now,
                updatedAtMs = now
            )
            onNodeChanged(reused)
            return reused
        }

        // Honest capability gating BEFORE calling a model for unavailable hardware/APIs
        if (specialist != null && specialist.capabilityTier in setOf(SpecialistCapabilityTier.UNAVAILABLE_ON_DEVICE, SpecialistCapabilityTier.API_KEY_REQUIRED)) {
            val blockedMsg = "${specialist.name} cannot generate real media output right now: ${specialist.requirementNote}"
            val draftHint = if (node.agentId in setOf("image_generation", "video_generation")) {
                " Honest status: No live ${if (node.agentId == "image_generation") "image" else "video"} generation API is configured in this build."
            } else ""
            val blockedNode = node.copy(
                status = TaskNodeStatus.BLOCKED,
                capabilityBlocker = "$blockedMsg$draftHint",
                verificationNotes = "Blocked honestly — missing external API/service.",
                startedAtMs = now,
                completedAtMs = now,
                updatedAtMs = now,
                attemptHistory = node.attemptHistory + "Capability gate: ${specialist.capabilityTier.label}"
            )
            val msg = AgentMessage(
                planId = node.planId,
                fromAgentId = node.agentId,
                fromAgentName = node.agentName,
                toAgentId = "central_orchestrator",
                relatedNodeId = node.nodeId,
                type = AgentMessageType.ERROR,
                summary = "Blocked: ${specialist.capabilityTier.label}",
                payload = specialist.requirementNote
            )
            sharedCtx.postMessage(msg)
            taskStore?.saveMessage(msg)
            onNodeChanged(blockedNode)
            return blockedNode
        }

        // Build upstream collaboration handoff
        val upstreamContext = sharedCtx.buildUpstreamContextFor(node)
        if (node.dependsOn.isNotEmpty()) {
            val handoffMsg = AgentMessage(
                planId = node.planId,
                fromAgentId = "central_orchestrator",
                fromAgentName = "Central Orchestrator",
                toAgentId = node.agentId,
                relatedNodeId = node.nodeId,
                type = AgentMessageType.HANDOFF,
                summary = "Handed off context from ${node.dependsOn.joinToString(", ")}"
            )
            sharedCtx.postMessage(handoffMsg)
            taskStore?.saveMessage(handoffMsg)
        }

        val route = modelRouter.routeForNode(
            specialist = specialist,
            categoryKey = specialist?.preferredCategoryKey ?: "reasoning",
            availableStates = providerStates,
            preferSpeed = preferSpeed
        )
        val runningNode = node.copy(
            status = if (node.isVerificationNode) TaskNodeStatus.REVIEWING else TaskNodeStatus.RUNNING,
            assignedProviderId = route.primaryProviderId,
            assignedModelId = route.primaryModelId,
            startedAtMs = now,
            updatedAtMs = now
        )
        onNodeChanged(runningNode)

        var hasToolEvidence = false
        val toolEvidenceNotes = StringBuilder()

        // Run real Android/search/memory/security tools when available
        when (node.agentId) {
            "web_search", "research" -> {
                val res = runCatching {
                    withTimeoutOrNull(10_000L) {
                        researchEngine?.searchAndSummarize(node.objective, customProviderUrl = "")
                    }
                }.getOrNull()
                if (res != null && res.summary.isNotBlank()) {
                    hasToolEvidence = res.sources.isNotEmpty()
                    toolEvidenceNotes.appendLine("LIVE WEB SEARCH (${res.sources.size} source(s)):")
                    toolEvidenceNotes.appendLine(res.summary)
                    sharedCtx.putFact("web_search_${node.nodeId}", res.summary.take(600))
                } else {
                    toolEvidenceNotes.appendLine("Note: Live web search returned no external URLs (offline or empty result).")
                }
            }

            "security" -> {
                if (context != null && permissionMonitor != null) {
                    val snap = permissionMonitor.readCurrentSnapshot()
                    val checks = SystemDiagnostics.collect(
                        context = context,
                        dbHealthy = true,
                        permissions = snap,
                        providers = providerStates,
                        accessibilityConnected = AccessibilityBridge.isConnected.value,
                        screenCaptureActive = snap.screenCaptureActive,
                        voiceState = voiceState,
                        assistantServiceRunning = assistantRunning,
                        appLockActive = appLockActive,
                        deviceCredentialSecure = deviceCredentialSecure
                    )
                    hasToolEvidence = checks.isNotEmpty()
                    toolEvidenceNotes.appendLine("LIVE SECURITY & PERMISSION CHECKS:")
                    checks.forEach { c -> toolEvidenceNotes.appendLine("- [${c.health.label}] ${c.name}: ${c.detail}") }
                }
            }

            "memory" -> {
                if (memoryRepository != null) {
                    val approved = memoryRepository.getApprovedMemoriesSync()
                    val kws = memoryRepository.extractKeywords(node.objective).map { it.lowercase() }
                    val matches = if (kws.isEmpty()) approved.take(8) else approved.filter { e ->
                        val t = "${e.category} ${e.keyLabel} ${memoryRepository.decryptMemoryValue(e)}".lowercase()
                        kws.any { it in t }
                    }.take(8)
                    hasToolEvidence = matches.isNotEmpty()
                    if (matches.isNotEmpty()) {
                        toolEvidenceNotes.appendLine("APPROVED LONG-TERM MEMORIES:")
                        matches.forEach { toolEvidenceNotes.appendLine("- [${it.category}] ${it.keyLabel}: ${memoryRepository.decryptMemoryValue(it)}") }
                    } else {
                        toolEvidenceNotes.appendLine("No approved memories matched this query.")
                    }
                }
            }

            "android_device" -> {
                val accessOn = AccessibilityBridge.isConnected.value
                val lower = node.objective.lowercase()
                if (!accessOn && (lower.contains("tap") || lower.contains("scroll") || lower.contains("read screen"))) {
                    val blocked = runningNode.copy(
                        status = TaskNodeStatus.BLOCKED,
                        capabilityBlocker = "Accessibility Service is disabled. Enable it in Permissions Center before reading screens or performing UI gestures.",
                        verificationNotes = "Blocked honestly: missing Accessibility permission.",
                        completedAtMs = System.currentTimeMillis(),
                        updatedAtMs = System.currentTimeMillis()
                    )
                    onNodeChanged(blocked)
                    return blocked
                }
                val count = appCatalog?.appsFlow?.value?.size ?: 0
                hasToolEvidence = appCatalog != null
                toolEvidenceNotes.appendLine("Device state: $count installed app(s) indexed, Accessibility=${if (accessOn) "Connected" else "Disabled"}.")
            }

            "personal_assistant", "task_automation" -> {
                if (personalRepository != null) {
                    val notes = personalRepository.searchNotes("").size
                    val rems = personalRepository.searchReminders("").size
                    hasToolEvidence = true
                    toolEvidenceNotes.appendLine("Local organizer context: $notes note(s), $rems reminder(s).")
                }
            }
        }

        // Compose final node prompt (Verification node uses dedicated consolidation prompt!)
        val userPrompt = if (node.isVerificationNode) {
            val interimConflicts = ResultVerifierAndConflictDetector.detectConflicts(node.planId, allNodesSnapshot)
            ResultVerifierAndConflictDetector.buildVerificationPrompt(sharedCtx.originalObjective, allNodesSnapshot, interimConflicts)
        } else {
            buildString {
                appendLine("TASK OBJECTIVE: ${node.objective}")
                if (toolEvidenceNotes.isNotBlank()) {
                    appendLine()
                    appendLine(toolEvidenceNotes.toString().trim())
                }
                if (upstreamContext.isNotBlank()) {
                    appendLine()
                    appendLine(upstreamContext)
                }
            }
        }
        val sysPrompt = buildString {
            appendLine("You are ${node.agentName} inside NYVORA.")
            if (specialist != null) {
                appendLine("Role: ${specialist.role}")
                appendLine("Instructions: ${specialist.instructions}")
            }
            appendLine("Safety: Never claim an unperformed device action or external URL succeeded. No Windows/PC control.")
        }

        // Build attempt chain: primary route + fallback providers
        val attempts = listOf(route.primaryProviderId to route.primaryModelId) + route.fallbackChain
        val history = runningNode.attemptHistory.toMutableList()
        var lastError: String? = null
        var retryUsed = runningNode.retryCount

        for ((idx, pair) in attempts.withIndex()) {
            val (provId, modelId) = pair
            if (idx > node.maxRetries + 1) break
            val req = ModelInvocationRequest(
                providerId = provId,
                modelId = modelId,
                systemRolePrompt = sysPrompt,
                userPrompt = userPrompt,
                allowMemory = specialist?.allowMemoryAccess ?: false,
                objectiveForMemory = node.objective
            )
            val attemptRes = withTimeoutOrNull(nodeTimeoutMs) {
                invokeModel(req, providerStates, apiKeysByProvider)
            } ?: Result.failure(IllegalStateException("Timed out after ${nodeTimeoutMs / 1000}s"))

            if (attemptRes.isSuccess) {
                val outText = attemptRes.getOrThrow().trim()
                val verify = ResultVerifierAndConflictDetector.verifyNodeOutput(runningNode, outText, hasToolEvidence)
                if (verify.isVerified) {
                    modelRouter.recordSuccess(provId)
                    history += "Attempt ${idx + 1} succeeded via $provId ($modelId)"
                    val doneNode = runningNode.copy(
                        status = TaskNodeStatus.COMPLETED,
                        assignedProviderId = provId,
                        assignedModelId = modelId,
                        outputText = outText,
                        verificationNotes = verify.notes,
                        retryCount = retryUsed,
                        attemptHistory = history,
                        completedAtMs = System.currentTimeMillis(),
                        updatedAtMs = System.currentTimeMillis()
                    )
                    val msg = AgentMessage(
                        planId = node.planId,
                        fromAgentId = node.agentId,
                        fromAgentName = node.agentName,
                        toAgentId = "central_orchestrator",
                        relatedNodeId = node.nodeId,
                        type = if (node.isVerificationNode) AgentMessageType.REVIEW else AgentMessageType.RESULT,
                        summary = "${node.title} completed via $modelId",
                        payload = outText.take(400)
                    )
                    sharedCtx.postMessage(msg)
                    taskStore?.saveMessage(msg)
                    onNodeChanged(doneNode)
                    return doneNode
                } else {
                    lastError = verify.notes
                }
            } else {
                val errText = attemptRes.exceptionOrNull()?.message ?: "Provider call failed"
                lastError = errText
                val isRateLimit = errText.contains("429") || errText.contains("rate limit", ignoreCase = true)
                modelRouter.recordFailure(provId, errText, isRateLimit = isRateLimit)
            }

            retryUsed++
            history += "Attempt ${idx + 1} failed ($provId/$modelId): ${lastError?.take(90)}"
            if (idx < attempts.lastIndex && idx <= node.maxRetries) {
                val nextPair = attempts[idx + 1]
                val retryMsg = AgentMessage(
                    planId = node.planId,
                    fromAgentId = "central_orchestrator",
                    fromAgentName = "Central Orchestrator",
                    toAgentId = node.agentId,
                    relatedNodeId = node.nodeId,
                    type = AgentMessageType.RETRY,
                    summary = "Retrying via fallback ${nextPair.first} (${nextPair.second})"
                )
                sharedCtx.postMessage(retryMsg)
                taskStore?.saveMessage(retryMsg)
                onNodeChanged(
                    runningNode.copy(
                        assignedProviderId = nextPair.first,
                        assignedModelId = nextPair.second,
                        retryCount = retryUsed,
                        attemptHistory = history,
                        updatedAtMs = System.currentTimeMillis()
                    )
                )
            }
        }

        val failedNode = runningNode.copy(
            status = TaskNodeStatus.FAILED,
            errorMessage = lastError ?: "All configured models failed.",
            verificationNotes = "Failed after $retryUsed attempt(s).",
            retryCount = retryUsed,
            attemptHistory = history,
            completedAtMs = System.currentTimeMillis(),
            updatedAtMs = System.currentTimeMillis()
        )
        val errMsg = AgentMessage(
            planId = node.planId,
            fromAgentId = node.agentId,
            fromAgentName = node.agentName,
            toAgentId = "central_orchestrator",
            relatedNodeId = node.nodeId,
            type = AgentMessageType.ERROR,
            summary = "Failed: ${failedNode.errorMessage?.take(100)}"
        )
        sharedCtx.postMessage(errMsg)
        taskStore?.saveMessage(errMsg)
        onNodeChanged(failedNode)
        return failedNode
    }

    private suspend fun invokeModel(
        req: ModelInvocationRequest,
        providerStates: List<ProviderRuntimeState>,
        apiKeysByProvider: Map<String, String>
    ): Result<String> {
        customModelInvoker?.let { return it(req, providerStates, apiKeysByProvider) }
        val engine = multiProviderEngine
            ?: return Result.failure(IllegalStateException("No AI engine configured."))
        return try {
            val memories = if (req.allowMemory && memoryRepository != null && req.objectiveForMemory.isNotBlank()) {
                memoryRepository.getApprovedMemoriesSync().take(4).map {
                    "[${it.category}] ${it.keyLabel}: ${memoryRepository.decryptMemoryValue(it)}"
                }
            } else emptyList()
            val (text, _) = engine.executeOrchestratedChat(
                mode = ResponseOrchestrationMode.FAST,
                userMessage = "${req.systemRolePrompt}\n\n${req.userPrompt}",
                userName = "Arman",
                preferredLanguage = "auto",
                historyPairs = emptyList(),
                approvedMemories = memories,
                availableStates = providerStates,
                apiKeysByProvider = apiKeysByProvider,
                defaultProviderId = req.providerId,
                speedMode = "balanced",
                preferredGeminiModel = if (req.providerId == "firebase_gemini") req.modelId else com.example.data.ai.NyvoraAiClient.PRIMARY_MODEL,
                communicationStyle = "balanced",
                humorLevel = 0.2f,
                emotionIntensity = 0.3f,
                responseLength = "balanced",
                onChunk = {}
            )
            if (text.isBlank()) Result.failure(IllegalStateException("Model returned empty response."))
            else Result.success(text)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            Log.e("UniversalExecEngine", "Model invocation failed", e)
            Result.failure(e)
        }
    }

    private fun publishSnapshot(snapshot: WorkspaceRunSnapshot) {
        _activeRun.value = snapshot
        val updatedHistory = listOf(snapshot) + _runHistory.value.filterNot { it.planId == snapshot.planId }
        _runHistory.value = updatedHistory.take(40)
    }
}
