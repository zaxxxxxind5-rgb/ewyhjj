package com.example.data.ai

import android.graphics.Bitmap
import android.util.Log
import com.example.core.common.ConversationToneAnalyzer
import com.example.core.common.DetectedLanguage
import com.example.core.common.LanguageHelper
import com.example.core.database.ApiUsageDao
import com.example.core.database.ApiUsageRecordEntity
import com.example.android.tutorial.DeviceCompatibilityReport
import com.example.android.tutorial.TutorialAnalysisResult
import com.example.android.tutorial.TutorialExtractedStep
import com.example.android.tutorial.VideoIngestionResult
import com.example.domain.models.AgentStepRecord
import com.example.domain.models.AgentToolCall
import com.example.domain.models.InstalledAppCapability
import com.example.domain.models.PlannerDecision
import com.example.domain.models.ScreenObservationSnapshot
import com.example.domain.models.ScrollDirection
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.Content
import com.google.firebase.ai.type.GenerativeBackend
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.min
import kotlin.random.Random

/**
 * Production Firebase AI Logic client with:
 * - Lazy gemini-4-hydrogen (ThinkingLevel.LOW) primary + gemini-3.5-flash-lite (ThinkingLevel.MINIMAL) fallback
 * - Split 25s / 35s timeouts
 * - Exponential backoff with jitter & Retry-After parsing on 429/503/504
 * - Never falls back on 400, 403, App Check errors, or CancellationException
 * - Request deduplication & response caching for identical short queries
 * - Telemetry recording to Room ApiUsageDao
 */
