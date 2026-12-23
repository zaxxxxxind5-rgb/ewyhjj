package com.example

import android.content.Context
import android.provider.Settings
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.core.common.ConversationToneAnalyzer
import com.example.core.common.ConversationalTone
import com.example.core.common.MemoryCatalog
import com.example.core.common.MemoryRetrievalEngine
import com.example.core.database.NyvoraDatabase
import com.example.core.permissions.PermissionKind
import com.example.core.permissions.PermissionMonitor
import com.example.voice.AvatarExpression
import com.example.voice.LipSyncController
import com.example.voice.LipSyncSourceMode
import com.example.voice.NyvoraVoiceEngine
import com.example.voice.PcmLipSyncAnalyzer
import com.example.voice.RiveAvatarRigContract
import com.example.voice.TtsPlaybackBackend
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.util.Locale

@RunWith(RobolectricTestRunner::class)
class NyvoraPart2IntegrationTest {

    private class FakeTtsBackend : TtsPlaybackBackend {
        override var isReady: Boolean = true
        override var activeVoiceName: String? = "ur-PK-female-test"
        var lastRate: Float = 1.0f
        var lastPitch: Float = 1.0f
        var lastLocale: Locale? = null
        var lastPauseMs: Long = 0L
        var spokenChunks = mutableListOf<String>()

        override fun configure(rate: Float, pitch: Float, locale: Locale): Boolean {
            lastRate = rate
            lastPitch = pitch
            lastLocale = locale
            return true
        }

        override fun speak(chunk: String, queueMode: Int, utteranceId: String): Int {
            spokenChunks += chunk
            return 0
        }

        override fun playSilence(durationMs: Long, queueMode: Int, utteranceId: String) {
            lastPauseMs = durationMs
        }

        override fun stop() = Unit
        override fun shutdown() = Unit
    }

    @Test
    fun expressivePersonality_coversAllRequestedStatesAndProsodyAndAiBoundary() {
        val prompts = mapOf(
            "thank you so much" to ConversationalTone.HAPPY_APPRECIATIVE,
            "wow amazing zabardast" to ConversationalTone.EXCITED,
            "i feel stressed and pareshan" to ConversationalTone.EMPATHY,
            "i am grieving and heartbroken" to ConversationalTone.COMPASSION,
            "be careful this looks risky" to ConversationalTone.CONCERN,
            "i feel sad and udaas" to ConversationalTone.SAD_DISAPPOINTED,
            "build.gradle compile error" to ConversationalTone.SERIOUS_TECHNICAL,
            "this is stuck and frustrated" to ConversationalTone.FRUSTRATED,
            "hehe that is playful" to ConversationalTone.PLAYFUL,
            "tell me a funny joke" to ConversationalTone.HUMOR,
            "i am curious how does this work" to ConversationalTone.CURIOSITY,
            "wait what no way" to ConversationalTone.SURPRISE,
            "i am confused samajh nahi aya" to ConversationalTone.CONFUSED,
            "yaqeen hai i got this" to ConversationalTone.CONFIDENCE,
            "relax and stay calm" to ConversationalTone.CALMNESS,
            "wish me luck motivate me" to ConversationalTone.ENCOURAGEMENT,
            "let me think about this perspective" to ConversationalTone.THOUGHTFULNESS
        )

        val lipSync = LipSyncController()
        prompts.forEach { (text, expectedTone) ->
            val result = ConversationToneAnalyzer.analyze(text, emotionIntensity = 0.85f, humorLevel = 0.6f)
            assertEquals("Failed tone for: $text", expectedTone, result.tone)
            assertTrue(result.speechRateMultiplier in 0.84f..1.18f)
            assertTrue(result.pitchMultiplier in 0.88f..1.12f)
            assertTrue(result.pauseAfterSentenceMs in 75L..260L)
            assertTrue(
                "Style guidance must keep AI boundary honest for $expectedTone",
                result.styleGuidance.contains("never claim genuine human emotions", ignoreCase = true)
            )
            lipSync.setSuggestedExpressionFromTone(result.tone, result.suggestedAvatarExpression)
            assertNotNull(lipSync.state.value.expression)
        }

        val urgent = ConversationToneAnalyzer.analyze("do this urgent right now", emotionIntensity = 1.0f)
        val sad = ConversationToneAnalyzer.analyze("i am sad and udaas", emotionIntensity = 1.0f)
        assertTrue(urgent.speechRateMultiplier > sad.speechRateMultiplier)
        assertTrue(sad.pauseAfterSentenceMs > urgent.pauseAfterSentenceMs)
    }

    @Test
    fun avatarRig_reportsHonestPcmHeuristicAndSupportsAllNewExpressions() {
        assertTrue(LipSyncSourceMode.AUDIO_PCM_VISUALIZER.label.contains("RMS+ZCR", ignoreCase = true))
        assertTrue(RiveAvatarRigContract.STATIC_FALLBACK_NOTICE.contains("NOT a skeletal", ignoreCase = true))
        assertTrue(RiveAvatarRigContract.STATIC_FALLBACK_NOTICE.contains("not phoneme-exact", ignoreCase = true))

        val controller = LipSyncController()
        val newExpressions = listOf(
            AvatarExpression.CURIOUS,
            AvatarExpression.CALM,
            AvatarExpression.CONFIDENT,
            AvatarExpression.COMPASSIONATE,
            AvatarExpression.FRUSTRATED,
            AvatarExpression.THOUGHTFUL
        )
        newExpressions.forEach { expr ->
            controller.setExpression(expr)
            assertEquals(expr, controller.state.value.expression)
        }

        val silentSamples = ShortArray(512) { 0 }
        val silentFrame = PcmLipSyncAnalyzer.analyzePcm16Frame(silentSamples, 16000)
        assertTrue(silentFrame.isSilent)
        assertEquals(0f, silentFrame.normalizedAmplitude, 0.001f)
    }

