package com.example.data.ai

import android.graphics.Bitmap
import com.example.data.research.WebResearchEngine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL

enum class ResponseOrchestrationMode(val id: String, val label: String, val shortNote: String) {
    FAST("fast", "Fast AI", "1 fast streaming model • lowest latency"),
    SMART("smart", "Smart Multi-AI", "Routes & synthesizes configured models in parallel"),
    DEEP_RESEARCH("deep_research", "Deep Research", "Multi-model analysis + live web search when available");

    companion object {
        fun fromId(id: String): ResponseOrchestrationMode =
            entries.firstOrNull { it.id == id.lowercase() } ?: FAST
    }
}

enum class PromptCategory(val label: String) {
    SIMPLE("Simple"),
    REASONING("Reasoning"),
    CODING("Coding"),
    RESEARCH("Research"),
    VISION("Vision"),
    AUDIO("Audio"),
    DOCUMENT("Document")
}

enum class ProviderApiFormat {
    FIREBASE_GEMINI,
    OPENAI_COMPATIBLE,
    ANTHROPIC_MESSAGES
}

data class ProviderModelSpec(
    val modelId: String,
    val displayName: String,
    val contextWindowTokens: Int,
    val supportsVision: Boolean = false,
    val supportsReasoning: Boolean = false,
    val supportsTools: Boolean = false,
    val supportsStreaming: Boolean = true,
    val supportsWebSearch: Boolean = false,
    val supportsAudio: Boolean = false,
    val isFastTier: Boolean = false
)

data class ExternalProviderSpec(
    val id: String,
    val name: String,
    val baseEndpoint: String,
    val apiFormat: ProviderApiFormat,
    val models: List<ProviderModelSpec>,
    val defaultModelId: String,
    val note: String
)

data class ProviderRuntimeState(
    val spec: ExternalProviderSpec,
    val hasKeyConfigured: Boolean = false,
    val isEnabled: Boolean = false,
    val isTestedConnected: Boolean = false,
    val lastLatencyMs: Long? = null,
    val lastError: String? = null,
    val selectedModelId: String = spec.defaultModelId
) {
    val effectiveStatus: ProviderConnectionStatus
        get() = when {
            spec.apiFormat == ProviderApiFormat.FIREBASE_GEMINI -> ProviderConnectionStatus.ACTIVE
            hasKeyConfigured && isTestedConnected && isEnabled -> ProviderConnectionStatus.ACTIVE
            hasKeyConfigured && isEnabled -> ProviderConnectionStatus.UNCONFIGURED
            else -> ProviderConnectionStatus.UNCONFIGURED
        }
}

data class ProviderResponseResult(
    val providerId: String,
    val providerName: String,
    val modelId: String,
    val text: String,
    val latencyMs: Long,
    val error: String? = null
) {
    val isSuccess: Boolean get() = error == null && text.isNotBlank()
}

data class ResponseIntelligenceMeta(
    val modeLabel: String = "Fast AI",
    val categoryLabel: String = "Simple",
    val contributors: List<String> = emptyList(),
    val synthesized: Boolean = false,
    val usedWebSearch: Boolean = false,
    val ttftMs: Long? = null,
    val totalLatencyMs: Long = 0L,
    val fallbackNote: String? = null
)

