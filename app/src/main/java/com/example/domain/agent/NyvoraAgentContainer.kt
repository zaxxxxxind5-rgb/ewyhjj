package com.example.domain.agent

import android.content.Context
import com.example.android.capabilities.AppCapabilityRegistry
import com.example.android.capabilities.BrowserAutomationManager
import com.example.android.capabilities.CommunicationWorkflowManager
import com.example.android.device.DeviceControlManager
import com.example.android.files.FileAndDownloadManager
import com.example.android.launcher.AppCatalogManager
import com.example.android.launcher.PackageChangeMonitor
import com.example.android.media.MediaControlManager
import com.example.android.privilege.DevicePrivilegeManager
import com.example.android.privilege.WirelessAdbManager
import com.example.android.reminders.ReminderScheduler
import com.example.android.tutorial.TutorialActionPlannerAndExecutor
import com.example.android.tutorial.VideoTutorialExtractor
import com.example.core.cloud.CloudSyncRepository
import com.example.core.cloud.GoogleAuthManager
import com.example.core.database.MemoryRepository
import com.example.core.database.NyvoraDatabase
import com.example.core.database.PersonalAssistantRepository
import com.example.core.media.ChatMediaManager
import com.example.core.permissions.PermissionMonitor
import com.example.core.security.AppSecurityManager
import com.example.core.security.KeystoreCryptoManager
import com.example.data.ai.MultiProviderAiEngine
import com.example.data.ai.NyvoraAiClient
import com.example.data.preferences.NyvoraPreferencesRepository
import com.example.data.research.WebResearchEngine
import com.example.domain.agents.MultiAgentOrchestrator
import com.example.domain.orchestration.SpecialistAgentRegistry
import com.example.domain.orchestration.UniversalExecutionEngine
import com.example.domain.orchestration.UniversalTaskStore
import com.example.voice.LipSyncController
import com.example.voice.NyvoraVoiceEngine
import com.example.voice.VoiceNoteRecorder
import com.example.voice.cloning.CustomVoiceRepository
import java.util.UUID

/**
 * Process-scoped dependency container so active AI sessions, continuous voice conversations,
 * and autonomous task execution survive Activity recreation and background app switching.
 */
class NyvoraAgentContainer private constructor(appContext: Context) {
    val context: Context = appContext.applicationContext
    val sessionId: String = UUID.randomUUID().toString()

