package com.example

import androidx.compose.ui.geometry.Size
import com.example.core.database.ApiUsageDao
import com.example.core.database.ApiUsageRecordEntity
import com.example.data.ai.MultiProviderAiEngine
import com.example.data.ai.MultiProviderCatalog
import com.example.data.ai.NyvoraAiClient
import com.example.data.ai.PromptCategory
import com.example.data.ai.ProviderApiFormat
import com.example.data.ai.ProviderResponseResult
import com.example.data.ai.ProviderRuntimeState
import com.example.data.ai.ResponseOrchestrationMode
import com.example.data.ai.SmartModelRouter
import com.example.ui.components.AvatarLandmarkConfig
import com.example.ui.components.AvatarLandmarkTransform
import com.example.voice.LipSyncController
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Unit tests covering the V4 Ultra Upgrade:
 * - Precision normalized 1024x1024 facial landmarks & chin safety cap
 * - Exact ContentScale.Crop + Alignment.TopCenter coordinate mapping across screen aspect ratios
 * - SmartModelRouter classification & strict multimodal capability filtering
 * - MultiProviderCatalog completeness & zero hardcoded API keys
 * - Response parsing & anti-majority-vote synthesis rules
 * - Eye gaze clamping on LipSyncController
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class NyvoraUltraUpgradeV4Test {

    private val noOpUsageDao = object : ApiUsageDao {
        override fun observeRecentUsage(): Flow<List<ApiUsageRecordEntity>> = flowOf(emptyList())
        override fun observeRequestCountSince(sinceMs: Long): Flow<Int> = flowOf(0)
        override fun observeRateLimitCountSince(sinceMs: Long): Flow<Int> = flowOf(0)
        override suspend fun insertUsage(record: ApiUsageRecordEntity) = Unit
        override suspend fun clearUsage() = Unit
    }

    @Test
    fun landmarkConfig_verifiedAssetCoordinates_andChinSafetyCap() {
        val cfg = AvatarLandmarkConfig.DEFAULT
        assertEquals(1024, cfg.assetWidthPx)
        assertEquals(1024, cfg.assetHeightPx)

        // Left & right eye centers must stay strictly below brow arches and well inside face
        assertTrue(cfg.leftEye.center.v > cfg.leftBrow.archPeak.v + 0.03f)
        assertTrue(cfg.rightEye.center.v > cfg.rightBrow.archPeak.v + 0.03f)
        assertTrue(cfg.leftEye.center.u < cfg.noseTip.u)
        assertTrue(cfg.rightEye.center.u > cfg.noseTip.u)

        // Mouth animation bottom MUST remain well above chin bottom even with max jaw drop
        val extreme = cfg.copy(mouthOffsetV = 0.03f, jawMaxDropV = 0.024f)
        assertTrue(
            "maxSafeMouthBottomV must leave >= 0.036 cushion above chinBottom",
            extreme.maxSafeMouthBottomV <= extreme.chinBottom.v - 0.036f + 1e-5f
        )

        // Compact serialization round-trip
        val edited = cfg.copy(
            eyeOffsetU = 0.012f,
            eyeOffsetV = -0.008f,
            eyeScale = 1.05f,
            mouthOffsetV = 0.006f,
            jawMaxDropV = 0.018f
        )
        val restored = AvatarLandmarkConfig.deserializeCompact(edited.serializeCompact())
        assertEquals(edited.eyeOffsetU, restored.eyeOffsetU, 0.0001f)
        assertEquals(edited.eyeOffsetV, restored.eyeOffsetV, 0.0001f)
        assertEquals(edited.eyeScale, restored.eyeScale, 0.0001f)
        assertEquals(edited.mouthOffsetV, restored.mouthOffsetV, 0.0001f)
        assertEquals(edited.jawMaxDropV, restored.jawMaxDropV, 0.0001f)
    }

    @Test
    fun landmarkTransform_cropTopCenter_accurateAcrossAspectRatios() {
        val cfg = AvatarLandmarkConfig.DEFAULT

        // Tall portrait phone (1080 x 2400)
        val portrait = AvatarLandmarkTransform(Size(1080f, 2400f), 1024f, 1024f)
        assertEquals(0f, portrait.offsetY, 0.01f)
        assertTrue(portrait.renderedWidth > 1080f)
        val pNose = portrait.map(cfg.noseTip)
        assertEquals(540f, pNose.x, 1.0f)

        // Square medallion (512 x 512)
        val square = AvatarLandmarkTransform(Size(512f, 512f), 1024f, 1024f)
        assertEquals(0.5f, square.scale, 0.001f)
        assertEquals(0f, square.offsetX, 0.01f)
        assertEquals(256f, square.map(cfg.noseTip).x, 1.0f)

        // Landscape tablet (2560 x 1600)
        val tablet = AvatarLandmarkTransform(Size(2560f, 1600f), 1024f, 1024f)
        assertEquals(0f, tablet.offsetY, 0.01f)
        assertEquals(2560f, tablet.renderedWidth, 0.1f)
        assertEquals(1280f, tablet.map(cfg.noseTip).x, 1.0f)
    }

    @Test
    fun multiProviderCatalog_hasEightOfficialProviders_andZeroHardcodedKeys() {
        val all = MultiProviderCatalog.allProviders
        val expectedIds = setOf(
            "firebase_gemini", "openai", "anthropic", "deepseek",
            "groq", "mistral", "xai", "perplexity"
        )
        assertEquals(expectedIds, all.map { it.id }.toSet())
        all.filter { it.apiFormat != ProviderApiFormat.FIREBASE_GEMINI }.forEach { spec ->
            assertTrue("Endpoint must be official HTTPS for ${spec.id}", spec.baseEndpoint.startsWith("https://"))
            assertFalse("No secret key may appear in catalog note for ${spec.id}", spec.note.contains("sk-"))
        }
    }

    @Test
    fun smartModelRouter_classifiesAndRespectsVisionAndMode() {
        assertEquals(PromptCategory.SIMPLE, SmartModelRouter.classifyPrompt("Salam"))
        assertEquals(PromptCategory.CODING, SmartModelRouter.classifyPrompt("Fix this Kotlin Compose crash"))
        assertEquals(PromptCategory.RESEARCH, SmartModelRouter.classifyPrompt("What is the latest news today?"))
        assertEquals(PromptCategory.REASONING, SmartModelRouter.classifyPrompt("Explain in detail the trade-offs of Clean Architecture"))
        assertEquals(PromptCategory.VISION, SmartModelRouter.classifyPrompt("Read this", hasImages = true))
        assertEquals(PromptCategory.AUDIO, SmartModelRouter.classifyPrompt("Transcribe", hasAudio = true))

        val states = MultiProviderCatalog.allProviders.map { spec ->
            val isGemini = spec.apiFormat == ProviderApiFormat.FIREBASE_GEMINI
            val isDeepSeek = spec.id == "deepseek"
            val isOpenAi = spec.id == "openai"
            ProviderRuntimeState(
                spec = spec,
                hasKeyConfigured = isGemini || isDeepSeek || isOpenAi,
                isEnabled = isGemini || isDeepSeek || isOpenAi,
                isTestedConnected = isGemini || isDeepSeek || isOpenAi
            )
        }

        // Vision prompt must exclude text-only DeepSeek
        val visionSelected = SmartModelRouter.selectProviders(
            mode = ResponseOrchestrationMode.SMART,
            category = PromptCategory.VISION,
            availableStates = states,
            defaultProviderId = "firebase_gemini"
        )
        assertTrue(visionSelected.none { it.spec.id == "deepseek" })
        assertTrue(visionSelected.any { it.spec.id == "firebase_gemini" })
        assertTrue(visionSelected.any { it.spec.id == "openai" })

        // FAST mode always selects exactly 1 provider
        val fastSelected = SmartModelRouter.selectProviders(
            mode = ResponseOrchestrationMode.FAST,
            category = PromptCategory.REASONING,
            availableStates = states,
            defaultProviderId = "openai"
        )
        assertEquals(1, fastSelected.size)
        assertEquals("openai", fastSelected.first().spec.id)

        // SMART mode keeps simple greetings on 1 provider for minimal latency
        val simpleSmart = SmartModelRouter.selectProviders(
            mode = ResponseOrchestrationMode.SMART,
            category = PromptCategory.SIMPLE,
            availableStates = states,
            defaultProviderId = "firebase_gemini"
        )
        assertEquals(1, simpleSmart.size)
    }

    @Test
    fun multiProviderEngine_extractsResponses_andEnforcesTruthfulSynthesisPrompt() {
        val engine = MultiProviderAiEngine(geminiClient = NyvoraAiClient(noOpUsageDao), webResearchEngine = null)

        val openAiJson = """{"choices":[{"message":{"content":"Hello from OpenAI"}}]}"""
        assertEquals("Hello from OpenAI", engine.extractAnswerText(ProviderApiFormat.OPENAI_COMPATIBLE, openAiJson))

        val anthropicJson = """{"content":[{"type":"text","text":"Hello from Claude"}]}"""
        assertEquals("Hello from Claude", engine.extractAnswerText(ProviderApiFormat.ANTHROPIC_MESSAGES, anthropicJson))

        val synth = engine.buildSynthesisPrompt(
            originalQuestion = "Which is faster?",
            responses = listOf(
                ProviderResponseResult("a", "Provider A", "m1", "Option X", 120),
                ProviderResponseResult("b", "Provider B", "m2", "Option Y", 150)
            ),
            webResearchSummary = "Benchmark evidence: Option X."
        )
        assertTrue(synth.contains("NEVER treat majority agreement"))
        assertTrue(synth.contains("disagree"))
        assertTrue(synth.contains("LIVE WEB RESEARCH EVIDENCE"))
    }

    @Test
    fun lipSyncController_clampsEyeGazeSafely() {
        val controller = LipSyncController()
        controller.setEyeGaze(2.5f, -3.0f)
        assertEquals(1.0f, controller.state.value.eyeGazeX, 0.001f)
        assertEquals(-1.0f, controller.state.value.eyeGazeY, 0.001f)

        controller.setEyeGaze(0f, 0f)
        assertEquals(0f, controller.state.value.eyeGazeX, 0.001f)
        assertEquals(0f, controller.state.value.eyeGazeY, 0.001f)
    }
}
