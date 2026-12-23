package com.example.core.common

import java.util.Calendar
import java.util.concurrent.TimeUnit

sealed class ParsedPersonalIntent {
    data class CreateNote(
        val title: String,
        val content: String,
        val tag: String = "General"
    ) : ParsedPersonalIntent()

    data class CreateReminder(
        val title: String,
        val dueAtMs: Long?,
        val recurrence: String = "NONE",
        val priority: String = "MEDIUM",
        val dueLabel: String = "",
        val needsTimeClarification: Boolean = false
    ) : ParsedPersonalIntent()

    data class QueryNotes(val searchQuery: String = "") : ParsedPersonalIntent()
    data class QueryReminders(val searchQuery: String = "") : ParsedPersonalIntent()
}

/**
 * Lightweight natural-language parser for explicit Note, To-Do, and Reminder requests
 * in English, Roman Urdu, and mixed Urdu-English phrases.
 * Ambiguous conversational prompts return null so Gemini handles them naturally.
 */
object NaturalLanguagePersonalParser {

    private val NOTE_CREATE_PREFIXES = listOf(
        "take a note", "make a note", "add a note", "create a note", "save a note", "note down",
        "write a note", "new note", "note:", "aik note likho", "ek note likho", "note likho",
        "note save karo", "note banao", "note kar lo", "yaad rakhne ke liye note"
    )

    private val REMINDER_CREATE_PREFIXES = listOf(
        "remind me to ", "remind me ", "set a reminder to ", "set reminder to ", "set a reminder for ",
        "set reminder for ", "add a reminder ", "create a reminder ", "add todo ", "add to-do ",
        "add task ", "yaad dilana ", "mujhe yaad dilana ", "mujhe yaad dilao ", "mujhe yaad dila dena ", "reminder lagao ",
        "reminder set karo ", "reminder banao ", "task add karo "
    )

    private val QUERY_NOTES_TRIGGERS = listOf(
        "show my notes", "list my notes", "read my notes", "my notes", "open my notes",
        "mere notes dikhao", "notes dikhao", "mere notes"
    )

    private val QUERY_REMINDERS_TRIGGERS = listOf(
        "show my reminders", "list my reminders", "my reminders", "what are my reminders",
        "show my tasks", "my tasks", "my todo", "my to-do", "mere reminders dikhao",
        "reminders dikhao", "mere tasks dikhao"
    )

    private val RELATIVE_TIME_REGEX = Regex(
        """\b(?:in|after|baad)\s+(\d{1,3})\s*(min|mins|minute|minutes|m|hr|hrs|hour|hours|h|ghante|ghanta|day|days|din)\b""",
        RegexOption.IGNORE_CASE
    )
    private val ROMAN_URDU_TIME_REGEX = Regex(
        """\b(\d{1,3})\s*(min|mins|minute|minutes|ghante|ghanta|hour|hours|din|days)\s*(?:baad|mein|me|after)\b""",
        RegexOption.IGNORE_CASE
    )
    private val EXPLICIT_CLOCK_REGEX = Regex(
        """\b(?:at\s+)?(\d{1,2})(?::(\d{2}))?\s*(am|pm)\b""",
        RegexOption.IGNORE_CASE
    )
    private val CLOCK_24H_REGEX = Regex(
        """\b(?:at\s+)?([01]?\d|2[0-3]):([0-5]\d)\b""",
        RegexOption.IGNORE_CASE
    )
    private val URDU_BAJE_REGEX = Regex(
        """\b(?:(subah|morning|dopahar|afternoon|shaam|evening|raat|night)\s+)?(\d{1,2})(?::(\d{2}))?\s*baje\b""",
        RegexOption.IGNORE_CASE
    )

