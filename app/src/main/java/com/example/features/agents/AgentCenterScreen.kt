package com.example.features.agents

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Cancel
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Psychology
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.Smartphone
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.core.database.AgentTaskEntity
import com.example.core.database.CustomAgentEntity
import com.example.data.ai.MultiProviderCatalog
import com.example.domain.agents.AgentDefinition
import com.example.domain.agents.AgentRuntimeSnapshot
import com.example.domain.agents.AgentStatus
import com.example.domain.agents.AgentToolCatalog
import com.example.features.main.NyvoraViewModel
import com.example.ui.components.LiquidGlassButton
import com.example.ui.components.LiquidGlassTonalButton
import com.example.ui.components.NyvoraCard
import com.example.ui.theme.NyvoraError
import com.example.ui.theme.NyvoraSky
import com.example.ui.theme.NyvoraSuccess
import com.example.ui.theme.NyvoraWarning
import com.example.ui.components.nyvoraGlassDialogContainerColor
import com.example.ui.components.nyvoraGlassDialogTitleColor
import com.example.ui.components.nyvoraGlassDialogTextColor
import com.example.ui.components.nyvoraGlassDialogShape

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AgentCenterScreen(
    viewModel: NyvoraViewModel,
    onBack: () -> Unit,
    onOpenWorkspace: () -> Unit = {}
) {
    BackHandler { onBack() }

    val agents by viewModel.allAgents.collectAsStateWithLifecycle()
    val customEntities by viewModel.customAgentEntities.collectAsStateWithLifecycle()
    val statuses by viewModel.agentStatuses.collectAsStateWithLifecycle()
    val tasks by viewModel.agentTasks.collectAsStateWithLifecycle()
    val resumable by viewModel.resumableAgentTasks.collectAsStateWithLifecycle()
    val feedback by viewModel.agentFeedback.collectAsStateWithLifecycle()
    val lastOutcome by viewModel.lastOrchestrationOutcome.collectAsStateWithLifecycle()

    var taskPrompt by remember { mutableStateOf("") }
    var autoSelectAgent by remember { mutableStateOf(true) }
    var selectedAgentId by remember { mutableStateOf(agents.firstOrNull()?.id ?: "agent_personal") }
    var showCreateDialog by remember { mutableStateOf(false) }
    var editingEntity by remember { mutableStateOf<CustomAgentEntity?>(null) }
    var detailAgent by remember { mutableStateOf<AgentDefinition?>(null) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp, vertical = 8.dp)
    ) {
        // Header
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth()
        ) {
            IconButton(
                onClick = onBack,
                modifier = Modifier.testTag("agent_center_back")
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                    contentDescription = "Back",
                    tint = MaterialTheme.colorScheme.onSurface
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Agent Center",
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "${agents.size} agents (${agents.count { it.isBuiltIn }} built-in, ${customEntities.size} custom)",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            LiquidGlassTonalButton(
                onClick = onOpenWorkspace,
                modifier = Modifier.testTag("open_live_workspace_button")
            ) {
                Text("Workspace")
            }
            IconButton(
                onClick = {
                    editingEntity = null
                    showCreateDialog = true
                },
                modifier = Modifier.testTag("create_custom_agent_button")
            ) {
                Icon(
                    imageVector = Icons.Outlined.Add,
                    contentDescription = "Create Custom Agent",
                    tint = NyvoraSky
                )
            }
        }

        Spacer(Modifier.height(8.dp))

        LazyColumn(
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
            // Task Assignment Composer
            item {
                NyvoraCard(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.padding(14.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Outlined.AutoAwesome,
                                    contentDescription = null,
                                    tint = NyvoraSky,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = "Assign Task to Agent Ecosystem",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }

                        OutlinedTextField(
                            value = taskPrompt,
                            onValueChange = { taskPrompt = it },
                            label = { Text("Describe your task or objective") },
                            placeholder = { Text("e.g., Research Kotlin Compose performance tips & review security risks") },
                            minLines = 2,
                            maxLines = 4,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("agent_task_input")
                        )

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = "Let ARMAN JARVIS decide (auto-orchestrate)",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.weight(1f)
                            )
                            Switch(
                                checked = autoSelectAgent,
                                onCheckedChange = { autoSelectAgent = it },
                                modifier = Modifier.testTag("agent_auto_select_toggle")
                            )
                        }

                        if (!autoSelectAgent) {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                agents.filter { it.isEnabled }.forEach { ag ->
                                    FilterChip(
                                        selected = selectedAgentId == ag.id,
                                        onClick = { selectedAgentId = ag.id },
                                        label = { Text(ag.name, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                                    )
                                }
                            }
                        }

                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            LiquidGlassButton(
                                onClick = {
                                    viewModel.assignAgentTask(
                                        objective = taskPrompt,
                                        forcedAgentId = if (autoSelectAgent) null else selectedAgentId,
                                        autoSelect = autoSelectAgent
                                    )
                                    taskPrompt = ""
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("agent_run_task_button")
                            ) {
                                Icon(Icons.Outlined.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Run Task")
                            }
                            LiquidGlassTonalButton(
                                onClick = {
                                    editingEntity = null
                                    showCreateDialog = true
                                }
                            ) {
                                Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("New Agent")
                            }
                        }

                        if (!feedback.isNullOrBlank()) {
                            Text(
                                text = feedback.orEmpty(),
                                style = MaterialTheme.typography.bodySmall,
                                color = NyvoraSky
                            )
                        }
                    }
                }
            }

            // Latest Orchestrator Synthesis Result
            lastOutcome?.let { outcome ->
                item {
                    NyvoraCard(modifier = Modifier.fillMaxWidth()) {
                        Column(
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.padding(14.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                                Text(
                                    text = "Latest Result • ${outcome.finalStatus.label}",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = agentStatusColor(outcome.finalStatus),
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.weight(1f)
                                )
                                IconButton(
                                    onClick = {
                                        viewModel.speakAgentOutput(
                                            text = outcome.combinedResponse.ifBlank { outcome.verificationSummary },
                                            agentId = outcome.contributors.firstOrNull()
                                        )
                                    },
                                    modifier = Modifier.testTag("agent_result_speak_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.VolumeUp,
                                        contentDescription = "Speak agent result",
                                        tint = NyvoraSky
                                    )
                                }
                            }
                            Text(
                                text = outcome.combinedResponse.ifBlank { outcome.verificationSummary },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
            }

            // Resumable / Active Tasks Banner
            if (resumable.isNotEmpty()) {
                item {
                    NyvoraCard(modifier = Modifier.fillMaxWidth()) {
                        Column(
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.padding(14.dp)
                        ) {
                            Text(
                                text = "Active / Resumable Tasks (${resumable.size})",
                                style = MaterialTheme.typography.titleSmall,
                                color = NyvoraWarning,
                                fontWeight = FontWeight.SemiBold
                            )
                            resumable.forEach { task ->
                                AgentTaskRow(
                                    task = task,
                                    onPause = { viewModel.pauseAgentTask(task.id) },
                                    onCancel = { viewModel.cancelAgentTask(task.id) },
                                    onResume = {
                                        viewModel.assignAgentTask(
                                            objective = task.objective,
                                            forcedAgentId = task.agentId,
                                            autoSelect = false
                                        )
                                    }
                                )
                            }
                        }
                    }
                }
            }

            // Agent Cards Section
            item {
                Text(
                    text = "Specialized & Custom Agents",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(top = 4.dp)
                )
            }

            items(agents, key = { it.id }) { agent ->
                val runtime = statuses[agent.id] ?: AgentRuntimeSnapshot(agentId = agent.id)
                val entity = if (!agent.isBuiltIn) customEntities.firstOrNull { it.id == agent.customEntityId } else null
                AgentCard(
                    agent = agent,
                    runtime = runtime,
                    customEntity = entity,
                    onClick = { detailAgent = agent },
                    onQuickAssign = {
                        autoSelectAgent = false
                        selectedAgentId = agent.id
                    },
                    onToggleEnabled = entity?.let { e -> { enabled -> viewModel.toggleCustomAgent(e, enabled) } },
                    onEdit = entity?.let { e ->
                        {
                            editingEntity = e
                            showCreateDialog = true
                        }
                    },
                    onDuplicate = entity?.let { e -> { viewModel.duplicateCustomAgent(e) } },
                    onDelete = entity?.let { e -> { viewModel.deleteCustomAgent(e.id) } }
                )
            }

            // Recent Task History
            if (tasks.isNotEmpty()) {
                item {
                    Text(
                        text = "Recent Agent Task History",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(top = 6.dp)
                    )
                }
                items(tasks.take(15), key = { it.id }) { task ->
                    AgentTaskRow(
                        task = task,
                        onPause = { viewModel.pauseAgentTask(task.id) },
                        onCancel = { viewModel.cancelAgentTask(task.id) },
                        onResume = {
                            viewModel.assignAgentTask(
                                objective = task.objective,
                                forcedAgentId = task.agentId,
                                autoSelect = false
                            )
                        }
                    )
                }
            }

            item { Spacer(Modifier.height(24.dp)) }
        }
    }

    detailAgent?.let { agent ->
        val agentTasks = tasks.filter { it.agentId == agent.id }.take(5)
        AlertDialog(
            containerColor = nyvoraGlassDialogContainerColor(),
            titleContentColor = nyvoraGlassDialogTitleColor(),
            textContentColor = nyvoraGlassDialogTextColor(),
            shape = nyvoraGlassDialogShape(),
            tonalElevation = 0.dp,
            onDismissRequest = { detailAgent = null },
            title = { Text(agent.name) },
            text = {
                Column(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.verticalScroll(rememberScrollState())
                ) {
                    Text(agent.role, style = MaterialTheme.typography.labelLarge, color = NyvoraSky)
                    Text(agent.description, style = MaterialTheme.typography.bodySmall)
                    Text(
                        text = "Capabilities: ${agent.capabilities.joinToString(", ")}",
                        style = MaterialTheme.typography.bodySmall
                    )
                    Text(
                        text = "Tools: ${agent.tools.joinToString(", ")}",
                        style = MaterialTheme.typography.bodySmall
                    )
                    Text(
                        text = "Memory access: ${if (agent.allowMemoryAccess) "Allowed" else "Blocked"} • Device execution: ${if (agent.allowTaskExecution) "Permission-gated" else "Draft / Read-only"}",
                        style = MaterialTheme.typography.labelSmall
                    )
                    if (agentTasks.isNotEmpty()) {
                        Spacer(Modifier.height(4.dp))
                        Text("Recent Runs:", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                        agentTasks.forEach { t ->
                            Text("• [${t.status}] ${t.objective.take(90)}", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { detailAgent = null }) { Text("Close") }
            }
        )
    }

    if (showCreateDialog) {
        CustomAgentEditorDialog(
            existing = editingEntity,
            onDismiss = {
                showCreateDialog = false
                editingEntity = null
            },
            onSave = { name, desc, role, personality, instructions, tools, providerId, memAccess, taskExec ->
                viewModel.saveCustomAgent(
                    existingId = editingEntity?.id ?: 0L,
                    existingSyncId = editingEntity?.syncId,
                    name = name,
                    description = desc,
                    role = role,
                    personality = personality,
                    instructions = instructions,
                    selectedTools = tools,
                    preferredProviderId = providerId,
                    allowMemoryAccess = memAccess,
                    allowTaskExecution = taskExec,
                    isEnabled = editingEntity?.isEnabled ?: true
                )
                showCreateDialog = false
                editingEntity = null
            }
        )
    }
}

@Composable
private fun AgentCard(
    agent: AgentDefinition,
    runtime: AgentRuntimeSnapshot,
    customEntity: CustomAgentEntity?,
    onClick: () -> Unit,
    onQuickAssign: () -> Unit,
    onToggleEnabled: ((Boolean) -> Unit)?,
    onEdit: (() -> Unit)?,
    onDuplicate: (() -> Unit)?,
    onDelete: (() -> Unit)?
) {
    val statusColor = agentStatusColor(runtime.status)
    NyvoraCard(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onClick() }
            .testTag("agent_card_${agent.id}")
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(14.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(38.dp)
                        .clip(CircleShape)
                        .background(statusColor.copy(alpha = 0.16f))
                        .border(1.dp, statusColor.copy(alpha = 0.5f), CircleShape)
                ) {
                    val icon = when (agent.id) {
                        "agent_security" -> Icons.Outlined.Security
                        "agent_android" -> Icons.Outlined.Smartphone
                        "agent_memory" -> Icons.Outlined.Psychology
                        else -> Icons.Outlined.AutoAwesome
                    }
                    Icon(icon, contentDescription = null, tint = statusColor, modifier = Modifier.size(20.dp))
                }
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (!agent.isBuiltIn) "${agent.name} (Custom)" else agent.name,
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = agent.role,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = statusColor.copy(alpha = 0.18f)
                ) {
                    Text(
                        text = runtime.status.label,
                        style = MaterialTheme.typography.labelSmall,
                        color = statusColor,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
            }

            Text(
                text = agent.description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )

            if (runtime.status == AgentStatus.WORKING) {
                LinearProgressIndicator(
                    progress = { runtime.progress.coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth()
                )
            }

            if (runtime.currentTask.isNotBlank()) {
                Text(
                    text = runtime.currentTask,
                    style = MaterialTheme.typography.labelSmall,
                    color = NyvoraSky,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = "Tools: ${agent.tools.take(3).joinToString(", ")}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                TextButton(onClick = onQuickAssign) {
                    Text("Select", color = NyvoraSky)
                }
            }

            if (customEntity != null) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.End,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    if (onToggleEnabled != null) {
                        Switch(
                            checked = customEntity.isEnabled,
                            onCheckedChange = onToggleEnabled
                        )
                        Spacer(Modifier.weight(1f))
                    }
                    onEdit?.let {
                        IconButton(onClick = it) {
                            Icon(Icons.Outlined.Edit, contentDescription = "Edit agent", tint = MaterialTheme.colorScheme.onSurface, modifier = Modifier.size(18.dp))
                        }
                    }
                    onDuplicate?.let {
                        IconButton(onClick = it) {
                            Icon(Icons.Outlined.ContentCopy, contentDescription = "Duplicate agent", tint = MaterialTheme.colorScheme.onSurface, modifier = Modifier.size(18.dp))
                        }
                    }
                    onDelete?.let {
                        IconButton(onClick = it) {
                            Icon(Icons.Outlined.Delete, contentDescription = "Delete agent", tint = NyvoraError, modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AgentTaskRow(
    task: AgentTaskEntity,
    onPause: () -> Unit,
    onCancel: () -> Unit,
    onResume: () -> Unit
) {
    val parsedStatus = AgentStatus.fromStored(task.status)
    val badgeColor = agentStatusColor(parsedStatus)
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.25f), RoundedCornerShape(14.dp))
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier.padding(12.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = task.agentName,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = parsedStatus.label,
                    style = MaterialTheme.typography.labelSmall,
                    color = badgeColor
                )
            }
            Text(
                text = task.objective,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            if (task.verificationSummary.isNotBlank()) {
                Text(
                    text = task.verificationSummary,
                    style = MaterialTheme.typography.labelSmall,
                    color = badgeColor,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (parsedStatus == AgentStatus.WORKING) {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    IconButton(onClick = onPause) {
                        Icon(Icons.Outlined.Pause, contentDescription = "Pause task", tint = NyvoraWarning, modifier = Modifier.size(18.dp))
                    }
                    IconButton(onClick = onCancel) {
                        Icon(Icons.Outlined.Cancel, contentDescription = "Cancel task", tint = NyvoraError, modifier = Modifier.size(18.dp))
                    }
                }
            } else if (parsedStatus == AgentStatus.PAUSED || parsedStatus == AgentStatus.WAITING_PERMISSION) {
                TextButton(onClick = onResume) {
                    Icon(Icons.Outlined.Refresh, contentDescription = null, tint = NyvoraSky, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Resume", color = NyvoraSky)
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CustomAgentEditorDialog(
    existing: CustomAgentEntity?,
    onDismiss: () -> Unit,
    onSave: (
        name: String,
        desc: String,
        role: String,
        personality: String,
        instructions: String,
        tools: Set<String>,
        providerId: String,
        memAccess: Boolean,
        taskExec: Boolean
    ) -> Unit
) {
    var name by remember { mutableStateOf(existing?.name.orEmpty()) }
    var description by remember { mutableStateOf(existing?.description.orEmpty()) }
    var role by remember { mutableStateOf(existing?.role.orEmpty()) }
    var personality by remember { mutableStateOf(existing?.personality ?: "Helpful, clear, and concise") }
    var instructions by remember { mutableStateOf(existing?.instructions.orEmpty()) }
    var selectedTools by remember {
        mutableStateOf(
            existing?.toolsCsv?.split(",")?.map { it.trim() }?.filter { it.isNotBlank() }?.toSet()
                ?: setOf("notes", "research")
        )
    }
    var providerId by remember { mutableStateOf(existing?.preferredProviderId ?: "firebase_gemini") }
    var allowMemory by remember { mutableStateOf(existing?.allowMemoryAccess ?: true) }
    var allowTasks by remember { mutableStateOf(existing?.allowTaskExecution ?: false) }

    AlertDialog(
        containerColor = nyvoraGlassDialogContainerColor(),
        titleContentColor = nyvoraGlassDialogTitleColor(),
        textContentColor = nyvoraGlassDialogTextColor(),
        shape = nyvoraGlassDialogShape(),
        tonalElevation = 0.dp,
        onDismissRequest = onDismiss,
        title = { Text(if (existing == null) "Create Custom Agent" else "Edit Custom Agent") },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.verticalScroll(rememberScrollState())
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Agent Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("custom_agent_name_input")
                )
                OutlinedTextField(
                    value = role,
                    onValueChange = { role = it },
                    label = { Text("Role / Specialty") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it },
                    label = { Text("Description") },
                    maxLines = 2,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = personality,
                    onValueChange = { personality = it },
                    label = { Text("Personality Style") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = instructions,
                    onValueChange = { instructions = it },
                    label = { Text("Custom Instructions") },
                    minLines = 2,
                    maxLines = 4,
                    modifier = Modifier.fillMaxWidth()
                )
                Text("Allowed Tools", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                AgentToolCatalog.allToolOptions.forEach { (toolId, toolLabel) ->
                    val isPermGated = toolId == AgentToolCatalog.TOOL_ANDROID_DEVICE || toolId == AgentToolCatalog.TOOL_COMMUNICATION_DRAFT
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                selectedTools = if (toolId in selectedTools) selectedTools - toolId else selectedTools + toolId
                            }
                    ) {
                        Checkbox(
                            checked = toolId in selectedTools,
                            onCheckedChange = { checked ->
                                selectedTools = if (checked) selectedTools + toolId else selectedTools - toolId
                            }
                        )
                        Column {
                            Text(toolLabel, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
                            Text(
                                text = if (isPermGated) "Permission-gated" else "Standard",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (isPermGated) NyvoraWarning else Color.Gray
                            )
                        }
                    }
                }
                Text("Preferred AI Provider", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    MultiProviderCatalog.allProviders.forEach { spec ->
                        FilterChip(
                            selected = providerId == spec.id,
                            onClick = { providerId = spec.id },
                            label = { Text(spec.name.substringBefore(" (")) }
                        )
                    }
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Allow Memory Access", style = MaterialTheme.typography.bodySmall)
                    Switch(checked = allowMemory, onCheckedChange = { allowMemory = it })
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Allow Device Task Execution", style = MaterialTheme.typography.bodySmall)
                    Switch(checked = allowTasks, onCheckedChange = { allowTasks = it })
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    onSave(
                        name, description, role, personality, instructions,
                        selectedTools, providerId, allowMemory, allowTasks
                    )
                },
                enabled = name.isNotBlank(),
                modifier = Modifier.testTag("custom_agent_save_button")
            ) {
                Icon(Icons.Outlined.CheckCircle, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}
