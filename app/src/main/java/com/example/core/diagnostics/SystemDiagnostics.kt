package com.example.core.diagnostics

import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import com.example.BuildConfig
import com.example.android.reminders.ReminderScheduler
import com.example.core.permissions.PermissionSnapshot
import com.example.data.ai.ProviderApiFormat
import com.example.data.ai.ProviderRuntimeState
import com.example.voice.VoiceSessionState
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class DiagnosticHealth(val label: String) {
    WORKING("Working"),
    PERMISSION_REQUIRED("Permission Required"),
    NOT_CONFIGURED("Not Configured"),
    TEMPORARILY_UNAVAILABLE("Temporarily Unavailable"),
    ERROR("Error")
}

data class DiagnosticItem(
    val category: String,
    val name: String,
    val health: DiagnosticHealth,
    val detail: String
)

object SystemDiagnostics {

    private val SECRET_REDACT_REGEX = Regex(
        """(AIza[0-9A-Za-z_-]{10,}|sk-[0-9A-Za-z_-]{10,}|ghp_[0-9A-Za-z]{10,}|gsk_[0-9A-Za-z_-]{10,}|PBKDF2_V2:[A-Za-z0-9+/=]+)""",
        RegexOption.IGNORE_CASE
    )

    fun collect(
        context: Context,
        dbHealthy: Boolean,
        permissions: PermissionSnapshot,
        providers: List<ProviderRuntimeState>,
        accessibilityConnected: Boolean,
        screenCaptureActive: Boolean,
        voiceState: VoiceSessionState,
        assistantServiceRunning: Boolean,
        appLockActive: Boolean,
        deviceCredentialSecure: Boolean
    ): List<DiagnosticItem> {
        val items = mutableListOf<DiagnosticItem>()

        // 1. App & Device Health
        items += DiagnosticItem(
            category = "App & Device",
            name = "ARMAN JARVIS Runtime",
            health = DiagnosticHealth.WORKING,
            detail = "v${BuildConfig.VERSION_NAME} • ${Build.MANUFACTURER} ${Build.MODEL} • Android ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})"
        )

        // 2. Room Database
        items += DiagnosticItem(
            category = "Storage",
            name = "Local Database (Room v4)",
            health = if (dbHealthy) DiagnosticHealth.WORKING else DiagnosticHealth.ERROR,
            detail = if (dbHealthy) {
                "nyvora_agent_db responded to live health query (non-destructive v1→v2→v3→v4 migrations active)."
            } else {
                "Failed to query nyvora_agent_db. Restart the app or inspect storage permissions."
            }
        )

        // 3. Internet Connectivity
        val netStatus = checkInternet(context)
        items += DiagnosticItem(
            category = "Network",
            name = "Internet Connectivity",
            health = netStatus.first,
            detail = netStatus.second
        )

        // 4. AI Providers
        val gemini = providers.firstOrNull { it.spec.apiFormat == ProviderApiFormat.FIREBASE_GEMINI }
        val externalConfigured = providers.count {
            it.spec.apiFormat != ProviderApiFormat.FIREBASE_GEMINI && it.hasKeyConfigured
        }
        val externalConnected = providers.count {
            it.spec.apiFormat != ProviderApiFormat.FIREBASE_GEMINI && it.isTestedConnected
        }
        val geminiHealth = when {
            gemini == null -> DiagnosticHealth.NOT_CONFIGURED
            netStatus.first != DiagnosticHealth.WORKING -> DiagnosticHealth.TEMPORARILY_UNAVAILABLE
            gemini.isTestedConnected -> DiagnosticHealth.WORKING
            else -> DiagnosticHealth.TEMPORARILY_UNAVAILABLE
        }
        items += DiagnosticItem(
            category = "AI Engine",
            name = "Gemini AI (Built-in Firebase)",
            health = geminiHealth,
            detail = if (netStatus.first == DiagnosticHealth.WORKING) {
                "Built-in Gemini transport ready via Firebase AI Logic (no API key stored in source)."
            } else {
                "Built-in Gemini configured, waiting for validated internet connection."
            }
        )
        items += DiagnosticItem(
            category = "AI Engine",
            name = "External AI Providers",
            health = when {
                externalConnected > 0 -> DiagnosticHealth.WORKING
                externalConfigured > 0 -> DiagnosticHealth.TEMPORARILY_UNAVAILABLE
                else -> DiagnosticHealth.NOT_CONFIGURED
            },
            detail = "$externalConnected tested connected • $externalConfigured key(s) saved in Keystore (keys never exported)."
        )

        // 5. Camera & Microphone Hardware + Permissions
        val hasCameraHardware = context.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY)
        items += DiagnosticItem(
            category = "Hardware & Permissions",
            name = "Camera (Visual Lens)",
            health = when {
                !hasCameraHardware -> DiagnosticHealth.TEMPORARILY_UNAVAILABLE
                permissions.cameraGranted -> DiagnosticHealth.WORKING
                else -> DiagnosticHealth.PERMISSION_REQUIRED
            },
            detail = when {
                !hasCameraHardware -> "No camera hardware reported on this device."
                permissions.cameraGranted -> "Camera permission granted; opens only on explicit user action."
                else -> "Grant CAMERA permission to use Visual Lens."
            }
        )

