package com.example.core.database

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        ConversationMessageEntity::class,
        MemoryEntryEntity::class,
        TaskHistoryEntity::class,
        ApiUsageRecordEntity::class,
        RoutineEntity::class,
        DownloadRecordEntity::class,
        MemorySummaryEntity::class,
        NoteEntity::class,
        ReminderEntity::class,
        VisualMemoryEntity::class,
        CustomAgentEntity::class,
        AgentTaskEntity::class,
        OrchestrationRunEntity::class,
        OrchestrationNodeEntity::class,
        AgentMessageEntity::class
    ],
    version = 5,
    exportSchema = false
)
abstract class NyvoraDatabase : RoomDatabase() {
    abstract fun conversationDao(): ConversationDao
    abstract fun memoryDao(): MemoryDao
    abstract fun taskHistoryDao(): TaskHistoryDao
    abstract fun apiUsageDao(): ApiUsageDao
    abstract fun routineDao(): RoutineDao
    abstract fun downloadDao(): DownloadDao
    abstract fun memorySummaryDao(): MemorySummaryDao
    abstract fun noteDao(): NoteDao
    abstract fun reminderDao(): ReminderDao
    abstract fun visualMemoryDao(): VisualMemoryDao
    abstract fun customAgentDao(): CustomAgentDao
    abstract fun agentTaskDao(): AgentTaskDao
    abstract fun orchestrationDao(): OrchestrationDao

    companion object {
        @Volatile
        private var INSTANCE: NyvoraDatabase? = null

        val MIGRATION_1_2: Migration = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS memory_summaries (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        sessionId TEXT NOT NULL,
                        topicTitle TEXT NOT NULL,
                        summaryText TEXT NOT NULL,
                        keywords TEXT NOT NULL,
                        messageCount INTEGER NOT NULL,
                        createdAt INTEGER NOT NULL,
                        updatedAt INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
            }
        }

        val MIGRATION_2_3: Migration = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS notes (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        title TEXT NOT NULL,
                        content TEXT NOT NULL,
                        tag TEXT NOT NULL,
                        isPinned INTEGER NOT NULL,
                        createdAt INTEGER NOT NULL,
                        updatedAt INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS reminders (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        title TEXT NOT NULL,
                        notes TEXT NOT NULL,
                        dueAtMs INTEGER,
                        recurrence TEXT NOT NULL,
                        priority TEXT NOT NULL,
                        isCompleted INTEGER NOT NULL,
                        isCancelled INTEGER NOT NULL,
                        snoozedUntilMs INTEGER,
                        createdAt INTEGER NOT NULL,
                        updatedAt INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS visual_memories (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        imagePath TEXT NOT NULL,
                        caption TEXT NOT NULL,
                        contextDescription TEXT NOT NULL,
                        tags TEXT NOT NULL,
                        createdAt INTEGER NOT NULL,
                        updatedAt INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
            }
        }

        val MIGRATION_3_4: Migration = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS custom_agents (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        syncId TEXT NOT NULL,
                        name TEXT NOT NULL,
                        description TEXT NOT NULL,
                        role TEXT NOT NULL,
                        personality TEXT NOT NULL,
                        instructions TEXT NOT NULL,
                        toolsCsv TEXT NOT NULL,
                        preferredProviderId TEXT NOT NULL,
                        allowMemoryAccess INTEGER NOT NULL,
                        allowTaskExecution INTEGER NOT NULL,
                        isEnabled INTEGER NOT NULL,
                        createdAt INTEGER NOT NULL,
                        updatedAt INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS agent_tasks (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        syncId TEXT NOT NULL,
                        agentId TEXT NOT NULL,
                        agentName TEXT NOT NULL,
                        parentPlanId TEXT NOT NULL,
                        objective TEXT NOT NULL,
                        status TEXT NOT NULL,
                        progress REAL NOT NULL,
                        planStepsJson TEXT NOT NULL,
                        completedStepsJson TEXT NOT NULL,
                        pendingStepsJson TEXT NOT NULL,
                        toolResultsJson TEXT NOT NULL,
                        errorsJson TEXT NOT NULL,
                        verificationSummary TEXT NOT NULL,
                        resultSummary TEXT NOT NULL,
                        retryCount INTEGER NOT NULL,
                        requiresConfirmation INTEGER NOT NULL,
                        startedAt INTEGER NOT NULL,
                        updatedAt INTEGER NOT NULL,
                        completedAt INTEGER
                    )
                    """.trimIndent()
                )
            }
        }

        val MIGRATION_4_5: Migration = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS orchestration_runs (
                        planId TEXT NOT NULL PRIMARY KEY,
                        objective TEXT NOT NULL,
                        complexity TEXT NOT NULL,
                        expectedDeliverable TEXT NOT NULL,
                        rationale TEXT NOT NULL,
                        usedDirectPath INTEGER NOT NULL,
                        overallStatus TEXT NOT NULL,
                        finalDeliverable TEXT NOT NULL,
                        verificationSummary TEXT NOT NULL,
                        decisionsJson TEXT NOT NULL,
                        conflictsJson TEXT NOT NULL,
                        createdAtMs INTEGER NOT NULL,
                        updatedAtMs INTEGER NOT NULL,
                        completedAtMs INTEGER
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS orchestration_nodes (
                        planId TEXT NOT NULL,
                        nodeId TEXT NOT NULL,
                        title TEXT NOT NULL,
                        objective TEXT NOT NULL,
                        agentId TEXT NOT NULL,
                        agentName TEXT NOT NULL,
                        selectionReason TEXT NOT NULL,
                        requiredToolIdsJson TEXT NOT NULL,
                        dependsOnJson TEXT NOT NULL,
                        priority INTEGER NOT NULL,
                        status TEXT NOT NULL,
                        assignedProviderId TEXT NOT NULL,
                        assignedModelId TEXT NOT NULL,
                        outputText TEXT NOT NULL,
                        verificationNotes TEXT NOT NULL,
                        errorMessage TEXT,
                        capabilityBlocker TEXT,
                        retryCount INTEGER NOT NULL,
                        maxRetries INTEGER NOT NULL,
                        isVerificationNode INTEGER NOT NULL,
                        reusedFromCache INTEGER NOT NULL,
                        attemptHistoryJson TEXT NOT NULL,
                        startedAtMs INTEGER,
                        completedAtMs INTEGER,
                        updatedAtMs INTEGER NOT NULL,
                        PRIMARY KEY(planId, nodeId)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS agent_messages (
                        id TEXT NOT NULL PRIMARY KEY,
                        planId TEXT NOT NULL,
                        fromAgentId TEXT NOT NULL,
                        fromAgentName TEXT NOT NULL,
                        toAgentId TEXT NOT NULL,
                        relatedNodeId TEXT NOT NULL,
                        type TEXT NOT NULL,
                        summary TEXT NOT NULL,
                        payload TEXT NOT NULL,
                        timestampMs INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
            }
        }

        fun getInstance(context: Context): NyvoraDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: buildPersistentDatabase(context).also { INSTANCE = it }
            }
        }

        fun buildPersistentDatabase(context: Context, dbName: String = "nyvora_agent_db"): NyvoraDatabase {
            return Room.databaseBuilder(
                context.applicationContext,
                NyvoraDatabase::class.java,
                dbName
            )
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5)
                .build()
        }
    }
}
