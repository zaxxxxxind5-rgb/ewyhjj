package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.core.database.NyvoraDatabase
import com.example.core.security.KeystoreCryptoManager
import com.example.voice.LipSyncController
import com.example.voice.NyvoraVoiceEngine
import com.example.voice.TtsListenerCallbacks
import com.example.voice.TtsPlaybackBackend
import com.example.voice.cloning.AudioSampleValidator
import com.example.voice.cloning.CustomVoiceProfile
import com.example.voice.cloning.CustomVoiceProviderRegistry
import com.example.voice.cloning.CustomVoiceRepository
import com.example.voice.cloning.CustomVoiceSettingsSnapshot
import com.example.voice.cloning.ElevenLabsVoiceCloneProvider
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.util.Locale

private class FakeTtsBackend(private val callbacks: TtsListenerCallbacks) : TtsPlaybackBackend {
    override var isReady: Boolean = true
    override var activeVoiceName: String? = "en-us-x-sfg-local"
    override val supportsFileSynthesis: Boolean = false
    val spokenTexts = mutableListOf<String>()

    override fun configure(rate: Float, pitch: Float, locale: Locale): Boolean = true
    override fun speak(chunk: String, queueMode: Int, utteranceId: String): Int {
        spokenTexts.add(chunk)
        callbacks.onStart(utteranceId)
        callbacks.onDone(utteranceId)
        return 0
    }

    override suspend fun synthesizeToWavFile(chunk: String, outputFile: File, utteranceId: String): Boolean = false
    override fun playSilence(durationMs: Long, queueMode: Int, utteranceId: String) {}
    override fun stop() {}
    override fun shutdown() {}
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class NyvoraCustomVoiceTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val elevenLabsSpec = CustomVoiceProviderRegistry.findById(CustomVoiceProviderRegistry.ID_ELEVENLABS).spec

    @Test
    fun validatorAcceptsAllRequestedDurationsWithout60SecondMinimum() {
        val sample = tempFolder.newFile("voice_sample.wav").apply {
            writeBytes(ByteArray(4096) { 1 })
        }
        val durationsSec = listOf(10, 20, 25, 30, 60)
        for (sec in durationsSec) {
            val res = AudioSampleValidator.validateSampleFile(
                file = sample,
                spec = elevenLabsSpec,
                durationOverrideMs = sec * 1000L
            )
            assertTrue("Expected ${sec}s sample to be accepted", res.isValid)
            assertEquals(sec, res.durationSeconds)
            assertEquals("wav", res.formatExt)
            assertEquals("audio/wav", res.mimeType)
            assertNull(res.errorMessage)
        }
    }

    @Test
    fun validatorAcceptsAllSupportedAudioFormats() {
        val formats = listOf("wav", "mp3", "m4a", "aac", "ogg", "flac", "webm")
        for (ext in formats) {
            val file = tempFolder.newFile("clip.$ext").apply { writeBytes(ByteArray(2048) { 2 }) }
            val res = AudioSampleValidator.validateSampleFile(
                file = file,
                spec = elevenLabsSpec,
                durationOverrideMs = 20_000L
            )
            assertTrue("Expected .$ext to be supported", res.isValid)
            assertEquals(ext, res.formatExt)
        }
    }

    @Test
    fun validatorRejectsTooShortTooLongEmptyUnsupportedAndOversized() {
        val valid = tempFolder.newFile("short.mp3").apply { writeBytes(ByteArray(1024) { 1 }) }

        val tooShort = AudioSampleValidator.validateSampleFile(valid, elevenLabsSpec, durationOverrideMs = 9_000L)
        assertFalse(tooShort.isValid)
        assertNotNull(tooShort.errorMessage)

        val tooLong = AudioSampleValidator.validateSampleFile(valid, elevenLabsSpec, durationOverrideMs = 301_000L)
        assertFalse(tooLong.isValid)
        assertNotNull(tooLong.errorMessage)

        val empty = tempFolder.newFile("empty.wav")
        val emptyRes = AudioSampleValidator.validateSampleFile(empty, elevenLabsSpec, durationOverrideMs = 25_000L)
        assertFalse(emptyRes.isValid)

        val badExt = tempFolder.newFile("notes.txt").apply { writeBytes(ByteArray(512) { 1 }) }
        val badExtRes = AudioSampleValidator.validateSampleFile(badExt, elevenLabsSpec, durationOverrideMs = 25_000L)
        assertFalse(badExtRes.isValid)

        val huge = tempFolder.newFile("huge.wav").apply {
            writeBytes(ByteArray((elevenLabsSpec.maxFileSizeBytes + 1024).toInt()) { 0 })
        }
        val hugeRes = AudioSampleValidator.validateSampleFile(huge, elevenLabsSpec, durationOverrideMs = 25_000L)
        assertFalse(hugeRes.isValid)
    }

    @Test
    fun elevenLabsProviderRejectsBlankApiKeyHonestlyWithoutFakeSuccess() = runBlocking {
        val provider = ElevenLabsVoiceCloneProvider()
        val dummyFile = tempFolder.newFile("sample.m4a").apply { writeBytes(ByteArray(2048) { 3 }) }

        assertTrue(provider.verifyApiKey("").isFailure)
        assertTrue(provider.createVoiceProfile("  ", "Test", "Desc", dummyFile, "audio/mp4").isFailure)
        assertTrue(provider.synthesizeSpeech("", "voice_123", "Hello").isFailure)
        assertTrue(provider.deleteVoiceProfile("", "voice_123").isFailure)
    }

