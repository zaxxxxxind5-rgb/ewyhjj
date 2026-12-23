package com.example.domain.agents

import android.content.Context
import android.util.Log
import com.example.android.accessibility.AccessibilityBridge
import com.example.android.launcher.AppCatalogManager
import com.example.core.database.AgentTaskDao
import com.example.core.database.AgentTaskEntity
import com.example.core.database.CustomAgentDao
import com.example.core.database.CustomAgentEntity
import com.example.core.database.MemoryRepository
import com.example.core.database.PersonalAssistantRepository
import com.example.core.diagnostics.DiagnosticHealth
import com.example.core.diagnostics.SystemDiagnostics
import com.example.core.permissions.PermissionMonitor
import com.example.data.ai.MultiProviderAiEngine
import com.example.data.ai.ProviderRuntimeState
import com.example.data.ai.ResponseOrchestrationMode
import com.example.data.research.WebResearchEngine
import com.example.voice.VoiceSessionState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import org.json.JSONArray
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * Central multi-agent orchestrator that delegates real tasks to specialized or custom agents,
 * runs independent subtasks in parallel, persists task checkpoints for continuity, verifies
 * outcomes honestly, and emits live execution events to the Agent Activity panel.
 */
class MultiAgentOrchestrator(
    private val context: Context,
    private val customAgentDao: CustomAgentDao,
    private val agentTaskDao: AgentTaskDao,
    private val multiProviderEngine: MultiProviderAiEngine,
    private val researchEngine: WebResearchEngine,
    private val memoryRepository: MemoryRepository,
    private val personalRepository: PersonalAssistantRepository,
    private val permissionMonitor: PermissionMonitor,
    private val appCatalog: AppCatalogManager
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val runningJobs = ConcurrentHashMap<Long, Job>()
    private val pausedTaskIds = ConcurrentHashMap.newKeySet<Long>()

    private val _agentStatuses = MutableStateFlow<Map<String, AgentRuntimeSnapshot>>(
        BuiltInAgents.all.associate { it.id to AgentRuntimeSnapshot(agentId = it.id) }
    )
    val agentStatuses: StateFlow<Map<String, AgentRuntimeSnapshot>> = _agentStatuses.asStateFlow()

    private val _activityFeed = MutableStateFlow<List<AgentActivityEvent>>(emptyList())
    val activityFeed: StateFlow<List<AgentActivityEvent>> = _activityFeed.asStateFlow()

    val customAgentsFlow: Flow<List<AgentDefinition>> = customAgentDao.observeAll().map { list ->
        list.map { it.toDefinition() }
    }

    val taskHistoryFlow: Flow<List<AgentTaskEntity>> = agentTaskDao.observeRecent()

    fun observeTasksForAgent(agentId: String): Flow<List<AgentTaskEntity>> =
        agentTaskDao.observeForAgent(agentId)

    /**
     * Selects the best agent(s) automatically for an objective and splits complex requests
     * into parallel subtasks when appropriate.
     */
    fun planSubtasks(
        objective: String,
        availableAgents: List<AgentDefinition>,
        forcedAgentId: String? = null
    ): List<PlannedSubtask> {
        val enabled = availableAgents.filter { it.isEnabled }
        if (!forcedAgentId.isNullOrBlank()) {
            val target = enabled.firstOrNull { it.id == forcedAgentId }
                ?: BuiltInAgents.findById(forcedAgentId)
            if (target != null) {
                return listOf(PlannedSubtask(target, objective, canRunInParallel = false))
            }
        }

        val lower = objective.lowercase()
        val chosen = mutableListOf<PlannedSubtask>()

        fun addIfPresent(id: String, subGoal: String) {
            enabled.firstOrNull { it.id == id }?.let { ag ->
                if (chosen.none { it.agent.id == id }) {
                    chosen += PlannedSubtask(ag, subGoal, canRunInParallel = true)
                }
            }
        }

        if (listOf("research", "latest", "compare", "sources", "report", "news", "trend", "study", "benchmark").any { it in lower }) {
            addIfPresent(BuiltInAgents.ID_RESEARCH, "Research credible sources and summarize facts for: $objective")
        }
        if (listOf("security", "privacy", "permission", "vulnerability", "encrypt", "audit", "safe", "threat").any { it in lower }) {
            addIfPresent(BuiltInAgents.ID_SECURITY, "Evaluate security, permission, and privacy implications for: $objective")
        }
        if (listOf("kotlin", "java", "gradle", "android", "bug", "error", "crash", "code", "compose", "compile", "api", "debug").any { it in lower }) {
            addIfPresent(BuiltInAgents.ID_CODING, "Provide technical and Android engineering analysis for: $objective")
        }
        if (listOf("email", "message", "whatsapp", "sms", "reply", "draft", "send to", "mail").any { it in lower }) {
            addIfPresent(BuiltInAgents.ID_COMMUNICATION, "Draft the requested communication (do NOT send without confirmation): $objective")
        }
        if (listOf("open app", "launch ", "tap ", "scroll", "screen", "battery", "settings panel").any { it in lower }) {
            addIfPresent(BuiltInAgents.ID_ANDROID, "Check Android permissions and prepare/execute supported device step for: $objective")
        }
        if (listOf("remember", "memory", "forget", "history", "previous", "what do you know").any { it in lower }) {
            addIfPresent(BuiltInAgents.ID_MEMORY, "Retrieve and audit relevant long-term memory context for: $objective")
        }
        if (listOf("note", "remind", "todo", "to-do", "schedule", "plan my day", "organize").any { it in lower }) {
            addIfPresent(BuiltInAgents.ID_PERSONAL, "Organize personal notes, tasks, or daily plan for: $objective")
        }
        if (listOf("urdu", "voice", "speak", "pronounce", "tts", "read aloud").any { it in lower }) {
            addIfPresent(BuiltInAgents.ID_VOICE, "Handle multilingual voice guidance for: $objective")
        }
        if (listOf("automate", "workflow", "multi-step", "steps", "roadmap", "checklist").any { it in lower }) {
            addIfPresent(BuiltInAgents.ID_AUTOMATION, "Decompose into verifiable steps with checkpoints for: $objective")
        }

        if (chosen.isEmpty()) {
            val fallback = enabled.firstOrNull { it.id == BuiltInAgents.ID_PERSONAL } ?: BuiltInAgents.all.first()
            chosen += PlannedSubtask(fallback, objective, canRunInParallel = false)
        }
        return chosen.take(4)
    }

    fun launchOrchestratedTask(
        objective: String,
        availableAgents: List<AgentDefinition>,
        forcedAgentId: String? = null,
        providerStates: List<ProviderRuntimeState>,
        apiKeysByProvider: Map<String, String> = emptyMap(),
        mode: ResponseOrchestrationMode,
        voiceState: VoiceSessionState,
        assistantRunning: Boolean,
        appLockActive: Boolean,
        deviceCredentialSecure: Boolean,
        dbHealthy: Boolean,
        onCompleted: (OrchestrationOutcome) -> Unit = {}
    ): Job {
        val parentPlanId = "plan_${UUID.randomUUID().toString().take(8)}"
        return scope.launch {
            val cleanObjective = objective.trim()
            if (cleanObjective.isBlank()) return@launch

            val subtasks = planSubtasks(cleanObjective, availableAgents, forcedAgentId)
            emitActivity(
                agentId = BuiltInAgents.ID_ORCHESTRATOR,
                agentName = "Central Orchestrator",
                message = "Assigned ${subtasks.size} subtask(s): ${subtasks.joinToString { it.agent.name }}",
                status = AgentStatus.WORKING,
                progress = 0.08f
            )

            val results = coroutineScope {
                subtasks.map { sub ->
                    async {
                        executeSingleSubtask(
                            parentPlanId = parentPlanId,
                            subtask = sub,
                            providerStates = providerStates,
                            apiKeysByProvider = apiKeysByProvider,
                            mode = mode,
                            voiceState = voiceState,
                            assistantRunning = assistantRunning,
                            appLockActive = appLockActive,
                            deviceCredentialSecure = deviceCredentialSecure,
                            dbHealthy = dbHealthy
                        )
                    }
                }.awaitAll()
            }

            val allCompleted = results.all { it.finalStatus == AgentStatus.COMPLETED }
            val anyNeedsPermission = results.any { it.finalStatus == AgentStatus.WAITING_PERMISSION }
            val anyCancelled = results.any { it.finalStatus == AgentStatus.CANCELLED }
            val anySucceeded = results.any { it.finalStatus == AgentStatus.COMPLETED || it.finalStatus == AgentStatus.PARTIAL }

            val aggregateStatus = when {
                allCompleted -> AgentStatus.COMPLETED
                anyCancelled && !anySucceeded -> AgentStatus.CANCELLED
                anyNeedsPermission && !anySucceeded -> AgentStatus.WAITING_PERMISSION
                anySucceeded -> AgentStatus.PARTIAL
                else -> AgentStatus.FAILED
            }

            val combined = if (results.size == 1) {
                results.first().outputText
            } else {
                buildString {
                    appendLine("### Coordinated Result (${aggregateStatus.label})")
                    results.forEach { r ->
                        appendLine()
                        appendLine("#### ${r.agentName} — ${r.finalStatus.label}")
                        appendLine(r.outputText.trim())
                    }
                }.trim()
            }

            val verification = results.joinToString(" • ") { "${it.agentName}: ${it.finalStatus.label}" }
            emitActivity(
                agentId = BuiltInAgents.ID_ORCHESTRATOR,
                agentName = "Central Orchestrator",
                message = "Combined ${results.size} agent output(s) (${aggregateStatus.label}).",
                status = aggregateStatus,
                progress = 1f
            )

            onCompleted(
                OrchestrationOutcome(
                    parentPlanId = parentPlanId,
                    objective = cleanObjective,
                    finalStatus = aggregateStatus,
                    combinedResponse = combined,
                    subtaskIds = results.map { it.taskId },
                    contributors = results.map { it.agentName },
                    verificationSummary = verification
                )
            )
        }
    }

    private data class SubtaskExecutionResult(
        val taskId: Long,
        val agentName: String,
        val finalStatus: AgentStatus,
        val outputText: String
    )

    private suspend fun executeSingleSubtask(
        parentPlanId: String,
        subtask: PlannedSubtask,
        providerStates: List<ProviderRuntimeState>,
        apiKeysByProvider: Map<String, String>,
        mode: ResponseOrchestrationMode,
        voiceState: VoiceSessionState,
        assistantRunning: Boolean,
        appLockActive: Boolean,
        deviceCredentialSecure: Boolean,
        dbHealthy: Boolean
    ): SubtaskExecutionResult {
        val agent = subtask.agent
        val planSteps = buildStepList(agent.id)
        val completedSteps = mutableListOf<String>()
        val toolResults = mutableListOf<String>()
        val errors = mutableListOf<String>()

        var taskEntity = AgentTaskEntity(
            agentId = agent.id,
            agentName = agent.name,
            parentPlanId = parentPlanId,
            objective = subtask.subtaskObjective,
            status = AgentStatus.WORKING.name,
            progress = 0.1f,
            planStepsJson = jsonArrayOf(planSteps),
            pendingStepsJson = jsonArrayOf(planSteps)
        )
        val taskId = agentTaskDao.insertAndReturn(taskEntity)
        taskEntity = taskEntity.copy(id = taskId)
        val currentJob = coroutineContextJob()
        if (currentJob != null) runningJobs[taskId] = currentJob

        updateAgentSnapshot(agent.id, AgentStatus.WORKING, subtask.subtaskObjective, 0.1f, taskId)
        emitActivity(agent.id, agent.name, "Started: ${subtask.subtaskObjective.take(72)}", AgentStatus.WORKING, 0.1f, taskId)

        var finalStatus = AgentStatus.FAILED
        var outputText = ""
        var requiresConfirmation = false
        var verification = ""

        try {
            // Check pause gate before tool execution
            if (pausedTaskIds.contains(taskId)) {
                finalStatus = AgentStatus.PAUSED
                outputText = "Task paused by user before execution."
                verification = "Paused at checkpoint 0/${planSteps.size}."
                return persistFinal(taskEntity, finalStatus, outputText, verification, completedSteps, planSteps, toolResults, errors, false)
            }

            // Step 1: Retrieve scoped relevant memory ONLY if allowed by agent permissions
            val memoryContext = if (agent.allowMemoryAccess) {
                val hits = retrieveRelevantApprovedMemories(subtask.subtaskObjective, limit = 5)
                if (hits.isNotEmpty()) {
                    toolResults += "Retrieved ${hits.size} approved relevant memory item(s)."
                    hits.joinToString("\n") { "- $it" }
                } else ""
            } else {
                toolResults += "Memory access disabled for this agent."
                ""
            }
            completedSteps += planSteps.first()
            updateProgress(taskEntity, 0.35f, completedSteps, planSteps, toolResults)
            emitActivity(agent.id, agent.name, "Context prepared (${completedSteps.size}/${planSteps.size}).", AgentStatus.WORKING, 0.35f, taskId)

            // Step 2: Run specialized real tool logic
            when (agent.id) {
                BuiltInAgents.ID_SECURITY -> {
                    val snapshot = permissionMonitor.readCurrentSnapshot()
                    val items = SystemDiagnostics.collect(
                        context = context,
                        dbHealthy = dbHealthy,
                        permissions = snapshot,
                        providers = providerStates,
                        accessibilityConnected = AccessibilityBridge.isConnected.value,
                        screenCaptureActive = snapshot.screenCaptureActive,
                        voiceState = voiceState,
                        assistantServiceRunning = assistantRunning,
                        appLockActive = appLockActive,
                        deviceCredentialSecure = deviceCredentialSecure
                    )
                    val findings = items.joinToString("\n") { "- [${it.health.label}] ${it.name}: ${it.detail}" }
                    toolResults += "Collected ${items.size} live diagnostic/security checks."
                    val aiReply = callAgentModel(agent, subtask.subtaskObjective, memoryContext + "\n\nLive device audit:\n$findings", providerStates, apiKeysByProvider, mode)
                    outputText = aiReply.ifBlank { "Live Security & Permission Audit:\n$findings" }
                    val errorItems = items.count { it.health == DiagnosticHealth.ERROR }
                    finalStatus = if (errorItems == 0) AgentStatus.COMPLETED else AgentStatus.PARTIAL
                    verification = "Verified ${items.size} live system checks ($errorItems error(s))."
                }

                BuiltInAgents.ID_RESEARCH -> {
                    var webNotes = ""
                    val webResult = runCatching {
                        researchEngine.searchAndSummarize(subtask.subtaskObjective, customProviderUrl = "")
                    }.getOrNull()
                    if (webResult != null && webResult.summary.isNotBlank()) {
                        webNotes = webResult.summary
                        toolResults += "Web research returned ${webResult.sources.size} source(s)."
                    } else {
                        toolResults += "Live web search returned no results; used AI analysis with honest disclaimer."
                    }
                    val aiReply = callAgentModel(
                        agent,
                        subtask.subtaskObjective,
                        buildString {
                            if (memoryContext.isNotBlank()) appendLine("Relevant Memory:\n$memoryContext")
                            if (webNotes.isNotBlank()) appendLine("Live Web Search Findings:\n$webNotes")
                            else appendLine("Note: Live web search returned no external URLs for this query. Explicitly note any claims that need live verification.")
                        },
                        providerStates,
                        apiKeysByProvider,
                        mode
                    )
                    outputText = aiReply
                    finalStatus = if (aiReply.isNotBlank()) {
                        if (webNotes.isNotBlank()) AgentStatus.COMPLETED else AgentStatus.PARTIAL
                    } else AgentStatus.FAILED
                    verification = if (webNotes.isNotBlank()) "Verified with live search + model synthesis." else "Model synthesis only (no external search URLs returned)."
                }

                BuiltInAgents.ID_ANDROID -> {
                    val snapshot = permissionMonitor.readCurrentSnapshot()
                    val installedCount = appCatalog.appsFlow.value.size
                    val accessConnected = AccessibilityBridge.isConnected.value
                    val lower = subtask.subtaskObjective.lowercase()
                    val matchedApp = appCatalog.appsFlow.value.firstOrNull { app ->
                        lower.contains(app.appName.lowercase()) && app.appName.length >= 3
                    }
                    if (!accessConnected && (lower.contains("tap") || lower.contains("scroll") || lower.contains("type") || lower.contains("read screen"))) {
                        finalStatus = AgentStatus.WAITING_PERMISSION
                        requiresConfirmation = true
                        outputText = "Android Accessibility Service is currently disabled. Enable it in Permissions Center before reading screen content or performing UI gestures."
                        verification = "Blocked honestly: missing Accessibility permission."
                    } else if (matchedApp != null && (lower.contains("open") || lower.contains("launch"))) {
                        val launched = runCatching {
                            val launchIntent = context.packageManager.getLaunchIntentForPackage(matchedApp.packageName)
                            if (launchIntent != null) {
                                launchIntent.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                                context.startActivity(launchIntent)
                                true
                            } else false
                        }.getOrDefault(false)
                        if (launched) {
                            finalStatus = AgentStatus.COMPLETED
                            outputText = "Opened ${matchedApp.appName} (${matchedApp.packageName})."
                            verification = "Confirmed Android launch intent dispatched."
                        } else {
                            finalStatus = AgentStatus.FAILED
                            outputText = "Could not launch ${matchedApp.appName} on this device."
                            verification = "Launch intent unavailable."
                        }
                    } else {
                        val summary = "Installed apps indexed: $installedCount • Accessibility: ${if (accessConnected) "Connected" else "Disabled"} • Overlay: ${if (snapshot.overlayGranted) "Granted" else "Not granted"}."
                        val aiReply = callAgentModel(agent, subtask.subtaskObjective, summary, providerStates, apiKeysByProvider, mode)
                        outputText = if (aiReply.isNotBlank()) "$aiReply\n\nDevice Status: $summary" else summary
                        finalStatus = AgentStatus.PARTIAL
                        verification = "Checked real device capability state; no unconfirmed gesture was claimed."
                    }
                }

                BuiltInAgents.ID_COMMUNICATION -> {
                    val draft = callAgentModel(
                        agent,
                        "Prepare a clear, ready-to-review draft only (do NOT claim it was sent): ${subtask.subtaskObjective}",
                        memoryContext,
                        providerStates,
                        apiKeysByProvider,
                        mode
                    )
                    outputText = if (draft.isNotBlank()) {
                        "$draft\n\n⚠️ Draft only — confirm recipient and content before sending."
                    } else "Could not generate draft."
                    requiresConfirmation = draft.isNotBlank()
                    finalStatus = if (draft.isNotBlank()) AgentStatus.WAITING_PERMISSION else AgentStatus.FAILED
                    verification = "Draft created safely; waiting for explicit user confirmation before sending."
                }

                BuiltInAgents.ID_MEMORY -> {
                    val matches = retrieveRelevantApprovedMemories(subtask.subtaskObjective, limit = 10)
                    val summary = if (matches.isEmpty()) {
                        "No approved saved memories matched this query."
                    } else {
                        matches.joinToString("\n") { "- $it" }
                    }
                    val aiReply = callAgentModel(agent, subtask.subtaskObjective, "Matching approved memories:\n$summary", providerStates, apiKeysByProvider, mode)
                    outputText = aiReply.ifBlank { summary }
                    finalStatus = AgentStatus.COMPLETED
                    verification = "Scanned ${matches.size} approved memory item(s) without exposing unapproved entries."
                }

                BuiltInAgents.ID_PERSONAL -> {
                    val notesCount = personalRepository.searchNotes("").size
                    val remCount = personalRepository.searchReminders("").size
                    val aiReply = callAgentModel(
                        agent,
                        subtask.subtaskObjective,
                        buildString {
                            if (memoryContext.isNotBlank()) appendLine("Relevant Memory:\n$memoryContext")
                            appendLine("Local organizer stats: $notesCount note(s), $remCount reminder(s).")
                        },
                        providerStates,
                        apiKeysByProvider,
                        mode
                    )
                    outputText = aiReply
                    finalStatus = if (aiReply.isNotBlank()) AgentStatus.COMPLETED else AgentStatus.FAILED
                    verification = "Completed with local organizer context ($notesCount notes, $remCount reminders)."
                }

                else -> {
                    val aiReply = callAgentModel(agent, subtask.subtaskObjective, memoryContext, providerStates, apiKeysByProvider, mode)
                    outputText = aiReply
                    finalStatus = if (aiReply.isNotBlank()) AgentStatus.COMPLETED else AgentStatus.FAILED
                    verification = if (aiReply.isNotBlank()) "Verified non-empty model output." else "Model returned empty output."
                }
            }

            if (planSteps.size >= 2) completedSteps += planSteps[1]
            if (planSteps.size >= 3 && finalStatus in setOf(AgentStatus.COMPLETED, AgentStatus.WAITING_PERMISSION, AgentStatus.PARTIAL)) {
                completedSteps += planSteps[2]
            }
            return persistFinal(taskEntity, finalStatus, outputText, verification, completedSteps, planSteps, toolResults, errors, requiresConfirmation)
        } catch (e: CancellationException) {
            finalStatus = AgentStatus.CANCELLED
            outputText = "Task cancelled by user."
            verification = "Cancelled cleanly at checkpoint ${completedSteps.size}/${planSteps.size}."
            persistFinal(taskEntity, finalStatus, outputText, verification, completedSteps, planSteps, toolResults, errors, false)
            throw e
        } catch (e: Exception) {
            Log.e("MultiAgentOrch", "Agent ${agent.id} failed on task $taskId", e)
            errors += (e.localizedMessage ?: e.javaClass.simpleName)
            finalStatus = AgentStatus.FAILED
            outputText = "Agent encountered an error: ${e.localizedMessage ?: "Unknown error"}"
            verification = "Failed after error logged."
            return persistFinal(taskEntity, finalStatus, outputText, verification, completedSteps, planSteps, toolResults, errors, false)
        } finally {
            runningJobs.remove(taskId)
            pausedTaskIds.remove(taskId)
        }
    }

    private suspend fun persistFinal(
        entity: AgentTaskEntity,
        status: AgentStatus,
        output: String,
        verification: String,
        completedSteps: List<String>,
        allSteps: List<String>,
        toolResults: List<String>,
        errors: List<String>,
        requiresConfirmation: Boolean
    ): SubtaskExecutionResult {
        val pending = allSteps.filterNot { it in completedSteps }
        val now = System.currentTimeMillis()
        val progress = when (status) {
            AgentStatus.COMPLETED -> 1f
            AgentStatus.PARTIAL, AgentStatus.WAITING_PERMISSION -> 0.8f
            AgentStatus.PAUSED -> (completedSteps.size.toFloat() / allSteps.size.coerceAtLeast(1)).coerceIn(0.1f, 0.7f)
            else -> (completedSteps.size.toFloat() / allSteps.size.coerceAtLeast(1)).coerceIn(0f, 0.9f)
        }
        val updated = entity.copy(
            status = status.name,
            progress = progress,
            completedStepsJson = jsonArrayOf(completedSteps),
            pendingStepsJson = jsonArrayOf(pending),
            toolResultsJson = jsonArrayOf(toolResults),
            errorsJson = jsonArrayOf(errors),
            verificationSummary = verification,
            resultSummary = output.take(4000),
            requiresConfirmation = requiresConfirmation,
            updatedAt = now,
            completedAt = if (status.isTerminal) now else null
        )
        agentTaskDao.upsert(updated)
        updateAgentSnapshot(
            agentId = entity.agentId,
            status = status,
            currentTask = if (status.isTerminal) "" else entity.objective,
            progress = progress,
            taskId = if (status.isTerminal) null else entity.id,
            error = errors.lastOrNull(),
            completedAt = updated.completedAt
        )
        emitActivity(entity.agentId, entity.agentName, "${status.label}: ${verification.take(72)}", status, progress, entity.id)
        return SubtaskExecutionResult(entity.id, entity.agentName, status, output)
    }

    private suspend fun retrieveRelevantApprovedMemories(query: String, limit: Int): List<String> {
        val keywords = memoryRepository.extractKeywords(query).map { it.lowercase() }
        val approved = memoryRepository.getApprovedMemoriesSync()
        val matched = if (keywords.isEmpty()) {
            approved.take(limit)
        } else {
            approved.filter { entry ->
                val text = "${entry.category} ${entry.keyLabel} ${memoryRepository.decryptMemoryValue(entry)}".lowercase()
                keywords.any { kw -> kw in text }
            }.take(limit)
        }
        return matched.map { entry ->
            "[${entry.category}] ${entry.keyLabel}: ${memoryRepository.decryptMemoryValue(entry)}"
        }
    }

    private suspend fun callAgentModel(
        agent: AgentDefinition,
        objective: String,
        contextNotes: String,
        providerStates: List<ProviderRuntimeState>,
        apiKeysByProvider: Map<String, String>,
        mode: ResponseOrchestrationMode
    ): String {
        val enrichedPrompt = buildString {
            appendLine("[Agent Role: ${agent.name} — ${agent.role}]")
            appendLine("Personality: ${agent.personality}")
            if (agent.instructions.isNotBlank()) appendLine("Instructions: ${agent.instructions}")
            appendLine("Safety: Be honest about capabilities and limits. Never fabricate completed device actions or fake web links. No Windows/PC control.")
            if (contextNotes.isNotBlank()) {
                appendLine()
                appendLine("Verified Context:")
                appendLine(contextNotes)
            }
            appendLine()
            appendLine("User Task: $objective")
        }
        val effectiveMode = if (agent.id == BuiltInAgents.ID_RESEARCH && mode == ResponseOrchestrationMode.FAST) {
            ResponseOrchestrationMode.DEEP_RESEARCH
        } else mode

        val (text, _) = multiProviderEngine.executeOrchestratedChat(
            mode = effectiveMode,
            userMessage = enrichedPrompt,
            userName = "Arman",
            preferredLanguage = "auto",
            historyPairs = emptyList(),
            approvedMemories = if (agent.allowMemoryAccess) retrieveRelevantApprovedMemories(objective, 4) else emptyList(),
            availableStates = providerStates,
            apiKeysByProvider = apiKeysByProvider,
            defaultProviderId = agent.preferredProviderId,
            speedMode = "balanced",
            preferredGeminiModel = com.example.data.ai.NyvoraAiClient.PRIMARY_MODEL,
            communicationStyle = "balanced",
            humorLevel = 0.25f,
            emotionIntensity = 0.45f,
            responseLength = "balanced",
            onChunk = {}
        )
        return text
    }

    fun clearActivityFeed() {
        _activityFeed.value = emptyList()
    }

    suspend fun saveCustomAgent(definition: AgentDefinition): Long =
        customAgentDao.upsert(definition.toCustomEntity())

    suspend fun duplicateCustomAgent(entity: CustomAgentEntity): Long {
        val now = System.currentTimeMillis()
        return customAgentDao.upsert(
            entity.copy(
                id = 0L,
                syncId = UUID.randomUUID().toString(),
                name = "${entity.name} (Copy)",
                createdAt = now,
                updatedAt = now
            )
        )
    }

    suspend fun toggleCustomAgentEnabled(entity: CustomAgentEntity, enabled: Boolean) {
        customAgentDao.upsert(entity.copy(isEnabled = enabled, updatedAt = System.currentTimeMillis()))
    }

    suspend fun deleteCustomAgent(id: Long) {
        customAgentDao.deleteById(id)
    }

    fun cancelTask(taskId: Long) {
        runningJobs[taskId]?.cancel()
        pausedTaskIds.remove(taskId)
        scope.launch {
            agentTaskDao.getById(taskId)?.let { existing ->
                if (!AgentStatus.fromStored(existing.status).isTerminal) {
                    agentTaskDao.upsert(
                        existing.copy(
                            status = AgentStatus.CANCELLED.name,
                            verificationSummary = "Cancelled by user.",
                            updatedAt = System.currentTimeMillis(),
                            completedAt = System.currentTimeMillis()
                        )
                    )
                    updateAgentSnapshot(existing.agentId, AgentStatus.CANCELLED, "", 0f, null)
                }
            }
        }
    }

    fun pauseTask(taskId: Long) {
        pausedTaskIds.add(taskId)
        scope.launch {
            agentTaskDao.getById(taskId)?.let { existing ->
                if (!AgentStatus.fromStored(existing.status).isTerminal) {
                    agentTaskDao.upsert(
                        existing.copy(
                            status = AgentStatus.PAUSED.name,
                            updatedAt = System.currentTimeMillis()
                        )
                    )
                    updateAgentSnapshot(existing.agentId, AgentStatus.PAUSED, existing.objective, existing.progress, taskId)
                    emitActivity(existing.agentId, existing.agentName, "Paused task.", AgentStatus.PAUSED, existing.progress, taskId)
                }
            }
        }
    }

    suspend fun getResumableTasks(): List<AgentTaskEntity> = agentTaskDao.getResumableTasks()

    private suspend fun updateProgress(
        entity: AgentTaskEntity,
        progress: Float,
        completed: List<String>,
        all: List<String>,
        tools: List<String>
    ) {
        agentTaskDao.upsert(
            entity.copy(
                progress = progress,
                completedStepsJson = jsonArrayOf(completed),
                pendingStepsJson = jsonArrayOf(all.filterNot { it in completed }),
                toolResultsJson = jsonArrayOf(tools),
                updatedAt = System.currentTimeMillis()
            )
        )
    }

    private fun updateAgentSnapshot(
        agentId: String,
        status: AgentStatus,
        currentTask: String,
        progress: Float,
        taskId: Long?,
        error: String? = null,
        completedAt: Long? = null
    ) {
        val current = _agentStatuses.value.toMutableMap()
        current[agentId] = AgentRuntimeSnapshot(
            agentId = agentId,
            status = status,
            currentTask = currentTask,
            progress = progress,
            activeTaskId = taskId,
            lastError = error,
            lastCompletedAt = completedAt ?: current[agentId]?.lastCompletedAt
        )
        _agentStatuses.value = current
    }

    private fun emitActivity(
        agentId: String,
        agentName: String,
        message: String,
        status: AgentStatus,
        progress: Float,
        taskId: Long = 0L
    ) {
        val event = AgentActivityEvent(
            taskId = taskId,
            agentId = agentId,
            agentName = agentName,
            message = message,
            status = status,
            progress = progress
        )
        _activityFeed.value = (listOf(event) + _activityFeed.value).take(40)
    }

    private fun buildStepList(agentId: String): List<String> = when (agentId) {
        BuiltInAgents.ID_RESEARCH -> listOf("Gather scoped context", "Search & compare sources", "Verify & synthesize report")
        BuiltInAgents.ID_SECURITY -> listOf("Check permission scope", "Run live device audit", "Summarize defensive recommendations")
        BuiltInAgents.ID_COMMUNICATION -> listOf("Read relevant context", "Prepare draft", "Await user send confirmation")
        BuiltInAgents.ID_ANDROID -> listOf("Validate Android permissions", "Execute supported action", "Confirm outcome")
        else -> listOf("Gather scoped context", "Execute agent analysis", "Verify result")
    }

    private suspend fun AgentTaskDao.insertAndReturn(task: AgentTaskEntity): Long = upsert(task)

    private fun jsonArrayOf(items: List<String>): String = JSONArray(items).toString()

    private suspend fun coroutineContextJob(): Job? = kotlin.coroutines.coroutineContext[Job]
}