    @Test
    fun voiceEngine_appliesProsodyAndKeepsMicAndTtsIndependent() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, NyvoraDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val lipSync = LipSyncController()
        val fakeTts = FakeTtsBackend()
        val engine = NyvoraVoiceEngine(context, db.apiUsageDao(), lipSync) { fakeTts }
        try {

        engine.setVoiceParameters(speed = 1.0f, pitch = 1.0f, style = "warm", emotionLevel = 0.8f)
        engine.setContextualProsody(rateMultiplier = 1.08f, pitchMultiplier = 1.07f, pauseAfterSentenceMs = 95L)

        engine.speakSegmentQueued("Hello Arman. Ready to help.", languageCode = "ur", flushFirst = true)
        assertEquals(1.08f, fakeTts.lastRate, 0.01f)
        assertEquals(1.07f, fakeTts.lastPitch, 0.01f)
        assertEquals("ur", fakeTts.lastLocale?.language)
        assertEquals("PK", fakeTts.lastLocale?.country)
        assertEquals(95L, fakeTts.lastPauseMs)
        assertTrue(engine.voiceState.value.isTtsPlaying)
        assertFalse(engine.voiceState.value.isMicrophoneMuted)

        // Muting microphone MUST NOT stop or pause active TTS playback
        engine.toggleMute(forceMute = true)
        assertTrue(engine.voiceState.value.isMicrophoneMuted)
        assertTrue(engine.voiceState.value.isTtsPlaying)
        assertFalse(engine.voiceState.value.isTtsPaused)

        // Pausing TTS MUST NOT unmute microphone
        engine.pauseSpeaking()
        assertTrue(engine.voiceState.value.isTtsPaused)
        assertFalse(engine.voiceState.value.isTtsPlaying)
        assertTrue(engine.voiceState.value.isMicrophoneMuted)

        // Stopping TTS MUST NOT alter microphone mute state
        engine.stopSpeaking()
        assertFalse(engine.voiceState.value.isTtsPlaying)
        assertFalse(engine.voiceState.value.isTtsPaused)
        assertTrue(engine.voiceState.value.isMicrophoneMuted)

        // Reset restores neutral prosody & clears mute
        engine.resetToStandby()
        assertFalse(engine.voiceState.value.isMicrophoneMuted)
        assertEquals(1.0f, engine.getEffectiveSpeechRate(), 0.001f)
        assertEquals(1.0f, engine.getEffectiveVoicePitch(), 0.001f)
        assertEquals(135L, engine.getEffectivePauseMs())
        } finally {
            engine.release()
            db.close()
        }
    }

    @Test
    fun memoryCatalog_blocksPasswordsOtpsTokensAndAllowsSafePreferences() {
        assertTrue(MemoryCatalog.containsDisallowedSecret("Gmail", "my password is secret"))
        assertTrue(MemoryCatalog.containsDisallowedSecret("OTP", "492811"))
        assertTrue(MemoryCatalog.containsDisallowedSecret("Bank MPIN", "1234"))
        assertTrue(MemoryCatalog.containsDisallowedSecret("Refresh Token", "abc"))
        assertTrue(MemoryCatalog.containsDisallowedSecret("Token", "eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiIxMjM0NTY3ODkwIn0.dozjgNryP4J3jVmNHl0w5N_XgL0n3I9PlFUP0THsR8U"))
        assertTrue(MemoryCatalog.containsDisallowedSecret("Account IBAN", "PK36SCBL0000001123456702"))
        assertTrue(MemoryCatalog.containsDisallowedSecret("Key", "AIzaSyD-1234567890abcdefghijklmnop"))
        assertFalse(MemoryCatalog.containsDisallowedSecret("Communication style", "Prefer concise Urdu and English responses"))
        assertFalse(MemoryCatalog.containsDisallowedSecret("Ongoing project", "Building ARMAN JARVIS Android app"))
    }

    @Test
    fun permissionMonitor_includesNotificationListenerAndBatteryOptimizationAndDeveloperIdentity() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val monitor = PermissionMonitor(context)
        val snapshot = monitor.readCurrentSnapshot()
        val items = monitor.toStatusItems(snapshot)

        val notifListener = items.firstOrNull { it.kind == PermissionKind.NOTIFICATION_LISTENER }
        val batteryOpt = items.firstOrNull { it.kind == PermissionKind.BATTERY_OPTIMIZATION }
        assertNotNull(notifListener)
        assertNotNull(batteryOpt)
        assertTrue(notifListener!!.unavailableFeatures.isNotBlank())
        assertTrue(batteryOpt!!.unavailableFeatures.isNotBlank())

        assertEquals(
            Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS,
            monitor.buildSettingsIntent(PermissionKind.NOTIFICATION_LISTENER).action
        )
        assertEquals(
            Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS,
            monitor.buildSettingsIntent(PermissionKind.BATTERY_OPTIMIZATION).action
        )

        assertEquals("My developer's name is Arman.", MemoryRetrievalEngine.DEVELOPER_IDENTITY_RESPONSE)
        assertTrue(MemoryRetrievalEngine.isDeveloperIdentityQuestion("Who is your developer?"))
        assertTrue(MemoryRetrievalEngine.isDeveloperIdentityQuestion("tumhare developer ka naam kya hai?"))
    }
}