object MultiProviderCatalog {
    val allProviders: List<ExternalProviderSpec> = listOf(
        ExternalProviderSpec(
            id = "firebase_gemini",
            name = "Google Gemini (Firebase AI Logic)",
            baseEndpoint = "firebase-ai-logic",
            apiFormat = ProviderApiFormat.FIREBASE_GEMINI,
            models = listOf(
                ProviderModelSpec(
                    modelId = NyvoraAiClient.PRIMARY_MODEL,
                    displayName = "Gemini 4 Hydrogen",
                    contextWindowTokens = 1_000_000,
                    supportsVision = true,
                    supportsReasoning = true,
                    supportsTools = true,
                    supportsStreaming = true,
                    supportsAudio = true,
                    isFastTier = false
                ),
                ProviderModelSpec(
                    modelId = NyvoraAiClient.FALLBACK_MODEL,
                    displayName = "Gemini 3.5 Flash Lite",
                    contextWindowTokens = 1_000_000,
                    supportsVision = true,
                    supportsReasoning = false,
                    supportsTools = true,
                    supportsStreaming = true,
                    supportsAudio = true,
                    isFastTier = true
                )
            ),
            defaultModelId = NyvoraAiClient.PRIMARY_MODEL,
            note = "Built-in active provider via Firebase AI Logic & App Check (zero hardcoded API key)."
        ),
        ExternalProviderSpec(
            id = "openai",
            name = "OpenAI",
            baseEndpoint = "https://api.openai.com/v1/chat/completions",
            apiFormat = ProviderApiFormat.OPENAI_COMPATIBLE,
            models = listOf(
                ProviderModelSpec("gpt-4o-mini", "GPT-4o mini", 128_000, supportsVision = true, supportsTools = true, isFastTier = true),
                ProviderModelSpec("gpt-4o", "GPT-4o", 128_000, supportsVision = true, supportsReasoning = true, supportsTools = true),
                ProviderModelSpec("o3-mini", "o3-mini", 200_000, supportsReasoning = true, supportsTools = true)
            ),
            defaultModelId = "gpt-4o-mini",
            note = "Official OpenAI API. Requires user-authorized API key (never bundled in APK)."
        ),
        ExternalProviderSpec(
            id = "anthropic",
            name = "Anthropic Claude",
            baseEndpoint = "https://api.anthropic.com/v1/messages",
            apiFormat = ProviderApiFormat.ANTHROPIC_MESSAGES,
            models = listOf(
                ProviderModelSpec("claude-3-5-haiku-latest", "Claude 3.5 Haiku", 200_000, supportsVision = true, isFastTier = true),
                ProviderModelSpec("claude-3-5-sonnet-latest", "Claude 3.5 Sonnet", 200_000, supportsVision = true, supportsReasoning = true, supportsTools = true)
            ),
            defaultModelId = "claude-3-5-sonnet-latest",
            note = "Official Anthropic Messages API. Consumer Claude subscriptions do not grant API access."
        ),
        ExternalProviderSpec(
            id = "deepseek",
            name = "DeepSeek",
            baseEndpoint = "https://api.deepseek.com/chat/completions",
            apiFormat = ProviderApiFormat.OPENAI_COMPATIBLE,
            models = listOf(
                ProviderModelSpec("deepseek-chat", "DeepSeek Chat", 64_000, supportsTools = true, isFastTier = true),
                ProviderModelSpec("deepseek-reasoner", "DeepSeek Reasoner", 64_000, supportsReasoning = true)
            ),
            defaultModelId = "deepseek-chat",
            note = "Official DeepSeek API. Requires user-authorized API key."
        ),
        ExternalProviderSpec(
            id = "groq",
            name = "Groq",
            baseEndpoint = "https://api.groq.com/openai/v1/chat/completions",
            apiFormat = ProviderApiFormat.OPENAI_COMPATIBLE,
            models = listOf(
                ProviderModelSpec("llama-3.3-70b-versatile", "Llama 3.3 70B", 128_000, supportsTools = true, isFastTier = true),
                ProviderModelSpec("mixtral-8x7b-32768", "Mixtral 8x7B", 32_768, isFastTier = true)
            ),
            defaultModelId = "llama-3.3-70b-versatile",
            note = "Official Groq low-latency inference API. Requires user-authorized API key."
        ),
        ExternalProviderSpec(
            id = "mistral",
            name = "Mistral AI",
            baseEndpoint = "https://api.mistral.ai/v1/chat/completions",
            apiFormat = ProviderApiFormat.OPENAI_COMPATIBLE,
            models = listOf(
                ProviderModelSpec("mistral-small-latest", "Mistral Small", 32_000, isFastTier = true),
                ProviderModelSpec("mistral-large-latest", "Mistral Large", 128_000, supportsReasoning = true, supportsTools = true)
            ),
            defaultModelId = "mistral-small-latest",
            note = "Official Mistral API. Requires user-authorized API key."
        ),
        ExternalProviderSpec(
            id = "xai",
            name = "xAI Grok",
            baseEndpoint = "https://api.x.ai/v1/chat/completions",
            apiFormat = ProviderApiFormat.OPENAI_COMPATIBLE,
            models = listOf(
                ProviderModelSpec("grok-2-latest", "Grok 2", 128_000, supportsReasoning = true, supportsTools = true)
            ),
            defaultModelId = "grok-2-latest",
            note = "Official xAI API. Requires user-authorized API key."
        ),
        ExternalProviderSpec(
            id = "perplexity",
            name = "Perplexity",
            baseEndpoint = "https://api.perplexity.ai/chat/completions",
            apiFormat = ProviderApiFormat.OPENAI_COMPATIBLE,
            models = listOf(
                ProviderModelSpec("sonar", "Sonar", 128_000, supportsWebSearch = true, isFastTier = true),
                ProviderModelSpec("sonar-pro", "Sonar Pro", 200_000, supportsReasoning = true, supportsWebSearch = true)
            ),
            defaultModelId = "sonar",
            note = "Official Perplexity API with live web search grounding. Requires user-authorized API key."
        )
    )

