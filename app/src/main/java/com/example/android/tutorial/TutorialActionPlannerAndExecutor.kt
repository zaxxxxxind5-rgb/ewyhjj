package com.example.android.tutorial

import android.content.Context
import android.os.Build
import android.provider.Settings
import com.example.android.accessibility.AccessibilityBridge
import com.example.android.device.DeviceControlManager
import com.example.android.privilege.DevicePrivilegeManager
import com.example.android.privilege.RootAuthorizationStatus
import com.example.android.privilege.WirelessAdbManager
import com.example.android.privilege.WirelessAdbStatus
import kotlinx.coroutines.delay

data class TutorialStepExecutionOutcome(
    val updatedStep: TutorialStepPlan,
    val logEntry: TutorialExecutionLogEntry
)

/**
 * Translates understood video tutorial steps into structured, device-compatible, safety-checked
 * Android configuration steps, executes approved actions cleanly via real Android APIs,
 * and verifies device state after execution.
 */
class TutorialActionPlannerAndExecutor(
    private val context: Context,
    private val deviceControl: DeviceControlManager,
    private val privilegeManager: DevicePrivilegeManager,
    private val wirelessAdbManager: WirelessAdbManager
) {
    companion object {
        private val SUPPORTED_SETTINGS_KEYS = setOf(
            "open_settings", "about_phone", "developer_settings", "accessibility_settings",
            "overlay_settings", "write_settings", "notification_settings", "security_settings",
            "battery_settings", "wifi_settings", "bluetooth_settings", "display_settings",
            "sound_settings", "location_settings", "apps_settings", "language_settings",
            "default_apps_settings", "app_settings", "brightness_set", "volume_up",
            "volume_down", "volume_mute", "battery_info", "storage_info"
        )

        private val EXTRA_UNSAFE_SHELL_TOKENS = listOf(
            "su ", "su\t", "oem unlock", "flashing unlock", "magisk", "recovery",
            "setprop", "pm uninstall", "pm disable", "pm clear", "am force-stop",
            "iptables", "wm density", "wm size", "curl ", "wget ", "chmod ",
            "chown ", "busybox", "twrp", "erase ", "bootloader"
        )

        fun inspectTutorialCommandSafety(command: String): Pair<TutorialCommandSafetyVerdict, String> {
            val trimmed = command.trim()
            if (trimmed.isEmpty()) {
                return TutorialCommandSafetyVerdict.NO_COMMAND to ""
            }
            val lower = trimmed.lowercase()

            val strippedAdbPrefix = lower
                .removePrefix("adb shell ")
                .removePrefix("adb ")
                .trim()

            if (strippedAdbPrefix in WirelessAdbManager.ALLOWLISTED_WIRELESS_SHELL_COMMANDS) {
                return TutorialCommandSafetyVerdict.SAFE_ALLOWLISTED_READONLY to
                    "Command matches NYVORA's read-only Wireless ADB verification allowlist."
            }

            if (!DevicePrivilegeManager.isCommandSafeNonDestructive(trimmed) ||
                !DevicePrivilegeManager.isCommandSafeNonDestructive(strippedAdbPrefix) ||
                EXTRA_UNSAFE_SHELL_TOKENS.any { it in lower } ||
                lower.startsWith("adb ")
            ) {
                return TutorialCommandSafetyVerdict.BLOCKED_DANGEROUS_OR_RESTRICTED to
                    "Blocked automatically: tutorial shell/ADB/root commands cannot be executed automatically without strict allowlisting and safety verification."
            }

            return TutorialCommandSafetyVerdict.BLOCKED_DANGEROUS_OR_RESTRICTED to
                "Blocked automatically: arbitrary shell commands from tutorials are disallowed for device safety."
        }

        fun detectSettingActionKey(step: TutorialExtractedStep): String {
            val explicit = step.suggestedActionKey.trim().lowercase()
            if (explicit in SUPPORTED_SETTINGS_KEYS) return explicit

            val combined = "${step.title} ${step.instructionDetail} ${step.uiMenuPath} ${step.targetControlText}".lowercase()
            return when {
                "developer option" in combined || "usb debugging" in combined || "wireless debugging" in combined ->
                    if ("about phone" in combined || "build number" in combined || "os version" in combined || "miui version" in combined) {
                        "about_phone"
                    } else {
                        "developer_settings"
                    }
                "about phone" in combined || "build number" in combined || "os version" in combined || "miui version" in combined ->
                    "about_phone"
                "accessibility" in combined -> "accessibility_settings"
                "display over other" in combined || "draw over" in combined || "overlay" in combined || "floating bubble" in combined ->
                    "overlay_settings"
                "modify system setting" in combined || "write settings" in combined -> "write_settings"
                "notification" in combined -> "notification_settings"
                "wifi" in combined || "wi-fi" in combined -> "wifi_settings"
                "bluetooth" in combined -> "bluetooth_settings"
                "battery" in combined || "power saving" in combined -> "battery_settings"
                "brightness" in combined || "dark mode" in combined || "refresh rate" in combined || "display" in combined ->
                    "display_settings"
                "volume" in combined || "ringtone" in combined || "sound" in combined -> "sound_settings"
                "location" in combined || "gps" in combined -> "location_settings"
                "security" in combined || "privacy" in combined || "unknown apps" in combined || "restricted settings" in combined ->
                    "security_settings"
                "default app" in combined -> "default_apps_settings"
                "language" in combined || "locale" in combined -> "language_settings"
                "app info" in combined || "manage apps" in combined || "apps" in combined -> "apps_settings"
                "open settings" in combined || "system settings" in combined -> "open_settings"
                else -> ""
            }
        }
    }

    fun evaluateDeviceCompatibility(): DeviceCompatibilityReport {
        val manufacturer = Build.MANUFACTURER.orEmpty().ifBlank { "Android" }
        val model = Build.MODEL.orEmpty().ifBlank { "Device" }
        val release = Build.VERSION.RELEASE.orEmpty().ifBlank { "${Build.VERSION.SDK_INT}" }
        val sdk = Build.VERSION.SDK_INT

        val isXiaomi = manufacturer.contains("xiaomi", ignoreCase = true) ||
            manufacturer.contains("redmi", ignoreCase = true) ||
            manufacturer.contains("poco", ignoreCase = true)

        val osFlavor = if (isXiaomi) {
            if (sdk >= 34) "Xiaomi HyperOS (Android $release)" else "Xiaomi MIUI (Android $release)"
        } else {
            "Android $release (API $sdk)"
        }

        val devEnabled = runCatching {
            Settings.Global.getInt(context.contentResolver, Settings.Global.DEVELOPMENT_SETTINGS_ENABLED, 0) == 1
        }.getOrDefault(false)

        val privCaps = privilegeManager.refreshCapabilities()
        val wirelessConnected = wirelessAdbManager.state.value.status == WirelessAdbStatus.CONNECTED
        val canWrite = runCatching { Settings.System.canWrite(context) }.getOrDefault(false)
        val canOverlay = runCatching { Settings.canDrawOverlays(context) }.getOrDefault(false)
        val a11yConnected = AccessibilityBridge.isConnected.value

        val caveats = mutableListOf<String>()
        if (isXiaomi) {
            caveats += "Xiaomi HyperOS/MIUI naming differs from stock Pixel: 'Build number' is labeled 'OS version' or 'MIUI version' in About phone, and Developer options appears under Settings -> Additional settings -> Developer options."
            caveats += "Xiaomi HyperOS enforces a security cooldown/PIN prompt when toggling Developer Options or 'USB debugging (Security settings)' — these require direct on-screen user tap confirmation."
        }
        if (sdk >= 33) {
            caveats += "Android 13–15 restricts Accessibility and Notification Listener permissions for sideloaded apps until allowed via App Info -> Menu -> Allow restricted settings."
        }
        if (!a11yConnected) {
            caveats += "Accessibility Service is currently inactive: NYVORA can open exact Android Settings screens automatically, while in-page toggle taps require manual user confirmation on screen."
        }

        return DeviceCompatibilityReport(
            manufacturer = manufacturer,
            model = model,
            androidVersion = release,
            sdkInt = sdk,
            osUiFlavor = osFlavor,
            isXiaomiHyperOs = isXiaomi,
            accessibilityConnected = a11yConnected,
            canWriteSettings = canWrite,
            canDrawOverlays = canOverlay,
            developerOptionsEnabled = devEnabled,
            usbDebuggingEnabled = privCaps.adbDebuggingEnabled,
            wirelessDebuggingEnabled = privCaps.wirelessAdbEnabled,
            wirelessAdbSessionConnected = wirelessConnected,
            suBinaryPresent = privCaps.suBinaryFound,
            rootGranted = privCaps.rootAuthStatus == RootAuthorizationStatus.GRANTED,
            compatibilityCaveats = caveats
        )
    }

    fun buildExecutionPlan(
        analysis: TutorialAnalysisResult,
        compatibility: DeviceCompatibilityReport
    ): List<TutorialStepPlan> {
        val planned = mutableListOf<TutorialStepPlan>()

        analysis.extractedSteps.sortedBy { it.stepOrder }.forEach { step ->
            val (safetyVerdict, safetyReason) = inspectTutorialCommandSafety(step.mentionedShellCommand)
            val resolvedKey = detectSettingActionKey(step)

            when {
                safetyVerdict == TutorialCommandSafetyVerdict.BLOCKED_DANGEROUS_OR_RESTRICTED -> {
                    planned += TutorialStepPlan(
                        stepOrder = step.stepOrder,
                        instructionTitle = step.title,
                        timestampHint = step.timestampHint,
                        sourceDetail = step.instructionDetail,
                        uiMenuPath = step.uiMenuPath,
                        targetControlText = step.targetControlText,
                        actionType = TutorialActionType.BLOCKED_UNSAFE_COMMAND,
                        proposedCommand = step.mentionedShellCommand,
                        safetyVerdict = safetyVerdict,
                        safetyReason = safetyReason,
                        compatibilityStatus = TutorialStepCompatibility.UNSUPPORTED_OR_BLOCKED,
                        compatibilityNote = "Blocked by NYVORA security policy — cannot run raw tutorial shell/root commands.",
                        requiresConfirmation = false,
                        executionStatus = TutorialStepExecutionStatus.BLOCKED,
                        recoveryHint = "Inspect this command carefully yourself on a trusted PC host if intended; never execute untrusted shell commands blindly."
                    )
                }

                safetyVerdict == TutorialCommandSafetyVerdict.SAFE_ALLOWLISTED_READONLY -> {
                    val cleanCmd = step.mentionedShellCommand.trim().lowercase()
                        .removePrefix("adb shell ")
                        .removePrefix("adb ")
                        .trim()
                    if (compatibility.wirelessAdbSessionConnected) {
                        planned += TutorialStepPlan(
                            stepOrder = step.stepOrder,
                            instructionTitle = step.title,
                            timestampHint = step.timestampHint,
                            sourceDetail = step.instructionDetail,
                            actionType = TutorialActionType.SAFE_WIRELESS_ADB_CHECK,
                            actionKey = cleanCmd,
                            proposedCommand = cleanCmd,
                            safetyVerdict = safetyVerdict,
                            safetyReason = safetyReason,
                            compatibilityStatus = TutorialStepCompatibility.SUPPORTED_AUTO,
                            compatibilityNote = "Wireless Debugging ADB session is connected and authorized for read-only verification.",
                            requiresConfirmation = true
                        )
                    } else {
                        planned += TutorialStepPlan(
                            stepOrder = step.stepOrder,
                            instructionTitle = step.title,
                            timestampHint = step.timestampHint,
                            sourceDetail = step.instructionDetail,
                            actionType = TutorialActionType.MANUAL_USER_STEP,
                            proposedCommand = cleanCmd,
                            safetyVerdict = safetyVerdict,
                            safetyReason = "Safe read-only command, but Wireless Debugging ADB is not currently connected.",
                            compatibilityStatus = TutorialStepCompatibility.MANUAL_REQUIRED,
                            compatibilityNote = "Connect Wireless Debugging in Settings -> Advanced Settings -> Wireless ADB, or verify manually on device.",
                            requiresConfirmation = false
                        )
                    }
                }

                step.title.contains("developer options", ignoreCase = true) &&
                    ("build" in step.instructionDetail.lowercase() ||
                        "os version" in step.instructionDetail.lowercase() ||
                        "tap 7" in step.instructionDetail.lowercase() ||
                        "tap seven" in step.instructionDetail.lowercase()) -> {
                    val tapGuidance = if (compatibility.isXiaomiHyperOs) {
                        "On Xiaomi HyperOS/MIUI (${compatibility.model}): tap 'OS version' (or 'MIUI version') 7 times until 'You are now a developer!' appears, and confirm PIN if asked."
                    } else {
                        "On ${compatibility.manufacturer} (${compatibility.osUiFlavor}): tap 'Build number' 7 times until Developer Options unlocks."
                    }
                    // Step A: Open About Phone automatically
                    planned += TutorialStepPlan(
                        stepOrder = step.stepOrder,
                        instructionTitle = if (compatibility.developerOptionsEnabled) {
                            "Developer Options Already Enabled (Verify)"
                        } else {
                            "Open About Phone Settings"
                        },
                        timestampHint = step.timestampHint,
                        sourceDetail = "$tapGuidance\nOriginal tutorial note: ${step.instructionDetail}",
                        uiMenuPath = if (compatibility.isXiaomiHyperOs) "Settings -> About phone -> OS version" else "Settings -> About phone -> Build number",
                        targetControlText = if (compatibility.isXiaomiHyperOs) "OS version" else "Build number",
                        actionType = if (compatibility.developerOptionsEnabled) {
                            TutorialActionType.OPEN_SETTINGS_PANEL
                        } else {
                            TutorialActionType.OPEN_SETTINGS_PANEL
                        },
                        actionKey = if (compatibility.developerOptionsEnabled) "developer_settings" else "about_phone",
                        compatibilityStatus = TutorialStepCompatibility.SUPPORTED_AUTO,
                        compatibilityNote = if (compatibility.developerOptionsEnabled) {
                            "Developer Options is already enabled on this device! Opening Developer Options directly."
                        } else {
                            "NYVORA opens About Phone safely; multi-tap unlocking / PIN confirmation requires your manual tap for OS security."
                        },
                        requiresConfirmation = true,
                        recoveryHint = "If About Phone doesn't scroll directly to OS version / Build number, scroll down manually and tap it 7 times."
                    )
                }

                resolvedKey == "accessibility_settings" ||
                    resolvedKey == "developer_settings" ||
                    resolvedKey == "overlay_settings" ||
                    resolvedKey == "write_settings" ||
                    resolvedKey == "about_phone" ||
                    resolvedKey in SUPPORTED_SETTINGS_KEYS -> {
                    val combinedLower = "${step.title} ${step.instructionDetail}".lowercase()
                    val needsToggleInside = listOf("turn on", "enable", "toggle", "switch on", "select", "tap 7", "enter pin")
                        .any { it in combinedLower }

                    planned += TutorialStepPlan(
                        stepOrder = step.stepOrder,
                        instructionTitle = step.title,
                        timestampHint = step.timestampHint,
                        sourceDetail = step.instructionDetail,
                        uiMenuPath = step.uiMenuPath,
                        targetControlText = step.targetControlText,
                        actionType = TutorialActionType.OPEN_SETTINGS_PANEL,
                        actionKey = resolvedKey,
                        compatibilityStatus = TutorialStepCompatibility.SUPPORTED_AUTO,
                        compatibilityNote = if (needsToggleInside && !compatibility.accessibilityConnected) {
                            "Supported: NYVORA opens this Settings screen directly. Once inside, confirm the toggle manually on screen."
                        } else if (needsToggleInside) {
                            "Supported: NYVORA opens this Settings screen directly; verify final toggle on screen."
                        } else {
                            "Supported natively on ${compatibility.osUiFlavor}."
                        },
                        requiresConfirmation = true,
                        recoveryHint = if (compatibility.isXiaomiHyperOs && resolvedKey == "developer_settings") {
                            "On Xiaomi HyperOS, Developer Options is under Settings -> Additional settings -> Developer options after tapping OS version 7 times."
                        } else {
                            "If the system page asks for confirmation or lock screen PIN, complete that step directly on screen."
                        }
                    )
                }

                step.targetControlText.isNotBlank() && compatibility.accessibilityConnected -> {
                    planned += TutorialStepPlan(
                        stepOrder = step.stepOrder,
                        instructionTitle = step.title,
                        timestampHint = step.timestampHint,
                        sourceDetail = step.instructionDetail,
                        uiMenuPath = step.uiMenuPath,
                        targetControlText = step.targetControlText,
                        actionType = TutorialActionType.ACCESSIBILITY_UI_STEP,
                        actionArgument = step.targetControlText,
                        compatibilityStatus = TutorialStepCompatibility.SUPPORTED_AUTO,
                        compatibilityNote = "Accessibility Service is active — NYVORA can attempt tapping '${step.targetControlText}' on screen.",
                        requiresConfirmation = true,
                        recoveryHint = "If the button text differs on ${compatibility.osUiFlavor}, locate the matching menu item manually."
                    )
                }

                else -> {
                    val adaptedDetail = adaptStepGuidanceForDevice(step, compatibility)
                    planned += TutorialStepPlan(
                        stepOrder = step.stepOrder,
                        instructionTitle = step.title,
                        timestampHint = step.timestampHint,
                        sourceDetail = adaptedDetail,
                        uiMenuPath = step.uiMenuPath,
                        targetControlText = step.targetControlText,
                        actionType = TutorialActionType.MANUAL_USER_STEP,
                        compatibilityStatus = TutorialStepCompatibility.MANUAL_REQUIRED,
                        compatibilityNote = "Requires manual action on device (OS-protected control or app-specific UI without an Android Settings intent).",
                        requiresConfirmation = false,
                        recoveryHint = "Follow the adapted steps above and tap 'Mark Done' when completed."
                    )
                }
            }
        }

        // Append final read-only verification step when Developer Options / USB / Wireless Debugging is the goal
        val goalLower = "${analysis.goalSummary} ${analysis.tutorialTitle}".lowercase()
        if ("developer option" in goalLower || "usb debugging" in goalLower || "wireless debugging" in goalLower) {
            planned += TutorialStepPlan(
                stepOrder = (planned.maxOfOrNull { it.stepOrder } ?: 0) + 1,
                instructionTitle = "Verify Developer Options & Debugging Status",
                sourceDetail = "Re-check Android global settings (`development_settings_enabled`, `adb_enabled`, `adb_wifi_enabled`) to verify final state honestly.",
                actionType = TutorialActionType.CHECK_DEVICE_STATE,
                actionKey = "verify_developer_options",
                compatibilityStatus = TutorialStepCompatibility.SUPPORTED_AUTO,
                compatibilityNote = "Read-only verification against live Android Settings.",
                requiresConfirmation = false
            )
        }

        return planned
    }

    private fun adaptStepGuidanceForDevice(
        step: TutorialExtractedStep,
        compatibility: DeviceCompatibilityReport
    ): String {
        val base = step.instructionDetail
        if (!compatibility.isXiaomiHyperOs) return base
        val lower = base.lowercase()
        val extraHint = when {
            "build number" in lower -> "\n[Xiaomi HyperOS Note] Look for 'OS version' or 'MIUI version' instead of 'Build number'."
            "additional settings" !in lower && "developer options" in lower ->
                "\n[Xiaomi HyperOS Note] Open Settings -> Additional settings -> Developer options."
            "restricted settings" in lower || "accessibility" in lower ->
                "\n[Android 15 / HyperOS Note] If the toggle is greyed out, open Settings -> Apps -> Manage apps -> NYVORA -> top-right menu -> Allow restricted settings."
            else -> ""
        }
        return base + extraHint
    }

    suspend fun executeStep(step: TutorialStepPlan): TutorialStepExecutionOutcome {
        if (step.actionType == TutorialActionType.BLOCKED_UNSAFE_COMMAND) {
            val blocked = step.copy(
                executionStatus = TutorialStepExecutionStatus.BLOCKED,
                verificationResult = step.safetyReason.ifBlank { "Blocked by security policy." }
            )
            return TutorialStepExecutionOutcome(
                updatedStep = blocked,
                logEntry = TutorialExecutionLogEntry(
                    category = "SAFETY BLOCKED",
                    message = "Step ${step.stepOrder} (${step.instructionTitle}) blocked: ${blocked.verificationResult}",
                    isError = true
                )
            )
        }

        if (step.actionType == TutorialActionType.MANUAL_USER_STEP) {
            val manual = step.copy(
                executionStatus = TutorialStepExecutionStatus.PENDING,
                verificationResult = "Waiting for user to perform manual step on screen."
            )
            return TutorialStepExecutionOutcome(
                updatedStep = manual,
                logEntry = TutorialExecutionLogEntry(
                    category = "MANUAL STEP",
                    message = "Step ${step.stepOrder} (${step.instructionTitle}): requires manual completion on device."
                )
            )
        }

        return when (step.actionType) {
            TutorialActionType.OPEN_SETTINGS_PANEL -> {
                val outcome = deviceControl.executeAction(step.actionKey, step.actionArgument)
                delay(350L)
                val postVerify = verifyAfterSettingsAction(step.actionKey)
                val status = if (outcome.success) TutorialStepExecutionStatus.VERIFIED else TutorialStepExecutionStatus.FAILED
                val updated = step.copy(
                    executionStatus = status,
                    verificationResult = if (outcome.success) "${outcome.message} | $postVerify" else outcome.message
                )
                TutorialStepExecutionOutcome(
                    updatedStep = updated,
                    logEntry = TutorialExecutionLogEntry(
                        category = if (outcome.success) "VERIFIED" else "FAILED",
                        message = "Step ${step.stepOrder}: ${updated.verificationResult}",
                        isError = !outcome.success
                    )
                )
            }

            TutorialActionType.CHECK_DEVICE_STATE -> {
                val caps = evaluateDeviceCompatibility()
                val verifyDetail = buildString {
                    append("Developer Options=${if (caps.developerOptionsEnabled) "Enabled" else "Off"}")
                    append(", USB Debugging=${if (caps.usbDebuggingEnabled) "On" else "Off"}")
                    append(", Wireless Debugging=${if (caps.wirelessDebuggingEnabled) "On" else "Off"}")
                    append(", Accessibility=${if (caps.accessibilityConnected) "Connected" else "Inactive"}")
                    append(", Overlay=${if (caps.canDrawOverlays) "Granted" else "Off"}")
                    append(", WriteSettings=${if (caps.canWriteSettings) "Granted" else "Off"}")
                }
                val devCheckGoal = step.actionKey == "verify_developer_options"
                val status = if (devCheckGoal && !caps.developerOptionsEnabled) {
                    TutorialStepExecutionStatus.EXECUTED
                } else {
                    TutorialStepExecutionStatus.VERIFIED
                }
                val finalMsg = if (devCheckGoal && !caps.developerOptionsEnabled) {
                    "$verifyDetail. Note: Developer Options still appears Off — tap 'OS version'/'Build number' 7 times in About Phone if not completed yet."
                } else {
                    verifyDetail
                }
                val updated = step.copy(
                    executionStatus = status,
                    verificationResult = finalMsg
                )
                TutorialStepExecutionOutcome(
                    updatedStep = updated,
                    logEntry = TutorialExecutionLogEntry(
                        category = "VERIFICATION",
                        message = "Step ${step.stepOrder}: $finalMsg"
                    )
                )
            }

            TutorialActionType.ACCESSIBILITY_UI_STEP -> {
                if (!AccessibilityBridge.isConnected.value) {
                    val updated = step.copy(
                        executionStatus = TutorialStepExecutionStatus.FAILED,
                        verificationResult = "Accessibility service disconnected before UI tap could run."
                    )
                    return TutorialStepExecutionOutcome(
                        updatedStep = updated,
                        logEntry = TutorialExecutionLogEntry(
                            category = "ACCESSIBILITY",
                            message = "Step ${step.stepOrder} failed: ${updated.verificationResult}",
                            isError = true
                        )
                    )
                }
                val target = step.actionArgument ?: step.targetControlText
                val clicked = AccessibilityBridge.tapNode(
                    nodeId = null,
                    textMatch = target,
                    contentDescMatch = target,
                    index = 0
                )
                delay(450L)
                val status = if (clicked) TutorialStepExecutionStatus.VERIFIED else TutorialStepExecutionStatus.FAILED
                val msg = if (clicked) {
                    "Accessibility tapped '$target' on active screen."
                } else {
                    "Could not find UI element '$target' on current screen. Complete this tap manually or open the target menu first."
                }
                val updated = step.copy(executionStatus = status, verificationResult = msg)
                TutorialStepExecutionOutcome(
                    updatedStep = updated,
                    logEntry = TutorialExecutionLogEntry(
                        category = if (clicked) "VERIFIED" else "FAILED",
                        message = "Step ${step.stepOrder}: $msg",
                        isError = !clicked
                    )
                )
            }

            TutorialActionType.SAFE_WIRELESS_ADB_CHECK -> {
                val res = wirelessAdbManager.runAllowlistedDiagnostic(step.actionKey)
                val status = if (res.succeeded) TutorialStepExecutionStatus.VERIFIED else TutorialStepExecutionStatus.FAILED
                val msg = if (res.succeeded) {
                    "Wireless ADB verified `${step.actionKey}` -> ${res.output}"
                } else {
                    res.error ?: "Wireless ADB check failed."
                }
                val updated = step.copy(executionStatus = status, verificationResult = msg)
                TutorialStepExecutionOutcome(
                    updatedStep = updated,
                    logEntry = TutorialExecutionLogEntry(
                        category = if (res.succeeded) "WIRELESS ADB" else "FAILED",
                        message = "Step ${step.stepOrder}: $msg",
                        isError = !res.succeeded
                    )
                )
            }

            else -> {
                val updated = step.copy(executionStatus = TutorialStepExecutionStatus.FAILED, verificationResult = "Unsupported step type")
                TutorialStepExecutionOutcome(updated, TutorialExecutionLogEntry("FAILED", "Unsupported action", isError = true))
            }
        }
    }

    private fun verifyAfterSettingsAction(actionKey: String): String {
        val caps = evaluateDeviceCompatibility()
        return when (actionKey) {
            "developer_settings", "about_phone" ->
                "Verified OS flag: Developer Options = ${if (caps.developerOptionsEnabled) "Enabled" else "Currently Off (needs 7-tap in About phone)"}"
            "accessibility_settings" ->
                "Verified Accessibility Service = ${if (caps.accessibilityConnected) "Connected" else "Awaiting user toggle"}"
            "overlay_settings" ->
                "Verified Display Over Other Apps = ${if (caps.canDrawOverlays) "Granted" else "Awaiting user toggle"}"
            "write_settings" ->
                "Verified Modify System Settings = ${if (caps.canWriteSettings) "Granted" else "Awaiting user toggle"}"
            else -> "Verified panel launch on ${caps.osUiFlavor}"
        }
    }
}
