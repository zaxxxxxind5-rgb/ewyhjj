package com.example.core.common

import com.example.core.database.ConversationMessageEntity
import com.example.core.database.MemoryEntryEntity
import com.example.core.security.KeystoreCryptoManager
import kotlin.math.max

data class RankedMemory(
    val entry: MemoryEntryEntity,
    val decryptedValue: String,
    val score: Double
)

/**
 * Scores and retrieves stored long-term memories by query keyword/project/category relevance,
 * recency, and personal preference priority, and builds thoughtful, grounded responses for
 * "What kind of person am I?" without inventing facts or psychological diagnoses.
 */
object MemoryRetrievalEngine {

    private val PROFILE_PATTERNS = listOf(
        "what kind of person am i",
        "who am i",
        "describe my personality",
        "what do you know about me",
        "tell me about myself",
        "mere bare mein kya janti ho",
        "main kaisa insan hoon",
        "mera nature kaisa hai"
    )

    private val DEVELOPER_PATTERNS = listOf(
        "who developed you",
        "who is your developer",
        "who is the developer",
        "your developer name",
        "developer name",
        "who created you",
        "who built you",
        "who made you",
        "who programmed you",
        "who designed you",
        "tumhe kisne banaya",
        "kisne banaya hai",
        "aapke developer ka naam",
        "tumhare developer ka naam",
        "developer kaun hai"
    )

    const val DEVELOPER_IDENTITY_RESPONSE = "My developer's name is Arman."

    fun isDeveloperIdentityQuestion(prompt: String): Boolean {
        val lower = prompt.lowercase().trim()
        return DEVELOPER_PATTERNS.any { it in lower } ||
            (lower.contains("developer") && (lower.contains("who") || lower.contains("name") || lower.contains("kaun") || lower.contains("naam")))
    }

    fun isPersonalProfileQuestion(prompt: String): Boolean {
        val lower = prompt.lowercase().trim()
        return PROFILE_PATTERNS.any { it in lower }
    }

    fun scoreAndRetrieve(
        query: String,
        memories: List<MemoryEntryEntity>,
        cryptoManager: KeystoreCryptoManager,
        limit: Int = 12
    ): List<RankedMemory> {
        if (memories.isEmpty()) return emptyList()
        val now = System.currentTimeMillis()
        val queryTokens = tokenize(query)

        return memories.filter { it.userApproved }.mapNotNull { entry ->
            val plainVal = if (entry.isSensitive) {
                runCatching { cryptoManager.decrypt(entry.valuePayload) }.getOrNull().orEmpty()
            } else {
                entry.valuePayload
            }
            if (MemoryCatalog.containsDisallowedSecret(entry.keyLabel, plainVal)) return@mapNotNull null

            val combinedLower = "${entry.category} ${entry.keyLabel} $plainVal".lowercase()
            val entryTokens = tokenize(combinedLower)

            // 1. Keyword/concept overlap score
            val overlapCount = queryTokens.count { qTok ->
                entryTokens.any { eTok -> eTok == qTok || (qTok.length >= 4 && eTok.contains(qTok)) }
            }
            var score = overlapCount * 3.0

            // 2. Category importance baseline (preferences & instructions remain always slightly relevant)
            score += when (entry.category) {
                "Important user instructions", "Communication style" -> 2.4
                "Ongoing projects", "User preferences" -> 1.9
                "Previously discussed topics", "Frequently used commands" -> 1.4
                else -> 1.0
            }

            // 3. Recency boost (smooth decay across ~14 days)
            val ageHours = max(0L, now - entry.updatedAt).toDouble() / 3_600_000.0
            val recencyBoost = 1.5 / (1.0 + ageHours / 72.0)
            score += recencyBoost

            RankedMemory(entry = entry, decryptedValue = plainVal, score = score)
        }.sortedByDescending { it.score }
            .take(limit)
    }

