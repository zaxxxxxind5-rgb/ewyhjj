package com.example.android.privilege

import android.content.Context
import android.content.Intent
import android.provider.Settings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.TimeUnit

enum class PrivilegeMode(val label: String) {
    NORMAL("Normal Mode"),
    ADB("ADB Mode (Optional)"),
    ROOT("Root Mode (Optional)")
}

enum class AccessTier(val title: String, val summary: String) {
    NORMAL_ANDROID(
        "A. Normal Android Permissions",
        "Standard Microphone, Accessibility, Overlay, MediaProjection, Camera/Photos & Notifications. Root and ADB are NOT required for any everyday assistant feature."
    ),
    WIRELESS_ADB(
        "B. Wireless Debugging ADB (Optional)",
        "Native Android Developer Wireless Debugging pairing & diagnostics. Wireless Debugging ADB does NOT grant Root access."
    ),
    OPTIONAL_ROOT(
        "C. Optional Root Access (`su`)",
        "Strict user-confirmed, non-destructive root diagnostics via Magisk/KernelSU when device is rooted. Completely optional and unavailable devices continue normally."
    )
}

enum class RootAuthorizationStatus(val label: String) {
    UNAVAILABLE("Unavailable (Not Rooted)"),
    NOT_REQUESTED("Available (Not Yet Requested)"),
    GRANTED("Granted"),
    DENIED("Denied")
}

enum class PrivilegedActionId {
    ADB_INSPECT_DEBUG_STATE,
    ADB_READ_BATTERY_INFO,
    ROOT_VERIFY_SU_UID,
    ROOT_READ_THERMAL_AND_MEM,
    ROOT_READ_POWER_STATE
}

data class PrivilegedCommandSpec(
    val id: PrivilegedActionId,
    val requiredMode: PrivilegeMode,
    val title: String,
    val explanation: String,
    val exactCommand: String,
    val riskLevel: String
)

data class PrivilegeCapabilities(
    val selectedMode: PrivilegeMode = PrivilegeMode.NORMAL,
    val adbDebuggingEnabled: Boolean = false,
    val wirelessAdbEnabled: Boolean = false,
    val suBinaryFound: Boolean = false,
    val suBinaryPath: String? = null,
    val rootAccessVerified: Boolean = false,
    val rootAuthStatus: RootAuthorizationStatus = RootAuthorizationStatus.UNAVAILABLE,
    val statusSummary: String = "Standard Android permissions active (Normal Mode)."
)

data class PrivilegeLogEntry(
    val id: Long = System.nanoTime(),
    val timestamp: Long = System.currentTimeMillis(),
    val mode: PrivilegeMode,
    val actionTitle: String,
    val commandPreview: String,
    val succeeded: Boolean,
    val outputSummary: String
)

data class PrivilegeExecutionResult(
    val succeeded: Boolean,
    val output: String,
    val error: String? = null
)

/**
 * Safe, opt-in advanced device privilege manager strictly separating:
 * A. Normal Android Permissions (default — always works independently)
 * B. Native Wireless Debugging ADB (does NOT grant Root)
 * C. Optional Root Access (`su` — strictly user-confirmed, allowlisted, and non-destructive)
 *
 * Security boundaries:
 * - Never grants raw shell access to AI prompts or model outputs.
 * - Never executes root (`su`) commands silently; always requires explicit user confirmation.
 * - Blocks destructive partition, boot, filesystem, or security-bypass commands unconditionally.
 */
