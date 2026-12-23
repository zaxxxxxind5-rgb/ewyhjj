package com.example.features.main

import android.app.Application
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.android.accessibility.AccessibilityBridge
import com.example.android.accessibility.AccessibilityStatusReport
import com.example.android.device.DeviceTelemetry
import com.example.android.foreground.NyvoraAssistantService
import com.example.android.overlay.FloatingAssistantService
import com.example.android.privilege.PrivilegeCapabilities
import com.example.android.privilege.PrivilegeLogEntry
import com.example.android.privilege.PrivilegeMode
import com.example.android.privilege.PrivilegedActionId
import com.example.android.projection.ScreenCaptureCoordinator
import com.example.android.projection.ScreenCaptureService
import com.example.android.projection.ScreenCaptureState
import com.example.android.tutorial.TutorialActionType
import com.example.android.tutorial.TutorialCommandSafetyVerdict
import com.example.android.tutorial.TutorialConfiguratorUiState
import com.example.android.tutorial.TutorialExecutionLogEntry
import com.example.android.tutorial.TutorialStepCompatibility
import com.example.android.tutorial.TutorialStepExecutionStatus
import com.example.android.tutorial.TutorialWorkflowPhase
import com.example.android.tutorial.VideoIngestionResult
import com.example.android.tutorial.VideoTutorialExtractor
import com.example.core.cloud.AuthResultState
import com.example.core.cloud.CloudSyncState
import com.example.core.cloud.GoogleAccountSnapshot
import com.example.core.common.ChatGptExportImporter
import com.example.core.common.ConversationalTone
import com.example.core.common.ConversationToneAnalyzer
import com.example.core.common.LanguageHelper
import com.example.core.common.MemoryCatalog
import com.example.core.common.MemoryRetrievalEngine
import com.example.core.common.MemorySuggestion
import com.example.core.common.NaturalLanguagePersonalParser
import com.example.core.common.ParsedPersonalIntent
import com.example.core.database.AgentTaskEntity
import com.example.core.database.ApiUsageRecordEntity
import com.example.core.database.ConversationMessageEntity
import com.example.core.database.CustomAgentEntity
import com.example.core.database.DownloadRecordEntity
import com.example.core.database.HistorySearchResult
import com.example.core.database.MemoryEntryEntity
import com.example.core.database.MemorySummaryEntity
import com.example.core.database.NoteEntity
import com.example.core.database.ReminderEntity
import com.example.core.database.RoutineEntity
import com.example.core.database.TaskHistoryEntity
import com.example.core.database.VisualMemoryEntity
import com.example.core.media.MediaLoadOutcome
import com.example.core.media.PendingChatAttachment
import com.example.core.permissions.PermissionSnapshot
import com.example.core.security.AppSecurityManager
import com.example.data.ai.MultiProviderCatalog
import com.example.data.ai.ProviderApiFormat
import com.example.data.ai.ProviderRuntimeState
import com.example.data.ai.ResponseIntelligenceMeta
import com.example.data.ai.ResponseOrchestrationMode
import com.example.data.preferences.NyvoraUserSettings
import com.example.domain.agent.AgentRuntimeHub
import com.example.domain.agent.NyvoraAgentContainer
import com.example.domain.agents.AgentActivityEvent
import com.example.domain.agents.AgentDefinition
import com.example.domain.agents.AgentRuntimeSnapshot
import com.example.domain.agents.BuiltInAgents
import com.example.domain.agents.OrchestrationOutcome
import com.example.domain.orchestration.SpecialistAgentSpec
import com.example.domain.orchestration.WorkspaceRunSnapshot
import com.example.domain.models.ActiveTaskState
import com.example.domain.models.AiTimingMetrics
import com.example.domain.models.InstalledAppCapability
import com.example.domain.models.ScreenObservationSnapshot
import com.example.ui.components.AvatarLandmarkConfig
import android.media.MediaPlayer
import com.example.voice.AvatarExpression
import com.example.voice.AvatarVisualState
import com.example.voice.VoiceRecorderUiState
import com.example.voice.VoiceSessionState
import com.example.voice.cloning.AudioSampleValidationResult
import com.example.voice.cloning.AudioSampleValidator
import com.example.voice.cloning.CustomVoiceProfile
import com.example.voice.cloning.CustomVoiceProviderRegistry
import com.example.voice.cloning.CustomVoiceSettingsSnapshot
import com.example.voice.cloning.VoiceCloneUiPhase
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

class NyvoraViewModel(application: Application) : AndroidViewModel(application) {
    private val appContext = application.applicationContext
    private val container = NyvoraAgentContainer.getInstance(appContext)
    private val db = container.db
    val prefsRepo = container.prefsRepo
    val permissionMonitor = container.permissionMonitor
    val cryptoManager = container.cryptoManager
    val memoryRepository = container.memoryRepository
    val personalRepository = container.personalRepository
    val reminderScheduler = container.reminderScheduler
    val appSecurityManager = container.appSecurityManager
    val capabilityRegistry = container.capabilityRegistry
    val appCatalog = container.appCatalog
    val mediaControl = container.mediaControl
    val communicationManager = container.communicationManager
    val browserManager = container.browserManager
    val deviceControl = container.deviceControl
    val privilegeManager = container.privilegeManager
    val wirelessAdbManager = container.wirelessAdbManager
    val tutorialExtractor = container.tutorialExtractor
    val tutorialPlanner = container.tutorialPlanner
    val fileManager = container.fileManager
    val chatMediaManager = container.chatMediaManager
    val aiClient = container.aiClient
    val researchEngine = container.researchEngine
    val multiProviderEngine = container.multiProviderEngine
    val lipSyncController = container.lipSyncController
    val voiceEngine = container.voiceEngine
    val voiceNoteRecorder = container.voiceNoteRecorder
    val customVoiceRepository = container.customVoiceRepository
    val orchestrator = container.orchestrator
    val googleAuthManager = container.googleAuthManager
    val cloudSyncRepository = container.cloudSyncRepository
    val multiAgentOrchestrator = container.multiAgentOrchestrator
    val universalEngine = container.universalEngine
    val specialistRegistry = container.specialistRegistry

    val activeWorkspaceRun: StateFlow<WorkspaceRunSnapshot?> = universalEngine.activeRun
    val workspaceRunHistory: StateFlow<List<WorkspaceRunSnapshot>> = universalEngine.runHistory
    val recoverableWorkspaceRuns: StateFlow<List<WorkspaceRunSnapshot>> = universalEngine.recoverableRuns
    val workspaceError: StateFlow<String?> = universalEngine.workspaceError