    fun parse(rawInput: String, nowMs: Long = System.currentTimeMillis()): ParsedPersonalIntent? {
        val text = rawInput.trim()
        if (text.length < 4) return null
        val lower = text.lowercase()

        // Query intents
        if (QUERY_NOTES_TRIGGERS.any { lower == it || lower.startsWith("$it ") || lower.contains(it) && lower.length < 40 }) {
            val cleaned = QUERY_NOTES_TRIGGERS.fold(lower) { acc, p -> acc.replace(p, "") }
                .replace(Regex("""\b(about|for|search|find|ke bare mein)\b"""), "")
                .trim()
            return ParsedPersonalIntent.QueryNotes(cleaned)
        }
        if (QUERY_REMINDERS_TRIGGERS.any { lower == it || lower.startsWith("$it ") || lower.contains(it) && lower.length < 45 }) {
            val cleaned = QUERY_REMINDERS_TRIGGERS.fold(lower) { acc, p -> acc.replace(p, "") }
                .replace(Regex("""\b(about|for|pending|today)\b"""), "")
                .trim()
            return ParsedPersonalIntent.QueryReminders(cleaned)
        }

        // Create Note intent
        val notePrefix = NOTE_CREATE_PREFIXES.firstOrNull { lower.startsWith(it) }
        if (notePrefix != null) {
            val body = text.substring(notePrefix.length)
                .trim()
                .removePrefix(":")
                .removePrefix("-")
                .trim()
                .replace(Regex("""^(that|ke|saying)\s+""", RegexOption.IGNORE_CASE), "")
                .trim()
            if (body.isBlank()) return null
            val title = body.split(Regex("""[.!?\n]""")).firstOrNull()?.trim()?.take(48).orEmpty()
                .ifBlank { body.take(48) }
            val tag = inferNoteTag(body)
            return ParsedPersonalIntent.CreateNote(title = title, content = body, tag = tag)
        }

        // Create Reminder / To-Do intent
        val remPrefix = REMINDER_CREATE_PREFIXES.firstOrNull { lower.startsWith(it) }
        if (remPrefix != null) {
            val remainder = text.substring(remPrefix.length)
                .trim()
                .removePrefix(":")
                .removePrefix("-")
                .trim()
            if (remainder.isBlank()) return null

            val recurrence = when {
                lower.contains("every day") || lower.contains("daily") || lower.contains("rozana") || lower.contains("har roz") -> "DAILY"
                lower.contains("every week") || lower.contains("weekly") || lower.contains("har hafte") -> "WEEKLY"
                else -> "NONE"
            }

            val priority = when {
                lower.contains("urgent") || lower.contains("important") || lower.contains("zaroori") || lower.contains("high priority") -> "HIGH"
                lower.contains("low priority") || lower.contains("whenever") -> "LOW"
                else -> "MEDIUM"
            }

            val parsedTime = extractTimeAndCleanTitle(remainder, nowMs)
            val title = parsedTime.cleanedText
                .replace(Regex("""\b(every day|daily|every week|weekly|rozana|har roz|har hafte|urgent|high priority|low priority)\b""", RegexOption.IGNORE_CASE), "")
                .replace(Regex("""\s{2,}"""), " ")
                .trim(' ', ',', '-', ':')
                .ifBlank { remainder }

            return ParsedPersonalIntent.CreateReminder(
                title = title,
                dueAtMs = parsedTime.dueMs,
                recurrence = recurrence,
                priority = priority,
                dueLabel = parsedTime.dueLabel,
                needsTimeClarification = parsedTime.needsClarification
            )
        }

        return null
    }

    private data class ParsedTime(
        val dueMs: Long?,
        val dueLabel: String,
        val cleanedText: String,
        val needsClarification: Boolean
    )

    private fun extractClockHourMinute(input: String): Triple<Int, Int, IntRange>? {
        EXPLICIT_CLOCK_REGEX.find(input)?.let { m ->
            val rawHour = m.groupValues[1].toIntOrNull() ?: return@let
            if (rawHour !in 1..12) return@let
            val minute = m.groupValues[2].toIntOrNull()?.coerceIn(0, 59) ?: 0
            val ampm = m.groupValues[3].lowercase()
            val hour24 = when {
                ampm == "am" && rawHour == 12 -> 0
                ampm == "pm" && rawHour != 12 -> rawHour + 12
                else -> rawHour
            }
            return Triple(hour24, minute, m.range)
        }
        URDU_BAJE_REGEX.find(input)?.let { m ->
            val period = m.groupValues[1].lowercase()
            val rawHour = m.groupValues[2].toIntOrNull() ?: return@let
            if (rawHour !in 1..12) return@let
            val minute = m.groupValues[3].toIntOrNull()?.coerceIn(0, 59) ?: 0
            val hour24 = when {
                period in setOf("shaam", "evening", "raat", "night") && rawHour < 12 -> rawHour + 12
                period in setOf("dopahar", "afternoon") && rawHour in 1..7 -> rawHour + 12
                period in setOf("subah", "morning") && rawHour == 12 -> 0
                else -> rawHour
            }
            return Triple(hour24, minute, m.range)
        }
        CLOCK_24H_REGEX.find(input)?.let { m ->
            val hour24 = m.groupValues[1].toIntOrNull() ?: return@let
            val minute = m.groupValues[2].toIntOrNull() ?: return@let
            return Triple(hour24, minute, m.range)
        }
        return null
    }

    private fun formatClockLabel(hour24: Int, minute: Int): String {
        val ampm = if (hour24 >= 12) "PM" else "AM"
        val hour12 = when {
            hour24 == 0 -> 12
            hour24 > 12 -> hour24 - 12
            else -> hour24
        }
        return "%d:%02d %s".format(hour12, minute, ampm)
    }

