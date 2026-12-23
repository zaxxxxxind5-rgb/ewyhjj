package com.example.domain.orchestration

import java.util.UUID

/**
 * Execution lifecycle states shown honestly inside the Live Agent Workspace.
 */
enum class TaskNodeStatus(val label: String) {
    WAITING("Waiting"),
    PLANNING("Planning"),
    RUNNING("Running"),
    REVIEWING("Reviewing"),
    COMPLETED("Completed"),
    FAILED("Failed"),
    CANCELLED("Cancelled"),
    BLOCKED("Blocked");

    val isTerminal: Boolean
        get() = this == COMPLETED || this == FAILED || this == CANCELLED || this == BLOCKED

    val isActive: Boolean
        get() = this == PLANNING || this == RUNNING || this == REVIEWING

    companion object {
        fun fromStored(raw: String): TaskNodeStatus =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: WAITING
    }
}

enum class TaskComplexity(val label: String, val description: String) {
    DIRECT("Direct", "Single-step execution with zero multi-agent overhead"),
    STANDARD("Standard", "2–3 specialist agents collaborating"),
    COMPLEX("Complex", "4–7 specialist agents running in dependency waves"),
    DEEP("Deep", "8+ specialist agents with parallel waves and verification")
}

enum class SpecialistCapabilityTier(val label: String) {
    AVAILABLE("Available"),
    PERMISSION_REQUIRED("Permission Required"),
    API_KEY_REQUIRED("API Key Required"),
    UNAVAILABLE_ON_DEVICE("Unavailable on Device")
}

enum class AgentMessageType(val label: String) {
    HANDOFF("Handoff"),
    RESULT("Result"),
    CONFLICT("Conflict"),
    RETRY("Retry"),
    REVIEW("Review"),
    DECISION("Decision"),
    ERROR("Error")
}

/**
 * Declares a real executable tool capability inside NYVORA's Tool Registry.
 * Unconfigured or OS-restricted capabilities must report their exact tier honestly.
 */
data class ToolSpec(
    val id: String,
    val displayName: String,
    val description: String,
    val capabilityTier: SpecialistCapabilityTier = SpecialistCapabilityTier.AVAILABLE,
    val requirementNote: String = "",
    val requiredPermissions: List<String> = emptyList(),
    val inputFormat: String = "Natural-language task prompt",
    val outputFormat: String = "Structured text result",
    val executionHandler: String = "UniversalExecutionEngine",
    val errorBehavior: String = "Reports error honestly and retries or escalates"
)

data class SpecialistAgentSpec(
    val id: String,
    val name: String,
    val category: String,
    val role: String,
    val description: String,
    val responsibilities: List<String>,
    val toolIds: List<String>,
    val inputsDescription: String,
    val outputsDescription: String,
    val instructions: String,
    val personality: String = "Accurate, structured, and transparent",
    val capabilityTier: SpecialistCapabilityTier = SpecialistCapabilityTier.AVAILABLE,
    val requirementNote: String = "",
    val preferredCategoryKey: String = "reasoning", // fast, reasoning, coding, research, vision, audio, document
    val allowMemoryAccess: Boolean = true,
    val isDynamic: Boolean = false
)

/**
 * Single node in the Orchestrator's dependency DAG.
 */
data class TaskNode(
    val nodeId: String = "node_${UUID.randomUUID().toString().take(6)}",
    val planId: String,
    val title: String,
    val objective: String,
    val agentId: String,
    val agentName: String,
    val selectionReason: String,
    val requiredToolIds: List<String> = emptyList(),
    val dependsOn: List<String> = emptyList(),
    val priority: Int = 5, // 1 (lowest) .. 10 (highest)
    val status: TaskNodeStatus = TaskNodeStatus.WAITING,
    val assignedProviderId: String = "",
    val assignedModelId: String = "",
    val outputText: String = "",
    val verificationNotes: String = "",
    val errorMessage: String? = null,
    val capabilityBlocker: String? = null,
    val retryCount: Int = 0,
    val maxRetries: Int = 1,
    val isVerificationNode: Boolean = false,
    val reusedFromCache: Boolean = false,
    val attemptHistory: List<String> = emptyList(),
    val startedAtMs: Long? = null,
    val completedAtMs: Long? = null,
    val updatedAtMs: Long = System.currentTimeMillis()
)

