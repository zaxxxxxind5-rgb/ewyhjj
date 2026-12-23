package com.example.domain.models

enum class AgentPhase {
    IDLE,
    OBSERVING,
    UNDERSTANDING,
    PLANNING,
    WAITING_FOR_PERMISSION,
    OPENING_APP,
    WAITING_FOR_APP,
    IDENTIFYING_UI,
    EXECUTING,
    EXECUTING_ACTION,
    VERIFYING,
    VERIFYING_RESULT,
    CONTINUING_TASK,
    RECOVERING,
    NEEDS_CONFIRMATION,
    NEEDS_CLARIFICATION,
    NEEDS_USER_INPUT,
    COMPLETED,
    FAILED,
    CANCELLED
}

enum class TaskExecutionMethod {
    PACKAGE_LAUNCH,
    APP_SEARCH_INTENT,
    ACCESSIBILITY_TAP,
    ACCESSIBILITY_INPUT,
    ACCESSIBILITY_SCROLL,
    ACCESSIBILITY_FIND_CONTACT,
    ACCESSIBILITY_PLAY_VIDEO,
    ACCESSIBILITY_SEND_MESSAGE,
    WAIT_FOREGROUND,
    GLOBAL_NAVIGATION,
    DEVICE_CONTROL,
    MEDIA_CONTROL,
    FILE_OPERATION,
    BROWSER_ACTION,
    COMMUNICATION_PREPARE,
    APP_MANAGEMENT,
    CAPABILITY_DISCOVERY,
    ASK_CLARIFICATION,
    VERIFY_STATE
}

data class DecomposedTaskStep(
    val actionId: String,
    val label: String,
    val targetApp: String? = null,
    val params: Map<String, String> = emptyMap(),
    val preconditions: List<String> = emptyList(),
    val executionMethod: TaskExecutionMethod,
    val expectedResult: String,
    val verificationMethod: String,
    val timeoutMs: Long = 5_000L,
    val errorRecovery: String = "reobserve_and_retry",
    val requiresConfirmation: Boolean = false
)

data class TaskClarificationResult(
    val needsClarification: Boolean,
    val question: String? = null,
    val ambiguousReference: String? = null
)

enum class ScrollDirection {
    UP,
    DOWN,
    LEFT,
    RIGHT
}

enum class RiskLevel {
    LOW,
    HIGH
}

sealed interface AgentToolCall {
    val toolName: String
    val riskLevel: RiskLevel

    data class OpenApp(
        val appNameQuery: String,
        val packageName: String? = null
    ) : AgentToolCall {
        override val toolName = "open_app"
        override val riskLevel = RiskLevel.LOW
    }

    data class OpenAppSearch(
        val appNameQuery: String,
        val searchQuery: String
    ) : AgentToolCall {
        override val toolName = "open_app_search"
        override val riskLevel = RiskLevel.LOW
    }

    data class TapNode(
        val nodeId: String? = null,
        val textMatch: String? = null,
        val contentDescMatch: String? = null,
        val index: Int = 0
    ) : AgentToolCall {
        override val toolName = "tap_node"
        override val riskLevel = RiskLevel.LOW
    }

    data class TapCoordinates(
        val xRatio: Float,
        val yRatio: Float,
        val description: String
    ) : AgentToolCall {
        override val toolName = "tap_coordinates"
        override val riskLevel = RiskLevel.LOW
    }

    data class LongPressNode(
        val nodeId: String? = null,
        val textMatch: String? = null
    ) : AgentToolCall {
        override val toolName = "long_press_node"
        override val riskLevel = RiskLevel.LOW
    }

    data class InputText(
        val text: String,
        val targetHint: String? = null,
        val submit: Boolean = false
    ) : AgentToolCall {
        override val toolName = "input_text"
        override val riskLevel = RiskLevel.LOW
    }

    data class Scroll(
        val direction: ScrollDirection
    ) : AgentToolCall {
        override val toolName = "scroll"
        override val riskLevel = RiskLevel.LOW
    }

    data object NavigateBack : AgentToolCall {
        override val toolName = "navigate_back"
        override val riskLevel = RiskLevel.LOW
    }

    data object NavigateHome : AgentToolCall {
        override val toolName = "navigate_home"
        override val riskLevel = RiskLevel.LOW
    }

    data object OpenNotifications : AgentToolCall {
        override val toolName = "open_notifications"
        override val riskLevel = RiskLevel.LOW
    }

    data object OpenRecents : AgentToolCall {
        override val toolName = "open_recents"
        override val riskLevel = RiskLevel.LOW
    }

    data class WaitMs(val durationMs: Long) : AgentToolCall {
        override val toolName = "wait"
        override val riskLevel = RiskLevel.LOW
    }

