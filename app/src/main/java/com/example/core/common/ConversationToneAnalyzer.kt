package com.example.core.common

enum class ConversationalTone(val label: String) {
    HAPPY_APPRECIATIVE("Warm & Positive"),
    EXCITED("Enthusiastic"),
    FRUSTRATED("Calm & Solution-Focused"),
    ANGER("De-escalating & Calm"),
    CONFUSED("Clear & Step-by-Step"),
    CURIOSITY("Curious & Explorative"),
    SURPRISE("Engaged & Clarifying"),
    SAD_DISAPPOINTED("Supportive & Grounded"),
    URGENT("Concise & Immediate"),
    SERIOUS_TECHNICAL("Focused & Technical"),
    PLAYFUL("Light & Friendly"),
    HUMOR("Witty & Lighthearted"),
    ENCOURAGEMENT("Encouraging & Uplifting"),
    EMPATHY("Empathetic & Considerate"),
    COMPASSION("Compassionate & Gentle"),
    CONCERN("Attentive & Concerned"),
    CONFIDENCE("Confident & Assured"),
    THOUGHTFULNESS("Thoughtful & Reflective"),
    CALMNESS("Calm & Balanced"),
    DISAGREEMENT("Respectful & Reasoned"),
    NEUTRAL("Balanced & Helpful")
}

data class ToneAnalysisResult(
    val tone: ConversationalTone,
    val styleGuidance: String,
    val suggestedAvatarExpression: String,
    val speechRateMultiplier: Float = 1.0f,
    val pitchMultiplier: Float = 1.0f,
    val pauseAfterSentenceMs: Long = 135L
)

/**
 * Deterministic conversational tone & emotion-cue analyzer supporting English, Roman Urdu,
 * Urdu, and Hindi cues across BOTH user prompts and assistant responses.
 * Shapes expressive character animation, voice delivery prosody, and respectful conversational phrasing.
 */
object ConversationToneAnalyzer {

