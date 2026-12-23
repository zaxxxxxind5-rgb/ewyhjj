package com.example.android.privilege

import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.provider.Settings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.EOFException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.nio.ByteBuffer
import java.nio.ByteOrder
import javax.net.ssl.SSLSocket
import kotlin.coroutines.CoroutineContext

enum class WirelessAdbStatus(val label: String) {
    NOT_CONNECTED("Not connected"),
    WAITING_FOR_PAIRING("Waiting for pairing"),
    PAIRING("Pairing"),
    CONNECTED("Connected"),
    DISCONNECTED("Disconnected"),
    CONNECTION_FAILED("Connection failed")
}

data class DiscoveredAdbService(
    val serviceName: String,
    val serviceType: String,
    val host: String,
    val port: Int
)

data class WirelessAdbParsedQr(
    val host: String? = null,
    val pairingPort: Int? = null,
    val pairingCode: String? = null,
    val serviceName: String? = null,
    val rawPayload: String = ""
)

data class WirelessAdbUiState(
    val status: WirelessAdbStatus = WirelessAdbStatus.NOT_CONNECTED,
    val host: String = "127.0.0.1",
    val pairingPort: String = "",
    val pairingCode: String = "",
    val connectPort: String = "",
    val isScanningMdns: Boolean = false,
    val wifiAvailable: Boolean = true,
    val pairedTrustedHost: String? = null,
    val isPairingVerified: Boolean = false,
    val connectedDeviceBanner: String? = null,
    val keyFingerprint: String = "",
    val discoveredServices: List<DiscoveredAdbService> = emptyList(),
    val statusMessage: String = "Enter the Wireless Debugging host, pairing port & 6-digit code, or scan local mDNS endpoints.",
    val logs: List<String> = emptyList()
)

interface AdbTransport {
    suspend fun attemptPairingHandshake(host: String, port: Int, pairingCode: String): AdbHandshakeResult
    suspend fun openVerifiedSession(host: String, port: Int, useTlsFirst: Boolean): AdbVerifiedConnection?
    fun closeActiveSession()
}

data class AdbHandshakeResult(
    val verified: Boolean,
    val summary: String,
    val requiresNativeSpake2: Boolean = false
)

interface AdbVerifiedConnection {
    val deviceBanner: String
    suspend fun runAllowlistedShellCommand(command: String): PrivilegeExecutionResult
    fun close()
}

/**
 * Native Android Wireless Debugging ADB controller (without Shizuku).
 *
 * Implements:
 * - Android NsdManager discovery for `_adb-tls-pairing._tcp.` and `_adb-tls-connect._tcp.`
 * - Official QR string (`WIFI:T:ADB;S:...;P:...;;`) and manual pairing-code / port input
 * - RSA-2048 X.509 mutual-TLS & binary ADB wire protocol (`CNXN`, `AUTH`, `OPEN`, `WRTE`, `CLSE`)
 * - ConnectivityManager Wi-Fi interruption monitoring (closes & moves to `DISCONNECTED`)
 * - Strict verification: never marks `CONNECTED` unless the target `adbd` daemon returns a valid `CNXN` banner.
 */