    private fun extractTimeAndCleanTitle(input: String, nowMs: Long): ParsedTime {
        val m1 = RELATIVE_TIME_REGEX.find(input) ?: ROMAN_URDU_TIME_REGEX.find(input)
        if (m1 != null) {
            val value = m1.groupValues[1].toLongOrNull() ?: 0L
            val unit = m1.groupValues[2].lowercase()
            if (value > 0L) {
                val deltaMs = when {
                    unit.startsWith("min") || unit == "m" -> TimeUnit.MINUTES.toMillis(value)
                    unit.startsWith("h") || unit.startsWith("ghant") -> TimeUnit.HOURS.toMillis(value)
                    unit.startsWith("d") -> TimeUnit.DAYS.toMillis(value)
                    else -> TimeUnit.MINUTES.toMillis(value)
                }
                val label = when {
                    unit.startsWith("min") || unit == "m" -> "in $value min"
                    unit.startsWith("h") || unit.startsWith("ghant") -> "in $value hr"
                    else -> "in $value day(s)"
                }
                val stripped = input.removeRange(m1.range).trim()
                return ParsedTime(nowMs + deltaMs, label, stripped, needsClarification = false)
            }
        }

        val clockMatch = extractClockHourMinute(input)
        val hasTomorrow = Regex("""\b(tomorrow|kal)\b""", RegexOption.IGNORE_CASE).containsMatchIn(input)
        val hasTonight = Regex("""\b(tonight|aaj raat)\b""", RegexOption.IGNORE_CASE).containsMatchIn(input)

        if (hasTomorrow) {
            val hour = clockMatch?.first ?: 9
            val minute = clockMatch?.second ?: 0
            val cal = Calendar.getInstance().apply {
                timeInMillis = nowMs
                add(Calendar.DAY_OF_YEAR, 1)
                set(Calendar.HOUR_OF_DAY, hour)
                set(Calendar.MINUTE, minute)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }
            var stripped = if (clockMatch != null) input.removeRange(clockMatch.third) else input
            stripped = stripped
                .replace(Regex("""\b(tomorrow|kal|morning|subah|at|par|pe)\b""", RegexOption.IGNORE_CASE), "")
                .replace(Regex("""\s{2,}"""), " ")
                .trim()
            return ParsedTime(
                dueMs = cal.timeInMillis,
                dueLabel = "tomorrow ${formatClockLabel(hour, minute)}",
                cleanedText = stripped,
                needsClarification = clockMatch == null
            )
        }

        if (hasTonight) {
            val hour = clockMatch?.first ?: 20
            val minute = clockMatch?.second ?: 0
            val cal = Calendar.getInstance().apply {
                timeInMillis = nowMs
                set(Calendar.HOUR_OF_DAY, hour)
                set(Calendar.MINUTE, minute)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
                if (timeInMillis <= nowMs) add(Calendar.DAY_OF_YEAR, 1)
            }
            var stripped = if (clockMatch != null) input.removeRange(clockMatch.third) else input
            stripped = stripped
                .replace(Regex("""\b(tonight|aaj raat|at|par|pe)\b""", RegexOption.IGNORE_CASE), "")
                .replace(Regex("""\s{2,}"""), " ")
                .trim()
            return ParsedTime(
                dueMs = cal.timeInMillis,
                dueLabel = "tonight ${formatClockLabel(hour, minute)}",
                cleanedText = stripped,
                needsClarification = clockMatch == null
            )
        }

        if (clockMatch != null) {
            val hour = clockMatch.first
            val minute = clockMatch.second
            val cal = Calendar.getInstance().apply {
                timeInMillis = nowMs
                set(Calendar.HOUR_OF_DAY, hour)
                set(Calendar.MINUTE, minute)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
                if (timeInMillis <= nowMs) add(Calendar.DAY_OF_YEAR, 1)
            }
            val stripped = input.removeRange(clockMatch.third)
                .replace(Regex("""\b(today|aaj|at|par|pe)\b""", RegexOption.IGNORE_CASE), "")
                .replace(Regex("""\s{2,}"""), " ")
                .trim()
            return ParsedTime(
                dueMs = cal.timeInMillis,
                dueLabel = formatClockLabel(hour, minute),
                cleanedText = stripped,
                needsClarification = false
            )
        }

        return ParsedTime(null, "", input, needsClarification = false)
    }

    private fun inferNoteTag(text: String): String {
        val lower = text.lowercase()
        return when {
            lower.contains("buy") || lower.contains("shop") || lower.contains("grocery") || lower.contains("khareed") -> "Shopping"
            lower.contains("work") || lower.contains("meeting") || lower.contains("project") || lower.contains("office") -> "Work"
            lower.contains("study") || lower.contains("exam") || lower.contains("book") || lower.contains("class") -> "Study"
            lower.contains("idea") || lower.contains("app") || lower.contains("design") -> "Ideas"
            else -> "General"
        }
    }
}