    val db: NyvoraDatabase by lazy { NyvoraDatabase.getInstance(context) }
    val prefsRepo: NyvoraPreferencesRepository by lazy { NyvoraPreferencesRepository(context) }
    val permissionMonitor: PermissionMonitor by lazy { PermissionMonitor(context) }
    val cryptoManager: KeystoreCryptoManager by lazy { KeystoreCryptoManager() }
    val memoryRepository: MemoryRepository by lazy {
        MemoryRepository(
            conversationDao = db.conversationDao(),
            memoryDao = db.memoryDao(),
            taskHistoryDao = db.taskHistoryDao(),
            memorySummaryDao = db.memorySummaryDao(),
            cryptoManager = cryptoManager
        )
    }
    val personalRepository: PersonalAssistantRepository by lazy {
        PersonalAssistantRepository(
            context = context,
            noteDao = db.noteDao(),
            reminderDao = db.reminderDao(),
            visualMemoryDao = db.visualMemoryDao()
        )
    }
    val reminderScheduler: ReminderScheduler by lazy { ReminderScheduler(context) }
    val appSecurityManager: AppSecurityManager by lazy { AppSecurityManager(context) }
    val capabilityRegistry: AppCapabilityRegistry by lazy { AppCapabilityRegistry() }
    val appCatalog: AppCatalogManager by lazy { AppCatalogManager(context, capabilityRegistry) }
    val mediaControl: MediaControlManager by lazy { MediaControlManager(context, appCatalog) }
    val communicationManager: CommunicationWorkflowManager by lazy { CommunicationWorkflowManager(context, appCatalog) }
    val browserManager: BrowserAutomationManager by lazy { BrowserAutomationManager(context, appCatalog) }
    val packageChangeMonitor: PackageChangeMonitor by lazy { PackageChangeMonitor(context, appCatalog) }
    val deviceControl: DeviceControlManager by lazy { DeviceControlManager(context) }
    val privilegeManager: DevicePrivilegeManager by lazy { DevicePrivilegeManager(context) }
    val wirelessAdbManager: WirelessAdbManager by lazy { WirelessAdbManager(context) }
    val tutorialExtractor: VideoTutorialExtractor by lazy { VideoTutorialExtractor(context) }
    val tutorialPlanner: TutorialActionPlannerAndExecutor by lazy {
        TutorialActionPlannerAndExecutor(context, deviceControl, privilegeManager, wirelessAdbManager)
    }
    val fileManager: FileAndDownloadManager by lazy { FileAndDownloadManager(context, db.downloadDao()) }
    val chatMediaManager: ChatMediaManager by lazy { ChatMediaManager(context) }
    val aiClient: NyvoraAiClient by lazy { NyvoraAiClient(db.apiUsageDao()) }
    val researchEngine: WebResearchEngine by lazy { WebResearchEngine(context, aiClient) }
    val multiProviderEngine: MultiProviderAiEngine by lazy { MultiProviderAiEngine(aiClient, researchEngine) }
    val lipSyncController: LipSyncController by lazy { LipSyncController() }
    val voiceEngine: NyvoraVoiceEngine by lazy {
        NyvoraVoiceEngine(context, db.apiUsageDao(), lipSyncController)
    }
    val voiceNoteRecorder: VoiceNoteRecorder by lazy { VoiceNoteRecorder(context) }
    val customVoiceRepository: CustomVoiceRepository by lazy {
        CustomVoiceRepository(context = context, cryptoManager = cryptoManager)
    }
    val orchestrator: AutonomousAgentOrchestrator by lazy {
        packageChangeMonitor.register()
        AutonomousAgentOrchestrator(
            context = context,
            aiClient = aiClient,
            appCatalog = appCatalog,
            deviceControl = deviceControl,
            researchEngine = researchEngine,
            taskHistoryDao = db.taskHistoryDao(),
            memoryDao = db.memoryDao(),
            cryptoManager = cryptoManager,
            capabilityRegistry = capabilityRegistry,
            mediaControl = mediaControl,
            fileManager = fileManager,
            communicationManager = communicationManager,
            browserManager = browserManager
        )
    }
    val googleAuthManager: GoogleAuthManager by lazy { GoogleAuthManager(context) }
    val cloudSyncRepository: CloudSyncRepository by lazy {
        CloudSyncRepository(
            context = context,
            authManager = googleAuthManager,
            conversationDao = db.conversationDao(),
            memoryDao = db.memoryDao(),
            noteDao = db.noteDao(),
            reminderDao = db.reminderDao(),
            customAgentDao = db.customAgentDao(),
            agentTaskDao = db.agentTaskDao(),
            prefsRepo = prefsRepo,
            orchestrationDao = db.orchestrationDao(),
            customVoiceRepository = customVoiceRepository
        )
    }
    val multiAgentOrchestrator: MultiAgentOrchestrator by lazy {
        MultiAgentOrchestrator(
            context = context,
            customAgentDao = db.customAgentDao(),
            agentTaskDao = db.agentTaskDao(),
            multiProviderEngine = multiProviderEngine,
            researchEngine = researchEngine,
            memoryRepository = memoryRepository,
            personalRepository = personalRepository,
            permissionMonitor = permissionMonitor,
            appCatalog = appCatalog
        )
    }
    val specialistRegistry: SpecialistAgentRegistry by lazy { SpecialistAgentRegistry() }
    val universalTaskStore: UniversalTaskStore by lazy { UniversalTaskStore(db.orchestrationDao()) }
    val universalEngine: UniversalExecutionEngine by lazy {
        UniversalExecutionEngine(
            registry = specialistRegistry,
            taskStore = universalTaskStore,
            context = context,
            multiProviderEngine = multiProviderEngine,
            researchEngine = researchEngine,
            memoryRepository = memoryRepository,
            personalRepository = personalRepository,
            permissionMonitor = permissionMonitor,
            appCatalog = appCatalog
        )
    }

    companion object {
        @Volatile
        private var instance: NyvoraAgentContainer? = null

        fun getInstance(context: Context): NyvoraAgentContainer {
            return instance ?: synchronized(this) {
                instance ?: NyvoraAgentContainer(context.applicationContext).also { instance = it }
            }
        }
    }
}