class WirelessAdbManager(
    private val context: Context,
    private val keyManager: AdbKeyManager = AdbKeyManager(context),
    private val customTransport: AdbTransport? = null,
    private val wifiConnectedChecker: (() -> Boolean)? = null,
    ioDispatcher: CoroutineContext = Dispatchers.IO
) {
    companion object {
        const val SERVICE_TYPE_PAIRING = "_adb-tls-pairing._tcp."
        const val SERVICE_TYPE_CONNECT = "_adb-tls-connect._tcp."

        const val CMD_AUTH = 0x48545541 // "AUTH"
        const val CMD_CNXN = 0x4e584e43 // "CNXN"
        const val CMD_OPEN = 0x4e45504f // "OPEN"
        const val CMD_OKAY = 0x59414b4f // "OKAY"
        const val CMD_CLSE = 0x45534c43 // "CLSE"
        const val CMD_WRTE = 0x45545257 // "WRTE"

        const val AUTH_TOKEN = 1
        const val AUTH_SIGNATURE = 2
        const val AUTH_RSAPUBLICKEY = 3

        const val ADB_VERSION = 0x01000001
        const val ADB_MAXDATA = 256 * 1024

        val ALLOWLISTED_WIRELESS_SHELL_COMMANDS = setOf(
            "dumpsys battery",
            "getprop ro.product.model",
            "getprop ro.build.version.release",
            "settings get global adb_wifi_enabled",
            "settings get global adb_enabled",
            "settings get global development_settings_enabled",
            "uname -a"
        )

        fun parseQrOrEndpointPayload(raw: String): WirelessAdbParsedQr {
            val trimmed = raw.trim()
            if (trimmed.isEmpty()) return WirelessAdbParsedQr(rawPayload = trimmed)

            // Standard Android Wireless Debugging QR: WIFI:T:ADB;S:ADB_WIFI_xxx;P:123456;;
            if (trimmed.startsWith("WIFI:", ignoreCase = true)) {
                var serviceName: String? = null
                var password: String? = null
                trimmed.removePrefix("WIFI:").split(";").forEach { token ->
                    when {
                        token.startsWith("S:", ignoreCase = true) -> serviceName = token.drop(2)
                        token.startsWith("P:", ignoreCase = true) -> password = token.drop(2)
                    }
                }
                return WirelessAdbParsedQr(
                    serviceName = serviceName,
                    pairingCode = password,
                    rawPayload = trimmed
                )
            }

            // Also support host:port or code@host:port
            val atParts = trimmed.split("@", limit = 2)
            val maybeCode = if (atParts.size == 2) atParts[0].trim() else null
            val hostPort = if (atParts.size == 2) atParts[1].trim() else trimmed
            val colonIdx = hostPort.lastIndexOf(':')
            return if (colonIdx > 0 && colonIdx < hostPort.length - 1) {
                val host = hostPort.substring(0, colonIdx).trim()
                val port = hostPort.substring(colonIdx + 1).trim().toIntOrNull()
                WirelessAdbParsedQr(
                    host = host.ifBlank { null },
                    pairingPort = port,
                    pairingCode = maybeCode,
                    rawPayload = trimmed
                )
            } else {
                WirelessAdbParsedQr(rawPayload = trimmed)
            }
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + ioDispatcher)
    private val _state = MutableStateFlow(
        WirelessAdbUiState(keyFingerprint = runCatching { keyManager.getPublicKeyFingerprint() }.getOrDefault(""))
    )
    val state: StateFlow<WirelessAdbUiState> = _state.asStateFlow()

    @Volatile
    private var activeConnection: AdbVerifiedConnection? = null

    @Volatile
    private var activeSocket: Socket? = null

    private var nsdManager: NsdManager? = null
    private var pairingDiscoveryListener: NsdManager.DiscoveryListener? = null
    private var connectDiscoveryListener: NsdManager.DiscoveryListener? = null
    private var multicastLock: WifiManager.MulticastLock? = null
    private var wifiCallbackRegistered = false

    private val connectivityManager: ConnectivityManager? by lazy {
        context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
    }

    private val wifiNetworkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onLost(network: Network) {
            onWifiStateChanged(connected = hasActiveWifiTransport(), reason = "Wi-Fi connection lost")
        }

        override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) {
            val hasWifi = networkCapabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
            if (!hasWifi && !hasActiveWifiTransport()) {
                onWifiStateChanged(connected = false, reason = "Switched away from Wi-Fi")
            } else if (hasWifi) {
                _state.value = _state.value.copy(wifiAvailable = true)
            }
        }

        override fun onUnavailable() {
            onWifiStateChanged(connected = false, reason = "Wi-Fi unavailable")
        }
    }

    init {
        registerWifiMonitor()
    }

    fun updateConnectionInputs(
        host: String = _state.value.host,
        pairingPort: String = _state.value.pairingPort,
        pairingCode: String = _state.value.pairingCode,
        connectPort: String = _state.value.connectPort
    ) {
        _state.value = _state.value.copy(
            host = host.trim(),
            pairingPort = pairingPort.filter { it.isDigit() }.take(5),
            pairingCode = pairingCode.filter { it.isDigit() }.take(6),
            connectPort = connectPort.filter { it.isDigit() }.take(5)
        )
    }

    fun applyQrOrEndpointString(qrPayload: String): WirelessAdbParsedQr {
        val parsed = parseQrOrEndpointPayload(qrPayload)
        val matchedDiscovered = parsed.serviceName?.let { sName ->
            _state.value.discoveredServices.firstOrNull {
                it.serviceName.contains(sName, ignoreCase = true)
            }
        }
        val nextHost = parsed.host ?: matchedDiscovered?.host ?: _state.value.host
        val nextPairPort = parsed.pairingPort?.toString()
            ?: matchedDiscovered?.takeIf { it.serviceType == SERVICE_TYPE_PAIRING }?.port?.toString()
            ?: _state.value.pairingPort
        val nextCode = parsed.pairingCode ?: _state.value.pairingCode

        _state.value = _state.value.copy(
            host = nextHost,
            pairingPort = nextPairPort,
            pairingCode = nextCode,
            status = if (!nextCode.isNullOrBlank()) WirelessAdbStatus.WAITING_FOR_PAIRING else _state.value.status,
            statusMessage = buildString {
                append("Parsed QR/pairing input.")
                if (!parsed.serviceName.isNullOrBlank()) append(" Service=${parsed.serviceName}.")
                if (matchedDiscovered != null) append(" Matched mDNS endpoint ${matchedDiscovered.host}:${matchedDiscovered.port}.")
            }
        )
        appendLog("Applied QR/endpoint input (service=${parsed.serviceName ?: "manual"}, host=$nextHost)")
        return parsed
    }

    fun markWaitingForPairing(reason: String = "Waiting for user pairing port and 6-digit Wireless Debugging code.") {
        _state.value = _state.value.copy(
            status = WirelessAdbStatus.WAITING_FOR_PAIRING,
            statusMessage = reason
        )
        appendLog(reason)
    }

    fun selectDiscoveredService(service: DiscoveredAdbService) {
        if (service.serviceType == SERVICE_TYPE_PAIRING) {
            _state.value = _state.value.copy(
                host = service.host,
                pairingPort = service.port.toString(),
                status = WirelessAdbStatus.WAITING_FOR_PAIRING,
                statusMessage = "Selected pairing endpoint ${service.host}:${service.port}. Enter the 6-digit pairing code."
            )
        } else {
            _state.value = _state.value.copy(
                host = service.host,
                connectPort = service.port.toString(),
                statusMessage = "Selected ADB connect endpoint ${service.host}:${service.port}."
            )
        }
        appendLog("Selected mDNS service ${service.serviceName} (${service.host}:${service.port})")
    }

    fun startDiscovery() {
        stopDiscovery()
        runCatching {
            val wifiMgr = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
            multicastLock = wifiMgr?.createMulticastLock("nyvora_adb_mdns")?.apply {
                setReferenceCounted(false)
                acquire()
            }
        }
        val mgr = runCatching { context.getSystemService(Context.NSD_SERVICE) as? NsdManager }.getOrNull()
        if (mgr == null) {
            _state.value = _state.value.copy(
                isScanningMdns = false,
                statusMessage = "Android NsdManager is unavailable on this device. Enter IP & port manually."
            )
            appendLog("NsdManager unavailable; manual IP/port entry required.")
            return
        }
        nsdManager = mgr
        _state.value = _state.value.copy(
            isScanningMdns = true,
            status = if (_state.value.status == WirelessAdbStatus.NOT_CONNECTED) WirelessAdbStatus.WAITING_FOR_PAIRING else _state.value.status,
            statusMessage = "Scanning local Wi-Fi mDNS for Wireless Debugging pairing & connect services..."
        )
        appendLog("Started NsdManager discovery for $SERVICE_TYPE_PAIRING & $SERVICE_TYPE_CONNECT")

        pairingDiscoveryListener = createDiscoveryListener(mgr, SERVICE_TYPE_PAIRING)
        connectDiscoveryListener = createDiscoveryListener(mgr, SERVICE_TYPE_CONNECT)

        runCatching {
            mgr.discoverServices(SERVICE_TYPE_PAIRING, NsdManager.PROTOCOL_DNS_SD, pairingDiscoveryListener)
            mgr.discoverServices(SERVICE_TYPE_CONNECT, NsdManager.PROTOCOL_DNS_SD, connectDiscoveryListener)
        }.onFailure { err ->
            _state.value = _state.value.copy(
                isScanningMdns = false,
                statusMessage = "mDNS discovery could not start: ${err.localizedMessage ?: "Permission or Wi-Fi unavailable"}"
            )
            appendLog("mDNS scan error: ${err.localizedMessage}")
        }
    }

    fun stopDiscovery() {
        val mgr = nsdManager
        pairingDiscoveryListener?.let { listener ->
            runCatching { mgr?.stopServiceDiscovery(listener) }
        }
        connectDiscoveryListener?.let { listener ->
            runCatching { mgr?.stopServiceDiscovery(listener) }
        }
        pairingDiscoveryListener = null
        connectDiscoveryListener = null
        runCatching {
            if (multicastLock?.isHeld == true) multicastLock?.release()
        }
        multicastLock = null
        if (_state.value.isScanningMdns) {
            _state.value = _state.value.copy(isScanningMdns = false)
            appendLog("Stopped mDNS Wireless Debugging scan.")
        }
    }

    /**
     * Initiates real pairing against the device's Wireless Debugging pairing port.
     * Never falsely reports success if the handshake fails or Android blocks third-party SPAKE2+.
     */
    suspend fun pairDevice(
        host: String = _state.value.host,
        pairingPortInput: String = _state.value.pairingPort,
        pairingCodeInput: String = _state.value.pairingCode
    ): Boolean {
        val cleanHost = host.trim()
        val port = pairingPortInput.trim().toIntOrNull()
        val code = pairingCodeInput.trim()

        if (!hasActiveWifiTransport()) {
            _state.value = _state.value.copy(
                wifiAvailable = false,
                status = WirelessAdbStatus.CONNECTION_FAILED,
                statusMessage = "Wi-Fi is disconnected. Connect your device to Wi-Fi before pairing Wireless Debugging."
            )
            appendLog("Pairing aborted: Wi-Fi disconnected.")
            return false
        }

        if (cleanHost.isEmpty() || port == null || port !in 1..65535) {
            _state.value = _state.value.copy(
                status = WirelessAdbStatus.CONNECTION_FAILED,
                statusMessage = "Enter a valid IP/host and pairing port (1–65535)."
            )
            appendLog("Pairing rejected: invalid host or port ($cleanHost:$pairingPortInput).")
            return false
        }
        if (code.length != 6 || !code.all { it.isDigit() }) {
            _state.value = _state.value.copy(
                status = WirelessAdbStatus.WAITING_FOR_PAIRING,
                statusMessage = "Waiting for valid 6-digit Wireless Debugging pairing code."
            )
            appendLog("Pairing waiting: 6-digit code incomplete.")
            return false
        }

        _state.value = _state.value.copy(
            host = cleanHost,
            pairingPort = port.toString(),
            pairingCode = code,
            status = WirelessAdbStatus.PAIRING,
            statusMessage = "Attempting TLS pairing handshake with $cleanHost:$port..."
        )
        appendLog("Pairing started -> $cleanHost:$port (code ${code.take(2)}****)")

        val result = customTransport?.attemptPairingHandshake(cleanHost, port, code)
            ?: performNativeTlsPairingAttempt(cleanHost, port)

        return if (result.verified) {
            _state.value = _state.value.copy(
                status = WirelessAdbStatus.WAITING_FOR_PAIRING,
                isPairingVerified = true,
                pairedTrustedHost = cleanHost,
                statusMessage = result.summary
            )
            appendLog("Pairing verified on $cleanHost:$port: ${result.summary}")
            true
        } else {
            _state.value = _state.value.copy(
                status = WirelessAdbStatus.CONNECTION_FAILED,
                isPairingVerified = false,
                statusMessage = result.summary
            )
            appendLog("Pairing failed: ${result.summary}")
            false
        }
    }

    /**
     * Connects to a Wireless Debugging `adbd` connect port using our RSA-2048 X.509 identity.
     * Sets `WirelessAdbStatus.CONNECTED` ONLY after an actual `CNXN` response banner is verified.
     */
    suspend fun connect(
        host: String = _state.value.host,
        connectPortInput: String = _state.value.connectPort,
        requirePairingOrTrustedHost: Boolean = true
    ): Boolean {
        val cleanHost = host.trim()
        val port = connectPortInput.trim().toIntOrNull()

        if (!hasActiveWifiTransport()) {
            _state.value = _state.value.copy(
                wifiAvailable = false,
                status = WirelessAdbStatus.CONNECTION_FAILED,
                statusMessage = "Wi-Fi is inactive. Reconnect Wi-Fi before starting Wireless Debugging."
            )
            appendLog("Connect aborted: Wi-Fi unavailable.")
            return false
        }

        if (cleanHost.isEmpty() || port == null || port !in 1..65535) {
            _state.value = _state.value.copy(
                status = WirelessAdbStatus.CONNECTION_FAILED,
                statusMessage = "Enter a valid Wireless Debugging IP & connect port."
            )
            appendLog("Connect rejected: invalid host or port.")
            return false
        }

        if (requirePairingOrTrustedHost && !_state.value.isPairingVerified && _state.value.pairedTrustedHost != cleanHost) {
            _state.value = _state.value.copy(
                status = WirelessAdbStatus.WAITING_FOR_PAIRING,
                statusMessage = "Authorization required: Pair this device with its 6-digit pairing code (or complete verified key exchange) before connecting."
            )
            appendLog("Connect blocked: unverified authorization on $cleanHost:$port.")
            return false
        }

        // Prevent duplicate simultaneous sessions
        disconnectInternal(newStatus = WirelessAdbStatus.PAIRING, logReason = null)

        _state.value = _state.value.copy(
            host = cleanHost,
            connectPort = port.toString(),
            status = WirelessAdbStatus.PAIRING,
            statusMessage = "Handshaking RSA/TLS ADB session with $cleanHost:$port..."
        )
        appendLog("Connecting ADB protocol -> $cleanHost:$port")

        val session = runCatching {
            customTransport?.openVerifiedSession(cleanHost, port, useTlsFirst = true)
                ?: openNativeAdbWireSession(cleanHost, port)
        }.onFailure { err ->
            appendLog("ADB handshake error: ${err.localizedMessage ?: err.javaClass.simpleName}")
        }.getOrNull()

        return if (session != null) {
            activeConnection = session
            _state.value = _state.value.copy(
                status = WirelessAdbStatus.CONNECTED,
                connectedDeviceBanner = session.deviceBanner,
                statusMessage = "Connected & verified (${session.deviceBanner})."
            )
            appendLog("Verified ADB CONNECTED -> ${session.deviceBanner}")
            true
        } else {
            _state.value = _state.value.copy(
                status = WirelessAdbStatus.CONNECTION_FAILED,
                connectedDeviceBanner = null,
                statusMessage = "Connection failed: target did not complete RSA/TLS ADB authorization on $cleanHost:$port."
            )
            false
        }
    }

    suspend fun runAllowlistedDiagnostic(command: String): PrivilegeExecutionResult {
        val normalized = command.trim()
        if (normalized !in ALLOWLISTED_WIRELESS_SHELL_COMMANDS) {
            val msg = "Blocked: \"$normalized\" is not in the safe read-only Wireless ADB allowlist."
            appendLog(msg)
            return PrivilegeExecutionResult(false, "", msg)
        }
        val conn = activeConnection
        if (_state.value.status != WirelessAdbStatus.CONNECTED || conn == null) {
            val msg = "Wireless ADB is not connected. Complete verified pairing & connection first."
            appendLog(msg)
            return PrivilegeExecutionResult(false, "", msg)
        }
        val result = conn.runAllowlistedShellCommand(normalized)
        appendLog(
            if (result.succeeded) "ADB shell `$normalized` -> OK (${result.output.take(90)})"
            else "ADB shell `$normalized` -> Failed (${result.error ?: "unknown"})"
        )
        return result
    }

    fun disconnect(reason: String = "Disconnected by user.") {
        disconnectInternal(newStatus = WirelessAdbStatus.DISCONNECTED, logReason = reason)
    }

    fun openWirelessDebuggingSettings(): Boolean {
        val actions = listOf(
            Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS,
            Settings.ACTION_SETTINGS
        )
        for (action in actions) {
            val started = runCatching {
                context.startActivity(Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                true
            }.getOrDefault(false)
            if (started) return true
        }
        return false
    }

    fun onWifiStateChanged(connected: Boolean, reason: String) {
        val currentStatus = _state.value.status
        if (!connected && (currentStatus == WirelessAdbStatus.CONNECTED ||
                currentStatus == WirelessAdbStatus.PAIRING ||
                currentStatus == WirelessAdbStatus.WAITING_FOR_PAIRING)
        ) {
            disconnectInternal(
                newStatus = WirelessAdbStatus.DISCONNECTED,
                logReason = "Wi-Fi interrupted ($reason) — Wireless ADB session closed safely."
            )
        }
        _state.value = _state.value.copy(wifiAvailable = connected)
    }

    private fun disconnectInternal(newStatus: WirelessAdbStatus, logReason: String?) {
        runCatching { customTransport?.closeActiveSession() }
        runCatching { activeConnection?.close() }
        activeConnection = null
        runCatching { activeSocket?.close() }
        activeSocket = null

        if (logReason != null) {
            _state.value = _state.value.copy(
                status = newStatus,
                connectedDeviceBanner = null,
                statusMessage = logReason
            )
            appendLog(logReason)
        }
    }

    private suspend fun performNativeTlsPairingAttempt(host: String, port: Int): AdbHandshakeResult =
        withContext(Dispatchers.IO) {
            var sslSocket: SSLSocket? = null
            try {
                val sslContext = keyManager.createMutualTlsContext()
                val raw = Socket()
                raw.connect(InetSocketAddress(host, port), 4000)
                raw.soTimeout = 4500
                val tls = (sslContext.socketFactory.createSocket(raw, host, port, true) as SSLSocket).apply {
                    startHandshake()
                }
                sslSocket = tls
                val peerFp = keyManager.lastPeerCertFingerprint ?: "unknown"
                AdbHandshakeResult(
                    verified = false,
                    requiresNativeSpake2 = true,
                    summary = "TLS handshake reached $host:$port (peer cert $peerFp), but Android's native Wireless Debugging pairing port requires BoringSSL SPAKE2+ key-exporter (`Conscrypt.exportKeyingMaterial`), which Android 11–15 restricts for non-system apps. Use `adb pair $host:$port` once or an authorized TLS connect endpoint."
                )
            } catch (t: Throwable) {
                AdbHandshakeResult(
                    verified = false,
                    summary = "Pairing handshake failed at $host:$port: ${t.localizedMessage ?: t.javaClass.simpleName}"
                )
            } finally {
                runCatching { sslSocket?.close() }
            }
        }

    private suspend fun openNativeAdbWireSession(host: String, port: Int): AdbVerifiedConnection? =
        withContext(Dispatchers.IO) {
            // Try mutual TLS first (official Android 11+ `_adb-tls-connect._tcp`), then fallback to TCP socket only if peer speaks plaintext ADB.
            val tlsAttempt = runCatching {
                val sslContext = keyManager.createMutualTlsContext()
                val raw = Socket()
                raw.connect(InetSocketAddress(host, port), 4000)
                raw.soTimeout = 5000
                val ssl = (sslContext.socketFactory.createSocket(raw, host, port, true) as SSLSocket).apply {
                    startHandshake()
                }
                activeSocket = ssl
                performAdbCnxnHandshake(ssl, ssl.inputStream, ssl.outputStream)
            }.onFailure { err ->
                appendLog("TLS ADB connect attempt note: ${err.javaClass.simpleName}: ${err.localizedMessage}")
            }.getOrNull()

            if (tlsAttempt != null) return@withContext tlsAttempt

            val plainAttempt = runCatching {
                val raw = Socket()
                raw.connect(InetSocketAddress(host, port), 4000)
                raw.soTimeout = 5000
                activeSocket = raw
                performAdbCnxnHandshake(raw, raw.inputStream, raw.outputStream)
            }.onFailure { err ->
                appendLog("Plain ADB connect attempt note: ${err.javaClass.simpleName}: ${err.localizedMessage}")
            }.getOrNull()

            if (plainAttempt == null) {
                runCatching { activeSocket?.close() }
                activeSocket = null
            }
            plainAttempt
        }

    private fun performAdbCnxnHandshake(
        socket: Socket,
        input: InputStream,
        output: OutputStream
    ): AdbVerifiedConnection? {
        sendAdbPacket(
            output,
            CMD_CNXN,
            ADB_VERSION,
            ADB_MAXDATA,
            "host::features=shell_v2,cmd\u0000".toByteArray(Charsets.UTF_8)
        )
        var sentPublicKey = false
        var authAttempts = 0
        while (authAttempts < 4) {
            val packet = readAdbPacket(input) ?: return null
            when (packet.command) {
                CMD_CNXN -> {
                    val banner = String(packet.payload, Charsets.UTF_8).trimEnd('\u0000').ifBlank { "device::unknown" }
                    return SocketAdbVerifiedConnection(socket, input, output, banner)
                }
                CMD_AUTH -> {
                    authAttempts++
                    if (packet.arg0 == AUTH_TOKEN) {
                        if (!sentPublicKey && authAttempts == 1) {
                            val sig = keyManager.signAuthToken(packet.payload)
                            sendAdbPacket(output, CMD_AUTH, AUTH_SIGNATURE, 0, sig)
                        } else if (!sentPublicKey) {
                            sentPublicKey = true
                            sendAdbPacket(
                                output,
                                CMD_AUTH,
                                AUTH_RSAPUBLICKEY,
                                0,
                                keyManager.encodeAdbPublicKeyPayload()
                            )
                        } else {
                            return null
                        }
                    } else {
                        return null
                    }
                }
                else -> return null
            }
        }
        return null
    }

    private fun createDiscoveryListener(
        mgr: NsdManager,
        serviceType: String
    ): NsdManager.DiscoveryListener {
        return object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(regType: String) = Unit
            override fun onDiscoveryStopped(serviceType: String) = Unit
            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
                appendLog("mDNS start failed ($serviceType, code=$errorCode)")
            }
            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) = Unit
            override fun onServiceLost(serviceInfo: NsdServiceInfo) {
                val updated = _state.value.discoveredServices.filterNot {
                    it.serviceName == serviceInfo.serviceName && it.serviceType == serviceType
                }
                _state.value = _state.value.copy(discoveredServices = updated)
            }
            override fun onServiceFound(serviceInfo: NsdServiceInfo) {
                @Suppress("DEPRECATION")
                mgr.resolveService(serviceInfo, object : NsdManager.ResolveListener {
                    override fun onResolveFailed(info: NsdServiceInfo, errorCode: Int) {
                        appendLog("mDNS resolve failed for ${info.serviceName} (code=$errorCode)")
                    }
                    override fun onServiceResolved(resolved: NsdServiceInfo) {
                        val hostAddr = resolved.host?.hostAddress ?: return
                        val port = resolved.port
                        if (port <= 0) return
                        val entry = DiscoveredAdbService(
                            serviceName = resolved.serviceName,
                            serviceType = serviceType,
                            host = hostAddr,
                            port = port
                        )
                        val existing = _state.value.discoveredServices.filterNot {
                            it.serviceName == entry.serviceName && it.serviceType == entry.serviceType
                        }
                        _state.value = _state.value.copy(
                            discoveredServices = (listOf(entry) + existing).take(8),
                            statusMessage = "Discovered $serviceType at $hostAddr:$port"
                        )
                        appendLog("Resolved $serviceType -> ${entry.serviceName} ($hostAddr:$port)")
                    }
                })
            }
        }
    }

    private fun registerWifiMonitor() {
        val cm = connectivityManager ?: return
        runCatching {
            val req = NetworkRequest.Builder()
                .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
                .build()
            cm.registerNetworkCallback(req, wifiNetworkCallback)
            wifiCallbackRegistered = true
        }
        _state.value = _state.value.copy(wifiAvailable = hasActiveWifiTransport())
    }

    private fun hasActiveWifiTransport(): Boolean {
        wifiConnectedChecker?.let { return it() }
        val cm = connectivityManager ?: return true
        return runCatching {
            val active = cm.activeNetwork ?: return@runCatching false
            val caps = cm.getNetworkCapabilities(active) ?: return@runCatching false
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
        }.getOrDefault(true)
    }

    fun release() {
        stopDiscovery()
        if (wifiCallbackRegistered) {
            runCatching { connectivityManager?.unregisterNetworkCallback(wifiNetworkCallback) }
            wifiCallbackRegistered = false
        }
        disconnectInternal(WirelessAdbStatus.DISCONNECTED, logReason = null)
    }

    private fun appendLog(entry: String) {
        scope.launch {
            _state.value = _state.value.copy(logs = (listOf(entry) + _state.value.logs).take(20))
        }
    }

    private class SocketAdbVerifiedConnection(
        private val socket: Socket,
        private val input: InputStream,
        private val output: OutputStream,
        override val deviceBanner: String
    ) : AdbVerifiedConnection {
        private val streamLock = Any()
        private var nextLocalId = 1

        override suspend fun runAllowlistedShellCommand(command: String): PrivilegeExecutionResult =
            withContext(Dispatchers.IO) {
                synchronized(streamLock) {
                    val localId = nextLocalId++
                    try {
                        sendAdbPacket(
                            output,
                            CMD_OPEN,
                            localId,
                            0,
                            "shell:$command\u0000".toByteArray(Charsets.UTF_8)
                        )
                        val out = StringBuilder()
                        var remoteId = 0
                        var iterations = 0
                        while (iterations < 64) {
                            iterations++
                            val pkt = readAdbPacket(input) ?: break
                            when (pkt.command) {
                                CMD_OKAY -> if (remoteId == 0) remoteId = pkt.arg0
                                CMD_WRTE -> {
                                    out.append(String(pkt.payload, Charsets.UTF_8))
                                    sendAdbPacket(output, CMD_OKAY, localId, pkt.arg0, ByteArray(0))
                                }
                                CMD_CLSE -> {
                                    sendAdbPacket(output, CMD_CLSE, localId, pkt.arg0, ByteArray(0))
                                    break
                                }
                            }
                        }
                        PrivilegeExecutionResult(true, out.toString().trim().ifBlank { "ADB shell `$command` completed." })
                    } catch (t: Throwable) {
                        PrivilegeExecutionResult(false, "", t.localizedMessage ?: "ADB shell stream failed.")
                    }
                }
            }

        override fun close() {
            runCatching { socket.close() }
        }
    }

    data class AdbPacket(
        val command: Int,
        val arg0: Int,
        val arg1: Int,
        val payload: ByteArray
    )
}

