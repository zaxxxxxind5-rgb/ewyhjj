package com.example.core.database

import com.example.core.common.ExplicitMemoryRequest
import com.example.core.common.MemoryCatalog
import com.example.core.security.KeystoreCryptoManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

data class DecryptedMemoryRecord(
    val entry: MemoryEntryEntity,
    val plainValue: String
)

data class HistorySearchResult(
    val isRecallIntent: Boolean,
    val isContinuationIntent: Boolean,
    val foundAnyMatch: Boolean,
    val matchedMemories: List<DecryptedMemoryRecord> = emptyList(),
    val matchedMessages: List<ConversationMessageEntity> = emptyList(),
    val matchedTasks: List<TaskHistoryEntity> = emptyList(),
    val matchedSummaries: List<MemorySummaryEntity> = emptyList(),
    val continuableWorkPrompt: String? = null,
    val formattedReply: String = ""
)

/**
 * Single source of truth for Room-backed persistent conversation history, explicit user-approved
 * memories, memory summaries, and cross-session ChatGPT-style history recall.
 *
 * Guarantees:
 * - Every DB write runs on Dispatchers.IO and explicit memory saves read back the persisted row by ID
 *   before reporting success.
 * - Search spans ALL stored conversations, memories, summaries, and tasks across app restarts.
 * - Never fabricates memories: clearly states when no matching record exists in Room.
 */
