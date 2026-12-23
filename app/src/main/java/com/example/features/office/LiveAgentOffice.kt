package com.example.features.office

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Apartment
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.SmartToy
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material.icons.filled.Workspaces
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.core.database.AgentTaskEntity
import com.example.domain.agents.AgentRuntimeSnapshot
import com.example.domain.agents.AgentStatus
import com.example.domain.orchestration.SpecialistAgentSpec
import com.example.domain.orchestration.SpecialistCapabilityTier
import com.example.domain.orchestration.TaskNodeStatus
import com.example.domain.orchestration.WorkspaceRunSnapshot
import com.example.features.main.NyvoraViewModel
import com.example.ui.components.GlassMaterial
import com.example.ui.components.LiquidGlassButton
import com.example.ui.components.LiquidGlassSurface
import com.example.ui.components.LiquidGlassTonalButton
import com.example.ui.components.NyvoraAvatarBackgroundShell
import com.example.ui.components.NyvoraCard
import com.example.ui.components.NyvoraScreenTopBar
import com.example.ui.components.PillTone
import com.example.ui.components.StatusPill
import com.example.ui.components.nyvoraGlassChipColors
import com.example.ui.components.nyvoraGlassDialogContainerColor
import com.example.ui.components.nyvoraGlassDialogShape
import com.example.ui.components.nyvoraGlassDialogTextColor
import com.example.ui.components.nyvoraGlassDialogTitleColor
import com.example.ui.navigation.NyvoraRoutes
import com.example.ui.theme.LocalNyvoraGlassPalette
import com.example.ui.theme.LocalNyvoraReducedMotion
import com.example.ui.theme.NyvoraBlue
import com.example.ui.theme.NyvoraError
import com.example.ui.theme.NyvoraSuccess
import com.example.ui.theme.NyvoraWarning

enum class OfficeAgentState(val label: String, val sortPriority: Int) {
    WORKING("Working", 0),
    WAITING("Waiting", 1),
    BLOCKED("Needs Access", 2),
    FAILED("Failed", 3),
    COMPLETED("Completed", 4),
    CANCELLED("Cancelled", 5),
    IDLE("Idle", 6)
}

data class OfficeTaskRecord(
    val id: String,
    val title: String,
    val status: OfficeAgentState,
    val detail: String,
    val timestampMs: Long
)

data class OfficeAgentSnapshot(
    val spec: SpecialistAgentSpec,
    val state: OfficeAgentState,
    val urduStatus: String,
    val currentTaskSummary: String,
    val completedCount: Int,
    val failedCount: Int,
    val totalRuns: Int,
    val recentTasks: List<OfficeTaskRecord>
)

/**
 * Generates truthful Urdu status copy directly from the agent's real execution state
 * and specialist role. Never fabricates activity for idle agents.
 */
fun buildUrduOfficeStatus(
    specId: String,
    category: String,
    state: OfficeAgentState,
    taskTitle: String = ""
): String {
    val cleanId = specId.lowercase()
    val cleanCat = category.lowercase()
    val cleanTask = taskTitle.trim().take(28)

    val base = when (state) {
        OfficeAgentState.WORKING -> when {
            "research" in cleanId || "web" in cleanId || "search" in cleanId || "research" in cleanCat ->
                "تحقیق کر رہا ہے"
            "code" in cleanId || "coding" in cleanId || "debug" in cleanId || "android" in cleanId ||
                "test" in cleanId || "architect" in cleanId || "dev" in cleanCat ->
                "کوڈ لکھ رہا ہے"
            "verify" in cleanId || "review" in cleanId || "qa" in cleanId || "quality" in cleanId ->
                "نتائج کی جانچ کر رہا ہے"
            "security" in cleanId || "privacy" in cleanId || "data" in cleanId ||
                "analysis" in cleanId || "doc" in cleanId || "vision" in cleanId ->
                "معلومات کا تجزیہ کر رہا ہے"
            "design" in cleanId || "media" in cleanId || "image" in cleanId || "creative" in cleanId ->
                "تخلیقی کام کر رہا ہے"
            "voice" in cleanId || "audio" in cleanId ->
                "آواز پر کام کر رہا ہے"
            "memory" in cleanId || "plan" in cleanId || "orchestr" in cleanId ->
                "منصوبہ بندی کر رہا ہے"
            else -> "کام کر رہا ہے"
        }
        OfficeAgentState.WAITING -> "کام کا انتظار کر رہا ہے"
        OfficeAgentState.BLOCKED -> "اجازت یا اے پی آئی درکار ہے"
        OfficeAgentState.FAILED -> "کام مکمل نہ ہو سکا"
        OfficeAgentState.COMPLETED -> "اپنا کام مکمل کر چکا ہے"
        OfficeAgentState.CANCELLED -> "کام منسوخ کر دیا گیا"
        OfficeAgentState.IDLE -> "اپنی میز پر بیٹھا ہے"
    }

    return if (state == OfficeAgentState.WORKING && cleanTask.isNotBlank()) {
        "$base • $cleanTask"
    } else {
        base
    }
}

