package com.example.core.permissions

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class PermissionKind {
    MICROPHONE,
    CAMERA,
    NOTIFICATIONS,
    NOTIFICATION_LISTENER,
    OVERLAY,
    ACCESSIBILITY,
    SCREEN_CAPTURE,
    BATTERY_OPTIMIZATION,
    CONTACTS,
    PHONE_CALL,
    WRITE_SETTINGS,
    STORAGE_SAF
}

data class PermissionStatusItem(
    val kind: PermissionKind,
    val title: String,
    val rationale: String,
    val isGranted: Boolean,
    val isActiveSession: Boolean = false,
    val unavailableFeatures: String = ""
)

data class PermissionSnapshot(
    val microphoneGranted: Boolean = false,
    val cameraGranted: Boolean = false,
    val notificationsGranted: Boolean = true,
    val notificationListenerEnabled: Boolean = false,
    val overlayGranted: Boolean = false,
    val accessibilityEnabled: Boolean = false,
    val screenCaptureActive: Boolean = false,
    val batteryOptimizationIgnored: Boolean = false,
    val contactsGranted: Boolean = false,
    val phoneGranted: Boolean = false,
    val writeSettingsGranted: Boolean = false,
    val safTreeCount: Int = 0
)

class PermissionMonitor(private val context: Context) {
    private val _snapshot = MutableStateFlow(readCurrentSnapshot(screenCaptureActive = false))
    val snapshot: StateFlow<PermissionSnapshot> = _snapshot.asStateFlow()

    fun refresh(screenCaptureActive: Boolean = _snapshot.value.screenCaptureActive): PermissionSnapshot {
        val latest = readCurrentSnapshot(screenCaptureActive)
        _snapshot.value = latest
        return latest
    }

    fun readCurrentSnapshot(screenCaptureActive: Boolean = false): PermissionSnapshot {
        val mic = ContextCompat.checkSelfPermission(
            context, Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED

        val camera = ContextCompat.checkSelfPermission(
            context, Manifest.permission.CAMERA
        ) == PackageManager.PERMISSION_GRANTED

        val notif = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context, Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }

        val notifListener = isNotificationListenerEnabled()
        val overlay = Settings.canDrawOverlays(context)
        val accessibility = isAccessibilityServiceEnabled()
        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        val batteryIgnored = pm?.isIgnoringBatteryOptimizations(context.packageName) ?: false
        val contacts = ContextCompat.checkSelfPermission(
            context, Manifest.permission.READ_CONTACTS
        ) == PackageManager.PERMISSION_GRANTED
        val phone = ContextCompat.checkSelfPermission(
            context, Manifest.permission.CALL_PHONE
        ) == PackageManager.PERMISSION_GRANTED
        val writeSettings = Settings.System.canWrite(context)
        val safCount = context.contentResolver.persistedUriPermissions.size

        return PermissionSnapshot(
            microphoneGranted = mic,
            cameraGranted = camera,
            notificationsGranted = notif,
            notificationListenerEnabled = notifListener,
            overlayGranted = overlay,
            accessibilityEnabled = accessibility,
            screenCaptureActive = screenCaptureActive,
            batteryOptimizationIgnored = batteryIgnored,
            contactsGranted = contacts,
            phoneGranted = phone,
            writeSettingsGranted = writeSettings,
            safTreeCount = safCount
        )
    }

    fun isNotificationListenerEnabled(): Boolean {
        val flat = runCatching {
            Settings.Secure.getString(context.contentResolver, "enabled_notification_listeners")
        }.getOrNull().orEmpty()
        return flat.contains(context.packageName, ignoreCase = true)
    }

    fun isAccessibilityServiceEnabled(): Boolean {
        val report = com.example.android.accessibility.AccessibilityBridge.evaluateSystemStatus(context)
        return report.isEnabledInSettings
    }

