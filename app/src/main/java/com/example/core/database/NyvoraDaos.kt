package com.example.core.database

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface ConversationDao {
    @Query("SELECT * FROM conversation_messages ORDER BY timestamp ASC")
    fun observeAllMessages(): Flow<List<ConversationMessageEntity>>

    @Query("SELECT * FROM conversation_messages WHERE id = :id LIMIT 1")
    suspend fun getMessageById(id: Long): ConversationMessageEntity?

    @Query("SELECT * FROM conversation_messages ORDER BY timestamp DESC LIMIT :limit")
    suspend fun getRecentMessages(limit: Int = 24): List<ConversationMessageEntity>

    @Query("SELECT * FROM conversation_messages ORDER BY timestamp DESC")
    suspend fun getAllMessagesDesc(): List<ConversationMessageEntity>

    @Query("SELECT * FROM conversation_messages WHERE LOWER(content) LIKE '%' || LOWER(:keyword) || '%' ORDER BY timestamp DESC LIMIT :limit")
    suspend fun searchMessagesByKeyword(keyword: String, limit: Int = 50): List<ConversationMessageEntity>

    @Query("SELECT * FROM conversation_messages WHERE timestamp BETWEEN :startMs AND :endMs ORDER BY timestamp ASC")
    suspend fun getMessagesInDateRange(startMs: Long, endMs: Long): List<ConversationMessageEntity>

    @Query("SELECT * FROM conversation_messages WHERE sessionId = :sessionId ORDER BY timestamp ASC")
    suspend fun getMessagesForSession(sessionId: String): List<ConversationMessageEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertMessage(message: ConversationMessageEntity): Long

    @Query("DELETE FROM conversation_messages")
    suspend fun clearAll()
}

@Dao
interface MemoryDao {
    @Query("SELECT * FROM memory_entries ORDER BY updatedAt DESC")
    fun observeAllMemories(): Flow<List<MemoryEntryEntity>>

    @Query("SELECT * FROM memory_entries WHERE id = :id LIMIT 1")
    suspend fun getMemoryById(id: Long): MemoryEntryEntity?

    @Query("SELECT * FROM memory_entries WHERE userApproved = 1 ORDER BY updatedAt DESC")
    suspend fun getApprovedMemories(): List<MemoryEntryEntity>

    @Query("SELECT * FROM memory_entries WHERE userApproved = 1 AND (LOWER(keyLabel) LIKE '%' || LOWER(:query) || '%' OR LOWER(valuePayload) LIKE '%' || LOWER(:query) || '%' OR LOWER(category) LIKE '%' || LOWER(:query) || '%') ORDER BY updatedAt DESC")
    suspend fun searchMemories(query: String): List<MemoryEntryEntity>

    @Query("SELECT * FROM memory_entries WHERE LOWER(keyLabel) = LOWER(:keyLabel) LIMIT 1")
    suspend fun findByKeyLabel(keyLabel: String): MemoryEntryEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMemory(entry: MemoryEntryEntity): Long

    @Update
    suspend fun updateMemory(entry: MemoryEntryEntity)

    @Query("DELETE FROM memory_entries WHERE id = :id")
    suspend fun deleteMemoryById(id: Long)

    @Query("DELETE FROM memory_entries")
    suspend fun clearAllMemories()
}

@Dao
interface TaskHistoryDao {
    @Query("SELECT * FROM task_history ORDER BY startedAt DESC")
    fun observeAllTasks(): Flow<List<TaskHistoryEntity>>

    @Query("SELECT * FROM task_history ORDER BY startedAt DESC LIMIT :limit")
    fun observeRecentTasks(limit: Int = 10): Flow<List<TaskHistoryEntity>>

    @Query("SELECT * FROM task_history WHERE id = :id LIMIT 1")
    suspend fun getTaskById(id: Long): TaskHistoryEntity?

    @Query("SELECT * FROM task_history ORDER BY startedAt DESC LIMIT :limit")
    suspend fun getRecentTasksSync(limit: Int = 30): List<TaskHistoryEntity>