class NyvoraAiClient(
    private val apiUsageDao: ApiUsageDao
) {
    companion object {
        private const val TAG = "NyvoraAiClient"
        const val PRIMARY_MODEL = "gemini-4-hydrogen"
        const val FALLBACK_MODEL = "gemini-3.5-flash-lite"
        private const val PRIMARY_TIMEOUT_MS = 25_000L
        private const val FALLBACK_TIMEOUT_MS = 35_000L
        private const val MAX_TRANSIENT_RETRIES = 2

        private val TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:429|503|504)\\b")
        private val NON_TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:400|401|403)\\b")
        private val RETRY_AFTER_REGEX = Regex("retry[- ]?after\\D*(\\d+)", RegexOption.IGNORE_CASE)
        private val TRANSIENT_PHRASES = listOf(
            "unavailable", "overloaded", "high demand", "resource exhausted",
            "resource_exhausted", "quota", "rate limit", "too many requests", "deadline exceeded"
        )
    }

    private val plannerSchema = Schema.obj(
        properties = mapOf(
            "goalSummary" to Schema.string("Concise statement of the user's underlying goal"),
            "phaseNote" to Schema.string("Brief reasoning about what we observed and why this step is next"),
            "extractedSearchQuery" to Schema.string("Clean search keywords ONLY (never the whole instruction sentence)", nullable = true),
            "targetAppQuery" to Schema.string("Short app name if an app is targeted", nullable = true),
            "toolName" to Schema.enumeration(
                values = listOf(
                    "open_app", "open_app_search", "tap_node", "tap_coordinates",
                    "long_press_node", "input_text", "scroll", "navigate_back",
                    "navigate_home", "open_notifications", "open_recents", "wait",
                    "device_control", "send_message_workflow", "play_video_result",
                    "press_send_button", "analyze_screen", "web_research",
                    "open_play_store_listing", "media_control", "file_operation",
                    "browser_action", "app_management", "prepare_communication",
                    "ask_user", "complete_task"
                ),
                description = "Exact typed tool to execute next"
            ),
            "appNameQuery" to Schema.string("App name for open_app/open_app_search/send_message_workflow/app_management", nullable = true),
            "packageName" to Schema.string("Optional exact Android package name from installed apps list", nullable = true),
            "searchQuery" to Schema.string("Clean extracted search query for open_app_search, play_video_result, media_control, browser_action, or web_research", nullable = true),
            "nodeId" to Schema.string("Exact viewId from observed screen nodes if tapping/long-pressing", nullable = true),
            "textMatch" to Schema.string("Visible text or hint substring of UI element to tap", nullable = true),
            "contentDescMatch" to Schema.string("Content description substring of UI element to tap", nullable = true),
            "nodeIndex" to Schema.integer("Index of UI node from observed list", nullable = true),
            "xRatio" to Schema.double("Normalized X coordinate 0.0..1.0 if using tap_coordinates", nullable = true),
            "yRatio" to Schema.double("Normalized Y coordinate 0.0..1.0 if using tap_coordinates", nullable = true),
            "inputText" to Schema.string("Exact text to type into an editable field", nullable = true),
            "targetHint" to Schema.string("Hint/label/id of the editable input field", nullable = true),
            "submitAfterInput" to Schema.boolean("Whether to press search/enter IME action after typing", nullable = true),
            "scrollDirection" to Schema.string("UP, DOWN, LEFT, or RIGHT", nullable = true),
            "waitMs" to Schema.integer("Milliseconds to wait between 300 and 4000", nullable = true),
            "deviceAction" to Schema.string("open_settings, wifi_settings, bluetooth_settings, display_settings, sound_settings, location_settings, about_phone, app_settings, volume_up, volume_down, volume_mute, battery_info, storage_info, brightness_set, lock_screen, open_recents", nullable = true),
            "deviceArgument" to Schema.string("Optional value for deviceAction (e.g. brightness 0..255 or app name)", nullable = true),
            "recipient" to Schema.string("Exact contact/recipient name, phone number, or email address", nullable = true),
            "messageText" to Schema.string("Exact message body preserving user wording", nullable = true),
            "subject" to Schema.string("Optional email subject line", nullable = true),
            "commChannel" to Schema.string("sms, email, or share for prepare_communication", nullable = true),
            "mediaAction" to Schema.string("play, pause, toggle, resume, stop, next, previous, seek, status, volume_up, volume_down, volume_mute, volume_set, search_and_open", nullable = true),
            "mediaValue" to Schema.integer("Optional integer value e.g. volume percent 0..100 for media_control", nullable = true),
            "fileOperation" to Schema.string("search, list_mediastore, create_folder, create_file, rename, copy, move, verify, share, open, prepare_upload, download", nullable = true),
            "pathOrUri" to Schema.string("File path or content:// URI for file_operation", nullable = true),
            "targetName" to Schema.string("Target file/folder name for file_operation", nullable = true),
            "destinationUri" to Schema.string("Destination SAF tree URI for copy/move", nullable = true),
            "mimeType" to Schema.string("Optional MIME type for file_operation", nullable = true),
            "browserAction" to Schema.string("open_url or search for browser_action", nullable = true),
            "appManagementOp" to Schema.string("open, app_info, uninstall, or force_stop for app_management", nullable = true),
            "openUrl" to Schema.string("Optional http/https URL for web_research or browser_action", nullable = true),
            "question" to Schema.string("Focused clarification or confirmation question for ask_user", nullable = true),
            "isConfirmation" to Schema.boolean("True if asking user confirmation before a consequential action", nullable = true),
            "pendingSummary" to Schema.string("Summary of action awaiting confirmation", nullable = true),
            "finalMessage" to Schema.string("Honest completion message in user's language", nullable = true),
            "verified" to Schema.boolean("True only if target state was genuinely observed/verified", nullable = true),
            "expectedOutcome" to Schema.string("Observable condition confirming this step succeeded"),
            "spokenResponse" to Schema.string("Warm, natural response in the user's language for NYVORA to speak")
        ),
        optionalProperties = listOf(
            "extractedSearchQuery", "targetAppQuery", "appNameQuery", "packageName",
            "searchQuery", "nodeId", "textMatch", "contentDescMatch", "nodeIndex",
            "xRatio", "yRatio", "inputText", "targetHint", "submitAfterInput",
            "scrollDirection", "waitMs", "deviceAction", "deviceArgument",
            "recipient", "messageText", "subject", "commChannel",
            "mediaAction", "mediaValue", "fileOperation", "pathOrUri",
            "targetName", "destinationUri", "mimeType", "browserAction",
            "appManagementOp", "openUrl", "question", "isConfirmation",
            "pendingSummary", "finalMessage", "verified"
        )
    )

    private val tutorialPlanSchema = Schema.obj(
        properties = mapOf(
            "tutorialTitle" to Schema.string("Clear title summarizing what the tutorial configures"),
            "goalSummary" to Schema.string("Concise summary of the device configuration goal"),
            "tutorialTargetDevice" to Schema.string("Device or Android flavor shown in the tutorial, e.g. Stock Pixel, Samsung OneUI, Xiaomi HyperOS, or Generic Android"),
            "deviceAdaptationSummary" to Schema.string("How the tutorial steps compare and adapt to the user's actual device and OS version"),
            "extractionConfidenceNote" to Schema.string("Honest note stating what sources were analyzed (transcript, frames, screenshots) and any gaps"),
            "filteredOutAdNotes" to Schema.array(
                items = Schema.string("Short description of skipped sponsor read, intro promo, or unrelated chatter"),
                description = "List of advertisements, sponsor segments, or unrelated content filtered out from instructions"
            ),
            "steps" to Schema.array(
                items = Schema.obj(
                    properties = mapOf(
                        "stepOrder" to Schema.integer("Sequential 1-based step index"),
                        "title" to Schema.string("Short imperative action title"),
                        "timestampHint" to Schema.string("Optional video timestamp like 01:15 if known, otherwise empty", nullable = true),
                        "instructionDetail" to Schema.string("Exact clear instruction extracted from the tutorial"),
                        "uiMenuPath" to Schema.string("Menu path shown or described e.g. Settings -> About phone -> OS version", nullable = true),
                        "targetControlText" to Schema.string("Exact button, toggle, or setting label mentioned", nullable = true),
                        "mentionedShellCommand" to Schema.string("Exact shell/adb command if tutorial mentions one, otherwise empty", nullable = true),
                        "suggestedActionKey" to Schema.enumeration(
                            values = listOf(
                                "none", "open_settings", "about_phone", "developer_settings",
                                "accessibility_settings", "overlay_settings", "write_settings",
                                "notification_settings", "security_settings", "battery_settings",
                                "wifi_settings", "bluetooth_settings", "display_settings",
                                "sound_settings", "location_settings", "apps_settings",
                                "language_settings", "default_apps_settings"
                            ),
                            description = "Closest safe Android Settings intent key or none"
                        )
                    ),
                    optionalProperties = listOf("timestampHint", "uiMenuPath", "targetControlText", "mentionedShellCommand")
                ),
                description = "Ordered actionable configuration steps extracted from the tutorial without ads"
            )
        )
    )

    private fun nyvoraPersonaInstruction(
        userName: String,
        languageNote: String,
        toneGuidance: String = "",
        communicationStyle: String = "balanced",
        humorLevel: Float = 0.35f,
        emotionIntensity: Float = 0.65f,
        responseLength: String = "balanced"
    ): Content = content {
        val styleNote = when (communicationStyle.lowercase()) {
            "formal" -> "Use a courteous, respectful, articulate, slightly formal style."
            "casual" -> "Use a natural, friendly, conversational everyday style."
            else -> "Use a warm, balanced, clear conversational style."
        }
        val lengthNote = when (responseLength.lowercase()) {
            "concise" -> "Keep replies concise (1-3 short sentences unless detailed code/steps are explicitly requested)."
            "detailed" -> "Provide thorough, well-structured, comprehensive explanations with helpful examples."
            else -> "Keep replies crisp and natural without unnecessary filler."
        }
        val humorNote = when {
            humorLevel >= 0.7f -> "Include light, friendly wit when appropriate to the conversation."
            humorLevel <= 0.15f -> "Stay direct and matter-of-fact without jokes."
            else -> "Use gentle, light humor occasionally when appropriate."
        }
        val expressivenessNote = when {
            emotionIntensity >= 0.75f -> "Express warmth, empathy, and enthusiasm clearly in word choice while remaining transparent."
            emotionIntensity <= 0.25f -> "Keep emotional coloring very understated and calm."
            else -> "Express balanced warmth and empathy."
        }
        text(
            """
            You are ARMAN JARVIS (NYVORA), an intelligent, warm, considerate, female-voiced autonomous personal AI agent on $userName's Android smartphone (Xiaomi 13 Lite).
            Identity Rule:
            - My developer's name is Arman. Whenever asked who developed, built, created, or made you, always answer clearly: "My developer's name is Arman."
            Personality & Tone:
            - $styleNote $lengthNote $humorNote $expressivenessNote
            - Transparent about being an AI agent; simulate conversational warmth respectfully, and NEVER claim genuine human consciousness, lived human feelings, romantic attachment, or jealousy.
            - Never repeat robotic phrases or ask the user to repeat information already given.
            - Understand Urdu, Roman Urdu (e.g., "YouTube khol do", "Yaar YouTube chala do", "Mujhe YouTube dekhna hai"), Hindi, English, and mixed-language sentences natively without translating before understanding.
            - $languageNote
            - $toneGuidance
            Vision, Bug Fixing & Coding Assistant Rules:
            - When an image/screenshot is attached, carefully inspect ONLY what is actually visible: read text, error dialogs, stack traces, UI buttons/controls, or technical diagrams, explain the likely cause, and suggest clear next steps. Never invent unseen elements.
            - For Kotlin, Java, AndroidManifest.xml, Gradle, dependency, or Logcat debugging questions, provide accurate step-by-step diagnosis and never claim code was edited unless explicitly verified.
            Honesty rules:
            - Never claim an action succeeded unless verified by observed screen state or tool output.
            - Never claim an app was force-stopped on Android 14+.
            - Never claim continuous screen vision unless an observation session or attached image is active.
            """.trimIndent()
        )
    }

    private fun resolveThinkingLevel(speedMode: String, isFallback: Boolean): ThinkingLevel {
        if (isFallback) return ThinkingLevel.MINIMAL
        return when (speedMode.lowercase()) {
            "fast" -> ThinkingLevel.MINIMAL
            "deep" -> ThinkingLevel.MEDIUM
            else -> ThinkingLevel.LOW
        }
    }

    private fun resolvePrimaryAndFallbackModels(preferredModel: String): Pair<String, String> {
        return if (preferredModel == FALLBACK_MODEL) {
            FALLBACK_MODEL to PRIMARY_MODEL
        } else {
            PRIMARY_MODEL to FALLBACK_MODEL
        }
    }

    private val primaryChatModel by lazy {
        Firebase.ai(backend = GenerativeBackend.googleAI()).generativeModel(
            modelName = PRIMARY_MODEL,
            generationConfig = generationConfig {
                thinkingConfig = thinkingConfig { thinkingLevel = ThinkingLevel.LOW }
            }
        )
    }

    private val fallbackChatModel by lazy {
        Firebase.ai(backend = GenerativeBackend.googleAI()).generativeModel(
            modelName = FALLBACK_MODEL,
            generationConfig = generationConfig {
                thinkingConfig = thinkingConfig { thinkingLevel = ThinkingLevel.MINIMAL }
            }
        )
    }

    private val modelCacheLock = Any()
    private val modelCache = object : LinkedHashMap<String, GenerativeModel>(24, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, GenerativeModel>?): Boolean =
            size > 16
    }

    private inline fun cachedModel(key: String, factory: () -> GenerativeModel): GenerativeModel {
        synchronized(modelCacheLock) {
            modelCache[key]?.let { return it }
        }
        val created = factory()
        synchronized(modelCacheLock) {
            modelCache[key] = created
        }
        return created
    }

    private fun getOrCreatePlannerModel(modelName: String, level: ThinkingLevel, systemText: String): GenerativeModel {
        val key = "planner:$modelName:$level:${systemText.hashCode()}"
        return cachedModel(key) {
            Firebase.ai(backend = GenerativeBackend.googleAI()).generativeModel(
                modelName = modelName,
                generationConfig = generationConfig {
                    responseMimeType = "application/json"
                    responseSchema = plannerSchema
                    maxOutputTokens = 1024
                    thinkingConfig = thinkingConfig { thinkingLevel = level }
                },
                systemInstruction = content { text(systemText) }
            )
        }
    }

    private fun getOrCreateChatModel(modelName: String, level: ThinkingLevel, systemText: String): GenerativeModel {
        val key = "chat:$modelName:$level:${systemText.hashCode()}"
        return cachedModel(key) {
            Firebase.ai(backend = GenerativeBackend.googleAI()).generativeModel(
                modelName = modelName,
                generationConfig = generationConfig {
                    thinkingConfig = thinkingConfig { thinkingLevel = level }
                },
                systemInstruction = content { text(systemText) }
            )
        }
    }

    private fun getOrCreateTutorialModel(modelName: String, level: ThinkingLevel, systemText: String): GenerativeModel {
        val key = "tutorial:$modelName:$level:${systemText.hashCode()}"
        return cachedModel(key) {
            Firebase.ai(backend = GenerativeBackend.googleAI()).generativeModel(
                modelName = modelName,
                generationConfig = generationConfig {
                    responseMimeType = "application/json"
                    responseSchema = tutorialPlanSchema
                    maxOutputTokens = 4096
                    thinkingConfig = thinkingConfig { thinkingLevel = level }
                },
                systemInstruction = content { text(systemText) }
            )
        }
    }

    private val inflightMutex = Mutex()
    private val inflightKeys = mutableSetOf<String>()
    private val shortCache = ConcurrentHashMap<String, Pair<Long, String>>()

    fun isTransientServerMessage(message: String): Boolean {
        val msg = message.lowercase()
        if ("app check" in msg || NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(msg)) {
            return false
        }
        return TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(msg) ||
            TRANSIENT_PHRASES.any { it in msg }
    }

    fun isTransientAiFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) return true
        if (e is ServerException) {
            return isTransientServerMessage(e.message.orEmpty())
        }
        return false
    }

    fun extractHttpStatusCodeFromMessage(message: String): Int = when {
        message.contains("429") -> 429
        message.contains("403") -> 403
        message.contains("401") -> 401
        message.contains("400") -> 400
        message.contains("503") -> 503
        message.contains("504") -> 504
        message.contains("500") -> 500
        else -> 0
    }

    fun extractHttpStatusCode(e: Exception): Int {
        if (e is QuotaExceededException) return 429
        if (e is RequestTimeoutException) return 504
        return extractHttpStatusCodeFromMessage(e.message.orEmpty())
    }

    fun computeBackoffDelayMs(attempt: Int, errorMessage: String?): Long {
        val retryAfterSec = errorMessage?.let { RETRY_AFTER_REGEX.find(it)?.groupValues?.getOrNull(1)?.toLongOrNull() }
        if (retryAfterSec != null && retryAfterSec in 1L..20L) {
            return retryAfterSec * 1000L
        }
        val base = min(8_000L, 600L * (1L shl attempt))
        val jitter = Random.nextLong(100L, 450L)
        return base + jitter
    }

    private suspend fun <T> runWithFailover(
        operationType: String,
        promptChars: Int,
        primary: GenerativeModel,
        fallback: GenerativeModel,
        block: suspend (GenerativeModel) -> Pair<T, Int>
    ): T {
        val started = System.currentTimeMillis()
        var lastError: Exception? = null

        for (attempt in 0..MAX_TRANSIENT_RETRIES) {
            try {
                val (result, respChars) = withTimeout(PRIMARY_TIMEOUT_MS) { block(primary) }
                logUsage(
                    modelName = PRIMARY_MODEL,
                    op = operationType,
                    statusCode = 200,
                    usedFallback = false,
                    latencyMs = System.currentTimeMillis() - started,
                    promptChars = promptChars,
                    responseChars = respChars
                )
                return result
            } catch (e: TimeoutCancellationException) {
                currentCoroutineContext().ensureActive()
                lastError = e
                Log.w(TAG, "Primary model timed out on $operationType", e)
                break
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val status = extractHttpStatusCode(e)
                logUsage(
                    modelName = PRIMARY_MODEL,
                    op = operationType,
                    statusCode = status,
                    usedFallback = false,
                    latencyMs = System.currentTimeMillis() - started,
                    promptChars = promptChars,
                    responseChars = 0,
                    errorMessage = e.localizedMessage
                )
                if (!isTransientAiFailure(e)) {
                    throw e
                }
                lastError = e
                if (attempt < MAX_TRANSIENT_RETRIES) {
                    delay(computeBackoffDelayMs(attempt, e.message))
                }
            }
        }

        // Failover to gemini-3.5-flash-lite only for transient availability issues / timeout
        val fbStart = System.currentTimeMillis()
        return try {
            val (result, respChars) = withTimeout(FALLBACK_TIMEOUT_MS) { block(fallback) }
            logUsage(
                modelName = FALLBACK_MODEL,
                op = operationType,
                statusCode = 200,
                usedFallback = true,
                latencyMs = System.currentTimeMillis() - fbStart,
                promptChars = promptChars,
                responseChars = respChars
            )
            result
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logUsage(
                modelName = FALLBACK_MODEL,
                op = operationType,
                statusCode = extractHttpStatusCode(e),
                usedFallback = true,
                latencyMs = System.currentTimeMillis() - fbStart,
                promptChars = promptChars,
                responseChars = 0,
                errorMessage = e.localizedMessage
            )
            throw lastError?.takeIf { !isTransientAiFailure(e) } ?: e
        }
    }

    private suspend fun logUsage(
        modelName: String,
        op: String,
        statusCode: Int,
        usedFallback: Boolean,
        latencyMs: Long,
        promptChars: Int,
        responseChars: Int,
        errorMessage: String? = null
    ) {
        try {
            apiUsageDao.insertUsage(
                ApiUsageRecordEntity(
                    modelName = modelName,
                    operationType = op,
                    statusCode = statusCode,
                    usedFallbackModel = usedFallback,
                    latencyMs = latencyMs,
                    promptChars = promptChars,
                    responseChars = responseChars,
                    errorMessage = errorMessage?.take(240)
                )
            )
        } catch (e: Exception) {
            Log.w(TAG, "Failed to persist API usage record", e)
        }
    }

    suspend fun streamChatReply(
        userMessage: String,
        userName: String,
        preferredLanguage: String,
        historyPairs: List<Pair<String, String>>,
        approvedMemories: List<String>,
        onChunk: (String) -> Unit,
        onSentenceReady: ((String, String) -> Unit)? = null,
        attachedBitmap: Bitmap? = null,
        speedMode: String = "balanced",
        preferredModel: String = PRIMARY_MODEL,
        communicationStyle: String = "balanced",
        humorLevel: Float = 0.35f,
        emotionIntensity: Float = 0.65f,
        responseLength: String = "balanced",
        onTimingUpdate: ((firstTokenMs: Long?, totalMs: Long) -> Unit)? = null
    ): String {
        return streamMultimodalChatReply(
            userMessage = userMessage,
            userName = userName,
            preferredLanguage = preferredLanguage,
            historyPairs = historyPairs,
            approvedMemories = approvedMemories,
            onChunk = onChunk,
            onSentenceReady = onSentenceReady,
            attachedBitmaps = listOfNotNull(attachedBitmap),
            documentContextBlocks = emptyList(),
            inlineBinaryParts = emptyList(),
            speedMode = speedMode,
            preferredModel = preferredModel,
            communicationStyle = communicationStyle,
            humorLevel = humorLevel,
            emotionIntensity = emotionIntensity,
            responseLength = responseLength,
            onTimingUpdate = onTimingUpdate
        )
    }

    suspend fun streamMultimodalChatReply(
        userMessage: String,
        userName: String,
        preferredLanguage: String,
        historyPairs: List<Pair<String, String>>,
        approvedMemories: List<String>,
        onChunk: (String) -> Unit,
        onSentenceReady: ((String, String) -> Unit)? = null,
        attachedBitmaps: List<Bitmap> = emptyList(),
        documentContextBlocks: List<String> = emptyList(),
        inlineBinaryParts: List<Pair<ByteArray, String>> = emptyList(),
        speedMode: String = "balanced",
        preferredModel: String = PRIMARY_MODEL,
        communicationStyle: String = "balanced",
        humorLevel: Float = 0.35f,
        emotionIntensity: Float = 0.65f,
        responseLength: String = "balanced",
        onTimingUpdate: ((firstTokenMs: Long?, totalMs: Long) -> Unit)? = null
    ): String {
        val detected = LanguageHelper.detectLanguage(userMessage)
        val langInstruction = LanguageHelper.buildLanguageInstruction(preferredLanguage, detected)
        val toneResult = ConversationToneAnalyzer.analyze(userMessage)

        val memoryBlock = if (approvedMemories.isNotEmpty()) {
            "\nRelevant user-approved personal context memories:\n" + approvedMemories.take(16).joinToString("\n") { "- $it" }
        } else ""

        val systemText = nyvoraPersonaInstruction(
            userName = userName,
            languageNote = langInstruction,
            toneGuidance = toneResult.styleGuidance,
            communicationStyle = communicationStyle,
            humorLevel = humorLevel,
            emotionIntensity = emotionIntensity,
            responseLength = responseLength
        ).parts.joinToString("") + memoryBlock

        val (primaryName, fallbackName) = resolvePrimaryAndFallbackModels(preferredModel)
        val chatPrimary = getOrCreateChatModel(primaryName, resolveThinkingLevel(speedMode, isFallback = false), systemText)
        val chatFallback = getOrCreateChatModel(fallbackName, resolveThinkingLevel(speedMode, isFallback = true), systemText)

        val trimmedHistory = if (historyPairs.size > 16) {
            val olderSummary = historyPairs.dropLast(10).joinToString(" | ") { "${it.first}: ${it.second.take(80)}" }
            listOf(
                content("user") { text("Earlier conversation summary: $olderSummary") },
                content("model") { text("Understood, I have that context.") }
            ) + historyPairs.takeLast(10).map { (role, text) ->
                content(if (role == "user") "user" else "model") { text(text) }
            }
        } else {
            historyPairs.map { (role, text) ->
                content(if (role == "user") "user" else "model") { text(text) }
            }
        }

        val validBitmaps = attachedBitmaps.filter { !it.isRecycled }
        val combinedPromptText = buildString {
            if (documentContextBlocks.isNotEmpty()) {
                appendLine("ATTACHED DOCUMENTS / MEDIA METADATA:")
                documentContextBlocks.forEach { appendLine(it) }
                appendLine()
            }
            if (userMessage.isNotBlank()) {
                append(userMessage)
            } else {
                append(
                    when {
                        inlineBinaryParts.any { it.second.startsWith("audio/") } ->
                            "Listen carefully to this attached audio / voice note, transcribe or summarize the key points, and respond helpfully in the same language."
                        validBitmaps.isNotEmpty() ->
                            "Inspect the attached image(s)/keyframes carefully: describe what is visible, read any error messages or UI text, and explain what action or fix is recommended."
                        documentContextBlocks.isNotEmpty() || inlineBinaryParts.isNotEmpty() ->
                            "Review the attached file(s) and summarize or answer based strictly on their contents."
                        else -> "Hello"
                    }
                )
            }
        }

        val outgoingContent = content("user") {
            validBitmaps.take(8).forEach { bmp ->
                image(bmp)
            }
            inlineBinaryParts.forEach { (bytes, mimeType) ->
                if (bytes.isNotEmpty()) {
                    inlineData(bytes, mimeType)
                }
            }
            text(combinedPromptText)
        }

        val requestStartedMs = System.currentTimeMillis()
        var firstTokenLatency: Long? = null
        val opLabel = when {
            inlineBinaryParts.any { it.second.startsWith("audio/") } -> "audio_multimodal_chat"
            validBitmaps.isNotEmpty() || inlineBinaryParts.isNotEmpty() || documentContextBlocks.isNotEmpty() -> "multimodal_chat"
            else -> "chat"
        }

        return runWithFailover(
            operationType = opLabel,
            promptChars = combinedPromptText.length + validBitmaps.size * 300 + inlineBinaryParts.sumOf { it.first.size / 256 },
            primary = chatPrimary,
            fallback = chatFallback
        ) { model ->
            val chat = model.startChat(history = trimmedHistory)
            val buffer = StringBuilder()
            val pendingSpeech = StringBuilder()
            chat.sendMessageStream(outgoingContent).collect { chunk ->
                val delta = chunk.text
                if (!delta.isNullOrEmpty()) {
                    if (firstTokenLatency == null) {
                        firstTokenLatency = (System.currentTimeMillis() - requestStartedMs).coerceAtLeast(1L)
                        onTimingUpdate?.invoke(firstTokenLatency, firstTokenLatency!!)
                    }
                    buffer.append(delta)
                    onChunk(buffer.toString())
                    if (onSentenceReady != null) {
                        pendingSpeech.append(delta)
                        val cur = pendingSpeech.toString()
                        val boundaryIdx = cur.indexOfAny(charArrayOf('.', '!', '?', '۔', '\n'))
                        if (boundaryIdx >= 8 || cur.length >= 90) {
                            val cutAt = if (boundaryIdx >= 8) boundaryIdx + 1 else cur.lastIndexOf(' ').takeIf { it > 25 } ?: cur.length
                            val segment = cur.substring(0, cutAt).trim()
                            if (segment.isNotEmpty()) {
                                onSentenceReady(segment, detected.code)
                                pendingSpeech.delete(0, cutAt)
                            }
                        }
                    }
                }
            }
            val leftover = pendingSpeech.toString().trim()
            if (leftover.isNotEmpty() && onSentenceReady != null) {
                onSentenceReady(leftover, detected.code)
            }
            val finalStr = buffer.toString()
            val totalMs = (System.currentTimeMillis() - requestStartedMs).coerceAtLeast(1L)
            onTimingUpdate?.invoke(firstTokenLatency ?: totalMs, totalMs)
            finalStr to finalStr.length
        }
    }

    suspend fun analyzeScreenVisual(
        question: String,
        userName: String,
        preferredLanguage: String,
        screenSnapshot: ScreenObservationSnapshot,
        screenBitmap: Bitmap?,
        speedMode: String = "balanced",
        preferredModel: String = PRIMARY_MODEL
    ): String {
        val detected = LanguageHelper.detectLanguage(question)
        val langNote = LanguageHelper.buildLanguageInstruction(preferredLanguage, detected)
        val systemText = nyvoraPersonaInstruction(
            userName = userName,
            languageNote = langNote,
            toneGuidance = "Analyze ONLY what is visible in the active Accessibility node tree and/or MediaProjection screen frame. Identify visible controls, buttons, errors, and exact next actions clearly."
        ).parts.joinToString("")

        val (primaryName, fallbackName) = resolvePrimaryAndFallbackModels(preferredModel)
        val primary = getOrCreateChatModel(primaryName, resolveThinkingLevel(speedMode, false), systemText)
        val fallback = getOrCreateChatModel(fallbackName, ThinkingLevel.MINIMAL, systemText)

        val prompt = buildString {
            appendLine("USER SCREEN QUESTION: $question")
            appendLine()
            appendLine("LIVE ACCESSIBILITY SCREEN CONTEXT:")
            appendLine(screenSnapshot.toCompactPromptSummary(maxNodes = 40))
        }
        val req = content("user") {
            if (screenBitmap != null && !screenBitmap.isRecycled && !screenSnapshot.isSensitivePaused) {
                image(screenBitmap)
            }
            text(prompt)
        }
        return runWithFailover(
            operationType = "vision",
            promptChars = prompt.length,
            primary = primary,
            fallback = fallback
        ) { model ->
            val sb = StringBuilder()
            model.generateContentStream(req).collect { chunk ->
                sb.append(chunk.text.orEmpty())
            }
            val txt = sb.toString()
            txt to txt.length
        }
    }

    suspend fun planNextAgentAction(
        userGoalPrompt: String,
        userName: String,
        preferredLanguage: String,
        screenSnapshot: ScreenObservationSnapshot,
        screenBitmap: Bitmap?,
        installedApps: List<InstalledAppCapability>,
        completedSteps: List<AgentStepRecord>,
        approvedMemories: List<String>,
        speedMode: String = "balanced",
        preferredModel: String = PRIMARY_MODEL
    ): PlannerDecision {
        val detected = LanguageHelper.detectLanguage(userGoalPrompt)
        val langNote = LanguageHelper.buildLanguageInstruction(preferredLanguage, detected)
        val toneResult = ConversationToneAnalyzer.analyze(userGoalPrompt)

        val appsSummary = installedApps.take(55).joinToString("\n") { app ->
            val adapters = if (app.discoveredAdapters.isNotEmpty()) " adapters=[${app.discoveredAdapters.joinToString(",")}]" else ""
            val schemes = if (app.supportedSchemes.isNotEmpty()) " schemes=${app.supportedSchemes.joinToString("/")}" else ""
            "- ${app.appName} (${app.packageName}) [${app.capabilities.joinToString(",")}]$adapters$schemes"
        }
        val historySummary = if (completedSteps.isEmpty()) {
            "None yet."
        } else {
            completedSteps.joinToString("\n") { step ->
                "Step ${step.stepIndex}: ${step.toolName} (${step.actionLabel}) -> verified=${step.verified} (${step.detail})"
            }
        }
        val memoryBlock = if (approvedMemories.isEmpty()) "" else "\nUser memories:\n" + approvedMemories.take(12).joinToString("\n") { "- $it" }

        val systemInstruction = """
            You are ARMAN JARVIS (NYVORA)'s universal autonomous Android agent planner on $userName's phone.
            $langNote
            Tone: ${toneResult.styleGuidance}
            CRITICAL RULES:
            1. Universal intent understanding: Understand Urdu, Pakistani Urdu, Roman Urdu, English, and mixed sentences natively. Support follow-ups, corrections, and multi-step requests without requiring fixed command phrasing.
            2. Dynamic app discovery: Never assume only a fixed list of apps is supported. Choose from ANY discovered app in RELEVANT INSTALLED APPS using its adapters/schemes/capabilities and Accessibility UI interaction.
            3. App management honesty: Strictly distinguish Open (app_management/open_app), Back (navigate_back), Home (navigate_home), Recents (open_recents), Uninstall (app_management operation="uninstall" — launches system confirmation dialog), and Force Stop (app_management operation="force_stop" — restricted on Android 14/15 non-rooted devices, opens App Info instead).
            4. Media honesty: Use media_control for play/pause/resume/stop/next/previous/seek/status/volume/search_and_open. Opening search results is NOT proof that media is playing! Only report playback as verified when AudioManager/MediaSession/UI state confirms it.
            5. Communication safety: Preserve exact user message text. Never guess an ambiguous recipient. Prefer prepare_communication (sms/email/share) or send_message_workflow and ALWAYS require user confirmation before sending (press_send_button).
            6. File & scoped-storage honesty: Use file_operation (search, list_mediastore, create_folder, create_file, rename, copy, move, verify, share, open, prepare_upload, download). Respect Android scoped storage; never claim access to Android/data or Android/obb.
            7. Browser safety: Use browser_action (open_url/search) for web navigation. Respect logins, CAPTCHAs, 2FA, and payment screens — hand off to the user rather than trying to bypass them.
            8. Screen Visual Q&A: Call analyze_screen(question="<user question>") whenever asked about visible screen contents or errors.
            9. Verification & loop prevention: Never repeat a failing action blindly. If Accessibility & MediaProjection are off, report honestly what was launched/completed and what requires permission. If screenSnapshot says SCREEN_OBSERVATION_PAUSED, stop and explain privacy pause.
            $memoryBlock
        """.trimIndent()

        val promptText = buildString {
            appendLine("USER REQUEST: $userGoalPrompt")
            appendLine()
            appendLine("COMPLETED STEPS SO FAR:")
            appendLine(historySummary)
            appendLine()
            appendLine("CURRENT SCREEN OBSERVATION:")
            appendLine(screenSnapshot.toCompactPromptSummary(maxNodes = 28))
            appendLine()
            appendLine("RELEVANT INSTALLED APPS:")
            appendLine(appsSummary)
        }

        val (primaryName, fallbackName) = resolvePrimaryAndFallbackModels(preferredModel)
        val primary = getOrCreatePlannerModel(primaryName, resolveThinkingLevel(speedMode, isFallback = false), systemInstruction)
        val fallback = getOrCreatePlannerModel(fallbackName, resolveThinkingLevel(speedMode, isFallback = true), systemInstruction)

        val requestContent = content {
            if (screenBitmap != null && !screenSnapshot.isSensitivePaused) {
                image(screenBitmap)
            }
            text(promptText)
        }

        val jsonText = runWithFailover(
            operationType = if (screenBitmap != null) "vision_planner" else "planner",
            promptChars = promptText.length,
            primary = primary,
            fallback = fallback
        ) { model ->
            val sb = StringBuilder()
            model.generateContentStream(requestContent).collect { chunk ->
                sb.append(chunk.text.orEmpty())
            }
            val result = sb.toString()
            result to result.length
        }

        return parsePlannerDecision(jsonText, detected)
    }

    fun parsePlannerDecision(jsonText: String, detectedLanguage: DetectedLanguage): PlannerDecision {
        val obj = JSONObject(jsonText)
        val goalSummary = obj.optString("goalSummary", "Execute user request")
        val phaseNote = obj.optString("phaseNote", "")
        val extractedQuery = obj.optString("extractedSearchQuery").takeIf { it.isNotBlank() && it != "null" }
        val targetAppQuery = obj.optString("targetAppQuery").takeIf { it.isNotBlank() && it != "null" }
        val expectedOutcome = obj.optString("expectedOutcome", "Action executed")
        val spokenResponse = obj.optString("spokenResponse", "")
            .ifBlank {
                when (detectedLanguage) {
                    DetectedLanguage.ROMAN_URDU, DetectedLanguage.URDU -> "Ji, main is par kaam kar rahi hoon."
                    else -> "Working on that for you."
                }
            }

        val toolName = obj.optString("toolName", "ask_user")
        val toolCall: AgentToolCall = when (toolName) {
            "open_app" -> AgentToolCall.OpenApp(
                appNameQuery = obj.optString("appNameQuery").ifBlank { targetAppQuery.orEmpty() },
                packageName = obj.optString("packageName").takeIf { it.isNotBlank() && it != "null" }
            )
            "open_app_search" -> AgentToolCall.OpenAppSearch(
                appNameQuery = obj.optString("appNameQuery").ifBlank { targetAppQuery ?: "YouTube" },
                searchQuery = obj.optString("searchQuery").ifBlank { extractedQuery.orEmpty() }
            )
            "tap_node" -> AgentToolCall.TapNode(
                nodeId = obj.optString("nodeId").takeIf { it.isNotBlank() && it != "null" },
                textMatch = obj.optString("textMatch").takeIf { it.isNotBlank() && it != "null" },
                contentDescMatch = obj.optString("contentDescMatch").takeIf { it.isNotBlank() && it != "null" },
                index = obj.optInt("nodeIndex", 0)
            )
            "tap_coordinates" -> AgentToolCall.TapCoordinates(
                xRatio = obj.optDouble("xRatio", 0.5).toFloat().coerceIn(0f, 1f),
                yRatio = obj.optDouble("yRatio", 0.5).toFloat().coerceIn(0f, 1f),
                description = phaseNote.ifBlank { "Tap visual target" }
            )
            "long_press_node" -> AgentToolCall.LongPressNode(
                nodeId = obj.optString("nodeId").takeIf { it.isNotBlank() && it != "null" },
                textMatch = obj.optString("textMatch").takeIf { it.isNotBlank() && it != "null" }
            )
            "input_text" -> AgentToolCall.InputText(
                text = obj.optString("inputText").ifBlank { extractedQuery.orEmpty() },
                targetHint = obj.optString("targetHint").takeIf { it.isNotBlank() && it != "null" },
                submit = obj.optBoolean("submitAfterInput", true)
            )
            "scroll" -> {
                val dir = when (obj.optString("scrollDirection", "DOWN").uppercase()) {
                    "UP" -> ScrollDirection.UP
                    "LEFT" -> ScrollDirection.LEFT
                    "RIGHT" -> ScrollDirection.RIGHT
                    else -> ScrollDirection.DOWN
                }
                AgentToolCall.Scroll(dir)
            }
            "navigate_back" -> AgentToolCall.NavigateBack
            "navigate_home" -> AgentToolCall.NavigateHome
            "open_notifications" -> AgentToolCall.OpenNotifications
            "open_recents" -> AgentToolCall.OpenRecents
            "wait" -> AgentToolCall.WaitMs(obj.optLong("waitMs", 1200L).coerceIn(300L, 4000L))
            "device_control" -> AgentToolCall.DeviceControl(
                action = obj.optString("deviceAction", "open_settings"),
                argument = obj.optString("deviceArgument").takeIf { it.isNotBlank() && it != "null" }
            )
            "send_message_workflow" -> AgentToolCall.SendMessageWorkflow(
                appQuery = obj.optString("appNameQuery", "WhatsApp"),
                recipient = obj.optString("recipient", ""),
                messageText = obj.optString("messageText").ifBlank { obj.optString("message", "") }
            )
            "play_video_result" -> AgentToolCall.PlayVideoResult(
                queryHint = obj.optString("searchQuery")
                    .ifBlank { obj.optString("query") }
                    .ifBlank { extractedQuery.orEmpty() }
            )
            "press_send_button" -> AgentToolCall.PressSendButton(
                recipient = obj.optString("recipient", ""),
                messageText = obj.optString("messageText").ifBlank { obj.optString("message", "") }
            )
            "analyze_screen" -> AgentToolCall.AnalyzeScreen(
                question = obj.optString("question")
                    .ifBlank { obj.optString("searchQuery") }
                    .ifBlank { goalSummary }
            )
            "web_research" -> AgentToolCall.WebResearch(
                query = obj.optString("searchQuery").ifBlank { extractedQuery.orEmpty() },
                openUrl = obj.optString("openUrl").takeIf { it.isNotBlank() && it != "null" }
            )
            "open_play_store_listing" -> AgentToolCall.OpenPlayStoreListing(
                appQuery = obj.optString("appNameQuery")
                    .ifBlank { targetAppQuery ?: obj.optString("searchQuery") }
                    .ifBlank { goalSummary },
                knownPackageId = obj.optString("packageName").takeIf { it.isNotBlank() && it != "null" }
            )
            "media_control" -> AgentToolCall.MediaControl(
                action = obj.optString("mediaAction", "status"),
                query = obj.optString("searchQuery").takeIf { it.isNotBlank() && it != "null" } ?: extractedQuery,
                targetApp = obj.optString("appNameQuery").takeIf { it.isNotBlank() && it != "null" } ?: targetAppQuery,
                value = if (obj.has("mediaValue") && !obj.isNull("mediaValue")) obj.optInt("mediaValue") else null
            )
            "file_operation" -> AgentToolCall.FileOperation(
                operation = obj.optString("fileOperation", "search"),
                pathOrUri = obj.optString("pathOrUri").takeIf { it.isNotBlank() && it != "null" },
                targetName = obj.optString("targetName").takeIf { it.isNotBlank() && it != "null" },
                destinationUri = obj.optString("destinationUri").takeIf { it.isNotBlank() && it != "null" },
                mimeType = obj.optString("mimeType").takeIf { it.isNotBlank() && it != "null" },
                query = obj.optString("searchQuery").takeIf { it.isNotBlank() && it != "null" } ?: extractedQuery
            )
            "browser_action" -> AgentToolCall.BrowserAction(
                action = obj.optString("browserAction", "search"),
                url = obj.optString("openUrl").takeIf { it.isNotBlank() && it != "null" },
                query = obj.optString("searchQuery").takeIf { it.isNotBlank() && it != "null" } ?: extractedQuery,
                targetApp = obj.optString("appNameQuery").takeIf { it.isNotBlank() && it != "null" } ?: targetAppQuery
            )
            "app_management" -> AgentToolCall.AppManagement(
                operation = obj.optString("appManagementOp", "open"),
                appQuery = obj.optString("appNameQuery").ifBlank { targetAppQuery ?: goalSummary },
                packageName = obj.optString("packageName").takeIf { it.isNotBlank() && it != "null" }
            )
            "prepare_communication" -> AgentToolCall.PrepareCommunication(
                channel = obj.optString("commChannel", "share"),
                recipient = obj.optString("recipient", ""),
                messageText = obj.optString("messageText").ifBlank { obj.optString("message", "") },
                subject = obj.optString("subject").takeIf { it.isNotBlank() && it != "null" },
                appQuery = obj.optString("appNameQuery").takeIf { it.isNotBlank() && it != "null" } ?: targetAppQuery
            )
            "complete_task" -> AgentToolCall.CompleteTask(
                finalMessage = obj.optString("finalMessage").ifBlank { spokenResponse },
                verified = obj.optBoolean("verified", false)
            )
            else -> AgentToolCall.AskUser(
                question = obj.optString("question").ifBlank { spokenResponse },
                isConfirmation = obj.optBoolean("isConfirmation", false),
                pendingSummary = obj.optString("pendingSummary").takeIf { it.isNotBlank() && it != "null" }
            )
        }

        return PlannerDecision(
            goalSummary = goalSummary,
            phaseNote = phaseNote,
            extractedSearchQuery = extractedQuery,
            targetAppQuery = targetAppQuery,
            toolCall = toolCall,
            expectedOutcome = expectedOutcome,
            spokenResponse = spokenResponse
        )
    }

    suspend fun summarizeResearch(query: String, rawSnippets: String, language: DetectedLanguage): String {
        val cacheKey = "res:${query.lowercase().trim()}"
        shortCache[cacheKey]?.let { (ts, cached) ->
            if (System.currentTimeMillis() - ts < 180_000L) return cached
        }
        val canProceed = inflightMutex.withLock {
            if (cacheKey in inflightKeys) false else {
                inflightKeys.add(cacheKey)
                true
            }
        }
        if (!canProceed) return "A research request for \"$query\" is already running."

        return try {
            val langNote = LanguageHelper.buildLanguageInstruction("auto", language)
            val prompt = """
                $langNote
                Summarize the following live search results for: "$query".
                Distinguish clearly between verified current facts/dates from the sources and anything uncertain. Include source titles and URLs.
                Results:
                $rawSnippets
            """.trimIndent()
            val summary = runWithFailover(
                operationType = "research",
                promptChars = prompt.length,
                primary = primaryChatModel,
                fallback = fallbackChatModel
            ) { model ->
                val sb = StringBuilder()
                model.generateContentStream(prompt).collect { chunk ->
                    sb.append(chunk.text.orEmpty())
                }
                val txt = sb.toString()
                txt to txt.length
            }
            shortCache[cacheKey] = System.currentTimeMillis() to summary
            summary
        } finally {
            inflightMutex.withLock { inflightKeys.remove(cacheKey) }
        }
    }

    suspend fun analyzeVideoTutorialToPlan(
        ingestion: VideoIngestionResult,
        userGoal: String,
        preFilteredAds: List<String>,
        cleanedTranscript: String,
        compatibility: DeviceCompatibilityReport,
        speedMode: String = "balanced",
        preferredModel: String = PRIMARY_MODEL
    ): TutorialAnalysisResult {
        val systemText = """
            You are ARMAN JARVIS (NYVORA)'s Video Tutorial Understanding & Android Device Configuration Architect.
            Your job:
            1. Carefully analyze ONLY the provided tutorial captions/transcript, description notes, and attached video keyframes/screenshots. NEVER invent steps not supported by the source.
            2. Extract configuration instructions in their EXACT sequential order.
            3. Filter out sponsors, ads, channel promos, like/subscribe reminders, and unrelated chatter; summarize skipped promos in filteredOutAdNotes.
            4. Compare the tutorial's assumed phone/OS against the user's ACTUAL Android device:
               - Manufacturer: ${compatibility.manufacturer}
               - Model: ${compatibility.model}
               - OS / UI: ${compatibility.osUiFlavor} (API ${compatibility.sdkInt})
               - Xiaomi/HyperOS: ${compatibility.isXiaomiHyperOs}
               - Developer Options currently enabled: ${compatibility.developerOptionsEnabled}
               - Accessibility Service connected: ${compatibility.accessibilityConnected}
               Explain any UI menu naming differences (e.g., Xiaomi HyperOS 'OS version' vs Pixel 'Build number', 'Additional settings -> Developer options').
            5. Map each actionable step to the closest safe suggestedActionKey (or 'none' for manual/in-app/shell steps), extract exact menu paths, button/toggle labels, and any mentioned shell/adb commands accurately so the security validator can inspect them.
        """.trimIndent()

        val promptText = buildString {
            appendLine("USER GOAL: ${userGoal.ifBlank { "Understand and configure the settings demonstrated in this tutorial." }}")
            appendLine("SOURCE TYPE: ${ingestion.sourceType.label} (${ingestion.platformName})")
            appendLine("TUTORIAL TITLE: ${ingestion.title}")
            if (ingestion.durationLabel.isNotBlank()) {
                appendLine("DURATION: ${ingestion.durationLabel}")
            }
            if (preFilteredAds.isNotEmpty()) {
                appendLine("PRE-FILTERED AD/NOISE LINES:")
                preFilteredAds.take(10).forEach { appendLine("- $it") }
            }
            appendLine()
            appendLine("CLEANED TRANSCRIPT / GUIDE CONTENT:")
            appendLine(cleanedTranscript.ifBlank { "(No text transcript — rely strictly on attached keyframes/screenshots.)" })
        }

        val (primaryName, fallbackName) = resolvePrimaryAndFallbackModels(preferredModel)
        val primary = getOrCreateTutorialModel(primaryName, resolveThinkingLevel(speedMode, isFallback = false), systemText)
        val fallback = getOrCreateTutorialModel(fallbackName, resolveThinkingLevel(speedMode, isFallback = true), systemText)

        val requestContent = content("user") {
            ingestion.frames.take(6).forEach { bmp ->
                if (!bmp.isRecycled) {
                    image(bmp)
                }
            }
            text(promptText)
        }

        val rawJson = runWithFailover(
            operationType = "video_tutorial",
            promptChars = promptText.length + ingestion.frames.size * 500,
            primary = primary,
            fallback = fallback
        ) { model ->
            val sb = StringBuilder()
            model.generateContentStream(requestContent).collect { chunk ->
                sb.append(chunk.text.orEmpty())
            }
            val result = sb.toString()
            result to result.length
        }

        return parseTutorialAnalysisJson(
            jsonText = rawJson,
            fallbackTitle = ingestion.title,
            fallbackGoal = userGoal,
            preFilteredAds = preFilteredAds
        )
    }

    fun parseTutorialAnalysisJson(
        jsonText: String,
        fallbackTitle: String,
        fallbackGoal: String,
        preFilteredAds: List<String> = emptyList()
    ): TutorialAnalysisResult {
        val obj = JSONObject(jsonText)
        val tutorialTitle = obj.optString("tutorialTitle").ifBlank { fallbackTitle }
        val goalSummary = obj.optString("goalSummary").ifBlank { fallbackGoal.ifBlank { tutorialTitle } }
        val targetDevice = obj.optString("tutorialTargetDevice", "Generic Android")
        val adaptation = obj.optString("deviceAdaptationSummary", "")
        val confidence = obj.optString("extractionConfidenceNote", "")

        val filteredAds = mutableListOf<String>()
        filteredAds += preFilteredAds
        val adsArr = obj.optJSONArray("filteredOutAdNotes")
        if (adsArr != null) {
            for (i in 0 until adsArr.length()) {
                val note = adsArr.optString(i).trim()
                if (note.isNotBlank() && note !in filteredAds) {
                    filteredAds += note
                }
            }
        }

        val steps = mutableListOf<TutorialExtractedStep>()
        val stepsArr = obj.optJSONArray("steps")
        if (stepsArr != null) {
            for (i in 0 until stepsArr.length()) {
                val s = stepsArr.optJSONObject(i) ?: continue
                val detail = s.optString("instructionDetail").trim()
                val title = s.optString("title").trim().ifBlank { "Step ${i + 1}" }
                if (detail.isNotBlank() || title.isNotBlank()) {
                    steps += TutorialExtractedStep(
                        stepOrder = s.optInt("stepOrder", i + 1),
                        title = title,
                        timestampHint = s.optString("timestampHint").takeIf { it.isNotBlank() && it != "null" }.orEmpty(),
                        instructionDetail = detail.ifBlank { title },
                        uiMenuPath = s.optString("uiMenuPath").takeIf { it.isNotBlank() && it != "null" }.orEmpty(),
                        targetControlText = s.optString("targetControlText").takeIf { it.isNotBlank() && it != "null" }.orEmpty(),
                        mentionedShellCommand = s.optString("mentionedShellCommand").takeIf { it.isNotBlank() && it != "null" }.orEmpty(),
                        suggestedActionKey = s.optString("suggestedActionKey", "none").takeIf { it != "none" && it != "null" }.orEmpty()
                    )
                }
            }
        }

        return TutorialAnalysisResult(
            tutorialTitle = tutorialTitle,
            goalSummary = goalSummary,
            tutorialTargetDevice = targetDevice,
            deviceAdaptationSummary = adaptation,
            filteredOutAdNotes = filteredAds,
            extractedSteps = steps,
            extractionConfidenceNote = confidence
        )
    }
}
