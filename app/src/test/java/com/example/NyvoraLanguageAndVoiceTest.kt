package com.example

import com.example.core.common.ConversationalTone
import com.example.core.common.ConversationToneAnalyzer
import com.example.core.common.DetectedLanguage
import com.example.core.common.FemaleVoiceCatalog
import com.example.core.common.LanguageHelper
import com.example.core.common.MemoryCatalog
import com.example.core.security.SensitiveScreenGuard
import com.example.voice.AvatarExpression
import com.example.voice.LipSyncController
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NyvoraLanguageAndVoiceTest {

    @Test
    fun `multilingual equivalent YouTube requests detected properly`() {
        assertEquals(DetectedLanguage.ROMAN_URDU, LanguageHelper.detectLanguage("YouTube khol do."))
        assertEquals(DetectedLanguage.ROMAN_URDU, LanguageHelper.detectLanguage("Yaar YouTube chala do."))
        assertEquals(DetectedLanguage.ROMAN_URDU, LanguageHelper.detectLanguage("Mujhe YouTube dekhna hai."))
        assertEquals(DetectedLanguage.ENGLISH, LanguageHelper.detectLanguage("Open YouTube."))
        assertEquals(DetectedLanguage.URDU, LanguageHelper.detectLanguage("یوٹیوب کھول دو"))
        assertEquals(DetectedLanguage.HINDI, LanguageHelper.detectLanguage("यूट्यूब खोलो"))
    }

    @Test
    fun `female voice catalog enforces female-only invariant and Sulafat default`() {
        assertEquals("Sulafat", FemaleVoiceCatalog.DEFAULT_VOICE_ID)
        assertTrue(FemaleVoiceCatalog.isAllowedFemaleVoice("Sulafat"))
        assertTrue(FemaleVoiceCatalog.isAllowedFemaleVoice("Aoede"))
        assertTrue(FemaleVoiceCatalog.isAllowedFemaleVoice("Kore"))

        // Male voices must never be accepted
        assertFalse(FemaleVoiceCatalog.isAllowedFemaleVoice("Fenrir"))
        assertFalse(FemaleVoiceCatalog.isAllowedFemaleVoice("Puck"))
        assertFalse(FemaleVoiceCatalog.isAllowedFemaleVoice("Charon"))

        // Unknown/male requests safely resolve back to Sulafat
        assertEquals("Sulafat", FemaleVoiceCatalog.resolveSafeFemaleVoice("Fenrir").id)
        assertEquals("Sulafat", FemaleVoiceCatalog.resolveSafeFemaleVoice(null).id)
        assertEquals(14, FemaleVoiceCatalog.voices.size)
    }

    @Test
    fun `sensitive screen guard blocks banking, password, and flag_secure windows`() {
        val bankCheck = SensitiveScreenGuard.evaluate(
            packageName = "com.meezanbank.app",
            visibleTexts = listOf("Account Balance"),
            hasPasswordNode = false
        )
        assertTrue(bankCheck.isSensitive)

        val pwdCheck = SensitiveScreenGuard.evaluate(
            packageName = "com.example.other",
            visibleTexts = listOf("Sign in"),
            hasPasswordNode = true
        )
        assertTrue(pwdCheck.isSensitive)

        val normalCheck = SensitiveScreenGuard.evaluate(
            packageName = "com.google.android.youtube",
            visibleTexts = listOf("Search YouTube", "Dr Israr Ahmed"),
            hasPasswordNode = false
        )
        assertFalse(normalCheck.isSensitive)

        assertTrue(SensitiveScreenGuard.isHighRiskUserIntent("Transfer money 5000 to Ali"))
        assertFalse(SensitiveScreenGuard.isHighRiskUserIntent("Open YouTube and search Dr Israr Ahmed"))
    }

    @Test
    fun `lip sync controller responds to audio amplitude and cleans up on idle`() {
        val controller = LipSyncController()
        controller.setExpression(AvatarExpression.SPEAKING, "Gemini Live")
        // Non-zero PCM amplitude should move mouthOpenness > 0 while speaking
        val loudPcm = ByteArray(256) { if (it % 2 == 0) 240.toByte() else 20.toByte() }
        controller.updateFromPcmBytes(loudPcm, isSpeaking = true)
        assertTrue(controller.state.value.mouthOpenness > 0.1f)
        assertTrue(controller.state.value.isAudioSynced)

        // Reset cleans up mouth and waveform
        controller.resetToIdle()
        assertEquals(0f, controller.state.value.mouthOpenness, 0.001f)
        assertEquals(AvatarExpression.IDLE, controller.state.value.expression)
        assertFalse(controller.state.value.isAudioSynced)
    }

    @Test
    fun `conversational tone analyzer classifies all tones and forbids claiming consciousness`() {
        assertEquals(ConversationalTone.URGENT, ConversationToneAnalyzer.analyze("Please fix this urgent right now").tone)
        assertEquals(ConversationalTone.SERIOUS_TECHNICAL, ConversationToneAnalyzer.analyze("Kotlin compile error in build.gradle").tone)
        assertEquals(ConversationalTone.FRUSTRATED, ConversationToneAnalyzer.analyze("Still not working and broken again").tone)
        assertEquals(ConversationalTone.CONFUSED, ConversationToneAnalyzer.analyze("I am confused how do i configure this").tone)
        assertEquals(ConversationalTone.SAD_DISAPPOINTED, ConversationToneAnalyzer.analyze("Very sad and disappointed today").tone)
        assertEquals(ConversationalTone.EXCITED, ConversationToneAnalyzer.analyze("Wow that is awesome zabardast!!").tone)
        assertEquals(ConversationalTone.HAPPY_APPRECIATIVE, ConversationToneAnalyzer.analyze("Thank you shukriya great work").tone)
        assertEquals(ConversationalTone.PLAYFUL, ConversationToneAnalyzer.analyze("haha nice joke lol").tone)

        val guidance = ConversationToneAnalyzer.analyze("Why did this crash?").styleGuidance
        assertTrue(guidance.contains("never claim genuine human emotions or consciousness", ignoreCase = true))
    }

    @Test
    fun `memory catalog enforces 8 categories, blocks secrets and suggests only non-sensitive items`() {
        assertEquals(8, MemoryCatalog.CATEGORIES.size)
        assertTrue(MemoryCatalog.containsDisallowedSecret("Gmail Password", "mySecret123"))
        assertTrue(MemoryCatalog.containsDisallowedSecret("Key", "AIzaSyD-1234567890123456789012"))
        assertFalse(MemoryCatalog.containsDisallowedSecret("Favorite App", "YouTube"))

        assertNull(MemoryCatalog.detectMemorySuggestion("Remember that my API key is AIzaSyD-1234567890123456789012"))
        val safeSuggestion = MemoryCatalog.detectMemorySuggestion("Remember that I prefer concise Urdu replies")
        assertNotNull(safeSuggestion)
        assertEquals("Important user instructions", safeSuggestion?.category)
    }
}