    @Query("SELECT * FROM task_history WHERE LOWER(userPrompt) LIKE '%' || LOWER(:keyword) || '%' OR LOWER(goalSummary) LIKE '%' || LOWER(:keyword) || '%' OR LOWER(resultSummary) LIKE '%' || LOWER(:keyword) || '%' ORDER BY startedAt DESC LIMIT :limit")
    suspend fun searchTasks(keyword: String, limit: Int = 30): List<TaskHistoryEntity>

    @Query("SELECT * FROM task_history WHERE startedAt BETWEEN :startMs AND :endMs ORDER BY startedAt DESC")
    suspend fun getTasksInDateRange(startMs: Long, endMs: Long): List<TaskHistoryEntity>

    @Query("SELECT * FROM task_history WHERE status IN ('RUNNING', 'NEEDS_CONFIRMATION', 'WAITING_FOR_PERMISSION', 'CONTINUING_TASK', 'OPENING_APP', 'WAITING_FOR_APP', 'EXECUTING', 'EXECUTING_ACTION', 'IDENTIFYING_UI', 'VERIFYING_RESULT') ORDER BY startedAt DESC LIMIT 1")
    suspend fun findLatestUnfinishedTask(): TaskHistoryEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertTask(task: TaskHistoryEntity): Long

    @Update
    suspend fun updateTask(task: TaskHistoryEntity)

    @Query("DELETE FROM task_history")
    suspend fun clearTasks()
}

@Dao
interface MemorySummaryDao {
    @Query("SELECT * FROM memory_summaries ORDER BY updatedAt DESC")
    fun observeSummaries(): Flow<List<MemorySummaryEntity>>

    @Query("SELECT * FROM memory_summaries ORDER BY updatedAt DESC LIMIT :limit")
    suspend fun getRecentSummaries(limit: Int = 30): List<MemorySummaryEntity>

    @Query("SELECT * FROM memory_summaries WHERE LOWER(topicTitle) LIKE '%' || LOWER(:keyword) || '%' OR LOWER(summaryText) LIKE '%' || LOWER(:keyword) || '%' OR LOWER(keywords) LIKE '%' || LOWER(:keyword) || '%' ORDER BY updatedAt DESC")
    suspend fun searchSummaries(keyword: String): List<MemorySummaryEntity>

    @Query("SELECT * FROM memory_summaries WHERE sessionId = :sessionId LIMIT 1")
    suspend fun getBySessionId(sessionId: String): MemorySummaryEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSummary(summary: MemorySummaryEntity): Long

    @Query("DELETE FROM memory_summaries WHERE id = :id")
    suspend fun deleteSummaryById(id: Long)

    @Query("DELETE FROM memory_summaries")
    suspend fun clearAllSummaries()
}

@Dao
interface ApiUsageDao {
    @Query("SELECT * FROM api_usage_records ORDER BY timestamp DESC LIMIT 100")
    fun observeRecentUsage(): Flow<List<ApiUsageRecordEntity>>

    @Query("SELECT COUNT(*) FROM api_usage_records WHERE timestamp >= :sinceMs")
    fun observeRequestCountSince(sinceMs: Long): Flow<Int>

    @Query("SELECT COUNT(*) FROM api_usage_records WHERE statusCode = 429 AND timestamp >= :sinceMs")
    fun observeRateLimitCountSince(sinceMs: Long): Flow<Int>

    @Insert
    suspend fun insertUsage(record: ApiUsageRecordEntity)

    @Query("DELETE FROM api_usage_records")
    suspend fun clearUsage()
}

@Dao
interface RoutineDao {
    @Query("SELECT * FROM routines ORDER BY createdAt DESC")
    fun observeAllRoutines(): Flow<List<RoutineEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertRoutine(routine: RoutineEntity): Long

    @Query("DELETE FROM routines WHERE id = :id")
    suspend fun deleteRoutine(id: Long)
}