    fun analyze(
        input: String,
        emotionIntensity: Float = 0.65f,
        humorLevel: Float = 0.35f
    ): ToneAnalysisResult {
        val lower = input.lowercase().trim()

        val tone = when {
            listOf(
                "urgent", "asap", "right now", "jaldi", "abhi", "emergency", "hurry", "quick"
            ).any { it in lower } -> ConversationalTone.URGENT

            listOf(
                "angry", "furious", "hate", "gussa", "bakwas band", "idiot", "shut up", "ridiculous"
            ).any { it in lower } -> ConversationalTone.ANGER

            listOf(
                "confused", "samajh nahi", "don't understand", "unclear", "lost on this"
            ).any { it in lower } -> ConversationalTone.CONFUSED

            listOf(
                "crash", "exception", "stacktrace", "logcat", "build.gradle", "manifest",
                "kotlin", "androidmanifest", "error", "compile", "bug", "debug", "nullpointer"
            ).any { it in lower } -> ConversationalTone.SERIOUS_TECHNICAL

            listOf(
                "grieving", "bereaved", "heartbroken", "lonely", "akela", "dukh", "takleef", "crying", "hurt badly"
            ).any { it in lower } -> ConversationalTone.COMPASSION

            listOf(
                "not working", "kaam nahi", "bakwas", "annoying", "frustrated", "broken",
                "wtf", "fed up", "thak gaya", "phir crash", "stuck", "useless", "failed again"
            ).any { it in lower } -> ConversationalTone.FRUSTRATED

            listOf(
                "disagree", "you are wrong", "galat hai", "i don't think", "no that's incorrect", "actually no"
            ).any { it in lower } -> ConversationalTone.DISAGREEMENT

            listOf(
                "confused", "samajh nahi", "how do i", "kya karun", "why is this", "what does this mean",
                "kaise", "don't understand", "unclear", "lost"
            ).any { it in lower } -> ConversationalTone.CONFUSED

            listOf(
                "be careful", "risky", "warning", "unsafe", "concerned", "khatra", "dhyan rakho", "worried about"
            ).any { it in lower } -> ConversationalTone.CONCERN

            listOf(
                "i feel stressed", "overwhelmed", "tired", "exhausted", "worried", "anxious", "pareshan"
            ).any { it in lower } -> ConversationalTone.EMPATHY

            listOf(
                "can i do this", "motivate", "encourage", "nervous", "hope i succeed", "wish me luck"
            ).any { it in lower } -> ConversationalTone.ENCOURAGEMENT

            listOf(
                "sad", "disappointed", "upset", "udaas", "afsos", "unfortunately", "bad day", "hurt", "sorry to hear"
            ).any { it in lower } -> ConversationalTone.SAD_DISAPPOINTED

            listOf(
                "really?!", "no way", "seriously?", "wait what", "shocking", "unexpected", "hairan", "surprised"
            ).any { it in lower } -> ConversationalTone.SURPRISE

            listOf(
                "let me think", "reflect", "philosophical", "perspective", "deep question", "soch raha", "sochti"
            ).any { it in lower } -> ConversationalTone.THOUGHTFULNESS

            listOf(
                "curious", "wonder why", "how does", "tell me more", "interesting", "kya hota hai"
            ).any { it in lower } -> ConversationalTone.CURIOSITY

            listOf(
                "i got this", "ready to launch", "sure about", "confident", "definitely", "yaqeen", "pakka"
            ).any { it in lower } -> ConversationalTone.CONFIDENCE

            listOf(
                "awesome", "amazing", "wow", "excited", "zabardast", "kamaal", "maza", "yay", "!!"
            ).any { it in lower } -> ConversationalTone.EXCITED

            listOf(
                "haha", "hehe", "lol", "mazak", "he he", "laugh", "hansi", "😂", "😄", "😆", "playful"
            ).any { it in lower } -> ConversationalTone.PLAYFUL

            listOf(
                "joke", "punchline", "comedy", "latifa", "hilarious", "funny", "lmao"
            ).any { it in lower } -> ConversationalTone.HUMOR

            listOf(
                "thank", "shukriya", "meharbani", "good job", "great", "love it", "nice", "happy",
                "congratulations", "glad", "wonderful", "pleased", "delighted"
            ).any { it in lower } -> ConversationalTone.HAPPY_APPRECIATIVE

            listOf(
                "relax", "calm", "breathe", "peaceful", "sukoon"
            ).any { it in lower } -> ConversationalTone.CALMNESS

            else -> ConversationalTone.NEUTRAL
        }

        val (guidance, avatarHint) = when (tone) {
            ConversationalTone.ANGER ->
                "User sounds upset or angry. De-escalate calmly, stay patient and respectful, never mirror anger, and focus cleanly on solving the issue." to "ANGRY"
            ConversationalTone.FRUSTRATED ->
                "User sounds frustrated. Respond calmly, acknowledge the difficulty briefly without drama, and provide a clear step-by-step fix." to "FRUSTRATED"
            ConversationalTone.CONFUSED ->
                "User seems unsure or confused. Explain clearly in simple structured steps without jargon." to "CONFUSED"
            ConversationalTone.EXCITED ->
                "User sounds excited. Match their positive energy warmly while staying practical and accurate." to "EXCITED"
            ConversationalTone.CURIOSITY ->
                "User is curious. Respond engagingly with clear reasoning and helpful follow-up details." to "CURIOUS"
            ConversationalTone.SURPRISE ->
                "User sounds surprised. Clarify the point clearly and reassuringly." to "SURPRISED"
            ConversationalTone.URGENT ->
                "User indicates urgency. Be direct, concise, and execute or answer immediately." to "SERIOUS"
            ConversationalTone.SERIOUS_TECHNICAL ->
                "Technical/debugging context detected. Stay focused, precise, and cite only verified code/logs/errors." to "SERIOUS"
            ConversationalTone.SAD_DISAPPOINTED ->
                "User expresses sadness or disappointment. Respond gently, empathetically, and constructively." to "SAD"
            ConversationalTone.COMPASSION ->
                "User may be going through hardship. Offer gentle, respectful compassion and steady practical help without pretending to have human feelings." to "COMPASSIONATE"
            ConversationalTone.CONCERN ->
                "Safety or risk cue detected. Flag precautions calmly and clearly before proceeding." to "CONCERNED"
            ConversationalTone.EMPATHY ->
                "User feels stressed or worried. Respond with calm reassurance and practical step-by-step support." to "EMPATHETIC"
            ConversationalTone.CONFIDENCE ->
                "Clear, assured context. Speak decisively and directly while verifying outcomes honestly." to "CONFIDENT"
            ConversationalTone.THOUGHTFULNESS ->
                "Reflective context. Offer structured, balanced insight with an unhurried cadence." to "THOUGHTFUL"
            ConversationalTone.ENCOURAGEMENT ->
                "User could use encouragement. Offer supportive, realistic confidence and clear next steps." to "HAPPY"
            ConversationalTone.HAPPY_APPRECIATIVE ->
                "User is appreciative or cheerful. Reply warmly and concisely." to "HAPPY"
            ConversationalTone.HUMOR ->
                (if (humorLevel >= 0.25f) "Humorous context detected. Share clean, light wit naturally without overdoing it." else "Keep reply polite and lightly friendly.") to "LAUGHING"
            ConversationalTone.PLAYFUL ->
                (if (humorLevel >= 0.25f) "User is playful. Keep the reply warm and lightly witty while remaining helpful." else "Keep reply polite and lightly friendly.") to "LAUGHING"
            ConversationalTone.CALMNESS ->
                "Maintain a serene, steady, unhurried conversational cadence." to "CALM"
            ConversationalTone.DISAGREEMENT ->
                "User disagrees. Acknowledge their perspective respectfully, reason calmly without arguing, and present verified facts." to "SERIOUS"
            ConversationalTone.NEUTRAL ->
                "Respond warmly, clearly, and concisely." to "SPEAKING"
        }

        // Subtle voice prosody modifiers (scaled by user emotionIntensity)
        val (baseRate, basePitch, basePause) = when (tone) {
            ConversationalTone.EXCITED -> Triple(1.08f, 1.07f, 100L)
            ConversationalTone.HAPPY_APPRECIATIVE, ConversationalTone.ENCOURAGEMENT -> Triple(1.03f, 1.04f, 120L)
            ConversationalTone.PLAYFUL, ConversationalTone.HUMOR -> Triple(1.05f, 1.06f, 115L)
            ConversationalTone.URGENT -> Triple(1.12f, 1.01f, 80L)
            ConversationalTone.CONFIDENCE -> Triple(1.01f, 1.01f, 130L)
            ConversationalTone.CURIOSITY -> Triple(1.02f, 1.04f, 135L)
            ConversationalTone.SURPRISE -> Triple(1.04f, 1.08f, 110L)
            ConversationalTone.SAD_DISAPPOINTED, ConversationalTone.COMPASSION -> Triple(0.90f, 0.94f, 200L)
            ConversationalTone.EMPATHY, ConversationalTone.CONCERN -> Triple(0.93f, 0.96f, 175L)
            ConversationalTone.CALMNESS, ConversationalTone.THOUGHTFULNESS -> Triple(0.92f, 0.97f, 190L)
            ConversationalTone.CONFUSED -> Triple(0.94f, 1.00f, 175L)
            ConversationalTone.FRUSTRATED, ConversationalTone.ANGER -> Triple(0.95f, 0.96f, 165L)
            ConversationalTone.SERIOUS_TECHNICAL, ConversationalTone.DISAGREEMENT -> Triple(0.98f, 0.98f, 145L)
            ConversationalTone.NEUTRAL -> Triple(1.00f, 1.00f, 135L)
        }
        val blend = emotionIntensity.coerceIn(0f, 1f)
        val rateMult = (1.0f + (baseRate - 1.0f) * blend).coerceIn(0.84f, 1.18f)
        val pitchMult = (1.0f + (basePitch - 1.0f) * blend).coerceIn(0.88f, 1.12f)
        val pauseMs = (135L + ((basePause - 135L) * blend).toLong()).coerceIn(75L, 260L)

        val intensityNote = when {
            emotionIntensity >= 0.75f -> "Warm expressive phrasing enabled."
            emotionIntensity <= 0.25f -> "Keep emotional tone subtle and neutral."
            else -> "Balanced conversational warmth."
        }

        return ToneAnalysisResult(
            tone = tone,
            styleGuidance = "$guidance $intensityNote Note: You are an AI assistant—simulate expressive conversational style respectfully and never claim genuine human emotions or consciousness, nor physical presence, romantic attachment, or jealousy.",
            suggestedAvatarExpression = avatarHint,
            speechRateMultiplier = rateMult,
            pitchMultiplier = pitchMult,
            pauseAfterSentenceMs = pauseMs
        )
    }

