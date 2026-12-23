package com.example.features.tools

import android.content.Intent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.BrightnessHigh
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.ScreenShare
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.VolumeDown
import androidx.compose.material.icons.filled.VolumeMute
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.android.accessibility.AccessibilityStatusState
import com.example.android.assistant.AssistantSystemHelper
import com.example.core.common.MemoryCatalog
import com.example.core.permissions.PermissionKind
import com.example.features.main.NyvoraViewModel
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import com.example.ui.components.LiquidGlassButton
import com.example.ui.components.LiquidGlassTonalButton
import com.example.ui.components.NyvoraAvatarBackgroundShell
import com.example.ui.components.NyvoraCard
import com.example.ui.components.NyvoraScreenTopBar
import com.example.ui.components.PillTone
import com.example.ui.components.StatusPill
import com.example.ui.components.nyvoraGlassTextFieldColors
import com.example.ui.navigation.NyvoraRoutes
import com.example.ui.theme.NyvoraError
import com.example.ui.theme.NyvoraGlassTintBlue
import com.example.ui.theme.NyvoraSuccess
import kotlinx.coroutines.launch

// 8. APPLICATION MANAGER SCREEN
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ApplicationManagerScreen(
    viewModel: NyvoraViewModel,
    onBack: () -> Unit,
    onNavigate: (String) -> Unit
) {
    val apps by viewModel.installedApps.collectAsStateWithLifecycle()
    val latestInstalled by viewModel.latestInstalledApp.collectAsStateWithLifecycle()
    var query by remember { mutableStateOf("") }
    val filtered = remember(apps, query) {
        if (query.isBlank()) apps
        else apps.filter {
            it.appName.contains(query, ignoreCase = true) ||
                it.packageName.contains(query, ignoreCase = true) ||
                it.categoryHint.contains(query, ignoreCase = true)
        }
    }

    NyvoraAvatarBackgroundShell {
        Column(
            modifier = Modifier.fillMaxSize()
        ) {
        NyvoraScreenTopBar(
            title = "Application Manager",
            subtitle = "${apps.count { it.isLaunchable }} launchable • ${apps.size} total discovered",
            onBack = onBack,
            actions = {
                IconButton(onClick = { viewModel.refreshInstalledApps(forceRefresh = true) }) {
                    Icon(Icons.Default.Refresh, contentDescription = "Refresh Apps")
                }
            }
        )

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    label = { Text("Search installed apps or categories") },
                    singleLine = true,
                    colors = nyvoraGlassTextFieldColors(),
                    modifier = Modifier.fillMaxWidth().testTag("apps_search_input")
                )
            }

            if (query.isNotBlank() && filtered.isEmpty()) {
                item {
                    NyvoraCard {
                        Text("\"$query\" is not installed on this device", style = MaterialTheme.typography.titleSmall)
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "Open the official Play Store listing or search page safely to install or inspect this app.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        LiquidGlassButton(
                            onClick = { viewModel.appCatalog.openPlayStoreOrWebFallback(query) },
                            modifier = Modifier.fillMaxWidth().testTag("apps_play_store_search_btn")
                        ) {
                            Text("Open \"$query\" in Play Store")
                        }
                    }
                }
            }

            items(filtered, key = { it.packageName }) { app ->
                val isNewest = latestInstalled?.packageName == app.packageName
                NyvoraCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(app.appName, style = MaterialTheme.typography.titleMedium)
                            Text(app.packageName, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            if (isNewest) {
                                StatusPill(label = "Newly Installed", tone = PillTone.SUCCESS)
                            }
                            if (!app.isEnabled) {
                                StatusPill(label = "Disabled", tone = PillTone.WARNING)
                            } else if (!app.isLaunchable) {
                                StatusPill(label = "No Launcher", tone = PillTone.NEUTRAL)
                            }
                            StatusPill(label = app.categoryHint, tone = PillTone.BLUE)
                        }
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        app.capabilities.forEach { cap ->
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                shape = RoundedCornerShape(8.dp),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                            ) {
                                Text(
                                    text = cap,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.tertiary,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                )
                            }
                        }
                        app.discoveredAdapters.forEach { adapter ->
                            Surface(
                                color = NyvoraGlassTintBlue,
                                shape = RoundedCornerShape(8.dp),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.tertiary.copy(alpha = 0.55f))
                            ) {
                                Text(
                                    text = "adapter: ${adapter.removeSuffix("_adapter")}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                )
                            }
                        }
                    }
                    if (app.supportedSchemes.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "Schemes: ${app.supportedSchemes.joinToString(", ")}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        LiquidGlassButton(
                            onClick = { viewModel.appCatalog.launchPackage(app.packageName) },
                            enabled = app.isEnabled,
                            modifier = Modifier.weight(1f).testTag("app_open_${app.packageName}")
                        ) {
                            Text(if (!app.isEnabled) "Disabled" else "Open")
                        }
                        LiquidGlassTonalButton(
                            onClick = {
                                viewModel.submitTaskOrChat("Open ${app.appName}", runAsAgentTask = true)
                                onNavigate(NyvoraRoutes.TASK_PROGRESS)
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Agent Run")
                        }
                    }
                }
            }
        }
    }
    }
}

