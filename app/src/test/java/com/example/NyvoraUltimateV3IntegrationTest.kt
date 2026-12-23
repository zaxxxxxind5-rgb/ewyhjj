package com.example

import android.content.Context
import android.graphics.Bitmap
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import com.example.android.reminders.ReminderScheduler
import com.example.core.common.MemoryRetrievalEngine
import com.example.core.common.NaturalLanguagePersonalParser
import com.example.core.common.ParsedPersonalIntent
import com.example.core.database.NyvoraDatabase
import com.example.core.database.PersonalAssistantRepository
import com.example.core.permissions.PermissionKind
import com.example.core.permissions.PermissionMonitor
import com.example.core.security.AppSecurityManager
import com.example.data.ai.AiProviderRegistry
import com.example.data.ai.CapabilityTier
import com.example.data.ai.ProviderConnectionStatus
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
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
import java.io.File
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class NyvoraUltimateV3IntegrationTest {

    private lateinit var context: Context
    private lateinit var db: NyvoraDatabase
    private lateinit var repo: PersonalAssistantRepository

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, NyvoraDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repo = PersonalAssistantRepository(
            context = context,
            noteDao = db.noteDao(),
            reminderDao = db.reminderDao(),
            visualMemoryDao = db.visualMemoryDao()
        )
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun notesRemindersAndVisualMemoriesCrudAndSearch() = runBlocking {
        // Notes CRUD + pin ordering + search
        val n1 = repo.saveNote("Grocery List", "Buy milk and eggs", tag = "Shopping", isPinned = false)
        val n2 = repo.saveNote("Project Spec", "Android 15 HyperOS notes engine", tag = "Work", isPinned = true)
        val allNotes = repo.observeNotes().first()
        assertEquals(2, allNotes.size)
        assertEquals(n2, allNotes.first().id) // pinned first
        assertEquals(1, repo.searchNotes("milk").size)
        repo.deleteNote(n1)
        assertEquals(1, repo.observeNotes().first().size)

        // Reminders CRUD + complete + snooze
        val due = System.currentTimeMillis() + TimeUnit.MINUTES.toMillis(30)
        val rem = repo.saveReminder(
            title = "Call Ahmed",
            notes = "Discuss release build",
            dueAtMs = due,
            recurrence = "DAILY",
            priority = "HIGH"
        )
        assertTrue(rem.id > 0L)
        assertEquals("DAILY", rem.recurrence)
        assertEquals("HIGH", rem.priority)

        val snoozeTarget = due + ReminderScheduler.SNOOZE_DURATION_MS
        val snoozed = repo.snoozeReminder(rem.id, snoozeTarget)
        assertEquals(snoozeTarget, snoozed?.dueAtMs)

        val completed = repo.setReminderCompleted(rem.id, true)
        assertTrue(completed?.isCompleted == true)
        repo.deleteReminder(rem.id)
        assertTrue(repo.observeAllReminders().first().isEmpty())

        // Visual Memory save + search + delete file cleanup
        val bitmap = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888)
        val savedMem = repo.saveVisualMemory(
            bitmap = bitmap,
            caption = "Whiteboard Architecture",
            contextDescription = "Room v3 entity diagram",
            tags = "diagram,android"
        )
        assertTrue(savedMem.id > 0L)
        assertTrue(File(savedMem.imagePath).exists())
        assertEquals(1, repo.searchVisualMemories("diagram").size)

        val deleted = repo.deleteVisualMemory(savedMem.id)
        assertTrue(deleted)
        assertFalse(File(savedMem.imagePath).exists())
        assertTrue(repo.observeVisualMemories().first().isEmpty())
    }

    @Test
    fun naturalLanguageParserHandlesEnglishAndRomanUrdu() {
        val now = 1_750_000_000_000L

        val enNote = NaturalLanguagePersonalParser.parse("Take a note that buy groceries and fruit", now)
        assertTrue(enNote is ParsedPersonalIntent.CreateNote)
        enNote as ParsedPersonalIntent.CreateNote
        assertTrue(enNote.content.contains("buy groceries"))
        assertEquals("Shopping", enNote.tag)

        val urNote = NaturalLanguagePersonalParser.parse("Note likho project demo kal submit karna hai", now)
        assertTrue(urNote is ParsedPersonalIntent.CreateNote)

        val enReminder = NaturalLanguagePersonalParser.parse("Remind me to drink water in 30 minutes daily", now)
        assertTrue(enReminder is ParsedPersonalIntent.CreateReminder)
        enReminder as ParsedPersonalIntent.CreateReminder
        assertEquals("DAILY", enReminder.recurrence)
        assertEquals(now + TimeUnit.MINUTES.toMillis(30), enReminder.dueAtMs)

        val urReminder = NaturalLanguagePersonalParser.parse("Mujhe yaad dilana 2 ghante baad medicine leni hai", now)
        assertTrue(urReminder is ParsedPersonalIntent.CreateReminder)
        urReminder as ParsedPersonalIntent.CreateReminder
        assertEquals(now + TimeUnit.HOURS.toMillis(2), urReminder.dueAtMs)

        val queryNotes = NaturalLanguagePersonalParser.parse("show my notes", now)
        assertTrue(queryNotes is ParsedPersonalIntent.QueryNotes)

        val queryReminders = NaturalLanguagePersonalParser.parse("mere reminders dikhao", now)
        assertTrue(queryReminders is ParsedPersonalIntent.QueryReminders)

        // Regular chat should fall through to Gemini (null)
        assertNull(NaturalLanguagePersonalParser.parse("Explain Kotlin coroutines clearly", now))
    }

    @Test
    fun reminderSchedulerRecurrenceComputationIsAccurate() {
        val base = 1_750_000_000_000L
        assertNull(ReminderScheduler.computeNextDueMs(base, "NONE", base + 1000L))
        assertEquals(
            base + TimeUnit.DAYS.toMillis(1),
            ReminderScheduler.computeNextDueMs(base, "DAILY", base + 1000L)
        )
        assertEquals(
            base + TimeUnit.DAYS.toMillis(7),
            ReminderScheduler.computeNextDueMs(base, "WEEKLY", base + 1000L)
        )
    }

    @Test
    fun appSecurityManagerHashesAndVerifiesPinWithoutPlaintext() {
        val salt = AppSecurityManager.generateSalt()
        val hash = AppSecurityManager.hashPin("2468", salt)
        assertFalse(hash.contains("2468"))
        assertTrue(AppSecurityManager.verifyPin("2468", hash, salt))
        assertFalse(AppSecurityManager.verifyPin("1357", hash, salt))
        assertFalse(AppSecurityManager.verifyPin("", hash, salt))
        assertTrue(AppSecurityManager.LIMITATION_NOTE.contains("cannot lock arbitrary third-party apps"))
    }

    @Test
    fun aiProviderRegistryIsHonestAndExcludesPcControl() {
        val active = AiProviderRegistry.providers.filter { it.status == ProviderConnectionStatus.ACTIVE }
        assertEquals(1, active.size)
        assertEquals("firebase_gemini", active.first().id)

        val externalIds = setOf("openai", "anthropic", "groq")
        assertTrue(
            AiProviderRegistry.providers.filter { it.id in externalIds }
                .all { it.status == ProviderConnectionStatus.UNCONFIGURED }
        )

        val thinkingIds = AiProviderRegistry.thinkingModes.map { it.id }
        assertEquals(listOf("fast", "balanced", "deep"), thinkingIds)

        val matrix = AiProviderRegistry.buildCapabilityMatrix(
            micGranted = true,
            cameraGranted = false,
            notificationsGranted = true,
            accessibilityEnabled = false,
            overlayGranted = false,
            screenCaptureActive = false,
            notificationListenerEnabled = false,
            safGranted = false
        )
        assertTrue(matrix.any { it.feature.contains("CameraX") && it.tier == CapabilityTier.PERMISSION_REQUIRED })
        assertTrue(matrix.any { it.tier == CapabilityTier.OS_RESTRICTED })
        // Explicitly verify zero Windows / PC / Desktop remote control entries exist
        val combinedText = (
            AiProviderRegistry.providers.joinToString(" ") { "${it.name} ${it.detail}" } +
                matrix.joinToString(" ") { "${it.category} ${it.feature} ${it.note}" }
            ).lowercase()
        assertFalse(combinedText.contains("windows control"))
        assertFalse(combinedText.contains("remote desktop"))
        assertFalse(combinedText.contains("pc companion"))
    }

    @Test
    fun permissionMonitorIncludesCameraAndDeveloperIdentityIsExact() {
        val monitor = PermissionMonitor(context)
        val items = monitor.toStatusItems()
        val cameraItem = items.firstOrNull { it.kind == PermissionKind.CAMERA }
        assertNotNull(cameraItem)
        assertTrue(cameraItem!!.rationale.contains("Visual Lens"))

        assertEquals("My developer's name is Arman.", MemoryRetrievalEngine.DEVELOPER_IDENTITY_RESPONSE)
    }

    @Test
    fun migration2To3SqlCreatesRequiredTablesSafely() {
        val openHelper = db.openHelper.writableDatabase
        // Validate MIGRATION_2_3 is idempotent with CREATE TABLE IF NOT EXISTS
        NyvoraDatabase.MIGRATION_2_3.migrate(openHelper)
        val tables = mutableSetOf<String>()
        openHelper.query("SELECT name FROM sqlite_master WHERE type='table'").use { cursor ->
            while (cursor.moveToNext()) {
                tables.add(cursor.getString(0))
            }
        }
        assertTrue(tables.contains("notes"))
        assertTrue(tables.contains("reminders"))
        assertTrue(tables.contains("visual_memories"))
    }
}