private fun TaskNodeStatus.toOfficeState(): OfficeAgentState = when (this) {
    TaskNodeStatus.PLANNING, TaskNodeStatus.RUNNING, TaskNodeStatus.REVIEWING -> OfficeAgentState.WORKING
    TaskNodeStatus.WAITING -> OfficeAgentState.WAITING
    TaskNodeStatus.COMPLETED -> OfficeAgentState.COMPLETED
    TaskNodeStatus.FAILED -> OfficeAgentState.FAILED
    TaskNodeStatus.CANCELLED -> OfficeAgentState.CANCELLED
    TaskNodeStatus.BLOCKED -> OfficeAgentState.BLOCKED
}

private fun AgentStatus.toOfficeState(): OfficeAgentState = when (this) {
    AgentStatus.WORKING -> OfficeAgentState.WORKING
    AgentStatus.WAITING, AgentStatus.PAUSED -> OfficeAgentState.WAITING
    AgentStatus.WAITING_PERMISSION, AgentStatus.UNSUPPORTED -> OfficeAgentState.BLOCKED
    AgentStatus.COMPLETED, AgentStatus.PARTIAL -> OfficeAgentState.COMPLETED
    AgentStatus.FAILED -> OfficeAgentState.FAILED
    AgentStatus.CANCELLED -> OfficeAgentState.CANCELLED
    AgentStatus.ONLINE -> OfficeAgentState.IDLE
}

private fun String.matchesAgent(spec: SpecialistAgentSpec): Boolean {
    val norm = lowercase()
    val specId = spec.id.lowercase()
    return norm == specId ||
        (norm.contains("research") && specId.contains("research")) ||
        (norm.contains("coding") && specId.contains("coding")) ||
        (norm.contains("android") && specId.contains("android")) ||
        (norm.contains("security") && specId.contains("security")) ||
        (norm.contains("memory") && specId.contains("memory")) ||
        (norm.contains("voice") && specId.contains("voice")) ||
        (norm.contains("communication") && specId.contains("communication")) ||
        (norm.contains("automation") && specId.contains("automation")) ||
        (norm.contains("personal") && specId.contains("personal"))
}

/**
 * Pure aggregator converting real runtime/history records into office workstation states.
 * Guarantees zero simulated status or fabricated progress.
 */
