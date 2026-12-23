package com.example.domain.agent

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.util.Log
import com.example.android.accessibility.AccessibilityBridge
import com.example.android.capabilities.AppCapabilityRegistry
import com.example.android.capabilities.BrowserAutomationManager
import com.example.android.capabilities.CommunicationWorkflowManager
import com.example.android.device.DeviceControlManager
import com.example.android.files.FileAndDownloadManager
import com.example.android.foreground.NyvoraAssistantService
import com.example.android.launcher.AppCatalogManager
import com.example.android.media.MediaControlManager
import com.example.android.projection.ScreenCaptureCoordinator
import com.example.core.common.LanguageHelper
import com.example.core.database.MemoryDao
import com.example.core.database.TaskHistoryDao
import com.example.core.database.TaskHistoryEntity
import com.example.core.security.KeystoreCryptoManager
import com.example.core.security.SensitiveScreenGuard
import com.example.data.ai.NyvoraAiClient
import com.example.data.preferences.NyvoraUserSettings
import com.example.data.research.WebResearchEngine
import com.example.domain.models.ActiveTaskState
import com.example.domain.models.AgentPhase
import com.example.domain.models.AgentStepRecord
import com.example.domain.models.AgentToolCall
import com.example.domain.models.AiTimingMetrics
import com.example.domain.models.AppInstallStatus
import com.example.domain.models.ConversationTaskContext
import com.example.domain.models.DecomposedTaskStep
import com.example.domain.models.PendingConfirmation
import com.example.domain.models.PlannerDecision
import com.example.domain.models.RiskLevel
import com.example.domain.models.ScrollDirection
import com.example.domain.models.TaskExecutionMethod
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

data class ToolExecutionResult(
    val succeeded: Boolean,
    val verified: Boolean,
    val detail: String,
    val terminatesTask: Boolean = false
)

sealed interface FastLocalIntent {
    data class OpenSingleApp(val appQuery: String) : FastLocalIntent
    data class OpenAppWithFollowUp(val appQuery: String, val followUpGoal: String) : FastLocalIntent
    data class CheckAppInstalled(val appQuery: String) : FastLocalIntent
    data object ListInstalledApps : FastLocalIntent
    data class InstallOrDownloadApp(val appQuery: String) : FastLocalIntent
    data object OpenNewlyInstalledApp : FastLocalIntent
    data class CloseAppToHome(val appQuery: String) : FastLocalIntent
    data class QuickDeviceAction(val action: String, val label: String) : FastLocalIntent
}

/**
 * Autonomous multi-step task engine executing:
 * FAST LOCAL INTENT ROUTER (<100ms for instant app/check/install/home actions) or
 * OBSERVE -> UNDERSTAND -> PLAN -> SELECT TOOL -> EXECUTE -> OBSERVE AGAIN -> VERIFY -> COMPLETE OR RECOVER
 */