    data class DeviceControl(
        val action: String,
        val argument: String? = null
    ) : AgentToolCall {
        override val toolName = "device_control"
        override val riskLevel = RiskLevel.LOW
    }

    data class SendMessageWorkflow(
        val appQuery: String,
        val recipient: String,
        val messageText: String
    ) : AgentToolCall {
        override val toolName = "send_message_workflow"
        override val riskLevel = RiskLevel.LOW
    }

    data class PlayVideoResult(
        val queryHint: String
    ) : AgentToolCall {
        override val toolName = "play_video_result"
        override val riskLevel = RiskLevel.LOW
    }

    data class PressSendButton(
        val recipient: String,
        val messageText: String
    ) : AgentToolCall {
        override val toolName = "press_send_button"
        override val riskLevel = RiskLevel.HIGH
    }

    data class AnalyzeScreen(
        val question: String
    ) : AgentToolCall {
        override val toolName = "analyze_screen"
        override val riskLevel = RiskLevel.LOW
    }

    data class WebResearch(
        val query: String,
        val openUrl: String? = null
    ) : AgentToolCall {
        override val toolName = "web_research"
        override val riskLevel = RiskLevel.LOW
    }

    data class OpenPlayStoreListing(
        val appQuery: String,
        val knownPackageId: String? = null,
        val fallbackWebSearch: Boolean = true
    ) : AgentToolCall {
        override val toolName = "open_play_store_listing"
        override val riskLevel = RiskLevel.LOW
    }

    data class AskUser(
        val question: String,
        val isConfirmation: Boolean = false,
        val pendingSummary: String? = null
    ) : AgentToolCall {
        override val toolName = "ask_user"
        override val riskLevel = if (isConfirmation) RiskLevel.HIGH else RiskLevel.LOW
    }

    data class CompleteTask(
        val finalMessage: String,
        val verified: Boolean = true
    ) : AgentToolCall {
        override val toolName = "complete_task"
        override val riskLevel = RiskLevel.LOW
    }

    data class MediaControl(
        val action: String,
        val query: String? = null,
        val targetApp: String? = null,
        val value: Int? = null
    ) : AgentToolCall {
        override val toolName = "media_control"
        override val riskLevel = RiskLevel.LOW
    }

    data class FileOperation(
        val operation: String,
        val pathOrUri: String? = null,
        val targetName: String? = null,
        val destinationUri: String? = null,
        val mimeType: String? = null,
        val query: String? = null
    ) : AgentToolCall {
        override val toolName = "file_operation"
        override val riskLevel = if (operation.lowercase() in setOf("delete", "move")) RiskLevel.HIGH else RiskLevel.LOW
    }

    data class BrowserAction(
        val action: String,
        val url: String? = null,
        val query: String? = null,
        val targetApp: String? = null
    ) : AgentToolCall {
        override val toolName = "browser_action"
        override val riskLevel = RiskLevel.LOW
    }

    data class AppManagement(
        val operation: String,
        val appQuery: String,
        val packageName: String? = null
    ) : AgentToolCall {
        override val toolName = "app_management"
        override val riskLevel = if (operation.lowercase() == "uninstall") RiskLevel.HIGH else RiskLevel.LOW
    }

    data class PrepareCommunication(
        val channel: String,
        val recipient: String,
        val messageText: String,
        val subject: String? = null,
        val appQuery: String? = null
    ) : AgentToolCall {
        override val toolName = "prepare_communication"
        override val riskLevel = RiskLevel.LOW
    }
}

data class PlannerDecision(
    val goalSummary: String,
    val phaseNote: String,
    val extractedSearchQuery: String? = null,
    val targetAppQuery: String? = null,
    val toolCall: AgentToolCall,
    val expectedOutcome: String,
    val spokenResponse: String
)

data class UiNodeSnapshot(
    val index: Int,
    val viewId: String?,
    val className: String,
    val text: String?,
    val contentDescription: String?,
    val hintText: String?,
    val isClickable: Boolean,
    val isEditable: Boolean,
    val isScrollable: Boolean,
    val isChecked: Boolean?,
    val boundsString: String
)