fun buildLiveOfficeSnapshots(
    specialists: List<SpecialistAgentSpec>,
    activeRun: WorkspaceRunSnapshot?,
    runHistory: List<WorkspaceRunSnapshot>,
    agentStatuses: Map<String, AgentRuntimeSnapshot>,
    agentTasks: List<AgentTaskEntity>
): List<OfficeAgentSnapshot> {
    val allRuns = buildList {
        if (activeRun != null) add(activeRun)
        addAll(runHistory.filter { it.planId != activeRun?.planId })
    }

    return specialists.map { spec ->
        val nodeRecords = allRuns.flatMap { run ->
            run.nodes
                .filter { it.agentId.matchesAgent(spec) || it.agentName.equals(spec.name, ignoreCase = true) }
                .map { node ->
                    OfficeTaskRecord(
                        id = "${run.planId}_${node.nodeId}",
                        title = node.title.ifBlank { run.objective },
                        status = node.status.toOfficeState(),
                        detail = when {
                            !node.errorMessage.isNullOrBlank() -> node.errorMessage
                            !node.capabilityBlocker.isNullOrBlank() -> node.capabilityBlocker
                            node.outputText.isNotBlank() -> node.outputText.take(140)
                            else -> node.objective.take(140)
                        },
                        timestampMs = node.updatedAtMs
                    )
                }
        }

        val entityRecords = agentTasks
            .filter { it.agentId.matchesAgent(spec) || it.agentName.equals(spec.name, ignoreCase = true) }
            .map { task ->
                OfficeTaskRecord(
                    id = "task_${task.id}",
                    title = task.objective,
                    status = AgentStatus.fromStored(task.status).toOfficeState(),
                    detail = task.resultSummary.ifBlank { task.verificationSummary.ifBlank { task.status } },
                    timestampMs = task.updatedAt
                )
            }

        val combinedHistory = (nodeRecords + entityRecords).sortedByDescending { it.timestampMs }
        val completedCount = combinedHistory.count { it.status == OfficeAgentState.COMPLETED }
        val failedCount = combinedHistory.count { it.status == OfficeAgentState.FAILED }

        // Check live active run nodes first, then live AgentRuntimeSnapshot, then latest history
        val activeNode = activeRun?.nodes
            ?.filter { it.agentId.matchesAgent(spec) || it.agentName.equals(spec.name, ignoreCase = true) }
            ?.minByOrNull { it.status.toOfficeState().sortPriority }

        val runtimeSnap = agentStatuses.entries
            .firstOrNull { (k, _) -> k.matchesAgent(spec) }
            ?.value

        val resolvedState: OfficeAgentState
        val currentSummary: String

        when {
            activeNode != null -> {
                resolvedState = activeNode.status.toOfficeState()
                currentSummary = activeNode.title.ifBlank { activeNode.objective }
            }
            runtimeSnap != null && runtimeSnap.status != AgentStatus.ONLINE -> {
                resolvedState = runtimeSnap.status.toOfficeState()
                currentSummary = runtimeSnap.currentTask.ifBlank { spec.role }
            }
            spec.capabilityTier == SpecialistCapabilityTier.UNAVAILABLE_ON_DEVICE -> {
                resolvedState = OfficeAgentState.BLOCKED
                currentSummary = spec.requirementNote.ifBlank { "Unavailable on this device" }
            }
            combinedHistory.isNotEmpty() -> {
                val latest = combinedHistory.first()
                resolvedState = latest.status
                currentSummary = latest.title
            }
            else -> {
                resolvedState = OfficeAgentState.IDLE
                currentSummary = spec.role
            }
        }

        val urdu = buildUrduOfficeStatus(
            specId = spec.id,
            category = spec.category,
            state = resolvedState,
            taskTitle = if (resolvedState == OfficeAgentState.WORKING) currentSummary else ""
        )

        OfficeAgentSnapshot(
            spec = spec,
            state = resolvedState,
            urduStatus = urdu,
            currentTaskSummary = currentSummary,
            completedCount = completedCount,
            failedCount = failedCount,
            totalRuns = combinedHistory.size,
            recentTasks = combinedHistory.take(8)
        )
    }.sortedWith(compareBy<OfficeAgentSnapshot> { it.state.sortPriority }.thenBy { it.spec.name })
}

private fun stateAccentColor(state: OfficeAgentState, fallback: Color): Color = when (state) {
    OfficeAgentState.WORKING -> NyvoraBlue
    OfficeAgentState.WAITING -> NyvoraWarning
    OfficeAgentState.BLOCKED -> Color(0xFFF59E0B)
    OfficeAgentState.COMPLETED -> NyvoraSuccess
    OfficeAgentState.FAILED -> NyvoraError
    OfficeAgentState.CANCELLED -> Color(0xFF94A3B8)
    OfficeAgentState.IDLE -> fallback
}

private fun statePillTone(state: OfficeAgentState): PillTone = when (state) {
    OfficeAgentState.WORKING -> PillTone.BLUE
    OfficeAgentState.WAITING, OfficeAgentState.BLOCKED -> PillTone.WARNING
    OfficeAgentState.COMPLETED -> PillTone.SUCCESS
    OfficeAgentState.FAILED -> PillTone.ERROR
    OfficeAgentState.CANCELLED, OfficeAgentState.IDLE -> PillTone.NEUTRAL
}

private fun agentInitials(name: String): String {
    val words = name.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
    return when {
        words.isEmpty() -> "AI"
        words.size == 1 -> words[0].take(2).uppercase()
        else -> "${words[0].first()}${words[1].first()}".uppercase()
    }
}