data class AgentMessage(
    val id: String = UUID.randomUUID().toString(),
    val planId: String,
    val fromAgentId: String,
    val fromAgentName: String,
    val toAgentId: String,
    val relatedNodeId: String = "",
    val type: AgentMessageType,
    val summary: String,
    val payload: String = "",
    val timestampMs: Long = System.currentTimeMillis()
)

data class OrchestratorDecision(
    val id: String = UUID.randomUUID().toString(),
    val planId: String,
    val stage: String,
    val summary: String,
    val rationale: String,
    val timestampMs: Long = System.currentTimeMillis()
)

data class ConflictReport(
    val id: String = UUID.randomUUID().toString(),
    val planId: String,
    val nodeIds: List<String>,
    val topic: String,
    val conflictingClaims: List<String>,
    val resolution: String,
    val evidenceBasis: String,
    val resolved: Boolean = false,
    val timestampMs: Long = System.currentTimeMillis()
)

data class ExecutionPlan(
    val planId: String = "uplan_${UUID.randomUUID().toString().take(8)}",
    val objective: String,
    val complexity: TaskComplexity,
    val expectedDeliverable: String,
    val rationale: String,
    val nodes: List<TaskNode>,
    val dynamicAgentsCreated: List<SpecialistAgentSpec> = emptyList(),
    val usedDirectPath: Boolean = false,
    val createdAtMs: Long = System.currentTimeMillis()
)

/**
 * Real-time UI state snapshot representing one orchestrated run.
 * Progress fraction is strictly derived from actual completed/terminal node counts — never faked.
 */
data class WorkspaceRunSnapshot(
    val planId: String,
    val objective: String,
    val complexity: TaskComplexity,
    val expectedDeliverable: String,
    val rationale: String,
    val usedDirectPath: Boolean,
    val overallStatus: TaskNodeStatus,
    val nodes: List<TaskNode>,
    val messages: List<AgentMessage>,
    val decisions: List<OrchestratorDecision>,
    val conflicts: List<ConflictReport>,
    val finalDeliverable: String = "",
    val verificationSummary: String = "",
    val createdAtMs: Long = System.currentTimeMillis(),
    val updatedAtMs: Long = System.currentTimeMillis(),
    val completedAtMs: Long? = null,
    val isRecoveredFromDisk: Boolean = false
) {
    val totalCount: Int get() = nodes.size
    val completedCount: Int get() = nodes.count { it.status == TaskNodeStatus.COMPLETED }
    val failedCount: Int get() = nodes.count { it.status == TaskNodeStatus.FAILED }
    val blockedCount: Int get() = nodes.count { it.status == TaskNodeStatus.BLOCKED }
    val runningCount: Int get() = nodes.count { it.status.isActive }
    val pendingCount: Int get() = nodes.count { it.status == TaskNodeStatus.WAITING }
    val terminalCount: Int get() = nodes.count { it.status.isTerminal }

    /** Exact ratio of finished nodes to total nodes (0f when empty). */
    val realProgressFraction: Float
        get() = if (totalCount == 0) 0f else (terminalCount.toFloat() / totalCount.toFloat()).coerceIn(0f, 1f)

    val canResume: Boolean
        get() = !overallStatus.isTerminal || nodes.any {
            it.status == TaskNodeStatus.WAITING || it.status == TaskNodeStatus.PLANNING || it.status == TaskNodeStatus.RUNNING
        }

    val canRetryFailed: Boolean
        get() = nodes.any { it.status == TaskNodeStatus.FAILED }
}