    val customVoiceSnapshot: StateFlow<CustomVoiceSettingsSnapshot> = customVoiceRepository.snapshotFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, CustomVoiceSettingsSnapshot())

    private val _customVoicePhase = MutableStateFlow<VoiceCloneUiPhase>(VoiceCloneUiPhase.Idle)
    val customVoicePhase: StateFlow<VoiceCloneUiPhase> = _customVoicePhase.asStateFlow()

    private val _customVoiceKeyStatus = MutableStateFlow<String?>(null)
    val customVoiceKeyStatus: StateFlow<String?> = _customVoiceKeyStatus.asStateFlow()

    private val _customVoiceSampleFile = MutableStateFlow<File?>(null)
    val customVoiceSampleFile: StateFlow<File?> = _customVoiceSampleFile.asStateFlow()

    private val _customVoiceSampleValidation = MutableStateFlow<AudioSampleValidationResult?>(null)
    val customVoiceSampleValidation: StateFlow<AudioSampleValidationResult?> = _customVoiceSampleValidation.asStateFlow()

    private val _customVoicePreviewPlaying = MutableStateFlow(false)
    val customVoicePreviewPlaying: StateFlow<Boolean> = _customVoicePreviewPlaying.asStateFlow()

    private val _customVoiceConsentConfirmed = MutableStateFlow(false)
    val customVoiceConsentConfirmed: StateFlow<Boolean> = _customVoiceConsentConfirmed.asStateFlow()

    private val _customVoicePendingProfile = MutableStateFlow<CustomVoiceProfile?>(null)
    val customVoicePendingProfile: StateFlow<CustomVoiceProfile?> = _customVoicePendingProfile.asStateFlow()

    private val _customVoiceRemoveNoise = MutableStateFlow(true)
    val customVoiceRemoveNoise: StateFlow<Boolean> = _customVoiceRemoveNoise.asStateFlow()

    private var samplePreviewPlayer: MediaPlayer? = null

    val googleAccount: StateFlow<GoogleAccountSnapshot?> = googleAuthManager.currentAccount
    val googleAuthState: StateFlow<AuthResultState> = googleAuthManager.authState
    val cloudSyncState: StateFlow<CloudSyncState> = cloudSyncRepository.syncState

    val customAgentEntities: StateFlow<List<CustomAgentEntity>> = db.customAgentDao()
        .observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val allAgents: StateFlow<List<AgentDefinition>> = multiAgentOrchestrator.customAgentsFlow
        .map { custom -> BuiltInAgents.all + custom }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), BuiltInAgents.all)

    val agentStatuses: StateFlow<Map<String, AgentRuntimeSnapshot>> = multiAgentOrchestrator.agentStatuses
    val agentActivityFeed: StateFlow<List<AgentActivityEvent>> = multiAgentOrchestrator.activityFeed

    val agentTasks: StateFlow<List<AgentTaskEntity>> = multiAgentOrchestrator.taskHistoryFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val resumableAgentTasks: StateFlow<List<AgentTaskEntity>> = agentTasks
        .map { list -> list.filter { it.status in listOf("WORKING", "PAUSED", "WAITING", "WAITING_PERMISSION") } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _lastOrchestrationOutcome = MutableStateFlow<OrchestrationOutcome?>(null)
    val lastOrchestrationOutcome: StateFlow<OrchestrationOutcome?> = _lastOrchestrationOutcome.asStateFlow()

    private val _agentFeedback = MutableStateFlow<String?>(null)
    val agentFeedback: StateFlow<String?> = _agentFeedback.asStateFlow()

    private val _cloudFeedback = MutableStateFlow<String?>(null)
    val cloudFeedback: StateFlow<String?> = _cloudFeedback.asStateFlow()

    private val sessionId = container.sessionId

    val settings: StateFlow<NyvoraUserSettings> = prefsRepo.settingsFlow.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5000),
        NyvoraUserSettings()
    )

    val permissions: StateFlow<PermissionSnapshot> = permissionMonitor.snapshot
    val voiceState: StateFlow<VoiceSessionState> = voiceEngine.voiceState
    val avatarState: StateFlow<AvatarVisualState> = lipSyncController.state
    val activeTask: StateFlow<ActiveTaskState> = AgentRuntimeHub.activeTask
    val overlayRunning: StateFlow<Boolean> = AgentRuntimeHub.overlayRunning
    val accessibilityConnected: StateFlow<Boolean> = AccessibilityBridge.isConnected
    val accessibilityStatus: StateFlow<AccessibilityStatusReport> = AccessibilityBridge.statusReport
    val screenObservation: StateFlow<ScreenObservationSnapshot> = AccessibilityBridge.latestObservation
    val screenCapture: StateFlow<ScreenCaptureState> = ScreenCaptureCoordinator.state
    val latestInstalledApp: StateFlow<InstalledAppCapability?> = appCatalog.latestInstalledApp
    val timingMetrics: StateFlow<AiTimingMetrics?> = AgentRuntimeHub.lastTimingMetrics

    val privilegeCapabilities: StateFlow<PrivilegeCapabilities> = privilegeManager.capabilities
    val privilegeLogs: StateFlow<List<PrivilegeLogEntry>> = privilegeManager.logs
    val wirelessAdbState = wirelessAdbManager.state

    val chatMessages: StateFlow<List<ConversationMessageEntity>> = memoryRepository
        .observeAllMessages()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val memories: StateFlow<List<MemoryEntryEntity>> = memoryRepository
        .observeAllMemories()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val memorySummaries: StateFlow<List<MemorySummaryEntity>> = memoryRepository
        .observeSummaries()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val taskHistory: StateFlow<List<TaskHistoryEntity>> = memoryRepository
        .observeAllTasks()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val apiUsage: StateFlow<List<ApiUsageRecordEntity>> = db.apiUsageDao()
        .observeRecentUsage()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val routines: StateFlow<List<RoutineEntity>> = db.routineDao()
        .observeAllRoutines()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val downloads: StateFlow<List<DownloadRecordEntity>> = db.downloadDao()
        .observeDownloads()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val notes: StateFlow<List<NoteEntity>> = personalRepository
        .observeNotes()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val reminders: StateFlow<List<ReminderEntity>> = personalRepository
        .observeActiveReminders()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val visualMemories: StateFlow<List<VisualMemoryEntity>> = personalRepository
        .observeVisualMemories()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _visualLensState = MutableStateFlow(VisualLensUiState())
    val visualLensState: StateFlow<VisualLensUiState> = _visualLensState.asStateFlow()

    val installedApps: StateFlow<List<InstalledAppCapability>> = appCatalog.appsFlow

    private val _safFiles = MutableStateFlow<List<com.example.android.files.SafDocumentItem>>(emptyList())
    val safFiles: StateFlow<List<com.example.android.files.SafDocumentItem>> = _safFiles.asStateFlow()

    private val _deviceTelemetry = MutableStateFlow(deviceControl.readTelemetry())
    val deviceTelemetry: StateFlow<DeviceTelemetry> = _deviceTelemetry.asStateFlow()

    private val _streamingChatText = MutableStateFlow<String?>(null)
    val streamingChatText: StateFlow<String?> = _streamingChatText.asStateFlow()

    private val _chatError = MutableStateFlow<String?>(null)
    val chatError: StateFlow<String?> = _chatError.asStateFlow()

    private val _isChatBusy = MutableStateFlow(false)
    val isChatBusy: StateFlow<Boolean> = _isChatBusy.asStateFlow()

    private val _chatAttachedBitmap = MutableStateFlow<Bitmap?>(null)
    val chatAttachedBitmap: StateFlow<Bitmap?> = _chatAttachedBitmap.asStateFlow()

    private val _pendingAttachments = MutableStateFlow<List<PendingChatAttachment>>(emptyList())
    val pendingAttachments: StateFlow<List<PendingChatAttachment>> = _pendingAttachments.asStateFlow()

    val voiceRecorderState: StateFlow<VoiceRecorderUiState> = voiceNoteRecorder.state

    private var pendingScreenshotAutoAttach = false

    private val _pendingMemorySuggestion = MutableStateFlow<MemorySuggestion?>(null)
    val pendingMemorySuggestion: StateFlow<MemorySuggestion?> = _pendingMemorySuggestion.asStateFlow()

    private val _memoryFeedback = MutableStateFlow<String?>(null)
    val memoryFeedback: StateFlow<String?> = _memoryFeedback.asStateFlow()

    private val _memorySuccessNotice = MutableStateFlow<String?>(null)
    val memorySuccessNotice: StateFlow<String?> = _memorySuccessNotice.asStateFlow()

    private val _historySearchResult = MutableStateFlow<HistorySearchResult?>(null)
    val historySearchResult: StateFlow<HistorySearchResult?> = _historySearchResult.asStateFlow()

    private val _pendingContinuableWork = MutableStateFlow<String?>(null)
    val pendingContinuableWork: StateFlow<String?> = _pendingContinuableWork.asStateFlow()

    private val _lastDetectedTone = MutableStateFlow(ConversationalTone.NEUTRAL)
    val lastDetectedTone: StateFlow<ConversationalTone> = _lastDetectedTone.asStateFlow()

    private val _assistantServiceRunning = MutableStateFlow(NyvoraAssistantService.isServiceRunning)
    val assistantServiceRunning: StateFlow<Boolean> = _assistantServiceRunning.asStateFlow()

    private val _tutorialState = MutableStateFlow(
        TutorialConfiguratorUiState(compatibilityReport = tutorialPlanner.evaluateDeviceCompatibility())
    )
    val tutorialState: StateFlow<TutorialConfiguratorUiState> = _tutorialState.asStateFlow()

    private val _navigateToTutorialSignal = MutableStateFlow<Long?>(null)
    val navigateToTutorialSignal: StateFlow<Long?> = _navigateToTutorialSignal.asStateFlow()

    private val _providerStates = MutableStateFlow(
        MultiProviderCatalog.allProviders.map { spec ->
            ProviderRuntimeState(
                spec = spec,
                hasKeyConfigured = spec.apiFormat == ProviderApiFormat.FIREBASE_GEMINI,
                isEnabled = spec.apiFormat == ProviderApiFormat.FIREBASE_GEMINI,
                isTestedConnected = spec.apiFormat == ProviderApiFormat.FIREBASE_GEMINI
            )
        }
    )
    val providerStates: StateFlow<List<ProviderRuntimeState>> = _providerStates.asStateFlow()

    private val _testingProviderIds = MutableStateFlow<Set<String>>(emptySet())
    val testingProviderIds: StateFlow<Set<String>> = _testingProviderIds.asStateFlow()

    private val _lastResponseMeta = MutableStateFlow<ResponseIntelligenceMeta?>(null)
    val lastResponseMeta: StateFlow<ResponseIntelligenceMeta?> = _lastResponseMeta.asStateFlow()

    private val _landmarkConfig = MutableStateFlow(AvatarLandmarkConfig.DEFAULT)
    val landmarkConfig: StateFlow<AvatarLandmarkConfig> = _landmarkConfig.asStateFlow()

    private var activeChatJob: Job? = null
    private var activeTutorialJob: Job? = null

    init {
        refreshPermissionsAndTelemetry()
        refreshInstalledApps(forceRefresh = false)
        refreshAccessibleFiles("")
        viewModelScope.launch(Dispatchers.IO) {
            universalEngine.loadHistoryAndRecoverable()
        }

        voiceEngine.setInstructionBridge(
            onInstruction = { instruction ->
                orchestrator.startAutonomousTaskAndAwait(
                    userPrompt = instruction,
                    settings = settings.value,
                    onStatusSpeak = { _, _ -> }
                )
            },
            onTranscript = { input, output ->
                if (!input.isNullOrBlank()) {
                    viewModelScope.launch(Dispatchers.IO) {
                        memoryRepository.recordMessageAndVerify(
                            ConversationMessageEntity(
                                sessionId = sessionId,
                                role = "user",
                                content = input,
                                detectedLanguage = LanguageHelper.detectLanguage(input).code,
                                inputSource = "gemini_live"
                            )
                        )
                    }
                }
                if (!output.isNullOrBlank()) {
                    val liveTone = ConversationToneAnalyzer.analyzeResponseContext(
                        userInput = input.orEmpty(),
                        assistantReply = output,
                        emotionIntensity = settings.value.emotionIntensity,
                        humorLevel = settings.value.humorLevel
                    )
                    lipSyncController.setSuggestedExpressionFromTone(liveTone.tone, liveTone.suggestedAvatarExpression)
                    voiceEngine.setContextualProsody(
                        liveTone.speechRateMultiplier,
                        liveTone.pitchMultiplier,
                        liveTone.pauseAfterSentenceMs
                    )
                    viewModelScope.launch(Dispatchers.IO) {
                        memoryRepository.recordMessageAndVerify(
                            ConversationMessageEntity(
                                sessionId = sessionId,
                                role = "assistant",
                                content = output,
                                inputSource = "gemini_live"
                            )
                        )
                        memoryRepository.refreshSessionSummary(sessionId)
                    }
                }
            }
        )

        viewModelScope.launch {
            AgentRuntimeHub.bubbleCommands.collectLatest { cmd ->
                submitTaskOrChat(cmd, runAsAgentTask = true, speakReply = true)
            }
        }

        voiceEngine.activeCustomVoiceLabel = {
            val snap = customVoiceSnapshot.value
            if (snap.isEnabled && snap.hasApiKeyConfigured) {
                snap.activeProfile?.name ?: snap.profiles.firstOrNull()?.name
            } else {
                null
            }
        }
        voiceEngine.customVoiceSynthesizer = { text, languageCode, speed, agentId ->
            val snap = customVoiceRepository.snapshotFlow.first()
            val profile = customVoiceRepository.resolveProfileForAgent(snap, agentId)
            if (profile == null) {
                Result.failure(IllegalStateException("Custom voice is disabled or no profile is selected."))
            } else {
                val apiKey = customVoiceRepository.getDecryptedApiKey(profile.providerId)
                if (apiKey.isBlank()) {
                    Result.failure(IllegalStateException("No API key saved for ${profile.providerId}."))
                } else {
                    val provider = CustomVoiceProviderRegistry.findById(profile.providerId)
                    provider.synthesizeSpeech(
                        apiKey = apiKey,
                        voiceId = profile.providerVoiceId,
                        text = text,
                        languageCode = languageCode,
                        speed = speed
                    )
                }
            }
        }

        viewModelScope.launch {
            settings.collectLatest { st ->
                voiceEngine.setVoiceParameters(
                    speed = st.speechSpeed,
                    pitch = st.voicePitch,
                    style = st.voiceStyle,
                    emotionLevel = st.emotionIntensity
                )
                voiceEngine.setOutputVolume(st.ttsVolume)
                val privMode = when (st.preferredPrivilegeMode) {
                    "adb" -> PrivilegeMode.ADB
                    "root" -> PrivilegeMode.ROOT
                    else -> PrivilegeMode.NORMAL
                }
                privilegeManager.refreshCapabilities(selectedMode = privMode)
                syncProviderStatesFromSettings(st)
                if (st.avatarLandmarksCompact.isNotBlank()) {
                    _landmarkConfig.value = AvatarLandmarkConfig.deserializeCompact(st.avatarLandmarksCompact)
                } else {
                    _landmarkConfig.value = AvatarLandmarkConfig.DEFAULT
                }
            }
        }

        viewModelScope.launch {
            screenCapture.collectLatest { cap ->
                if (pendingScreenshotAutoAttach && cap.isActive && !cap.isPaused) {
                    val bmp = ScreenCaptureCoordinator.getSafeSnapshotBitmap()
                    if (bmp != null) {
                        pendingScreenshotAutoAttach = false
                        attachScreenBitmapDirectly(bmp, "Shared Screen Frame")
                    }
                }
            }
        }

        // Surface interrupted/unfinished tasks safely on app startup (never silently re-run side effects)
        viewModelScope.launch(Dispatchers.IO) {
            if (!AgentRuntimeHub.activeTask.value.isRunning) {
                val unfinished = db.taskHistoryDao().findLatestUnfinishedTask()
                if (unfinished != null && unfinished.userPrompt.isNotBlank() && _pendingContinuableWork.value == null) {
                    _pendingContinuableWork.value = unfinished.userPrompt
                }
            }
        }
    }

    fun refreshPermissionsAndTelemetry() {
        AccessibilityBridge.evaluateSystemStatus(appContext)
        permissionMonitor.refresh(screenCaptureActive = screenCapture.value.isActive)
        _deviceTelemetry.value = deviceControl.readTelemetry()
        _assistantServiceRunning.value = NyvoraAssistantService.isServiceRunning
        privilegeManager.refreshCapabilities()
        _tutorialState.value = _tutorialState.value.copy(
            compatibilityReport = tutorialPlanner.evaluateDeviceCompatibility()
        )
        if (AccessibilityBridge.isConnected.value) {
            AccessibilityBridge.refreshObservation(screenCapture.value.isActive)
        }
        refreshInstalledApps(forceRefresh = true)
    }

    fun refreshInstalledApps(forceRefresh: Boolean = true) {
        viewModelScope.launch {
            appCatalog.discoverInstalledApps(forceRefresh = forceRefresh)
        }
    }

    fun refreshAccessibleFiles(query: String) {
        viewModelScope.launch {
            _safFiles.value = fileManager.searchAccessibleFiles(query)
        }
    }

    fun addSafTreeUri(uri: Uri) {
        runCatching {
            appContext.contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            )
        }.onFailure {
            runCatching {
                appContext.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
        }
        refreshPermissionsAndTelemetry()
        refreshAccessibleFiles("")
    }

    private fun syncLegacyAttachedBitmap(list: List<PendingChatAttachment>) {
        val firstBitmap = list.firstNotNullOfOrNull { att ->
            when (att) {
                is PendingChatAttachment.Screenshot -> att.bitmap
                is PendingChatAttachment.Photos -> att.items.firstOrNull()?.bitmap
                is PendingChatAttachment.Video -> att.keyframes.firstOrNull()
                else -> null
            }
        }
        _chatAttachedBitmap.value = firstBitmap
    }

    private fun appendAttachment(att: PendingChatAttachment) {
        val updated = (_pendingAttachments.value + att).takeLast(6)
        _pendingAttachments.value = updated
        syncLegacyAttachedBitmap(updated)
        _chatError.value = null
    }

    fun removePendingAttachment(attachmentId: String) {
        val updated = _pendingAttachments.value.filterNot { it.id == attachmentId }
        _pendingAttachments.value = updated
        syncLegacyAttachedBitmap(updated)
    }

    fun clearAllPendingAttachments() {
        _pendingAttachments.value = emptyList()
        _chatAttachedBitmap.value = null
    }

    fun attachScreenBitmapDirectly(bitmap: Bitmap, label: String = "Screenshot") {
        val scaled = chatMediaManager.scaleBitmap(bitmap, 1280)
        appendAttachment(
            PendingChatAttachment.Screenshot(
                label = label,
                bitmap = scaled,
                sourceNote = if (screenCapture.value.isActive) "MediaProjection capture" else "Screen snapshot"
            )
        )
    }

    fun requestChatScreenshotAttachment(onRequestScreenShareConsent: () -> Unit): Boolean {
        val live = ScreenCaptureCoordinator.getSafeSnapshotBitmap()
        if (live != null) {
            attachScreenBitmapDirectly(live, "Captured Screen")
            return true
        }
        pendingScreenshotAutoAttach = true
        onRequestScreenShareConsent()
        return false
    }

    fun attachChatImageFromUri(uri: Uri) {
        attachChatPhotosFromUris(listOf(uri))
    }

    fun attachChatPhotosFromUris(uris: List<Uri>) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            when (val outcome = withContext(Dispatchers.IO) { chatMediaManager.loadPhotos(uris) }) {
                is MediaLoadOutcome.Success -> appendAttachment(outcome.value)
                is MediaLoadOutcome.Error -> _chatError.value = outcome.message
            }
        }
    }

    fun attachChatDocumentFromUri(uri: Uri) {
        viewModelScope.launch {
            when (val outcome = withContext(Dispatchers.IO) { chatMediaManager.loadDocument(uri) }) {
                is MediaLoadOutcome.Success -> appendAttachment(outcome.value)
                is MediaLoadOutcome.Error -> _chatError.value = outcome.message
            }
        }
    }

    fun attachChatVideoFromUri(uri: Uri) {
        viewModelScope.launch {
            when (val outcome = withContext(Dispatchers.IO) { chatMediaManager.loadVideo(uri) }) {
                is MediaLoadOutcome.Success -> appendAttachment(outcome.value)
                is MediaLoadOutcome.Error -> _chatError.value = outcome.message
            }
        }
    }

    fun attachChatAudioFromUri(uri: Uri) {
        viewModelScope.launch {
            when (val outcome = withContext(Dispatchers.IO) { chatMediaManager.loadAudioFile(uri) }) {
                is MediaLoadOutcome.Success -> appendAttachment(outcome.value)
                is MediaLoadOutcome.Error -> _chatError.value = outcome.message
            }
        }
    }

    fun startVoiceNoteRecording(): Boolean {
        return voiceNoteRecorder.startRecording {
            voiceEngine.stopMicrophoneInputOnly()
        }
    }

    fun pauseVoiceNoteRecording(): Boolean = voiceNoteRecorder.pauseRecording()

    fun resumeVoiceNoteRecording(): Boolean = voiceNoteRecorder.resumeRecording()

    fun stopVoiceNoteRecording(): Boolean {
        val file = voiceNoteRecorder.stopRecording()
        return file != null
    }

    fun toggleVoiceNotePreview(): Boolean = voiceNoteRecorder.togglePreviewPlayback()

    fun cancelAndDeleteVoiceNote() {
        voiceNoteRecorder.cancelAndDeleteRecording()
    }

    fun attachRecordedVoiceNote(sendImmediately: Boolean, promptText: String = "", speakReply: Boolean = false) {
        val consumed = voiceNoteRecorder.consumeRecordedFileForSending() ?: return
        val audioAttachment = chatMediaManager.createRecordedAudioAttachment(consumed.first, consumed.second)
        appendAttachment(audioAttachment)
        if (sendImmediately) {
            submitTaskOrChat(
                input = promptText,
                runAsAgentTask = false,
                speakReply = speakReply
            )
        }
    }

    fun clearAttachedChatImage() {
        clearAllPendingAttachments()
    }

    fun analyzeCurrentScreen(question: String = "What is on my screen right now?") {
        submitTaskOrChat(
            input = question,
            runAsAgentTask = true,
            speakReply = voiceState.value.continuousConversationEnabled
        )
    }

    fun submitTaskOrChat(
        input: String,
        runAsAgentTask: Boolean,
        speakReply: Boolean = false
    ) {
        val attachmentsSnapshot = _pendingAttachments.value
        val attached = _chatAttachedBitmap.value
        val hasAttachments = attachmentsSnapshot.isNotEmpty() || attached != null
        val text = input.trim().ifEmpty {
            when {
                attachmentsSnapshot.any { it is PendingChatAttachment.Audio } ->
                    "Listen to this attached audio / voice recording, transcribe the key points, and respond clearly."
                attachmentsSnapshot.any { it is PendingChatAttachment.Video } ->
                    "Inspect these video keyframes and metadata, describe what is happening, and help with my goal."
                attachmentsSnapshot.any { it is PendingChatAttachment.Document } ->
                    "Inspect the attached document and summarize or explain its contents."
                hasAttachments ->
                    "Please examine this attached screenshot/image, explain any errors or UI shown, and suggest what to do."
                else -> ""
            }
        }
        if (text.isEmpty()) return

        when (voiceEngine.classifyVoiceControlCommand(text)) {
            "stop_speaking" -> {
                voiceEngine.stopSpeaking()
                return
            }
            "stop_listening" -> {
                voiceEngine.stopMicrophoneInputOnly()
                return
            }
            "mute_mic" -> {
                voiceEngine.toggleMute(forceMute = true)
                return
            }
        }

        val detected = LanguageHelper.detectLanguage(text)
        val currentSettings = settings.value
        val toneAnalysis = ConversationToneAnalyzer.analyze(
            input = text,
            emotionIntensity = currentSettings.emotionIntensity,
            humorLevel = currentSettings.humorLevel
        )
        _lastDetectedTone.value = toneAnalysis.tone
        lipSyncController.setSuggestedExpressionFromTone(toneAnalysis.tone, toneAnalysis.suggestedAvatarExpression)
        voiceEngine.setContextualProsody(
            toneAnalysis.speechRateMultiplier,
            toneAnalysis.pitchMultiplier,
            toneAnalysis.pauseAfterSentenceMs
        )

        if (currentSettings.memoryEnabled && _pendingMemorySuggestion.value == null) {
            _pendingMemorySuggestion.value = MemoryCatalog.detectMemorySuggestion(text)
        }

        if (hasAttachments) {
            val attachmentSummaryLabel = if (attachmentsSnapshot.isNotEmpty()) {
                attachmentsSnapshot.joinToString(", ") { "${it.kind.label}: ${it.displayTitle}" }
            } else {
                "Image Attached"
            }
            clearAllPendingAttachments()
            viewModelScope.launch {
                persistUserMessageOrReport(
                    text = text,
                    langCode = detected.code,
                    inputSource = "multimodal",
                    attached = true,
                    attachmentBadge = attachmentSummaryLabel
                )
                sendChatMessage(
                    userText = text,
                    speakReply = speakReply,
                    attachedBitmap = attached,
                    attachments = attachmentsSnapshot
                )
            }
            return
        }

        if (MemoryRetrievalEngine.isDeveloperIdentityQuestion(text)) {
            viewModelScope.launch {
                persistUserMessageOrReport(text, detected.code, "text", attached = false)
                val identityReply = MemoryRetrievalEngine.DEVELOPER_IDENTITY_RESPONSE
                memoryRepository.recordMessageAndVerify(
                    ConversationMessageEntity(
                        sessionId = sessionId,
                        role = "assistant",
                        content = identityReply,
                        detectedLanguage = "en",
                        inputSource = "developer_identity"
                    )
                )
                lipSyncController.setExpression(AvatarExpression.HAPPY)
                if (speakReply) {
                    voiceEngine.speakWithFemaleFallbackTts(identityReply, "en")
                }
            }
            return
        }

        val explicitRemember = MemoryCatalog.parseExplicitRememberCommand(text)
        if (explicitRemember != null) {
            viewModelScope.launch {
                persistUserMessageOrReport(text, detected.code, "text", attached = false)
                if (!currentSettings.memoryEnabled) {
                    val disabledMsg = "Personal memory is currently turned off in Memory & Routines Settings, so I did not save that. Enable Personal Memory first if you want me to store it."
                    memoryRepository.recordMessageAndVerify(
                        ConversationMessageEntity(
                            sessionId = sessionId,
                            role = "assistant",
                            content = disabledMsg,
                            detectedLanguage = detected.code,
                            inputSource = "memory_policy"
                        )
                    )
                    lipSyncController.setExpression(AvatarExpression.CONCERNED)
                    if (speakReply) voiceEngine.speakWithFemaleFallbackTts(disabledMsg, detected.code)
                    return@launch
                }

                val saveResult = memoryRepository.handleExplicitRememberRequest(
                    request = explicitRemember,
                    sessionId = sessionId,
                    currentUserPrompt = text
                )
                saveResult.fold(
                    onSuccess = { verified ->
                        val plain = memoryRepository.decryptMemoryValue(verified)
                        val reply = "Saved and verified in persistent memory (${verified.category}): \"$plain\". It will stay available even after restarting the app."
                        memoryRepository.recordMessageAndVerify(
                            ConversationMessageEntity(
                                sessionId = sessionId,
                                role = "assistant",
                                content = reply,
                                detectedLanguage = detected.code,
                                inputSource = "memory_verified"
                            )
                        )
                        _memorySuccessNotice.value = "Verified saved: ${verified.keyLabel}"
                        lipSyncController.setExpression(AvatarExpression.HAPPY)
                        if (speakReply) voiceEngine.speakWithFemaleFallbackTts(reply, detected.code)
                    },
                    onFailure = { error ->
                        val failReply = "I could not save that to persistent memory: ${error.localizedMessage ?: "Database write verification failed."}"
                        memoryRepository.recordMessageAndVerify(
                            ConversationMessageEntity(
                                sessionId = sessionId,
                                role = "assistant",
                                content = failReply,
                                detectedLanguage = detected.code,
                                inputSource = "memory_error"
                            )
                        )
                        _memoryFeedback.value = error.localizedMessage
                        lipSyncController.setExpression(AvatarExpression.CONCERNED)
                        if (speakReply) voiceEngine.speakWithFemaleFallbackTts(failReply, detected.code)
                    }
                )
            }
            return
        }

        val personalIntent = NaturalLanguagePersonalParser.parse(text)
        if (personalIntent != null) {
            viewModelScope.launch {
                persistUserMessageOrReport(text, detected.code, "text", attached = false)
                val reply = handleParsedPersonalIntent(personalIntent)
                memoryRepository.recordMessageAndVerify(
                    ConversationMessageEntity(
                        sessionId = sessionId,
                        role = "assistant",
                        content = reply,
                        detectedLanguage = detected.code,
                        inputSource = "personal_intelligence"
                    )
                )
                lipSyncController.setExpression(AvatarExpression.HAPPY)
                if (speakReply) {
                    voiceEngine.speakWithFemaleFallbackTts(reply, detected.code)
                }
            }
            return
        }

        // Check ChatGPT-style history recall or "Continue the work I asked you to do previously"
        viewModelScope.launch {
            persistUserMessageOrReport(text, detected.code, "text", attached = false)

            val recall = memoryRepository.searchAndRecall(text)
            if (recall.isRecallIntent) {
                if (recall.isContinuationIntent && !recall.continuableWorkPrompt.isNullOrBlank()) {
                    _pendingContinuableWork.value = recall.continuableWorkPrompt
                }
                memoryRepository.recordMessageAndVerify(
                    ConversationMessageEntity(
                        sessionId = sessionId,
                        role = "assistant",
                        content = recall.formattedReply,
                        detectedLanguage = detected.code,
                        inputSource = "history_recall"
                    )
                )
                lipSyncController.setExpression(
                    if (recall.foundAnyMatch) AvatarExpression.EMPATHETIC else AvatarExpression.CONCERNED
                )
                if (speakReply) {
                    voiceEngine.speakWithFemaleFallbackTts(recall.formattedReply, detected.code)
                }
                return@launch
            }

            val tutorialUrlMatch = Regex("https?://\\S+", RegexOption.IGNORE_CASE).find(text)
            if (runAsAgentTask &&
                tutorialUrlMatch != null &&
                listOf("tutorial", "watch this", "youtube", "youtu.be", "configure", "developer option", "follow", "steps").any { it in text.lowercase() }
            ) {
                val url = tutorialUrlMatch.value.trimEnd('.', ',', ';', ')')
                val extractedGoal = text.replace(tutorialUrlMatch.value, "").trim()
                updateTutorialUrl(url)
                if (extractedGoal.isNotBlank()) updateTutorialGoal(extractedGoal)
                _navigateToTutorialSignal.value = System.currentTimeMillis()
                analyzeTutorialFromUrl()
                return@launch
            }

            val currentTask = AgentRuntimeHub.activeTask.value
            val effectiveAgentPrompt = if (
                runAsAgentTask &&
                (currentTask.phase == com.example.domain.models.AgentPhase.NEEDS_USER_INPUT ||
                    currentTask.phase == com.example.domain.models.AgentPhase.NEEDS_CLARIFICATION) &&
                !currentTask.clarificationQuestion.isNullOrBlank() &&
                currentTask.userPrompt.isNotBlank() &&
                text.split(Regex("\\s+")).size <= 5
            ) {
                resolveClarificationPrompt(currentTask.userPrompt, currentTask.clarificationQuestion, text)
            } else {
                text
            }

            if (runAsAgentTask && !MemoryRetrievalEngine.isPersonalProfileQuestion(text)) {
                if (text.trim().lowercase() in setOf("resume task", "continue task", "resume", "continue")) {
                    val resumed = orchestrator.resumeLastIncompleteTask(
                        settings = currentSettings,
                        onStatusSpeak = { msg, langCode ->
                            if (speakReply) voiceEngine.speakWithFemaleFallbackTts(msg, langCode)
                        },
                        onTaskFinished = { finalMsg ->
                            viewModelScope.launch {
                                memoryRepository.recordMessageAndVerify(
                                    ConversationMessageEntity(
                                        sessionId = sessionId,
                                        role = "assistant",
                                        content = finalMsg,
                                        detectedLanguage = detected.code,
                                        inputSource = "agent"
                                    )
                                )
                            }
                        }
                    )
                    if (resumed) return@launch
                }
                lipSyncController.setExpression(AvatarExpression.THINKING)
                orchestrator.startAutonomousTask(
                    userPrompt = effectiveAgentPrompt,
                    settings = currentSettings,
                    onStatusSpeak = { msg, langCode ->
                        if (speakReply) {
                            voiceEngine.speakWithFemaleFallbackTts(msg, langCode)
                        }
                    },
                    onTaskFinished = { finalMsg ->
                        viewModelScope.launch {
                            memoryRepository.recordMessageAndVerify(
                                ConversationMessageEntity(
                                    sessionId = sessionId,
                                    role = "assistant",
                                    content = finalMsg,
                                    detectedLanguage = detected.code,
                                    inputSource = "agent"
                                )
                            )
                            memoryRepository.refreshSessionSummary(sessionId, extraHighlight = "Task: ${text.take(80)} -> ${finalMsg.take(80)}")
                        }
                        val respTone = ConversationToneAnalyzer.analyzeResponseContext(
                            userInput = text,
                            assistantReply = finalMsg,
                            emotionIntensity = currentSettings.emotionIntensity,
                            humorLevel = currentSettings.humorLevel
                        )
                        _lastDetectedTone.value = respTone.tone
                        lipSyncController.setSuggestedExpressionFromTone(respTone.tone, respTone.suggestedAvatarExpression)
                        voiceEngine.setContextualProsody(
                            respTone.speechRateMultiplier,
                            respTone.pitchMultiplier,
                            respTone.pauseAfterSentenceMs
                        )
                        if (speakReply) {
                            voiceEngine.speakWithFemaleFallbackTts(finalMsg, detected.code)
                        }
                    }
                )
            } else {
                sendChatMessage(userText = text, speakReply = speakReply, attachedBitmap = null)
            }
        }
    }

    private suspend fun persistUserMessageOrReport(
        text: String,
        langCode: String,
        inputSource: String,
        attached: Boolean,
        attachmentBadge: String = "Image Attached"
    ) {
        val result = memoryRepository.recordMessageAndVerify(
            ConversationMessageEntity(
                sessionId = sessionId,
                role = "user",
                content = if (attached) "[$attachmentBadge] $text" else text,
                detectedLanguage = langCode,
                inputSource = inputSource
            )
        )
        result.onFailure { err ->
            Log.e("NyvoraViewModel", "Failed to persist message to Room", err)
            _chatError.value = "Warning: Failed to save message locally (${err.localizedMessage})."
        }
    }

    internal fun resolveClarificationPrompt(originalPrompt: String, question: String, answer: String): String {
        val cleanAnswer = answer.trim()
        return when {
            "person" in question.lowercase() -> originalPrompt
                .replace(Regex("\\b(?:him|her|them|that person|this person|that guy|that girl|someone|usko|unhein)\\b", RegexOption.IGNORE_CASE), cleanAnswer)
            "video" in question.lowercase() -> originalPrompt
                .replace(Regex("\\b(?:this|that|the)\\s+video\\b", RegexOption.IGNORE_CASE), cleanAnswer)
            "setting" in question.lowercase() -> originalPrompt
                .replace(Regex("\\b(?:this|that)\\s+setting\\b", RegexOption.IGNORE_CASE), cleanAnswer)
            "app" in question.lowercase() -> originalPrompt
                .replace(Regex("\\b(?:this|that)\\s+app\\b", RegexOption.IGNORE_CASE), cleanAnswer)
            else -> "$originalPrompt ($cleanAnswer)"
        }
    }

    fun continuePendingWork(asAgentTask: Boolean = true) {
        val work = _pendingContinuableWork.value ?: return
        _pendingContinuableWork.value = null
        submitTaskOrChat(work, runAsAgentTask = asAgentTask, speakReply = voiceState.value.continuousConversationEnabled)
    }

    fun dismissPendingContinuableWork() {
        _pendingContinuableWork.value = null
    }

    fun toggleSpeakChatMessage(messageId: Long, content: String, languageCode: String) {
        voiceEngine.toggleMessagePlayback(
            messageId = messageId,
            rawText = content,
            languageCode = languageCode
        )
    }

    private fun sendChatMessage(
        userText: String,
        speakReply: Boolean,
        attachedBitmap: Bitmap?,
        attachments: List<PendingChatAttachment> = emptyList()
    ) {
        activeChatJob?.cancel()
        activeChatJob = viewModelScope.launch {
            val st = settings.value
            val toneAnalysis = ConversationToneAnalyzer.analyze(
                input = userText,
                emotionIntensity = st.emotionIntensity,
                humorLevel = st.humorLevel
            )
            _lastDetectedTone.value = toneAnalysis.tone
            _isChatBusy.value = true
            _chatError.value = null
            _streamingChatText.value = ""
            lipSyncController.setExpression(AvatarExpression.THINKING)

            try {
                val requestStartMs = System.currentTimeMillis()
                val recentEntities = memoryRepository.getRecentMessagesChronological(24)
                val rawMemories = if (st.memoryEnabled) {
                    memoryRepository.getApprovedMemoriesSync()
                } else emptyList()

                if (attachedBitmap == null && attachments.isEmpty() && MemoryRetrievalEngine.isPersonalProfileQuestion(userText)) {
                    val summary = MemoryRetrievalEngine.buildPersonalProfileSummary(
                        userName = st.userName,
                        memories = rawMemories,
                        recentMessages = recentEntities,
                        cryptoManager = cryptoManager
                    )
                    val totalMs = (System.currentTimeMillis() - requestStartMs).coerceAtLeast(1L)
                    AgentRuntimeHub.updateTimingMetrics(
                        AiTimingMetrics(
                            routeMode = "memory_profile_summary",
                            aiRequestStartedAtMs = requestStartMs,
                            speechRecognitionMs = voiceState.value.lastSttLatencyMs,
                            firstTokenMs = totalMs,
                            firstAudioMs = voiceState.value.lastFirstAudioMs,
                            totalResponseMs = totalMs
                        )
                    )
                    _streamingChatText.value = null
                    val lang = LanguageHelper.detectLanguage(summary).code
                    memoryRepository.recordMessageAndVerify(
                        ConversationMessageEntity(
                            sessionId = sessionId,
                            role = "assistant",
                            content = summary,
                            detectedLanguage = lang,
                            inputSource = "memory_summary"
                        )
                    )
                    lipSyncController.setExpression(AvatarExpression.EMPATHETIC)
                    if (speakReply) {
                        voiceEngine.speakWithFemaleFallbackTts(summary, lang)
                    }
                    return@launch
                }

                val recentPairs = recentEntities.map { it.role to it.content }
                val approvedMems = if (st.memoryEnabled) {
                    MemoryRetrievalEngine.scoreAndRetrieve(
                        query = userText,
                        memories = rawMemories,
                        cryptoManager = cryptoManager,
                        limit = 12
                    ).map { ranked ->
                        "[${ranked.entry.category}] ${ranked.entry.keyLabel}: ${ranked.decryptedValue}"
                    }
                } else emptyList()

                // Prepare all multimodal parts cleanly off main thread
                val bitmaps = mutableListOf<Bitmap>()
                val docBlocks = mutableListOf<String>()
                val inlineParts = mutableListOf<Pair<ByteArray, String>>()

                withContext(Dispatchers.IO) {
                    attachments.forEach { att ->
                        when (att) {
                            is PendingChatAttachment.Screenshot -> bitmaps += att.bitmap
                            is PendingChatAttachment.Photos -> att.items.forEach { bitmaps += it.bitmap }
                            is PendingChatAttachment.Video -> {
                                att.keyframes.forEach { bitmaps += it }
                                docBlocks += "Video File: ${att.displayName} (${att.subtitle})"
                            }
                            is PendingChatAttachment.Document -> {
                                docBlocks += "Document: ${att.displayName} (${att.subtitle})\n${att.extractedTextPreview}"
                                att.inlinePdfBytes?.let { pdf -> inlineParts += (pdf to att.mimeType) }
                            }
                            is PendingChatAttachment.Audio -> {
                                val audioData = chatMediaManager.readAudioBytes(att)
                                if (audioData != null) {
                                    inlineParts += audioData
                                    docBlocks += "Audio Attachment: ${att.displayName} (${att.subtitle})"
                                } else {
                                    docBlocks += "Audio Attachment (metadata only — exceeded 8 MB inline limit): ${att.displayName} (${att.subtitle})"
                                }
                            }
                        }
                    }
                    if (bitmaps.isEmpty() && attachedBitmap != null) {
                        bitmaps += attachedBitmap
                    }
                }

                val isMultimodal = bitmaps.isNotEmpty() || docBlocks.isNotEmpty() || inlineParts.isNotEmpty()
                val spokeAnySegment = AtomicBoolean(false)
                val orchestrationMode = ResponseOrchestrationMode.fromId(st.orchestrationMode)
                val decryptedKeys = loadDecryptedProviderKeys(st.encryptedProviderKeysJson)
                val currentProviderStates = _providerStates.value.map { pState ->
                    if (pState.spec.apiFormat == ProviderApiFormat.FIREBASE_GEMINI) {
                        pState.copy(selectedModelId = st.preferredAiModel)
                    } else pState
                }
                val (reply, responseMeta) = multiProviderEngine.executeOrchestratedChat(
                    mode = orchestrationMode,
                    userMessage = userText,
                    userName = st.userName,
                    preferredLanguage = st.preferredLanguage,
                    historyPairs = recentPairs,
                    approvedMemories = approvedMems,
                    availableStates = currentProviderStates,
                    apiKeysByProvider = decryptedKeys,
                    defaultProviderId = st.defaultProviderId,
                    speedMode = st.aiSpeedMode,
                    preferredGeminiModel = st.preferredAiModel,
                    communicationStyle = st.communicationStyle,
                    humorLevel = st.humorLevel,
                    emotionIntensity = st.emotionIntensity,
                    responseLength = st.responseLength,
                    attachedBitmaps = bitmaps,
                    documentContextBlocks = docBlocks,
                    inlineBinaryParts = inlineParts,
                    webSearchProviderUrl = st.webSearchProviderUrl,
                    onChunk = { partial -> _streamingChatText.value = partial },
                    onSentenceReady = if (speakReply) {
                        { segment, langCode ->
                            val isFirst = spokeAnySegment.compareAndSet(false, true)
                            lipSyncController.updateVisemeCueFromText(segment)
                            voiceEngine.speakSegmentQueued(
                                segment = segment,
                                languageCode = langCode,
                                flushFirst = isFirst
                            )
                        }
                    } else null,
                    onMetaUpdate = { meta ->
                        _lastResponseMeta.value = meta
                    }
                )
                _lastResponseMeta.value = responseMeta
                AgentRuntimeHub.updateTimingMetrics(
                    AiTimingMetrics(
                        routeMode = if (isMultimodal) "multimodal_stream" else "${orchestrationMode.id}_${if (responseMeta.synthesized) "synth" else "direct"}",
                        aiRequestStartedAtMs = requestStartMs,
                        speechRecognitionMs = voiceState.value.lastSttLatencyMs,
                        firstTokenMs = responseMeta.ttftMs,
                        firstAudioMs = voiceState.value.lastFirstAudioMs,
                        totalResponseMs = responseMeta.totalLatencyMs
                    )
                )

                _streamingChatText.value = null
                val lang = LanguageHelper.detectLanguage(reply).code
                memoryRepository.recordMessageAndVerify(
                    ConversationMessageEntity(
                        sessionId = sessionId,
                        role = "assistant",
                        content = reply,
                        detectedLanguage = lang,
                        inputSource = if (isMultimodal) "multimodal_chat" else "chat"
                    )
                )
                memoryRepository.refreshSessionSummary(sessionId)
                val respTone = ConversationToneAnalyzer.analyzeResponseContext(
                    userInput = userText,
                    assistantReply = reply,
                    emotionIntensity = st.emotionIntensity,
                    humorLevel = st.humorLevel
                )
                _lastDetectedTone.value = respTone.tone
                lipSyncController.setSuggestedExpressionFromTone(respTone.tone, respTone.suggestedAvatarExpression)
                voiceEngine.setContextualProsody(
                    respTone.speechRateMultiplier,
                    respTone.pitchMultiplier,
                    respTone.pauseAfterSentenceMs
                )
                if (speakReply && !spokeAnySegment.get()) {
                    voiceEngine.speakWithFemaleFallbackTts(reply, lang)
                }
            } catch (ce: CancellationException) {
                _streamingChatText.value = null
                throw ce
            } catch (e: Exception) {
                Log.e("NyvoraViewModel", "Chat inference failed", e)
                _streamingChatText.value = null
                _chatError.value = e.localizedMessage ?: "Failed to connect to Gemini via Firebase AI Logic."
                lipSyncController.setExpression(AvatarExpression.ERROR)
            } finally {
                _isChatBusy.value = false
            }
        }
    }

    fun startVoiceInteraction() {
        val currentVoice = settings.value.selectedVoiceId
        voiceEngine.startLiveSession(currentVoice, settings.value.userName)
    }

    private fun resolveSpeechLanguageTag(): String {
        return when (settings.value.preferredLanguage) {
            "ur", "ur-Latn" -> "ur-PK"
            "hi" -> "hi-IN"
            else -> "en-US"
        }
    }

    fun startContinuousVoice() {
        voiceEngine.startContinuousConversation(resolveSpeechLanguageTag()) { recognized ->
            submitTaskOrChat(recognized, runAsAgentTask = true, speakReply = true)
        }
    }

    fun startSpeechFallbackOnce() {
        voiceEngine.startSpeechRecognizerFallback(resolveSpeechLanguageTag(), continuous = false) { recognized ->
            submitTaskOrChat(recognized, runAsAgentTask = true, speakReply = true)
        }
    }

    fun toggleMuteVoice() {
        voiceEngine.toggleMute()
    }

    fun stopAssistantSpeaking() {
        voiceEngine.stopSpeaking()
    }

    fun pauseAssistantSpeaking() {
        voiceEngine.pauseSpeaking()
    }

    fun resumeAssistantSpeaking() {
        voiceEngine.resumeSpeaking()
    }

    fun togglePauseResumeAssistantSpeaking() {
        voiceEngine.togglePauseResumeSpeaking()
    }

    fun cancelVoiceSession() {
        voiceEngine.stopAllVoice(resetTranscripts = false)
    }

    fun resumeActiveTaskCheckpoint() {
        viewModelScope.launch {
            val currentSettings = settings.value
            orchestrator.resumeLastIncompleteTask(
                settings = currentSettings,
                onStatusSpeak = { msg, langCode ->
                    voiceEngine.speakWithFemaleFallbackTts(msg, langCode)
                },
                onTaskFinished = { finalMsg ->
                    viewModelScope.launch {
                        memoryRepository.recordMessageAndVerify(
                            ConversationMessageEntity(
                                sessionId = sessionId,
                                role = "assistant",
                                content = finalMsg,
                                detectedLanguage = LanguageHelper.detectLanguage(finalMsg).code,
                                inputSource = "agent"
                            )
                        )
                    }
                }
            )
        }
    }

    fun toggleBackgroundAssistant(enable: Boolean) {
        if (enable) {
            NyvoraAssistantService.ensureStarted(appContext, withMicrophone = false)
        } else {
            appContext.startService(
                Intent(appContext, NyvoraAssistantService::class.java)
                    .setAction(NyvoraAssistantService.ACTION_STOP_SERVICE)
            )
        }
        _assistantServiceRunning.value = NyvoraAssistantService.isServiceRunning
    }

    fun toggleFloatingBubble(enable: Boolean): Boolean {
        if (enable && !Settings.canDrawOverlays(appContext)) {
            return false
        }
        val intent = Intent(appContext, FloatingAssistantService::class.java).apply {
            action = if (enable) FloatingAssistantService.ACTION_START else FloatingAssistantService.ACTION_STOP
        }
        if (enable && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            appContext.startForegroundService(intent)
        } else {
            appContext.startService(intent)
        }
        viewModelScope.launch { prefsRepo.setFloatingBubbleEnabled(enable) }
        return true
    }

    fun startMediaProjectionCapture(resultCode: Int, data: Intent) {
        val intent = Intent(appContext, ScreenCaptureService::class.java).apply {
            action = ScreenCaptureService.ACTION_START
            putExtra(ScreenCaptureService.EXTRA_RESULT_CODE, resultCode)
            putExtra(ScreenCaptureService.EXTRA_RESULT_DATA, data)
        }
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                appContext.startForegroundService(intent)
            } else {
                appContext.startService(intent)
            }
        }.onFailure { t ->
            Log.e("NyvoraViewModel", "Failed starting ScreenCaptureService", t)
            ScreenCaptureCoordinator.markPermissionDenied()
        }
    }

    fun pauseOrResumeScreenCapture() {
        runCatching {
            val intent = Intent(appContext, ScreenCaptureService::class.java).setAction(ScreenCaptureService.ACTION_PAUSE_TOGGLE)
            appContext.startService(intent)
        }
    }

    fun stopScreenCapture() {
        runCatching {
            val intent = Intent(appContext, ScreenCaptureService::class.java).setAction(ScreenCaptureService.ACTION_STOP)
            appContext.startService(intent)
        }
    }

    fun acceptPendingMemorySuggestion() {
        val suggestion = _pendingMemorySuggestion.value ?: return
        saveMemory(
            category = suggestion.category,
            keyLabel = suggestion.keyLabel,
            value = suggestion.value,
            isSensitive = false
        )
        _pendingMemorySuggestion.value = null
    }

    fun dismissPendingMemorySuggestion() {
        _pendingMemorySuggestion.value = null
    }

    fun clearMemoryFeedback() {
        _memoryFeedback.value = null
        _memorySuccessNotice.value = null
    }

    fun saveMemory(
        category: String,
        keyLabel: String,
        value: String,
        isSensitive: Boolean,
        existingId: Long = 0L
    ): Boolean {
        if (!settings.value.memoryEnabled) {
            _memoryFeedback.value = "Personal memory is currently disabled."
            return false
        }
        if (MemoryCatalog.containsDisallowedSecret(keyLabel, value)) {
            _memoryFeedback.value = "Security policy: Passwords, PINs, OTPs, payment cards, and API keys cannot be stored in long-term memory."
            return false
        }
        _memoryFeedback.value = null
        _memorySuccessNotice.value = null
        val safeCategory = if (category in MemoryCatalog.CATEGORIES) category else MemoryCatalog.CATEGORIES.first()
        viewModelScope.launch {
            val res = memoryRepository.saveExplicitMemoryAndVerify(
                category = safeCategory,
                keyLabel = keyLabel,
                value = value,
                isSensitive = isSensitive,
                existingId = existingId
            )
            res.fold(
                onSuccess = { verified ->
                    _memorySuccessNotice.value = "Saved & verified: ${verified.keyLabel}"
                    memoryRepository.refreshSessionSummary(sessionId, extraHighlight = "Memory: ${verified.keyLabel}")
                },
                onFailure = { err ->
                    _memoryFeedback.value = err.localizedMessage ?: "Failed to save memory to local database."
                }
            )
        }
        return true
    }

    fun searchHistoryManually(query: String) {
        viewModelScope.launch {
            _historySearchResult.value = memoryRepository.searchManualAll(query)
        }
    }

    fun clearHistorySearchResult() {
        _historySearchResult.value = null
    }

    fun displayMemoryValue(entry: MemoryEntryEntity): String {
        return memoryRepository.decryptMemoryValue(entry)
    }

    fun deleteMemory(id: Long) {
        viewModelScope.launch(Dispatchers.IO) { db.memoryDao().deleteMemoryById(id) }
    }

    fun clearConversationHistory() {
        viewModelScope.launch(Dispatchers.IO) {
            db.conversationDao().clearAll()
            db.memorySummaryDao().clearAllSummaries()
        }
    }

    fun clearAllMemories() {
        viewModelScope.launch(Dispatchers.IO) {
            db.memoryDao().clearAllMemories()
            db.memorySummaryDao().clearAllSummaries()
        }
    }

    fun selectPrivilegeMode(mode: PrivilegeMode) {
        val code = when (mode) {
            PrivilegeMode.NORMAL -> "normal"
            PrivilegeMode.ADB -> "adb"
            PrivilegeMode.ROOT -> "root"
        }
        privilegeManager.setSelectedMode(mode)
        viewModelScope.launch { prefsRepo.setPreferredPrivilegeMode(code) }
    }

    fun executePrivilegedAction(
        actionId: PrivilegedActionId,
        userConfirmed: Boolean,
        onComplete: (String) -> Unit = {}
    ) {
        viewModelScope.launch {
            val res = privilegeManager.executeAllowlistedCommand(actionId, userConfirmed = userConfirmed)
            val msg = if (res.succeeded) res.output else (res.error ?: "Command failed.")
            onComplete(msg)
        }
    }

    fun startWirelessAdbScan() {
        wirelessAdbManager.startDiscovery()
    }

    fun stopWirelessAdbScan() {
        wirelessAdbManager.stopDiscovery()
    }

    fun pairWirelessAdb(host: String, pairingPort: String, pairingCode: String, onDone: (Boolean) -> Unit = {}) {
        viewModelScope.launch {
            val ok = wirelessAdbManager.pairDevice(host, pairingPort, pairingCode)
            onDone(ok)
        }
    }

    fun connectWirelessAdb(host: String, connectPort: String, onDone: (Boolean) -> Unit = {}) {
        viewModelScope.launch {
            val ok = wirelessAdbManager.connect(host, connectPort, requirePairingOrTrustedHost = true)
            onDone(ok)
        }
    }

    fun disconnectWirelessAdb() {
        wirelessAdbManager.disconnect()
    }

    fun runWirelessAdbDiagnostic(command: String, onComplete: (String) -> Unit = {}) {
        viewModelScope.launch {
            val res = wirelessAdbManager.runAllowlistedDiagnostic(command)
            val msg = if (res.succeeded) res.output else (res.error ?: "Wireless ADB command failed.")
            onComplete(msg)
        }
    }

    fun addRoutine(title: String, triggerPhrase: String, instruction: String) {
        viewModelScope.launch(Dispatchers.IO) {
            db.routineDao().upsertRoutine(
                RoutineEntity(
                    title = title.trim(),
                    triggerPhrase = triggerPhrase.trim(),
                    instructionPrompt = instruction.trim()
                )
            )
        }
    }

    fun toggleRoutine(routine: RoutineEntity) {
        viewModelScope.launch(Dispatchers.IO) {
            db.routineDao().upsertRoutine(routine.copy(isEnabled = !routine.isEnabled))
        }
    }

    fun deleteRoutine(id: Long) {
        viewModelScope.launch(Dispatchers.IO) { db.routineDao().deleteRoutine(id) }
    }

    fun exportUserDataJson(): String {
        val obj = JSONObject()
        val memArr = JSONArray()
        memories.value.forEach { m ->
            memArr.put(
                JSONObject().apply {
                    put("category", m.category)
                    put("key", m.keyLabel)
                    put("value", displayMemoryValue(m))
                    put("sensitive", m.isSensitive)
                }
            )
        }
        obj.put("userName", settings.value.userName)
        obj.put("voice", settings.value.selectedVoiceId)
        obj.put("memories", memArr)
        obj.put("summariesCount", memorySummaries.value.size)
        return obj.toString(2)
    }

    fun consumeTutorialNavigationSignal() {
        _navigateToTutorialSignal.value = null
    }

    fun updateTutorialUrl(url: String) {
        _tutorialState.value = _tutorialState.value.copy(videoUrlInput = url)
    }

    fun updateTutorialGoal(goal: String) {
        _tutorialState.value = _tutorialState.value.copy(userGoalInput = goal)
    }

    fun updateTutorialManualTranscript(text: String) {
        _tutorialState.value = _tutorialState.value.copy(manualTranscriptInput = text)
    }

    fun analyzeTutorialFromUrl() {
        val url = _tutorialState.value.videoUrlInput.trim()
        val goal = _tutorialState.value.userGoalInput.trim()
        if (url.isBlank()) {
            _tutorialState.value = _tutorialState.value.copy(
                phase = TutorialWorkflowPhase.NEEDS_FALLBACK,
                statusMessage = "Enter a tutorial video link first, or upload a local video, screenshots, or instructions."
            )
            return
        }
        startTutorialAnalysisJob(label = "Ingesting $url...") {
            val ingestion = tutorialExtractor.ingestFromUrl(url, settings.value.preferredLanguage)
            processIngestionAndPlan(ingestion, goal)
        }
    }

    fun attachTutorialVideoUri(uri: Uri) {
        val goal = _tutorialState.value.userGoalInput.trim()
        val label = uri.lastPathSegment ?: "Picked Video"
        startTutorialAnalysisJob(label = "Sampling video keyframes from $label...") {
            val ingestion = tutorialExtractor.ingestFromLocalVideoUri(uri, label)
            _tutorialState.value = _tutorialState.value.copy(
                attachedVideoLabel = label,
                attachedFrameCount = ingestion.frames.size
            )
            processIngestionAndPlan(ingestion, goal)
        }
    }

    fun attachTutorialScreenshots(uris: List<Uri>) {
        if (uris.isEmpty()) return
        val goal = _tutorialState.value.userGoalInput.trim()
        val labels = uris.mapIndexed { idx, u -> u.lastPathSegment ?: "Screenshot ${idx + 1}" }
        startTutorialAnalysisJob(label = "Analyzing ${uris.size} tutorial screenshot(s)...") {
            val ingestion = tutorialExtractor.ingestFromScreenshots(uris)
            _tutorialState.value = _tutorialState.value.copy(
                attachedScreenshotLabels = labels,
                attachedFrameCount = ingestion.frames.size
            )
            processIngestionAndPlan(ingestion, goal)
        }
    }

    fun analyzeManualTutorialInput() {
        val instructions = _tutorialState.value.manualTranscriptInput.trim()
        val goal = _tutorialState.value.userGoalInput.trim()
        startTutorialAnalysisJob(label = "Understanding pasted tutorial instructions...") {
            val ingestion = tutorialExtractor.ingestFromManualInstructions(instructions, goal)
            processIngestionAndPlan(ingestion, goal)
        }
    }

    private fun startTutorialAnalysisJob(
        label: String,
        block: suspend () -> Unit
    ) {
        activeTutorialJob?.cancel()
        val compat = tutorialPlanner.evaluateDeviceCompatibility()
        _tutorialState.value = _tutorialState.value.copy(
            compatibilityReport = compat,
            phase = TutorialWorkflowPhase.INGESTING,
            isBusy = true,
            statusMessage = label,
            executionLog = listOf(TutorialExecutionLogEntry("INGEST", label)) + _tutorialState.value.executionLog
        )
        activeTutorialJob = viewModelScope.launch {
            try {
                block()
            } catch (ce: CancellationException) {
                _tutorialState.value = _tutorialState.value.copy(
                    isBusy = false,
                    phase = TutorialWorkflowPhase.CANCELLED,
                    statusMessage = "Tutorial workflow cancelled by user."
                )
                throw ce
            } catch (e: Exception) {
                Log.e("NyvoraViewModel", "Tutorial understanding failed", e)
                appendTutorialLog("ERROR", "Analysis failed: ${e.localizedMessage ?: "Unable to connect to AI analyzer."}", isError = true)
                _tutorialState.value = _tutorialState.value.copy(
                    isBusy = false,
                    phase = TutorialWorkflowPhase.ERROR,
                    statusMessage = "Analysis error: ${e.localizedMessage ?: "Failed analyzing tutorial content."}"
                )
            }
        }
    }

    private suspend fun processIngestionAndPlan(ingestion: VideoIngestionResult, goal: String) {
        val compat = tutorialPlanner.evaluateDeviceCompatibility()
        _tutorialState.value = _tutorialState.value.copy(
            ingestionSummary = ingestion,
            compatibilityReport = compat,
            attachedFrameCount = ingestion.frames.size
        )

        if (ingestion.accessBlockedReason != null || !ingestion.hasUsableContent) {
            val reason = ingestion.accessBlockedReason ?: "No accessible video transcript or frames"
            val explain = ingestion.limitationExplanation ?: ingestion.fallbackPrompt ?: "Please upload the video, screenshots, or instructions."
            appendTutorialLog("FALLBACK", "$reason — $explain", isError = true)
            _tutorialState.value = _tutorialState.value.copy(
                isBusy = false,
                phase = TutorialWorkflowPhase.NEEDS_FALLBACK,
                statusMessage = "$reason. $explain"
            )
            return
        }

        val (cleanedTranscript, preFilteredAds) = VideoTutorialExtractor.preFilterTranscriptNoise(ingestion.transcriptOrText)
        appendTutorialLog("UNDERSTAND", "Retrieved ${ingestion.platformName} content (${ingestion.frames.size} frame(s), ${cleanedTranscript.length} transcript chars). Analyzing ordered steps...")
        _tutorialState.value = _tutorialState.value.copy(
            phase = TutorialWorkflowPhase.ANALYZING,
            statusMessage = "Extracting ordered configuration steps & filtering ads with Gemini..."
        )

        val analysis = aiClient.analyzeVideoTutorialToPlan(
            ingestion = ingestion,
            userGoal = goal,
            preFilteredAds = preFilteredAds,
            cleanedTranscript = cleanedTranscript,
            compatibility = compat,
            speedMode = settings.value.aiSpeedMode,
            preferredModel = settings.value.preferredAiModel
        )

        val plans = tutorialPlanner.buildExecutionPlan(analysis, compat)
        val autoCount = plans.count { it.compatibilityStatus == TutorialStepCompatibility.SUPPORTED_AUTO }
        val manualCount = plans.count { it.compatibilityStatus == TutorialStepCompatibility.MANUAL_REQUIRED }
        val blockedCount = plans.count { it.compatibilityStatus == TutorialStepCompatibility.UNSUPPORTED_OR_BLOCKED }

        appendTutorialLog(
            "PLAN READY",
            "Identified ${plans.size} step(s): $autoCount supported auto action(s), $manualCount manual step(s), $blockedCount blocked. Filtered ${analysis.filteredOutAdNotes.size} ad/noise item(s)."
        )

        _tutorialState.value = _tutorialState.value.copy(
            isBusy = false,
            phase = TutorialWorkflowPhase.PLAN_READY,
            analysisResult = analysis,
            stepPlans = plans,
            statusMessage = "Plan ready for ${compat.osUiFlavor}: $autoCount automated, $manualCount manual, $blockedCount blocked. Review & confirm before executing."
        )
    }

    fun requestConfirmationToExecutePlan() {
        val plans = _tutorialState.value.stepPlans
        val runnable = plans.filter {
            it.compatibilityStatus == TutorialStepCompatibility.SUPPORTED_AUTO &&
                it.executionStatus != TutorialStepExecutionStatus.VERIFIED
        }
        if (runnable.isEmpty()) {
            _tutorialState.value = _tutorialState.value.copy(
                statusMessage = "No pending automated Android actions to run — complete manual steps directly or analyze another tutorial."
            )
            return
        }
        val summary = buildString {
            appendLine("NYVORA is about to execute ${runnable.size} verified Android configuration step(s):")
            runnable.take(6).forEach { s ->
                appendLine("• Step ${s.stepOrder}: ${s.instructionTitle} (${s.actionType.label})")
            }
            if (plans.any { it.compatibilityStatus == TutorialStepCompatibility.UNSUPPORTED_OR_BLOCKED }) {
                appendLine("Note: Blocked shell/root commands will NOT be executed.")
            }
        }.trim()

        _tutorialState.value = _tutorialState.value.copy(
            phase = TutorialWorkflowPhase.AWAITING_CONFIRMATION,
            pendingConfirmationTitle = "Confirm Device Configuration Plan",
            pendingConfirmationSummary = summary
        )
    }

    fun dismissTutorialConfirmation() {
        _tutorialState.value = _tutorialState.value.copy(
            phase = TutorialWorkflowPhase.PLAN_READY,
            pendingConfirmationTitle = "",
            pendingConfirmationSummary = "",
            statusMessage = "Execution paused until you confirm."
        )
    }

    fun confirmAndExecuteTutorialPlan() {
        activeTutorialJob?.cancel()
        _tutorialState.value = _tutorialState.value.copy(
            phase = TutorialWorkflowPhase.EXECUTING,
            isBusy = true,
            pendingConfirmationTitle = "",
            pendingConfirmationSummary = "",
            statusMessage = "Executing approved Android configuration steps..."
        )
        activeTutorialJob = viewModelScope.launch {
            try {
                val updatedList = _tutorialState.value.stepPlans.toMutableList()
                for (idx in updatedList.indices) {
                    val current = updatedList[idx]
                    if (current.executionStatus == TutorialStepExecutionStatus.VERIFIED ||
                        current.executionStatus == TutorialStepExecutionStatus.MANUAL_DONE
                    ) {
                        continue
                    }

                    if (current.actionType == TutorialActionType.MANUAL_USER_STEP) {
                        appendTutorialLog("MANUAL", "Step ${current.stepOrder}: '${current.instructionTitle}' awaits manual completion.")
                        continue
                    }

                    _tutorialState.value = _tutorialState.value.copy(
                        activeStepIndex = idx,
                        statusMessage = "Running Step ${current.stepOrder}: ${current.instructionTitle}..."
                    )
                    val outcome = tutorialPlanner.executeStep(current)
                    updatedList[idx] = outcome.updatedStep
                    _tutorialState.value = _tutorialState.value.copy(
                        stepPlans = updatedList.toList(),
                        executionLog = listOf(outcome.logEntry) + _tutorialState.value.executionLog
                    )
                }

                val compatAfter = tutorialPlanner.evaluateDeviceCompatibility()
                val verifiedCount = updatedList.count {
                    it.executionStatus == TutorialStepExecutionStatus.VERIFIED ||
                        it.executionStatus == TutorialStepExecutionStatus.MANUAL_DONE
                }
                val manualRemaining = updatedList.count {
                    it.compatibilityStatus == TutorialStepCompatibility.MANUAL_REQUIRED &&
                        it.executionStatus != TutorialStepExecutionStatus.MANUAL_DONE
                }
                appendTutorialLog(
                    "SUMMARY",
                    "Completed automated actions ($verifiedCount verified/done, $manualRemaining manual remaining)."
                )
                _tutorialState.value = _tutorialState.value.copy(
                    isBusy = false,
                    activeStepIndex = -1,
                    compatibilityReport = compatAfter,
                    phase = TutorialWorkflowPhase.COMPLETED,
                    statusMessage = "Finished automated actions ($verifiedCount done, $manualRemaining manual step(s) left)."
                )
            } catch (ce: CancellationException) {
                val cancelledPlans = _tutorialState.value.stepPlans.map {
                    if (it.executionStatus == TutorialStepExecutionStatus.PENDING) {
                        it.copy(executionStatus = TutorialStepExecutionStatus.CANCELLED)
                    } else it
                }
                appendTutorialLog("CANCELLED", "Tutorial execution cancelled cleanly by user.")
                _tutorialState.value = _tutorialState.value.copy(
                    isBusy = false,
                    activeStepIndex = -1,
                    stepPlans = cancelledPlans,
                    phase = TutorialWorkflowPhase.CANCELLED,
                    statusMessage = "Configuration cancelled safely. Already opened screens remain unchanged."
                )
                throw ce
            }
        }
    }

    fun executeSingleTutorialStep(stepOrder: Int) {
        val currentList = _tutorialState.value.stepPlans.toMutableList()
        val idx = currentList.indexOfFirst { it.stepOrder == stepOrder }
        if (idx < 0) return
        val step = currentList[idx]
        if (step.safetyVerdict == TutorialCommandSafetyVerdict.BLOCKED_DANGEROUS_OR_RESTRICTED) {
            appendTutorialLog("SAFETY BLOCKED", "Refused to run unsafe command in Step ${step.stepOrder}.", isError = true)
            return
        }
        viewModelScope.launch {
            val outcome = tutorialPlanner.executeStep(step)
            currentList[idx] = outcome.updatedStep
            _tutorialState.value = _tutorialState.value.copy(
                stepPlans = currentList,
                compatibilityReport = tutorialPlanner.evaluateDeviceCompatibility(),
                executionLog = listOf(outcome.logEntry) + _tutorialState.value.executionLog
            )
        }
    }

    fun markTutorialManualStepDone(stepOrder: Int) {
        val updated = _tutorialState.value.stepPlans.map { step ->
            if (step.stepOrder == stepOrder) {
                step.copy(
                    executionStatus = TutorialStepExecutionStatus.MANUAL_DONE,
                    verificationResult = "Marked completed manually by user."
                )
            } else step
        }
        val compat = tutorialPlanner.evaluateDeviceCompatibility()
        appendTutorialLog("MANUAL DONE", "User marked Step $stepOrder completed (DevOptions=${if (compat.developerOptionsEnabled) "Enabled" else "Off"}). ")
        _tutorialState.value = _tutorialState.value.copy(
            stepPlans = updated,
            compatibilityReport = compat
        )
    }

    fun cancelTutorialExecution() {
        activeTutorialJob?.cancel()
        activeTutorialJob = null
        val updated = _tutorialState.value.stepPlans.map {
            if (it.executionStatus == TutorialStepExecutionStatus.PENDING ||
                it.executionStatus == TutorialStepExecutionStatus.AWAITING_CONFIRMATION
            ) {
                it.copy(executionStatus = TutorialStepExecutionStatus.CANCELLED)
            } else it
        }
        appendTutorialLog("CANCELLED", "Workflow cancelled by user.")
        _tutorialState.value = _tutorialState.value.copy(
            isBusy = false,
            activeStepIndex = -1,
            pendingConfirmationTitle = "",
            pendingConfirmationSummary = "",
            stepPlans = updated,
            phase = TutorialWorkflowPhase.CANCELLED,
            statusMessage = "Cancelled cleanly at your request."
        )
    }

    fun resetTutorialWorkflow() {
        activeTutorialJob?.cancel()
        activeTutorialJob = null
        _tutorialState.value = TutorialConfiguratorUiState(
            compatibilityReport = tutorialPlanner.evaluateDeviceCompatibility()
        )
    }

    private fun appendTutorialLog(category: String, message: String, isError: Boolean = false) {
        val entry = TutorialExecutionLogEntry(category = category, message = message, isError = isError)
        _tutorialState.value = _tutorialState.value.copy(
            executionLog = (listOf(entry) + _tutorialState.value.executionLog).take(40)
        )
    }

    private suspend fun handleParsedPersonalIntent(intent: ParsedPersonalIntent): String {
        return when (intent) {
            is ParsedPersonalIntent.CreateNote -> {
                val id = personalRepository.saveNote(
                    title = intent.title,
                    content = intent.content,
                    tag = intent.tag
                )
                "Saved note #$id (${intent.tag}): \"${intent.title}\". You can view or edit it anytime in Notes & Reminders."
            }
            is ParsedPersonalIntent.CreateReminder -> {
                val saved = personalRepository.saveReminder(
                    title = intent.title,
                    dueAtMs = intent.dueAtMs,
                    recurrence = intent.recurrence,
                    priority = intent.priority
                )
                val scheduled = if (saved.dueAtMs != null) reminderScheduler.schedule(saved) else false
                val whenNote = when {
                    intent.dueLabel.isNotBlank() && scheduled -> " for ${intent.dueLabel} (inexact OS alarm scheduled; Android/HyperOS may defer in Battery Saver)"
                    intent.dueLabel.isNotBlank() -> " for ${intent.dueLabel} (unable to schedule OS alarm — check notifications)"
                    else -> " (no alarm timer set)"
                }
                val clarifyNote = if (intent.needsTimeClarification) {
                    " Note: no exact clock time was given, so I used a default time—you can edit it anytime in Notes & Reminders."
                } else ""
                val recNote = if (saved.recurrence != "NONE") " [${saved.recurrence}]" else ""
                "Saved reminder #${saved.id}$recNote$whenNote: \"${saved.title}\".$clarifyNote"
            }
            is ParsedPersonalIntent.QueryNotes -> {
                val matches = personalRepository.searchNotes(intent.searchQuery)
                if (matches.isEmpty()) {
                    if (intent.searchQuery.isBlank()) "You don't have any saved notes yet." else "No saved notes matched \"${intent.searchQuery}\"."
                } else {
                    "Your notes (${matches.size}):\n" + matches.take(6).joinToString("\n") { "• ${it.title}: ${it.content.take(80)}" }
                }
            }
            is ParsedPersonalIntent.QueryReminders -> {
                val matches = if (intent.searchQuery.isBlank()) {
                    reminders.value.filter { !it.isCompleted && !it.isCancelled }
                } else {
                    personalRepository.searchReminders(intent.searchQuery).filter { !it.isCancelled }
                }
                if (matches.isEmpty()) {
                    "You have no matching pending reminders."
                } else {
                    "Your reminders (${matches.size}):\n" + matches.take(6).joinToString("\n") {
                        val rec = if (it.recurrence != "NONE") " [${it.recurrence}]" else ""
                        "• ${it.title}$rec"
                    }
                }
            }
        }
    }

    // --- Notes, Reminders & Visual Memories Actions ---

    fun saveNote(title: String, content: String, tag: String = "General", isPinned: Boolean = false, existingId: Long = 0L) {
        viewModelScope.launch(Dispatchers.IO) {
            personalRepository.saveNote(title, content, tag, isPinned, existingId)
        }
    }

    fun togglePinNote(note: NoteEntity) {
        viewModelScope.launch(Dispatchers.IO) {
            personalRepository.togglePinNote(note)
        }
    }

    fun deleteNote(id: Long) {
        viewModelScope.launch(Dispatchers.IO) {
            personalRepository.deleteNote(id)
        }
    }

    fun saveReminder(title: String, notesText: String, dueAtMs: Long?, recurrence: String, priority: String) {
        viewModelScope.launch(Dispatchers.IO) {
            val saved = personalRepository.saveReminder(title, notesText, dueAtMs, recurrence, priority)
            if (saved.dueAtMs != null) {
                reminderScheduler.schedule(saved)
            } else {
                reminderScheduler.cancel(saved.id)
            }
        }
    }

    fun toggleReminderComplete(reminder: ReminderEntity) {
        viewModelScope.launch(Dispatchers.IO) {
            val nextDone = !reminder.isCompleted
            val updated = personalRepository.setReminderCompleted(reminder.id, nextDone)
            if (updated != null) {
                if (nextDone) {
                    reminderScheduler.cancel(reminder.id)
                } else if (updated.dueAtMs != null) {
                    reminderScheduler.schedule(updated)
                }
            }
        }
    }

    fun snoozeReminder15m(id: Long) {
        viewModelScope.launch(Dispatchers.IO) {
            val snoozeUntil = System.currentTimeMillis() + com.example.android.reminders.ReminderScheduler.SNOOZE_DURATION_MS
            val updated = personalRepository.snoozeReminder(id, snoozeUntil)
            if (updated != null) {
                reminderScheduler.schedule(updated)
            }
        }
    }

    fun deleteReminder(id: Long) {
        viewModelScope.launch(Dispatchers.IO) {
            reminderScheduler.cancel(id)
            personalRepository.deleteReminder(id)
        }
    }

    fun analyzeVisualLensFrame(bitmap: Bitmap, prompt: String) {
        _visualLensState.value = VisualLensUiState(
            capturedBitmap = bitmap,
            isAnalyzing = true,
            analysisText = "",
            errorMessage = null,
            savedSuccess = false
        )
        viewModelScope.launch(Dispatchers.IO) {
            val currentSettings = settings.value
            val query = prompt.trim().ifBlank { "Describe what is visible in this frame clearly." }
            try {
                val result = aiClient.streamChatReply(
                    userMessage = query,
                    userName = currentSettings.userName,
                    preferredLanguage = currentSettings.preferredLanguage,
                    historyPairs = emptyList(),
                    approvedMemories = emptyList(),
                    onChunk = { partial ->
                        _visualLensState.value = _visualLensState.value.copy(analysisText = partial)
                    },
                    attachedBitmap = bitmap,
                    speedMode = currentSettings.aiSpeedMode,
                    preferredModel = currentSettings.preferredAiModel,
                    communicationStyle = currentSettings.communicationStyle,
                    humorLevel = currentSettings.humorLevel,
                    emotionIntensity = currentSettings.emotionIntensity,
                    responseLength = currentSettings.responseLength
                )
                _visualLensState.value = _visualLensState.value.copy(
                    isAnalyzing = false,
                    analysisText = result
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _visualLensState.value = _visualLensState.value.copy(
                    isAnalyzing = false,
                    errorMessage = e.localizedMessage ?: "Failed to analyze captured frame."
                )
            }
        }
    }

    fun saveCurrentVisualLensToMemory(caption: String, tags: String) {
        val state = _visualLensState.value
        val bitmap = state.capturedBitmap ?: return
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                personalRepository.saveVisualMemory(
                    bitmap = bitmap,
                    caption = caption,
                    contextDescription = state.analysisText,
                    tags = tags
                )
            }.onSuccess {
                _visualLensState.value = _visualLensState.value.copy(savedSuccess = true)
            }.onFailure { err ->
                _visualLensState.value = _visualLensState.value.copy(
                    errorMessage = err.localizedMessage ?: "Unable to save visual memory."
                )
            }
        }
    }

    fun clearVisualLensFrame() {
        _visualLensState.value = VisualLensUiState()
    }

    fun updateVisualMemoryMetadata(id: Long, caption: String, contextDescription: String, tags: String) {
        viewModelScope.launch(Dispatchers.IO) {
            personalRepository.updateVisualMemoryMetadata(id, caption, contextDescription, tags)
        }
    }

    fun deleteVisualMemory(id: Long) {
        viewModelScope.launch(Dispatchers.IO) {
            personalRepository.deleteVisualMemory(id)
        }
    }

    // --- Thinking Mode & Optional App Lock ---

    fun setThinkingMode(mode: String) {
        viewModelScope.launch {
            prefsRepo.setAiSpeedMode(mode)
        }
    }

    fun setAppLockPin(rawPin: String): Boolean {
        val clean = rawPin.trim()
        if (clean.length !in 4..8 || !clean.all { it.isDigit() }) return false
        val salt = AppSecurityManager.generateSalt()
        val hash = AppSecurityManager.hashPin(clean, salt)
        viewModelScope.launch {
            prefsRepo.setAppLockPin(hash, salt)
        }
        return true
    }

    fun verifyAppLockPin(candidatePin: String): Boolean {
        val s = settings.value
        return AppSecurityManager.verifyPin(candidatePin, s.appLockPinHash, s.appLockPinSalt)
    }

    fun setAppLockEnabled(enabled: Boolean) {
        viewModelScope.launch {
            prefsRepo.setAppLockEnabled(enabled)
        }
    }

    fun disableAndClearAppLock() {
        viewModelScope.launch {
            prefsRepo.clearAppLockPin()
        }
    }

    suspend fun checkDatabaseHealth(): Boolean = withContext(Dispatchers.IO) {
        try {
            db.openHelper.readableDatabase.query("SELECT 1").use { cursor ->
                cursor.moveToFirst()
            }
        } catch (_: Exception) {
            false
        }
    }

    // --- Multi-Provider AI & Developer Landmark Calibration ---

    private fun parseEncryptedKeyMap(rawJson: String): MutableMap<String, String> {
        val map = mutableMapOf<String, String>()
        runCatching {
            val obj = JSONObject(rawJson.ifBlank { "{}" })
            obj.keys().forEach { k ->
                val v = obj.optString(k)
                if (v.isNotBlank()) map[k] = v
            }
        }
        return map
    }

    private fun serializeEncryptedKeyMap(map: Map<String, String>): String {
        val obj = JSONObject()
        map.forEach { (k, v) -> obj.put(k, v) }
        return obj.toString()
    }

    private fun loadDecryptedProviderKeys(rawJson: String): Map<String, String> {
        return parseEncryptedKeyMap(rawJson).mapValues { (_, enc) ->
            cryptoManager.decrypt(enc)
        }.filterValues { it.isNotBlank() && it != "[Encrypted payload unavailable]" }
    }

    private fun syncProviderStatesFromSettings(st: NyvoraUserSettings) {
        val encryptedMap = parseEncryptedKeyMap(st.encryptedProviderKeysJson)
        val disabledSet = st.disabledProviderIds.split(",").map { it.trim() }.filter { it.isNotBlank() }.toSet()
        val prevById = _providerStates.value.associateBy { it.spec.id }

        _providerStates.value = MultiProviderCatalog.allProviders.map { spec ->
            val prev = prevById[spec.id]
            val isGemini = spec.apiFormat == ProviderApiFormat.FIREBASE_GEMINI
            val hasKey = isGemini || encryptedMap.containsKey(spec.id)
            val enabled = isGemini || (hasKey && spec.id !in disabledSet)
            val chosenModel = if (isGemini) {
                st.preferredAiModel
            } else {
                prev?.selectedModelId?.takeIf { id -> spec.models.any { it.modelId == id } } ?: spec.defaultModelId
            }
            ProviderRuntimeState(
                spec = spec,
                hasKeyConfigured = hasKey,
                isEnabled = enabled,
                isTestedConnected = isGemini || (hasKey && (prev?.isTestedConnected ?: false)),
                lastLatencyMs = prev?.lastLatencyMs,
                lastError = prev?.lastError,
                selectedModelId = chosenModel
            )
        }
    }

    fun setOrchestrationMode(mode: ResponseOrchestrationMode) {
        viewModelScope.launch { prefsRepo.setOrchestrationMode(mode.id) }
    }

    fun setDefaultProvider(providerId: String) {
        viewModelScope.launch { prefsRepo.setDefaultProviderId(providerId) }
    }

    fun selectProviderModel(providerId: String, modelId: String) {
        if (providerId == "firebase_gemini") {
            viewModelScope.launch { prefsRepo.setPreferredAiModel(modelId) }
        }
        _providerStates.value = _providerStates.value.map { state ->
            if (state.spec.id == providerId) state.copy(selectedModelId = modelId) else state
        }
    }

    fun toggleProviderEnabled(providerId: String, enabled: Boolean) {
        if (providerId == "firebase_gemini") return
        val currentDisabled = settings.value.disabledProviderIds
            .split(",").map { it.trim() }.filter { it.isNotBlank() }.toMutableSet()
        if (enabled) currentDisabled.remove(providerId) else currentDisabled.add(providerId)
        viewModelScope.launch {
            prefsRepo.setDisabledProviderIds(currentDisabled.joinToString(","))
        }
    }

    fun saveProviderApiKey(providerId: String, rawApiKey: String) {
        val clean = rawApiKey.trim()
        if (providerId == "firebase_gemini" || clean.isBlank()) return
        viewModelScope.launch(Dispatchers.IO) {
            val encryptedResult = cryptoManager.encryptRequired(clean)
            val encrypted = encryptedResult.getOrElse { err ->
                _providerStates.value = _providerStates.value.map { st ->
                    if (st.spec.id == providerId) {
                        st.copy(
                            hasKeyConfigured = false,
                            isTestedConnected = false,
                            lastError = "Android Keystore encryption unavailable; key was NOT saved in plaintext (${err.javaClass.simpleName})."
                        )
                    } else st
                }
                return@launch
            }
            val map = parseEncryptedKeyMap(settings.value.encryptedProviderKeysJson)
            map[providerId] = encrypted
            prefsRepo.setEncryptedProviderKeysJson(serializeEncryptedKeyMap(map))

            val disabledSet = settings.value.disabledProviderIds
                .split(",").map { it.trim() }.filter { it.isNotBlank() }.toMutableSet()
            disabledSet.remove(providerId)
            prefsRepo.setDisabledProviderIds(disabledSet.joinToString(","))

            _providerStates.value = _providerStates.value.map { st ->
                if (st.spec.id == providerId) {
                    st.copy(hasKeyConfigured = true, isEnabled = true, isTestedConnected = false, lastError = null, lastLatencyMs = null)
                } else st
            }
            // Automatically run a real connectivity test after saving a key
            testProviderConnection(providerId)
        }
    }

    fun clearProviderApiKey(providerId: String) {
        if (providerId == "firebase_gemini") return
        viewModelScope.launch(Dispatchers.IO) {
            val map = parseEncryptedKeyMap(settings.value.encryptedProviderKeysJson)
            map.remove(providerId)
            prefsRepo.setEncryptedProviderKeysJson(serializeEncryptedKeyMap(map))
            if (settings.value.defaultProviderId == providerId) {
                prefsRepo.setDefaultProviderId("firebase_gemini")
            }
            _providerStates.value = _providerStates.value.map { st ->
                if (st.spec.id == providerId) {
                    st.copy(hasKeyConfigured = false, isEnabled = false, isTestedConnected = false, lastLatencyMs = null, lastError = null)
                } else st
            }
        }
    }

    fun testProviderConnection(providerId: String) {
        val target = _providerStates.value.firstOrNull { it.spec.id == providerId } ?: return
        if (target.spec.apiFormat == ProviderApiFormat.FIREBASE_GEMINI) return
        if (_testingProviderIds.value.contains(providerId)) return

        viewModelScope.launch(Dispatchers.IO) {
            _testingProviderIds.value = _testingProviderIds.value + providerId
            try {
                val keys = loadDecryptedProviderKeys(settings.value.encryptedProviderKeysJson)
                val key = keys[providerId].orEmpty()
                val res = multiProviderEngine.testExternalProviderConnection(
                    spec = target.spec,
                    apiKey = key,
                    modelId = target.selectedModelId
                )
                _providerStates.value = _providerStates.value.map { st ->
                    if (st.spec.id == providerId) {
                        st.copy(
                            isTestedConnected = res.isSuccess,
                            lastLatencyMs = if (res.latencyMs > 0L) res.latencyMs else null,
                            lastError = res.error
                        )
                    } else st
                }
            } finally {
                _testingProviderIds.value = _testingProviderIds.value - providerId
            }
        }
    }

    fun updateLandmarkConfig(config: AvatarLandmarkConfig) {
        _landmarkConfig.value = config
    }

    fun saveLandmarkConfig() {
        val compact = _landmarkConfig.value.serializeCompact()
        viewModelScope.launch { prefsRepo.setAvatarLandmarksCompact(compact) }
    }

    fun resetLandmarkConfig() {
        _landmarkConfig.value = AvatarLandmarkConfig.DEFAULT
        viewModelScope.launch { prefsRepo.setAvatarLandmarksCompact("") }
    }

    // --- Multi-Agent Ecosystem ---

    fun assignAgentTask(objective: String, forcedAgentId: String? = null, autoSelect: Boolean = true) {
        val clean = objective.trim()
        if (clean.isEmpty()) {
            _agentFeedback.value = "Enter a task description for the agent."
            return
        }
        _agentFeedback.value = null
        viewModelScope.launch {
            val st = settings.value
            val keys = loadDecryptedProviderKeys(st.encryptedProviderKeysJson)
            multiAgentOrchestrator.launchOrchestratedTask(
                objective = clean,
                availableAgents = allAgents.value,
                forcedAgentId = if (autoSelect) null else forcedAgentId,
                providerStates = _providerStates.value,
                apiKeysByProvider = keys,
                mode = ResponseOrchestrationMode.fromId(st.orchestrationMode),
                voiceState = voiceState.value,
                assistantRunning = assistantServiceRunning.value,
                appLockActive = st.appLockEnabled && st.appLockPinHash.isNotBlank(),
                deviceCredentialSecure = appSecurityManager.isDeviceCredentialSecure(),
                dbHealthy = true,
                onCompleted = { outcome ->
                    _lastOrchestrationOutcome.value = outcome
                    _agentFeedback.value = outcome.verificationSummary
                }
            )
        }
    }

    fun pauseAgentTask(taskId: Long) {
        multiAgentOrchestrator.pauseTask(taskId)
        _agentFeedback.value = "Task paused."
    }

    fun cancelAgentTask(taskId: Long) {
        multiAgentOrchestrator.cancelTask(taskId)
        _agentFeedback.value = "Task cancelled."
    }

    fun clearAgentActivity() {
        multiAgentOrchestrator.clearActivityFeed()
    }

    fun clearAgentFeedback() {
        _agentFeedback.value = null
    }

    // --- Universal Multi-Agent Workspace (Part 1) ---

    fun getAllSpecialistSpecs(): List<SpecialistAgentSpec> =
        specialistRegistry.allSpecialists(allAgents.value.filter { !it.isBuiltIn })

    fun launchWorkspaceTask(
        objective: String,
        forcedAgentId: String? = null,
        forceDirect: Boolean = false,
        useAiPlanner: Boolean = true
    ) {
        viewModelScope.launch {
            val st = settings.value
            val keys = loadDecryptedProviderKeys(st.encryptedProviderKeysJson)
            universalEngine.startNewTask(
                objective = objective,
                customDefinitions = allAgents.value.filter { !it.isBuiltIn },
                providerStates = _providerStates.value,
                apiKeysByProvider = keys,
                forcedAgentId = forcedAgentId,
                forceDirect = forceDirect,
                useAiPlanner = useAiPlanner,
                voiceState = voiceState.value,
                assistantRunning = assistantServiceRunning.value,
                appLockActive = st.appLockEnabled && st.appLockPinHash.isNotBlank(),
                deviceCredentialSecure = appSecurityManager.isDeviceCredentialSecure()
            )
        }
    }

    fun resumeWorkspaceRun(planId: String, retryFailedOnly: Boolean = false) {
        viewModelScope.launch {
            val st = settings.value
            val keys = loadDecryptedProviderKeys(st.encryptedProviderKeysJson)
            universalEngine.resumeOrRetryRun(
                planId = planId,
                retryFailedOnly = retryFailedOnly,
                customDefinitions = allAgents.value.filter { !it.isBuiltIn },
                providerStates = _providerStates.value,
                apiKeysByProvider = keys,
                voiceState = voiceState.value,
                assistantRunning = assistantServiceRunning.value,
                appLockActive = st.appLockEnabled && st.appLockPinHash.isNotBlank(),
                deviceCredentialSecure = appSecurityManager.isDeviceCredentialSecure()
            )
        }
    }

    fun retrySingleWorkspaceNode(planId: String, nodeId: String) {
        viewModelScope.launch {
            val st = settings.value
            val keys = loadDecryptedProviderKeys(st.encryptedProviderKeysJson)
            universalEngine.retrySingleNode(
                planId = planId,
                nodeId = nodeId,
                customDefinitions = allAgents.value.filter { !it.isBuiltIn },
                providerStates = _providerStates.value,
                apiKeysByProvider = keys
            )
        }
    }

    fun cancelWorkspaceRun(planId: String) {
        universalEngine.cancelRun(planId)
    }

    fun selectWorkspaceRun(planId: String) {
        universalEngine.selectRun(planId)
    }

    fun deleteWorkspaceRun(planId: String) {
        universalEngine.deleteRun(planId)
    }

    fun clearWorkspaceError() {
        universalEngine.clearError()
    }

    fun createDynamicSpecialist(name: String, role: String, description: String) {
        specialistRegistry.createDynamicSpecialist(
            name = name,
            role = role,
            description = description
        )
    }

    fun saveCustomAgent(
        existingId: Long = 0L,
        existingSyncId: String? = null,
        name: String,
        description: String,
        role: String,
        personality: String,
        instructions: String,
        selectedTools: Set<String>,
        preferredProviderId: String,
        allowMemoryAccess: Boolean,
        allowTaskExecution: Boolean,
        isEnabled: Boolean = true
    ) {
        val cleanName = name.trim()
        if (cleanName.isBlank()) {
            _agentFeedback.value = "Custom agent name is required."
            return
        }
        viewModelScope.launch(Dispatchers.IO) {
            val now = System.currentTimeMillis()
            val entity = CustomAgentEntity(
                id = existingId,
                syncId = existingSyncId?.takeIf { it.isNotBlank() } ?: java.util.UUID.randomUUID().toString(),
                name = cleanName.take(80),
                description = description.trim().take(400),
                role = role.trim().ifBlank { "Custom Assistant" }.take(120),
                personality = personality.trim().ifBlank { "Helpful, clear, and concise" }.take(300),
                instructions = instructions.trim().take(4000),
                toolsCsv = selectedTools.ifEmpty { setOf("notes") }.joinToString(","),
                preferredProviderId = preferredProviderId.ifBlank { "firebase_gemini" },
                allowMemoryAccess = allowMemoryAccess,
                allowTaskExecution = allowTaskExecution,
                isEnabled = isEnabled,
                createdAt = now,
                updatedAt = now
            )
            db.customAgentDao().upsert(entity)
            _agentFeedback.value = if (existingId == 0L) "Created agent '$cleanName'." else "Updated agent '$cleanName'."
        }
    }

    fun duplicateCustomAgent(entity: CustomAgentEntity) {
        viewModelScope.launch(Dispatchers.IO) {
            val now = System.currentTimeMillis()
            db.customAgentDao().upsert(
                entity.copy(
                    id = 0L,
                    syncId = java.util.UUID.randomUUID().toString(),
                    name = "${entity.name} Copy".take(80),
                    createdAt = now,
                    updatedAt = now
                )
            )
            _agentFeedback.value = "Duplicated '${entity.name}'."
        }
    }

    fun toggleCustomAgent(entity: CustomAgentEntity, enabled: Boolean) {
        viewModelScope.launch(Dispatchers.IO) {
            db.customAgentDao().upsert(entity.copy(isEnabled = enabled, updatedAt = System.currentTimeMillis()))
        }
    }

    fun deleteCustomAgent(id: Long) {
        viewModelScope.launch(Dispatchers.IO) {
            db.customAgentDao().deleteById(id)
            _agentFeedback.value = "Custom agent deleted."
        }
    }

    // --- User-Authorized ChatGPT JSON Export Import ---

    fun importChatGptExport(rawJson: String) {
        viewModelScope.launch(Dispatchers.IO) {
            val result = ChatGptExportImporter.parseExportJson(rawJson)
            result.fold(
                onSuccess = { parsed ->
                    val session = "chatgpt_import_${System.currentTimeMillis()}"
                    var inserted = 0
                    for (msg in parsed.messages) {
                        val safeContent = msg.content.trim()
                        if (safeContent.isEmpty()) continue
                        if (MemoryCatalog.containsDisallowedSecret("import", safeContent)) continue
                        db.conversationDao().insertMessage(
                            ConversationMessageEntity(
                                sessionId = session,
                                role = msg.role,
                                content = safeContent.take(12000),
                                detectedLanguage = LanguageHelper.detectLanguage(safeContent).name.lowercase(),
                                inputSource = "chatgpt_import",
                                timestamp = msg.timestampMs
                            )
                        )
                        inserted++
                    }
                    memoryRepository.refreshSessionSummary(session, extraHighlight = "Imported $inserted messages from ChatGPT export")
                    _memorySuccessNotice.value = "Imported $inserted message(s) from ${parsed.conversationCount} conversation(s). Skipped: ${parsed.skippedCount}."
                    _memoryFeedback.value = null
                },
                onFailure = { err ->
                    _memoryFeedback.value = err.message ?: "Could not parse JSON export."
                }
            )
        }
    }

    // --- Google Account & Cloud Sync ---

    fun attemptSilentGoogleSignIn(activityContext: android.content.Context) {
        viewModelScope.launch {
            googleAuthManager.attemptSilentSignIn(activityContext)
        }
    }

    fun signInWithGoogle(activityContext: android.content.Context) {
        _cloudFeedback.value = null
        viewModelScope.launch {
            val res = googleAuthManager.signInInteractive(activityContext)
            res.fold(
                onSuccess = { acc ->
                    prefsRepo.setConnectedGoogleEmail(acc.email)
                    _cloudFeedback.value = "Signed in as ${acc.email}."
                    if (settings.value.cloudSyncEnabled) {
                        syncCloudNow()
                    }
                },
                onFailure = { err ->
                    _cloudFeedback.value = err.message ?: "Google sign-in failed."
                }
            )
        }
    }

    fun switchGoogleAccount(activityContext: android.content.Context) {
        _cloudFeedback.value = null
        viewModelScope.launch {
            val res = googleAuthManager.switchAccount(activityContext)
            res.fold(
                onSuccess = { acc ->
                    prefsRepo.setConnectedGoogleEmail(acc.email)
                    _cloudFeedback.value = "Switched to ${acc.email}."
                },
                onFailure = { err ->
                    _cloudFeedback.value = err.message ?: "Account switch cancelled."
                }
            )
        }
    }

    fun signOutGoogle() {
        viewModelScope.launch {
            googleAuthManager.signOut()
            prefsRepo.setConnectedGoogleEmail("")
            _cloudFeedback.value = "Signed out. Local data remains on this device."
        }
    }

    fun syncCloudNow() {
        _cloudFeedback.value = null
        viewModelScope.launch {
            val res = cloudSyncRepository.syncNow()
            res.fold(
                onSuccess = { c ->
                    val totalUp = c.conversationsUploaded + c.memoriesUploaded + c.notesUploaded + c.remindersUploaded + c.agentsUploaded + c.tasksUploaded
                    val totalDown = c.conversationsRestored + c.memoriesRestored + c.notesRestored + c.remindersRestored + c.agentsRestored + c.tasksRestored
                    val skipNote = if (c.sensitiveMemoriesSkipped > 0) " (${c.sensitiveMemoriesSkipped} sensitive local memory item(s) kept on-device only)" else ""
                    _cloudFeedback.value = "Sync complete: ↑$totalUp uploaded, ↓$totalDown restored.$skipNote"
                },
                onFailure = { err ->
                    _cloudFeedback.value = err.message ?: "Cloud sync failed."
                }
            )
        }
    }

    fun restoreFromCloud() {
        syncCloudNow()
    }

    fun deleteCloudData() {
        _cloudFeedback.value = null
        viewModelScope.launch {
            val res = cloudSyncRepository.deleteAllCloudData()
            res.fold(
                onSuccess = { n -> _cloudFeedback.value = "Deleted $n cloud record(s). Local data is untouched." },
                onFailure = { err -> _cloudFeedback.value = err.message ?: "Cloud deletion failed." }
            )
        }
    }

    fun deleteGoogleAccountAndCloudData() {
        _cloudFeedback.value = null
        viewModelScope.launch {
            val delData = cloudSyncRepository.deleteAllCloudData()
            if (delData.isFailure) {
                _cloudFeedback.value = "Failed deleting cloud data: ${delData.exceptionOrNull()?.message}"
                return@launch
            }
            val delAcc = googleAuthManager.deleteFirebaseAccount()
            delAcc.fold(
                onSuccess = {
                    prefsRepo.setCloudSyncEnabled(false)
                    prefsRepo.setConnectedGoogleEmail("")
                    _cloudFeedback.value = "Cloud data and Firebase Auth account deleted. Local data remains on this device."
                },
                onFailure = { err ->
                    _cloudFeedback.value = err.message ?: "Cloud data deleted, but account deletion needs recent re-authentication."
                }
            )
        }
    }

    fun clearCloudFeedback() {
        _cloudFeedback.value = null
    }

    fun setDirectnessLevel(level: Float) {
        viewModelScope.launch { prefsRepo.setDirectnessLevel(level) }
    }

    fun setFormalityLevel(level: Float) {
        viewModelScope.launch { prefsRepo.setFormalityLevel(level) }
    }

    fun setTtsVolume(volume: Float) {
        voiceEngine.setOutputVolume(volume)
        viewModelScope.launch { prefsRepo.setTtsVolume(volume) }
    }

    fun setThemeMode(mode: String) {
        val normalized = when (mode.lowercase()) {
            "light" -> "light"
            "system" -> "system"
            else -> "dark"
        }
        viewModelScope.launch { prefsRepo.setThemeMode(normalized) }
    }

    fun speakAgentOutput(text: String, agentId: String? = null) {
        val clean = text.trim()
        if (clean.isBlank()) return
        val lang = LanguageHelper.detectLanguage(clean).code
        voiceEngine.speakWithFemaleFallbackTts(clean, lang, agentId = agentId)
    }

    // --- Custom Voice Upload & Voice Cloning ---

    fun saveCustomVoiceApiKey(providerId: String, rawKey: String) {
        viewModelScope.launch {
            val res = customVoiceRepository.saveProviderApiKey(providerId, rawKey)
            res.fold(
                onSuccess = {
                    _customVoiceKeyStatus.value = "API key encrypted with Android Keystore and saved."
                    _customVoicePhase.value = VoiceCloneUiPhase.Success("API key saved securely.")
                },
                onFailure = { err ->
                    val msg = err.message ?: "Could not save API key securely."
                    _customVoiceKeyStatus.value = msg
                    _customVoicePhase.value = VoiceCloneUiPhase.Error(msg)
                }
            )
        }
    }

    fun verifyCustomVoiceApiKey(providerId: String, candidateKey: String = "") {
        viewModelScope.launch {
            _customVoicePhase.value = VoiceCloneUiPhase.Processing("Verifying API key with provider...")
            val keyToUse = candidateKey.trim().ifBlank { customVoiceRepository.getDecryptedApiKey(providerId) }
            val provider = CustomVoiceProviderRegistry.findById(providerId)
            val res = provider.verifyApiKey(keyToUse)
            res.fold(
                onSuccess = { summary ->
                    if (candidateKey.isNotBlank()) {
                        customVoiceRepository.saveProviderApiKey(providerId, candidateKey)
                    }
                    _customVoiceKeyStatus.value = summary
                    _customVoicePhase.value = VoiceCloneUiPhase.Success(summary)
                },
                onFailure = { err ->
                    val msg = err.message ?: "API key verification failed."
                    _customVoiceKeyStatus.value = msg
                    _customVoicePhase.value = VoiceCloneUiPhase.Error(msg)
                }
            )
        }
    }

    fun clearCustomVoiceApiKey(providerId: String) {
        viewModelScope.launch {
            customVoiceRepository.clearProviderApiKey(providerId)
            _customVoiceKeyStatus.value = "API key removed from encrypted storage."
            _customVoicePhase.value = VoiceCloneUiPhase.Idle
        }
    }

    fun setCustomVoiceEnabled(enabled: Boolean) {
        viewModelScope.launch {
            if (enabled && customVoiceSnapshot.value.profiles.isEmpty()) {
                _customVoicePhase.value = VoiceCloneUiPhase.Error("Generate and save a custom voice profile first.")
                return@launch
            }
            if (enabled && !customVoiceSnapshot.value.hasApiKeyConfigured) {
                _customVoicePhase.value = VoiceCloneUiPhase.Error("Enter and save your ElevenLabs API key before enabling custom voice.")
                return@launch
            }
            customVoiceRepository.setCustomVoiceEnabled(enabled)
            _customVoicePhase.value = VoiceCloneUiPhase.Success(
                if (enabled) "Custom voice enabled across NYVORA and all agents."
                else "Switched back to default Sulafat female voice."
            )
        }
    }

    fun setCustomVoiceConsentConfirmed(confirmed: Boolean) {
        _customVoiceConsentConfirmed.value = confirmed
    }

    fun setCustomVoiceRemoveNoise(enabled: Boolean) {
        _customVoiceRemoveNoise.value = enabled
    }

    fun clearCustomVoicePhase() {
        _customVoicePhase.value = VoiceCloneUiPhase.Idle
    }

    fun attachUploadedVoiceSample(uri: Uri) {
        stopUploadedVoiceSamplePreview()
        viewModelScope.launch {
            val provider = CustomVoiceProviderRegistry.findById(customVoiceSnapshot.value.selectedProviderId)
            _customVoicePhase.value = VoiceCloneUiPhase.Validating("Copying & validating audio sample...")
            val copied = withContext(Dispatchers.IO) {
                AudioSampleValidator.copyUriToPrivateCache(appContext, uri, provider.spec.maxFileSizeBytes)
            }
            copied.fold(
                onSuccess = { (file, _) ->
                    val old = _customVoiceSampleFile.value
                    if (old != null && old.absolutePath != file.absolutePath) {
                        AudioSampleValidator.deleteSampleFile(old)
                    }
                    val validation = withContext(Dispatchers.IO) {
                        AudioSampleValidator.validateSampleFile(file, provider.spec)
                    }
                    _customVoiceSampleFile.value = file
                    _customVoiceSampleValidation.value = validation
                    _customVoicePendingProfile.value = null
                    _customVoicePhase.value = if (validation.isValid) {
                        VoiceCloneUiPhase.Success(validation.note ?: "Audio sample validated.")
                    } else {
                        VoiceCloneUiPhase.Error(validation.errorMessage ?: "Invalid audio sample.")
                    }
                },
                onFailure = { err ->
                    _customVoicePhase.value = VoiceCloneUiPhase.Error(err.message ?: "Failed to read selected audio file.")
                }
            )
        }
    }

    fun useRecordedVoiceSample(file: File, durationMs: Long) {
        stopUploadedVoiceSamplePreview()
        viewModelScope.launch {
            val provider = CustomVoiceProviderRegistry.findById(customVoiceSnapshot.value.selectedProviderId)
            val old = _customVoiceSampleFile.value
            if (old != null && old.absolutePath != file.absolutePath) {
                AudioSampleValidator.deleteSampleFile(old)
            }
            val validation = withContext(Dispatchers.IO) {
                AudioSampleValidator.validateSampleFile(
                    file = file,
                    spec = provider.spec,
                    durationOverrideMs = if (durationMs > 0L) durationMs else null
                )
            }
            _customVoiceSampleFile.value = file
            _customVoiceSampleValidation.value = validation
            _customVoicePendingProfile.value = null
            _customVoicePhase.value = if (validation.isValid) {
                VoiceCloneUiPhase.Success(validation.note ?: "Recording validated and ready.")
            } else {
                VoiceCloneUiPhase.Error(validation.errorMessage ?: "Recording does not meet requirements.")
            }
        }
    }

    fun toggleUploadedVoiceSamplePreview() {
        if (_customVoicePreviewPlaying.value) {
            stopUploadedVoiceSamplePreview()
            return
        }
        val file = _customVoiceSampleFile.value ?: return
        if (!file.exists()) {
            _customVoicePhase.value = VoiceCloneUiPhase.Error("Sample file no longer exists.")
            return
        }
        voiceEngine.interruptPlayback(resumeListeningIfContinuous = false)
        try {
            val mp = MediaPlayer().apply {
                setDataSource(file.absolutePath)
                setOnCompletionListener {
                    stopUploadedVoiceSamplePreview()
                }
                setOnErrorListener { _, _, _ ->
                    stopUploadedVoiceSamplePreview()
                    _customVoicePhase.value = VoiceCloneUiPhase.Error("Could not play this audio format for preview.")
                    true
                }
                prepare()
                start()
            }
            samplePreviewPlayer = mp
            _customVoicePreviewPlaying.value = true
        } catch (e: Exception) {
            stopUploadedVoiceSamplePreview()
            _customVoicePhase.value = VoiceCloneUiPhase.Error("Preview playback failed: ${e.message ?: "unsupported codec"}")
        }
    }

    fun stopUploadedVoiceSamplePreview() {
        runCatching {
            samplePreviewPlayer?.stop()
            samplePreviewPlayer?.release()
        }
        samplePreviewPlayer = null
        _customVoicePreviewPlaying.value = false
    }

    fun discardUploadedVoiceSample() {
        stopUploadedVoiceSamplePreview()
        AudioSampleValidator.deleteSampleFile(_customVoiceSampleFile.value)
        _customVoiceSampleFile.value = null
        _customVoiceSampleValidation.value = null
        _customVoicePhase.value = VoiceCloneUiPhase.Idle
    }

    fun generateCustomVoice(name: String, description: String, languageHint: String) {
        val sampleFile = _customVoiceSampleFile.value
        val validation = _customVoiceSampleValidation.value
        if (!_customVoiceConsentConfirmed.value) {
            _customVoicePhase.value = VoiceCloneUiPhase.Error("Confirm voice ownership or explicit permission before generating a custom voice.")
            return
        }
        if (sampleFile == null || validation == null || !validation.isValid) {
            _customVoicePhase.value = VoiceCloneUiPhase.Error("Record or upload a valid audio sample first.")
            return
        }
        val cleanName = name.trim().ifBlank { "My Custom Voice" }
        stopUploadedVoiceSamplePreview()
        viewModelScope.launch {
            val providerId = customVoiceSnapshot.value.selectedProviderId
            val apiKey = customVoiceRepository.getDecryptedApiKey(providerId)
            if (apiKey.isBlank()) {
                _customVoicePhase.value = VoiceCloneUiPhase.Error("Enter and save your ElevenLabs API key before generating.")
                return@launch
            }
            val provider = CustomVoiceProviderRegistry.findById(providerId)
            _customVoicePhase.value = VoiceCloneUiPhase.Processing("Uploading sample to ${provider.spec.displayName}...")
            val created = provider.createVoiceProfile(
                apiKey = apiKey,
                name = cleanName,
                description = description.trim().ifBlank { "User-authorized NYVORA custom voice" },
                sampleFile = sampleFile,
                mimeType = validation.mimeType.ifBlank { "audio/mpeg" },
                removeBackgroundNoise = _customVoiceRemoveNoise.value
            )
            created.fold(
                onSuccess = { voiceId ->
                    // Remove local temporary recording immediately once provider confirms profile creation
                    AudioSampleValidator.deleteSampleFile(sampleFile)
                    _customVoiceSampleFile.value = null
                    _customVoiceSampleValidation.value = null
                    val draft = CustomVoiceProfile(
                        name = cleanName.take(60),
                        providerId = providerId,
                        providerVoiceId = voiceId,
                        languageHint = languageHint,
                        sampleDurationMs = validation.durationMs,
                        sampleFormat = validation.formatExt,
                        consentConfirmedAtMs = System.currentTimeMillis(),
                        isVerified = false
                    )
                    _customVoicePendingProfile.value = draft
                    _customVoicePhase.value = VoiceCloneUiPhase.Success(
                        "Voice created (ID: ${voiceId.take(8)}…). Test in English or Urdu, then tap Save Voice."
                    )
                },
                onFailure = { err ->
                    _customVoicePhase.value = VoiceCloneUiPhase.Error(err.message ?: "Custom voice generation failed.")
                }
            )
        }
    }

    fun testCustomVoice(profile: CustomVoiceProfile, text: String, languageCode: String, languageLabel: String) {
        viewModelScope.launch {
            val apiKey = customVoiceRepository.getDecryptedApiKey(profile.providerId)
            if (apiKey.isBlank()) {
                _customVoicePhase.value = VoiceCloneUiPhase.Error("API key is missing. Add your key to test this voice.")
                return@launch
            }
            val provider = CustomVoiceProviderRegistry.findById(profile.providerId)
            _customVoicePhase.value = VoiceCloneUiPhase.Testing(languageLabel)
            val synth = provider.synthesizeSpeech(
                apiKey = apiKey,
                voiceId = profile.providerVoiceId,
                text = text,
                languageCode = languageCode,
                speed = settings.value.speechSpeed.coerceIn(0.7f, 1.2f)
            )
            synth.fold(
                onSuccess = { audio ->
                    val played = voiceEngine.playSynthesizedPreview(audio, "${profile.name} • $languageLabel")
                    if (_customVoicePendingProfile.value?.providerVoiceId == profile.providerVoiceId) {
                        _customVoicePendingProfile.value = _customVoicePendingProfile.value?.copy(isVerified = true)
                    }
                    _customVoicePhase.value = if (played) {
                        VoiceCloneUiPhase.Success("$languageLabel preview completed via ${provider.spec.displayName}.")
                    } else {
                        VoiceCloneUiPhase.Success("$languageLabel preview stopped.")
                    }
                },
                onFailure = { err ->
                    _customVoicePhase.value = VoiceCloneUiPhase.Error(err.message ?: "$languageLabel test synthesis failed.")
                }
            )
        }
    }

    fun savePendingCustomVoice() {
        val draft = _customVoicePendingProfile.value ?: return
        viewModelScope.launch {
            customVoiceRepository.saveAndSelectProfile(draft, enableImmediately = true)
            _customVoicePendingProfile.value = null
            _customVoiceConsentConfirmed.value = false
            _customVoicePhase.value = VoiceCloneUiPhase.Success("Saved & activated '${draft.name}' across NYVORA and all agents.")
        }
    }

    fun discardPendingCustomVoice() {
        val draft = _customVoicePendingProfile.value ?: return
        _customVoicePendingProfile.value = null
        viewModelScope.launch {
            val apiKey = customVoiceRepository.getDecryptedApiKey(draft.providerId)
            if (apiKey.isNotBlank()) {
                val provider = CustomVoiceProviderRegistry.findById(draft.providerId)
                provider.deleteVoiceProfile(apiKey, draft.providerVoiceId)
            }
            _customVoicePhase.value = VoiceCloneUiPhase.Idle
        }
    }

    fun selectCustomVoiceProfile(profileId: String) {
        viewModelScope.launch {
            customVoiceRepository.selectActiveProfile(profileId, enableImmediately = true)
            val chosen = customVoiceSnapshot.value.profiles.firstOrNull { it.id == profileId }
            _customVoicePhase.value = VoiceCloneUiPhase.Success(
                "Active custom voice set to '${chosen?.name ?: "Custom Voice"}' for all agents."
            )
        }
    }

    fun deleteCustomVoiceProfile(profile: CustomVoiceProfile) {
        viewModelScope.launch {
            _customVoicePhase.value = VoiceCloneUiPhase.Processing("Deleting '${profile.name}' from provider...")
            val apiKey = customVoiceRepository.getDecryptedApiKey(profile.providerId)
            var remoteNote = ""
            if (apiKey.isNotBlank()) {
                val provider = CustomVoiceProviderRegistry.findById(profile.providerId)
                val remoteDel = provider.deleteVoiceProfile(apiKey, profile.providerVoiceId)
                if (remoteDel.isFailure) {
                    remoteNote = " (Remote deletion failed: ${remoteDel.exceptionOrNull()?.message ?: "check provider dashboard"}. Local profile removed.)"
                }
            } else {
                remoteNote = " (No API key configured — removed locally only; delete remotely in provider dashboard if needed.)"
            }
            customVoiceRepository.removeProfileLocally(profile.id)
            _customVoicePhase.value = VoiceCloneUiPhase.Success("Deleted '${profile.name}'$remoteNote")
        }
    }

    fun restoreDefaultVoice() {
        viewModelScope.launch {
            customVoiceRepository.restoreDefaultVoice()
            _customVoicePhase.value = VoiceCloneUiPhase.Success("Restored default female voice (Sulafat / verified Android TTS fallback).")
        }
    }

    fun setAgentVoiceOverride(agentId: String, profileIdOrEmpty: String) {
        viewModelScope.launch {
            customVoiceRepository.setAgentVoiceOverride(agentId, profileIdOrEmpty)
        }
    }

    fun setCloudSyncEnabled(enabled: Boolean) {
        viewModelScope.launch { prefsRepo.setCloudSyncEnabled(enabled) }
    }

    fun setCustomVoiceNote(note: String) {
        viewModelScope.launch { prefsRepo.setCustomVoiceNote(note) }
    }

    // Intentionally keep process-scoped container alive across Activity recreation & app switching.
    override fun onCleared() {
        super.onCleared()
    }
}

data class VisualLensUiState(
    val capturedBitmap: Bitmap? = null,
    val isAnalyzing: Boolean = false,
    val analysisText: String = "",
    val errorMessage: String? = null,
    val savedSuccess: Boolean = false
)