internal fun sendAdbPacket(
    output: OutputStream,
    command: Int,
    arg0: Int,
    arg1: Int,
    payload: ByteArray
) {
    var crc = 0
    for (b in payload) {
        crc += (b.toInt() and 0xFF)
    }
    val header = ByteBuffer.allocate(24).order(ByteOrder.LITTLE_ENDIAN)
    header.putInt(command)
    header.putInt(arg0)
    header.putInt(arg1)
    header.putInt(payload.size)
    header.putInt(crc)
    header.putInt(command xor -1)
    output.write(header.array())
    if (payload.isNotEmpty()) {
        output.write(payload)
    }
    output.flush()
}

internal fun readAdbPacket(input: InputStream): WirelessAdbManager.AdbPacket? {
    val headerBytes = readExactBytes(input, 24) ?: return null
    val buf = ByteBuffer.wrap(headerBytes).order(ByteOrder.LITTLE_ENDIAN)
    val cmd = buf.int
    val arg0 = buf.int
    val arg1 = buf.int
    val len = buf.int
    buf.int // crc
    val magic = buf.int
    if ((cmd xor -1) != magic || len < 0 || len > 1024 * 1024) return null
    val payload = if (len > 0) readExactBytes(input, len) ?: return null else ByteArray(0)
    return WirelessAdbManager.AdbPacket(cmd, arg0, arg1, payload)
}

private fun readExactBytes(input: InputStream, count: Int): ByteArray? {
    val data = ByteArray(count)
    var offset = 0
    while (offset < count) {
        val read = try {
            input.read(data, offset, count - offset)
        } catch (_: EOFException) {
            -1
        }
        if (read <= 0) return null
        offset += read
    }
    return data
}
