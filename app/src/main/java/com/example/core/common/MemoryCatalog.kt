package com.example.core.common

data class MemorySuggestion(
    val category: String,
    val keyLabel: String,
    val value: String
)

data class ExplicitMemoryRequest(
    val category: String,
    val keyLabel: String,
    val inlineContent: String?, // Null when user says "Remember this." / "Save this information." referencing prior context
    val isLaterWork: Boolean = false
)

/**
 * Defines NYVORA's 8 structured personal memory categories, enforces the sensitive-credential guard
 * (never storing passwords, API keys, PINs, OTPs, or payment secrets), parses explicit remember
 * commands ("Remember this", "Save this information", "Do not forget this", etc.), and surfaces
 * opt-in memory suggestions for conversational statements.
 */
object MemoryCatalog {

    val CATEGORIES: List<String> = listOf(
        "User preferences",
        "Communication style",
        "Frequently used applications",
        "Important user instructions",
        "Ongoing projects",
        "Previously discussed topics",
        "Frequently used commands",
        "User-approved personal information"
    )

    private val SECRET_KEY_PATTERNS = listOf(
        "password", "passcode", "pin code", "atm pin", "mpin", "tpin", "cvv", "cvc",
        "api key", "apikey", "secret key", "client secret", "private key",
        "access token", "refresh token", "auth token", "session token", "bearer token",
        "otp", "one-time password", "verification code", "2fa code",
        "credit card", "debit card", "iban", "routing number",
        "seed phrase", "recovery phrase", "jwt"
    )

    private val SECRET_VALUE_REGEX = Regex(
        "(AIza[0-9A-Za-z_-]{20,}|sk-[0-9A-Za-z]{20,}|ghp_[0-9A-Za-z]{20,}|eyJ[A-Za-z0-9_-]{10,}\\.[A-Za-z0-9_-]{10,}\\.[A-Za-z0-9_-]{10,}|-----BEGIN .* PRIVATE KEY-----)"
    )

    /**
     * Blocks storing passwords, API keys, OTPs, PINs, auth tokens, or payment secrets in personal memory.
     */
    fun containsDisallowedSecret(label: String, value: String): Boolean {
        val combinedLabel = "$label $value".lowercase()
        val trimmedValue = value.trim()
        if (SECRET_KEY_PATTERNS.any { it in combinedLabel }) return true
        if (SECRET_VALUE_REGEX.containsMatchIn(trimmedValue)) return true
        val digitsOnly = trimmedValue.filter { it.isDigit() }
        if (("card" in combinedLabel || "account" in combinedLabel) && digitsOnly.length >= 12) return true
        if (Regex("\\b(otp|code|pin)\\b").containsMatchIn(combinedLabel) && digitsOnly.length in 4..8) return true
        return false
    }