    fun specById(id: String): ExternalProviderSpec? = allProviders.firstOrNull { it.id == id }
}

/**
 * Classifies prompt intent and selects ONLY eligible configured providers/models.
 * Never sends unsupported inputs (e.g., images or audio) to text-only models.
 */
object SmartModelRouter {

    fun classifyPrompt(
        prompt: String,
        hasImages: Boolean = false,
        hasAudio: Boolean = false,
        hasDocuments: Boolean = false
    ): PromptCategory {
        if (hasAudio) return PromptCategory.AUDIO
        if (hasImages) return PromptCategory.VISION
        if (hasDocuments) return PromptCategory.DOCUMENT

        val lower = prompt.lowercase()
        val greetingRegex = Regex("\\b(hi|hello|salam|assalam|thanks|ok|bye|kya haal)\\b")
        return when {
            listOf("kotlin", "java", "python", "code", "bug", "error", "stack trace", "gradle", "compose", "debug", "refactor", "regex", "sql", "function", "crash").any { lower.contains(it) } ->
                PromptCategory.CODING
            listOf("latest", "today", "news", "current", "2025", "2026", "price", "weather", "search", "research", "sources", "compare").any { lower.contains(it) } ->
                PromptCategory.RESEARCH
            listOf("why", "analyze", "compare", "architect", "plan", "prove", "solve", "trade-off", "explain in detail", "step by step").any { lower.contains(it) } || lower.length > 140 ->
                PromptCategory.REASONING
            lower.length < 36 && greetingRegex.containsMatchIn(lower) ->
                PromptCategory.SIMPLE
            else -> PromptCategory.SIMPLE
        }
    }

    fun selectProviders(
        mode: ResponseOrchestrationMode,
        category: PromptCategory,
        availableStates: List<ProviderRuntimeState>,
        defaultProviderId: String
    ): List<ProviderRuntimeState> {
        val eligible = availableStates.filter { state ->
            val model = state.spec.models.firstOrNull { it.modelId == state.selectedModelId } ?: state.spec.models.first()
            val isUsable = state.spec.apiFormat == ProviderApiFormat.FIREBASE_GEMINI ||
                (state.hasKeyConfigured && state.isEnabled && state.isTestedConnected)
            val supportsInput = when (category) {
                PromptCategory.VISION -> model.supportsVision
                PromptCategory.AUDIO -> model.supportsAudio
                else -> true
            }
            isUsable && supportsInput
        }
        if (eligible.isEmpty()) {
            return availableStates.filter { it.spec.apiFormat == ProviderApiFormat.FIREBASE_GEMINI }.take(1)
        }

        return when (mode) {
            ResponseOrchestrationMode.FAST -> {
                val preferred = eligible.firstOrNull { it.spec.id == defaultProviderId }
                listOf(preferred ?: eligible.first())
            }
            ResponseOrchestrationMode.SMART -> {
                if (category == PromptCategory.SIMPLE) {
                    val preferred = eligible.firstOrNull { it.spec.id == defaultProviderId }
                    listOf(preferred ?: eligible.first())
                } else {
                    // Prioritize reasoning/coding/research strength and cap parallel fan-out at 3 for speed
                    eligible.sortedByDescending { state ->
                        val m = state.spec.models.firstOrNull { it.modelId == state.selectedModelId } ?: state.spec.models.first()
                        var score = 0
                        if (state.spec.id == defaultProviderId) score += 2
                        if (category == PromptCategory.REASONING && m.supportsReasoning) score += 4
                        if (category == PromptCategory.CODING && m.supportsReasoning) score += 3
                        if (category == PromptCategory.RESEARCH && m.supportsWebSearch) score += 5
                        if (state.spec.apiFormat == ProviderApiFormat.FIREBASE_GEMINI) score += 1
                        score
                    }.take(3)
                }
            }
            ResponseOrchestrationMode.DEEP_RESEARCH -> eligible.take(4)
        }
    }
}