    fun toStatusItems(snapshot: PermissionSnapshot = _snapshot.value): List<PermissionStatusItem> {
        return listOf(
            PermissionStatusItem(
                kind = PermissionKind.MICROPHONE,
                title = "Microphone",
                rationale = "Required for Gemini Live voice conversations and Urdu/English speech recognition.",
                isGranted = snapshot.microphoneGranted,
                unavailableFeatures = "Unavailable without this: Live voice conversation, hands-free STT, voice notes."
            ),
            PermissionStatusItem(
                kind = PermissionKind.CAMERA,
                title = "Camera (Visual Lens)",
                rationale = "Used only when you explicitly open Visual Lens and tap Capture to inspect an image with AI.",
                isGranted = snapshot.cameraGranted,
                unavailableFeatures = "Unavailable without this: Visual Lens live preview and on-demand camera frame analysis."
            ),
            PermissionStatusItem(
                kind = PermissionKind.NOTIFICATIONS,
                title = "Notifications",
                rationale = "Displays truthful foreground service controls, active tasks, and pause/stop buttons.",
                isGranted = snapshot.notificationsGranted,
                unavailableFeatures = "Unavailable without this: Background assistant notification bar controls (Mute/Pause/Stop)."
            ),
            PermissionStatusItem(
                kind = PermissionKind.NOTIFICATION_LISTENER,
                title = "Notification Listener (Media Metadata)",
                rationale = "Optional access for reading active media track titles/states and verifying track changes.",
                isGranted = snapshot.notificationListenerEnabled,
                unavailableFeatures = "Limited without this: Media buttons still work via AudioManager, but exact track info/verification is unavailable."
            ),
            PermissionStatusItem(
                kind = PermissionKind.OVERLAY,
                title = "Floating Assistant Bubble",
                rationale = "Allows NYVORA's compact floating avatar bubble to stay accessible over other apps.",
                isGranted = snapshot.overlayGranted,
                unavailableFeatures = "Unavailable without this: Floating overlay bubble across other apps."
            ),
            PermissionStatusItem(
                kind = PermissionKind.ACCESSIBILITY,
                title = "UI Automation (Accessibility)",
                rationale = "Reads permitted app nodes and performs user-approved clicks, typing, scrolling, and navigation.",
                isGranted = snapshot.accessibilityEnabled,
                unavailableFeatures = "Unavailable without this: Cross-app taps, typing, scrolling, Back/Home/Recents, screen lock action."
            ),
            PermissionStatusItem(
                kind = PermissionKind.SCREEN_CAPTURE,
                title = "Screen Observation (MediaProjection)",
                rationale = "Requires explicit Android consent each session to visually inspect on-screen context.",
                isGranted = snapshot.screenCaptureActive,
                isActiveSession = snapshot.screenCaptureActive,
                unavailableFeatures = "Inactive until started: Visual screen Q&A uses only Accessibility node text."
            ),
            PermissionStatusItem(
                kind = PermissionKind.BATTERY_OPTIMIZATION,
                title = "Battery Optimization Exemption",
                rationale = "Optional OS setting helping Android 15 / Xiaomi HyperOS avoid killing background voice or task services.",
                isGranted = snapshot.batteryOptimizationIgnored,
                unavailableFeatures = "Risk without this: HyperOS/Android Doze may pause background services when screen turns off."
            ),
            PermissionStatusItem(
                kind = PermissionKind.STORAGE_SAF,
                title = "Folders & Files (SAF)",
                rationale = "Grants scoped access to user-selected folders via Android's Storage Access Framework (${snapshot.safTreeCount} granted).",
                isGranted = snapshot.safTreeCount > 0,
                unavailableFeatures = "Unavailable without this: Scoped folder browsing & batch file actions outside app storage."
            ),
            PermissionStatusItem(
                kind = PermissionKind.CONTACTS,
                title = "Contacts (Optional)",
                rationale = "Helps verify exact recipient names before preparing WhatsApp or SMS messages.",
                isGranted = snapshot.contactsGranted,
                unavailableFeatures = "Limited without this: Recipient lookup by name is skipped; supply exact phone number instead."
            ),
            PermissionStatusItem(
                kind = PermissionKind.PHONE_CALL,
                title = "Phone Calls (Optional)",
                rationale = "Used only when you explicitly ask NYVORA to place a phone call after confirmation.",
                isGranted = snapshot.phoneGranted,
                unavailableFeatures = "Limited without this: Direct calls fall back to opening the Android dialer."
            ),
            PermissionStatusItem(
                kind = PermissionKind.WRITE_SETTINGS,
                title = "Modify System Settings (Optional)",
                rationale = "Allows adjusting display brightness when authorized by Android settings.",
                isGranted = snapshot.writeSettingsGranted,
                unavailableFeatures = "Limited without this: Brightness changes open System Display Settings instead."
            )
        )
    }

    fun buildSettingsIntent(kind: PermissionKind): Intent {
        return when (kind) {
            PermissionKind.OVERLAY -> Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:${context.packageName}")
            )
            PermissionKind.ACCESSIBILITY -> Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
            PermissionKind.NOTIFICATION_LISTENER -> Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
            PermissionKind.BATTERY_OPTIMIZATION -> Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
            PermissionKind.WRITE_SETTINGS -> Intent(
                Settings.ACTION_MANAGE_WRITE_SETTINGS,
                Uri.parse("package:${context.packageName}")
            )
            PermissionKind.NOTIFICATIONS -> Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            }
            else -> Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.parse("package:${context.packageName}")
            )
        }.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
}