    /**
     * Parses explicit save-memory commands so NYVORA persists user-approved instructions, facts,
     * and follow-up work immediately to Room and verifies the database write before confirming.
     */
    fun parseExplicitRememberCommand(userInput: String): ExplicitMemoryRequest? {
        val trimmed = userInput.trim()
        if (trimmed.isEmpty()) return null
        val lower = trimmed.lowercase().replace(Regex("\\s+"), " ").trimEnd('.', '!', '?')

        // Direct reference phrases without inline payload
        val contextOnlyPhrases = setOf(
            "remember this", "remember this information", "save this", "save this information",
            "do not forget this", "don't forget this", "dont forget this",
            "yaad rakhna", "ise yaad rakho", "save it", "remember it"
        )
        if (lower in contextOnlyPhrases) {
            return ExplicitMemoryRequest(
                category = "Previously discussed topics",
                keyLabel = "Saved Note",
                inlineContent = null,
                isLaterWork = false
            )
        }

        // "Remember that I want to do this later" / "Remember that I want to finish X later"
        if ("want to do this later" in lower || "do this later" in lower || "remind me later to" in lower) {
            val remainder = trimmed
                .replaceFirst(Regex("(?i)^(?:please\\s+)?(?:remember(?:\\s+that)?|do\\s+not\\s+forget|don'?t\\s+forget|save(?:\\s+this(?:\\s+information)?)?)[:\\s,-]*"), "")
                .trim()
            val payload = if (remainder.equals("I want to do this later", ignoreCase = true) ||
                remainder.equals("i want to do this later.", ignoreCase = true) ||
                remainder.length < 10
            ) {
                null
            } else {
                remainder
            }
            return ExplicitMemoryRequest(
                category = "Ongoing projects",
                keyLabel = "Planned Later Work",
                inlineContent = payload,
                isLaterWork = true
            )
        }

        // Explicit prefix triggers with inline payload
        val prefixPatterns = listOf(
            Regex("^(?:please\\s+)?remember\\s+that\\s+(.+)$", RegexOption.IGNORE_CASE),
            Regex("^(?:please\\s+)?remember\\s+this\\s*[:\\-,]?\\s+(.+)$", RegexOption.IGNORE_CASE),
            Regex("^(?:please\\s+)?remember\\s*[:\\-,]?\\s+(.+)$", RegexOption.IGNORE_CASE),
            Regex("^(?:please\\s+)?save\\s+(?:this\\s+)?information\\s*[:\\-,]?\\s+(.+)$", RegexOption.IGNORE_CASE),
            Regex("^(?:please\\s+)?save\\s+this\\s*[:\\-,]?\\s+(.+)$", RegexOption.IGNORE_CASE),
            Regex("^(?:please\\s+)?(?:do\\s+not|don'?t)\\s+forget\\s+(?:that\\s+)?(.+)$", RegexOption.IGNORE_CASE),
            Regex("^yaad\\s+rakhna\\s+(?:ke\\s+)?(.+)$", RegexOption.IGNORE_CASE)
        )

        for (regex in prefixPatterns) {
            val match = regex.find(trimmed) ?: continue
            val extracted = match.groupValues[1].trim()
            if (extracted.equals("this", ignoreCase = true) ||
                extracted.equals("this information", ignoreCase = true) ||
                extracted.equals("it", ignoreCase = true)
            ) {
                return ExplicitMemoryRequest(
                    category = "Previously discussed topics",
                    keyLabel = "Saved Note",
                    inlineContent = null,
                    isLaterWork = false
                )
            }
            if (extracted.length >= 3) {
                val (cat, key) = inferCategoryAndLabel(extracted)
                return ExplicitMemoryRequest(
                    category = cat,
                    keyLabel = key,
                    inlineContent = extracted,
                    isLaterWork = "later" in extracted.lowercase() || "project" in extracted.lowercase()
                )
            }
        }

        return null
    }

    fun inferCategoryAndLabel(content: String): Pair<String, String> {
        val lower = content.lowercase()
        return when {
            listOf("later", "project", "build", "app", "kotlin", "coding", "work", "feature", "task").any { it in lower } ->
                "Ongoing projects" to "Saved Work / Project"
            listOf("prefer", "favorite", "favourite", "like", "love", "hate", "dislike").any { it in lower } ->
                "User preferences" to "User Preference"
            listOf("reply in", "speak", "tone", "urdu", "english", "concise", "short", "formal", "casual").any { it in lower } ->
                "Communication style" to "Communication Preference"
            listOf("always", "never", "must", "instruction", "rule").any { it in lower } ->
                "Important user instructions" to "User Instruction"
            listOf("my name", "i live", "birthday", "degree", "job", "engineer", "student").any { it in lower } ->
                "User-approved personal information" to "Personal Fact"
            else -> "Important user instructions" to "Remembered Note"
        }
    }

    /**
     * Detects non-sensitive user preferences or ongoing projects that could be remembered,
     * returning a suggestion ONLY so the UI can ask the user for explicit approval.
     */
    fun detectMemorySuggestion(userInput: String): MemorySuggestion? {
        val trimmed = userInput.trim()
        if (trimmed.length < 10 || trimmed.length > 180) return null
        val lower = trimmed.lowercase()
        if (containsDisallowedSecret(trimmed, trimmed)) return null

        return when {
            "remember that " in lower || "always remember " in lower -> {
                MemorySuggestion("Important user instructions", "User Instruction", trimmed)
            }
            "i prefer " in lower || "always reply in " in lower || "mujhe urdu" in lower || "roman urdu mein" in lower -> {
                MemorySuggestion("Communication style", "Preferred Style", trimmed)
            }
            "working on " in lower || "my project is " in lower || "building an app" in lower -> {
                MemorySuggestion("Ongoing projects", "Active Project", trimmed)
            }
            else -> null
        }
    }
}
