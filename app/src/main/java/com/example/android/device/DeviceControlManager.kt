package com.example.android.device

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioManager
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.provider.Settings
import com.example.android.accessibility.AccessibilityBridge

data class DeviceTelemetry(
    val batteryPercent: Int,
    val isCharging: Boolean,
    val storageFreeGb: Double,
    val storageTotalGb: Double,
    val mediaVolume: Int,
    val mediaMaxVolume: Int,
    val brightnessPercent: Int,
    val canWriteBrightness: Boolean
)

data class DeviceControlOutcome(
    val success: Boolean,
    val message: String
)

class DeviceControlManager(
    private val context: Context,
    private val canWriteSettingsProvider: () -> Boolean = { Settings.System.canWrite(context) }
) {

    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager

    fun readTelemetry(): DeviceTelemetry {
        val batteryIntent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = batteryIntent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = batteryIntent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        val pct = if (level >= 0 && scale > 0) (level * 100) / scale else -1
        val status = batteryIntent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val charging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL

        val stat = StatFs(Environment.getDataDirectory().path)
        val totalBytes = stat.totalBytes.toDouble()
        val availBytes = stat.availableBytes.toDouble()
        val gbDivisor = 1024.0 * 1024.0 * 1024.0

        val vol = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
        val maxVol = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)

        val brightnessRaw = runCatching {
            Settings.System.getInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS)
        }.getOrDefault(128)
        val brightnessPct = ((brightnessRaw / 255f) * 100).toInt().coerceIn(0, 100)

        return DeviceTelemetry(
            batteryPercent = pct,
            isCharging = charging,
            storageFreeGb = availBytes / gbDivisor,
            storageTotalGb = totalBytes / gbDivisor,
            mediaVolume = vol,
            mediaMaxVolume = maxVol,
            brightnessPercent = brightnessPct,
            canWriteBrightness = canWriteSettingsProvider()
        )
    }

    fun executeAction(action: String, argument: String? = null): DeviceControlOutcome {
        return when (action.lowercase().trim()) {
            "open_settings" -> launchSettings(Settings.ACTION_SETTINGS, "Opened System Settings.")
            "about_phone" -> launchSettings(Settings.ACTION_DEVICE_INFO_SETTINGS, "Opened About Phone settings.")
            "app_settings" -> {
                val intent = Intent(
                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:${context.packageName}")
                ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                runCatching { context.startActivity(intent) }
                    .fold(
                        onSuccess = { DeviceControlOutcome(true, "Opened NYVORA App Settings.") },
                        onFailure = { DeviceControlOutcome(false, "Unable to open App Settings: ${it.message}") }
                    )
            }
            "wifi_settings" -> {
                val panelAction = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    Settings.Panel.ACTION_WIFI
                } else {
                    Settings.ACTION_WIFI_SETTINGS
                }
                launchSettings(panelAction, "Opened Wi-Fi settings panel.")
            }
            "bluetooth_settings" -> launchSettings(Settings.ACTION_BLUETOOTH_SETTINGS, "Opened Bluetooth settings.")
            "display_settings" -> launchSettings(Settings.ACTION_DISPLAY_SETTINGS, "Opened Display settings.")
            "sound_settings" -> launchSettings(Settings.ACTION_SOUND_SETTINGS, "Opened Sound & Volume settings.")
            "location_settings" -> launchSettings(Settings.ACTION_LOCATION_SOURCE_SETTINGS, "Opened Location settings.")
            "developer_settings" -> launchSettings(
                Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS,
                "Opened Developer Options settings."
            )
            "accessibility_settings" -> launchSettings(
                Settings.ACTION_ACCESSIBILITY_SETTINGS,
                "Opened Accessibility settings."
            )
            "overlay_settings" -> launchSettingsWithPackage(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                "Opened Display Over Other Apps permission."
            )
            "write_settings" -> launchSettingsWithPackage(
                Settings.ACTION_MANAGE_WRITE_SETTINGS,
                "Opened Modify System Settings permission."
            )
            "notification_settings" -> launchNotificationSettings()
            "security_settings" -> launchSettings(
                Settings.ACTION_SECURITY_SETTINGS,
                "Opened Security & Privacy settings."
            )
            "battery_settings" -> launchSettings(
                Intent.ACTION_POWER_USAGE_SUMMARY,
                "Opened Battery usage & power settings."
            )
            "apps_settings" -> launchSettings(
                Settings.ACTION_APPLICATION_SETTINGS,
                "Opened Apps settings."
            )
            "language_settings" -> launchSettings(
                Settings.ACTION_LOCALE_SETTINGS,
                "Opened Language & region settings."
            )
            "default_apps_settings" -> launchSettings(
                Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS,
                "Opened Default Apps settings."
            )
            "volume_up" -> adjustAndVerifyVolume(AudioManager.ADJUST_RAISE)
            "volume_down" -> adjustAndVerifyVolume(AudioManager.ADJUST_LOWER)
            "volume_mute" -> adjustAndVerifyVolume(AudioManager.ADJUST_TOGGLE_MUTE)
            "brightness_set" -> setBrightnessVerified(argument?.toIntOrNull() ?: 160)
            "navigate_home" -> {
                val intent = Intent(Intent.ACTION_MAIN).apply {
                    addCategory(Intent.CATEGORY_HOME)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                runCatching { context.startActivity(intent) }
                DeviceControlOutcome(true, "Returned to Home screen.")
            }
            "navigate_back" -> {
                val ok = AccessibilityBridge.navigateBack()
                if (ok) DeviceControlOutcome(true, "Navigated Back.")
                else DeviceControlOutcome(false, "Accessibility service is required to press Back inside other apps.")
            }
            "open_notifications" -> {
                val ok = AccessibilityBridge.openNotifications()
                if (ok) DeviceControlOutcome(true, "Opened notification shade.")
                else DeviceControlOutcome(false, "Accessibility service is required to pull down notifications.")
            }
            "open_recents" -> {
                val ok = AccessibilityBridge.openRecents()
                if (ok) DeviceControlOutcome(true, "Opened Recent Apps.")
                else DeviceControlOutcome(false, "Accessibility service is required to open Recent Apps.")
            }
            "lock_screen" -> {
                val ok = AccessibilityBridge.lockScreen()
                if (ok) DeviceControlOutcome(true, "Locked device screen.")
                else DeviceControlOutcome(false, "Accessibility service (Android 9+) is required to lock the screen.")
            }
            "battery_info" -> {
                val t = readTelemetry()
                val chargeStr = if (t.isCharging) "charging" else "on battery"
                DeviceControlOutcome(true, "Battery is at ${t.batteryPercent}% ($chargeStr).")
            }
            "storage_info" -> {
                val t = readTelemetry()
                DeviceControlOutcome(
                    true,
                    String.format("Storage: %.1f GB free out of %.1f GB total.", t.storageFreeGb, t.storageTotalGb)
                )
            }
            "open_app_info" -> {
                val targetPkg = argument?.trim()?.takeIf { it.isNotEmpty() } ?: context.packageName
                val intent = Intent(
                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:$targetPkg")
                ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                runCatching { context.startActivity(intent) }
                    .fold(
                        onSuccess = {
                            DeviceControlOutcome(
                                true,
                                "Opened App Info for $targetPkg so you can force-stop it safely. NYVORA stays active."
                            )
                        },
                        onFailure = {
                            DeviceControlOutcome(false, "Could not open App Info for $targetPkg: ${it.message}")
                        }
                    )
            }
            "close_app_guidance" -> {
                val label = argument?.trim()?.takeIf { it.isNotEmpty() } ?: "that app"
                DeviceControlOutcome(
                    true,
                    "NYVORA stayed open and did not close itself. Android blocks ordinary apps from silently force-stopping $label — say \"open recents\" to swipe it away, or open its App Info screen to Force Stop."
                )
            }
            else -> DeviceControlOutcome(false, "Unsupported device control action: $action")
        }
    }

    private fun launchSettingsWithPackage(action: String, successMsg: String): DeviceControlOutcome {
        return try {
            val intent = Intent(action, Uri.parse("package:${context.packageName}"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
            DeviceControlOutcome(true, successMsg)
        } catch (_: Exception) {
            launchSettings(action, successMsg)
        }
    }

    private fun launchNotificationSettings(): DeviceControlOutcome {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            try {
                val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                    putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(intent)
                DeviceControlOutcome(true, "Opened App Notification settings.")
            } catch (_: Exception) {
                launchSettings(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS, "Opened Notification settings.")
            }
        } else {
            launchSettings(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS, "Opened Notification settings.")
        }
    }

    private fun launchSettings(action: String, successMsg: String): DeviceControlOutcome {
        return try {
            val intent = Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
            DeviceControlOutcome(true, successMsg)
        } catch (e: Exception) {
            DeviceControlOutcome(false, "Could not launch settings panel: ${e.localizedMessage}")
        }
    }

    private fun adjustAndVerifyVolume(direction: Int): DeviceControlOutcome {
        val before = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
        val max = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        audioManager.adjustStreamVolume(AudioManager.STREAM_MUSIC, direction, AudioManager.FLAG_SHOW_UI)
        val after = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
        return DeviceControlOutcome(
            success = true,
            message = "Media volume verified at $after / $max (was $before)."
        )
    }

    private fun setBrightnessVerified(targetValue: Int): DeviceControlOutcome {
        val clamped = targetValue.coerceIn(10, 255)
        if (!canWriteSettingsProvider()) {
            launchSettings(Settings.ACTION_MANAGE_WRITE_SETTINGS, "Opened Modify System Settings permission.")
            return DeviceControlOutcome(
                false,
                "Modify System Settings permission is required to change brightness directly; opened settings authorization screen."
            )
        }
        return try {
            Settings.System.putInt(
                context.contentResolver,
                Settings.System.SCREEN_BRIGHTNESS_MODE,
                Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL
            )
            Settings.System.putInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS, clamped)
            val verified = Settings.System.getInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS)
            val pct = ((verified / 255f) * 100).toInt()
            DeviceControlOutcome(true, "Screen brightness set and verified at $pct%.")
        } catch (e: Exception) {
            DeviceControlOutcome(false, "Failed to update brightness: ${e.localizedMessage}")
        }
    }
}
