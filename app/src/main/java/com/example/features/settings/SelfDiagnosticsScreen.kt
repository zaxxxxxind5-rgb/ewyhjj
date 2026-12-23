package com.example.features.settings

import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import com.example.core.diagnostics.DiagnosticHealth
import com.example.core.diagnostics.DiagnosticItem
import com.example.core.diagnostics.SystemDiagnostics
import com.example.features.main.NyvoraViewModel
import com.example.ui.components.LiquidGlassButton
import com.example.ui.components.LiquidGlassTonalButton
import com.example.ui.components.NyvoraAvatarBackgroundShell
import com.example.ui.components.NyvoraCard
import com.example.ui.components.NyvoraScreenTopBar
import com.example.ui.components.PillTone
import com.example.ui.components.StatusPill
import kotlinx.coroutines.launch

@Composable
fun SelfDiagnosticsScreen(
    viewModel: NyvoraViewModel,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()

    val permissions by viewModel.permissions.collectAsStateWithLifecycle()
    val providers by viewModel.providerStates.collectAsStateWithLifecycle()
    val accessibilityConnected by viewModel.accessibilityConnected.collectAsStateWithLifecycle()
    val screenCapture by viewModel.screenCapture.collectAsStateWithLifecycle()
    val voiceState by viewModel.voiceState.collectAsStateWithLifecycle()
    val assistantRunning by viewModel.assistantServiceRunning.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()

    var items by remember { mutableStateOf<List<DiagnosticItem>>(emptyList()) }
    var isRefreshing by remember { mutableStateOf(false) }

    suspend fun runDiagnostics() {
        isRefreshing = true
        viewModel.refreshPermissionsAndTelemetry()
        val dbOk = viewModel.checkDatabaseHealth()
        items = SystemDiagnostics.collect(
            context = context,
            dbHealthy = dbOk,
            permissions = viewModel.permissions.value,
            providers = viewModel.providerStates.value,
            accessibilityConnected = viewModel.accessibilityConnected.value,
            screenCaptureActive = viewModel.screenCapture.value.isActive,
            voiceState = viewModel.voiceState.value,
            assistantServiceRunning = viewModel.assistantServiceRunning.value,
            appLockActive = settings.appLockEnabled && settings.appLockPinHash.isNotBlank(),
            deviceCredentialSecure = viewModel.appSecurityManager.isDeviceCredentialSecure()
        )
        isRefreshing = false
    }

    LaunchedEffect(
        permissions,
        providers,
        accessibilityConnected,
        screenCapture.isActive,
        voiceState.lastError,
        assistantRunning,
        settings.appLockEnabled
    ) {
        runDiagnostics()
    }

    NyvoraAvatarBackgroundShell {
        Column(modifier = Modifier.fillMaxSize()) {
            NyvoraScreenTopBar(
                title = "Self-Diagnostics",
                subtitle = "Live subsystem status & safe report",
                onBack = onBack
            )

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                item {
                    NyvoraCard {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(Icons.Default.Shield, contentDescription = null, tint = MaterialTheme.colorScheme.tertiary)
                                Text("Privacy-Safe Diagnostics", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
                            }
                            Text(
                                "Checks real runtime states only. Exported reports never include API keys, PINs, hashes, salts, private messages, notes, or contacts.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            val workingCount = items.count { it.health == DiagnosticHealth.WORKING }
                            val attentionCount = items.count {
                                it.health == DiagnosticHealth.PERMISSION_REQUIRED ||
                                    it.health == DiagnosticHealth.ERROR ||
                                    it.health == DiagnosticHealth.TEMPORARILY_UNAVAILABLE
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                StatusPill("$workingCount Working", PillTone.SUCCESS)
                                StatusPill("$attentionCount Attention", if (attentionCount > 0) PillTone.WARNING else PillTone.NEUTRAL)
                            }
                            Spacer(modifier = Modifier.height(2.dp))
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                LiquidGlassButton(
                                    onClick = { scope.launch { runDiagnostics() } },
                                    enabled = !isRefreshing,
                                    modifier = Modifier.weight(1f).testTag("diagnostics_refresh_btn")
                                ) {
                                    Icon(Icons.Default.Refresh, contentDescription = null)
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(if (isRefreshing) "Checking..." else "Refresh")
                                }
                                LiquidGlassTonalButton(
                                    onClick = {
                                        val report = SystemDiagnostics.buildSafeExportReport(items)
                                        clipboard.setText(AnnotatedString(report))
                                        Toast.makeText(context, "Safe report copied to clipboard.", Toast.LENGTH_SHORT).show()
                                    },
                                    modifier = Modifier.weight(1f).testTag("diagnostics_copy_btn")
                                ) {
                                    Icon(Icons.Default.ContentCopy, contentDescription = null)
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Copy Report")
                                }
                            }
                            LiquidGlassTonalButton(
                                onClick = {
                                    val report = SystemDiagnostics.buildSafeExportReport(items)
                                    val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                        type = "text/plain"
                                        putExtra(Intent.EXTRA_SUBJECT, "ARMAN JARVIS Safe Diagnostics Report")
                                        putExtra(Intent.EXTRA_TEXT, report)
                                    }
                                    context.startActivity(Intent.createChooser(shareIntent, "Share Safe Diagnostics Report"))
                                },
                                modifier = Modifier.fillMaxWidth().testTag("diagnostics_share_btn")
                            ) {
                                Icon(Icons.Default.Share, contentDescription = null)
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Share Safe Report")
                            }
                        }
                    }
                }

                items(items) { item ->
                    val tone = when (item.health) {
                        DiagnosticHealth.WORKING -> PillTone.SUCCESS
                        DiagnosticHealth.PERMISSION_REQUIRED, DiagnosticHealth.TEMPORARILY_UNAVAILABLE -> PillTone.WARNING
                        DiagnosticHealth.NOT_CONFIGURED -> PillTone.NEUTRAL
                        DiagnosticHealth.ERROR -> PillTone.ERROR
                    }
                    NyvoraCard(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("diagnostic_item_${item.name.lowercase().replace(Regex("[^a-z0-9]+"), "_")}")
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(item.category, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.tertiary)
                                    Text(item.name, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
                                }
                                StatusPill(label = item.health.label, tone = tone)
                            }
                            Text(item.detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    }
}
