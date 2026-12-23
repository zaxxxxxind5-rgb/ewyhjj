package com.example.features.agents

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.domain.orchestration.AgentToolRegistry
import com.example.domain.orchestration.SpecialistAgentSpec
import com.example.domain.orchestration.SpecialistCapabilityTier
import com.example.domain.orchestration.TaskNode
import com.example.domain.orchestration.TaskNodeStatus
import com.example.domain.orchestration.ToolSpec
import com.example.features.main.NyvoraViewModel
import com.example.ui.components.LiquidGlassButton
import com.example.ui.components.LiquidGlassTonalButton
import com.example.ui.components.NyvoraAvatarBackgroundShell
import com.example.ui.components.NyvoraCard
import com.example.ui.components.NyvoraScreenTopBar
import com.example.ui.components.PillTone
import com.example.ui.components.StatusPill
import com.example.ui.theme.NyvoraGlassTintBlue
import com.example.ui.components.nyvoraGlassDialogContainerColor
import com.example.ui.components.nyvoraGlassDialogTitleColor
import com.example.ui.components.nyvoraGlassDialogTextColor
import com.example.ui.components.nyvoraGlassDialogShape

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LiveAgentWorkspaceScreen(
    viewModel: NyvoraViewModel,
    onBack: () -> Unit
) {
    BackHandler { onBack() }

    val activeRun by viewModel.activeWorkspaceRun.collectAsStateWithLifecycle()
    val history by viewModel.workspaceRunHistory.collectAsStateWithLifecycle()
    val recoverable by viewModel.recoverableWorkspaceRuns.collectAsStateWithLifecycle()
    val workspaceError by viewModel.workspaceError.collectAsStateWithLifecycle()
    val clipboard = LocalClipboardManager.current

    var objectiveInput by remember { mutableStateOf("") }
    var forceDirect by remember { mutableStateOf(false) }
    var useAiPlanner by remember { mutableStateOf(true) }
    var selectedTab by remember { mutableIntStateOf(0) } // 0=Tasks, 1=Collab, 2=Deliverable, 3=Specialists, 4=History, 5=Tools
    var inspectedNode by remember { mutableStateOf<TaskNode?>(null) }
    var showCreateSpecialist by remember { mutableStateOf(false) }
    var specialistRefreshKey by remember { mutableIntStateOf(0) }

    val specialists = remember(specialistRefreshKey, history.size) {
        viewModel.getAllSpecialistSpecs()
    }
    val registeredTools = remember { AgentToolRegistry.allTools }

    NyvoraAvatarBackgroundShell {
        Column(modifier = Modifier.fillMaxSize()) {
            NyvoraScreenTopBar(
                title = "Live Agent Workspace",
                subtitle = "${specialists.size} specialists • DAG orchestration & real task states",
                onBack = onBack
            )

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Recovery banner for unfinished runs persisted across restarts
                if (recoverable.isNotEmpty()) {
                    item {
                        NyvoraCard(modifier = Modifier.fillMaxWidth().testTag("workspace_recovery_banner")) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.Warning, contentDescription = null, tint = MaterialTheme.colorScheme.tertiary)
                                Spacer(modifier = Modifier.width(8.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("Recover Unfinished Tasks (${recoverable.size})", style = MaterialTheme.typography.titleSmall)
                                    Text(
                                        text = "Completed nodes are preserved so resuming will not duplicate finished work.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.height(6.dp))
                            recoverable.take(3).forEach { rec ->
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp)
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(rec.objective.take(56), style = MaterialTheme.typography.labelLarge)
                                        Text("${rec.completedCount}/${rec.totalCount} done • ${rec.overallStatus.label}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                    LiquidGlassTonalButton(
                                        onClick = { viewModel.resumeWorkspaceRun(rec.planId) },
                                        modifier = Modifier.testTag("resume_run_${rec.planId}")
                                    ) {
                                        Text("Resume")
                                    }
                                }
                            }
                        }
                    }
                }

                // Task Composer
                item {
                    NyvoraCard(modifier = Modifier.fillMaxWidth()) {
                        OutlinedTextField(
                            value = objectiveInput,
                            onValueChange = { objectiveInput = it },
                            label = { Text("Describe any task or goal") },
                            placeholder = { Text("e.g. Research Android 15 security, design Compose architecture, and draft a test plan") },
                            minLines = 2,
                            maxLines = 4,
                            modifier = Modifier.fillMaxWidth().testTag("workspace_objective_input")
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Switch(checked = forceDirect, onCheckedChange = { forceDirect = it })
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Direct (1 agent)", style = MaterialTheme.typography.bodySmall)
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Switch(checked = useAiPlanner && !forceDirect, enabled = !forceDirect, onCheckedChange = { useAiPlanner = it })
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("AI Planner", style = MaterialTheme.typography.bodySmall)
                            }
                        }
                        if (!workspaceError.isNullOrBlank()) {
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(workspaceError.orEmpty(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        LiquidGlassButton(
                            onClick = {
                                viewModel.launchWorkspaceTask(
                                    objective = objectiveInput,
                                    forceDirect = forceDirect,
                                    useAiPlanner = useAiPlanner
                                )
                                selectedTab = 0
                            },
                            enabled = objectiveInput.isNotBlank(),
                            modifier = Modifier.fillMaxWidth().testTag("workspace_run_button")
                        ) {
                            Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(if (forceDirect) "Run Direct" else "Plan & Execute")
                        }
                    }
                }

                // Active Run Real-Time Overview
                activeRun?.let { run ->
                    item {
                        NyvoraCard(modifier = Modifier.fillMaxWidth().testTag("workspace_active_run_card")) {
                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(run.objective, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
                                    Text(
                                        text = "${run.complexity.label} • ${if (run.usedDirectPath) "Direct Path" else "${run.totalCount} DAG nodes"} • ${run.completedCount}/${run.totalCount} completed",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                StatusPill(label = run.overallStatus.label, tone = statusToPillTone(run.overallStatus))
                            }
                            Spacer(modifier = Modifier.height(6.dp))
                            if (run.totalCount > 0) {
                                LinearProgressIndicator(
                                    progress = { run.realProgressFraction },
                                    modifier = Modifier.fillMaxWidth()
                                )
                            } else if (run.overallStatus == TaskNodeStatus.PLANNING) {
                                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                            }
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = run.verificationSummary.ifBlank { run.rationale },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                if (run.overallStatus.isActive) {
                                    LiquidGlassTonalButton(
                                        onClick = { viewModel.cancelWorkspaceRun(run.planId) },
                                        modifier = Modifier.testTag("workspace_cancel_run")
                                    ) {
                                        Icon(Icons.Default.Cancel, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text("Cancel")
                                    }
                                }
                                if (run.canRetryFailed) {
                                    LiquidGlassTonalButton(
                                        onClick = { viewModel.resumeWorkspaceRun(run.planId, retryFailedOnly = true) },
                                        modifier = Modifier.testTag("workspace_retry_failed")
                                    ) {
                                        Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text("Retry Failed")
                                    }
                                }
                                if (run.canResume && !run.overallStatus.isActive) {
                                    LiquidGlassTonalButton(
                                        onClick = { viewModel.resumeWorkspaceRun(run.planId, retryFailedOnly = false) }
                                    ) {
                                        Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text("Resume")
                                    }
                                }
                                if (run.finalDeliverable.isNotBlank()) {
                                    LiquidGlassTonalButton(
                                        onClick = { viewModel.speakAgentOutput(run.finalDeliverable) },
                                        modifier = Modifier.testTag("workspace_speak_deliverable")
                                    ) {
                                        Icon(Icons.Default.VolumeUp, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text("Speak")
                                    }
                                }
                            }
                        }
                    }
                }

                // Section Tabs
                item {
                    val tabs = listOf(
                        "Tasks (${activeRun?.totalCount ?: 0})",
                        "Collaboration (${(activeRun?.messages?.size ?: 0) + (activeRun?.decisions?.size ?: 0)})",
                        "Deliverable",
                        "Specialists (${specialists.size})",
                        "History (${history.size})",
                        "Tools (${registeredTools.size})"
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        tabs.forEachIndexed { idx, label ->
                            FilterChip(
                                selected = selectedTab == idx,
                                onClick = { selectedTab = idx },
                                label = { Text(label) },
                                modifier = Modifier.testTag("workspace_tab_$idx")
                            )
                        }
                    }
                }

                when (selectedTab) {
                    0 -> {
                        val nodes = activeRun?.nodes.orEmpty()
                        if (nodes.isEmpty()) {
                            item {
                                NyvoraCard(modifier = Modifier.fillMaxWidth()) {
                                    Text("No task nodes yet. Enter an objective above to plan and run specialists.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        } else {
                            items(nodes, key = { "${it.planId}_${it.nodeId}" }) { node ->
                                Surface(
                                    shape = RoundedCornerShape(16.dp),
                                    color = MaterialTheme.colorScheme.surface,
                                    border = BorderStroke(1.dp, if (node.status.isActive) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.outline),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { inspectedNode = node }
                                        .testTag("workspace_node_${node.nodeId}")
                                ) {
                                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text("${node.nodeId.uppercase()} • ${node.title}", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
                                                Text(node.agentName, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.tertiary)
                                            }
                                            StatusPill(label = node.status.label, tone = statusToPillTone(node.status))
                                        }
                                        Text("Why selected: ${node.selectionReason}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        if (node.dependsOn.isNotEmpty()) {
                                            Text("Depends on: ${node.dependsOn.joinToString(", ").uppercase()}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        }
                                        if (node.assignedModelId.isNotBlank()) {
                                            Text("Model: ${node.assignedProviderId} / ${node.assignedModelId}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        }
                                        val highlight = node.capabilityBlocker ?: node.errorMessage
                                        if (!highlight.isNullOrBlank()) {
                                            Text(highlight, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                                        }
                                    }
                                }
                            }
                        }
                    }

                    1 -> {
                        val run = activeRun
                        if (run == null || (run.messages.isEmpty() && run.decisions.isEmpty() && run.conflicts.isEmpty())) {
                            item {
                                NyvoraCard(modifier = Modifier.fillMaxWidth()) {
                                    Text("No collaboration events recorded yet for this run.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        } else {
                            if (run.conflicts.isNotEmpty()) {
                                items(run.conflicts, key = { it.id }) { c ->
                                    NyvoraCard(modifier = Modifier.fillMaxWidth()) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            StatusPill(label = if (c.resolved) "RESOLVED CONFLICT" else "CONFLICT FLAGGED", tone = if (c.resolved) PillTone.BLUE else PillTone.WARNING)
                                            Spacer(modifier = Modifier.width(8.dp))
                                            Text(c.topic, style = MaterialTheme.typography.titleSmall)
                                        }
                                        Spacer(modifier = Modifier.height(4.dp))
                                        c.conflictingClaims.forEach { Text("• $it", style = MaterialTheme.typography.bodySmall) }
                                        Text("Resolution: ${c.resolution}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.tertiary)
                                    }
                                }
                            }
                            items(run.decisions.reversed(), key = { it.id }) { d ->
                                NyvoraCard(modifier = Modifier.fillMaxWidth()) {
                                    StatusPill(label = "DECISION • ${d.stage}", tone = PillTone.BLUE)
                                    Spacer(modifier = Modifier.height(4.dp))
                                    Text(d.summary, style = MaterialTheme.typography.titleSmall)
                                    Text(d.rationale, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                            items(run.messages.reversed(), key = { it.id }) { m ->
                                Surface(
                                    shape = RoundedCornerShape(14.dp),
                                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Text("${m.fromAgentName} → ${m.toAgentId} [${m.type.label}]", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.tertiary)
                                        Text(m.summary, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface)
                                    }
                                }
                            }
                        }
                    }

                    2 -> {
                        val deliv = activeRun?.finalDeliverable.orEmpty()
                        item {
                            NyvoraCard(modifier = Modifier.fillMaxWidth()) {
                                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                                    Text("Final Deliverable", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                                    if (deliv.isNotBlank()) {
                                        IconButton(onClick = { clipboard.setText(AnnotatedString(deliv)) }) {
                                            Icon(Icons.Default.ContentCopy, contentDescription = "Copy deliverable")
                                        }
                                        IconButton(onClick = { viewModel.speakAgentOutput(deliv) }) {
                                            Icon(Icons.Default.VolumeUp, contentDescription = "Speak deliverable")
                                        }
                                    }
                                }
                                Text(
                                    text = deliv.ifBlank { "Deliverable will appear here once execution completes." },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }

                    3 -> {
                        item {
                            LiquidGlassTonalButton(
                                onClick = { showCreateSpecialist = true },
                                modifier = Modifier.fillMaxWidth().testTag("create_dynamic_specialist_button")
                            ) {
                                Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Add Dynamic Specialist Role")
                            }
                        }
                        items(specialists, key = { it.id }) { spec ->
                            SpecialistSpecCard(spec)
                        }
                    }

                    4 -> {
                        if (history.isEmpty()) {
                            item {
                                NyvoraCard(modifier = Modifier.fillMaxWidth()) {
                                    Text("No past workspace runs persisted yet.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        } else {
                            items(history, key = { it.planId }) { run ->
                                Surface(
                                    shape = RoundedCornerShape(14.dp),
                                    color = if (activeRun?.planId == run.planId) MaterialTheme.colorScheme.surfaceContainerHigh else MaterialTheme.colorScheme.surface,
                                    border = BorderStroke(1.dp, if (activeRun?.planId == run.planId) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.outline),
                                    modifier = Modifier.fillMaxWidth().clickable {
                                        viewModel.selectWorkspaceRun(run.planId)
                                        selectedTab = 0
                                    }
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(12.dp)) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(run.objective, style = MaterialTheme.typography.titleSmall, maxLines = 2)
                                            Text("${run.complexity.label} • ${run.completedCount}/${run.totalCount} done • ${run.overallStatus.label}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        }
                                        IconButton(onClick = { viewModel.deleteWorkspaceRun(run.planId) }) {
                                            Icon(Icons.Default.Delete, contentDescription = "Delete run", tint = MaterialTheme.colorScheme.error)
                                        }
                                    }
                                }
                            }
                        }
                    }

                    5 -> {
                        item {
                            NyvoraCard(modifier = Modifier.fillMaxWidth()) {
                                Text("Registered Tool Contracts (${registeredTools.size})", style = MaterialTheme.typography.titleSmall)
                                Text(
                                    text = "Every tool connected to NYVORA's orchestrator with real permissions, input/output formats, execution handlers, and honest capability status.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        items(registeredTools, key = { it.id }) { tool ->
                            ToolSpecCard(tool)
                        }
                    }
                }
            }
        }
    }

    inspectedNode?.let { node ->
        AlertDialog(
            containerColor = nyvoraGlassDialogContainerColor(),
            titleContentColor = nyvoraGlassDialogTitleColor(),
            textContentColor = nyvoraGlassDialogTextColor(),
            shape = nyvoraGlassDialogShape(),
            tonalElevation = 0.dp,
            onDismissRequest = { inspectedNode = null },
            title = { Text("${node.agentName} • ${node.title}") },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    StatusPill(label = node.status.label, tone = statusToPillTone(node.status))
                    Text("Objective: ${node.objective}", style = MaterialTheme.typography.bodySmall)
                    Text("Why selected: ${node.selectionReason}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (node.assignedModelId.isNotBlank()) {
                        Text("Assigned model: ${node.assignedProviderId} / ${node.assignedModelId}", style = MaterialTheme.typography.labelSmall)
                    }
                    if (!node.capabilityBlocker.isNullOrBlank()) {
                        Text("Capability blocker: ${node.capabilityBlocker}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    }
                    if (!node.errorMessage.isNullOrBlank()) {
                        Text("Error: ${node.errorMessage}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    }
                    if (node.verificationNotes.isNotBlank()) {
                        Text("Verification: ${node.verificationNotes}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.tertiary)
                    }
                    if (node.attemptHistory.isNotEmpty()) {
                        HorizontalDivider()
                        Text("Attempts:", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                        node.attemptHistory.forEach { Text("• $it", style = MaterialTheme.typography.labelSmall) }
                    }
                    if (node.outputText.isNotBlank()) {
                        HorizontalDivider()
                        Text("Output:", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                        Text(node.outputText, style = MaterialTheme.typography.bodySmall)
                    }
                }
            },
            confirmButton = {
                if (node.status == TaskNodeStatus.FAILED) {
                    TextButton(onClick = {
                        viewModel.retrySingleWorkspaceNode(node.planId, node.nodeId)
                        inspectedNode = null
                    }) { Text("Retry Node") }
                } else {
                    TextButton(onClick = { inspectedNode = null }) { Text("Close") }
                }
            },
            dismissButton = {
                if (node.status == TaskNodeStatus.FAILED) {
                    TextButton(onClick = { inspectedNode = null }) { Text("Close") }
                }
            }
        )
    }

    if (showCreateSpecialist) {
        var name by remember { mutableStateOf("") }
        var role by remember { mutableStateOf("") }
        var desc by remember { mutableStateOf("") }
        AlertDialog(
            containerColor = nyvoraGlassDialogContainerColor(),
            titleContentColor = nyvoraGlassDialogTitleColor(),
            textContentColor = nyvoraGlassDialogTextColor(),
            shape = nyvoraGlassDialogShape(),
            tonalElevation = 0.dp,
            onDismissRequest = { showCreateSpecialist = false },
            title = { Text("Create Dynamic Specialist") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Specialist Name") }, singleLine = true)
                    OutlinedTextField(value = role, onValueChange = { role = it }, label = { Text("Role / Responsibility") }, singleLine = true)
                    OutlinedTextField(value = desc, onValueChange = { desc = it }, label = { Text("Description") })
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.createDynamicSpecialist(name, role, desc)
                        specialistRefreshKey++
                        showCreateSpecialist = false
                    },
                    enabled = name.isNotBlank() && role.isNotBlank()
                ) { Text("Create") }
            },
            dismissButton = {
                TextButton(onClick = { showCreateSpecialist = false }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun SpecialistSpecCard(spec: SpecialistAgentSpec) {
    val tierTone = when (spec.capabilityTier) {
        SpecialistCapabilityTier.AVAILABLE -> PillTone.SUCCESS
        SpecialistCapabilityTier.PERMISSION_REQUIRED -> PillTone.WARNING
        SpecialistCapabilityTier.API_KEY_REQUIRED -> PillTone.BLUE
        SpecialistCapabilityTier.UNAVAILABLE_ON_DEVICE -> PillTone.ERROR
    }
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(spec.name, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
                    Text("${spec.category} • ${spec.role}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                StatusPill(label = spec.capabilityTier.label, tone = tierTone)
            }
            Text(spec.description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (spec.requirementNote.isNotBlank()) {
                Text("Requirement: ${spec.requirementNote}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
            }
        }
    }
}

@Composable
private fun ToolSpecCard(tool: ToolSpec) {
    val tierTone = when (tool.capabilityTier) {
        SpecialistCapabilityTier.AVAILABLE -> PillTone.SUCCESS
        SpecialistCapabilityTier.PERMISSION_REQUIRED -> PillTone.WARNING
        SpecialistCapabilityTier.API_KEY_REQUIRED -> PillTone.BLUE
        SpecialistCapabilityTier.UNAVAILABLE_ON_DEVICE -> PillTone.ERROR
    }
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        modifier = Modifier.fillMaxWidth().testTag("workspace_tool_card_${tool.id}")
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(tool.displayName, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
                    Text(tool.executionHandler, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.tertiary)
                }
                StatusPill(label = tool.capabilityTier.label, tone = tierTone)
            }
            Text(tool.description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text("Input: ${tool.inputFormat}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurface)
            Text("Output: ${tool.outputFormat}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurface)
            if (tool.requiredPermissions.isNotEmpty()) {
                Text("Permissions: ${tool.requiredPermissions.joinToString(", ")}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text("On error: ${tool.errorBehavior}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (tool.requirementNote.isNotBlank()) {
                Text("Requirement: ${tool.requirementNote}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
            }
        }
    }
}

private fun statusToPillTone(status: TaskNodeStatus): PillTone = when (status) {
    TaskNodeStatus.COMPLETED -> PillTone.SUCCESS
    TaskNodeStatus.RUNNING, TaskNodeStatus.PLANNING, TaskNodeStatus.REVIEWING -> PillTone.BLUE
    TaskNodeStatus.WAITING -> PillTone.NEUTRAL
    TaskNodeStatus.BLOCKED -> PillTone.WARNING
    TaskNodeStatus.FAILED, TaskNodeStatus.CANCELLED -> PillTone.ERROR
}