    fun summarizeConversationHistory(
        messages: List<ConversationMessageEntity>,
        maxBullets: Int = 6
    ): String {
        if (messages.isEmpty()) return "No conversation history recorded yet."
        val recentUserMsgs = messages.filter { it.role == "user" }.takeLast(maxBullets)
        if (recentUserMsgs.isEmpty()) return "No recent user topics found."
        return recentUserMsgs.joinToString("\n") { m ->
            "- User discussed (${m.detectedLanguage}): ${m.content.take(120)}"
        }
    }

    /**
     * Generates a thoughtful, evidence-based personal summary when user asks "What kind of person am I?",
     * explicitly separating Observed Facts (memories + chat patterns) from Gentle Conversational
     * Impressions, without claiming medical/psychological diagnoses or fabricating facts.
     */
    fun buildPersonalProfileSummary(
        userName: String,
        memories: List<MemoryEntryEntity>,
        recentMessages: List<ConversationMessageEntity>,
        cryptoManager: KeystoreCryptoManager
    ): String {
        val approved = memories.filter { it.userApproved }.mapNotNull { entry ->
            val v = if (entry.isSensitive) runCatching { cryptoManager.decrypt(entry.valuePayload) }.getOrNull().orEmpty() else entry.valuePayload
            if (v.isBlank() || MemoryCatalog.containsDisallowedSecret(entry.keyLabel, v)) null else entry to v
        }
        val userMsgs = recentMessages.filter { it.role == "user" }.map { it.content }

        if (approved.isEmpty() && userMsgs.size < 2) {
            return "Based on what we've shared so far, $userName, I don't have enough saved memories or conversation history yet to paint a full picture — and I prefer being honest rather than guessing! As we talk more or you approve personal notes in Memory Settings, I'll learn your projects, style, and preferences accurately."
        }

        val languagesUsed = recentMessages.filter { it.role == "user" }.map { it.detectedLanguage }.distinct()
        val hasTechTopics = userMsgs.any { msg ->
            listOf("kotlin", "android", "app", "code", "gradle", "bug", "error", "ai", "jarvis", "nyvora").any { it in msg.lowercase() }
        }
        val politeSignals = userMsgs.count { msg ->
            listOf("please", "thank", "shukriya", "kindly", "yaar").any { it in msg.lowercase() }
        }

        return buildString {
            appendLine("Here is a thoughtful summary based strictly on what I have observed in your approved memories and recent conversations, $userName:")
            appendLine()
            appendLine("**Observed Facts:**")
            if (approved.isNotEmpty()) {
                approved.take(6).forEach { (m, v) ->
                    appendLine("• ${m.category} — ${m.keyLabel}: $v")
                }
            } else {
                appendLine("• No long-term personal memory entries saved yet.")
            }
            if (languagesUsed.isNotEmpty()) {
                appendLine("• Languages used in chat: ${languagesUsed.joinToString(", ")}")
            }
            if (hasTechTopics) {
                appendLine("• Frequent focus on Android development, mobile automation, and AI tooling.")
            }

            appendLine()
            appendLine("**Gentle Conversational Impressions (not a psychological diagnosis):**")
            val impressions = buildList {
                if (hasTechTopics) add("Curious, hands-on builder mindset — you enjoy solving real technical challenges and refining tools until they work reliably.")
                if (politeSignals > 0) add("Polite and direct in communication — you appreciate respectful, clear collaboration.")
                if (userMsgs.any { "urdu" in it.lowercase() || "khol" in it.lowercase() || "karo" in it.lowercase() }) {
                    add("Comfortable switching naturally across languages for fast everyday communication.")
                }
                if (isEmpty()) add("Goal-oriented and practical — you use your assistant for clear tasks and straightforward answers.")
            }
            impressions.forEach { appendLine("• $it") }
        }.trim()
    }

    private fun tokenize(text: String): Set<String> {
        return text.lowercase()
            .split(Regex("[^a-z0-9\\u0600-\\u06FF\\u0900-\\u097F]+"))
            .filter { it.length >= 3 }
            .toSet()
    }
}
