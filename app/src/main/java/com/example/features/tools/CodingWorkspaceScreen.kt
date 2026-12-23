package com.example.features.tools

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.FileOpen
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Save
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.features.main.NyvoraViewModel
import com.example.ui.components.LiquidGlassButton
import com.example.ui.components.LiquidGlassTonalButton
import com.example.ui.components.NyvoraAvatarBackgroundShell
import com.example.ui.components.NyvoraCard
import com.example.ui.components.NyvoraScreenTopBar
import com.example.ui.components.PillTone
import com.example.ui.components.StatusPill
import com.example.ui.components.nyvoraGlassTextFieldColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class CodingTaskMode(val label: String, val agentId: String, val promptPrefix: String) {
    WRITE("Write Code", "coding_tech", "Write clean, production-grade code for the following task:"),
    REVIEW("Review Code", "coding_tech", "Review the following code for bugs, maintainability, and security issues:"),
    DEBUG("Debug Error", "debugging", "Diagnose the root cause and provide minimal safe fixes for this error/stack trace:"),
    BUILD_ERROR("Explain Build Error", "android_dev", "Explain this Gradle/Android/compiler build error clearly and give exact fix steps:"),
    TESTS("Generate Tests", "app_testing", "Write thorough JVM/Robolectric unit tests and edge cases for:"),
    ANDROID_ARCH("Android Architecture", "android_dev", "Design clean Kotlin/Compose/MVVM architecture for:")
}

/**
 * Coding & App Development Workspace reusing Part 1's UniversalExecutionEngine directly.
 * Never creates a duplicate orchestrator or fabricates APK/build artifacts.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CodingWorkspaceScreen(
    viewModel: NyvoraViewModel,
    onBack: () -> Unit,
    onOpenAgentWorkspace: () -> Unit
) {
    BackHandler { onBack() }
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    val activeRun by viewModel.activeWorkspaceRun.collectAsStateWithLifecycle()

    var mode by remember { mutableStateOf(CodingTaskMode.WRITE) }
    var fileLabel by remember { mutableStateOf("") }
    var taskInput by remember { mutableStateOf("") }

    val openDocLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            scope.launch {
                val loaded = withContext(Dispatchers.IO) {
                    runCatching {
                        context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }?.take(12_000)
                    }.getOrNull()
                }
                if (!loaded.isNullOrBlank()) {
                    fileLabel = uri.lastPathSegment?.substringAfterLast("/") ?: "attached_file"
                    taskInput = loaded
                } else {
                    Toast.makeText(context, "Could not read text file.", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    val saveDocLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        val deliverable = activeRun?.finalDeliverable.orEmpty()
        if (uri != null && deliverable.isNotBlank()) {
            scope.launch(Dispatchers.IO) {
                val ok = runCatching {
                    context.contentResolver.openOutputStream(uri)?.bufferedWriter()?.use { it.write(deliverable) }
                }.isSuccess
                withContext(Dispatchers.Main) {
                    Toast.makeText(context, if (ok) "Exported code output." else "Export failed.", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    NyvoraAvatarBackgroundShell {
        Column(modifier = Modifier.fillMaxSize()) {
            NyvoraScreenTopBar(
                title = "Coding Workspace",
                subtitle = "Powered by Part 1 Coding, Debugging, Android & Testing agents",
                onBack = onBack
            )
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item {
                    NyvoraCard {
                        Text("Select Development Mode", style = MaterialTheme.typography.titleSmall)
                        Spacer(modifier = Modifier.height(8.dp))
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            CodingTaskMode.entries.forEach { m ->
                                FilterChip(
                                    selected = mode == m,
                                    onClick = { mode = m },
                                    label = { Text(m.label) },
                                    modifier = Modifier.testTag("coding_mode_${m.name.lowercase()}")
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(10.dp))
                        if (fileLabel.isNotBlank()) {
                            StatusPill(label = "Loaded: $fileLabel", tone = PillTone.BLUE)
                            Spacer(modifier = Modifier.height(6.dp))
                        }
                        OutlinedTextField(
                            value = taskInput,
                            onValueChange = { taskInput = it },
                            label = { Text("Paste code, stack trace, build error, or feature spec") },
                            colors = nyvoraGlassTextFieldColors(),
                            minLines = 5,
                            modifier = Modifier.fillMaxWidth().testTag("coding_workspace_input")
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            LiquidGlassTonalButton(
                                onClick = { openDocLauncher.launch(arrayOf("text/*", "application/json", "*/*")) },
                                modifier = Modifier.testTag("coding_import_file_btn")
                            ) {
                                Icon(Icons.Default.FileOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Attach File")
                            }
                            LiquidGlassButton(
                                onClick = {
                                    val clean = taskInput.trim()
                                    if (clean.isNotEmpty()) {
                                        val fileTag = if (fileLabel.isNotBlank()) " (File: $fileLabel)" else ""
                                        viewModel.launchWorkspaceTask(
                                            objective = "${mode.promptPrefix}$fileTag\n\n$clean",
                                            forceDirect = false,
                                            useAiPlanner = true,
                                            forcedAgentId = mode.agentId
                                        )
                                    }
                                },
                                enabled = taskInput.isNotBlank(),
                                modifier = Modifier.weight(1f).testTag("coding_run_agent_btn")
                            ) {
                                Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Run ${mode.label}")
                            }
                        }
                    }
                }

                activeRun?.let { run ->
                    item {
                        NyvoraCard(modifier = Modifier.testTag("coding_workspace_output_card")) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("Latest Orchestrated Output", style = MaterialTheme.typography.titleSmall)
                                StatusPill(
                                    label = "${run.overallStatus.label} (${run.completedCount}/${run.totalCount})",
                                    tone = when (run.overallStatus.name) {
                                        "COMPLETED" -> PillTone.SUCCESS
                                        "FAILED" -> PillTone.ERROR
                                        else -> PillTone.BLUE
                                    }
                                )
                            }
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = run.finalDeliverable.ifBlank { run.nodes.lastOrNull()?.outputText.orEmpty().ifBlank { "Executing task in Live Agent Workspace..." } },
                                style = MaterialTheme.typography.bodySmall
                            )
                            Spacer(modifier = Modifier.height(10.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                LiquidGlassTonalButton(onClick = onOpenAgentWorkspace) {
                                    Icon(Icons.Default.Code, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("Inspect DAG")
                                }
                                if (run.finalDeliverable.isNotBlank()) {
                                    LiquidGlassTonalButton(
                                        onClick = {
                                            clipboard.setText(AnnotatedString(run.finalDeliverable))
                                            Toast.makeText(context, "Copied output.", Toast.LENGTH_SHORT).show()
                                        }
                                    ) {
                                        Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text("Copy")
                                    }
                                    LiquidGlassTonalButton(
                                        onClick = { saveDocLauncher.launch("nyvora_code_output.txt") }
                                    ) {
                                        Icon(Icons.Default.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text("Export")
                                    }
                                }
                            }
                        }
                    }
                }

                item {
                    NyvoraCard {
                        StatusPill(label = "On-Device Build Environment", tone = PillTone.NEUTRAL)
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "This workspace executes code writing, review, debugging, build-error explanations, and test authoring via Part 1 specialist agents. Compiling Android APKs or executing Gradle directly requires an external build server or desktop SDK — NYVORA never fabricates APK artifacts.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}