@Dao
interface DownloadDao {
    @Query("SELECT * FROM download_records ORDER BY updatedAt DESC")
    fun observeDownloads(): Flow<List<DownloadRecordEntity>>

    @Query("SELECT * FROM download_records WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): DownloadRecordEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertDownload(record: DownloadRecordEntity): Long

    @Update
    suspend fun updateDownload(record: DownloadRecordEntity)

    @Query("DELETE FROM download_records WHERE id = :id")
    suspend fun deleteDownload(id: Long)
}

@Dao
interface NoteDao {
    @Query("SELECT * FROM notes ORDER BY isPinned DESC, updatedAt DESC")
    fun observeAllNotes(): Flow<List<NoteEntity>>

    @Query("SELECT * FROM notes WHERE id = :id LIMIT 1")
    suspend fun getNoteById(id: Long): NoteEntity?

    @Query("SELECT * FROM notes WHERE LOWER(title) LIKE '%' || LOWER(:query) || '%' OR LOWER(content) LIKE '%' || LOWER(:query) || '%' OR LOWER(tag) LIKE '%' || LOWER(:query) || '%' ORDER BY isPinned DESC, updatedAt DESC")
    suspend fun searchNotes(query: String): List<NoteEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertNote(note: NoteEntity): Long

    @Query("DELETE FROM notes WHERE id = :id")
    suspend fun deleteNoteById(id: Long)
}

@Dao
interface ReminderDao {
    @Query("SELECT * FROM reminders WHERE isCancelled = 0 ORDER BY isCompleted ASC, CASE WHEN dueAtMs IS NULL THEN 1 ELSE 0 END, dueAtMs ASC, updatedAt DESC")
    fun observeActiveReminders(): Flow<List<ReminderEntity>>

    @Query("SELECT * FROM reminders ORDER BY updatedAt DESC")
    fun observeAllReminders(): Flow<List<ReminderEntity>>

    @Query("SELECT * FROM reminders WHERE id = :id LIMIT 1")
    suspend fun getReminderById(id: Long): ReminderEntity?

    @Query("SELECT * FROM reminders WHERE isCompleted = 0 AND isCancelled = 0 AND dueAtMs IS NOT NULL AND dueAtMs <= :beforeMs ORDER BY dueAtMs ASC")
    suspend fun getDueReminders(beforeMs: Long): List<ReminderEntity>

    @Query("SELECT * FROM reminders WHERE LOWER(title) LIKE '%' || LOWER(:query) || '%' OR LOWER(notes) LIKE '%' || LOWER(:query) || '%' ORDER BY updatedAt DESC")
    suspend fun searchReminders(query: String): List<ReminderEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertReminder(reminder: ReminderEntity): Long

    @Update
    suspend fun updateReminder(reminder: ReminderEntity)

    @Query("DELETE FROM reminders WHERE id = :id")
    suspend fun deleteReminderById(id: Long)
}

@Dao
interface VisualMemoryDao {
    @Query("SELECT * FROM visual_memories ORDER BY updatedAt DESC")
    fun observeAllVisualMemories(): Flow<List<VisualMemoryEntity>>

    @Query("SELECT * FROM visual_memories WHERE id = :id LIMIT 1")
    suspend fun getVisualMemoryById(id: Long): VisualMemoryEntity?

    @Query("SELECT * FROM visual_memories WHERE LOWER(caption) LIKE '%' || LOWER(:query) || '%' OR LOWER(contextDescription) LIKE '%' || LOWER(:query) || '%' OR LOWER(tags) LIKE '%' || LOWER(:query) || '%' ORDER BY updatedAt DESC")
    suspend fun searchVisualMemories(query: String): List<VisualMemoryEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertVisualMemory(memory: VisualMemoryEntity): Long

