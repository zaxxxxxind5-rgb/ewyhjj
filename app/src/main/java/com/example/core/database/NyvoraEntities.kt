package com.example.core.database

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "conversation_messages")
data class ConversationMessageEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val sessionId: String,
    val role: String, // "user", "assistant", "system"
    val content: String,
    val detectedLanguage: String = "en",
    val inputSource: String = "text", // "text", "gemini_live", "speech_recognizer", "bubble"
    val linkedTaskId: Long? = null,
    val timestamp: Long = System.currentTimeMillis()
)

@Entity(tableName = "memory_entries")
data class MemoryEntryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val category: String, // "preference", "favorite_app", "contact_alias", "fact", "routine_note"
    val keyLabel: String,
    val valuePayload: String, // May be encrypted via KeystoreCryptoManager if isSensitive = true
    val isSensitive: Boolean = false,
    val userApproved: Boolean = true,
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "task_history")
data class TaskHistoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val userPrompt: String,
    val goalSummary: String,
    val targetAppPackage: String? = null,
    val targetAppName: String? = null,
    val status: String, // "RUNNING", "COMPLETED", "FAILED", "CANCELLED", "NEEDS_CONFIRMATION", "NEEDS_INPUT"
    val stepsJson: String, // JSON array of step descriptions and verification results
    val stepCount: Int = 0,
    val resultSummary: String = "",
    val startedAt: Long = System.currentTimeMillis(),
    val completedAt: Long? = null
)

@Entity(tableName = "api_usage_records")
data class ApiUsageRecordEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val modelName: String,
    val operationType: String, // "chat", "planner", "vision", "live_voice", "tts", "research"
    val statusCode: Int = 200, // 200, 429, 503, 403, 0 (network error)
    val usedFallbackModel: Boolean = false,
    val latencyMs: Long = 0L,
    val promptChars: Int = 0,
    val responseChars: Int = 0,
    val errorMessage: String? = null,
    val timestamp: Long = System.currentTimeMillis()
)

@Entity(tableName = "routines")
data class RoutineEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val triggerPhrase: String,
    val instructionPrompt: String,
    val isEnabled: Boolean = true,
    val lastRunAt: Long? = null,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "download_records")
data class DownloadRecordEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val url: String,
    val fileName: String,
    val localPath: String,
    val mimeType: String = "application/octet-stream",
    val bytesDownloaded: Long = 0L,
    val totalBytes: Long = -1L,
    val status: String, // "QUEUED", "DOWNLOADING", "PAUSED", "COMPLETED", "FAILED", "CANCELLED"
    val errorMessage: String? = null,
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "memory_summaries")
data class MemorySummaryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val sessionId: String,
    val topicTitle: String,
    val summaryText: String,
    val keywords: String = "",
    val messageCount: Int = 0,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "notes")
data class NoteEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val content: String,
    val tag: String = "General",
    val isPinned: Boolean = false,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "reminders")
data class ReminderEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val notes: String = "",
    val dueAtMs: Long? = null,
    val recurrence: String = "NONE", // "NONE", "DAILY", "WEEKLY"
    val priority: String = "MEDIUM", // "LOW", "MEDIUM", "HIGH"
    val isCompleted: Boolean = false,
    val isCancelled: Boolean = false,
    val snoozedUntilMs: Long? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "visual_memories")
data class VisualMemoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val imagePath: String, // Private app storage path under filesDir/visual_memories/
    val caption: String,
    val contextDescription: String = "",
    val tags: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "custom_agents")
data class CustomAgentEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val syncId: String = java.util.UUID.randomUUID().toString(),
    val name: String,
    val description: String,
    val role: String,
    val personality: String = "Helpful, clear, and concise",
    val instructions: String = "",
    val toolsCsv: String = "research,notes,memory",
    val preferredProviderId: String = "firebase_gemini",
    val allowMemoryAccess: Boolean = true,
    val allowTaskExecution: Boolean = false,
    val isEnabled: Boolean = true,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "agent_tasks")
data class AgentTaskEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val syncId: String = java.util.UUID.randomUUID().toString(),
    val agentId: String,
    val agentName: String,
    val parentPlanId: String = "",
    val objective: String,
    val status: String, // "WAITING", "WORKING", "PAUSED", "COMPLETED", "PARTIAL", "WAITING_PERMISSION", "FAILED", "CANCELLED", "UNSUPPORTED"
    val progress: Float = 0f,
    val planStepsJson: String = "[]",
    val completedStepsJson: String = "[]",
    val pendingStepsJson: String = "[]",
    val toolResultsJson: String = "[]",
    val errorsJson: String = "[]",
    val verificationSummary: String = "",
    val resultSummary: String = "",
    val retryCount: Int = 0,
    val requiresConfirmation: Boolean = false,
    val startedAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    val completedAt: Long? = null
)

@Entity(tableName = "orchestration_runs")
data class OrchestrationRunEntity(
    @PrimaryKey val planId: String,
    val objective: String,
    val complexity: String,
    val expectedDeliverable: String,
    val rationale: String,
    val usedDirectPath: Boolean,
    val overallStatus: String,
    val finalDeliverable: String = "",
    val verificationSummary: String = "",
    val decisionsJson: String = "[]",
    val conflictsJson: String = "[]",
    val createdAtMs: Long = System.currentTimeMillis(),
    val updatedAtMs: Long = System.currentTimeMillis(),
    val completedAtMs: Long? = null
)

@Entity(
    tableName = "orchestration_nodes",
    primaryKeys = ["planId", "nodeId"]
)
data class OrchestrationNodeEntity(
    val planId: String,
    val nodeId: String,
    val title: String,
    val objective: String,
    val agentId: String,
    val agentName: String,
    val selectionReason: String,
    val requiredToolIdsJson: String = "[]",
    val dependsOnJson: String = "[]",
    val priority: Int = 5,
    val status: String,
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
    val attemptHistoryJson: String = "[]",
    val startedAtMs: Long? = null,
    val completedAtMs: Long? = null,
    val updatedAtMs: Long = System.currentTimeMillis()
)

@Entity(tableName = "agent_messages")
data class AgentMessageEntity(
    @PrimaryKey val id: String,
    val planId: String,
    val fromAgentId: String,
    val fromAgentName: String,
    val toAgentId: String,
    val relatedNodeId: String = "",
    val type: String,
    val summary: String,
    val payload: String = "",
    val timestampMs: Long = System.currentTimeMillis()
)


