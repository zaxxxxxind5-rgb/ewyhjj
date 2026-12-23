package com.example.domain.orchestration

import com.example.core.database.AgentMessageEntity
import com.example.core.database.OrchestrationDao
import com.example.core.database.OrchestrationNodeEntity
import com.example.core.database.OrchestrationRunEntity
import org.json.JSONArray
import org.json.JSONObject

/**
 * Persistence and crash-recovery repository for universal multi-agent runs,
 * task DAG nodes, collaboration messages, decisions, and conflict reports.
 */
class UniversalTaskStore(
    private val dao: OrchestrationDao
) {
    suspend fun saveSnapshot(snapshot: WorkspaceRunSnapshot) {
        dao.upsertRun(
            OrchestrationRunEntity(
                planId = snapshot.planId,
                objective = snapshot.objective,
                complexity = snapshot.complexity.name,
                expectedDeliverable = snapshot.expectedDeliverable,
                rationale = snapshot.rationale,
                usedDirectPath = snapshot.usedDirectPath,
                overallStatus = snapshot.overallStatus.name,
                finalDeliverable = snapshot.finalDeliverable.take(12_000),
                verificationSummary = snapshot.verificationSummary.take(1_200),
                decisionsJson = serializeDecisions(snapshot.decisions),
                conflictsJson = serializeConflicts(snapshot.conflicts),
                createdAtMs = snapshot.createdAtMs,
                updatedAtMs = snapshot.updatedAtMs,
                completedAtMs = snapshot.completedAtMs
            )
        )
        dao.upsertNodes(snapshot.nodes.map { it.toEntity() })
    }

    suspend fun saveNode(node: TaskNode) {
        dao.upsertNode(node.toEntity())
    }

    suspend fun saveMessage(message: AgentMessage) {
        dao.insertMessage(
            AgentMessageEntity(
                id = message.id,
                planId = message.planId,
                fromAgentId = message.fromAgentId,
                fromAgentName = message.fromAgentName,
                toAgentId = message.toAgentId,
                relatedNodeId = message.relatedNodeId,
                type = message.type.name,
                summary = message.summary.take(500),
                payload = message.payload.take(2_500),
                timestampMs = message.timestampMs
            )
        )
    }

    suspend fun loadRun(planId: String, markRecovered: Boolean = false): WorkspaceRunSnapshot? {
        val run = dao.getRunById(planId) ?: return null
        val nodes = dao.getNodesForRun(planId).map { it.toModel() }
        val msgs = dao.getMessagesForRun(planId).map { it.toModel() }
        return buildSnapshot(run, nodes, msgs, markRecovered)
    }

    suspend fun loadRecentRuns(): List<WorkspaceRunSnapshot> {
        return dao.getRecentRunsSync().map { run ->
            val nodes = dao.getNodesForRun(run.planId).map { it.toModel() }
            val msgs = dao.getMessagesForRun(run.planId).map { it.toModel() }
            buildSnapshot(run, nodes, msgs, isRecovered = false)
        }
    }

    /**
     * Loads unfinished runs interrupted by app closure/process death, preserving every
     * COMPLETED node so resumed execution never duplicates already-finished work.
     */
    suspend fun loadUnfinishedRunsForRecovery(): List<WorkspaceRunSnapshot> {
        return dao.getUnfinishedRuns().map { run ->
            val nodes = dao.getNodesForRun(run.planId).map { entity ->
                val model = entity.toModel()
                if (model.status == TaskNodeStatus.RUNNING || model.status == TaskNodeStatus.PLANNING || model.status == TaskNodeStatus.REVIEWING) {
                    model.copy(
                        status = TaskNodeStatus.WAITING,
                        attemptHistory = model.attemptHistory + "Recovered unfinished task after app interruption."
                    )
                } else {
                    model
                }
            }
            val msgs = dao.getMessagesForRun(run.planId).map { it.toModel() }
            buildSnapshot(run, nodes, msgs, isRecovered = true)
        }
    }

    suspend fun deleteRun(planId: String) {
        dao.deleteMessagesForRun(planId)
        dao.deleteNodesForRun(planId)
        dao.deleteRunById(planId)
    }

    private fun buildSnapshot(
        run: OrchestrationRunEntity,
        nodes: List<TaskNode>,
        messages: List<AgentMessage>,
        isRecovered: Boolean
    ): WorkspaceRunSnapshot = WorkspaceRunSnapshot(
        planId = run.planId,
        objective = run.objective,
        complexity = TaskComplexity.entries.firstOrNull { it.name == run.complexity } ?: TaskComplexity.STANDARD,
        expectedDeliverable = run.expectedDeliverable,
        rationale = run.rationale,
        usedDirectPath = run.usedDirectPath,
        overallStatus = TaskNodeStatus.fromStored(run.overallStatus),
        nodes = nodes,
        messages = messages,
        decisions = parseDecisions(run.decisionsJson, run.planId),
        conflicts = parseConflicts(run.conflictsJson, run.planId),
        finalDeliverable = run.finalDeliverable,
        verificationSummary = run.verificationSummary,
        createdAtMs = run.createdAtMs,
        updatedAtMs = run.updatedAtMs,
        completedAtMs = run.completedAtMs,
        isRecoveredFromDisk = isRecovered
    )

    private fun TaskNode.toEntity(): OrchestrationNodeEntity = OrchestrationNodeEntity(
        planId = planId,
        nodeId = nodeId,
        title = title,
        objective = objective,
        agentId = agentId,
        agentName = agentName,
        selectionReason = selectionReason,
        requiredToolIdsJson = JSONArray(requiredToolIds).toString(),
        dependsOnJson = JSONArray(dependsOn).toString(),
        priority = priority,
        status = status.name,
        assignedProviderId = assignedProviderId,
        assignedModelId = assignedModelId,
        outputText = outputText.take(8_000),
        verificationNotes = verificationNotes.take(1_000),
        errorMessage = errorMessage?.take(600),
        capabilityBlocker = capabilityBlocker?.take(600),
        retryCount = retryCount,
        maxRetries = maxRetries,
        isVerificationNode = isVerificationNode,
        reusedFromCache = reusedFromCache,
        attemptHistoryJson = JSONArray(attemptHistory).toString(),
        startedAtMs = startedAtMs,
        completedAtMs = completedAtMs,
        updatedAtMs = updatedAtMs
    )

    private fun OrchestrationNodeEntity.toModel(): TaskNode = TaskNode(
        nodeId = nodeId,
        planId = planId,
        title = title,
        objective = objective,
        agentId = agentId,
        agentName = agentName,
        selectionReason = selectionReason,
        requiredToolIds = parseStringList(requiredToolIdsJson),
        dependsOn = parseStringList(dependsOnJson),
        priority = priority,
        status = TaskNodeStatus.fromStored(status),
        assignedProviderId = assignedProviderId,
        assignedModelId = assignedModelId,
        outputText = outputText,
        verificationNotes = verificationNotes,
        errorMessage = errorMessage,
        capabilityBlocker = capabilityBlocker,
        retryCount = retryCount,
        maxRetries = maxRetries,
        isVerificationNode = isVerificationNode,
        reusedFromCache = reusedFromCache,
        attemptHistory = parseStringList(attemptHistoryJson),
        startedAtMs = startedAtMs,
        completedAtMs = completedAtMs,
        updatedAtMs = updatedAtMs
    )

    private fun AgentMessageEntity.toModel(): AgentMessage = AgentMessage(
        id = id,
        planId = planId,
        fromAgentId = fromAgentId,
        fromAgentName = fromAgentName,
        toAgentId = toAgentId,
        relatedNodeId = relatedNodeId,
        type = AgentMessageType.entries.firstOrNull { it.name == type } ?: AgentMessageType.RESULT,
        summary = summary,
        payload = payload,
        timestampMs = timestampMs
    )

    companion object {
        private fun parseStringList(raw: String): List<String> = runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    arr.optString(i).takeIf { it.isNotBlank() }?.let { add(it) }
                }
            }
        }.getOrDefault(emptyList())

        internal fun serializeDecisions(decisions: List<OrchestratorDecision>): String {
            val arr = JSONArray()
            decisions.forEach { d ->
                arr.put(JSONObject().apply {
                    put("id", d.id)
                    put("stage", d.stage)
                    put("summary", d.summary)
                    put("rationale", d.rationale)
                    put("timestampMs", d.timestampMs)
                })
            }
            return arr.toString()
        }

        internal fun parseDecisions(raw: String, planId: String): List<OrchestratorDecision> = runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    add(
                        OrchestratorDecision(
                            id = o.optString("id"),
                            planId = planId,
                            stage = o.optString("stage"),
                            summary = o.optString("summary"),
                            rationale = o.optString("rationale"),
                            timestampMs = o.optLong("timestampMs", 0L)
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())

        internal fun serializeConflicts(conflicts: List<ConflictReport>): String {
            val arr = JSONArray()
            conflicts.forEach { c ->
                arr.put(JSONObject().apply {
                    put("id", c.id)
                    put("nodeIds", JSONArray(c.nodeIds))
                    put("topic", c.topic)
                    put("claims", JSONArray(c.conflictingClaims))
                    put("resolution", c.resolution)
                    put("evidenceBasis", c.evidenceBasis)
                    put("resolved", c.resolved)
                    put("timestampMs", c.timestampMs)
                })
            }
            return arr.toString()
        }

        internal fun parseConflicts(raw: String, planId: String): List<ConflictReport> = runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    add(
                        ConflictReport(
                            id = o.optString("id"),
                            planId = planId,
                            nodeIds = parseStringList(o.optJSONArray("nodeIds")?.toString() ?: "[]"),
                            topic = o.optString("topic"),
                            conflictingClaims = parseStringList(o.optJSONArray("claims")?.toString() ?: "[]"),
                            resolution = o.optString("resolution"),
                            evidenceBasis = o.optString("evidenceBasis"),
                            resolved = o.optBoolean("resolved", false),
                            timestampMs = o.optLong("timestampMs", 0L)
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }
}