// 9. SCREEN OBSERVATION SCREEN
@Composable
fun ScreenObservationScreen(
    viewModel: NyvoraViewModel,
    onBack: () -> Unit,
    onRequestScreenShare: () -> Unit,
    onOpenAccessibilitySettings: () -> Unit
) {
    val obs by viewModel.screenObservation.collectAsStateWithLifecycle()
    val capture by viewModel.screenCapture.collectAsStateWithLifecycle()
    val accessibilityStatus by viewModel.accessibilityStatus.collectAsStateWithLifecycle()
    val timeFormatter = remember { SimpleDateFormat("HH:mm:ss", Locale.US) }

    NyvoraAvatarBackgroundShell {
        Column(
            modifier = Modifier.fillMaxSize()
        ) {
        NyvoraScreenTopBar(
            title = "Screen Observation",
            subtitle = "Accessibility Monitor + MediaProjection",
            onBack = onBack,
            actions = {
                IconButton(onClick = { viewModel.refreshPermissionsAndTelemetry() }) {
                    Icon(Icons.Default.Refresh, contentDescription = "Refresh Screen Status")
                }
            }
        )

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Accessibility Status Monitor section
            item {
                val (statusLabel, statusTone) = when (accessibilityStatus.state) {
                    AccessibilityStatusState.CONNECTED -> "Accessibility Connected" to PillTone.SUCCESS
                    AccessibilityStatusState.ENABLED -> "Accessibility Enabled" to PillTone.BLUE
                    AccessibilityStatusState.DISCONNECTED -> "Accessibility Disconnected" to PillTone.WARNING
                    AccessibilityStatusState.PERMISSION_REQUIRED -> "Accessibility Permission Required" to PillTone.WARNING
                }

                NyvoraCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("A. Accessibility Status Monitor", style = MaterialTheme.typography.titleMedium)
                            Text(
                                text = if (accessibilityStatus.state == AccessibilityStatusState.CONNECTED) {
                                    "Active window: ${obs.appLabel ?: obs.packageName ?: "Waiting"}"
                                } else {
                                    accessibilityStatus.statusExplanation
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        StatusPill(
                            label = statusLabel,
                            tone = statusTone
                        )
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                    if (accessibilityStatus.state != AccessibilityStatusState.CONNECTED) {
                        LiquidGlassButton(
                            onClick = onOpenAccessibilitySettings,
                            modifier = Modifier.fillMaxWidth().testTag("screen_enable_accessibility_btn")
                        ) {
                            Text("Open Accessibility Settings")
                        }
                    } else {
                        Text(
                            text = if (obs.isSensitivePaused) "PRIVACY PAUSE ACTIVE: ${obs.sensitiveReason}" else "Visible accessible nodes captured: ${obs.nodes.size}",
                            style = MaterialTheme.typography.bodySmall,
                            color = if (obs.isSensitivePaused) NyvoraError else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (!accessibilityStatus.lastError.isNullOrBlank()) {
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "Last error: ${accessibilityStatus.lastError}",
                            style = MaterialTheme.typography.bodySmall,
                            color = NyvoraError
                        )
                    }
                    if (accessibilityStatus.diagnostics.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(10.dp))
                        Text("Recent Accessibility Diagnostics", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.tertiary)
                        Spacer(modifier = Modifier.height(4.dp))
                        accessibilityStatus.diagnostics.takeLast(5).reversed().forEach { evt ->
                            val ts = timeFormatter.format(Date(evt.timestamp))
                            Text(
                                text = "[$ts] ${evt.eventType}: ${evt.detail}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            // MediaProjection section
            item {
                NyvoraCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("B. MediaProjection Screen Sharing", style = MaterialTheme.typography.titleMedium)
                            Text(
                                text = capture.statusNote,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        StatusPill(
                            label = when {
                                capture.isStarting -> "Starting..."
                                !capture.isActive -> "Stopped"
                                capture.isPaused -> "Paused"
                                else -> "Sharing"
                            },
                            tone = when {
                                capture.isStarting -> PillTone.BLUE
                                !capture.isActive -> PillTone.NEUTRAL
                                capture.isPaused -> PillTone.WARNING
                                else -> PillTone.SUCCESS
                            }
                        )
                    }
                    if (!capture.lastError.isNullOrBlank()) {
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = capture.lastError ?: "",
                            style = MaterialTheme.typography.bodySmall,
                            color = NyvoraError
                        )
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = "Android 14+ requires explicit consent for each new screen-sharing session. Sensitive screens (banking, passwords, PINs) are automatically paused.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(12.dp))

                    if (!capture.isActive) {
                        LiquidGlassButton(
                            onClick = onRequestScreenShare,
                            enabled = !capture.isStarting,
                            modifier = Modifier.fillMaxWidth().height(50.dp).testTag("start_screen_sharing_btn")
                        ) {
                            Icon(Icons.Default.ScreenShare, contentDescription = null)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(if (capture.isStarting) "Starting Screen Sharing..." else "Start Screen Sharing")
                        }
                    } else {
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            LiquidGlassTonalButton(
                                onClick = { viewModel.pauseOrResumeScreenCapture() },
                                modifier = Modifier.weight(1f).testTag("pause_screen_sharing_btn")
                            ) {
                                Icon(if (capture.isPaused) Icons.Default.PlayArrow else Icons.Default.Pause, contentDescription = null)
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(if (capture.isPaused) "Resume" else "Pause")
                            }
                            LiquidGlassButton(
                                onClick = { viewModel.stopScreenCapture() },
                                isDestructive = true,
                                modifier = Modifier.weight(1f).testTag("stop_screen_sharing_btn")
                            ) {
                                Icon(Icons.Default.Stop, contentDescription = null)
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Stop")
                            }
                        }
                    }

                    val bmp = capture.latestBitmap
                    if (capture.isActive && !capture.isPaused && !obs.isSensitivePaused && bmp != null && !bmp.isRecycled) {
                        Spacer(modifier = Modifier.height(14.dp))
                        Text("Latest Permitted Snapshot Preview", style = MaterialTheme.typography.labelMedium)
                        Spacer(modifier = Modifier.height(6.dp))
                        Image(
                            bitmap = bmp.asImageBitmap(),
                            contentDescription = "Screen capture snapshot preview",
                            contentScale = ContentScale.Fit,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(220.dp)
                                .clip(RoundedCornerShape(14.dp))
                        )
                    }
                }
            }
        }
    }
    }
}

// 10. FLOATING BUBBLE SETTINGS SCREEN
@Composable
fun FloatingBubbleSettingsScreen(
    viewModel: NyvoraViewModel,
    onBack: () -> Unit,
    onRequestOverlayPermission: () -> Unit
) {
    val perms by viewModel.permissions.collectAsStateWithLifecycle()
    val overlayRunning by viewModel.overlayRunning.collectAsStateWithLifecycle()

    NyvoraAvatarBackgroundShell {
        Column(
            modifier = Modifier.fillMaxSize()
        ) {
        NyvoraScreenTopBar(
            title = "Floating Assistant Bubble",
            subtitle = "Overlay access over supported apps",
            onBack = onBack
        )

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item {
                NyvoraCard {
                    Text("Overlay Permission Status", style = MaterialTheme.typography.titleMedium)
                    Spacer(modifier = Modifier.height(6.dp))
                    StatusPill(
                        label = if (perms.overlayGranted) "Display Over Other Apps Granted" else "Permission Not Granted",
                        tone = if (perms.overlayGranted) PillTone.SUCCESS else PillTone.WARNING
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = "The floating bubble lets you drag NYVORA's avatar over other apps, expand a quick text/voice command panel, monitor active steps, or stop a running task anytime. Standard Android overlay privileges do not bypass OS security prompts or FLAG_SECURE windows.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    if (!perms.overlayGranted) {
                        LiquidGlassButton(
                            onClick = onRequestOverlayPermission,
                            modifier = Modifier.fillMaxWidth().testTag("bubble_grant_overlay_btn")
                        ) {
                            Text("Open Overlay Permission Settings")
                        }
                    } else {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Show Floating Bubble", style = MaterialTheme.typography.titleSmall)
                            Switch(
                                checked = overlayRunning,
                                onCheckedChange = { viewModel.toggleFloatingBubble(it) },
                                modifier = Modifier.testTag("bubble_settings_switch")
                            )
                        }
                    }
                }
            }

            item {
                val context = LocalContext.current
                val assistStatus = remember(perms) {
                    AssistantSystemHelper.evaluateDefaultAssistantStatus(context)
                }
                NyvoraCard {
                    Text("Default Digital Assistant & Power Button", style = MaterialTheme.typography.titleMedium)
                    Spacer(modifier = Modifier.height(6.dp))
                    StatusPill(
                        label = if (assistStatus.isDefaultAssistant) "Default Assistant Active" else "Not Default Assistant",
                        tone = if (assistStatus.isDefaultAssistant) PillTone.SUCCESS else PillTone.WARNING
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = assistStatus.summary,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = AssistantSystemHelper.buildXiaomiPowerButtonGuide(),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        LiquidGlassButton(
                            onClick = { AssistantSystemHelper.openDefaultAssistantSettings(context) },
                            modifier = Modifier.weight(1f).testTag("assist_open_default_settings_btn")
                        ) {
                            Text("Default Assistant Settings")
                        }
                        LiquidGlassTonalButton(
                            onClick = { AssistantSystemHelper.openCompactAssistantOverlay(context) },
                            modifier = Modifier.weight(1f).testTag("assist_preview_compact_overlay_btn")
                        ) {
                            Text("Compact Overlay")
                        }
                    }
                }
            }

            item {
                NyvoraCard {
                    Text("Quick Settings & Notification Fallback", style = MaterialTheme.typography.titleMedium)
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "You can also pull down the Xiaomi HyperOS Control Center, tap Edit Tiles, and add the \"NYVORA\" Quick Settings tile to toggle the floating assistant from any app.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
    }
}

// 11. DEVICE CONTROL SCREEN
@Composable
fun DeviceControlScreen(
    viewModel: NyvoraViewModel,
    onBack: () -> Unit
) {
    val telemetry by viewModel.deviceTelemetry.collectAsStateWithLifecycle()
    var lastOutcome by remember { mutableStateOf("Tap any control to execute and verify actual device state.") }
    var brightnessSlider by remember(telemetry.brightnessPercent) {
        mutableFloatStateOf(telemetry.brightnessPercent.toFloat())
    }

    NyvoraAvatarBackgroundShell {
        Column(
            modifier = Modifier.fillMaxSize()
        ) {
        NyvoraScreenTopBar(
            title = "Device Control",
            subtitle = "Verified Xiaomi 13 Lite Hardware & Settings",
            onBack = onBack,
            actions = {
                IconButton(onClick = { viewModel.refreshPermissionsAndTelemetry() }) {
                    Icon(Icons.Default.Refresh, contentDescription = "Refresh Telemetry")
                }
            }
        )

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
                    NyvoraCard(modifier = Modifier.weight(1f)) {
                        Icon(Icons.Default.BatteryChargingFull, contentDescription = null, tint = MaterialTheme.colorScheme.tertiary)
                        Spacer(modifier = Modifier.height(6.dp))
                        Text("${telemetry.batteryPercent}%", style = MaterialTheme.typography.headlineSmall)
                        Text(
                            if (telemetry.isCharging) "Charging" else "On Battery",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    NyvoraCard(modifier = Modifier.weight(1f)) {
                        Icon(Icons.Default.Storage, contentDescription = null, tint = MaterialTheme.colorScheme.tertiary)
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(String.format("%.1f GB", telemetry.storageFreeGb), style = MaterialTheme.typography.headlineSmall)
                        Text(
                            String.format("Free of %.0f GB", telemetry.storageTotalGb),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            item {
                NyvoraCard {
                    Text("Verified Audio & Brightness", style = MaterialTheme.typography.titleMedium)
                    Spacer(modifier = Modifier.height(8.dp))
                    Text("Media Volume: ${telemetry.mediaVolume} / ${telemetry.mediaMaxVolume}", style = MaterialTheme.typography.bodyMedium)
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        LiquidGlassTonalButton(
                            onClick = {
                                lastOutcome = viewModel.deviceControl.executeAction("volume_down").message
                                viewModel.refreshPermissionsAndTelemetry()
                            },
                            modifier = Modifier.weight(1f).testTag("device_vol_down_btn")
                        ) {
                            Icon(Icons.Default.VolumeDown, contentDescription = "Volume Down")
                        }
                        LiquidGlassTonalButton(
                            onClick = {
                                lastOutcome = viewModel.deviceControl.executeAction("volume_mute").message
                                viewModel.refreshPermissionsAndTelemetry()
                            },
                            modifier = Modifier.weight(1f).testTag("device_vol_mute_btn")
                        ) {
                            Icon(Icons.Default.VolumeMute, contentDescription = "Mute")
                        }
                        LiquidGlassTonalButton(
                            onClick = {
                                lastOutcome = viewModel.deviceControl.executeAction("volume_up").message
                                viewModel.refreshPermissionsAndTelemetry()
                            },
                            modifier = Modifier.weight(1f).testTag("device_vol_up_btn")
                        ) {
                            Icon(Icons.Default.VolumeUp, contentDescription = "Volume Up")
                        }
                    }

                    Spacer(modifier = Modifier.height(14.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Screen Brightness: ${brightnessSlider.toInt()}%", style = MaterialTheme.typography.bodyMedium)
                        StatusPill(
                            label = if (telemetry.canWriteBrightness) "Authorized" else "Needs Permission",
                            tone = if (telemetry.canWriteBrightness) PillTone.SUCCESS else PillTone.WARNING
                        )
                    }
                    Slider(
                        value = brightnessSlider,
                        onValueChange = { brightnessSlider = it },
                        valueRange = 5f..100f
                    )
                    LiquidGlassButton(
                        onClick = {
                            val raw = ((brightnessSlider / 100f) * 255).toInt()
                            lastOutcome = viewModel.deviceControl.executeAction("brightness_set", raw.toString()).message
                            viewModel.refreshPermissionsAndTelemetry()
                        },
                        modifier = Modifier.fillMaxWidth().testTag("device_apply_brightness_btn")
                    ) {
                        Icon(Icons.Default.BrightnessHigh, contentDescription = null)
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Apply & Verify Brightness")
                    }
                }
            }

            item {
                NyvoraCard {
                    Text("System Settings & Phone Actions", style = MaterialTheme.typography.titleMedium)
                    Spacer(modifier = Modifier.height(10.dp))
                    val panels = listOf(
                        Triple("Wi-Fi", Icons.Default.Wifi, "wifi_settings"),
                        Triple("Bluetooth", Icons.Default.Bluetooth, "bluetooth_settings"),
                        Triple("Display", Icons.Default.BrightnessHigh, "display_settings"),
                        Triple("Sound", Icons.Default.VolumeUp, "sound_settings"),
                        Triple("Location", Icons.Default.LocationOn, "location_settings"),
                        Triple("About Phone", Icons.Default.PhoneAndroid, "about_phone"),
                        Triple("App Settings", Icons.Default.Settings, "app_settings"),
                        Triple("All Settings", Icons.Default.Settings, "open_settings"),
                        Triple("Lock Screen", Icons.Default.Lock, "lock_screen"),
                        Triple("Recent Apps", Icons.Default.Apps, "open_recents")
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        panels.chunked(2).forEach { pair ->
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                pair.forEach { (label, icon, action) ->
                                    val tag = if (action == "lock_screen") "device_lock_screen_btn" else "device_panel_$action"
                                    LiquidGlassTonalButton(
                                        onClick = { lastOutcome = viewModel.deviceControl.executeAction(action).message },
                                        modifier = Modifier.weight(1f).height(48.dp).testTag(tag)
                                    ) {
                                        Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(label, maxLines = 1)
                                    }
                                }
                            }
                        }
                    }
                }
            }

            item {
                NyvoraCard(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh) {
                    Text("Last Verified Result", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.tertiary)
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(lastOutcome, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
                }
            }
        }
    }
    }
}

// 12. FILES & DOWNLOADS SCREEN
@Composable
fun FilesAndDownloadsScreen(
    viewModel: NyvoraViewModel,
    onBack: () -> Unit,
    onOpenSafFolderPicker: () -> Unit
) {
    val files by viewModel.safFiles.collectAsStateWithLifecycle()
    val downloads by viewModel.downloads.collectAsStateWithLifecycle()
    var searchQuery by remember { mutableStateOf("") }
    var downloadUrl by remember { mutableStateOf("") }

    NyvoraAvatarBackgroundShell {
        Column(
            modifier = Modifier.fillMaxSize()
        ) {
        NyvoraScreenTopBar(
            title = "Files & Downloads",
            subtitle = "SAF File Access & Resumable Downloader",
            onBack = onBack
        )

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Download manager card
            item {
                NyvoraCard {
                    Text("Download URL", style = MaterialTheme.typography.titleMedium)
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = downloadUrl,
                            onValueChange = { downloadUrl = it },
                            placeholder = { Text("https://example.com/file.pdf") },
                            singleLine = true,
                            colors = nyvoraGlassTextFieldColors(),
                            modifier = Modifier.weight(1f).testTag("download_url_input")
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        LiquidGlassButton(
                            onClick = {
                                if (downloadUrl.isNotBlank()) {
                                    viewModel.fileManager.startDownload(downloadUrl)
                                    downloadUrl = ""
                                }
                            },
                            modifier = Modifier.height(54.dp).testTag("download_start_btn")
                        ) {
                            Icon(Icons.Default.Download, contentDescription = "Download")
                        }
                    }
                }
            }

            if (downloads.isNotEmpty()) {
                item { Text("Active & Recent Downloads", style = MaterialTheme.typography.titleMedium) }
                items(downloads, key = { it.id }) { dl ->
                    NyvoraCard {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(dl.fileName, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                            StatusPill(
                                label = dl.status,
                                tone = when (dl.status) {
                                    "COMPLETED" -> PillTone.SUCCESS
                                    "FAILED" -> PillTone.ERROR
                                    "PAUSED" -> PillTone.WARNING
                                    else -> PillTone.BLUE
                                }
                            )
                        }
                        if (dl.totalBytes > 0L) {
                            Spacer(modifier = Modifier.height(8.dp))
                            LinearProgressIndicator(
                                progress = { (dl.bytesDownloaded.toFloat() / dl.totalBytes.toFloat()).coerceIn(0f, 1f) },
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "${dl.bytesDownloaded / 1024} KB" + if (dl.totalBytes > 0) " / ${dl.totalBytes / 1024} KB" else "",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (!dl.errorMessage.isNullOrBlank()) {
                            Text(dl.errorMessage ?: "", style = MaterialTheme.typography.bodySmall, color = NyvoraError)
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (dl.status == "DOWNLOADING") {
                                LiquidGlassTonalButton(onClick = { viewModel.fileManager.pauseDownload(dl.id) }) { Text("Pause") }
                            } else if (dl.status == "PAUSED" || dl.status == "FAILED") {
                                LiquidGlassTonalButton(onClick = { viewModel.fileManager.resumeDownload(dl.id) }) { Text("Resume") }
                            }
                            LiquidGlassTonalButton(onClick = { viewModel.fileManager.cancelAndDeleteDownload(dl.id) }) { Text("Remove") }
                        }
                    }
                }
            }

            // SAF Folders & File Search
            item {
                NyvoraCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Accessible Folders (SAF)", style = MaterialTheme.typography.titleMedium)
                        LiquidGlassTonalButton(
                            onClick = onOpenSafFolderPicker,
                            modifier = Modifier.testTag("saf_pick_folder_btn")
                        ) {
                            Icon(Icons.Default.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Grant Folder")
                        }
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = searchQuery,
                            onValueChange = {
                                searchQuery = it
                                viewModel.refreshAccessibleFiles(it)
                            },
                            label = { Text("Search filenames") },
                            singleLine = true,
                            colors = nyvoraGlassTextFieldColors(),
                            modifier = Modifier.weight(1f).testTag("files_search_input")
                        )
                    }
                }
            }

            items(files, key = { it.uri.toString() }) { item ->
                NyvoraCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(item.name, style = MaterialTheme.typography.titleSmall)
                            Text(
                                "${if (item.isDirectory) "Folder" else "${item.sizeBytes / 1024} KB"} • ${item.mimeType}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (!item.isDirectory) {
                            IconButton(onClick = { viewModel.fileManager.openFileSafely(item.uri, item.mimeType) }) {
                                Icon(Icons.Default.PlayArrow, contentDescription = "Open File", tint = MaterialTheme.colorScheme.tertiary)
                            }
                            IconButton(onClick = { viewModel.fileManager.shareFile(item.uri, item.mimeType) }) {
                                Icon(Icons.Default.Share, contentDescription = "Share File", tint = MaterialTheme.colorScheme.tertiary)
                            }
                        }
                    }
                }
            }
        }
    }
    }
}

// 13. MEMORY & HISTORY SCREEN
@Composable
fun MemoryAndHistoryScreen(
    viewModel: NyvoraViewModel,
    onBack: () -> Unit,
    onNavigate: (String) -> Unit
) {
    val context = LocalContext.current
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val memories by viewModel.memories.collectAsStateWithLifecycle()
    val memorySummaries by viewModel.memorySummaries.collectAsStateWithLifecycle()
    val routines by viewModel.routines.collectAsStateWithLifecycle()
    val memoryFeedback by viewModel.memoryFeedback.collectAsStateWithLifecycle()
    val memorySuccessNotice by viewModel.memorySuccessNotice.collectAsStateWithLifecycle()
    val historySearchResult by viewModel.historySearchResult.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()

    var selectedCategory by remember { mutableStateOf(MemoryCatalog.CATEGORIES.first()) }
    var editingId by remember { mutableStateOf(0L) }
    var keyInput by remember { mutableStateOf("") }
    var valInput by remember { mutableStateOf("") }
    var isSensitive by remember { mutableStateOf(false) }

    var memorySearchQuery by remember { mutableStateOf("") }
    var historySearchQuery by remember { mutableStateOf("") }

    var routineTitle by remember { mutableStateOf("") }
    var routinePrompt by remember { mutableStateOf("") }

    val filteredMemories = remember(memories, memorySearchQuery) {
        val q = memorySearchQuery.trim().lowercase()
        if (q.isEmpty()) memories
        else memories.filter { entry ->
            val valueText = viewModel.displayMemoryValue(entry).lowercase()
            entry.keyLabel.lowercase().contains(q) ||
                entry.category.lowercase().contains(q) ||
                valueText.contains(q)
        }
    }

    NyvoraAvatarBackgroundShell {
        Column(
            modifier = Modifier.fillMaxSize()
        ) {
            NyvoraScreenTopBar(
                title = "Memory & History",
                subtitle = "Persistent Facts, Summaries & Conversation Search",
                onBack = onBack
            )

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
            item {
                NyvoraCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Enable Personal Memory", style = MaterialTheme.typography.titleMedium)
                            Text("NYVORA never silently stores data or saves passwords, API keys, or secrets.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Switch(
                            checked = settings.memoryEnabled,
                            onCheckedChange = { enabled ->
                                scope.launch { viewModel.prefsRepo.setMemoryEnabled(enabled) }
                            },
                            modifier = Modifier.testTag("memory_enabled_switch")
                        )
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                    val chatGptImportLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
                        contract = androidx.activity.result.contract.ActivityResultContracts.OpenDocument()
                    ) { uri ->
                        if (uri != null) {
                            scope.launch {
                                val raw = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                                    runCatching {
                                        context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                                    }.getOrNull()
                                }
                                if (!raw.isNullOrBlank()) {
                                    viewModel.importChatGptExport(raw)
                                }
                            }
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        LiquidGlassTonalButton(
                            onClick = {
                                val json = viewModel.exportUserDataJson()
                                val intent = Intent(Intent.ACTION_SEND).apply {
                                    type = "application/json"
                                    putExtra(Intent.EXTRA_TEXT, json)
                                }
                                context.startActivity(Intent.createChooser(intent, "Export NYVORA Memory"))
                            },
                            modifier = Modifier.weight(1f).testTag("memory_export_btn")
                        ) {
                            Text("Export Data")
                        }
                        LiquidGlassTonalButton(
                            onClick = { viewModel.clearConversationHistory() },
                            modifier = Modifier.weight(1f).testTag("memory_clear_chat_btn")
                        ) {
                            Text("Clear Chat")
                        }
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    LiquidGlassTonalButton(
                        onClick = { chatGptImportLauncher.launch(arrayOf("application/json", "text/plain")) },
                        modifier = Modifier.fillMaxWidth().testTag("memory_import_chatgpt_btn")
                    ) {
                        Text("Import ChatGPT Export (.json)")
                    }
                }
            }

            item {
                NyvoraCard {
                    Text(
                        text = if (editingId == 0L) "Add Approved Memory" else "Edit Memory #$editingId",
                        style = MaterialTheme.typography.titleMedium
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(MemoryCatalog.CATEGORIES) { cat ->
                            val selected = selectedCategory == cat
                            LiquidGlassTonalButton(
                                onClick = { selectedCategory = cat },
                                tintColor = if (selected) NyvoraGlassTintBlue else MaterialTheme.colorScheme.surfaceContainerLow,
                                borderColor = if (selected) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.outline,
                                modifier = Modifier.testTag("memory_cat_${cat.lowercase().replace(" ", "_")}")
                            ) {
                                Text(cat, style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    OutlinedTextField(
                        value = keyInput,
                        onValueChange = {
                            keyInput = it
                            if (memoryFeedback != null) viewModel.clearMemoryFeedback()
                        },
                        label = { Text("Label (e.g. Coding Project / Language Style)") },
                        singleLine = true,
                        colors = nyvoraGlassTextFieldColors(),
                        modifier = Modifier.fillMaxWidth().testTag("memory_key_input")
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    OutlinedTextField(
                        value = valInput,
                        onValueChange = {
                            valInput = it
                            if (memoryFeedback != null) viewModel.clearMemoryFeedback()
                        },
                        label = { Text("Value") },
                        singleLine = false,
                        colors = nyvoraGlassTextFieldColors(),
                        modifier = Modifier.fillMaxWidth().testTag("memory_val_input")
                    )
                    if (!memoryFeedback.isNullOrBlank()) {
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = memoryFeedback ?: "",
                            style = MaterialTheme.typography.bodySmall,
                            color = NyvoraError,
                            modifier = Modifier.testTag("memory_feedback_error")
                        )
                    }
                    if (!memorySuccessNotice.isNullOrBlank()) {
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = memorySuccessNotice ?: "",
                            style = MaterialTheme.typography.bodySmall,
                            color = NyvoraSuccess,
                            modifier = Modifier.testTag("memory_feedback_success")
                        )
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Switch(checked = isSensitive, onCheckedChange = { isSensitive = it })
                        Spacer(modifier = Modifier.width(8.dp))
                        Icon(Icons.Default.Lock, contentDescription = null, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.tertiary)
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Encrypt with Android Keystore", style = MaterialTheme.typography.bodySmall)
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        LiquidGlassButton(
                            onClick = {
                                if (keyInput.isNotBlank() && valInput.isNotBlank()) {
                                    val ok = viewModel.saveMemory(selectedCategory, keyInput, valInput, isSensitive, existingId = editingId)
                                    if (ok) {
                                        editingId = 0L
                                        keyInput = ""
                                        valInput = ""
                                        isSensitive = false
                                    }
                                }
                            },
                            modifier = Modifier.weight(1f).testTag("memory_save_btn")
                        ) {
                            Icon(if (editingId == 0L) Icons.Default.Add else Icons.Default.Edit, contentDescription = null)
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(if (editingId == 0L) "Save Memory" else "Update Memory")
                        }
                        if (editingId != 0L) {
                            LiquidGlassTonalButton(
                                onClick = {
                                    editingId = 0L
                                    keyInput = ""
                                    valInput = ""
                                    isSensitive = false
                                },
                                modifier = Modifier.testTag("memory_cancel_edit_btn")
                            ) {
                                Text("Cancel")
                            }
                        }
                    }
                }
            }

            // Search Saved Memories + Search Older Conversations, Tasks & Summaries
            item {
                NyvoraCard {
                    Text("Search Saved Memories & Past History", style = MaterialTheme.typography.titleMedium)
                    Spacer(modifier = Modifier.height(8.dp))
                    OutlinedTextField(
                        value = memorySearchQuery,
                        onValueChange = { memorySearchQuery = it },
                        label = { Text("Filter saved memories (${memories.size} total)") },
                        singleLine = true,
                        colors = nyvoraGlassTextFieldColors(),
                        modifier = Modifier.fillMaxWidth().testTag("memory_search_input")
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = historySearchQuery,
                            onValueChange = { historySearchQuery = it },
                            label = { Text("Search past chats, tasks, or \"yesterday\"") },
                            singleLine = true,
                            colors = nyvoraGlassTextFieldColors(),
                            modifier = Modifier.weight(1f).testTag("history_search_input")
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        LiquidGlassButton(
                            onClick = { viewModel.searchHistoryManually(historySearchQuery) },
                            modifier = Modifier.height(54.dp).testTag("history_search_btn")
                        ) {
                            Text("Find")
                        }
                    }

                    historySearchResult?.let { res ->
                        Spacer(modifier = Modifier.height(10.dp))
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                            modifier = Modifier.fillMaxWidth().testTag("history_search_result_card")
                        ) {
                            Column(modifier = Modifier.padding(12.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = if (res.foundAnyMatch) "Verified History Matches" else "No Matches Found",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.tertiary
                                    )
                                    LiquidGlassTonalButton(onClick = { viewModel.clearHistorySearchResult() }) {
                                        Text("Clear")
                                    }
                                }
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(res.formattedReply, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface)
                                val firstTaskOrPrompt = res.continuableWorkPrompt ?: res.matchedTasks.firstOrNull()?.userPrompt
                                if (!firstTaskOrPrompt.isNullOrBlank()) {
                                    Spacer(modifier = Modifier.height(8.dp))
                                    LiquidGlassButton(
                                        onClick = {
                                            viewModel.submitTaskOrChat(firstTaskOrPrompt, runAsAgentTask = true)
                                            onNavigate(NyvoraRoutes.TASK_PROGRESS)
                                        },
                                        modifier = Modifier.fillMaxWidth().testTag("history_continue_btn")
                                    ) {
                                        Text("Continue: \"${firstTaskOrPrompt.take(36)}\"")
                                    }
                                }
                            }
                        }
                    }
                }
            }

            items(filteredMemories, key = { it.id }) { m ->
                NyvoraCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                StatusPill(label = m.category, tone = PillTone.NEUTRAL)
                                if (m.isSensitive) {
                                    Spacer(modifier = Modifier.width(6.dp))
                                    StatusPill(label = "Encrypted", tone = PillTone.BLUE)
                                }
                            }
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(m.keyLabel, style = MaterialTheme.typography.titleSmall)
                            Text(viewModel.displayMemoryValue(m), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        IconButton(
                            onClick = {
                                editingId = m.id
                                selectedCategory = if (m.category in MemoryCatalog.CATEGORIES) m.category else MemoryCatalog.CATEGORIES.first()
                                keyInput = m.keyLabel
                                valInput = viewModel.displayMemoryValue(m)
                                isSensitive = m.isSensitive
                            },
                            modifier = Modifier.testTag("memory_edit_${m.id}")
                        ) {
                            Icon(Icons.Default.Edit, contentDescription = "Edit Memory", tint = MaterialTheme.colorScheme.tertiary)
                        }
                        IconButton(
                            onClick = {
                                if (editingId == m.id) editingId = 0L
                                viewModel.deleteMemory(m.id)
                            },
                            modifier = Modifier.testTag("memory_delete_${m.id}")
                        ) {
                            Icon(Icons.Default.Delete, contentDescription = "Delete Memory", tint = NyvoraError)
                        }
                    }
                }
            }

            item {
                NyvoraCard {
                    Text("User-Created Routines", style = MaterialTheme.typography.titleMedium)
                    Spacer(modifier = Modifier.height(8.dp))
                    OutlinedTextField(
                        value = routineTitle,
                        onValueChange = { routineTitle = it },
                        label = { Text("Routine Title") },
                        singleLine = true,
                        colors = nyvoraGlassTextFieldColors(),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    OutlinedTextField(
                        value = routinePrompt,
                        onValueChange = { routinePrompt = it },
                        label = { Text("Instruction (e.g. Open YouTube and search Dr Israr Ahmed)") },
                        colors = nyvoraGlassTextFieldColors(),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    LiquidGlassTonalButton(
                        onClick = {
                            if (routineTitle.isNotBlank() && routinePrompt.isNotBlank()) {
                                viewModel.addRoutine(routineTitle, routineTitle.lowercase(), routinePrompt)
                                routineTitle = ""
                                routinePrompt = ""
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Create Routine")
                    }
                }
            }

            if (memorySummaries.isNotEmpty()) {
                item {
                    Text("Conversation Memory Summaries (${memorySummaries.size})", style = MaterialTheme.typography.titleMedium)
                }
                items(memorySummaries.take(8), key = { "sum_${it.id}" }) { summary ->
                    NyvoraCard {
                        Text(summary.topicTitle, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.tertiary)
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(summary.summaryText, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }

            items(routines, key = { it.id }) { r ->
                NyvoraCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(r.title, style = MaterialTheme.typography.titleSmall)
                            Text(r.instructionPrompt, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        LiquidGlassTonalButton(
                            onClick = {
                                viewModel.submitTaskOrChat(r.instructionPrompt, runAsAgentTask = true)
                                onNavigate(NyvoraRoutes.TASK_PROGRESS)
                            }
                        ) { Text("Run") }
                        IconButton(onClick = { viewModel.deleteRoutine(r.id) }) {
                            Icon(Icons.Default.Delete, contentDescription = "Delete Routine", tint = NyvoraError)
                        }
                    }
                }
            }
        }
    }
    }
}
