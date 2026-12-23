package com.example.core.common

enum class DetectedLanguage(val code: String, val displayName: String) {
    ENGLISH("en", "English"),
    URDU("ur", "Urdu (اردو)"),
    ROMAN_URDU("ur-Latn", "Roman Urdu"),
    HINDI("hi", "Hindi (हिन्दी)"),
    MIXED("mixed", "Multilingual")
}

object LanguageHelper {
    private val urduScriptRegex = Regex("[\\u0600-\\u06FF]+")
    private val hindiScriptRegex = Regex("[\\u0900-\\u097F]+")

    private val romanUrduMarkers = setOf(
        "khol", "kholo", "chala", "chalao", "karo", "kardo", "bhejo", "bhej",
        "mujhe", "yaar", "bhai", "dekhna", "dekh", "sunao", "band", "dhundo",
        "dhund", "likho", "padho", "batana", "batao", "kya", "kaise", "kaisa",
        "kaisi", "hai", "hain", "hoon", "ho", "aur", "mein", "pe", "par",
        "karna", "chahiye", "mera", "meri", "mere", "acha", "theek", "shukriya",
        "zara", "jaldi", "abhi", "wapas", "neeche", "upar", "aage", "peeche",
        "gaana", "tasveer", "paigham", "khabar", "waqt", "mausam"
    )

    fun detectLanguage(input: String): DetectedLanguage {
        val trimmed = input.trim()
        if (trimmed.isEmpty()) return DetectedLanguage.ENGLISH

        val hasUrdu = urduScriptRegex.containsMatchIn(trimmed)
        val hasHindi = hindiScriptRegex.containsMatchIn(trimmed)
        val words = trimmed.lowercase()
            .replace(Regex("[^a-z0-9\\s]"), " ")
            .split(Regex("\\s+"))
            .filter { it.isNotBlank() }

        val romanUrduHits = words.count { it in romanUrduMarkers }
        val hasEnglishWords = words.any { it !in romanUrduMarkers && it.length >= 2 }

        return when {
            hasUrdu && hasEnglishWords -> DetectedLanguage.MIXED
            hasUrdu -> DetectedLanguage.URDU
            hasHindi && hasEnglishWords -> DetectedLanguage.MIXED
            hasHindi -> DetectedLanguage.HINDI
            romanUrduHits >= 2 && hasEnglishWords -> DetectedLanguage.ROMAN_URDU
            romanUrduHits >= 1 && words.size <= 5 -> DetectedLanguage.ROMAN_URDU
            romanUrduHits >= 3 -> DetectedLanguage.ROMAN_URDU
            else -> DetectedLanguage.ENGLISH
        }
    }

    fun buildLanguageInstruction(preferredCode: String, detected: DetectedLanguage): String {
        return when (preferredCode) {
            "ur" -> "Respond primarily in natural, polite Urdu (اردو script) unless the user clearly switches."
            "ur-Latn" -> "Respond primarily in natural, warm Roman Urdu."
            "hi" -> "Respond primarily in natural, polite Hindi."
            "en" -> "Respond in clear, warm English."
            else -> when (detected) {
                DetectedLanguage.URDU -> "The user wrote/spoke in Urdu. Respond naturally in Urdu (matching their script and tone)."
                DetectedLanguage.ROMAN_URDU -> "The user is using Roman Urdu (e.g., 'YouTube khol do'). Understand their intent directly and reply naturally in warm Roman Urdu or clear mixed Urdu-English."
                DetectedLanguage.HINDI -> "The user is using Hindi. Respond naturally in Hindi."
                DetectedLanguage.MIXED -> "The user is mixing languages naturally. Reply in the same natural multilingual style without awkward literal translation."
                DetectedLanguage.ENGLISH -> "Respond in warm, natural, concise English."
            }
        }
    }
}
