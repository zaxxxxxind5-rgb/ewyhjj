package com.example

import android.content.Context
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.example.core.common.ChatGptExportImporter
import com.example.core.database.AgentTaskEntity
import com.example.core.database.CustomAgentEntity
import com.example.core.database.NyvoraDatabase
import com.example.domain.agents.AgentDefinition
import com.example.domain.agents.AgentStatus
import com.example.domain.agents.BuiltInAgents
import com.example.domain.agents.toDefinition
import com.example.ui.components.AvatarLandmarkConfig
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class NyvoraEcosystemV5Test {

    private lateinit var context: Context
    private lateinit var db: NyvoraDatabase

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, NyvoraDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun builtInAgentsIncludeAllNineSpecializedRoles() {
        val all = BuiltInAgents.all
        assertEquals(9, all.size)
        val ids = all.map { it.id }.toSet()
        assertTrue(BuiltInAgents.ID_PERSONAL in ids)
        assertTrue(BuiltInAgents.ID_RESEARCH in ids)
        assertTrue(BuiltInAgents.ID_ANDROID in ids)
        assertTrue(BuiltInAgents.ID_COMMUNICATION in ids)
        assertTrue(BuiltInAgents.ID_MEMORY in ids)
        assertTrue(BuiltInAgents.ID_VOICE in ids)
        assertTrue(BuiltInAgents.ID_CODING in ids)
        assertTrue(BuiltInAgents.ID_AUTOMATION in ids)
        assertTrue(BuiltInAgents.ID_SECURITY in ids)

        // Communication agent must never silently send without confirmation
        val comm = BuiltInAgents.findById(BuiltInAgents.ID_COMMUNICATION)
        assertNotNull(comm)
        assertFalse(comm!!.allowTaskExecution)

        // Security agent must have no destructive device execution flag
        val security = BuiltInAgents.findById(BuiltInAgents.ID_SECURITY)
        assertNotNull(security)
        assertFalse(security!!.allowTaskExecution)
    }

    @Test
    fun customAgentCrudAndDefinitionMappingWork() = runTest {
        val entity = CustomAgentEntity(
            name = "Study Tutor",
            description = "Helps review Kotlin and algorithms",
            role = "Tutor",
            personality = "Patient and clear",
            instructions = "Always give short examples",
            toolsCsv = "notes,research,memory",
            preferredProviderId = "firebase_gemini",
            allowMemoryAccess = true,
            allowTaskExecution = false,
            isEnabled = true
        )
        val id = db.customAgentDao().upsert(entity)
        val loaded = db.customAgentDao().getById(id)
        assertNotNull(loaded)
        assertEquals("Study Tutor", loaded!!.name)

        val def: AgentDefinition = loaded.toDefinition()
        assertFalse(def.isBuiltIn)
        assertEquals(listOf("notes", "research", "memory"), def.tools)
        assertTrue(def.allowMemoryAccess)
        assertFalse(def.allowTaskExecution)

        db.customAgentDao().deleteById(id)
        assertNull(db.customAgentDao().getById(id))
    }

    @Test
    fun agentTaskContinuityAndResumableQueriesWork() = runTest {
        val workingId = db.agentTaskDao().upsert(
            AgentTaskEntity(
                agentId = BuiltInAgents.ID_RESEARCH,
                agentName = "Research Agent",
                objective = "Compare Compose performance guides",
                status = AgentStatus.PAUSED.name,
                progress = 0.5f,
                completedStepsJson = "[\"search\"]",
                pendingStepsJson = "[\"summarize\"]"
            )
        )
        db.agentTaskDao().upsert(
            AgentTaskEntity(
                agentId = BuiltInAgents.ID_CODING,
                agentName = "Coding Agent",
                objective = "Finished snippet review",
                status = AgentStatus.COMPLETED.name,
                progress = 1.0f
            )
        )

        val resumable = db.agentTaskDao().getResumableTasks()
        assertEquals(1, resumable.size)
        assertEquals(workingId, resumable.first().id)
        assertEquals("PAUSED", resumable.first().status)
    }

    @Test
    fun chatGptExportImporterParsesOfficialMappingFormat() {
        val raw = """
            [
              {
                "title": "Kotlin Tips",
                "mapping": {
                  "n1": {
                    "message": {
                      "author": {"role": "system"},
                      "content": {"parts": ["Hidden system prompt"]},
                      "create_time": 1700000000
                    }
                  },
                  "n2": {
                    "message": {
                      "author": {"role": "user"},
                      "content": {"parts": ["How do I use StateFlow?"]},
                      "create_time": 1700000010
                    }
                  },
                  "n3": {
                    "message": {
                      "author": {"role": "assistant"},
                      "content": {"parts": ["Collect it with collectAsStateWithLifecycle()."]},
                      "create_time": 1700000020
                    }
                  }
                }
              }
            ]
        """.trimIndent()

        val result = ChatGptExportImporter.parseExportJson(raw)
        assertTrue(result.isSuccess)
        val parsed = result.getOrThrow()
        assertEquals(1, parsed.conversationCount)
        assertEquals(2, parsed.messages.size)
        assertEquals("user", parsed.messages[0].role)
        assertEquals("assistant", parsed.messages[1].role)
        assertTrue(parsed.messages[1].content.contains("collectAsStateWithLifecycle"))
    }

    @Test
    fun chatGptExportImporterRejectsInvalidAndEmptyJson() {
        val emptyRes = ChatGptExportImporter.parseExportJson("   ")
        assertTrue(emptyRes.isFailure)

        val badRes = ChatGptExportImporter.parseExportJson("{not valid json")
        assertTrue(badRes.isFailure)
    }

    @Test
    fun avatarLandmarksMatchMeasuredGeometryAndBackwardCompatSerialize() {
        val d = AvatarLandmarkConfig.DEFAULT
        // Eyes must be above nose tip, nose tip above mouth corners/lips, lips above chin
        assertTrue(d.leftEye.upperLidPeak.v < d.leftEye.lowerLidPeak.v)
        assertTrue(d.rightEye.upperLidPeak.v < d.rightEye.lowerLidPeak.v)
        assertTrue(d.leftEye.lowerLidPeak.v < d.noseTip.v)
        assertTrue(d.noseTip.v < d.upperLipTop.v)
        assertTrue(d.upperLipTop.v < d.oralSeamCenter.v)
        assertTrue(d.oralSeamCenter.v < d.lowerLipBottom.v)
        assertTrue(d.lowerLipBottom.v < d.effectiveChinBottomV)
        assertTrue(d.maxSafeMouthBottomV < d.effectiveChinBottomV)

        // 9-field legacy compact string still parses cleanly with chinBoundaryOffsetV = 0
        val legacy = "0.01,-0.01,1.05,0.005,0.002,1.0,0.012,0.008,0.001"
        val parsedLegacy = AvatarLandmarkConfig.deserializeCompact(legacy)
        assertEquals(0.01f, parsedLegacy.eyeOffsetU, 0.0001f)
        assertEquals(-0.01f, parsedLegacy.eyeOffsetV, 0.0001f)
        assertEquals(0f, parsedLegacy.chinBoundaryOffsetV, 0.0001f)

        // 10-field round-trip preserves chinBoundaryOffsetV
        val custom = d.copy(chinBoundaryOffsetV = -0.007f)
        val roundTrip = AvatarLandmarkConfig.deserializeCompact(custom.serializeCompact())
        assertEquals(-0.007f, roundTrip.chinBoundaryOffsetV, 0.0001f)
    }

    @Test
    fun roomMigration3To4CreatesAgentTablesWithoutLosingNotes() {
        val dbName = "nyvora_mig_3_4_test.db"
        context.deleteDatabase(dbName)
        val helperConfig = SupportSQLiteOpenHelper.Configuration.builder(context)
            .name(dbName)
            .callback(object : SupportSQLiteOpenHelper.Callback(3) {
                override fun onCreate(db: SupportSQLiteDatabase) {
                    db.execSQL("CREATE TABLE IF NOT EXISTS `notes` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `title` TEXT NOT NULL, `content` TEXT NOT NULL, `tag` TEXT NOT NULL, `isPinned` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL)")
                    db.execSQL("INSERT INTO `notes` (`title`, `content`, `tag`, `isPinned`, `createdAt`, `updatedAt`) VALUES ('Keep Me', 'Still here', 'General', 0, 100, 100)")
                }

                override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) {}
            })
            .build()
        val helper = FrameworkSQLiteOpenHelperFactory().create(helperConfig)
        val rawDb = helper.writableDatabase
        NyvoraDatabase.MIGRATION_3_4.migrate(rawDb)

        val notesCursor = rawDb.query("SELECT title FROM notes")
        assertTrue(notesCursor.moveToFirst())
        assertEquals("Keep Me", notesCursor.getString(0))
        notesCursor.close()

        val customCursor = rawDb.query("SELECT name FROM sqlite_master WHERE type='table' AND name='custom_agents'")
        assertTrue(customCursor.moveToFirst())
        customCursor.close()

        val tasksCursor = rawDb.query("SELECT name FROM sqlite_master WHERE type='table' AND name='agent_tasks'")
        assertTrue(tasksCursor.moveToFirst())
        tasksCursor.close()

        rawDb.close()
        helper.close()
        context.deleteDatabase(dbName)
    }
}