class DevicePrivilegeManager(
    private val context: Context,
    private val suPathProbe: () -> String? = { defaultSuProbe() },
    private val shellExecutor: suspend (Array<String>, Long) -> PrivilegeExecutionResult = { cmd, timeoutMs ->
        executeProcessWithTimeout(cmd, timeoutMs)
    }
) {
    companion object {
        private val SU_CANDIDATE_PATHS = listOf(
            "/system/bin/su",
            "/system/xbin/su",
            "/sbin/su",
            "/vendor/bin/su",
            "/su/bin/su",
            "/data/local/su",
            "/data/local/bin/su"
        )

        private val DESTRUCTIVE_COMMAND_PATTERNS = listOf(
            "rm ", "rm\t", "rm -",
            "mkfs", "dd ", "fastboot", "flash",
            "reboot", "poweroff", "shutdown",
            "/dev/block", "setenforce", "magisk --",
            "chmod 777", "mount -o rw", "wipe", "format"
        )

        fun isCommandSafeNonDestructive(command: String): Boolean {
            val lower = command.trim().lowercase()
            if (lower.isEmpty()) return false
            if (lower.contains(";") || lower.contains("&&") || lower.contains("||") || lower.contains("|") || lower.contains("`")) {
                // Allow only exact allowlisted multi-token strings
                if (ALLOWLISTED_COMMANDS.none { it.exactCommand == command }) return false
            }
            return DESTRUCTIVE_COMMAND_PATTERNS.none { lower.contains(it) }
        }

        fun defaultSuProbe(): String? {
            return SU_CANDIDATE_PATHS.firstOrNull { path ->
                runCatching { File(path).exists() }.getOrDefault(false)
            }
        }

        suspend fun executeProcessWithTimeout(
            command: Array<String>,
            timeoutMs: Long = 4000L
        ): PrivilegeExecutionResult = withContext(Dispatchers.IO) {
            var process: Process? = null
            try {
                process = ProcessBuilder(*command)
                    .redirectErrorStream(true)
                    .start()
                val finished = process.waitFor(timeoutMs, TimeUnit.MILLISECONDS)
                if (!finished) {
                    process.destroyForcibly()
                    return@withContext PrivilegeExecutionResult(
                        succeeded = false,
                        output = "",
                        error = "Command timed out after ${timeoutMs}ms."
                    )
                }
                val text = process.inputStream.bufferedReader().use { it.readText() }.trim().take(1200)
                val code = process.exitValue()
                if (code == 0) {
                    PrivilegeExecutionResult(succeeded = true, output = text.ifBlank { "Command completed (exit 0)." })
                } else {
                    PrivilegeExecutionResult(
                        succeeded = false,
                        output = text,
                        error = "Command exited with status $code${if (text.isNotBlank()) ": $text" else ""}"
                    )
                }
            } catch (t: Throwable) {
                PrivilegeExecutionResult(
                    succeeded = false,
                    output = "",
                    error = t.localizedMessage ?: "Privileged command execution unavailable on this system."
                )
            } finally {
                runCatching { process?.destroy() }
            }
        }

        val ALLOWLISTED_COMMANDS: List<PrivilegedCommandSpec> = listOf(
            PrivilegedCommandSpec(
                id = PrivilegedActionId.ADB_INSPECT_DEBUG_STATE,
                requiredMode = PrivilegeMode.ADB,
                title = "Inspect ADB & Debugging State",
                explanation = "Reads Android OS USB/Wireless debugging flags and explains exact ADB setup status without modifying any system files. Does not grant Root.",
                exactCommand = "settings get global adb_enabled && settings get global adb_wifi_enabled",
                riskLevel = "Read-Only"
            ),
            PrivilegedCommandSpec(
                id = PrivilegedActionId.ADB_READ_BATTERY_INFO,
                requiredMode = PrivilegeMode.ADB,
                title = "Prepare ADB Battery & Thermal Diagnostic",
                explanation = "Checks native Wireless Debugging availability and prepares or runs `dumpsys battery` if Wireless ADB is verified & connected.",
                exactCommand = "dumpsys battery",
                riskLevel = "Read-Only"
            ),
            PrivilegedCommandSpec(
                id = PrivilegedActionId.ROOT_VERIFY_SU_UID,
                requiredMode = PrivilegeMode.ROOT,
                title = "Verify Root (`su`) Authorization",
                explanation = "Runs `id` via `su` to test whether your root manager (Magisk/KernelSU) grants root permission to NYVORA. Will prompt in your root manager if enabled.",
                exactCommand = "id",
                riskLevel = "Privileged Check (Read-Only)"
            ),
            PrivilegedCommandSpec(
                id = PrivilegedActionId.ROOT_READ_THERMAL_AND_MEM,
                requiredMode = PrivilegeMode.ROOT,
                title = "Read Kernel Memory & CPU Info (Root)",
                explanation = "Reads `/proc/meminfo` (top 5 lines) using allowlisted `su` command after your confirmation.",
                exactCommand = "head -n 5 /proc/meminfo",
                riskLevel = "Privileged Read-Only"
            ),
            PrivilegedCommandSpec(
                id = PrivilegedActionId.ROOT_READ_POWER_STATE,
                requiredMode = PrivilegeMode.ROOT,
                title = "Inspect System Battery Diagnostics (Root)",
                explanation = "Queries Android `dumpsys battery` via allowlisted `su` command to report detailed kernel battery health telemetry.",
                exactCommand = "dumpsys battery",
                riskLevel = "Privileged Read-Only"
            )
        )
    }

    private val _capabilities = MutableStateFlow(PrivilegeCapabilities())
    val capabilities: StateFlow<PrivilegeCapabilities> = _capabilities.asStateFlow()

    private val _logs = MutableStateFlow<List<PrivilegeLogEntry>>(emptyList())
    val logs: StateFlow<List<PrivilegeLogEntry>> = _logs.asStateFlow()

    fun setSelectedMode(mode: PrivilegeMode) {
        refreshCapabilities(selectedMode = mode)
    }

    fun refreshCapabilities(selectedMode: PrivilegeMode = _capabilities.value.selectedMode): PrivilegeCapabilities {
        val adbEnabled = runCatching {
            Settings.Global.getInt(context.contentResolver, Settings.Global.ADB_ENABLED, 0) == 1
        }.getOrDefault(false)

        val wifiAdbEnabled = runCatching {
            Settings.Global.getInt(context.contentResolver, "adb_wifi_enabled", 0) == 1
        }.getOrDefault(false)

        val suPath = suPathProbe()
        val suPresent = suPath != null

        val nextRootStatus = when {
            !suPresent -> RootAuthorizationStatus.UNAVAILABLE
            _capabilities.value.rootAccessVerified -> RootAuthorizationStatus.GRANTED
            _capabilities.value.rootAuthStatus == RootAuthorizationStatus.DENIED -> RootAuthorizationStatus.DENIED
            else -> RootAuthorizationStatus.NOT_REQUESTED
        }

        val summary = when (selectedMode) {
            PrivilegeMode.NORMAL -> "Normal Mode active — using standard Android permissions safely (Root/ADB not required)."
            PrivilegeMode.ADB -> when {
                adbEnabled || wifiAdbEnabled ->
                    "ADB Debugging detected in Developer Options (USB=${if (adbEnabled) "On" else "Off"}, Wireless=${if (wifiAdbEnabled) "On" else "Off"}). Pair & verify below via native Wireless Debugging. ADB does NOT grant Root."
                else ->
                    "Wireless/USB Debugging is currently off in Developer Options. Normal features remain 100% functional."
            }
            PrivilegeMode.ROOT -> when (nextRootStatus) {
                RootAuthorizationStatus.GRANTED -> "Optional Root granted (`su` at ${suPath ?: "system"})."
                RootAuthorizationStatus.DENIED -> "Root authorization was denied by root manager. App continues safely in Normal Mode."
                RootAuthorizationStatus.NOT_REQUESTED -> "`su` binary detected at $suPath — tap an explicit Root check below to request authorization."
                RootAuthorizationStatus.UNAVAILABLE -> "Device is not rooted (no `su` binary found). Ordinary assistant features continue safely in Normal Mode."
            }
        }

        val updated = _capabilities.value.copy(
            selectedMode = selectedMode,
            adbDebuggingEnabled = adbEnabled,
            wirelessAdbEnabled = wifiAdbEnabled,
            suBinaryFound = suPresent,
            suBinaryPath = suPath,
            rootAuthStatus = nextRootStatus,
            statusSummary = summary
        )
        _capabilities.value = updated
        return updated
    }

    fun openDeveloperSettings(): Boolean {
        return runCatching {
            context.startActivity(
                Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
            true
        }.getOrElse {
            runCatching {
                context.startActivity(
                    Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
                true
            }.getOrDefault(false)
        }
    }

    /**
     * Executes ONLY an allowlisted, non-destructive command AFTER explicit user confirmation.
     * Rejects unconfirmed invocations immediately.
     */
    suspend fun executeAllowlistedCommand(
        actionId: PrivilegedActionId,
        userConfirmed: Boolean
    ): PrivilegeExecutionResult {
        val spec = ALLOWLISTED_COMMANDS.firstOrNull { it.id == actionId }
            ?: return PrivilegeExecutionResult(false, "", "Unknown privileged action.")

        if (!userConfirmed) {
            val msg = "Blocked: Explicit user confirmation is required before executing \"${spec.title}\"."
            appendLog(spec, succeeded = false, outputSummary = msg)
            return PrivilegeExecutionResult(false, "", msg)
        }

        if (!isCommandSafeNonDestructive(spec.exactCommand)) {
            val msg = "Blocked: Safety policy forbids destructive, boot, partition, or security-bypass commands."
            appendLog(spec, succeeded = false, outputSummary = msg)
            return PrivilegeExecutionResult(false, "", msg)
        }

        return when (spec.requiredMode) {
            PrivilegeMode.NORMAL -> PrivilegeExecutionResult(true, "Normal mode active.")
            PrivilegeMode.ADB -> executeAdbAllowlisted(spec)
            PrivilegeMode.ROOT -> executeRootAllowlisted(spec)
        }
    }

    fun validateCustomCommandBlockedIfUnsafe(command: String): PrivilegeExecutionResult {
        if (!isCommandSafeNonDestructive(command)) {
            return PrivilegeExecutionResult(
                succeeded = false,
                output = "",
                error = "Blocked: Destructive, partition, boot, or security-modification commands are strictly forbidden."
            )
        }
        return PrivilegeExecutionResult(
            succeeded = false,
            output = "",
            error = "Blocked: Only allowlisted user-confirmed diagnostic commands are permitted."
        )
    }

    private fun executeAdbAllowlisted(spec: PrivilegedCommandSpec): PrivilegeExecutionResult {
        val caps = refreshCapabilities()
        return when (spec.id) {
            PrivilegedActionId.ADB_INSPECT_DEBUG_STATE -> {
                val out = buildString {
                    appendLine("USB Debugging (adb_enabled): ${if (caps.adbDebuggingEnabled) "Enabled" else "Disabled"}")
                    appendLine("Wireless Debugging (adb_wifi_enabled): ${if (caps.wirelessAdbEnabled) "Enabled" else "Disabled"}")
                    if (!caps.adbDebuggingEnabled && !caps.wirelessAdbEnabled) {
                        append("To enable: Settings -> Developer options -> turn on USB debugging or Wireless debugging.")
                    } else {
                        append("Note: Android isolates unprivileged apps from calling `adbd` directly unless paired via PC ADB (`adb pair` / `adb tcpip 5555`).")
                    }
                }.trim()
                appendLog(spec, succeeded = true, outputSummary = out)
                PrivilegeExecutionResult(true, out)
            }
            PrivilegedActionId.ADB_READ_BATTERY_INFO -> {
                if (!caps.adbDebuggingEnabled && !caps.wirelessAdbEnabled) {
                    val msg = "ADB debugging is off in Developer Options. Enable USB or Wireless Debugging first, or run `adb shell dumpsys battery` from a paired host."
                    appendLog(spec, succeeded = false, outputSummary = msg)
                    PrivilegeExecutionResult(false, "", msg)
                } else {
                    val msg = "Debugging is enabled on device, and direct localhost `adbd` execution from inside an Android app requires PC/Wireless ADB pairing. Verified host command: `adb shell ${spec.exactCommand}`."
                    appendLog(spec, succeeded = true, outputSummary = msg)
                    PrivilegeExecutionResult(true, msg)
                }
            }
            else -> PrivilegeExecutionResult(false, "", "Unsupported ADB action.")
        }
    }

    private suspend fun executeRootAllowlisted(spec: PrivilegedCommandSpec): PrivilegeExecutionResult {
        val caps = refreshCapabilities()
        if (!caps.suBinaryFound) {
            val msg = "Root unavailable: no `su` binary detected on this device. Ordinary assistant features remain active in Normal Mode."
            appendLog(spec, succeeded = false, outputSummary = msg)
            return PrivilegeExecutionResult(false, "", msg)
        }

        val result = shellExecutor(arrayOf("su", "-c", spec.exactCommand), 4000L)
        val grantedUid0 = result.succeeded && "uid=0" in result.output.lowercase()
        val isGranted = if (spec.id == PrivilegedActionId.ROOT_VERIFY_SU_UID) grantedUid0 else result.succeeded
        _capabilities.value = _capabilities.value.copy(
            rootAccessVerified = if (spec.id == PrivilegedActionId.ROOT_VERIFY_SU_UID) grantedUid0 else _capabilities.value.rootAccessVerified || isGranted,
            rootAuthStatus = if (isGranted) RootAuthorizationStatus.GRANTED else RootAuthorizationStatus.DENIED
        )
        refreshCapabilities()
        val logText = if (result.succeeded) result.output else (result.error ?: "Root authorization denied or failed.")
        appendLog(spec, succeeded = result.succeeded, outputSummary = logText)
        return result
    }

    private fun appendLog(spec: PrivilegedCommandSpec, succeeded: Boolean, outputSummary: String) {
        val entry = PrivilegeLogEntry(
            mode = spec.requiredMode,
            actionTitle = spec.title,
            commandPreview = spec.exactCommand,
            succeeded = succeeded,
            outputSummary = outputSummary
        )
        _logs.value = (listOf(entry) + _logs.value).take(25)
    }

    fun clearLogs() {
        _logs.value = emptyList()
    }
}