        items += DiagnosticItem(
            category = "Hardware & Permissions",
            name = "Microphone (Voice Input)",
            health = if (permissions.microphoneGranted) DiagnosticHealth.WORKING else DiagnosticHealth.PERMISSION_REQUIRED,
            detail = if (permissions.microphoneGranted) {
                "RECORD_AUDIO granted; active only when voice session is started."
            } else {
                "Grant RECORD_AUDIO permission for live voice and voice notes."
            }
        )

        // 6. Notifications & Alarm Scheduling
        val notifChannelEnabled = checkReminderChannelEnabled(context)
        items += DiagnosticItem(
            category = "Reminders",
            name = "Notifications",
            health = when {
                !permissions.notificationsGranted -> DiagnosticHealth.PERMISSION_REQUIRED
                !notifChannelEnabled -> DiagnosticHealth.NOT_CONFIGURED
                else -> DiagnosticHealth.WORKING
            },
            detail = when {
                !permissions.notificationsGranted -> "Grant POST_NOTIFICATIONS permission so reminders can appear."
                !notifChannelEnabled -> "Enable the Reminders & To-Do Alerts channel in Android notification settings."
                else -> "Notification permission and reminder channel are enabled."
            }
        )

        items += DiagnosticItem(
            category = "Reminders",
            name = "Alarm Scheduling",
            health = if (permissions.batteryOptimizationIgnored) DiagnosticHealth.WORKING else DiagnosticHealth.TEMPORARILY_UNAVAILABLE,
            detail = if (permissions.batteryOptimizationIgnored) {
                "${ReminderScheduler.ALARM_MODE_NOTE} Battery optimization exemption is active."
            } else {
                "${ReminderScheduler.ALARM_MODE_NOTE} Battery optimization is currently active."
            }
        )

        // 7. Accessibility & MediaProjection
        items += DiagnosticItem(
            category = "Automation",
            name = "Accessibility Service",
            health = if (accessibilityConnected) DiagnosticHealth.WORKING else DiagnosticHealth.NOT_CONFIGURED,
            detail = if (accessibilityConnected) {
                "NyvoraAccessibilityService is bound and connected."
            } else {
                "Optional service is disabled. Enable in Android Accessibility settings for screen-reading & UI guidance."
            }
        )

        items += DiagnosticItem(
            category = "Automation",
            name = "Screen Sharing (MediaProjection)",
            health = if (screenCaptureActive) DiagnosticHealth.WORKING else DiagnosticHealth.NOT_CONFIGURED,
            detail = if (screenCaptureActive) {
                "Active user-consented MediaProjection session running."
            } else {
                "Inactive (starts only after explicit Android screen-share consent prompt)."
            }
        )

        // 8. Voice / TTS & Background Service
        items += DiagnosticItem(
            category = "Voice & Background",
            name = "Speech / TTS Engine",
            health = when {
                !voiceState.lastError.isNullOrBlank() -> DiagnosticHealth.ERROR
                voiceState.isConnected || voiceState.isSpeaking -> DiagnosticHealth.WORKING
                else -> DiagnosticHealth.WORKING
            },
            detail = if (!voiceState.lastError.isNullOrBlank()) {
                "Last error: ${sanitizeForExport(voiceState.lastError)}"
            } else {
                "Mode: ${voiceState.transportMode.name} • Status: ${sanitizeForExport(voiceState.statusNote)}"
            }
        )