/**
 * Compact futuristic Live Agent Office preview embedded on the HOME screen.
 */
@Composable
fun LiveAgentOfficePreviewCard(
    snapshots: List<OfficeAgentSnapshot>,
    onOpenOffice: () -> Unit,
    modifier: Modifier = Modifier
) {
    val workingCount = snapshots.count { it.state == OfficeAgentState.WORKING }
    val waitingCount = snapshots.count { it.state == OfficeAgentState.WAITING }
    val completedCount = snapshots.sumOf { it.completedCount }
    val previewAgents = remember(snapshots) { snapshots.take(6) }

    NyvoraCard(
        modifier = modifier
            .fillMaxWidth()
            .testTag("home_live_office_preview")
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.weight(1f)
            ) {
                LiquidGlassSurface(
                    tintColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                    shape = RoundedCornerShape(12.dp),
                    borderColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.45f),
                    modifier = Modifier.size(38.dp)
                ) {
                    Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                        Icon(
                            Icons.Default.Apartment,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
                Spacer(modifier = Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Live AI Agent Office",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "$workingCount working • $waitingCount waiting • $completedCount done",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Spacer(modifier = Modifier.width(8.dp))
            LiquidGlassTonalButton(
                onClick = onOpenOffice,
                modifier = Modifier.testTag("home_open_office_btn")
            ) {
                Text("Office", style = MaterialTheme.typography.labelMedium)
                Spacer(modifier = Modifier.width(4.dp))
                Icon(
                    Icons.AutoMirrored.Filled.ArrowForward,
                    contentDescription = "Open Full Agent Office",
                    modifier = Modifier.size(16.dp)
                )
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        if (previewAgents.isEmpty()) {
            Text(
                text = "Agents will appear at their desks once initialized.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        } else {
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = PaddingValues(end = 4.dp)
            ) {
                items(previewAgents, key = { it.spec.id }) { snapshot ->
                    IsometricWorkstationTile(
                        snapshot = snapshot,
                        compact = true,
                        onClick = onOpenOffice,
                        modifier = Modifier.width(156.dp)
                    )
                }
            }
        }
    }
}

/**
 * 2.5D Isometric workstation rendered cleanly with Compose Canvas + floating RTL Urdu status bubble.
 */
@Composable
fun IsometricWorkstationTile(
    snapshot: OfficeAgentSnapshot,
    compact: Boolean = false,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalNyvoraGlassPalette.current
    val reducedMotion = LocalNyvoraReducedMotion.current
    val accent = stateAccentColor(snapshot.state, MaterialTheme.colorScheme.outline)
    val isWorking = snapshot.state == OfficeAgentState.WORKING

    val pulsePhase = if (isWorking && !reducedMotion) {
        val transition = rememberInfiniteTransition(label = "deskPulse_${snapshot.spec.id}")
        val anim by transition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1400, easing = LinearEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "deskScan_${snapshot.spec.id}"
        )
        anim
    } else {
        0.5f
    }

    val tileShape = RoundedCornerShape(20.dp)
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier
            .clip(tileShape)
            .background(
                color = if (palette.isDark) Color(0x280D1B30) else Color(0x46FFFFFF),
                shape = tileShape
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 10.dp)
            .testTag("office_desk_${snapshot.spec.id}")
    ) {
        // Floating RTL Urdu status bubble directly above the agent's head
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
            Surface(
                color = accent.copy(alpha = if (palette.isDark) 0.24f else 0.16f),
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(0.9.dp, accent.copy(alpha = 0.65f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("office_urdu_bubble_${snapshot.spec.id}")
            ) {
                Text(
                    text = snapshot.urduStatus,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = if (compact) 10.sp else 11.sp,
                        lineHeight = if (compact) 14.sp else 15.sp
                    ),
                    color = MaterialTheme.colorScheme.onSurface,
                    fontWeight = if (isWorking) FontWeight.SemiBold else FontWeight.Medium,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp)
                )
            }
        }

        // Tiny speech pointer dot connecting bubble to agent head
        Box(
            modifier = Modifier
                .padding(top = 2.dp, bottom = 2.dp)
                .size(5.dp)
                .clip(CircleShape)
                .background(accent.copy(alpha = 0.75f))
        )

        // Futuristic 2.5D isometric desk + chair + glowing monitor + agent bust
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .fillMaxWidth()
                .height(if (compact) 86.dp else 104.dp)
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height
                val cx = w * 0.5f

                // Isometric floor diamond platform
                val floorPath = Path().apply {
                    moveTo(cx, h * 0.42f)
                    lineTo(w * 0.94f, h * 0.68f)
                    lineTo(cx, h * 0.96f)
                    lineTo(w * 0.06f, h * 0.68f)
                    close()
                }
                drawPath(
                    path = floorPath,
                    brush = Brush.verticalGradient(
                        colors = listOf(
                            accent.copy(alpha = if (isWorking) 0.24f + pulsePhase * 0.14f else 0.12f),
                            palette.surfaceSecondary.copy(alpha = 0.35f)
                        )
                    )
                )
                drawPath(
                    path = floorPath,
                    color = accent.copy(alpha = 0.52f),
                    style = Stroke(width = 1.6f)
                )

                // Chair backrest behind agent
                drawRoundRect(
                    color = Color(0xFF334155).copy(alpha = 0.85f),
                    topLeft = Offset(cx - w * 0.15f, h * 0.16f),
                    size = Size(w * 0.30f, h * 0.34f),
                    cornerRadius = CornerRadius(12f, 12f)
                )
                drawRoundRect(
                    color = accent.copy(alpha = 0.45f),
                    topLeft = Offset(cx - w * 0.15f, h * 0.16f),
                    size = Size(w * 0.30f, h * 0.34f),
                    cornerRadius = CornerRadius(12f, 12f),
                    style = Stroke(width = 1.2f)
                )

                // Agent torso shoulders
                drawRoundRect(
                    brush = Brush.linearGradient(
                        listOf(accent.copy(alpha = 0.88f), accent.copy(alpha = 0.56f))
                    ),
                    topLeft = Offset(cx - w * 0.13f, h * 0.38f),
                    size = Size(w * 0.26f, h * 0.20f),
                    cornerRadius = CornerRadius(14f, 14f)
                )

                // Agent head
                val headCenter = Offset(cx, h * 0.26f)
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(Color(0xFFF8FAFC), Color(0xFFCBD5E1)),
                        center = headCenter
                    ),
                    radius = h * 0.125f,
                    center = headCenter
                )
                drawCircle(
                    color = accent,
                    radius = h * 0.125f,
                    center = headCenter,
                    style = Stroke(width = 2.0f)
                )

                // Isometric desk top surface
                val deskTop = Path().apply {
                    moveTo(cx, h * 0.48f)
                    lineTo(w * 0.82f, h * 0.64f)
                    lineTo(cx, h * 0.80f)
                    lineTo(w * 0.18f, h * 0.64f)
                    close()
                }
                drawPath(
                    path = deskTop,
                    brush = Brush.linearGradient(
                        listOf(
                            Color(0xFF1E293B).copy(alpha = if (palette.isDark) 0.92f else 0.72f),
                            Color(0xFF0F172A).copy(alpha = if (palette.isDark) 0.95f else 0.80f)
                        )
                    )
                )
                drawPath(
                    path = deskTop,
                    color = Color.White.copy(alpha = 0.40f),
                    style = Stroke(width = 1.4f)
                )

                // Desk front thickness slab
                val deskFrontLeft = Path().apply {
                    moveTo(w * 0.18f, h * 0.64f)
                    lineTo(cx, h * 0.80f)
                    lineTo(cx, h * 0.86f)
                    lineTo(w * 0.18f, h * 0.70f)
                    close()
                }
                val deskFrontRight = Path().apply {
                    moveTo(cx, h * 0.80f)
                    lineTo(w * 0.82f, h * 0.64f)
                    lineTo(w * 0.82f, h * 0.70f)
                    lineTo(cx, h * 0.86f)
                    close()
                }
                drawPath(deskFrontLeft, color = Color(0xFF0F172A).copy(alpha = 0.85f))
                drawPath(deskFrontRight, color = Color(0xFF1E293B).copy(alpha = 0.88f))

                // Glowing monitor angled on desk
                val monitorRectTopLeft = Offset(cx - w * 0.16f, h * 0.46f)
                val monitorSize = Size(w * 0.32f, h * 0.19f)
                drawRoundRect(
                    color = Color(0xFF020617),
                    topLeft = monitorRectTopLeft,
                    size = monitorSize,
                    cornerRadius = CornerRadius(6f, 6f)
                )
                drawRoundRect(
                    color = accent.copy(alpha = if (isWorking) 0.45f + pulsePhase * 0.35f else 0.25f),
                    topLeft = Offset(monitorRectTopLeft.x + 3f, monitorRectTopLeft.y + 3f),
                    size = Size(monitorSize.width - 6f, monitorSize.height - 6f),
                    cornerRadius = CornerRadius(4f, 4f)
                )
                drawRoundRect(
                    color = accent.copy(alpha = 0.85f),
                    topLeft = monitorRectTopLeft,
                    size = monitorSize,
                    cornerRadius = CornerRadius(6f, 6f),
                    style = Stroke(width = 1.6f)
                )

                // Live activity scan lines when working
                if (isWorking) {
                    val lineY1 = monitorRectTopLeft.y + monitorSize.height * (0.28f + 0.12f * pulsePhase)
                    val lineY2 = monitorRectTopLeft.y + monitorSize.height * 0.56f
                    val lineY3 = monitorRectTopLeft.y + monitorSize.height * 0.74f
                    drawLine(
                        color = Color.White.copy(alpha = 0.85f),
                        start = Offset(monitorRectTopLeft.x + 8f, lineY1),
                        end = Offset(monitorRectTopLeft.x + monitorSize.width * (0.55f + 0.30f * pulsePhase), lineY1),
                        strokeWidth = 2.2f,
                        cap = StrokeCap.Round
                    )
                    drawLine(
                        color = Color.White.copy(alpha = 0.65f),
                        start = Offset(monitorRectTopLeft.x + 8f, lineY2),
                        end = Offset(monitorRectTopLeft.x + monitorSize.width * 0.72f, lineY2),
                        strokeWidth = 1.8f,
                        cap = StrokeCap.Round
                    )
                    drawLine(
                        color = Color.White.copy(alpha = 0.50f),
                        start = Offset(monitorRectTopLeft.x + 8f, lineY3),
                        end = Offset(monitorRectTopLeft.x + monitorSize.width * 0.45f, lineY3),
                        strokeWidth = 1.8f,
                        cap = StrokeCap.Round
                    )
                }

                // Corner status beacon orb
                drawCircle(
                    color = accent.copy(alpha = if (isWorking) 0.5f + 0.5f * pulsePhase else 0.8f),
                    radius = 5.5f,
                    center = Offset(w * 0.80f, h * 0.60f)
                )
            }

            // Crisp initials inside the agent head
            Text(
                text = agentInitials(snapshot.spec.name),
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.sp, fontWeight = FontWeight.Bold),
                color = Color(0xFF0F172A),
                modifier = Modifier.padding(bottom = if (compact) 40.dp else 48.dp)
            )
        }

        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = snapshot.spec.name,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center
        )
        Spacer(modifier = Modifier.height(2.dp))
        StatusPill(
            label = if (snapshot.completedCount > 0 && snapshot.state == OfficeAgentState.IDLE) {
                "Idle • ${snapshot.completedCount} done"
            } else {
                snapshot.state.label
            },
            tone = statePillTone(snapshot.state)
        )
    }
}

