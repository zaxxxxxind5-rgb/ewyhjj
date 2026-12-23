package com.example.features.tools

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SmartDisplay
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material.icons.filled.VideoFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.android.tutorial.TutorialActionType
import com.example.android.tutorial.TutorialCommandSafetyVerdict
import com.example.android.tutorial.TutorialStepCompatibility
import com.example.android.tutorial.TutorialStepExecutionStatus
import com.example.android.tutorial.TutorialStepPlan
import com.example.android.tutorial.TutorialWorkflowPhase
import com.example.features.main.NyvoraViewModel
import com.example.ui.components.LiquidGlassButton
import com.example.ui.components.LiquidGlassTonalButton
import com.example.ui.components.NyvoraAvatarBackgroundShell
import com.example.ui.components.NyvoraCard
import com.example.ui.components.NyvoraScreenTopBar
import com.example.ui.components.PillTone
import com.example.ui.components.StatusPill
import com.example.ui.components.nyvoraGlassTextFieldColors
import com.example.ui.theme.NyvoraBlue
import com.example.ui.theme.NyvoraError
import com.example.ui.theme.NyvoraErrorSoft
import com.example.ui.theme.NyvoraSuccess
import com.example.ui.theme.NyvoraWarning
import com.example.ui.components.nyvoraGlassDialogContainerColor
import com.example.ui.components.nyvoraGlassDialogTitleColor
import com.example.ui.components.nyvoraGlassDialogTextColor
import com.example.ui.components.nyvoraGlassDialogShape

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TutorialConfiguratorScreen(
    viewModel: NyvoraViewModel,
    onBack: () -> Unit
) {
    val state by viewModel.tutorialState.collectAsStateWithLifecycle()
    var pendingSingleStepConfirm by remember { mutableStateOf<TutorialStepPlan?>(null) }

    // Zero-permission Android Photo Picker launchers (Play-compliant)
    val videoPickerLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            viewModel.attachTutorialVideoUri(uri)
        }
    }

    val screenshotsPickerLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.PickMultipleVisualMedia(maxItems = 5)
    ) { uris ->
        if (uris.isNotEmpty()) {
            viewModel.attachTutorialScreenshots(uris)
        }
    }

    if (state.phase == TutorialWorkflowPhase.AWAITING_CONFIRMATION) {
        AlertDialog(
            containerColor = nyvoraGlassDialogContainerColor(),
            titleContentColor = nyvoraGlassDialogTitleColor(),
            textContentColor = nyvoraGlassDialogTextColor(),
            shape = nyvoraGlassDialogShape(),
            tonalElevation = 0.dp,
            onDismissRequest = { viewModel.dismissTutorialConfirmation() },
            title = { Text(state.pendingConfirmationTitle.ifBlank { "Confirm Configuration Plan" }) },
            text = { Text(state.pendingConfirmationSummary) },
            confirmButton = {
                LiquidGlassButton(
                    onClick = { viewModel.confirmAndExecuteTutorialPlan() },
                    modifier = Modifier.testTag("tutorial_dialog_confirm_btn")
                ) {
                    Text("Confirm & Execute")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { viewModel.dismissTutorialConfirmation() },
                    modifier = Modifier.testTag("tutorial_dialog_cancel_btn")
                ) {
                    Text("Cancel")
                }
            }
        )
    }

    pendingSingleStepConfirm?.let { step ->
        AlertDialog(
            containerColor = nyvoraGlassDialogContainerColor(),
            titleContentColor = nyvoraGlassDialogTitleColor(),
            textContentColor = nyvoraGlassDialogTextColor(),
            shape = nyvoraGlassDialogShape(),
            tonalElevation = 0.dp,
            onDismissRequest = { pendingSingleStepConfirm = null },
            title = { Text("Confirm Step ${step.stepOrder}") },
            text = {
                Text(
                    "Execute \"${step.instructionTitle}\" (${step.actionType.label})?\n\n${step.compatibilityNote}"
                )
            },
            confirmButton = {
                LiquidGlassButton(
                    onClick = {
                        pendingSingleStepConfirm = null
                        viewModel.executeSingleTutorialStep(step.stepOrder)
                    },
                    modifier = Modifier.testTag("tutorial_single_confirm_btn")
                ) {
                    Text("Run Step")
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingSingleStepConfirm = null }) {
                    Text("Cancel")
                }
            }
        )
    }

    NyvoraAvatarBackgroundShell {
        Column(modifier = Modifier.fillMaxSize()) {
            NyvoraScreenTopBar(
                title = "Video Tutorial Setup",
                subtitle = "Turn video guides into safe device actions",
                onBack = onBack,
                actions = {
                    TextButton(
                        onClick = { viewModel.resetTutorialWorkflow() },
                        modifier = Modifier.testTag("tutorial_reset_btn")
                    ) {
                        Icon(Icons.Default.Refresh, contentDescription = "Reset", tint = MaterialTheme.colorScheme.tertiary, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Reset", color = MaterialTheme.colorScheme.tertiary)
                    }
                }
            )

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Status Card
                item {
                    NyvoraCard {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                                Icon(Icons.Default.SmartDisplay, contentDescription = null, tint = MaterialTheme.colorScheme.tertiary)
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Tutorial Configurator", style = MaterialTheme.typography.titleMedium)
                            }
                            StatusPill(
                                label = state.phase.label,
                                tone = when (state.phase) {
                                    TutorialWorkflowPhase.COMPLETED -> PillTone.SUCCESS
                                    TutorialWorkflowPhase.NEEDS_FALLBACK, TutorialWorkflowPhase.AWAITING_CONFIRMATION -> PillTone.WARNING
                                    TutorialWorkflowPhase.ERROR, TutorialWorkflowPhase.CANCELLED -> PillTone.ERROR
                                    TutorialWorkflowPhase.INGESTING, TutorialWorkflowPhase.ANALYZING, TutorialWorkflowPhase.EXECUTING -> PillTone.BLUE
                                    else -> PillTone.NEUTRAL
                                }
                            )
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(state.statusMessage, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (state.isBusy) {
                            Spacer(modifier = Modifier.height(10.dp))
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.5.dp, color = MaterialTheme.colorScheme.tertiary)
                                Text("Processing safely...", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.tertiary)
                                Spacer(modifier = Modifier.weight(1f))
                                LiquidGlassTonalButton(
                                    onClick = { viewModel.cancelTutorialExecution() },
                                    modifier = Modifier.testTag("tutorial_cancel_btn")
                                ) {
                                    Icon(Icons.Default.Cancel, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("Cancel")
                                }
                            }
                        }
                    }
                }

                // 1. Video Link & Goal Input
                item {
                    NyvoraCard {
                        Text("1. Video Tutorial Link", style = MaterialTheme.typography.titleSmall)
                        Spacer(modifier = Modifier.height(8.dp))
                        OutlinedTextField(
                            value = state.videoUrlInput,
                            onValueChange = { viewModel.updateTutorialUrl(it) },
                            label = { Text("YouTube, Video URL, or Guide Link") },
                            placeholder = { Text("https://www.youtube.com/watch?v=...") },
                            singleLine = true,
                            leadingIcon = { Icon(Icons.Default.Link, contentDescription = null, tint = MaterialTheme.colorScheme.tertiary) },
                            colors = nyvoraGlassTextFieldColors(),
                            modifier = Modifier.fillMaxWidth().testTag("tutorial_url_input")
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        OutlinedTextField(
                            value = state.userGoalInput,
                            onValueChange = { viewModel.updateTutorialGoal(it) },
                            label = { Text("What do you want to configure? (Optional)") },
                            placeholder = { Text("e.g. Enable Developer Options on my phone") },
                            singleLine = true,
                            colors = nyvoraGlassTextFieldColors(),
                            modifier = Modifier.fillMaxWidth().testTag("tutorial_goal_input")
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        LiquidGlassButton(
                            onClick = { viewModel.analyzeTutorialFromUrl() },
                            enabled = !state.isBusy,
                            modifier = Modifier.fillMaxWidth().testTag("tutorial_analyze_url_btn")
                        ) {
                            Icon(Icons.Default.PlayArrow, contentDescription = null)
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Analyze Video Tutorial")
                        }
                    }
                }

                // 2. Fallback / Local Video / Screenshots / Manual Transcript Input
                item {
                    val isFallbackPrompt = state.phase == TutorialWorkflowPhase.NEEDS_FALLBACK
                    NyvoraCard(
                        containerColor = if (isFallbackPrompt) MaterialTheme.colorScheme.surfaceContainerHigh else MaterialTheme.colorScheme.surface
                    ) {
                        Text(
                            text = if (isFallbackPrompt) "Alternative Inputs Needed (Video Restricted or No Captions)" else "2. Or Upload Video / Screenshots / Instructions",
                            style = MaterialTheme.typography.titleSmall,
                            color = if (isFallbackPrompt) NyvoraWarning else MaterialTheme.colorScheme.onSurface
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "If a platform blocks downloads or lacks captions, pick a saved video clip or screenshots via Photo Picker, or paste the steps below.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            LiquidGlassTonalButton(
                                onClick = {
                                    videoPickerLauncher.launch(
                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)
                                    )
                                },
                                enabled = !state.isBusy,
                                modifier = Modifier.testTag("tutorial_upload_video_btn")
                            ) {
                                Icon(Icons.Default.VideoFile, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Upload Video Clip")
                            }
                            LiquidGlassTonalButton(
                                onClick = {
                                    screenshotsPickerLauncher.launch(
                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                    )
                                },
                                enabled = !state.isBusy,
                                modifier = Modifier.testTag("tutorial_upload_screenshots_btn")
                            ) {
                                Icon(Icons.Default.AddPhotoAlternate, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Upload Screenshots")
                            }
                        }

                        if (state.attachedVideoLabel != null || state.attachedScreenshotLabels.isNotEmpty()) {
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = "Attached: ${state.attachedVideoLabel ?: "${state.attachedScreenshotLabels.size} screenshot(s)"} (${state.attachedFrameCount} frame(s) sampled)",
                                style = MaterialTheme.typography.labelMedium,
                                color = NyvoraSuccess
                            )
                        }

                        Spacer(modifier = Modifier.height(10.dp))
                        OutlinedTextField(
                            value = state.manualTranscriptInput,
                            onValueChange = { viewModel.updateTutorialManualTranscript(it) },
                            label = { Text("Paste Transcript or Step Instructions") },
                            placeholder = { Text("e.g. Open Settings -> About phone -> tap OS version 7 times...") },
                            minLines = 2,
                            maxLines = 5,
                            colors = nyvoraGlassTextFieldColors(),
                            modifier = Modifier.fillMaxWidth().testTag("tutorial_manual_input")
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        LiquidGlassTonalButton(
                            onClick = { viewModel.analyzeManualTutorialInput() },
                            enabled = !state.isBusy && state.manualTranscriptInput.isNotBlank(),
                            modifier = Modifier.fillMaxWidth().testTag("tutorial_analyze_manual_btn")
                        ) {
                            Text("Understand Pasted Instructions")
                        }
                    }
                }

                // 3. Device Compatibility Snapshot
                state.compatibilityReport?.let { compat ->
                    item {
                        NyvoraCard {
                            Text("Device Compatibility Profile", style = MaterialTheme.typography.titleSmall)
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = "${compat.manufacturer} ${compat.model} • ${compat.osUiFlavor}",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                StatusPill(
                                    label = "Dev Options: ${if (compat.developerOptionsEnabled) "Enabled" else "Off"}",
                                    tone = if (compat.developerOptionsEnabled) PillTone.SUCCESS else PillTone.NEUTRAL
                                )
                                StatusPill(
                                    label = "Accessibility: ${if (compat.accessibilityConnected) "Connected" else "Off"}",
                                    tone = if (compat.accessibilityConnected) PillTone.SUCCESS else PillTone.WARNING
                                )
                                StatusPill(
                                    label = "Wireless ADB: ${if (compat.wirelessAdbSessionConnected) "Connected" else "Standby"}",
                                    tone = if (compat.wirelessAdbSessionConnected) PillTone.BLUE else PillTone.NEUTRAL
                                )
                            }
                            if (compat.compatibilityCaveats.isNotEmpty()) {
                                Spacer(modifier = Modifier.height(8.dp))
                                compat.compatibilityCaveats.forEach { caveat ->
                                    Text(
                                        text = "• $caveat",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(top = 2.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                // 4. Tutorial Analysis & Ad-Filter Summary
                state.analysisResult?.let { analysis ->
                    item {
                        NyvoraCard {
                            Text("Understood Tutorial & Ad Filter", style = MaterialTheme.typography.titleSmall)
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(analysis.tutorialTitle, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.tertiary)
                            Spacer(modifier = Modifier.height(4.dp))
                            Text("Goal: ${analysis.goalSummary}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface)
                            Text("Tutorial Device Assumed: ${analysis.tutorialTargetDevice}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            if (analysis.deviceAdaptationSummary.isNotBlank()) {
                                Spacer(modifier = Modifier.height(4.dp))
                                Text("Device Adaptation: ${analysis.deviceAdaptationSummary}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            if (analysis.extractionConfidenceNote.isNotBlank()) {
                                Spacer(modifier = Modifier.height(4.dp))
                                Text("Source Basis: ${analysis.extractionConfidenceNote}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            if (analysis.filteredOutAdNotes.isNotEmpty()) {
                                Spacer(modifier = Modifier.height(8.dp))
                                Text(
                                    text = "Filtered Ads / Non-Instructional Content (${analysis.filteredOutAdNotes.size}):",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = NyvoraWarning
                                )
                                analysis.filteredOutAdNotes.forEach { ad ->
                                    Text("• $ad", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }
                }

                // 5. Execution Plan Controls & Steps
                if (state.stepPlans.isNotEmpty()) {
                    item {
                        NyvoraCard {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = "Step-by-Step Execution Plan (${state.stepPlans.size})",
                                    style = MaterialTheme.typography.titleMedium
                                )
                            }
                            Spacer(modifier = Modifier.height(10.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                LiquidGlassButton(
                                    onClick = { viewModel.requestConfirmationToExecutePlan() },
                                    enabled = !state.isBusy,
                                    modifier = Modifier.weight(1f).testTag("tutorial_confirm_execute_btn")
                                ) {
                                    Icon(Icons.Default.CheckCircle, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Confirm & Run Plan")
                                }
                                LiquidGlassTonalButton(
                                    onClick = { viewModel.cancelTutorialExecution() },
                                    modifier = Modifier.testTag("tutorial_cancel_plan_btn")
                                ) {
                                    Text("Cancel")
                                }
                            }
                        }
                    }

                    items(state.stepPlans, key = { "${it.stepOrder}_${it.instructionTitle}" }) { step ->
                        TutorialStepPlanCard(
                            step = step,
                            isBusy = state.isBusy,
                            onRunStep = { pendingSingleStepConfirm = step },
                            onMarkManualDone = { viewModel.markTutorialManualStepDone(step.stepOrder) }
                        )
                    }
                }

                // 6. Execution & Verification Log
                if (state.executionLog.isNotEmpty()) {
                    item {
                        NyvoraCard {
                            Text("Execution & Verification Log", style = MaterialTheme.typography.titleSmall)
                            Spacer(modifier = Modifier.height(8.dp))
                            state.executionLog.take(15).forEach { log ->
                                Text(
                                    text = "[${log.category}] ${log.message}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (log.isError) NyvoraError else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(vertical = 2.dp)
                                )
                            }
                        }
                    }
                }

                item { Spacer(modifier = Modifier.height(24.dp)) }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TutorialStepPlanCard(
    step: TutorialStepPlan,
    isBusy: Boolean,
    onRunStep: () -> Unit,
    onMarkManualDone: () -> Unit
) {
    val borderCol = when (step.executionStatus) {
        TutorialStepExecutionStatus.VERIFIED, TutorialStepExecutionStatus.MANUAL_DONE -> NyvoraSuccess
        TutorialStepExecutionStatus.BLOCKED, TutorialStepExecutionStatus.FAILED -> NyvoraError
        else -> MaterialTheme.colorScheme.outline
    }

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = if (step.safetyVerdict == TutorialCommandSafetyVerdict.BLOCKED_DANGEROUS_OR_RESTRICTED) NyvoraErrorSoft else MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, borderCol),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("tutorial_step_card_${step.stepOrder}")
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = "${step.stepOrder}. ${step.instructionTitle}",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f)
                )
                if (step.timestampHint.isNotBlank()) {
                    StatusPill(label = step.timestampHint, tone = PillTone.NEUTRAL)
                }
            }

            Spacer(modifier = Modifier.height(6.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                StatusPill(
                    label = step.compatibilityStatus.label,
                    tone = when (step.compatibilityStatus) {
                        TutorialStepCompatibility.SUPPORTED_AUTO -> PillTone.BLUE
                        TutorialStepCompatibility.MANUAL_REQUIRED -> PillTone.WARNING
                        TutorialStepCompatibility.UNSUPPORTED_OR_BLOCKED -> PillTone.ERROR
                    }
                )
                StatusPill(
                    label = step.executionStatus.label,
                    tone = when (step.executionStatus) {
                        TutorialStepExecutionStatus.VERIFIED, TutorialStepExecutionStatus.MANUAL_DONE -> PillTone.SUCCESS
                        TutorialStepExecutionStatus.BLOCKED, TutorialStepExecutionStatus.FAILED, TutorialStepExecutionStatus.CANCELLED -> PillTone.ERROR
                        TutorialStepExecutionStatus.EXECUTED -> PillTone.BLUE
                        else -> PillTone.NEUTRAL
                    }
                )
            }

            Spacer(modifier = Modifier.height(8.dp))
            Text(step.sourceDetail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface)

            if (step.uiMenuPath.isNotBlank()) {
                Spacer(modifier = Modifier.height(4.dp))
                Text("Menu Path: ${step.uiMenuPath}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.tertiary)
            }

            if (step.proposedCommand.isNotBlank()) {
                Spacer(modifier = Modifier.height(4.dp))
                Text("Command Check: `${step.proposedCommand}` (${step.safetyVerdict.label})", style = MaterialTheme.typography.bodySmall, color = NyvoraWarning)
            }

            if (step.compatibilityNote.isNotBlank()) {
                Spacer(modifier = Modifier.height(4.dp))
                Text(step.compatibilityNote, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }

            if (step.verificationResult.isNotBlank()) {
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "Verification: ${step.verificationResult}",
                    style = MaterialTheme.typography.bodySmall,
                    color = if (step.executionStatus == TutorialStepExecutionStatus.FAILED || step.executionStatus == TutorialStepExecutionStatus.BLOCKED) NyvoraError else NyvoraSuccess
                )
            }

            if (step.recoveryHint.isNotBlank() &&
                (step.executionStatus == TutorialStepExecutionStatus.FAILED ||
                    step.executionStatus == TutorialStepExecutionStatus.BLOCKED ||
                    step.compatibilityStatus == TutorialStepCompatibility.MANUAL_REQUIRED)
            ) {
                Spacer(modifier = Modifier.height(4.dp))
                Text("Recovery / Tip: ${step.recoveryHint}", style = MaterialTheme.typography.bodySmall, color = NyvoraWarning)
            }

            Spacer(modifier = Modifier.height(8.dp))
            when (step.actionType) {
                TutorialActionType.BLOCKED_UNSAFE_COMMAND -> {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Block, contentDescription = null, tint = NyvoraError, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Execution disabled by safety guard", style = MaterialTheme.typography.labelMedium, color = NyvoraError)
                    }
                }
                TutorialActionType.MANUAL_USER_STEP -> {
                    LiquidGlassTonalButton(
                        onClick = onMarkManualDone,
                        enabled = step.executionStatus != TutorialStepExecutionStatus.MANUAL_DONE,
                        modifier = Modifier.testTag("tutorial_manual_done_${step.stepOrder}")
                    ) {
                        Icon(Icons.Default.TouchApp, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(if (step.executionStatus == TutorialStepExecutionStatus.MANUAL_DONE) "Completed Manually" else "Mark Manual Step Done")
                    }
                }
                else -> {
                    LiquidGlassTonalButton(
                        onClick = onRunStep,
                        enabled = !isBusy && step.executionStatus != TutorialStepExecutionStatus.VERIFIED,
                        modifier = Modifier.testTag("tutorial_run_step_${step.stepOrder}")
                    ) {
                        Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(if (step.executionStatus == TutorialStepExecutionStatus.VERIFIED) "Verified" else "Run This Step")
                    }
                }
            }
        }
    }
}