    /**
     * Derives expressive tone from BOTH the user's request and the actual assistant reply
     * so emotional expressions (Laughing, Happy, Sad, Serious, Angry, Error, etc.) reflect real context.
     */
    fun analyzeResponseContext(
        userInput: String,
        assistantReply: String,
        emotionIntensity: Float = 0.65f,
        humorLevel: Float = 0.35f
    ): ToneAnalysisResult {
        val replyLower = assistantReply.lowercase()
        val combined = "$userInput\n$assistantReply"

        // Detect funny / laughing assistant responses directly
        val funnyTokens = listOf(
            "haha", "hehe", "lol", "😂", "😄", "😆", "why did the", "knock knock",
            "punchline", "joke", "funny", "comedy", "just kidding", "badum", "laugh"
        )
        if (funnyTokens.any { it in replyLower }) {
            return analyze("funny joke haha $assistantReply", emotionIntensity, humorLevel)
        }

        val errorTokens = listOf(
            "failed to connect", "permission denied", "error:", "exception", "unable to reach",
            "could not execute", "timed out", "api check", "unavailable"
        )
        if (errorTokens.any { it in replyLower }) {
            return ToneAnalysisResult(
                tone = ConversationalTone.SERIOUS_TECHNICAL,
                styleGuidance = "Error or failure reported concisely.",
                suggestedAvatarExpression = "ERROR",
                speechRateMultiplier = 0.96f,
                pitchMultiplier = 0.97f,
                pauseAfterSentenceMs = 155L
            )
        }

        val sadTokens = listOf(
            "i'm sorry", "i am sorry", "unfortunately", "sad to hear", "condolences",
            "heartbreaking", "afsos", "udaas"
        )
        if (sadTokens.any { it in replyLower }) {
            return analyze("sad unfortunate $assistantReply", emotionIntensity, humorLevel)
        }

        val replyAnalysis = analyze(assistantReply, emotionIntensity, humorLevel)
        return if (replyAnalysis.tone != ConversationalTone.NEUTRAL) {
            replyAnalysis
        } else {
            analyze(combined, emotionIntensity, humorLevel)
        }
    }
}
