package com.example.domain.orchestration

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Thread-safe shared collaboration workspace scoped to a single orchestrated execution plan.
 * Enables structured agent-to-agent messages, dependency output handoffs, decision logging,
 * conflict tracking, and safe reusable-result caching to avoid duplicate API calls.
 */
class SharedTaskContext(
    val planId: String,
    val originalObjective: String
) {
    private val sharedFacts = ConcurrentHashMap<String, String>()
    private val completedNodeOutputs = ConcurrentHashMap<String, String>()
    private val nodeMetaById = ConcurrentHashMap<String, TaskNode>()
    private val resultCache = ConcurrentHashMap<String, String>()
    private val messagesLog = CopyOnWriteArrayList<AgentMessage>()
    private val decisionsLog = CopyOnWriteArrayList<OrchestratorDecision>()
    private val conflictsLog = CopyOnWriteArrayList<ConflictReport>()

    fun putFact(key: String, value: String) {
        if (key.isNotBlank() && value.isNotBlank()) sharedFacts[key] = value
    }

    fun getFact(key: String): String? = sharedFacts[key]

    fun snapshotFacts(): Map<String, String> = HashMap(sharedFacts)

    fun recordNodeUpdate(node: TaskNode) {
        nodeMetaById[node.nodeId] = node
        if (node.status == TaskNodeStatus.COMPLETED && node.outputText.isNotBlank()) {
            completedNodeOutputs[node.nodeId] = node.outputText
            val cacheKey = cacheKeyFor(node.agentId, node.objective)
            resultCache[cacheKey] = node.outputText
        }
    }

    fun getCompletedOutput(nodeId: String): String? = completedNodeOutputs[nodeId]

    fun findReusableResult(agentId: String, objective: String): String? =
        resultCache[cacheKeyFor(agentId, objective)]

    fun postMessage(message: AgentMessage) {
        messagesLog.add(message)
    }

    fun recordDecision(stage: String, summary: String, rationale: String) {
        decisionsLog.add(
            OrchestratorDecision(
                planId = planId,
                stage = stage,
                summary = summary,
                rationale = rationale
            )
        )
    }

    fun recordConflicts(conflicts: List<ConflictReport>) {
        if (conflicts.isEmpty()) return
        conflictsLog.addAll(conflicts)
    }

    fun replaceConflicts(conflicts: List<ConflictReport>) {
        conflictsLog.clear()
        conflictsLog.addAll(conflicts)
    }

    fun snapshotMessages(): List<AgentMessage> = messagesLog.toList()
    fun snapshotDecisions(): List<OrchestratorDecision> = decisionsLog.toList()
    fun snapshotConflicts(): List<ConflictReport> = conflictsLog.toList()

    /**
     * Builds the structured collaboration context passed to a dependent agent, including
     * exact outputs from prerequisite nodes and relevant inter-agent handoff messages.
     */
    fun buildUpstreamContextFor(node: TaskNode): String = buildString {
        if (node.dependsOn.isNotEmpty()) {
            appendLine("UPSTREAM DEPENDENCY OUTPUTS:")
            node.dependsOn.forEach { depId ->
                val depNode = nodeMetaById[depId]
                val depOut = completedNodeOutputs[depId]
                if (!depOut.isNullOrBlank()) {
                    appendLine("- [${depNode?.agentName ?: depId} | ${depNode?.title ?: depId}]:")
                    appendLine(depOut.take(1800))
                } else if (depNode != null) {
                    appendLine("- [${depNode.agentName} | ${depNode.title}] (${depNode.status.label}): ${depNode.errorMessage ?: depNode.capabilityBlocker ?: "No output produced."}")
                }
            }
        }

        val relevantMsgs = messagesLog.filter {
            it.toAgentId == node.agentId || it.relatedNodeId in node.dependsOn || it.relatedNodeId == node.nodeId
        }.takeLast(6)
        if (relevantMsgs.isNotEmpty()) {
            appendLine()
            appendLine("RELEVANT COLLABORATION MESSAGES:")
            relevantMsgs.forEach { msg ->
                appendLine("- [${msg.type.label}] ${msg.fromAgentName}: ${msg.summary}")
            }
        }

        if (sharedFacts.isNotEmpty()) {
            appendLine()
            appendLine("SHARED VERIFIED FACTS:")
            sharedFacts.entries.take(8).forEach { (k, v) ->
                appendLine("- $k: ${v.take(300)}")
            }
        }
    }.trim()

    companion object {
        internal fun cacheKeyFor(agentId: String, objective: String): String {
            val normalized = objective.lowercase().replace(Regex("\\s+"), " ").trim()
            return "$agentId::${normalized.hashCode()}"
        }
    }
}