/**
 * Full dedicated AGENTS & Live AI Agent Office screen (Main Navigation Tab #3).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AgentsAndOfficeScreen(
    viewModel: NyvoraViewModel,
    onNavigate: (String) -> Unit
) {
    val activeRun by viewModel.activeWorkspaceRun.collectAsStateWithLifecycle()
    val runHistory by viewModel.workspaceRunHistory.collectAsStateWithLifecycle()
    val agentStatuses by viewModel.agentStatuses.collectAsStateWithLifecycle()
    val agentTasks by viewModel.agentTasks.collectAsStateWithLifecycle()
    val allAgents by viewModel.allAgents.collectAsStateWithLifecycle()

    val specialists = remember(allAgents) { viewModel.getAllSpecialistSpecs() }
    val snapshots = remember(specialists, activeRun, runHistory, agentStatuses, agentTasks) {
        buildLiveOfficeSnapshots(
            specialists = specialists,
            activeRun = activeRun,
            runHistory = runHistory,
            agentStatuses = agentStatuses,
            agentTasks = agentTasks
        )
    }

    var selectedFilter by remember { mutableStateOf("All") }
    var selectedSnapshot by remember { mutableStateOf<OfficeAgentSnapshot?>(null) }

    val workingCount = snapshots.count { it.state == OfficeAgentState.WORKING }
    val waitingCount = snapshots.count { it.state == OfficeAgentState.WAITING }
    val completedCount = snapshots.count { it.state == OfficeAgentState.COMPLETED }
    val idleCount = snapshots.count { it.state == OfficeAgentState.IDLE }
    val failedCount = snapshots.count { it.state == OfficeAgentState.FAILED || it.state == OfficeAgentState.BLOCKED }

    val filtered = remember(snapshots, selectedFilter) {
        when (selectedFilter) {
            "Working" -> snapshots.filter { it.state == OfficeAgentState.WORKING }
            "Waiting" -> snapshots.filter { it.state == OfficeAgentState.WAITING }
            "Completed" -> snapshots.filter { it.state == OfficeAgentState.COMPLETED }
            "Idle" -> snapshots.filter { it.state == OfficeAgentState.IDLE }
            "Issues" -> snapshots.filter { it.state == OfficeAgentState.FAILED || it.state == OfficeAgentState.BLOCKED }
            else -> snapshots
        }
    }

    NyvoraAvatarBackgroundShell {
        Column(modifier = Modifier.fillMaxSize()) {
            NyvoraScreenTopBar(
                title = "Live AI Agent Office",
                subtitle = "${snapshots.size} specialists • Real-time execution states"
            )

            BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                val columns = when {
                    maxWidth >= 780.dp -> 4
                    maxWidth >= 560.dp -> 3
                    else -> 2
                }
                val chunked = remember(filtered, columns) { filtered.chunked(columns) }

                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .testTag("agents_office_list"),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    // Management Quick Links (Agent Center + Live Workspace)
                    item(key = "office_quick_links") {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            LiquidGlassButton(
                                onClick = { onNavigate(NyvoraRoutes.AGENT_WORKSPACE) },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("office_open_workspace_btn")
                            ) {
                                Icon(Icons.Default.Dashboard, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Workspace")
                            }
                            LiquidGlassTonalButton(
                                onClick = { onNavigate(NyvoraRoutes.AGENT_CENTER) },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("office_open_center_btn")
                            ) {
                                Icon(Icons.Default.SmartToy, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Agent Center")
                            }
                        }
                    }

                    // Live KPI Bar
                    item(key = "office_kpi_bar") {
                        NyvoraCard(modifier = Modifier.fillMaxWidth().testTag("office_kpi_card")) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                OfficeKpi("Working", workingCount, NyvoraBlue, Modifier.weight(1f))
                                OfficeKpi("Waiting", waitingCount, NyvoraWarning, Modifier.weight(1f))
                                OfficeKpi("Done", completedCount, NyvoraSuccess, Modifier.weight(1f))
                                OfficeKpi("Idle", idleCount, MaterialTheme.colorScheme.onSurfaceVariant, Modifier.weight(1f))
                                OfficeKpi("Issues", failedCount, NyvoraError, Modifier.weight(1f))
                            }
                        }
                    }

                    // Active orchestration banner if a real run is executing
                    activeRun?.let { run ->
                        item(key = "office_active_run_banner") {
                            NyvoraCard(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onNavigate(NyvoraRoutes.AGENT_WORKSPACE) }
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                                        Icon(
                                            Icons.Default.Workspaces,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary
                                        )
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                "Active Orchestration",
                                                style = MaterialTheme.typography.titleSmall,
                                                color = MaterialTheme.colorScheme.onSurface
                                            )
                                            Text(
                                                run.objective,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                    StatusPill(
                                        label = "${run.terminalCount}/${run.totalCount}",
                                        tone = if (run.overallStatus.isActive) PillTone.BLUE else PillTone.SUCCESS
                                    )
                                }
                            }
                        }
                    }

                    // Filter Chips
                    item(key = "office_filter_chips") {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState())
                        ) {
                            listOf("All", "Working", "Waiting", "Completed", "Idle", "Issues").forEach { label ->
                                FilterChip(
                                    selected = selectedFilter == label,
                                    onClick = { selectedFilter = label },
                                    label = { Text(label) },
                                    colors = nyvoraGlassChipColors(),
                                    modifier = Modifier.testTag("office_filter_${label.lowercase()}")
                                )
                            }
                        }
                    }

                    if (chunked.isEmpty()) {
                        item(key = "office_empty_filter") {
                            NyvoraCard(modifier = Modifier.fillMaxWidth()) {
                                Text(
                                    text = "No agents are currently in \"$selectedFilter\" state.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    } else {
                        items(chunked.size, key = { idx -> "row_${idx}_${chunked[idx].joinToString { it.spec.id }}" }) { idx ->
                            val rowItems = chunked[idx]
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                rowItems.forEach { snapshot ->
                                    IsometricWorkstationTile(
                                        snapshot = snapshot,
                                        compact = false,
                                        onClick = { selectedSnapshot = snapshot },
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                                repeat(columns - rowItems.size) {
                                    Spacer(modifier = Modifier.weight(1f))
                                }
                            }
                        }
                    }

                    item(key = "office_footer_space") {
                        Spacer(modifier = Modifier.height(12.dp))
                    }
                }
            }
        }
    }

    // Real Agent Detail Dialog
    selectedSnapshot?.let { detail ->
        AlertDialog(
            onDismissRequest = { selectedSnapshot = null },
            containerColor = nyvoraGlassDialogContainerColor(),
            titleContentColor = nyvoraGlassDialogTitleColor(),
            textContentColor = nyvoraGlassDialogTextColor(),
            shape = nyvoraGlassDialogShape(),
            title = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Verified, contentDescription = null, tint = stateAccentColor(detail.state, MaterialTheme.colorScheme.primary))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(detail.spec.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            },
            text = {
                Column(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.verticalScroll(rememberScrollState())
                ) {
                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                        LiquidGlassSurface(
                            material = GlassMaterial.SECONDARY,
                            shape = RoundedCornerShape(12.dp),
                            borderColor = stateAccentColor(detail.state, MaterialTheme.colorScheme.outline).copy(alpha = 0.55f),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = detail.urduStatus,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface,
                                textAlign = TextAlign.Center,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 10.dp, vertical = 8.dp)
                            )
                        }
                    }
                    Text("Role: ${detail.spec.role}", style = MaterialTheme.typography.bodySmall)
                    Text("Category: ${detail.spec.category} • Tier: ${detail.spec.capabilityTier.label}", style = MaterialTheme.typography.bodySmall)
                    if (detail.spec.requirementNote.isNotBlank()) {
                        Text(
                            "Requirement: ${detail.spec.requirementNote}",
                            style = MaterialTheme.typography.bodySmall,
                            color = NyvoraWarning
                        )
                    }
                    Text(
                        "Current / Last Task: ${detail.currentTaskSummary}",
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Medium
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        StatusPill("Runs: ${detail.totalRuns}", PillTone.NEUTRAL)
                        StatusPill("Done: ${detail.completedCount}", PillTone.SUCCESS)
                        StatusPill("Failed: ${detail.failedCount}", if (detail.failedCount > 0) PillTone.ERROR else PillTone.NEUTRAL)
                    }

                    HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                    Text("Recent Real Task History", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurface)
                    if (detail.recentTasks.isEmpty()) {
                        Text(
                            "No tasks executed by this specialist yet.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        detail.recentTasks.forEach { rec ->
                            Column(modifier = Modifier.fillMaxWidth()) {
                                Row(
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        rec.title,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    StatusPill(rec.status.label, statePillTone(rec.status))
                                }
                                if (rec.detail.isNotBlank()) {
                                    Text(
                                        rec.detail,
                                        style = MaterialTheme.typography.bodySmall,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                LiquidGlassButton(
                    onClick = {
                        selectedSnapshot = null
                        onNavigate(NyvoraRoutes.AGENT_WORKSPACE)
                    }
                ) {
                    Text("Open Workspace")
                }
            },
            dismissButton = {
                LiquidGlassTonalButton(onClick = { selectedSnapshot = null }) {
                    Text("Close")
                }
            }
        )
    }
}

@Composable
private fun OfficeKpi(label: String, count: Int, tint: Color, modifier: Modifier = Modifier) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier
    ) {
        Text(
            text = count.toString(),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = tint
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