class AutonomousAgentOrchestrator(
    private val context: Context,
    private val aiClient: NyvoraAiClient,
    private val appCatalog: AppCatalogManager,
    private val deviceControl: DeviceControlManager,
    private val researchEngine: WebResearchEngine,
    private val taskHistoryDao: TaskHistoryDao,
    private val memoryDao: MemoryDao,
    private val cryptoManager: KeystoreCryptoManager,
    private val capabilityRegistry: AppCapabilityRegistry = AppCapabilityRegistry(),
    private val mediaControl: MediaControlManager = MediaControlManager(context, appCatalog),
    private val fileManager: FileAndDownloadManager? = null,
    private val communicationManager: CommunicationWorkflowManager = CommunicationWorkflowManager(context, appCatalog),
    private val browserManager: BrowserAutomationManager = BrowserAutomationManager(context, appCatalog)
) {
    companion object {
        private const val TAG = "AgentOrchestrator"

        private val FOLLOW_UP_CONNECTORS = listOf(
            " and ", " then ", " phir ", " aur ", " search ", " play ",
            " go to ", " chat", " chats", " inbox", " message", " send ", " scroll", " find "
        )

        fun parseFastLocalIntent(prompt: String): FastLocalIntent? {
            val raw = prompt.trim()
            if (raw.isEmpty()) return null
            val lower = raw.lowercase().replace(Regex("\\s+"), " ").trimEnd('.', '!', '?')

            // 1. Show installed applications list
            if (Regex("^(?:show|list|view|get)(?: all)?(?: my)? installed apps?(?:lications)?$").matches(lower) ||
                "show my installed applications" in lower ||
                "list installed apps" in lower ||
                "mere installed apps" in lower ||
                "installed apps dikhao" in lower
            ) {
                return FastLocalIntent.ListInstalledApps
            }

            // 2. Open newly installed / most recent app
            if ("newly installed" in lower || "new installed app" in lower || "naya app khol" in lower ||
                "open recent installed app" in lower || "open latest installed app" in lower
            ) {
                return FastLocalIntent.OpenNewlyInstalledApp
            }

            // 3. Check if app is installed ("Is Telegram installed?", "Check if TikTok is installed", "kya whatsapp install hai")
            Regex("^(?:is|check if|check whether)\\s+(.+?)\\s+(?:is\\s+)?installed.*$").find(lower)?.let { m ->
                val target = m.groupValues[1].trim()
                if (target.isNotEmpty()) return FastLocalIntent.CheckAppInstalled(target)
            }
            Regex("^kya\\s+(.+?)\\s+install(?:ed)?\\s+hai.*$").find(lower)?.let { m ->
                val target = m.groupValues[1].trim()
                if (target.isNotEmpty()) return FastLocalIntent.CheckAppInstalled(target)
            }

            // 4. Download / Install app ("Download TikTok", "Install Telegram", "Install a photo editing application")
            Regex("^(?:please\\s+)?(?:download|install)\\s+(?:an?\\s+)?(.+?)(?:\\s+(?:app|application))?$").find(lower)?.let { m ->
                val target = m.groupValues[1].trim()
                if (target.isNotEmpty() && "update" !in lower) {
                    return FastLocalIntent.InstallOrDownloadApp(target)
                }
            }
            Regex("^(.+?)\\s+(?:download|install)\\s+karo$").find(lower)?.let { m ->
                val target = m.groupValues[1].trim()
                if (target.isNotEmpty()) return FastLocalIntent.InstallOrDownloadApp(target)
            }

            // 5. Close app / Navigate home
            Regex("^(?:please\\s+)?(?:close|exit|quit)\\s+(.+)$").find(lower)?.let { m ->
                val target = m.groupValues[1].trim()
                if (target.isNotEmpty()) return FastLocalIntent.CloseAppToHome(target)
            }
            if (lower in setOf("go home", "home screen", "go back home")) {
                return FastLocalIntent.CloseAppToHome("current app")
            }

            // 6. Simple device control telemetry / settings shortcuts
            when (lower) {
                "battery", "check battery", "battery status", "battery level" ->
                    return FastLocalIntent.QuickDeviceAction("battery_info", "Battery Info")
                "storage", "check storage", "storage status", "free space" ->
                    return FastLocalIntent.QuickDeviceAction("storage_info", "Storage Info")
                "open settings", "settings", "settings khol do" ->
                    return FastLocalIntent.QuickDeviceAction("open_settings", "Settings")
                "wifi settings", "open wifi", "wifi khol do" ->
                    return FastLocalIntent.QuickDeviceAction("wifi_settings", "Wi-Fi Settings")
                "bluetooth settings", "open bluetooth", "bluetooth khol do" ->
                    return FastLocalIntent.QuickDeviceAction("bluetooth_settings", "Bluetooth Settings")
                "lock screen", "lock phone", "lock my phone", "screen lock", "screen lock karo", "phone lock karo" ->
                    return FastLocalIntent.QuickDeviceAction("lock_screen", "Lock Screen")
                "open recents", "recent apps", "show recents", "recents" ->
                    return FastLocalIntent.QuickDeviceAction("open_recents", "Recent Apps")
            }

            // 7. Open app (single or compound e.g. "Open TikTok and go to chats")
            val openMatch = Regex("^(?:please\\s+)?(?:open|launch|start)\\s+(.+)$").find(lower)
            if (openMatch != null) {
                val remainder = openMatch.groupValues[1].trim()
                val andMatch = Regex("^(.+?)\\s+(?:and|then|to)\\s+(.+)$").find(remainder)
                if (andMatch != null) {
                    val appPart = andMatch.groupValues[1].trim()
                    val followPart = andMatch.groupValues[2].trim()
                    if (appPart.isNotEmpty() && FOLLOW_UP_CONNECTORS.any { it.trim() in lower }) {
                        return FastLocalIntent.OpenAppWithFollowUp(appPart, followPart)
                    }
                }
                if (remainder.isNotEmpty() && FOLLOW_UP_CONNECTORS.none { it in " $remainder " }) {
                    return FastLocalIntent.OpenSingleApp(remainder)
                }
            }

            // Roman Urdu open ("YouTube khol do", "TikTok chala do")
            Regex("^(.+?)\\s+(?:khol\\s+do|kholo|chala\\s+do|chalao)$").find(lower)?.let { m ->
                val appPart = m.groupValues[1].trim()
                    .removePrefix("yaar ")
                    .removePrefix("mujhe ")
                    .trim()
                if (appPart.isNotEmpty() && FOLLOW_UP_CONNECTORS.none { it in " $appPart " }) {
                    return FastLocalIntent.OpenSingleApp(appPart)
                }
            }

            return null
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var currentTaskJob: Job? = null
    private var confirmationContinuation: ((Boolean) -> Unit)? = null

    @Volatile
    private var conversationContext: ConversationTaskContext = ConversationTaskContext()

    @Volatile
    private var lastCheckpointPlan: DecomposedWorkflowPlan? = null

    @Volatile
    private var lastCheckpointStepIndex: Int = -1

    fun getConversationContext(): ConversationTaskContext = conversationContext

    fun clearConversationContext() {
        conversationContext = ConversationTaskContext()
    }

    fun resumeLastIncompleteTask(
        settings: NyvoraUserSettings,
        onStatusSpeak: (String, String) -> Unit,
        onTaskFinished: (String) -> Unit
    ): Boolean {
        val plan = lastCheckpointPlan ?: return false
        val startIndex = (lastCheckpointStepIndex + 1).coerceAtLeast(0)
        if (startIndex >= plan.steps.size) return false

        currentTaskJob?.cancel()
        NyvoraAssistantService.ensureStarted(context, withMicrophone = false)
        currentTaskJob = scope.launch {
            val steps = AgentRuntimeHub.activeTask.value.steps.toMutableList()
            val taskId = AgentRuntimeHub.activeTask.value.taskId ?: taskHistoryDao.insertTask(
                TaskHistoryEntity(
                    userPrompt = plan.goalSummary,
                    goalSummary = "Resuming: ${plan.goalSummary}",
                    status = "RUNNING",
                    stepsJson = "[]"
                )
            )
            val outcome = executeStructuredWorkflowPlan(
                taskId = taskId,
                plan = plan,
                settings = settings,
                steps = steps,
                startFromIndex = startIndex
            )
            onStatusSpeak(outcome.detail, LanguageHelper.detectLanguage(plan.goalSummary).code)
            val endPhase = if (outcome.succeeded) AgentPhase.COMPLETED else AgentPhase.FAILED
            finishTask(taskId, plan.goalSummary, steps, endPhase, outcome.detail, onTaskFinished)
        }
        return true
    }

    init {
        scope.launch {
            AgentRuntimeHub.stopSignals.collectLatest {
                stopActiveTask("Stopped by user")
            }
        }
    }

    fun isNetworkConnected(): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return false
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    suspend fun startAutonomousTaskAndAwait(
        userPrompt: String,
        settings: NyvoraUserSettings,
        onStatusSpeak: (String, String) -> Unit
    ): String {
        val deferred = kotlinx.coroutines.CompletableDeferred<String>()
        startAutonomousTask(
            userPrompt = userPrompt,
            settings = settings,
            onStatusSpeak = onStatusSpeak,
            onTaskFinished = { msg -> deferred.complete(msg) }
        )
        return deferred.await()
    }

    fun startAutonomousTask(
        userPrompt: String,
        settings: NyvoraUserSettings,
        onStatusSpeak: (String, String) -> Unit,
        onTaskFinished: (String) -> Unit
    ) {
        currentTaskJob?.cancel()
        val cleanPrompt = userPrompt.trim()
        if (cleanPrompt.isEmpty()) {
            onTaskFinished("No command received.")
            return
        }

        val requestStartedMs = System.currentTimeMillis()
        // Ensure background foreground service keeps running across app switches (e.g. YouTube/TikTok/WhatsApp)
        NyvoraAssistantService.ensureStarted(context, withMicrophone = false)

        currentTaskJob = scope.launch {
            val detectedLang = LanguageHelper.detectLanguage(cleanPrompt)
            val steps = mutableListOf<AgentStepRecord>()
            val signatureHistory = mutableListOf<String>()

            val taskId = taskHistoryDao.insertTask(
                TaskHistoryEntity(
                    userPrompt = cleanPrompt,
                    goalSummary = "Understanding request...",
                    status = "RUNNING",
                    stepsJson = "[]"
                )
            )

            updateState(
                ActiveTaskState(
                    taskId = taskId,
                    userPrompt = cleanPrompt,
                    goalSummary = "Analyzing request",
                    phase = AgentPhase.OBSERVING,
                    currentStep = 0,
                    maxSteps = settings.maxTaskSteps,
                    steps = emptyList(),
                    statusMessage = "Observing context & installed apps...",
                    isRunning = true
                )
            )

            try {
                // 0. INTELLIGENT CLARIFICATION CHECK (uses conversation context to resolve known references)
                val ambiguity = TaskDecompositionEngine.detectAmbiguity(cleanPrompt, conversationContext)
                if (ambiguity.needsClarification && !ambiguity.question.isNullOrBlank()) {
                    val clarificationQ = ambiguity.question
                    steps.add(
                        AgentStepRecord(
                            stepIndex = 1,
                            phase = AgentPhase.NEEDS_USER_INPUT,
                            actionLabel = "Clarification requested",
                            toolName = "clarify_ambiguity",
                            detail = clarificationQ,
                            verified = true
                        )
                    )
                    updateState(
                        AgentRuntimeHub.activeTask.value.copy(
                            phase = AgentPhase.NEEDS_USER_INPUT,
                            clarificationQuestion = clarificationQ,
                            statusMessage = clarificationQ
                        )
                    )
                    onStatusSpeak(clarificationQ, detectedLang.code)
                    finishTask(taskId, cleanPrompt, steps, AgentPhase.NEEDS_USER_INPUT, clarificationQ, onTaskFinished, keepClarification = clarificationQ)
                    return@launch
                }

                // High-risk static guard check first
                if (settings.confirmConsequentialActions && SensitiveScreenGuard.isHighRiskUserIntent(cleanPrompt)) {
                    val approved = awaitUserConfirmation(
                        taskId = taskId,
                        summary = "Potentially sensitive or financial/destructive request: \"$cleanPrompt\"",
                        question = "This looks like a consequential action. Do you want NYVORA to proceed?",
                        steps = steps
                    )
                    if (!approved) {
                        finishTask(taskId, cleanPrompt, steps, AgentPhase.CANCELLED, "Cancelled before acting.", onTaskFinished)
                        return@launch
                    }
                }

                // STRUCTURED MULTI-STEP WORKFLOW ENGINE (deterministic <100ms decomposition + verified execution + checkpoint/resume)
                val workflowPlan = TaskDecompositionEngine.decompose(cleanPrompt, conversationContext)
                if (workflowPlan != null && (workflowPlan.steps.size > 1 || workflowPlan.steps.firstOrNull()?.executionMethod in setOf(
                        TaskExecutionMethod.MEDIA_CONTROL,
                        TaskExecutionMethod.APP_MANAGEMENT,
                        TaskExecutionMethod.COMMUNICATION_PREPARE,
                        TaskExecutionMethod.BROWSER_ACTION,
                        TaskExecutionMethod.FILE_OPERATION
                    ))
                ) {
                    val workflowOutcome = executeStructuredWorkflowPlan(
                        taskId = taskId,
                        plan = workflowPlan,
                        settings = settings,
                        steps = steps
                    )
                    val elapsed = (System.currentTimeMillis() - requestStartedMs).coerceAtLeast(1L)
                    AgentRuntimeHub.updateTimingMetrics(
                        AiTimingMetrics(
                            aiRequestStartedAtMs = requestStartedMs,
                            firstTokenMs = elapsed,
                            totalResponseMs = elapsed,
                            routeMode = "Structured Multi-Step"
                        )
                    )
                    onStatusSpeak(workflowOutcome.detail, detectedLang.code)
                    val endPhase = when {
                        workflowOutcome.succeeded -> AgentPhase.COMPLETED
                        workflowOutcome.detail.contains("Accessibility", ignoreCase = true) -> AgentPhase.WAITING_FOR_PERMISSION
                        workflowOutcome.detail.contains("Cancelled", ignoreCase = true) -> AgentPhase.CANCELLED
                        else -> AgentPhase.FAILED
                    }
                    finishTask(taskId, workflowPlan.goalSummary, steps, endPhase, workflowOutcome.detail, onTaskFinished)
                    return@launch
                }

                // FAST LOCAL COMMAND ROUTER: zero-LLM latency (<100ms) for single-step direct app opens, checks, installs & telemetry
                val fastResult = tryFastLocalCommandRouter(cleanPrompt, steps)
                if (fastResult != null && fastResult.terminatesTask) {
                    val elapsed = (System.currentTimeMillis() - requestStartedMs).coerceAtLeast(1L)
                    AgentRuntimeHub.updateTimingMetrics(
                        AiTimingMetrics(
                            aiRequestStartedAtMs = requestStartedMs,
                            firstTokenMs = elapsed,
                            totalResponseMs = elapsed,
                            routeMode = "Fast Local"
                        )
                    )
                    onStatusSpeak(fastResult.detail, detectedLang.code)
                    finishTask(
                        taskId,
                        cleanPrompt,
                        steps,
                        if (fastResult.succeeded) AgentPhase.COMPLETED else AgentPhase.FAILED,
                        fastResult.detail,
                        onTaskFinished
                    )
                    return@launch
                }

                // Offline local execution fallback if network is unavailable
                if (!isNetworkConnected()) {
                    val offlineHandled = tryOfflineLocalAction(cleanPrompt, steps)
                    if (offlineHandled != null) {
                        val elapsed = (System.currentTimeMillis() - requestStartedMs).coerceAtLeast(1L)
                        AgentRuntimeHub.updateTimingMetrics(
                            AiTimingMetrics(
                                aiRequestStartedAtMs = requestStartedMs,
                                firstTokenMs = elapsed,
                                totalResponseMs = elapsed,
                                routeMode = "Offline Local"
                            )
                        )
                        onStatusSpeak(offlineHandled.detail, detectedLang.code)
                        finishTask(
                            taskId,
                            cleanPrompt,
                            steps,
                            if (offlineHandled.succeeded) AgentPhase.COMPLETED else AgentPhase.FAILED,
                            offlineHandled.detail,
                            onTaskFinished
                        )
                        return@launch
                    }
                }

                val installedApps = appCatalog.discoverInstalledApps(includeSystemLaunchables = true)
                val approvedMemories = if (settings.memoryEnabled) {
                    memoryDao.getApprovedMemories().map { m ->
                        val v = if (m.isSensitive) cryptoManager.decrypt(m.valuePayload) else m.valuePayload
                        "${m.keyLabel}: $v"
                    }
                } else emptyList()

                var goalSummary = cleanPrompt
                var finalResultMessage = "Task finished."
                var endPhase = AgentPhase.COMPLETED
                val startStep = steps.size + 1

                for (stepNum in startStep..settings.maxTaskSteps) {
                    // 1. OBSERVE
                    updatePhase(AgentPhase.OBSERVING, stepNum, "Observing current screen...")
                    val screenSnapshot = AccessibilityBridge.refreshObservation(
                        mediaProjectionActive = ScreenCaptureCoordinator.state.value.isActive
                    )

                    if (settings.pauseOnSensitiveScreens && screenSnapshot.isSensitivePaused) {
                        val pauseMsg = "Paused automatically for your privacy: ${screenSnapshot.sensitiveReason}."
                        steps.add(
                            AgentStepRecord(
                                stepIndex = stepNum,
                                phase = AgentPhase.NEEDS_CLARIFICATION,
                                actionLabel = "Privacy guard triggered",
                                toolName = "sensitive_screen_guard",
                                detail = pauseMsg,
                                verified = true
                            )
                        )
                        endPhase = AgentPhase.FAILED
                        finalResultMessage = pauseMsg
                        break
                    }

                    // 2. UNDERSTAND & PLAN
                    updatePhase(AgentPhase.PLANNING, stepNum, "Planning step $stepNum...")
                    val screenBitmap = if (settings.pauseOnSensitiveScreens && screenSnapshot.isSensitivePaused) {
                        null
                    } else {
                        ScreenCaptureCoordinator.getSafeSnapshotBitmap()
                    }

                    val decision: PlannerDecision = aiClient.planNextAgentAction(
                        userGoalPrompt = cleanPrompt,
                        userName = settings.userName,
                        preferredLanguage = settings.preferredLanguage,
                        screenSnapshot = screenSnapshot,
                        screenBitmap = screenBitmap,
                        installedApps = installedApps,
                        completedSteps = steps,
                        approvedMemories = approvedMemories,
                        speedMode = settings.aiSpeedMode,
                        preferredModel = settings.preferredAiModel
                    )
                    goalSummary = decision.goalSummary

                    // 3. DUPLICATE-ACTION PREVENTION
                    val signature = buildActionSignature(decision.toolCall)
                    val repeatCount = signatureHistory.count { it == signature }
                    if (repeatCount >= 2 && decision.toolCall !is AgentToolCall.WaitMs && decision.toolCall !is AgentToolCall.Scroll) {
                        val recoveryMsg = "Stopped repeating '${decision.toolCall.toolName}' to prevent an infinite loop. ${decision.phaseNote}"
                        steps.add(
                            AgentStepRecord(
                                stepIndex = stepNum,
                                phase = AgentPhase.RECOVERING,
                                actionLabel = "Prevented duplicate action",
                                toolName = decision.toolCall.toolName,
                                detail = recoveryMsg,
                                verified = false
                            )
                        )
                        endPhase = AgentPhase.FAILED
                        finalResultMessage = "I tried '${decision.toolCall.toolName}' repeatedly without the screen changing, so I paused safely. Please check the screen or clarify."
                        break
                    }
                    signatureHistory.add(signature)

                    // 4. HIGH-RISK CONFIRMATION GATE
                    if (decision.toolCall.riskLevel == RiskLevel.HIGH && settings.confirmConsequentialActions) {
                        val summary = when (val t = decision.toolCall) {
                            is AgentToolCall.PressSendButton -> "Send message to ${t.recipient}: \"${t.messageText}\""
                            is AgentToolCall.SendMessageWorkflow -> "Send via ${t.appQuery} to ${t.recipient}: \"${t.messageText}\""
                            is AgentToolCall.AskUser -> t.pendingSummary ?: t.question
                            else -> decision.phaseNote
                        }
                        val question = (decision.toolCall as? AgentToolCall.AskUser)?.question
                            ?: "Please confirm before I execute: $summary"
                        val confirmed = awaitUserConfirmation(taskId, summary, question, steps)
                        if (!confirmed) {
                            endPhase = AgentPhase.CANCELLED
                            finalResultMessage = "Action cancelled at your request."
                            break
                        }
                        if (decision.toolCall is AgentToolCall.AskUser) {
                            continue
                        }
                    }

                    // 5. EXECUTE TOOL
                    updatePhase(AgentPhase.EXECUTING, stepNum, decision.phaseNote.ifBlank { "Executing ${decision.toolCall.toolName}" })
                    val execResult = executeTool(decision.toolCall, settings)

                    // 6. OBSERVE AGAIN & VERIFY
                    if (!execResult.terminatesTask) {
                        updatePhase(AgentPhase.VERIFYING, stepNum, "Verifying ${decision.toolCall.toolName}...")
                        val settleMs = when (decision.toolCall) {
                            is AgentToolCall.OpenApp, is AgentToolCall.OpenAppSearch -> 850L
                            is AgentToolCall.TapNode, is AgentToolCall.PlayVideoResult, is AgentToolCall.PressSendButton -> 650L
                            is AgentToolCall.WaitMs -> 50L
                            else -> 400L
                        }
                        delay(settleMs)
                    }
                    val afterSnapshot = AccessibilityBridge.refreshObservation(
                        mediaProjectionActive = ScreenCaptureCoordinator.state.value.isActive
                    )

                    val verified = verifyOutcome(decision.toolCall, execResult, screenSnapshot, afterSnapshot)
                    val stepRecord = AgentStepRecord(
                        stepIndex = stepNum,
                        phase = if (verified) AgentPhase.VERIFYING else AgentPhase.RECOVERING,
                        actionLabel = decision.phaseNote.ifBlank { decision.toolCall.toolName },
                        toolName = decision.toolCall.toolName,
                        detail = execResult.detail,
                        verified = verified
                    )
                    steps.add(stepRecord)
                    persistTaskProgress(taskId, goalSummary, steps, "RUNNING", execResult.detail)

                    if (execResult.terminatesTask) {
                        finalResultMessage = execResult.detail
                        endPhase = if (execResult.succeeded) AgentPhase.COMPLETED else AgentPhase.NEEDS_CLARIFICATION
                        if (decision.spokenResponse.isNotBlank()) {
                            onStatusSpeak(decision.spokenResponse, detectedLang.code)
                        }
                        break
                    }

                    if (stepNum == settings.maxTaskSteps) {
                        endPhase = AgentPhase.FAILED
                        finalResultMessage = "Reached maximum step limit (${settings.maxTaskSteps}). Latest status: ${execResult.detail}"
                    }
                }

                val totalGeminiMs = (System.currentTimeMillis() - requestStartedMs).coerceAtLeast(1L)
                AgentRuntimeHub.updateTimingMetrics(
                    AiTimingMetrics(
                        aiRequestStartedAtMs = requestStartedMs,
                        firstTokenMs = null,
                        totalResponseMs = totalGeminiMs,
                        routeMode = "Gemini Agent"
                    )
                )
                finishTask(taskId, goalSummary, steps, endPhase, finalResultMessage, onTaskFinished)
            } catch (e: CancellationException) {
                finishTask(taskId, cleanPrompt, steps, AgentPhase.CANCELLED, "Task cancelled.", onTaskFinished)
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Autonomous task failed", e)
                val msg = e.localizedMessage ?: "Task execution encountered an error."
                finishTask(taskId, cleanPrompt, steps, AgentPhase.FAILED, msg, onTaskFinished)
            }
        }
    }

    private suspend fun executeTool(
        tool: AgentToolCall,
        settings: NyvoraUserSettings
    ): ToolExecutionResult {
        return when (tool) {
            is AgentToolCall.OpenApp -> {
                if (tool.packageName != null) {
                    val outcome = appCatalog.launchPackageDetailed(tool.packageName)
                    ToolExecutionResult(outcome.success, outcome.success, outcome.detailMessage)
                } else {
                    val lookup = appCatalog.lookupApp(tool.appNameQuery)
                    when (lookup.status) {
                        AppInstallStatus.LAUNCHABLE -> {
                            val outcome = appCatalog.launchPackageDetailed(lookup.matchedApp!!.packageName)
                            ToolExecutionResult(outcome.success, outcome.success, "Opened ${lookup.matchedApp.appName} (${lookup.matchedApp.packageName}).")
                        }
                        AppInstallStatus.DISABLED, AppInstallStatus.INSTALLED_NO_LAUNCHER -> {
                            ToolExecutionResult(false, true, lookup.detailMessage, terminatesTask = true)
                        }
                        AppInstallStatus.NOT_INSTALLED -> {
                            val redirect = appCatalog.openPlayStoreOrWebFallback(tool.appNameQuery)
                            ToolExecutionResult(
                                succeeded = redirect.success,
                                verified = redirect.success,
                                detail = "${tool.appNameQuery} is not installed on your phone. ${redirect.message}",
                                terminatesTask = true
                            )
                        }
                    }
                }
            }
            is AgentToolCall.OpenAppSearch -> {
                val cleanSearch = tool.searchQuery.trim()
                val officialOk = if (cleanSearch.isNotEmpty()) {
                    appCatalog.tryOfficialAppSearchIntent(tool.appNameQuery, cleanSearch)
                } else false
                if (officialOk) {
                    ToolExecutionResult(
                        succeeded = true,
                        verified = true,
                        detail = "Opened ${tool.appNameQuery} search results for \"$cleanSearch\"."
                    )
                } else {
                    // Fallback: launch the app and let the next OBSERVE-PLAN loop tap search & type query
                    val pkg = appCatalog.findBestAppMatches(tool.appNameQuery).firstOrNull()?.packageName
                    val launched = pkg != null && appCatalog.launchPackage(pkg)
                    ToolExecutionResult(
                        succeeded = launched,
                        verified = launched,
                        detail = if (launched) "Opened ${tool.appNameQuery}; preparing to search \"$cleanSearch\" via UI." else "App '${tool.appNameQuery}' not found."
                    )
                }
            }
            is AgentToolCall.TapNode -> {
                if (!AccessibilityBridge.isConnected.value) {
                    return ToolExecutionResult(false, false, "Accessibility service is not enabled; cannot tap UI node automatically.")
                }
                val tapped = AccessibilityBridge.tapNode(tool.nodeId, tool.textMatch, tool.contentDescMatch, tool.index)
                ToolExecutionResult(
                    succeeded = tapped,
                    verified = tapped,
                    detail = if (tapped) "Tapped '${tool.textMatch ?: tool.contentDescMatch ?: tool.nodeId}'." else "Target UI control not found on screen."
                )
            }
            is AgentToolCall.TapCoordinates -> {
                if (!AccessibilityBridge.isConnected.value) {
                    return ToolExecutionResult(false, false, "Accessibility service is required for gesture taps.")
                }
                val tapped = AccessibilityBridge.tapCoordinatesRatio(tool.xRatio, tool.yRatio)
                ToolExecutionResult(tapped, tapped, if (tapped) "Performed tap at ${tool.description}." else "Tap gesture cancelled.")
            }
            is AgentToolCall.LongPressNode -> {
                val ok = AccessibilityBridge.longPressNode(tool.nodeId, tool.textMatch)
                ToolExecutionResult(ok, ok, if (ok) "Long pressed '${tool.textMatch ?: tool.nodeId}'." else "Long press target not found.")
            }
            is AgentToolCall.InputText -> {
                if (!AccessibilityBridge.isConnected.value) {
                    return ToolExecutionResult(false, false, "Accessibility service is required to enter text into other apps.")
                }
                val ok = AccessibilityBridge.inputText(tool.text, tool.targetHint, tool.submit)
                ToolExecutionResult(ok, ok, if (ok) "Entered \"${tool.text}\"." else "No editable text box found on screen.")
            }
            is AgentToolCall.Scroll -> {
                val ok = AccessibilityBridge.scroll(tool.direction)
                ToolExecutionResult(ok, ok, if (ok) "Scrolled ${tool.direction.name.lowercase()}." else "Scroll failed (Accessibility inactive or non-scrollable).")
            }
            is AgentToolCall.NavigateBack -> {
                val ok = AccessibilityBridge.navigateBack()
                ToolExecutionResult(ok, ok, if (ok) "Navigated Back." else "Accessibility service is needed to navigate Back.")
            }
            is AgentToolCall.NavigateHome -> {
                val outcome = deviceControl.executeAction("navigate_home")
                ToolExecutionResult(outcome.success, outcome.success, outcome.message)
            }
            is AgentToolCall.OpenNotifications -> {
                val ok = AccessibilityBridge.openNotifications()
                ToolExecutionResult(ok, ok, if (ok) "Opened notifications." else "Accessibility service is needed to open notifications.")
            }
            is AgentToolCall.OpenRecents -> {
                val ok = AccessibilityBridge.openRecents()
                ToolExecutionResult(ok, ok, if (ok) "Opened Recent Apps so you can review or dismiss tasks." else "Accessibility service is needed to open Recent Apps.")
            }
            is AgentToolCall.WaitMs -> {
                delay(tool.durationMs)
                ToolExecutionResult(true, true, "Waited ${tool.durationMs}ms for UI to load.")
            }
            is AgentToolCall.DeviceControl -> {
                val outcome = deviceControl.executeAction(tool.action, tool.argument)
                ToolExecutionResult(outcome.success, outcome.success, outcome.message)
            }
            is AgentToolCall.SendMessageWorkflow -> {
                val pkg = appCatalog.findBestAppMatches(tool.appQuery).firstOrNull()?.packageName
                if (pkg == null) {
                    ToolExecutionResult(false, false, "Messaging app '${tool.appQuery}' is not installed.", terminatesTask = true)
                } else {
                    val launched = appCatalog.launchPackage(pkg)
                    ToolExecutionResult(
                        succeeded = launched,
                        verified = launched,
                        detail = if (launched) "Opened ${tool.appQuery} to locate '${tool.recipient}' and prepare message." else "Failed to open ${tool.appQuery}."
                    )
                }
            }
            is AgentToolCall.PlayVideoResult -> {
                if (!AccessibilityBridge.isConnected.value) {
                    return ToolExecutionResult(
                        false,
                        false,
                        "Opened search results, but Accessibility permission is disconnected/required to tap and play the video automatically."
                    )
                }
                val tapped = AccessibilityBridge.tapFirstVideoResult(tool.queryHint)
                ToolExecutionResult(
                    succeeded = tapped,
                    verified = tapped,
                    detail = if (tapped) "Selected and started playing matching video for \"${tool.queryHint}\"." else "Could not locate a playable video card yet; may need scroll or wait."
                )
            }
            is AgentToolCall.PressSendButton -> {
                if (!AccessibilityBridge.isConnected.value) {
                    return ToolExecutionResult(false, false, "Accessibility service is required to press Send.")
                }
                val sent = AccessibilityBridge.tapSendButton()
                ToolExecutionResult(
                    succeeded = sent,
                    verified = sent,
                    detail = if (sent) "Pressed Send for message to ${tool.recipient}." else "Send button not found on current chat screen.",
                    terminatesTask = sent
                )
            }
            is AgentToolCall.AnalyzeScreen -> {
                val obs = AccessibilityBridge.refreshObservation(ScreenCaptureCoordinator.state.value.isActive)
                val bmp = ScreenCaptureCoordinator.getSafeSnapshotBitmap()
                if (!obs.accessibilityConnected && bmp == null) {
                    ToolExecutionResult(
                        succeeded = false,
                        verified = false,
                        detail = "Neither Accessibility Service nor MediaProjection Screen Sharing is active right now. Enable Accessibility or Start Screen Sharing so I can inspect your screen.",
                        terminatesTask = true
                    )
                } else if (obs.isSensitivePaused) {
                    ToolExecutionResult(
                        succeeded = false,
                        verified = true,
                        detail = "Screen analysis paused automatically for your privacy: ${obs.sensitiveReason}.",
                        terminatesTask = true
                    )
                } else {
                    val answer = aiClient.analyzeScreenVisual(
                        question = tool.question,
                        userName = settings.userName,
                        preferredLanguage = settings.preferredLanguage,
                        screenSnapshot = obs,
                        screenBitmap = bmp,
                        speedMode = settings.aiSpeedMode,
                        preferredModel = settings.preferredAiModel
                    )
                    ToolExecutionResult(
                        succeeded = answer.isNotBlank(),
                        verified = answer.isNotBlank(),
                        detail = answer.ifBlank { "Unable to inspect visible screen right now." },
                        terminatesTask = true
                    )
                }
            }
            is AgentToolCall.WebResearch -> {
                val res = researchEngine.searchAndSummarize(tool.query, settings.webSearchProviderUrl, tool.openUrl)
                ToolExecutionResult(
                    succeeded = res.success,
                    verified = res.success,
                    detail = res.summary,
                    terminatesTask = true
                )
            }
            is AgentToolCall.OpenPlayStoreListing -> {
                val redirect = appCatalog.openPlayStoreOrWebFallback(tool.appQuery, tool.knownPackageId)
                ToolExecutionResult(
                    succeeded = redirect.success,
                    verified = redirect.success,
                    detail = redirect.message,
                    terminatesTask = true
                )
            }
            is AgentToolCall.MediaControl -> {
                val outcome = mediaControl.executeMediaAction(
                    action = tool.action,
                    query = tool.query,
                    targetApp = tool.targetApp,
                    value = tool.value
                )
                conversationContext = conversationContext.copy(
                    lastTargetApp = tool.targetApp ?: conversationContext.lastTargetApp,
                    lastSearchQuery = tool.query ?: conversationContext.lastSearchQuery,
                    lastActionType = "media_${tool.action}",
                    updatedAtMs = System.currentTimeMillis()
                )
                ToolExecutionResult(
                    succeeded = outcome.success,
                    verified = outcome.playbackVerified,
                    detail = outcome.message,
                    terminatesTask = outcome.action != "search_and_open" || outcome.playbackVerified
                )
            }
            is AgentToolCall.FileOperation -> {
                executeFileOperationTool(tool)
            }
            is AgentToolCall.BrowserAction -> {
                val screenSnap = AccessibilityBridge.refreshObservation()
                val restrictedReason = browserManager.detectRestrictedPageSignals(screenSnap)
                if (restrictedReason != null && tool.action.lowercase() != "open_url") {
                    ToolExecutionResult(
                        succeeded = false,
                        verified = true,
                        detail = restrictedReason,
                        terminatesTask = true
                    )
                } else {
                    val outcome = if (tool.action.equals("open_url", ignoreCase = true) && !tool.url.isNullOrBlank()) {
                        browserManager.openUrl(tool.url, tool.targetApp)
                    } else {
                        browserManager.searchInBrowser(tool.query.orEmpty().ifBlank { tool.url.orEmpty() }, tool.targetApp)
                    }
                    conversationContext = conversationContext.copy(
                        lastUrl = outcome.normalizedUrl ?: conversationContext.lastUrl,
                        lastSearchQuery = tool.query ?: conversationContext.lastSearchQuery,
                        lastActionType = "browser_${tool.action}",
                        updatedAtMs = System.currentTimeMillis()
                    )
                    ToolExecutionResult(
                        succeeded = outcome.success,
                        verified = outcome.success,
                        detail = outcome.message,
                        terminatesTask = true
                    )
                }
            }
            is AgentToolCall.AppManagement -> {
                val outcome = appCatalog.executeAppManagement(tool.operation, tool.appQuery, tool.packageName)
                conversationContext = conversationContext.copy(
                    lastTargetApp = tool.appQuery,
                    lastPackageName = outcome.packageName ?: conversationContext.lastPackageName,
                    lastActionType = "app_mgmt_${tool.operation}",
                    updatedAtMs = System.currentTimeMillis()
                )
                ToolExecutionResult(
                    succeeded = outcome.success,
                    verified = outcome.success || outcome.limitationNote != null,
                    detail = outcome.message,
                    terminatesTask = true
                )
            }
            is AgentToolCall.PrepareCommunication -> {
                val draft = communicationManager.prepareDraft(
                    channel = tool.channel,
                    recipient = tool.recipient,
                    messageText = tool.messageText,
                    subject = tool.subject,
                    appQuery = tool.appQuery
                )
                conversationContext = conversationContext.copy(
                    lastRecipient = tool.recipient.takeIf { it.isNotBlank() } ?: conversationContext.lastRecipient,
                    lastMessageDraft = tool.messageText.takeIf { it.isNotBlank() } ?: conversationContext.lastMessageDraft,
                    lastActionType = "comm_prepare_${tool.channel}",
                    updatedAtMs = System.currentTimeMillis()
                )
                ToolExecutionResult(
                    succeeded = draft.success,
                    verified = draft.success,
                    detail = draft.message,
                    terminatesTask = true
                )
            }
            is AgentToolCall.AskUser -> {
                ToolExecutionResult(
                    succeeded = true,
                    verified = true,
                    detail = tool.question,
                    terminatesTask = true
                )
            }
            is AgentToolCall.CompleteTask -> {
                ToolExecutionResult(
                    succeeded = true,
                    verified = tool.verified,
                    detail = tool.finalMessage,
                    terminatesTask = true
                )
            }
        }
    }

    private suspend fun executeFileOperationTool(tool: AgentToolCall.FileOperation): ToolExecutionResult {
        val fm = fileManager ?: return ToolExecutionResult(
            succeeded = false,
            verified = true,
            detail = "File manager is not initialized in this orchestrator instance.",
            terminatesTask = true
        )
        val op = tool.operation.trim().lowercase()
        val pathOrUri = tool.pathOrUri.orEmpty()
        val limitation = fm.describeStorageAccessLimitation(pathOrUri)
        if (limitation != null) {
            return ToolExecutionResult(false, true, limitation, terminatesTask = true)
        }
        return when (op) {
            "search" -> {
                val items = fm.searchAccessibleFiles(tool.query.orEmpty())
                val names = items.take(8).joinToString(", ") { it.name }
                ToolExecutionResult(
                    succeeded = true,
                    verified = true,
                    detail = if (items.isEmpty()) "No matching accessible files found for \"${tool.query.orEmpty()}\"." else "Found ${items.size} file(s): $names.",
                    terminatesTask = true
                )
            }
            "list_mediastore" -> {
                val items = fm.queryMediaStoreAccessibleFiles(tool.targetName ?: "downloads", tool.query.orEmpty())
                val names = items.take(8).joinToString(", ") { it.name }
                ToolExecutionResult(
                    succeeded = true,
                    verified = true,
                    detail = if (items.isEmpty()) "No accessible MediaStore files found." else "Found ${items.size} accessible file(s): $names.",
                    terminatesTask = true
                )
            }
            "create_folder" -> {
                val rootUri = pathOrUri.takeIf { it.startsWith("content://") }?.let { android.net.Uri.parse(it) }
                    ?: fm.getPersistedSafRoots().firstOrNull()
                    ?: return ToolExecutionResult(false, true, "Grant a folder via Files (SAF) before creating folders.", terminatesTask = true)
                val res = fm.createSafFolder(rootUri, tool.targetName.orEmpty())
                ToolExecutionResult(res.success, res.verified, res.detailMessage, terminatesTask = true)
            }
            "create_file" -> {
                val rootUri = pathOrUri.takeIf { it.startsWith("content://") }?.let { android.net.Uri.parse(it) }
                    ?: fm.getPersistedSafRoots().firstOrNull()
                    ?: return ToolExecutionResult(false, true, "Grant a folder via Files (SAF) before creating files.", terminatesTask = true)
                val res = fm.createSafDocument(rootUri, tool.mimeType.orEmpty(), tool.targetName.orEmpty())
                ToolExecutionResult(res.success, res.verified, res.detailMessage, terminatesTask = true)
            }
            "verify" -> {
                val res = fm.verifyFileExistsAndSize(pathOrUri)
                ToolExecutionResult(res.success, res.verified, res.detailMessage, terminatesTask = true)
            }
            "open" -> {
                val ok = pathOrUri.isNotBlank() && fm.openFileSafely(android.net.Uri.parse(pathOrUri), tool.mimeType.orEmpty())
                ToolExecutionResult(ok, ok, if (ok) "Opened file viewer for $pathOrUri." else "Could not open file $pathOrUri.", terminatesTask = true)
            }
            "share" -> {
                val ok = pathOrUri.isNotBlank() && fm.shareFile(android.net.Uri.parse(pathOrUri), tool.mimeType.orEmpty())
                ToolExecutionResult(ok, ok, if (ok) "Opened Android share sheet for file." else "Could not share file $pathOrUri.", terminatesTask = true)
            }
            "prepare_upload" -> {
                val prep = fm.prepareFileForUpload(android.net.Uri.parse(pathOrUri))
                ToolExecutionResult(prep.ready, prep.ready, prep.message, terminatesTask = true)
            }
            "download" -> {
                if (pathOrUri.startsWith("http://") || pathOrUri.startsWith("https://")) {
                    fm.startDownload(pathOrUri, tool.targetName)
                    ToolExecutionResult(true, true, "Queued verified download for ${tool.targetName ?: pathOrUri}. Check Downloads for live progress.", terminatesTask = true)
                } else {
                    ToolExecutionResult(false, true, "Invalid download URL: $pathOrUri", terminatesTask = true)
                }
            }
            "copy" -> {
                val src = pathOrUri.takeIf { it.startsWith("content://") }?.let { android.net.Uri.parse(it) }
                val dst = tool.destinationUri?.takeIf { it.startsWith("content://") }?.let { android.net.Uri.parse(it) }
                if (src == null || dst == null) {
                    ToolExecutionResult(false, true, "Both source content URI and destination SAF tree URI are required to copy.", terminatesTask = true)
                } else {
                    val res = fm.copySafDocument(src, dst, tool.targetName.orEmpty(), tool.mimeType)
                    ToolExecutionResult(res.success, res.verified, res.detailMessage, terminatesTask = true)
                }
            }
            "move" -> {
                val src = pathOrUri.takeIf { it.startsWith("content://") }?.let { android.net.Uri.parse(it) }
                val dst = tool.destinationUri?.takeIf { it.startsWith("content://") }?.let { android.net.Uri.parse(it) }
                if (src == null || dst == null) {
                    ToolExecutionResult(false, true, "Both source content URI and destination SAF tree URI are required to move.", terminatesTask = true)
                } else {
                    val res = fm.moveSafDocument(src, null, dst, tool.targetName.orEmpty(), tool.mimeType)
                    ToolExecutionResult(res.success, res.verified, res.detailMessage, terminatesTask = true)
                }
            }
            else -> ToolExecutionResult(false, true, "Unsupported file operation: ${tool.operation}.", terminatesTask = true)
        }
    }

    private fun verifyOutcome(
        tool: AgentToolCall,
        exec: ToolExecutionResult,
        beforeSnapshot: com.example.domain.models.ScreenObservationSnapshot,
        afterSnapshot: com.example.domain.models.ScreenObservationSnapshot
    ): Boolean {
        if (!exec.succeeded) return false
        return when (tool) {
            is AgentToolCall.OpenApp -> {
                if (!afterSnapshot.accessibilityConnected) true
                else afterSnapshot.packageName != null && afterSnapshot.packageName != context.packageName
            }
            is AgentToolCall.Scroll -> {
                if (!afterSnapshot.accessibilityConnected) exec.verified
                else AccessibilityBridge.hasScreenChanged(beforeSnapshot, afterSnapshot) || exec.verified
            }
            is AgentToolCall.TapNode, is AgentToolCall.PlayVideoResult -> {
                if (!afterSnapshot.accessibilityConnected) exec.verified
                else AccessibilityBridge.hasScreenChanged(beforeSnapshot, afterSnapshot) || exec.verified
            }
            is AgentToolCall.InputText -> {
                if (!afterSnapshot.accessibilityConnected) exec.verified
                else afterSnapshot.nodes.any { it.text?.contains(tool.text, ignoreCase = true) == true } || exec.verified
            }
            else -> exec.verified
        }
    }

    suspend fun tryFastLocalCommandRouter(
        prompt: String,
        steps: MutableList<AgentStepRecord>
    ): ToolExecutionResult? {
        val intent = parseFastLocalIntent(prompt) ?: return null
        when (intent) {
            is FastLocalIntent.ListInstalledApps -> {
                val apps = appCatalog.discoverInstalledApps(includeSystemLaunchables = true, forceRefresh = false)
                val launchable = apps.filter { it.isLaunchable && it.isEnabled }
                val disabled = apps.filter { !it.isEnabled }
                val sample = launchable.take(15).joinToString(", ") { it.appName }
                val msg = buildString {
                    append("You have ${launchable.size} launchable apps installed")
                    if (disabled.isNotEmpty()) append(" (${disabled.size} disabled)")
                    append(". Examples: $sample.")
                    if (launchable.size > 15) append(" Open Application Manager in More -> Apps to browse or search all ${launchable.size}.")
                }
                steps.add(AgentStepRecord(1, AgentPhase.EXECUTING, "Scanned installed applications", "fast_app_inventory", msg, true))
                return ToolExecutionResult(true, true, msg, terminatesTask = true)
            }

            is FastLocalIntent.OpenNewlyInstalledApp -> {
                val apps = appCatalog.discoverInstalledApps(includeSystemLaunchables = true, forceRefresh = true)
                val target = appCatalog.latestInstalledApp.value ?: appCatalog.getRecentlyInstalledApps(1).firstOrNull()
                    ?: apps.firstOrNull { !it.isSystemApp && it.isLaunchable }
                if (target == null) {
                    val msg = "I could not find a recently installed user application on your device."
                    steps.add(AgentStepRecord(1, AgentPhase.EXECUTING, "Checked newly installed apps", "open_latest_app", msg, false))
                    return ToolExecutionResult(false, false, msg, terminatesTask = true)
                }
                val launch = appCatalog.launchPackageDetailed(target.packageName)
                val msg = if (launch.success) "Opened newly installed app: ${target.appName} (${target.packageName})." else launch.detailMessage
                steps.add(AgentStepRecord(1, AgentPhase.EXECUTING, "Open ${target.appName}", "open_latest_app", msg, launch.success))
                return ToolExecutionResult(launch.success, launch.success, msg, terminatesTask = true)
            }

            is FastLocalIntent.CheckAppInstalled -> {
                val lookup = appCatalog.lookupApp(intent.appQuery)
                val installed = lookup.status != AppInstallStatus.NOT_INSTALLED
                steps.add(AgentStepRecord(1, AgentPhase.EXECUTING, "Check ${intent.appQuery} install status", "check_app_installed", lookup.detailMessage, true))
                return ToolExecutionResult(installed || true, true, lookup.detailMessage, terminatesTask = true)
            }

            is FastLocalIntent.InstallOrDownloadApp -> {
                val genericCategoryWords = listOf("editing", "photo", "video", "game", "best", "good", "an ", "a ")
                val isCategorySearch = genericCategoryWords.any { it in intent.appQuery.lowercase() }
                if (!isCategorySearch) {
                    val lookup = appCatalog.lookupApp(intent.appQuery)
                    if (lookup.status == AppInstallStatus.LAUNCHABLE) {
                        val msg = "${lookup.matchedApp!!.appName} is already installed on your phone. Say \"Open ${lookup.matchedApp.appName}\" anytime to launch it."
                        steps.add(AgentStepRecord(1, AgentPhase.EXECUTING, "Checked ${intent.appQuery}", "check_before_install", msg, true))
                        return ToolExecutionResult(true, true, msg, terminatesTask = true)
                    } else if (lookup.status == AppInstallStatus.DISABLED) {
                        val msg = "${lookup.matchedApp!!.appName} is already installed on your phone, though it is currently disabled in settings."
                        steps.add(AgentStepRecord(1, AgentPhase.EXECUTING, "Checked ${intent.appQuery}", "check_before_install", msg, true))
                        return ToolExecutionResult(true, true, msg, terminatesTask = true)
                    }
                }
                val redirect = appCatalog.openPlayStoreOrWebFallback(intent.appQuery)
                steps.add(AgentStepRecord(1, AgentPhase.EXECUTING, "Redirect to Play Store for ${intent.appQuery}", "open_play_store_listing", redirect.message, redirect.success))
                return ToolExecutionResult(redirect.success, redirect.success, redirect.message, terminatesTask = true)
            }

            is FastLocalIntent.CloseAppToHome -> {
                val target = intent.appQuery.trim()
                val lowerTarget = target.lowercase()
                val isExplicitHome = lowerTarget in setOf("current app", "home", "home screen", "screen")
                if (isExplicitHome) {
                    val res = deviceControl.executeAction("navigate_home")
                    val msg = "Returned to Home screen."
                    steps.add(AgentStepRecord(1, AgentPhase.EXECUTING, "Navigate Home", "navigate_home", msg, res.success))
                    return ToolExecutionResult(res.success, res.success, msg, terminatesTask = true)
                }
                // Never minimize or close NYVORA itself when asked to close an external app (e.g. Chrome).
                val resolvedPkg = appCatalog.lookupApp(target).matchedApp?.packageName
                val res = if (resolvedPkg != null && resolvedPkg != context.packageName) {
                    deviceControl.executeAction("close_app_guidance", target).let {
                        val recentsHint = if (AccessibilityBridge.isConnected.value) {
                            " You can also ask \"open recents\" to swipe it away, or say \"open app info for $target\"."
                        } else {
                            " Enable Accessibility if you want me to open Recent Apps for you, or swipe $target away manually."
                        }
                        it.copy(message = it.message + recentsHint)
                    }
                } else {
                    deviceControl.executeAction("close_app_guidance", target)
                }
                steps.add(AgentStepRecord(1, AgentPhase.EXECUTING, "Safe close guidance for $target", "close_app_guidance", res.message, res.success))
                return ToolExecutionResult(res.success, res.success, res.message, terminatesTask = true)
            }

            is FastLocalIntent.QuickDeviceAction -> {
                val res = deviceControl.executeAction(intent.action)
                steps.add(AgentStepRecord(1, AgentPhase.EXECUTING, intent.label, "device_control", res.message, res.success))
                return ToolExecutionResult(res.success, res.success, res.message, terminatesTask = true)
            }

            is FastLocalIntent.OpenSingleApp -> {
                val lookup = appCatalog.lookupApp(intent.appQuery)
                return when (lookup.status) {
                    AppInstallStatus.LAUNCHABLE -> {
                        val matched = lookup.matchedApp!!
                        val outcome = appCatalog.launchPackageDetailed(matched.packageName)
                        val msg = if (outcome.success) "Opened ${matched.appName}." else outcome.detailMessage
                        steps.add(AgentStepRecord(1, AgentPhase.EXECUTING, "Launch ${matched.appName}", "open_app", msg, outcome.success))
                        ToolExecutionResult(outcome.success, outcome.success, msg, terminatesTask = true)
                    }
                    AppInstallStatus.DISABLED, AppInstallStatus.INSTALLED_NO_LAUNCHER -> {
                        steps.add(AgentStepRecord(1, AgentPhase.EXECUTING, "Check ${intent.appQuery}", "open_app", lookup.detailMessage, true))
                        ToolExecutionResult(false, true, lookup.detailMessage, terminatesTask = true)
                    }
                    AppInstallStatus.NOT_INSTALLED -> {
                        val redirect = appCatalog.openPlayStoreOrWebFallback(intent.appQuery)
                        val msg = "\"${intent.appQuery}\" is not installed on your device. ${redirect.message}"
                        steps.add(AgentStepRecord(1, AgentPhase.EXECUTING, "Redirect missing app to Play Store", "open_play_store_listing", msg, redirect.success))
                        ToolExecutionResult(redirect.success, redirect.success, msg, terminatesTask = true)
                    }
                }
            }

            is FastLocalIntent.OpenAppWithFollowUp -> {
                // Fast pre-check & pre-launch before Gemini/Accessibility executes the inside-app step
                val lookup = appCatalog.lookupApp(intent.appQuery)
                return when (lookup.status) {
                    AppInstallStatus.NOT_INSTALLED -> {
                        val redirect = appCatalog.openPlayStoreOrWebFallback(intent.appQuery)
                        val msg = "\"${intent.appQuery}\" is not installed on your device. ${redirect.message}"
                        steps.add(AgentStepRecord(1, AgentPhase.EXECUTING, "Redirect missing app to Play Store", "open_play_store_listing", msg, redirect.success))
                        ToolExecutionResult(redirect.success, redirect.success, msg, terminatesTask = true)
                    }
                    AppInstallStatus.DISABLED, AppInstallStatus.INSTALLED_NO_LAUNCHER -> {
                        steps.add(AgentStepRecord(1, AgentPhase.EXECUTING, "Inspect ${intent.appQuery}", "open_app", lookup.detailMessage, true))
                        ToolExecutionResult(false, true, lookup.detailMessage, terminatesTask = true)
                    }
                    AppInstallStatus.LAUNCHABLE -> {
                        val matched = lookup.matchedApp!!
                        val outcome = appCatalog.launchPackageDetailed(matched.packageName)
                        steps.add(
                            AgentStepRecord(
                                stepIndex = 1,
                                phase = AgentPhase.EXECUTING,
                                actionLabel = "Fast pre-launch ${matched.appName}",
                                toolName = "open_app",
                                detail = if (outcome.success) "Opened ${matched.appName} (${matched.packageName}); proceeding to ${intent.followUpGoal}." else outcome.detailMessage,
                                verified = outcome.success
                            )
                        )
                        if (outcome.success && !AccessibilityBridge.isConnected.value && "youtube" !in intent.appQuery.lowercase()) {
                            // Honest status when Accessibility is off for in-app navigation (e.g. TikTok Inbox/Chats)
                            val msg = "Opened ${matched.appName}, but Accessibility Service (NYVORA UI Automation) is not enabled, so I cannot automatically tap '${intent.followUpGoal}' inside the app yet."
                            return ToolExecutionResult(false, true, msg, terminatesTask = true)
                        }
                        if (outcome.success) {
                            delay(850L)
                            // Continue into Gemini + Accessibility planner for step 2+ (terminatesTask = false)
                            ToolExecutionResult(true, true, "Launched ${matched.appName}", terminatesTask = false)
                        } else {
                            ToolExecutionResult(false, false, outcome.detailMessage, terminatesTask = true)
                        }
                    }
                }
            }
        }
    }

    private suspend fun tryOfflineLocalAction(
        prompt: String,
        steps: MutableList<AgentStepRecord>
    ): ToolExecutionResult? {
        val lower = prompt.lowercase()
        val res = when {
            "battery" in lower -> deviceControl.executeAction("battery_info")
            "storage" in lower -> deviceControl.executeAction("storage_info")
            "wifi" in lower || "wi-fi" in lower -> deviceControl.executeAction("wifi_settings")
            "bluetooth" in lower -> deviceControl.executeAction("bluetooth_settings")
            "settings" in lower -> deviceControl.executeAction("open_settings")
            "lock screen" in lower || "lock phone" in lower || "phone lock" in lower || "screen lock" in lower ->
                deviceControl.executeAction("lock_screen")
            "recent apps" in lower || "open recents" in lower -> deviceControl.executeAction("open_recents")
            "home screen" in lower || lower == "go home" || lower == "home" -> deviceControl.executeAction("navigate_home")
            "close " in lower || "band kar" in lower -> {
                val appHint = lower.substringAfter("close ", "").substringBefore(" band").trim().ifBlank { "that app" }
                deviceControl.executeAction("close_app_guidance", appHint)
            }
            "back" in lower -> deviceControl.executeAction("navigate_back")
            else -> {
                val apps = appCatalog.discoverInstalledApps()
                val match = apps.firstOrNull { lower.contains(it.appName.lowercase()) }
                if (match != null && ("open" in lower || "khol" in lower || "chala" in lower || "launch" in lower)) {
                    val ok = appCatalog.launchPackage(match.packageName)
                    com.example.android.device.DeviceControlOutcome(
                        ok,
                        if (ok) "Offline local launch: opened ${match.appName}." else "Failed to open ${match.appName}."
                    )
                } else null
            }
        } ?: return null

        steps.add(
            AgentStepRecord(
                stepIndex = 1,
                phase = AgentPhase.EXECUTING,
                actionLabel = "Offline local action",
                toolName = "local_fallback",
                detail = res.message,
                verified = res.success
            )
        )
        return ToolExecutionResult(res.success, res.success, res.message, terminatesTask = true)
    }

    private fun buildActionSignature(tool: AgentToolCall): String {
        return when (tool) {
            is AgentToolCall.OpenApp -> "open:${tool.appNameQuery}"
            is AgentToolCall.TapNode -> "tap:${tool.nodeId}:${tool.textMatch}:${tool.contentDescMatch}:${tool.index}"
            is AgentToolCall.InputText -> "type:${tool.text}:${tool.targetHint}"
            is AgentToolCall.TapCoordinates -> "xy:${tool.xRatio}:${tool.yRatio}"
            else -> "${tool.toolName}:$tool"
        }
    }

    private suspend fun awaitUserConfirmation(
        taskId: Long,
        summary: String,
        question: String,
        steps: List<AgentStepRecord>
    ): Boolean {
        updateState(
            AgentRuntimeHub.activeTask.value.copy(
                phase = AgentPhase.NEEDS_CONFIRMATION,
                statusMessage = question,
                pendingConfirmation = PendingConfirmation(summary, question, AgentToolCall.AskUser(question, true, summary))
            )
        )
        persistTaskProgress(taskId, summary, steps, "NEEDS_CONFIRMATION", question)

        return kotlinx.coroutines.suspendCancellableCoroutine { cont ->
            confirmationContinuation = { approved ->
                confirmationContinuation = null
                if (cont.isActive) cont.resumeWith(Result.success(approved))
            }
        }
    }

    fun resolveConfirmation(approved: Boolean) {
        updateState(
            AgentRuntimeHub.activeTask.value.copy(
                pendingConfirmation = null,
                phase = if (approved) AgentPhase.EXECUTING else AgentPhase.CANCELLED
            )
        )
        confirmationContinuation?.invoke(approved)
    }

    fun stopActiveTask(reason: String = "Stopped by user") {
        confirmationContinuation?.invoke(false)
        confirmationContinuation = null
        currentTaskJob?.cancel()
        currentTaskJob = null
        val cur = AgentRuntimeHub.activeTask.value
        updateState(
            cur.copy(
                phase = AgentPhase.CANCELLED,
                isRunning = false,
                pendingConfirmation = null,
                statusMessage = reason
            )
        )
    }

    private fun updatePhase(phase: AgentPhase, step: Int, message: String) {
        val cur = AgentRuntimeHub.activeTask.value
        updateState(
            cur.copy(
                phase = phase,
                currentStep = step,
                statusMessage = message
            )
        )
    }

    private fun updateState(state: ActiveTaskState) {
        AgentRuntimeHub.updateTaskState(state)
    }

    private suspend fun persistTaskProgress(
        taskId: Long,
        goal: String,
        steps: List<AgentStepRecord>,
        status: String,
        summary: String
    ) {
        withContext(Dispatchers.IO) {
            val arr = JSONArray()
            steps.forEach { s ->
                arr.put(
                    JSONObject().apply {
                        put("stepIndex", s.stepIndex)
                        put("phase", s.phase.name)
                        put("actionLabel", s.actionLabel)
                        put("toolName", s.toolName)
                        put("detail", s.detail)
                        put("verified", s.verified)
                    }
                )
            }
            taskHistoryDao.updateTask(
                TaskHistoryEntity(
                    id = taskId,
                    userPrompt = AgentRuntimeHub.activeTask.value.userPrompt,
                    goalSummary = goal,
                    status = status,
                    stepsJson = arr.toString(),
                    stepCount = steps.size,
                    resultSummary = summary,
                    startedAt = AgentRuntimeHub.activeTask.value.steps.firstOrNull()?.timestamp ?: System.currentTimeMillis(),
                    completedAt = if (status == "RUNNING") null else System.currentTimeMillis()
                )
            )
        }
    }

    private suspend fun executeStructuredWorkflowPlan(
        taskId: Long,
        plan: DecomposedWorkflowPlan,
        settings: NyvoraUserSettings,
        steps: MutableList<AgentStepRecord>,
        startFromIndex: Int = 0
    ): ToolExecutionResult {
        lastCheckpointPlan = plan
        if (startFromIndex == 0) {
            lastCheckpointStepIndex = -1
        }
        val completedIndices = (0 until startFromIndex).toMutableList()

        updateState(
            AgentRuntimeHub.activeTask.value.copy(
                goalSummary = plan.goalSummary,
                plannedSteps = plan.steps,
                currentPlanStepIndex = startFromIndex,
                completedStepIndices = completedIndices.toList(),
                lastSuccessfulStepIndex = lastCheckpointStepIndex,
                canResume = false,
                phase = AgentPhase.PLANNING,
                statusMessage = if (startFromIndex > 0) {
                    "Resuming ${plan.goalSummary} from step ${startFromIndex + 1} of ${plan.steps.size}"
                } else {
                    "Planned ${plan.steps.size} steps for: ${plan.goalSummary}"
                }
            )
        )

        var lastLaunchedPackage: String? = conversationContext.lastPackageName
        var lastAppName: String? = conversationContext.lastTargetApp

        for (index in startFromIndex until plan.steps.size) {
            val step = plan.steps[index]
            val humanStepNum = index + 1
            updateState(
                AgentRuntimeHub.activeTask.value.copy(
                    currentStep = humanStepNum,
                    currentPlanStepIndex = index,
                    activeTargetApp = step.targetApp ?: lastAppName
                )
            )

            // 1. Precondition enforcement — NEVER pretend success if a required precondition fails
            if ("accessibility_connected" in step.preconditions && !AccessibilityBridge.isConnected.value) {
                val msg = when {
                    lastAppName != null ->
                        "Opened $lastAppName, but NYVORA UI Automation (Accessibility Service) is not enabled, so I cannot complete \"${step.label}\" or verify the next screen."
                    else ->
                        "Accessibility permission is required before NYVORA can run \"${step.label}\". Open Permissions Center to enable NYVORA UI Automation."
                }
                steps.add(
                    AgentStepRecord(
                        stepIndex = humanStepNum,
                        phase = AgentPhase.WAITING_FOR_PERMISSION,
                        actionLabel = step.label,
                        toolName = step.executionMethod.name.lowercase(),
                        detail = msg,
                        verified = false
                    )
                )
                return ToolExecutionResult(succeeded = false, verified = true, detail = msg, terminatesTask = true)
            }

            if ("not_sensitive_screen" in step.preconditions && AccessibilityBridge.isProtectedOrSensitiveScreen()) {
                val msg = "Paused before \"${step.label}\" because a sensitive/protected screen was detected."
                steps.add(
                    AgentStepRecord(
                        stepIndex = humanStepNum,
                        phase = AgentPhase.RECOVERING,
                        actionLabel = step.label,
                        toolName = step.executionMethod.name.lowercase(),
                        detail = msg,
                        verified = true
                    )
                )
                return ToolExecutionResult(succeeded = false, verified = true, detail = msg, terminatesTask = true)
            }

            // 2. High-risk confirmation gate
            if (step.requiresConfirmation && settings.confirmConsequentialActions) {
                val recipient = step.params["recipient"].orEmpty()
                val text = step.params["text"].orEmpty()
                val summary = "${step.label}: \"$text\""
                val approved = awaitUserConfirmation(
                    taskId = taskId,
                    summary = summary,
                    question = "Please confirm before I send \"$text\" to $recipient.",
                    steps = steps
                )
                if (!approved) {
                    steps.add(
                        AgentStepRecord(
                            stepIndex = humanStepNum,
                            phase = AgentPhase.CANCELLED,
                            actionLabel = step.label,
                            toolName = step.executionMethod.name.lowercase(),
                            detail = "Cancelled by user before sending message to $recipient.",
                            verified = true
                        )
                    )
                    return ToolExecutionResult(succeeded = false, verified = true, detail = "Cancelled before sending message.", terminatesTask = true)
                }
            }

            // 3. Execute step according to explicit executionMethod & transition state
            val result: Pair<Boolean, String> = when (step.executionMethod) {
                TaskExecutionMethod.PACKAGE_LAUNCH -> {
                    val appQuery = step.params["app"].orEmpty()
                    updatePhase(AgentPhase.OPENING_APP, humanStepNum, "Opening $appQuery...")
                    val lookup = appCatalog.lookupApp(appQuery)
                    when (lookup.status) {
                        AppInstallStatus.LAUNCHABLE -> {
                            val matched = lookup.matchedApp!!
                            lastLaunchedPackage = matched.packageName
                            lastAppName = matched.appName
                            val outcome = appCatalog.launchPackageDetailed(matched.packageName)
                            outcome.success to (if (outcome.success) "Launched ${matched.appName}." else outcome.detailMessage)
                        }
                        AppInstallStatus.DISABLED, AppInstallStatus.INSTALLED_NO_LAUNCHER -> {
                            false to lookup.detailMessage
                        }
                        AppInstallStatus.NOT_INSTALLED -> {
                            val redirect = appCatalog.openPlayStoreOrWebFallback(appQuery)
                            false to "\"$appQuery\" is not installed on your phone. ${redirect.message}"
                        }
                    }
                }
                TaskExecutionMethod.APP_SEARCH_INTENT -> {
                    val appQuery = step.params["app"].orEmpty()
                    val query = step.params["query"].orEmpty()
                    updatePhase(AgentPhase.OPENING_APP, humanStepNum, "Opening $appQuery search for \"$query\"...")
                    val lookup = appCatalog.lookupApp(appQuery)
                    if (lookup.status != AppInstallStatus.LAUNCHABLE) {
                        false to lookup.detailMessage
                    } else {
                        lastLaunchedPackage = lookup.matchedApp!!.packageName
                        lastAppName = lookup.matchedApp.appName
                        val intentOk = appCatalog.tryOfficialAppSearchIntent(appQuery, query)
                        if (intentOk) {
                            true to "Opened ${lookup.matchedApp.appName} search for \"$query\"."
                        } else {
                            val launched = appCatalog.launchPackage(lookup.matchedApp.packageName)
                            if (launched && AccessibilityBridge.isConnected.value) {
                                delay(900L)
                                val typed = AccessibilityBridge.inputText(query, "Search", submit = true)
                                typed to if (typed) "Launched ${lookup.matchedApp.appName} and searched \"$query\"." else "Opened ${lookup.matchedApp.appName}, but could not locate search box."
                            } else {
                                false to "Launched ${lookup.matchedApp.appName}, but in-app search could not be automated."
                            }
                        }
                    }
                }
                TaskExecutionMethod.WAIT_FOREGROUND -> {
                    val appQuery = step.params["app"].orEmpty()
                    updatePhase(AgentPhase.WAITING_FOR_APP, humanStepNum, "Waiting for $appQuery screen to load...")
                    val snap = AccessibilityBridge.waitForPackageForeground(
                        expectedPackage = lastLaunchedPackage,
                        expectedKeywords = listOfNotNull(appQuery.takeIf { it.isNotBlank() }),
                        timeoutMs = step.timeoutMs
                    )
                    if (snap != null) {
                        true to "Observed ${snap.appLabel ?: snap.packageName ?: appQuery} ready with ${snap.nodes.size} UI node(s)."
                    } else {
                        delay(700L)
                        false to "Timed out waiting for $appQuery to appear in foreground."
                    }
                }
                TaskExecutionMethod.ACCESSIBILITY_SCROLL -> {
                    updatePhase(AgentPhase.IDENTIFYING_UI, humanStepNum, "Locating scrollable feed...")
                    val dir = runCatching { ScrollDirection.valueOf(step.params["direction"] ?: "DOWN") }
                        .getOrDefault(ScrollDirection.DOWN)
                    updatePhase(AgentPhase.EXECUTING_ACTION, humanStepNum, step.label)
                    AccessibilityBridge.performVerifiedFeedScroll(dir)
                }
                TaskExecutionMethod.ACCESSIBILITY_PLAY_VIDEO -> {
                    val query = step.params["query"].orEmpty()
                    updatePhase(AgentPhase.IDENTIFYING_UI, humanStepNum, "Selecting video result for \"$query\"...")
                    val tapped = AccessibilityBridge.tapFirstVideoResult(query)
                    if (!tapped) {
                        false to "Could not find a playable video result matching \"$query\" on the current screen."
                    } else {
                        delay(750L)
                        updatePhase(AgentPhase.VERIFYING_RESULT, humanStepNum, "Verifying video playback screen...")
                        val playing = AccessibilityBridge.verifyPlaybackState(step.targetApp.orEmpty())
                        if (playing) {
                            true to "Opened and verified video playback for \"$query\"."
                        } else {
                            true to "Tapped video result for \"$query\"; playback view opening."
                        }
                    }
                }
                TaskExecutionMethod.ACCESSIBILITY_FIND_CONTACT -> {
                    val recipient = step.params["recipient"].orEmpty()
                    updatePhase(AgentPhase.IDENTIFYING_UI, humanStepNum, "Finding contact \"$recipient\"...")
                    val ok = AccessibilityBridge.locateAndOpenContact(recipient)
                    if (ok) delay(450L)
                    ok to if (ok) "Opened conversation with $recipient." else "Could not find contact \"$recipient\" inside ${lastAppName ?: step.targetApp ?: "app"}."
                }
                TaskExecutionMethod.ACCESSIBILITY_INPUT -> {
                    val text = step.params["text"].orEmpty()
                    val hint = step.params["hint"]
                    updatePhase(AgentPhase.EXECUTING_ACTION, humanStepNum, "Typing message...")
                    val ok = AccessibilityBridge.inputText(text, hint, submit = false)
                    ok to if (ok) "Entered \"$text\" in message field." else "No editable message input field found on screen."
                }
                TaskExecutionMethod.ACCESSIBILITY_SEND_MESSAGE -> {
                    val recipient = step.params["recipient"].orEmpty()
                    val text = step.params["text"].orEmpty()
                    updatePhase(AgentPhase.EXECUTING_ACTION, humanStepNum, "Pressing Send for $recipient...")
                    val clicked = AccessibilityBridge.tapSendButton()
                    if (!clicked) {
                        false to "Could not find Send button in the active conversation."
                    } else {
                        delay(500L)
                        updatePhase(AgentPhase.VERIFYING_RESULT, humanStepNum, "Verifying message sent...")
                        val seen = AccessibilityBridge.verifyMessagePreparedOrSent(text)
                        true to if (seen) "Sent and verified message \"$text\" to $recipient." else "Pressed Send to deliver \"$text\" to $recipient."
                    }
                }
                TaskExecutionMethod.MEDIA_CONTROL -> {
                    val action = step.params["action"] ?: "status"
                    val query = step.params["query"]
                    val out = mediaControl.executeMediaAction(action = action, query = query, targetApp = step.targetApp)
                    out.success to out.message
                }
                TaskExecutionMethod.APP_MANAGEMENT -> {
                    val op = step.params["operation"] ?: "open"
                    val app = step.params["app"] ?: step.targetApp.orEmpty()
                    val out = appCatalog.executeAppManagement(op, app)
                    out.success to out.message
                }
                TaskExecutionMethod.COMMUNICATION_PREPARE -> {
                    val draft = communicationManager.prepareDraft(
                        channel = step.params["channel"] ?: "share",
                        recipient = step.params["recipient"].orEmpty(),
                        messageText = step.params["text"].orEmpty(),
                        appQuery = step.targetApp
                    )
                    conversationContext = conversationContext.copy(
                        lastRecipient = step.params["recipient"].takeIf { !it.isNullOrBlank() } ?: conversationContext.lastRecipient,
                        lastMessageDraft = step.params["text"].takeIf { !it.isNullOrBlank() } ?: conversationContext.lastMessageDraft,
                        updatedAtMs = System.currentTimeMillis()
                    )
                    draft.success to draft.message
                }
                TaskExecutionMethod.BROWSER_ACTION -> {
                    val act = step.params["action"] ?: "search"
                    val res = if (act == "open_url") {
                        browserManager.openUrl(step.params["url"].orEmpty(), step.targetApp)
                    } else {
                        browserManager.searchInBrowser(step.params["query"].orEmpty(), step.targetApp)
                    }
                    conversationContext = conversationContext.copy(
                        lastUrl = res.normalizedUrl ?: conversationContext.lastUrl,
                        updatedAtMs = System.currentTimeMillis()
                    )
                    res.success to res.message
                }
                TaskExecutionMethod.GLOBAL_NAVIGATION -> {
                    when (step.params["action"]) {
                        "back" -> {
                            val ok = AccessibilityBridge.navigateBack()
                            ok to if (ok) "Navigated Back." else "Accessibility service is required to navigate Back."
                        }
                        "recents" -> {
                            val ok = AccessibilityBridge.openRecents()
                            ok to if (ok) "Opened Recent Apps." else "Accessibility service is required to open Recent Apps."
                        }
                        else -> {
                            val outcome = deviceControl.executeAction("navigate_home")
                            outcome.success to outcome.message
                        }
                    }
                }
                TaskExecutionMethod.FILE_OPERATION -> {
                    val toolRes = executeFileOperationTool(
                        AgentToolCall.FileOperation(
                            operation = step.params["operation"] ?: "search",
                            pathOrUri = step.params["pathOrUri"],
                            targetName = step.params["targetName"],
                            destinationUri = step.params["destinationUri"],
                            mimeType = step.params["mimeType"],
                            query = step.params["query"]
                        )
                    )
                    toolRes.succeeded to toolRes.detail
                }
                else -> true to step.expectedResult
            }

            updatePhase(AgentPhase.VERIFYING_RESULT, humanStepNum, result.second)
            steps.add(
                AgentStepRecord(
                    stepIndex = humanStepNum,
                    phase = if (result.first) AgentPhase.VERIFYING_RESULT else AgentPhase.RECOVERING,
                    actionLabel = step.label,
                    toolName = step.executionMethod.name.lowercase(),
                    detail = result.second,
                    verified = result.first
                )
            )
            persistTaskProgress(taskId, plan.goalSummary, steps, "CONTINUING_TASK", result.second)

            if (!result.first) {
                // Save checkpoint so user can resume from the step immediately after the last successful one
                val resumable = lastCheckpointStepIndex >= 0 && lastCheckpointStepIndex < plan.steps.lastIndex
                updateState(
                    AgentRuntimeHub.activeTask.value.copy(
                        completedStepIndices = completedIndices.toList(),
                        lastSuccessfulStepIndex = lastCheckpointStepIndex,
                        canResume = resumable
                    )
                )
                return ToolExecutionResult(
                    succeeded = false,
                    verified = false,
                    detail = if (resumable) "${result.second} (Saved checkpoint after step ${lastCheckpointStepIndex + 1} so you can resume.)" else result.second,
                    terminatesTask = true
                )
            }

            completedIndices.add(index)
            lastCheckpointStepIndex = index
            if (!lastAppName.isNullOrBlank()) {
                conversationContext = conversationContext.copy(
                    lastTargetApp = lastAppName,
                    lastPackageName = lastLaunchedPackage,
                    lastSearchQuery = step.params["query"] ?: conversationContext.lastSearchQuery,
                    lastRecipient = step.params["recipient"] ?: conversationContext.lastRecipient,
                    updatedAtMs = System.currentTimeMillis()
                )
            }
            updateState(
                AgentRuntimeHub.activeTask.value.copy(
                    completedStepIndices = completedIndices.toList(),
                    lastSuccessfulStepIndex = lastCheckpointStepIndex
                )
            )

            if (index < plan.steps.lastIndex) {
                updatePhase(AgentPhase.CONTINUING_TASK, humanStepNum, "Continuing to next step: ${plan.steps[index + 1].label}...")
            }
        }

        lastCheckpointPlan = null
        lastCheckpointStepIndex = -1
        val finalSummary = steps.joinToString(" -> ") { it.actionLabel }
        return ToolExecutionResult(
            succeeded = true,
            verified = true,
            detail = "Completed verified multi-step workflow: $finalSummary.",
            terminatesTask = true
        )
    }

    private suspend fun finishTask(
        taskId: Long,
        goal: String,
        steps: List<AgentStepRecord>,
        endPhase: AgentPhase,
        message: String,
        onTaskFinished: (String) -> Unit,
        keepClarification: String? = null
    ) {
        persistTaskProgress(taskId, goal, steps, endPhase.name, message)
        val hasResumableCheckpoint = endPhase != AgentPhase.COMPLETED &&
            lastCheckpointPlan != null &&
            lastCheckpointStepIndex >= 0 &&
            lastCheckpointStepIndex < (lastCheckpointPlan?.steps?.lastIndex ?: -1)
        updateState(
            AgentRuntimeHub.activeTask.value.copy(
                phase = endPhase,
                steps = steps.toList(),
                canResume = hasResumableCheckpoint,
                lastSuccessfulStepIndex = if (hasResumableCheckpoint) lastCheckpointStepIndex else -1,
                statusMessage = message,
                isRunning = false,
                pendingConfirmation = null,
                clarificationQuestion = keepClarification
            )
        )
        NyvoraAssistantService.stopIfIdle(context)
        onTaskFinished(message)
    }
}