/**
 * Lightweight, zero-dependency official REST client + parallel multi-model orchestrator
 * & answer-synthesis engine built on top of existing Firebase AI Logic (`NyvoraAiClient`).
 */
class MultiProviderAiEngine(
    private val geminiClient: NyvoraAiClient,
    private val webResearchEngine: WebResearchEngine? = null
) {
    /**
     * Executes a real connectivity ping against an external provider's official API.
     * Never returns success unless HTTP 2xx returns a valid response body.
     */
    suspend fun testExternalProviderConnection(
        spec: ExternalProviderSpec,
        apiKey: String,
        modelId: String = spec.defaultModelId
    ): ProviderResponseResult = withContext(Dispatchers.IO) {
        if (spec.apiFormat == ProviderApiFormat.FIREBASE_GEMINI) {
            return@withContext ProviderResponseResult(
                providerId = spec.id,
                providerName = spec.name,
                modelId = modelId,
                text = "Firebase AI Logic active",
                latencyMs = 0L
            )
        }
        val cleanKey = apiKey.trim()
        if (cleanKey.isBlank()) {
            return@withContext ProviderResponseResult(
                providerId = spec.id,
                providerName = spec.name,
                modelId = modelId,
                text = "",
                latencyMs = 0L,
                error = "API key is empty."
            )
        }
        callExternalChatCompletion(
            spec = spec,
            apiKey = cleanKey,
            modelId = modelId,
            prompt = "Reply with OK only.",
            systemInstruction = "Respond concisely with OK.",
            maxTokens = 16,
            timeoutMs = 10_000L
        )
    }

    /**
     * Orchestrates either direct single-model streaming (FAST / single configured model)
     * or parallel multi-model fan-out + synthesis (SMART / DEEP_RESEARCH with >= 2 configured providers).
     */
    suspend fun executeOrchestratedChat(
        mode: ResponseOrchestrationMode,
        userMessage: String,
        userName: String,
        preferredLanguage: String,
        historyPairs: List<Pair<String, String>>,
        approvedMemories: List<String>,
        availableStates: List<ProviderRuntimeState>,
        apiKeysByProvider: Map<String, String>,
        defaultProviderId: String,
        speedMode: String,
        preferredGeminiModel: String,
        communicationStyle: String,
        humorLevel: Float,
        emotionIntensity: Float,
        responseLength: String,
        attachedBitmaps: List<Bitmap> = emptyList(),
        documentContextBlocks: List<String> = emptyList(),
        inlineBinaryParts: List<Pair<ByteArray, String>> = emptyList(),
        webSearchProviderUrl: String = "",
        onChunk: (String) -> Unit,
        onSentenceReady: ((String, String) -> Unit)? = null,
        onMetaUpdate: (ResponseIntelligenceMeta) -> Unit = {}
    ): Pair<String, ResponseIntelligenceMeta> {
        val startedMs = System.currentTimeMillis()
        val hasAudio = inlineBinaryParts.any { it.second.startsWith("audio/") }
        val category = SmartModelRouter.classifyPrompt(
            prompt = userMessage,
            hasImages = attachedBitmaps.isNotEmpty(),
            hasAudio = hasAudio,
            hasDocuments = documentContextBlocks.isNotEmpty() || inlineBinaryParts.isNotEmpty()
        )
        val selected = SmartModelRouter.selectProviders(mode, category, availableStates, defaultProviderId)

        var firstTokenMs: Long? = null
        val externalSelected = selected.filter { it.spec.apiFormat != ProviderApiFormat.FIREBASE_GEMINI }

        // Direct fast streaming path when only 1 model is selected OR multimodal attachments require Gemini directly
        if (externalSelected.isEmpty() || attachedBitmaps.isNotEmpty() || inlineBinaryParts.isNotEmpty() || documentContextBlocks.isNotEmpty()) {
            var webContext = ""
            var usedSearch = false
            if (mode == ResponseOrchestrationMode.DEEP_RESEARCH && webResearchEngine != null && userMessage.isNotBlank()) {
                onMetaUpdate(
                    ResponseIntelligenceMeta(
                        modeLabel = mode.label,
                        categoryLabel = category.label,
                        contributors = listOf("Searching live web...")
                    )
                )
                val searchRes = runCatching {
                    withTimeoutOrNull(8_000L) {
                        webResearchEngine?.searchAndSummarize(
                            query = userMessage,
                            customProviderUrl = webSearchProviderUrl
                        )
                    }
                }.getOrNull()
                if (searchRes != null && searchRes.summary.isNotBlank()) {
                    usedSearch = true
                    webContext = "\n\nREAL WEB RESEARCH RESULTS:\n${searchRes.summary}"
                }
            }

            val finalPrompt = if (webContext.isNotBlank()) "$userMessage$webContext" else userMessage
            val text = geminiClient.streamMultimodalChatReply(
                userMessage = finalPrompt,
                userName = userName,
                preferredLanguage = preferredLanguage,
                historyPairs = historyPairs,
                approvedMemories = approvedMemories,
                onChunk = onChunk,
                onSentenceReady = onSentenceReady,
                attachedBitmaps = attachedBitmaps,
                documentContextBlocks = documentContextBlocks,
                inlineBinaryParts = inlineBinaryParts,
                speedMode = if (mode == ResponseOrchestrationMode.FAST) "fast" else if (mode == ResponseOrchestrationMode.DEEP_RESEARCH) "deep" else speedMode,
                preferredModel = preferredGeminiModel,
                communicationStyle = communicationStyle,
                humorLevel = humorLevel,
                emotionIntensity = emotionIntensity,
                responseLength = responseLength,
                onTimingUpdate = { ttft, _ ->
                    if (firstTokenMs == null && ttft != null) firstTokenMs = ttft
                }
            )
            val totalMs = (System.currentTimeMillis() - startedMs).coerceAtLeast(1L)
            val meta = ResponseIntelligenceMeta(
                modeLabel = if (mode == ResponseOrchestrationMode.FAST) "Fast AI" else mode.label,
                categoryLabel = category.label,
                contributors = listOf("Google Gemini ($preferredGeminiModel)"),
                synthesized = false,
                usedWebSearch = usedSearch,
                ttftMs = firstTokenMs ?: totalMs,
                totalLatencyMs = totalMs
            )
            onMetaUpdate(meta)
            return text to meta
        }

        // Parallel Multi-AI fan-out across eligible configured external models (+ Gemini + optional live web search)
        val systemText = "You are ARMAN JARVIS (NYVORA). Be factual, concise, and helpful. Never invent sources."
        onMetaUpdate(
            ResponseIntelligenceMeta(
                modeLabel = mode.label,
                categoryLabel = category.label,
                contributors = selected.map { it.spec.name }
            )
        )

        val (responses, webSummary) = coroutineScope {
            val localResearch = webResearchEngine
            val webDeferred = if (mode == ResponseOrchestrationMode.DEEP_RESEARCH && localResearch != null) {
                async(Dispatchers.IO) {
                    runCatching {
                        withTimeoutOrNull(9_000L) {
                            localResearch.searchAndSummarize(
                                query = userMessage,
                                customProviderUrl = webSearchProviderUrl
                            ).summary
                        }
                    }.getOrNull()
                }
            } else null

            val modelDeferreds = selected.map { st ->
                async(Dispatchers.IO) {
                    if (st.spec.apiFormat == ProviderApiFormat.FIREBASE_GEMINI) {
                        val t0 = System.currentTimeMillis()
                        try {
                            val gText = geminiClient.streamMultimodalChatReply(
                                userMessage = userMessage,
                                userName = userName,
                                preferredLanguage = preferredLanguage,
                                historyPairs = historyPairs.takeLast(6),
                                approvedMemories = approvedMemories.take(6),
                                onChunk = {},
                                speedMode = speedMode,
                                preferredModel = st.selectedModelId,
                                communicationStyle = communicationStyle,
                                humorLevel = humorLevel,
                                emotionIntensity = emotionIntensity,
                                responseLength = responseLength
                            )
                            ProviderResponseResult(
                                providerId = st.spec.id,
                                providerName = st.spec.name,
                                modelId = st.selectedModelId,
                                text = gText,
                                latencyMs = System.currentTimeMillis() - t0
                            )
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            ProviderResponseResult(st.spec.id, st.spec.name, st.selectedModelId, "", System.currentTimeMillis() - t0, e.localizedMessage ?: "Gemini error")
                        }
                    } else {
                        val key = apiKeysByProvider[st.spec.id].orEmpty()
                        withTimeoutOrNull(14_000L) {
                            callExternalChatCompletion(
                                spec = st.spec,
                                apiKey = key,
                                modelId = st.selectedModelId,
                                prompt = userMessage,
                                systemInstruction = systemText,
                                maxTokens = 900,
                                timeoutMs = 13_000L
                            )
                        } ?: ProviderResponseResult(
                            st.spec.id, st.spec.name, st.selectedModelId, "", 14_000L, "Timed out after 14s"
                        )
                    }
                }
            }

            val modelResults = modelDeferreds.awaitAll()
            val webRes = webDeferred?.await()
            modelResults to webRes
        }

        val successes = responses.filter { it.isSuccess }
        val failures = responses.filter { !it.isSuccess }
        val fallbackNote = if (failures.isNotEmpty()) {
            "Unavailable: " + failures.joinToString(", ") { "${it.providerName} (${it.error?.take(48) ?: "failed"})" }
        } else null

        if (successes.isEmpty()) {
            // Safe fallback directly to Gemini
            val text = geminiClient.streamMultimodalChatReply(
                userMessage = userMessage,
                userName = userName,
                preferredLanguage = preferredLanguage,
                historyPairs = historyPairs,
                approvedMemories = approvedMemories,
                onChunk = onChunk,
                onSentenceReady = onSentenceReady,
                speedMode = "fast",
                preferredModel = preferredGeminiModel
            )
            val totalMs = (System.currentTimeMillis() - startedMs).coerceAtLeast(1L)
            val meta = ResponseIntelligenceMeta(
                modeLabel = "Fallback AI",
                categoryLabel = category.label,
                contributors = listOf("Google Gemini ($preferredGeminiModel)"),
                synthesized = false,
                ttftMs = totalMs,
                totalLatencyMs = totalMs,
                fallbackNote = fallbackNote
            )
            onMetaUpdate(meta)
            return text to meta
        }

        if (successes.size == 1 && webSummary.isNullOrBlank()) {
            val single = successes.first()
            onChunk(single.text)
            val totalMs = (System.currentTimeMillis() - startedMs).coerceAtLeast(1L)
            val meta = ResponseIntelligenceMeta(
                modeLabel = mode.label,
                categoryLabel = category.label,
                contributors = listOf("${single.providerName} (${single.modelId})"),
                synthesized = false,
                usedWebSearch = false,
                ttftMs = single.latencyMs,
                totalLatencyMs = totalMs,
                fallbackNote = fallbackNote
            )
            onMetaUpdate(meta)
            return single.text to meta
        }

        // Dedicated Synthesis Step combining strengths, deduplicating, and flagging real disagreements
        val synthesisPrompt = buildSynthesisPrompt(userMessage, successes, webSummary)
        val synthesizedText = geminiClient.streamMultimodalChatReply(
            userMessage = synthesisPrompt,
            userName = userName,
            preferredLanguage = preferredLanguage,
            historyPairs = emptyList(),
            approvedMemories = emptyList(),
            onChunk = onChunk,
            onSentenceReady = onSentenceReady,
            speedMode = if (mode == ResponseOrchestrationMode.DEEP_RESEARCH) "deep" else "balanced",
            preferredModel = preferredGeminiModel,
            onTimingUpdate = { ttft, _ ->
                if (firstTokenMs == null && ttft != null) firstTokenMs = ttft
            }
        )
        val totalMs = (System.currentTimeMillis() - startedMs).coerceAtLeast(1L)
        val meta = ResponseIntelligenceMeta(
            modeLabel = mode.label,
            categoryLabel = category.label,
            contributors = successes.map { "${it.providerName} (${it.modelId})" },
            synthesized = true,
            usedWebSearch = !webSummary.isNullOrBlank(),
            ttftMs = firstTokenMs ?: totalMs,
            totalLatencyMs = totalMs,
            fallbackNote = fallbackNote
        )
        onMetaUpdate(meta)
        return synthesizedText to meta
    }

    internal fun buildSynthesisPrompt(
        originalQuestion: String,
        responses: List<ProviderResponseResult>,
        webResearchSummary: String?
    ): String = buildString {
        appendLine("Synthesize ONE clear, unified, non-repetitive final answer to the user's question by critically comparing the model outputs below.")
        appendLine("Rules:")
        appendLine("- Combine the strongest verified details and remove duplication.")
        appendLine("- NEVER treat majority agreement among models as proof of truth.")
        appendLine("- If the models disagree on a fact, explicitly point out the disagreement and uncertainty.")
        if (!webResearchSummary.isNullOrBlank()) {
            appendLine("- Ground current facts in the web research sources below and preserve references.")
        }
        appendLine()
        appendLine("USER QUESTION: $originalQuestion")
        if (!webResearchSummary.isNullOrBlank()) {
            appendLine()
            appendLine("LIVE WEB RESEARCH EVIDENCE:")
            appendLine(webResearchSummary)
        }
        responses.forEachIndexed { idx, r ->
            appendLine()
            appendLine("MODEL OUTPUT ${idx + 1} [${r.providerName} / ${r.modelId}]:")
            appendLine(r.text.take(2600))
        }
    }

    private fun callExternalChatCompletion(
        spec: ExternalProviderSpec,
        apiKey: String,
        modelId: String,
        prompt: String,
        systemInstruction: String,
        maxTokens: Int,
        timeoutMs: Long
    ): ProviderResponseResult {
        val started = System.currentTimeMillis()
        var conn: HttpURLConnection? = null
        return try {
            val url = URL(spec.baseEndpoint)
            conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = timeoutMs.toInt().coerceIn(4_000, 15_000)
                readTimeout = timeoutMs.toInt().coerceIn(4_000, 20_000)
                doOutput = true
                setRequestProperty("Content-Type", "application/json")
                when (spec.apiFormat) {
                    ProviderApiFormat.ANTHROPIC_MESSAGES -> {
                        setRequestProperty("x-api-key", apiKey)
                        setRequestProperty("anthropic-version", "2023-06-01")
                    }
                    else -> setRequestProperty("Authorization", "Bearer $apiKey")
                }
            }

            val payload = when (spec.apiFormat) {
                ProviderApiFormat.ANTHROPIC_MESSAGES -> JSONObject().apply {
                    put("model", modelId)
                    put("max_tokens", maxTokens)
                    put("system", systemInstruction)
                    put("messages", JSONArray().put(JSONObject().apply {
                        put("role", "user")
                        put("content", prompt)
                    }))
                }
                else -> JSONObject().apply {
                    put("model", modelId)
                    put("max_tokens", maxTokens)
                    put("messages", JSONArray().apply {
                        put(JSONObject().put("role", "system").put("content", systemInstruction))
                        put(JSONObject().put("role", "user").put("content", prompt))
                    })
                }
            }

            OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { writer ->
                writer.write(payload.toString())
                writer.flush()
            }

            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val rawBody = stream?.let {
                BufferedReader(InputStreamReader(it, Charsets.UTF_8)).use { br -> br.readText() }
            }.orEmpty()
            val latency = (System.currentTimeMillis() - started).coerceAtLeast(1L)

            if (code !in 200..299) {
                return ProviderResponseResult(
                    providerId = spec.id,
                    providerName = spec.name,
                    modelId = modelId,
                    text = "",
                    latencyMs = latency,
                    error = "HTTP $code: ${rawBody.take(160)}"
                )
            }

            val parsedText = extractAnswerText(spec.apiFormat, rawBody)
            if (parsedText.isBlank()) {
                ProviderResponseResult(spec.id, spec.name, modelId, "", latency, "Empty model response")
            } else {
                ProviderResponseResult(spec.id, spec.name, modelId, parsedText, latency)
            }
        } catch (e: Exception) {
            ProviderResponseResult(
                providerId = spec.id,
                providerName = spec.name,
                modelId = modelId,
                text = "",
                latencyMs = (System.currentTimeMillis() - started).coerceAtLeast(1L),
                error = e.localizedMessage ?: e.javaClass.simpleName
            )
        } finally {
            conn?.disconnect()
        }
    }

    internal fun extractAnswerText(format: ProviderApiFormat, jsonBody: String): String = runCatching {
        val root = JSONObject(jsonBody)
        when (format) {
            ProviderApiFormat.ANTHROPIC_MESSAGES -> {
                val contentArr = root.optJSONArray("content") ?: return@runCatching ""
                buildString {
                    for (i in 0 until contentArr.length()) {
                        val item = contentArr.optJSONObject(i) ?: continue
                        if (item.optString("type") == "text") append(item.optString("text"))
                    }
                }.trim()
            }
            else -> {
                val choices = root.optJSONArray("choices") ?: return@runCatching ""
                choices.optJSONObject(0)
                    ?.optJSONObject("message")
                    ?.optString("content")
                    ?.trim()
                    .orEmpty()
            }
        }
    }.getOrDefault("")
}
