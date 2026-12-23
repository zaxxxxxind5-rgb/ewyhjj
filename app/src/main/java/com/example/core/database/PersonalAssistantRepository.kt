package com.example.core.database

import android.content.Context
import android.graphics.Bitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.UUID

/**
 * Local Room-backed repository for ARMAN JARVIS / NYVORA personal intelligence records:
 * - Notes (pinned, tagged, searchable)
 * - To-Do tasks & Smart Reminders (due date, recurrence, priority, snooze, completion)
 * - Visual Memories (explicitly user-saved images with caption/context/tags; NO facial recognition)
 */
class PersonalAssistantRepository(
    private val context: Context,
    private val noteDao: NoteDao,
    private val reminderDao: ReminderDao,
    private val visualMemoryDao: VisualMemoryDao
) {
    private val visualMemoriesDir: File
        get() = File(context.filesDir, "visual_memories").apply { if (!exists()) mkdirs() }

    // --- Notes ---

    fun observeNotes(): Flow<List<NoteEntity>> = noteDao.observeAllNotes()

    suspend fun searchNotes(query: String): List<NoteEntity> {
        val clean = query.trim()
        return if (clean.isEmpty()) noteDao.searchNotes("") else noteDao.searchNotes(clean)
    }

    suspend fun saveNote(
        title: String,
        content: String,
        tag: String = "General",
        isPinned: Boolean = false,
        existingId: Long = 0L
    ): Long {
        val now = System.currentTimeMillis()
        val existing = if (existingId > 0L) noteDao.getNoteById(existingId) else null
        val safeTitle = title.trim().ifBlank { content.trim().take(40).ifBlank { "Untitled Note" } }
        val entity = NoteEntity(
            id = existing?.id ?: 0L,
            title = safeTitle,
            content = content.trim(),
            tag = tag.trim().ifBlank { "General" },
            isPinned = isPinned,
            createdAt = existing?.createdAt ?: now,
            updatedAt = now
        )
        return noteDao.upsertNote(entity)
    }

    suspend fun togglePinNote(note: NoteEntity) {
        noteDao.upsertNote(
            note.copy(
                isPinned = !note.isPinned,
                updatedAt = System.currentTimeMillis()
            )
        )
    }

    suspend fun deleteNote(id: Long) {
        noteDao.deleteNoteById(id)
    }

    // --- Reminders & To-Do Tasks ---

    fun observeActiveReminders(): Flow<List<ReminderEntity>> = reminderDao.observeActiveReminders()

    fun observeAllReminders(): Flow<List<ReminderEntity>> = reminderDao.observeAllReminders()

    suspend fun getReminderById(id: Long): ReminderEntity? = reminderDao.getReminderById(id)

    suspend fun getDueReminders(beforeMs: Long = System.currentTimeMillis()): List<ReminderEntity> =
        reminderDao.getDueReminders(beforeMs)

    suspend fun searchReminders(query: String): List<ReminderEntity> =
        reminderDao.searchReminders(query.trim())

    suspend fun saveReminder(
        title: String,
        notes: String = "",
        dueAtMs: Long? = null,
        recurrence: String = "NONE",
        priority: String = "MEDIUM",
        existingId: Long = 0L
    ): ReminderEntity {
        val now = System.currentTimeMillis()
        val existing = if (existingId > 0L) reminderDao.getReminderById(existingId) else null
        val normalizedRecurrence = when (recurrence.uppercase()) {
            "DAILY", "WEEKLY" -> recurrence.uppercase()
            else -> "NONE"
        }
        val normalizedPriority = when (priority.uppercase()) {
            "LOW", "HIGH" -> priority.uppercase()
            else -> "MEDIUM"
        }
        val entity = ReminderEntity(
            id = existing?.id ?: 0L,
            title = title.trim().ifBlank { "Reminder" },
            notes = notes.trim(),
            dueAtMs = dueAtMs,
            recurrence = normalizedRecurrence,
            priority = normalizedPriority,
            isCompleted = existing?.isCompleted ?: false,
            isCancelled = false,
            snoozedUntilMs = null,
            createdAt = existing?.createdAt ?: now,
            updatedAt = now
        )
        val savedId = reminderDao.upsertReminder(entity)
        return entity.copy(id = savedId)
    }

    suspend fun setReminderCompleted(id: Long, completed: Boolean): ReminderEntity? {
        val current = reminderDao.getReminderById(id) ?: return null
        val updated = current.copy(
            isCompleted = completed,
            snoozedUntilMs = if (completed) null else current.snoozedUntilMs,
            updatedAt = System.currentTimeMillis()
        )
        reminderDao.updateReminder(updated)
        return updated
    }

    suspend fun snoozeReminder(id: Long, snoozeUntilMs: Long): ReminderEntity? {
        val current = reminderDao.getReminderById(id) ?: return null
        val updated = current.copy(
            dueAtMs = snoozeUntilMs,
            snoozedUntilMs = snoozeUntilMs,
            isCompleted = false,
            isCancelled = false,
            updatedAt = System.currentTimeMillis()
        )
        reminderDao.updateReminder(updated)
        return updated
    }

    suspend fun updateReminderDueAt(id: Long, nextDueMs: Long): ReminderEntity? {
        val current = reminderDao.getReminderById(id) ?: return null
        val updated = current.copy(
            dueAtMs = nextDueMs,
            snoozedUntilMs = null,
            isCompleted = false,
            updatedAt = System.currentTimeMillis()
        )
        reminderDao.updateReminder(updated)
        return updated
    }

    suspend fun deleteReminder(id: Long) {
        reminderDao.deleteReminderById(id)
    }

    // --- Visual Memories (Explicitly Saved Images — NO Facial Recognition) ---

    fun observeVisualMemories(): Flow<List<VisualMemoryEntity>> = visualMemoryDao.observeAllVisualMemories()

    suspend fun searchVisualMemories(query: String): List<VisualMemoryEntity> =
        visualMemoryDao.searchVisualMemories(query.trim())

    suspend fun saveVisualMemory(
        bitmap: Bitmap,
        caption: String,
        contextDescription: String = "",
        tags: String = ""
    ): VisualMemoryEntity = withContext(Dispatchers.IO) {
        val fileName = "vm_${UUID.randomUUID()}.jpg"
        val destFile = File(visualMemoriesDir, fileName)
        val scaled = scaleBitmapIfLarge(bitmap, maxDim = 1280)
        FileOutputStream(destFile).use { out ->
            scaled.compress(Bitmap.CompressFormat.JPEG, 86, out)
        }
        if (scaled !== bitmap && !scaled.isRecycled) {
            scaled.recycle()
        }
        val now = System.currentTimeMillis()
        val entity = VisualMemoryEntity(
            imagePath = destFile.absolutePath,
            caption = caption.trim().ifBlank { "Saved Visual Memory" },
            contextDescription = contextDescription.trim(),
            tags = tags.trim(),
            createdAt = now,
            updatedAt = now
        )
        val id = visualMemoryDao.upsertVisualMemory(entity)
        entity.copy(id = id)
    }

    suspend fun updateVisualMemoryMetadata(
        id: Long,
        caption: String,
        contextDescription: String,
        tags: String
    ): VisualMemoryEntity? {
        val existing = visualMemoryDao.getVisualMemoryById(id) ?: return null
        val updated = existing.copy(
            caption = caption.trim().ifBlank { existing.caption },
            contextDescription = contextDescription.trim(),
            tags = tags.trim(),
            updatedAt = System.currentTimeMillis()
        )
        visualMemoryDao.upsertVisualMemory(updated)
        return updated
    }

    suspend fun deleteVisualMemory(id: Long): Boolean = withContext(Dispatchers.IO) {
        val existing = visualMemoryDao.getVisualMemoryById(id) ?: return@withContext false
        runCatching {
            val file = File(existing.imagePath)
            if (file.exists()) file.delete()
        }
        visualMemoryDao.deleteVisualMemoryById(id)
        true
    }

    private fun scaleBitmapIfLarge(source: Bitmap, maxDim: Int): Bitmap {
        val w = source.width
        val h = source.height
        val largest = maxOf(w, h)
        if (largest <= maxDim || largest <= 0) return source
        val scale = maxDim.toFloat() / largest.toFloat()
        val targetW = (w * scale).toInt().coerceAtLeast(1)
        val targetH = (h * scale).toInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(source, targetW, targetH, true)
    }
}