data class ScreenObservationSnapshot(
    val timestamp: Long = System.currentTimeMillis(),
    val packageName: String? = null,
    val appLabel: String? = null,
    val windowTitle: String? = null,
    val accessibilityConnected: Boolean = false,
    val mediaProjectionActive: Boolean = false,
    val isSensitivePaused: Boolean = false,
    val sensitiveReason: String? = null,
    val nodes: List<UiNodeSnapshot> = emptyList()
) {
    fun toCompactPromptSummary(maxNodes: Int = 35): String {
        if (isSensitivePaused) {
            return "SCREEN_OBSERVATION_PAUSED: ${sensitiveReason ?: "Sensitive screen protected"}. Do NOT attempt to read or interact with credentials/banking fields."
        }
        if (!accessibilityConnected && !mediaProjectionActive) {
            return "NO_ACTIVE_SCREEN_OBSERVER: Accessibility service is off and MediaProjection screen share is not active. Only Android Intent/API actions or user-guided steps are available."
        }
        val header = buildString {
            append("foregroundPackage=").append(packageName ?: "unknown")
            append(", appLabel=").append(appLabel ?: "unknown")
            if (!windowTitle.isNullOrBlank()) append(", windowTitle=").append(windowTitle)
            append(", accessibility=").append(accessibilityConnected)
            append(", screenCapture=").append(mediaProjectionActive)
        }
        if (nodes.isEmpty()) return "$header\nnodes=[]"
        val nodeLines = nodes.take(maxNodes).joinToString("\n") { n ->
            buildString {
                append("[").append(n.index).append("] ")
                append(n.className.substringAfterLast('.'))
                if (!n.viewId.isNullOrBlank()) append(" id=").append(n.viewId.substringAfterLast('/'))
                if (!n.text.isNullOrBlank()) append(" text=\"").append(n.text.take(60)).append("\"")
                if (!n.contentDescription.isNullOrBlank()) append(" desc=\"").append(n.contentDescription.take(60)).append("\"")
                if (!n.hintText.isNullOrBlank()) append(" hint=\"").append(n.hintText.take(40)).append("\"")
                if (n.isClickable) append(" [clickable]")
                if (n.isEditable) append(" [editable]")
                if (n.isScrollable) append(" [scrollable]")
            }
        }
        return "$header\nnodes:\n$nodeLines"
    }
}

data class AgentStepRecord(
    val stepIndex: Int,
    val phase: AgentPhase,
    val actionLabel: String,
    val toolName: String,
    val detail: String,
    val verified: Boolean,
    val timestamp: Long = System.currentTimeMillis()
)

data class PendingConfirmation(
    val summary: String,
    val question: String,
    val toolCall: AgentToolCall
)

data class ConversationTaskContext(
    val lastUserPrompt: String? = null,
    val lastTargetApp: String? = null,
    val lastPackageName: String? = null,
    val lastSearchQuery: String? = null,
    val lastRecipient: String? = null,
    val lastMessageDraft: String? = null,
    val lastFileUri: String? = null,
    val lastUrl: String? = null,
    val lastActionType: String? = null,
    val updatedAtMs: Long = System.currentTimeMillis()
)

data class ActiveTaskState(
    val taskId: Long? = null,
    val userPrompt: String = "",
    val goalSummary: String = "",
    val phase: AgentPhase = AgentPhase.IDLE,
    val currentStep: Int = 0,
    val maxSteps: Int = 15,
    val steps: List<AgentStepRecord> = emptyList(),
    val plannedSteps: List<DecomposedTaskStep> = emptyList(),
    val currentPlanStepIndex: Int = -1,
    val completedStepIndices: List<Int> = emptyList(),
    val lastSuccessfulStepIndex: Int = -1,
    val canResume: Boolean = false,
    val activeTargetApp: String? = null,
    val limitationNote: String? = null,
    val statusMessage: String = "Ready to assist you",
    val pendingConfirmation: PendingConfirmation? = null,
    val clarificationQuestion: String? = null,
    val isRunning: Boolean = false
)

enum class AppInstallStatus {
    LAUNCHABLE,
    INSTALLED_NO_LAUNCHER,
    DISABLED,
    NOT_INSTALLED
}

data class InstalledAppCapability(
    val packageName: String,
    val appName: String,
    val supportsSearchIntent: Boolean,
    val supportsViewIntent: Boolean,
    val supportsSendIntent: Boolean,
    val categoryHint: String,
    val capabilities: List<String>,
    val isLaunchable: Boolean = true,
    val isEnabled: Boolean = true,
    val isSystemApp: Boolean = false,
    val firstInstallTime: Long = 0L,
    val lastUpdateTime: Long = 0L,
    val launcherActivity: String? = null,
    val supportsBrowsableView: Boolean = false,
    val supportsMediaPlaySearch: Boolean = false,
    val supportsMediaContentView: Boolean = false,
    val supportsMailTo: Boolean = false,
    val supportsSmsTo: Boolean = false,
    val supportsDocumentOpen: Boolean = false,
    val supportedSchemes: List<String> = emptyList(),
    val discoveredAdapters: List<String> = emptyList()
)

data class AiTimingMetrics(
    val speechRecognitionMs: Long? = null,
    val aiRequestStartedAtMs: Long = 0L,
    val firstTokenMs: Long? = null,
    val firstAudioMs: Long? = null,
    val totalResponseMs: Long? = null,
    val routeMode: String = "Gemini"
)