    @Test
    fun elevenLabsProviderDeclaresUrduEnglishAndAllRequestedDurations() {
        val spec = elevenLabsSpec
        assertTrue(spec.supportedLanguages.any { it.contains("Urdu") })
        assertTrue(spec.supportedLanguages.any { it.contains("English") })
        assertEquals(listOf(10, 20, 25, 30, 60), spec.recommendedDurationsSec)
        assertEquals(10, spec.minDurationSec)
        assertTrue(spec.requiresApiKey)
    }

    @Test
    fun repositorySerializesProfilesAndResolvesAllAgentConsistencyAndOverrides() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repo = CustomVoiceRepository(context, KeystoreCryptoManager())

        val primary = CustomVoiceProfile(
            id = "p1",
            name = "Arman Primary",
            providerId = CustomVoiceProviderRegistry.ID_ELEVENLABS,
            providerVoiceId = "el_voice_001",
            languageHint = "multilingual",
            sampleDurationMs = 25_000L,
            sampleFormat = "m4a",
            consentConfirmedAtMs = 123456L,
            isVerified = true
        )
        val secondary = CustomVoiceProfile(
            id = "p2",
            name = "Research Voice",
            providerId = CustomVoiceProviderRegistry.ID_ELEVENLABS,
            providerVoiceId = "el_voice_002",
            languageHint = "en",
            sampleDurationMs = 30_000L,
            sampleFormat = "wav",
            consentConfirmedAtMs = 123457L,
            isVerified = true
        )

        // Serialization round-trip
        val encoded = CustomVoiceRepository.serializeProfiles(listOf(primary, secondary))
        val decoded = CustomVoiceRepository.parseProfiles(encoded)
        assertEquals(2, decoded.size)
        assertEquals("el_voice_001", decoded[0].providerVoiceId)
        assertEquals("m4a", decoded[0].sampleFormat)
        assertEquals(25_000L, decoded[0].sampleDurationMs)
        assertTrue(decoded[0].isVerified)

        // Disabled -> null (default voice used)
        val disabledSnap = CustomVoiceSettingsSnapshot(
            isEnabled = false,
            activeVoiceProfileId = "p1",
            profiles = listOf(primary, secondary)
        )
        assertNull(repo.resolveProfileForAgent(disabledSnap, "research"))

        // Enabled -> all agents use primary unless overridden
        val enabledSnap = disabledSnap.copy(
            isEnabled = true,
            agentVoiceOverrides = mapOf("research" to "p2")
        )
        assertEquals("p1", repo.resolveProfileForAgent(enabledSnap, null)?.id)
        assertEquals("p1", repo.resolveProfileForAgent(enabledSnap, "personal_assistant")?.id)
        assertEquals("p1", repo.resolveProfileForAgent(enabledSnap, "task_automation")?.id)
        assertEquals("p2", repo.resolveProfileForAgent(enabledSnap, "research")?.id)
    }

    @Test
    fun pcm16LittleEndianConversionMatchesExactSamples() {
        // 0, 1, -1, 32767, -32768
        val bytes = byteArrayOf(
            0x00, 0x00,
            0x01, 0x00,
            0xFF.toByte(), 0xFF.toByte(),
            0xFF.toByte(), 0x7F,
            0x00, 0x80.toByte()
        )
        val samples = CustomVoiceRepository.pcm16LeBytesToShortArray(bytes)
        assertArrayEquals(shortArrayOf(0, 1, -1, 32767, -32768), samples)
    }

    @Test
    fun voiceEngineRoutesToCustomVoiceAndFallsBackCleanlyToFemaleTtsOnProviderFailure() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = NyvoraDatabase.getInstance(context)
        var capturedAgentId: String? = null
        var capturedLang: String? = null
        var fakeBackendRef: FakeTtsBackend? = null

        val engine = NyvoraVoiceEngine(
            context = context,
            apiUsageDao = db.apiUsageDao(),
            lipSyncController = LipSyncController(),
            customTtsBackendFactory = { cb -> FakeTtsBackend(cb).also { fakeBackendRef = it } }
        )

        engine.activeCustomVoiceLabel = { "Arman Voice" }
        engine.customVoiceSynthesizer = { _, lang, _, agentId ->
            capturedLang = lang
            capturedAgentId = agentId
            Result.failure(IllegalStateException("HTTP 401 Unauthorized"))
        }

        engine.speakWithFemaleFallbackTts("السلام علیکم ٹیسٹ", languageCode = "ur", agentId = "research")
        delay(200L)

        assertEquals("research", capturedAgentId)
        assertEquals("ur", capturedLang)
        assertTrue(
            "Expected clean fallback to female Android TTS when custom voice fails",
            fakeBackendRef?.spokenTexts?.any { it.contains("السلام علیکم") } == true
        )
        assertTrue(
            "Expected status note to honestly mention fallback reason",
            engine.voiceState.value.statusNote.contains("fallback", ignoreCase = true)
        )
    }
}