    @Query("DELETE FROM visual_memories WHERE id = :id")
    suspend fun deleteVisualMemoryById(id: Long)
}

@Dao
interface CustomAgentDao {
    @Query("SELECT * FROM custom_agents ORDER BY updatedAt DESC")
    fun observeAll(): Flow<List<CustomAgentEntity>>

    @Query("SELECT * FROM custom_agents ORDER BY updatedAt DESC")
    suspend fun getAllSync(): List<CustomAgentEntity>

    @Query("SELECT * FROM custom_agents WHERE syncId = :syncId LIMIT 1")
    suspend fun getBySyncId(syncId: String): CustomAgentEntity?

    @Query("SELECT * FROM custom_agents WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): CustomAgentEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(agent: CustomAgentEntity): Long

    @Query("DELETE FROM custom_agents WHERE id = :id")
    suspend fun deleteById(id: Long)
}

@Dao
interface AgentTaskDao {
    @Query("SELECT * FROM agent_tasks ORDER BY updatedAt DESC LIMIT 120")
    fun observeRecent(): Flow<List<AgentTaskEntity>>

    @Query("SELECT * FROM agent_tasks WHERE agentId = :agentId ORDER BY updatedAt DESC LIMIT 40")
    fun observeForAgent(agentId: String): Flow<List<AgentTaskEntity>>

    @Query("SELECT * FROM agent_tasks ORDER BY updatedAt DESC LIMIT 100")
    suspend fun getAllSync(): List<AgentTaskEntity>

    @Query("SELECT * FROM agent_tasks WHERE syncId = :syncId LIMIT 1")
    suspend fun getBySyncId(syncId: String): AgentTaskEntity?

    @Query("SELECT * FROM agent_tasks WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): AgentTaskEntity?

    @Query("SELECT * FROM agent_tasks WHERE status IN ('WORKING', 'PAUSED', 'WAITING', 'WAITING_PERMISSION') ORDER BY updatedAt DESC LIMIT 20")
    suspend fun getResumableTasks(): List<AgentTaskEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(task: AgentTaskEntity): Long

    @Query("DELETE FROM agent_tasks WHERE id = :id")
    suspend fun deleteById(id: Long)
}

@Dao
interface OrchestrationDao {
    @Query("SELECT * FROM orchestration_runs ORDER BY updatedAtMs DESC LIMIT 40")
    fun observeRuns(): Flow<List<OrchestrationRunEntity>>

    @Query("SELECT * FROM orchestration_runs ORDER BY updatedAtMs DESC LIMIT 40")
    suspend fun getRecentRunsSync(): List<OrchestrationRunEntity>

    @Query("SELECT * FROM orchestration_runs WHERE planId = :planId LIMIT 1")
    suspend fun getRunById(planId: String): OrchestrationRunEntity?

    @Query("SELECT * FROM orchestration_runs WHERE overallStatus IN ('PLANNING', 'RUNNING', 'REVIEWING', 'WAITING') ORDER BY updatedAtMs DESC LIMIT 15")
    suspend fun getUnfinishedRuns(): List<OrchestrationRunEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertRun(run: OrchestrationRunEntity)

    @Query("SELECT * FROM orchestration_nodes WHERE planId = :planId ORDER BY priority DESC, nodeId ASC")
    suspend fun getNodesForRun(planId: String): List<OrchestrationNodeEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertNode(node: OrchestrationNodeEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertNodes(nodes: List<OrchestrationNodeEntity>)

    @Query("SELECT * FROM agent_messages WHERE planId = :planId ORDER BY timestampMs ASC LIMIT 200")
    suspend fun getMessagesForRun(planId: String): List<AgentMessageEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertMessage(message: AgentMessageEntity)

    @Query("DELETE FROM agent_messages WHERE planId = :planId")
    suspend fun deleteMessagesForRun(planId: String)

    @Query("DELETE FROM orchestration_nodes WHERE planId = :planId")
    suspend fun deleteNodesForRun(planId: String)

    @Query("DELETE FROM orchestration_runs WHERE planId = :planId")
    suspend fun deleteRunById(planId: String)
}

