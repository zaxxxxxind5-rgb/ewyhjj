package com.example.core.common

/**
 * Verified female-only Gemini Live HD voice catalog.
 * Male voices are strictly excluded across the entire application.
 */
data class FemaleVoiceProfile(
    val id: String,
    val displayName: String,
    val tone: String,
    val description: String,
    val isDefault: Boolean = false
)

object FemaleVoiceCatalog {
    const val DEFAULT_VOICE_ID = "Sulafat"

    val voices: List<FemaleVoiceProfile> = listOf(
        FemaleVoiceProfile("Sulafat", "Sulafat", "Warm", "Warm, natural, empathetic default NYVORA voice", isDefault = true),
        FemaleVoiceProfile("Aoede", "Aoede", "Breezy", "Light, conversational, friendly cadence"),
        FemaleVoiceProfile("Kore", "Kore", "Firm", "Clear, composed, confident articulation"),
        FemaleVoiceProfile("Zephyr", "Zephyr", "Bright", "Crisp, energetic, upbeat tone"),
        FemaleVoiceProfile("Achernar", "Achernar", "Soft", "Gentle, calm, soothing tone"),
        FemaleVoiceProfile("Autonoe", "Autonoe", "Bright", "Polished, articulate, expressive voice"),
        FemaleVoiceProfile("Callirrhoe", "Callirrhoe", "Easy-going", "Relaxed, approachable everyday tone"),
        FemaleVoiceProfile("Despina", "Despina", "Smooth", "Fluid, refined, balanced delivery"),
        FemaleVoiceProfile("Erinome", "Erinome", "Clear", "Crisp, high-clarity instructional tone"),
        FemaleVoiceProfile("Gacrux", "Gacrux", "Mature", "Thoughtful, grounded, steady voice"),
        FemaleVoiceProfile("Laomedeia", "Laomedeia", "Upbeat", "Cheerful, engaging conversational voice"),
        FemaleVoiceProfile("Leda", "Leda", "Youthful", "Fresh, vibrant, friendly voice"),
        FemaleVoiceProfile("Pulcherrima", "Pulcherrima", "Forward", "Direct, attentive, responsive tone"),
        FemaleVoiceProfile("Vindemiatrix", "Vindemiatrix", "Gentle", "Soft-spoken, considerate, calm voice")
    )

    private val allowedIds: Set<String> = voices.map { it.id }.toSet()

    fun resolveSafeFemaleVoice(requestedId: String?): FemaleVoiceProfile {
        val candidate = voices.firstOrNull { it.id.equals(requestedId, ignoreCase = true) }
        return candidate ?: voices.first { it.id == DEFAULT_VOICE_ID }
    }

    fun isAllowedFemaleVoice(voiceId: String?): Boolean {
        return voiceId != null && allowedIds.any { it.equals(voiceId, ignoreCase = true) }
    }
}
