package com.example.android.tutorial

import android.graphics.Bitmap

enum class TutorialSourceType(val label: String) {
    VIDEO_URL("Video Link"),
    LOCAL_VIDEO_FILE("Uploaded Video"),
    SCREENSHOTS("Uploaded Screenshots"),
    MANUAL_TRANSCRIPT("Transcript / Instructions")
}

enum class TutorialActionType(val label: String) {
    OPEN_SETTINGS_PANEL("Open Android Settings"),
    CHECK_DEVICE_STATE("Verify Device Setting"),
    ACCESSIBILITY_UI_STEP("Accessibility UI Step"),
    SAFE_WIRELESS_ADB_CHECK("Wireless ADB Diagnostic"),
    MANUAL_USER_STEP("Manual Step"),
    BLOCKED_UNSAFE_COMMAND("Blocked Unsafe Command")
}

enum class TutorialStepCompatibility(val label: String) {
    SUPPORTED_AUTO("Supported"),
    MANUAL_REQUIRED("Manual Step"),
    UNSUPPORTED_OR_BLOCKED("Blocked / Unsupported")
}

enum class TutorialStepExecutionStatus(val label: String) {
    PENDING("Pending"),
    AWAITING_CONFIRMATION("Awaiting Confirmation"),
    EXECUTED("Executed"),
    VERIFIED("Verified"),
    MANUAL_DONE("Completed Manually"),
    FAILED("Failed"),
    BLOCKED("Blocked"),
    CANCELLED("Cancelled")
}

enum class TutorialCommandSafetyVerdict(val label: String) {
    NO_COMMAND("No Shell Command"),
    SAFE_ALLOWLISTED_READONLY("Allowlisted Read-Only"),
    BLOCKED_DANGEROUS_OR_RESTRICTED("Blocked (Unsafe / Restricted)"),
    REQUIRES_MANUAL_HOST_OR_ROOT("Manual Verification Required")
}

data class VideoIngestionResult(
    val sourceType: TutorialSourceType,
    val sourceUrlOrLabel: String,
    val platformName: String,
    val title: String,
    val durationLabel: String = "",
    val transcriptOrText: String = "",
    val descriptionNotes: String = "",
    val frames: List<Bitmap> = emptyList(),
    val accessBlockedReason: String? = null,
    val limitationExplanation: String? = null,
    val fallbackPrompt: String? = null
) {
    val hasUsableContent: Boolean
        get() = accessBlockedReason == null && (transcriptOrText.isNotBlank() || frames.isNotEmpty())
}

data class DeviceCompatibilityReport(
    val manufacturer: String,
    val model: String,
    val androidVersion: String,
    val sdkInt: Int,
    val osUiFlavor: String,
    val isXiaomiHyperOs: Boolean,
    val accessibilityConnected: Boolean,
    val canWriteSettings: Boolean,
    val canDrawOverlays: Boolean,
    val developerOptionsEnabled: Boolean,
    val usbDebuggingEnabled: Boolean,
    val wirelessDebuggingEnabled: Boolean,
    val wirelessAdbSessionConnected: Boolean,
    val suBinaryPresent: Boolean,
    val rootGranted: Boolean,
    val compatibilityCaveats: List<String> = emptyList()
)

data class TutorialExtractedStep(
    val stepOrder: Int,
    val title: String,
    val timestampHint: String = "",
    val instructionDetail: String,
    val uiMenuPath: String = "",
    val targetControlText: String = "",
    val mentionedShellCommand: String = "",
    val suggestedActionKey: String = ""
)

data class TutorialAnalysisResult(
    val tutorialTitle: String,
    val goalSummary: String,
    val tutorialTargetDevice: String,
    val deviceAdaptationSummary: String,
    val filteredOutAdNotes: List<String>,
    val extractedSteps: List<TutorialExtractedStep>,
    val extractionConfidenceNote: String
)

data class TutorialStepPlan(
    val stepOrder: Int,
    val instructionTitle: String,
    val timestampHint: String = "",
    val sourceDetail: String,
    val uiMenuPath: String = "",
    val targetControlText: String = "",
    val actionType: TutorialActionType,
    val actionKey: String = "",
    val actionArgument: String? = null,
    val proposedCommand: String = "",
    val safetyVerdict: TutorialCommandSafetyVerdict = TutorialCommandSafetyVerdict.NO_COMMAND,
    val safetyReason: String = "",
    val compatibilityStatus: TutorialStepCompatibility,
    val compatibilityNote: String = "",
    val requiresConfirmation: Boolean = true,
    val executionStatus: TutorialStepExecutionStatus = TutorialStepExecutionStatus.PENDING,
    val verificationResult: String = "",
    val recoveryHint: String = ""
)

data class TutorialExecutionLogEntry(
    val category: String,
    val message: String,
    val isError: Boolean = false,
    val id: Long = System.nanoTime(),
    val timestamp: Long = System.currentTimeMillis()
)

enum class TutorialWorkflowPhase(val label: String) {
    IDLE("Ready"),
    INGESTING("Retrieving Tutorial"),
    ANALYZING("Understanding Steps"),
    NEEDS_FALLBACK("Upload / Input Needed"),
    PLAN_READY("Plan Ready"),
    AWAITING_CONFIRMATION("Confirmation Required"),
    EXECUTING("Executing Actions"),
    COMPLETED("Completed"),
    CANCELLED("Cancelled"),
    ERROR("Error")
}

data class TutorialConfiguratorUiState(
    val videoUrlInput: String = "",
    val userGoalInput: String = "",
    val manualTranscriptInput: String = "",
    val attachedVideoLabel: String? = null,
    val attachedScreenshotLabels: List<String> = emptyList(),
    val attachedFrameCount: Int = 0,
    val phase: TutorialWorkflowPhase = TutorialWorkflowPhase.IDLE,
    val statusMessage: String = "Paste a tutorial link, upload a clip/screenshots, or enter step instructions.",
    val ingestionSummary: VideoIngestionResult? = null,
    val compatibilityReport: DeviceCompatibilityReport? = null,
    val analysisResult: TutorialAnalysisResult? = null,
    val stepPlans: List<TutorialStepPlan> = emptyList(),
    val pendingConfirmationTitle: String = "",
    val pendingConfirmationSummary: String = "",
    val isBusy: Boolean = false,
    val activeStepIndex: Int = -1,
    val executionLog: List<TutorialExecutionLogEntry> = emptyList()
)