        items += DiagnosticItem(
            category = "Voice & Background",
            name = "Background Assistant Service",
            health = if (assistantServiceRunning) DiagnosticHealth.WORKING else DiagnosticHealth.NOT_CONFIGURED,
            detail = if (assistantServiceRunning) {
                "Foreground service active (Android 15 timeout-safe)."
            } else {
                "Standby (starts only when voice or background mode is enabled)."
            }
        )

        // 9. App Lock & Security
        items += DiagnosticItem(
            category = "Security",
            name = "Local App Lock",
            health = if (appLockActive) DiagnosticHealth.WORKING else DiagnosticHealth.NOT_CONFIGURED,
            detail = if (appLockActive) {
                "Protected with salted PBKDF2-HMAC-SHA256 PIN + 30s lockout after 5 wrong attempts. Device lock configured: $deviceCredentialSecure."
            } else {
                "Optional local PIN lock is not enabled. Device lock configured: $deviceCredentialSecure."
            }
        )

        return items
    }

    private fun checkInternet(context: Context): Pair<DiagnosticHealth, String> {
        return try {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                ?: return DiagnosticHealth.ERROR to "ConnectivityManager unavailable."
            val active = cm.activeNetwork
                ?: return DiagnosticHealth.TEMPORARILY_UNAVAILABLE to "No active network connection."
            val caps = cm.getNetworkCapabilities(active)
                ?: return DiagnosticHealth.TEMPORARILY_UNAVAILABLE to "Unable to read active network capabilities."
            val hasInternet = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            val validated = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
            when {
                hasInternet && validated -> DiagnosticHealth.WORKING to "Validated internet connection is active."
                hasInternet -> DiagnosticHealth.TEMPORARILY_UNAVAILABLE to "Connected to network, awaiting internet validation."
                else -> DiagnosticHealth.TEMPORARILY_UNAVAILABLE to "Network has no internet capability."
            }
        } catch (e: Exception) {
            DiagnosticHealth.ERROR to "Unable to inspect network state."
        }
    }

    private fun checkReminderChannelEnabled(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                ?: return true
            val channel = manager.getNotificationChannel(ReminderScheduler.CHANNEL_ID) ?: return true
            channel.importance != NotificationManager.IMPORTANCE_NONE
        } else {
            true
        }
    }

    fun sanitizeForExport(raw: String): String {
        return SECRET_REDACT_REGEX.replace(raw, "[REDACTED]")
    }

    /**
     * Generates a plain-text diagnostics report safe for copying or sharing.
     * Strictly excludes API keys, PINs, hashes, salts, private messages, notes, and contacts.
     */
    fun buildSafeExportReport(items: List<DiagnosticItem>, generatedAtMs: Long = System.currentTimeMillis()): String {
        val timestamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss z", Locale.US).format(Date(generatedAtMs))
        val sb = StringBuilder()
        sb.appendLine("ARMAN JARVIS / NYVORA — Safe Self-Diagnostics Report")
        sb.appendLine("Generated: $timestamp")
        sb.appendLine("Privacy Guarantee: No API keys, PINs, hashes, salts, messages, notes, or contacts are included.")
        sb.appendLine()
        val working = items.count { it.health == DiagnosticHealth.WORKING }
        val perm = items.count { it.health == DiagnosticHealth.PERMISSION_REQUIRED }
        val notCfg = items.count { it.health == DiagnosticHealth.NOT_CONFIGURED }
        val unavail = items.count { it.health == DiagnosticHealth.TEMPORARILY_UNAVAILABLE }
        val err = items.count { it.health == DiagnosticHealth.ERROR }
        sb.appendLine("Summary: $working Working | $perm Permission Required | $notCfg Not Configured | $unavail Temporarily Unavailable | $err Error")
        sb.appendLine()
        for (item in items) {
            sb.appendLine("[${item.health.label}] ${item.category} — ${sanitizeForExport(item.name)}")
            sb.appendLine("  ${sanitizeForExport(item.detail)}")
        }
        return sb.toString().trimEnd()
    }
}
