package com.example.core.common

import org.json.JSONArray
import org.json.JSONObject

data class ImportedConversationMessage(
    val sessionTitle: String,
    val role: String, // "user" or "assistant"
    val content: String,
    val timestampMs: Long
)

data class ChatImportResult(
    val conversationCount: Int,
    val messages: List<ImportedConversationMessage>,
    val skippedCount: Int
)

/**
 * Parses user-authorized ChatGPT / JSON conversation export files provided directly by the user.
 * Never attempts automatic access to any external account or private service.
 */
object ChatGptExportImporter {

    private const val MAX_MESSAGES = 500
    private const val MAX_INPUT_CHARS = 3_000_000

    fun parseExportJson(rawJson: String): Result<ChatImportResult> = runCatching {
        require(rawJson.isNotBlank()) { "Export file is empty." }
        require(rawJson.length <= MAX_INPUT_CHARS) { "Export file exceeds safe 3 MB import limit." }

        val trimmed = rawJson.trim()
        val parsed = mutableListOf<ImportedConversationMessage>()
        var convCount = 0
        var skipped = 0

        if (trimmed.startsWith("[")) {
            val arr = JSONArray(trimmed)
            for (i in 0 until arr.length()) {
                if (parsed.size >= MAX_MESSAGES) {
                    skipped += arr.length() - i
                    break
                }
                val item = arr.optJSONObject(i) ?: continue
                if (item.has("mapping")) {
                    // Official ChatGPT conversations.json entry
                    convCount++
                    val title = item.optString("title", "Imported Conversation").ifBlank { "Imported Conversation" }
                    val mapping = item.optJSONObject("mapping") ?: continue
                    val keys = mapping.keys()
                    while (keys.hasNext() && parsed.size < MAX_MESSAGES) {
                        val node = mapping.optJSONObject(keys.next()) ?: continue
                        val msg = node.optJSONObject("message") ?: continue
                        val role = msg.optJSONObject("author")?.optString("role").orEmpty()
                        if (role != "user" && role != "assistant") {
                            skipped++
                            continue
                        }
                        val contentObj = msg.optJSONObject("content") ?: continue
                        val parts = contentObj.optJSONArray("parts")
                        val text = if (parts != null) {
                            (0 until parts.length())
                                .mapNotNull { idx -> parts.optString(idx).takeIf { it.isNotBlank() } }
                                .joinToString("\n")
                        } else {
                            contentObj.optString("text", "")
                        }
                        if (text.isBlank()) {
                            skipped++
                            continue
                        }
                        val tsSec = msg.optDouble("create_time", 0.0)
                        val tsMs = if (tsSec > 0.0) (tsSec * 1000.0).toLong() else System.currentTimeMillis()
                        parsed += ImportedConversationMessage(
                            sessionTitle = title.take(80),
                            role = role,
                            content = text.take(4000),
                            timestampMs = tsMs
                        )
                    }
                } else if (item.has("role") && item.has("content")) {
                    // Simple [{role, content, timestamp?}] export
                    val role = item.optString("role").lowercase()
                    val content = item.optString("content")
                    if ((role == "user" || role == "assistant") && content.isNotBlank()) {
                        val ts = item.optLong("timestamp", System.currentTimeMillis())
                        parsed += ImportedConversationMessage(
                            sessionTitle = item.optString("title", "Imported Chat").take(80),
                            role = role,
                            content = content.take(4000),
                            timestampMs = ts
                        )
                    } else {
                        skipped++
                    }
                }
            }
            if (convCount == 0 && parsed.isNotEmpty()) convCount = 1
        } else if (trimmed.startsWith("{")) {
            val obj = JSONObject(trimmed)
            val msgs = obj.optJSONArray("messages")
            if (msgs != null) {
                val title = obj.optString("title", "Imported Chat").take(80)
                convCount = 1
                for (i in 0 until msgs.length()) {
                    if (parsed.size >= MAX_MESSAGES) {
                        skipped += msgs.length() - i
                        break
                    }
                    val m = msgs.optJSONObject(i) ?: continue
                    val role = m.optString("role").lowercase()
                    val content = m.optString("content")
                    if ((role == "user" || role == "assistant") && content.isNotBlank()) {
                        parsed += ImportedConversationMessage(
                            sessionTitle = title,
                            role = role,
                            content = content.take(4000),
                            timestampMs = m.optLong("timestamp", System.currentTimeMillis())
                        )
                    } else skipped++
                }
            }
        } else {
            error("Unsupported format. Select a ChatGPT JSON export or messages JSON file.")
        }

        val sorted = parsed.sortedBy { it.timestampMs }
        ChatImportResult(convCount, sorted, skipped)
    }
}