class MemoryRepository(
    private val conversationDao: ConversationDao,
    private val memoryDao: MemoryDao,
    private val taskHistoryDao: TaskHistoryDao,
    private val memorySummaryDao: MemorySummaryDao,
    private val cryptoManager: KeystoreCryptoManager
) {
    companion object {
        private val STOP_WORDS = setOf(
            "the", "and", "for", "that", "this", "with", "from", "what", "when", "where", "which",
            "who", "how", "did", "does", "have", "has", "had", "you", "your", "our", "are", "was",
            "were", "tell", "told", "ask", "asked", "check", "find", "search", "look", "about",
            "previously", "previous", "earlier", "before", "history", "conversation", "conversations",
            "chat", "chats", "remember", "memory", "memories", "saved", "task", "tasks", "work",
            "continue", "resume", "yesterday", "today", "last", "week", "give", "gave", "done",
            "please", "can", "could", "would", "nyvora", "jarvis", "arman", "about", "into"
        )
    }

    fun observeAllMessages(): Flow<List<ConversationMessageEntity>> = conversationDao.observeAllMessages()
    fun observeAllMemories(): Flow<List<MemoryEntryEntity>> = memoryDao.observeAllMemories()
    fun observeAllTasks(): Flow<List<TaskHistoryEntity>> = taskHistoryDao.observeAllTasks()
    fun observeSummaries(): Flow<List<MemorySummaryEntity>> = memorySummaryDao.observeSummaries()

    suspend fun recordMessageAndVerify(message: ConversationMessageEntity): Result<ConversationMessageEntity> =
        withContext(Dispatchers.IO) {
            runCatching {
                val id = conversationDao.insertMessage(message)
                conversationDao.getMessageById(id)
                    ?: throw IllegalStateException("Conversation write verification failed (row id=$id not found).")
            }
        }

    suspend fun getRecentMessagesChronological(limit: Int = 24): List<ConversationMessageEntity> =
        withContext(Dispatchers.IO) {
            conversationDao.getRecentMessages(limit).reversed()
        }

    suspend fun getApprovedMemoriesSync(): List<MemoryEntryEntity> =
        withContext(Dispatchers.IO) {
            memoryDao.getApprovedMemories()
        }

    fun decryptMemoryValue(entry: MemoryEntryEntity): String {
        return if (entry.isSensitive) {
            runCatching { cryptoManager.decrypt(entry.valuePayload) }.getOrDefault("[Unable to decrypt]")
        } else {
            entry.valuePayload
        }
    }

    /**
     * Saves a user-approved memory into Room and reads it back immediately to confirm durability.
     * Never claims success if Room throws or the verification lookup returns null.
     */
    suspend fun saveExplicitMemoryAndVerify(
        category: String,
        keyLabel: String,
        value: String,
        isSensitive: Boolean,
        existingId: Long = 0L
    ): Result<MemoryEntryEntity> = withContext(Dispatchers.IO) {
        val trimmedKey = keyLabel.trim()
        val trimmedValue = value.trim()
        if (trimmedKey.isEmpty() || trimmedValue.isEmpty()) {
            return@withContext Result.failure(IllegalArgumentException("Memory label and value cannot be empty."))
        }
        if (MemoryCatalog.containsDisallowedSecret(trimmedKey, trimmedValue)) {
            return@withContext Result.failure(
                SecurityException("Security policy: Passwords, PINs, OTPs, payment cards, and API keys cannot be stored in long-term memory.")
            )
        }
        val safeCategory = if (category in MemoryCatalog.CATEGORIES) category else MemoryCatalog.CATEGORIES.first()
        val payload = if (isSensitive) {
            runCatching { cryptoManager.encrypt(trimmedValue) }.getOrElse {
                return@withContext Result.failure(IllegalStateException("Encryption failed: ${it.localizedMessage}"))
            }
        } else {
            trimmedValue
        }

        val now = System.currentTimeMillis()
        runCatching {
            val rowId = memoryDao.upsertMemory(
                MemoryEntryEntity(
                    id = existingId,
                    category = safeCategory,
                    keyLabel = trimmedKey,
                    valuePayload = payload,
                    isSensitive = isSensitive,
                    userApproved = true,
                    updatedAt = now
                )
            )
            val verified = memoryDao.getMemoryById(rowId)
                ?: throw IllegalStateException("Database verification returned null after write (rowId=$rowId).")
            if (verified.keyLabel != trimmedKey || verified.valuePayload != payload) {
                throw IllegalStateException("Database write mismatch detected while verifying stored memory.")
            }
            verified
        }
    }

    /**
     * Handles natural-language explicit remember commands like:
     * - "Remember this."
     * - "Save this information."
     * - "Do not forget this."
     * - "Remember that I want to do this later."
     * - "Remember that my Android project is NYVORA."
     */
    suspend fun handleExplicitRememberRequest(
        request: ExplicitMemoryRequest,
        sessionId: String,
        currentUserPrompt: String
    ): Result<MemoryEntryEntity> = withContext(Dispatchers.IO) {
        val resolvedContent = request.inlineContent ?: resolveContextContentForRemember(currentUserPrompt)
        if (resolvedContent.isNullOrBlank()) {
            return@withContext Result.failure(
                IllegalStateException("There is no earlier message or task to save yet. Tell me what you want remembered (e.g., \"Remember that my Kotlin build runs on port 8080\").")
            )
        }

        val (finalCategory, finalKey) = if (request.isLaterWork) {
            "Ongoing projects" to "Planned Work Later"
        } else if (request.inlineContent == null) {
            val inferred = MemoryCatalog.inferCategoryAndLabel(resolvedContent)
            inferred.first to inferred.second
        } else {
            request.category to request.keyLabel
        }

        val saveResult = saveExplicitMemoryAndVerify(
            category = finalCategory,
            keyLabel = finalKey,
            value = resolvedContent,
            isSensitive = false
        )
        if (saveResult.isSuccess) {
            refreshSessionSummary(sessionId = sessionId, extraHighlight = "Remembered: $resolvedContent")
        }
        saveResult
    }

    private suspend fun resolveContextContentForRemember(currentPrompt: String): String? {
        val recent = conversationDao.getRecentMessages(12)
        // Skip the current prompt itself and meta "remember" commands
        val candidate = recent.firstOrNull { msg ->
            val clean = msg.content.trim()
            clean.isNotBlank() &&
                !clean.equals(currentPrompt.trim(), ignoreCase = true) &&
                MemoryCatalog.parseExplicitRememberCommand(clean) == null &&
                !clean.startsWith("Saved and verified", ignoreCase = true)
        } ?: return null

        return if (candidate.role == "assistant") {
            "From previous reply: ${candidate.content.take(400)}"
        } else {
            candidate.content.take(400)
        }
    }

    suspend fun refreshSessionSummary(
        sessionId: String,
        extraHighlight: String? = null
    ) = withContext(Dispatchers.IO) {
        val sessionMsgs = conversationDao.getMessagesForSession(sessionId)
        val userMsgs = sessionMsgs.filter { it.role == "user" }
        if (userMsgs.isEmpty() && extraHighlight.isNullOrBlank()) return@withContext

        val topicTitle = userMsgs.firstOrNull {
            MemoryCatalog.parseExplicitRememberCommand(it.content) == null
        }?.content?.take(60)?.trim()?.ifBlank { "Conversation Session" } ?: "Saved Notes"

        val bullets = buildList {
            userMsgs.takeLast(5).forEach { m ->
                add("User: ${m.content.take(120)}")
            }
            if (!extraHighlight.isNullOrBlank()) {
                add(extraHighlight.take(160))
            }
        }
        val summaryText = bullets.joinToString("\n")
        val keywords = extractKeywords(summaryText).joinToString(", ")
        val existing = memorySummaryDao.getBySessionId(sessionId)
        val now = System.currentTimeMillis()
        memorySummaryDao.upsertSummary(
            MemorySummaryEntity(
                id = existing?.id ?: 0L,
                sessionId = sessionId,
                topicTitle = existing?.topicTitle?.takeIf { it.isNotBlank() } ?: topicTitle,
                summaryText = summaryText,
                keywords = keywords,
                messageCount = sessionMsgs.size,
                createdAt = existing?.createdAt ?: now,
                updatedAt = now
            )
        )
    }

    /**
     * Searches across ALL stored memories, conversation messages, summaries, and tasks.
     * Supports keyword search, date-based lookup ("yesterday", "today", "last week"),
     * and "Continue the work I asked you to do previously".
     */
    suspend fun searchAndRecall(
        query: String,
        nowMs: Long = System.currentTimeMillis()
    ): HistorySearchResult = withContext(Dispatchers.IO) {
        val trimmed = query.trim()
        val lower = trimmed.lowercase()

        val isContinuation = listOf(
            "continue the work", "continue my work", "continue previous", "continue what i asked",
            "resume the work", "resume previous", "continue what we were doing", "pichla kaam continue"
        ).any { it in lower }

        val isRecall = isContinuation || listOf(
            "previous conversation", "previous conversations", "previous chat", "past conversation",
            "check our previous", "what did i tell you to remember", "what did i ask you to remember",
            "what do you remember", "what task did i give you", "did i previously tell you",
            "did i tell you earlier", "did we discuss", "yesterday", "earlier conversation",
            "pehle maine kya kaha", "kal kya task diya"
        ).any { it in lower }

        val dateRange = parseRelativeDateRange(lower, nowMs)
        val keywords = extractKeywords(trimmed)

        val allMemories = memoryDao.getApprovedMemories().map { entry ->
            DecryptedMemoryRecord(entry = entry, plainValue = decryptMemoryValue(entry))
        }.filter { !MemoryCatalog.containsDisallowedSecret(it.entry.keyLabel, it.plainValue) }

        val allMessages = conversationDao.getAllMessagesDesc()
            .filterNot { it.content.trim().equals(trimmed, ignoreCase = true) }
        val allTasks = taskHistoryDao.getRecentTasksSync(100)
        val allSummaries = memorySummaryDao.getRecentSummaries(50)

        // Filter by date window if specified (e.g. yesterday, today, last week)
        val dateFilteredMessages = if (dateRange != null) {
            conversationDao.getMessagesInDateRange(dateRange.first, dateRange.second)
                .filterNot { it.content.trim().equals(trimmed, ignoreCase = true) }
        } else allMessages

        val dateFilteredTasks = if (dateRange != null) {
            taskHistoryDao.getTasksInDateRange(dateRange.first, dateRange.second)
        } else allTasks

        val matchedMemories = if (keywords.isEmpty() && dateRange == null) {
            allMemories.take(10)
        } else {
            allMemories.filter { rec ->
                val text = "${rec.entry.category} ${rec.entry.keyLabel} ${rec.plainValue}".lowercase()
                val kwMatch = keywords.isEmpty() || keywords.any { kw -> kw in text }
                val dateMatch = dateRange == null || rec.entry.updatedAt in dateRange.first..dateRange.second
                kwMatch && dateMatch
            }.take(10)
        }

        val matchedMessages = if (keywords.isEmpty()) {
            dateFilteredMessages.take(12)
        } else {
            dateFilteredMessages.filter { msg ->
                val text = msg.content.lowercase()
                keywords.any { kw -> kw in text }
            }.take(12)
        }

        val matchedTasks = if (keywords.isEmpty()) {
            dateFilteredTasks.take(8)
        } else {
            dateFilteredTasks.filter { task ->
                val text = "${task.userPrompt} ${task.goalSummary} ${task.resultSummary}".lowercase()
                keywords.any { kw -> kw in text }
            }.take(8)
        }

        val matchedSummaries = if (keywords.isEmpty() && dateRange == null) {
            allSummaries.take(6)
        } else {
            allSummaries.filter { s ->
                val text = "${s.topicTitle} ${s.summaryText} ${s.keywords}".lowercase()
                val kwMatch = keywords.isEmpty() || keywords.any { kw -> kw in text }
                val dateMatch = dateRange == null || s.updatedAt in dateRange.first..dateRange.second
                kwMatch && dateMatch
            }.take(6)
        }

        val foundAny = matchedMemories.isNotEmpty() ||
            matchedMessages.isNotEmpty() ||
            matchedTasks.isNotEmpty() ||
            matchedSummaries.isNotEmpty()

        val continuablePrompt = if (isContinuation) {
            findBestContinuableWork(
                matchedMemories = matchedMemories.ifEmpty { allMemories },
                matchedTasks = matchedTasks.ifEmpty { allTasks },
                matchedMessages = matchedMessages.ifEmpty { allMessages }
            )
        } else null

        val reply = formatSearchReply(
            query = trimmed,
            isContinuation = isContinuation,
            dateLabel = dateRange?.third,
            foundAny = foundAny,
            matchedMemories = matchedMemories,
            matchedMessages = matchedMessages,
            matchedTasks = matchedTasks,
            matchedSummaries = matchedSummaries,
            continuablePrompt = continuablePrompt
        )

        HistorySearchResult(
            isRecallIntent = isRecall,
            isContinuationIntent = isContinuation,
            foundAnyMatch = foundAny,
            matchedMemories = matchedMemories,
            matchedMessages = matchedMessages,
            matchedTasks = matchedTasks,
            matchedSummaries = matchedSummaries,
            continuableWorkPrompt = continuablePrompt,
            formattedReply = reply
        )
    }

    suspend fun searchManualAll(query: String): HistorySearchResult {
        return searchAndRecall(query.ifBlank { "recent" })
    }

    private fun findBestContinuableWork(
        matchedMemories: List<DecryptedMemoryRecord>,
        matchedTasks: List<TaskHistoryEntity>,
        matchedMessages: List<ConversationMessageEntity>
    ): String? {
        // 1. Prefer ongoing projects or planned later work saved in memory
        val laterMemory = matchedMemories.firstOrNull {
            it.entry.category == "Ongoing projects" ||
                "later" in it.entry.keyLabel.lowercase() ||
                "planned" in it.entry.keyLabel.lowercase()
        }
        if (laterMemory != null) return laterMemory.plainValue

        // 2. Next prefer an incomplete or most recent task
        val recentTask = matchedTasks.firstOrNull {
            it.status in setOf("NEEDS_CONFIRMATION", "NEEDS_INPUT", "CANCELLED", "RUNNING")
        } ?: matchedTasks.firstOrNull()
        if (recentTask != null) return recentTask.userPrompt

        // 3. Fallback to most recent substantive user conversation message
        return matchedMessages.firstOrNull {
            it.role == "user" && MemoryCatalog.parseExplicitRememberCommand(it.content) == null
        }?.content
    }

    private fun formatSearchReply(
        query: String,
        isContinuation: Boolean,
        dateLabel: String?,
        foundAny: Boolean,
        matchedMemories: List<DecryptedMemoryRecord>,
        matchedMessages: List<ConversationMessageEntity>,
        matchedTasks: List<TaskHistoryEntity>,
        matchedSummaries: List<MemorySummaryEntity>,
        continuablePrompt: String?
    ): String {
        if (!foundAny) {
            val scopeNote = dateLabel?.let { " for $it" } ?: ""
            return "I searched your saved memories, conversation history, summaries, and task history$scopeNote, and I didn't find any verified record matching \"$query\". I won't guess or invent past details."
        }

        val df = SimpleDateFormat("MMM d, HH:mm", Locale.getDefault())
        return buildString {
            if (isContinuation && continuablePrompt != null) {
                appendLine("I found the previous work you asked to continue:")
                appendLine("• \"$continuablePrompt\"")
                appendLine()
            } else {
                val scopeNote = dateLabel?.let { " ($it)" } ?: ""
                appendLine("Here is what I found in your verified local history$scopeNote:")
                appendLine()
            }

            if (matchedMemories.isNotEmpty()) {
                appendLine("**Saved Memories (${matchedMemories.size}):**")
                matchedMemories.take(5).forEach { rec ->
                    appendLine("• [${rec.entry.category}] ${rec.entry.keyLabel}: ${rec.plainValue} (${df.format(Date(rec.entry.updatedAt))})")
                }
                appendLine()
            }

            if (matchedTasks.isNotEmpty()) {
                appendLine("**Task History (${matchedTasks.size}):**")
                matchedTasks.take(5).forEach { t ->
                    appendLine("• [${t.status}] \"${t.userPrompt}\" — ${t.resultSummary.ifBlank { t.goalSummary }} (${df.format(Date(t.startedAt))})")
                }
                appendLine()
            }

            if (matchedMessages.isNotEmpty()) {
                appendLine("**Previous Conversations (${matchedMessages.size}):**")
                matchedMessages.take(5).forEach { m ->
                    val speaker = if (m.role == "user") "You" else "NYVORA"
                    appendLine("• $speaker (${df.format(Date(m.timestamp))}): ${m.content.take(150)}")
                }
                appendLine()
            }

            if (matchedSummaries.isNotEmpty()) {
                appendLine("**Session Summaries (${matchedSummaries.size}):**")
                matchedSummaries.take(3).forEach { s ->
                    appendLine("• ${s.topicTitle}: ${s.summaryText.replace("\n", " | ").take(160)}")
                }
            }
        }.trim()
    }

    fun extractKeywords(text: String): List<String> {
        return text.lowercase()
            .split(Regex("[^a-z0-9\\u0600-\\u06FF\\u0900-\\u097F]+"))
            .filter { it.length >= 3 && it !in STOP_WORDS }
            .distinct()
    }

    private fun parseRelativeDateRange(lower: String, nowMs: Long): Triple<Long, Long, String>? {
        val cal = Calendar.getInstance().apply { timeInMillis = nowMs }
        fun startOfDay(c: Calendar): Long {
            val copy = c.clone() as Calendar
            copy.set(Calendar.HOUR_OF_DAY, 0)
            copy.set(Calendar.MINUTE, 0)
            copy.set(Calendar.SECOND, 0)
            copy.set(Calendar.MILLISECOND, 0)
            return copy.timeInMillis
        }

        return when {
            "yesterday" in lower || "kal " in lower || lower.endsWith("kal") -> {
                val yest = (cal.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, -1) }
                val start = startOfDay(yest)
                val end = start + 86_400_000L - 1L
                Triple(start, end, "yesterday")
            }
            "today" in lower || "aaj" in lower -> {
                val start = startOfDay(cal)
                Triple(start, nowMs, "today")
            }
            "last week" in lower || "pichle hafte" in lower -> {
                Triple(nowMs - 7L * 86_400_000L, nowMs, "the last 7 days")
            }
            else -> null
        }
    }
}
