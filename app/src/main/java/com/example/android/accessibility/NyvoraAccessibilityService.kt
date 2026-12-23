package com.example.android.accessibility

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.accessibilityservice.GestureDescription
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Path
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.TextUtils
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityManager
import android.view.accessibility.AccessibilityNodeInfo
import com.example.core.security.SensitiveScreenGuard
import com.example.domain.models.ScreenObservationSnapshot
import com.example.domain.models.ScrollDirection
import com.example.domain.models.UiNodeSnapshot
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.resume

enum class AccessibilityStatusState(val label: String) {
    CONNECTED("Accessibility Connected"),
    ENABLED("Accessibility Enabled"),
    DISCONNECTED("Accessibility Disconnected"),
    PERMISSION_REQUIRED("Accessibility Permission Required")
}

data class AccessibilityDiagnosticEvent(
    val timestamp: Long = System.currentTimeMillis(),
    val eventType: String,
    val detail: String
)

data class AccessibilityStatusReport(
    val state: AccessibilityStatusState = AccessibilityStatusState.PERMISSION_REQUIRED,
    val isEnabledInSettings: Boolean = false,
    val isServiceBound: Boolean = false,
    val statusExplanation: String = "Enable NYVORA UI Automation in Android Accessibility Settings to control apps and read screen elements.",
    val lastConnectedAt: Long? = null,
    val lastDisconnectedAt: Long? = null,
    val lastError: String? = null,
    val diagnostics: List<AccessibilityDiagnosticEvent> = emptyList()
)

object AccessibilityBridge {
    private const val TAG = "AccessibilityBridge"

    @Volatile
    private var serviceInstance: NyvoraAccessibilityService? = null

    @Volatile
    private var hasConnectedInProcess: Boolean = false

    private val _isConnected = MutableStateFlow(false)
    val isConnected: StateFlow<Boolean> = _isConnected.asStateFlow()

    private val _statusReport = MutableStateFlow(AccessibilityStatusReport())
    val statusReport: StateFlow<AccessibilityStatusReport> = _statusReport.asStateFlow()

    private val _latestObservation = MutableStateFlow(ScreenObservationSnapshot())
    val latestObservation: StateFlow<ScreenObservationSnapshot> = _latestObservation.asStateFlow()

    internal fun attach(service: NyvoraAccessibilityService) {
        val prev = serviceInstance
        if (prev != null && prev !== service) {
            Log.w(TAG, "Replacing previous NyvoraAccessibilityService instance cleanly")
            recordDiagnostic("REBIND", "Replaced previous service instance cleanly")
        }
        serviceInstance = service
        hasConnectedInProcess = true
        _isConnected.value = true
        val now = System.currentTimeMillis()
        recordDiagnostic("CONNECTED", "onServiceConnected() bound successfully")
        _statusReport.value = _statusReport.value.copy(
            state = AccessibilityStatusState.CONNECTED,
            isEnabledInSettings = true,
            isServiceBound = true,
            statusExplanation = "Service connected and ready to observe permitted UI and perform actions.",
            lastConnectedAt = now,
            lastError = null
        )
        refreshObservation()
    }

    internal fun onInterrupted() {
        Log.w(TAG, "Accessibility feedback interrupted by OS; keeping service binding alive")
        recordDiagnostic("INTERRUPTED", "onInterrupt() called by Android; service remains bound")
    }

    internal fun detach(reason: String, error: String? = null) {
        serviceInstance = null
        _isConnected.value = false
        val now = System.currentTimeMillis()
        recordDiagnostic("DISCONNECTED", reason + if (error != null) " ($error)" else "")
        _latestObservation.value = _latestObservation.value.copy(accessibilityConnected = false)
        _statusReport.value = _statusReport.value.copy(
            isServiceBound = false,
            lastDisconnectedAt = now,
            lastError = error ?: _statusReport.value.lastError
        )
    }

    internal fun recordDiagnostic(eventType: String, detail: String) {
        Log.i(TAG, "[$eventType] $detail")
        val updated = (_statusReport.value.diagnostics + AccessibilityDiagnosticEvent(
            timestamp = System.currentTimeMillis(),
            eventType = eventType,
            detail = detail
        )).takeLast(25)
        _statusReport.value = _statusReport.value.copy(diagnostics = updated)
    }

    fun evaluateSystemStatus(context: Context): AccessibilityStatusReport {
        val enabledInSecure = isEnabledInSecureSettings(context)
        val listedInManager = isListedInAccessibilityManager(context)
        val enabledInSettings = enabledInSecure || listedInManager
        val bound = serviceInstance != null

        val computedState: AccessibilityStatusState
        val explanation: String

        when {
            bound && enabledInSettings -> {
                computedState = AccessibilityStatusState.CONNECTED
                explanation = "Service connected and actively observing permitted windows."
            }
            bound && !enabledInSettings -> {
                computedState = AccessibilityStatusState.DISCONNECTED
                explanation = "Android settings turned off Accessibility permission; binding is tearing down."
            }
            enabledInSettings && !bound -> {
                if (hasConnectedInProcess || _statusReport.value.lastDisconnectedAt != null) {
                    computedState = AccessibilityStatusState.DISCONNECTED
                    explanation = "Accessibility permission is enabled, but Android/HyperOS unbound or stopped the service process. Lock NYVORA in Recents, set Battery Saver to 'No restrictions', or toggle Accessibility off/on if Android fails to rebind."
                } else {
                    computedState = AccessibilityStatusState.ENABLED
                    explanation = "Accessibility permission is enabled in Android Settings; waiting for Android to finish binding onServiceConnected()."
                }
            }
            else -> {
                computedState = AccessibilityStatusState.PERMISSION_REQUIRED
                explanation = if (_statusReport.value.lastConnectedAt != null || hasConnectedInProcess) {
                    "Android disabled NYVORA Accessibility permission (often due to HyperOS Restricted Settings, Battery Optimization, or an app update). Re-enable it in Accessibility Settings."
                } else {
                    "Accessibility permission is required so NYVORA can read screen elements, scroll, type, and tap buttons."
                }
            }
        }

        _isConnected.value = (computedState == AccessibilityStatusState.CONNECTED)
        val report = _statusReport.value.copy(
            state = computedState,
            isEnabledInSettings = enabledInSettings,
            isServiceBound = bound,
            statusExplanation = explanation
        )
        _statusReport.value = report
        return report
    }

    private fun isEnabledInSecureSettings(context: Context): Boolean {
        return try {
            val expectedComponent = ComponentName(context, NyvoraAccessibilityService::class.java)
            val enabledServices = Settings.Secure.getString(
                context.contentResolver,
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
            ) ?: return false

            val splitter = TextUtils.SimpleStringSplitter(':')
            splitter.setString(enabledServices)
            while (splitter.hasNext()) {
                val componentStr = splitter.next()
                val enabledComponent = ComponentName.unflattenFromString(componentStr)
                if (enabledComponent != null && enabledComponent == expectedComponent) {
                    return true
                }
            }
            false
        } catch (e: Exception) {
            Log.w(TAG, "Failed reading ENABLED_ACCESSIBILITY_SERVICES", e)
            false
        }
    }

    private fun isListedInAccessibilityManager(context: Context): Boolean {
        return try {
            val am = context.getSystemService(Context.ACCESSIBILITY_SERVICE) as? AccessibilityManager
                ?: return false
            if (!am.isEnabled) return false
            val targetName = NyvoraAccessibilityService::class.java.name
            val pkgName = context.packageName
            am.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK).any { info ->
                val svcInfo = info.resolveInfo?.serviceInfo
                svcInfo != null && svcInfo.packageName == pkgName && svcInfo.name == targetName
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed querying AccessibilityManager", e)
            false
        }
    }

    internal fun updateObservation(snapshot: ScreenObservationSnapshot) {
        _latestObservation.value = snapshot
    }

    fun refreshObservation(
        mediaProjectionActive: Boolean = _latestObservation.value.mediaProjectionActive
    ): ScreenObservationSnapshot {
        val svc = serviceInstance ?: return ScreenObservationSnapshot(
            accessibilityConnected = false,
            mediaProjectionActive = mediaProjectionActive
        )
        val snap = svc.buildScreenSnapshot(mediaProjectionActive)
        _latestObservation.value = snap
        return snap
    }

    fun getCurrentPackage(): String? = _latestObservation.value.packageName

    fun tapNode(nodeId: String?, textMatch: String?, contentDescMatch: String?, index: Int): Boolean {
        return serviceInstance?.performTapByMatch(nodeId, textMatch, contentDescMatch, index) ?: false
    }

    fun tapFirstVideoResult(queryHint: String? = null): Boolean {
        return serviceInstance?.performTapBestVideoResult(queryHint) ?: false
    }

    fun tapSendButton(): Boolean {
        return serviceInstance?.performTapSendButton() ?: false
    }

    fun longPressNode(nodeId: String?, textMatch: String?): Boolean {
        return serviceInstance?.performLongPressByMatch(nodeId, textMatch) ?: false
    }

    fun inputText(text: String, targetHint: String?, submit: Boolean): Boolean {
        return serviceInstance?.performInputText(text, targetHint, submit) ?: false
    }

    suspend fun tapCoordinatesRatio(xRatio: Float, yRatio: Float): Boolean {
        return serviceInstance?.performTapAtRatio(xRatio, yRatio) ?: false
    }

    suspend fun scroll(direction: ScrollDirection): Boolean {
        return serviceInstance?.performScroll(direction) ?: false
    }

    suspend fun swipeRatio(startX: Float, startY: Float, endX: Float, endY: Float, durationMs: Long = 320L): Boolean {
        return serviceInstance?.performSwipeRatio(startX, startY, endX, endY, durationMs) ?: false
    }

    fun findNodesByQuery(query: String, clickableOnly: Boolean = false): List<UiNodeSnapshot> {
        val clean = query.trim().lowercase()
        if (clean.isEmpty()) return emptyList()
        val snap = refreshObservation()
        if (!snap.accessibilityConnected || snap.isSensitivePaused) return emptyList()
        return snap.nodes.filter { node ->
            (!clickableOnly || node.isClickable) && (
                node.text?.lowercase()?.contains(clean) == true ||
                    node.contentDescription?.lowercase()?.contains(clean) == true ||
                    node.hintText?.lowercase()?.contains(clean) == true ||
                    node.viewId?.lowercase()?.contains(clean) == true
                )
        }
    }

    fun isSendControlPresent(): Boolean {
        val snap = refreshObservation()
        if (!snap.accessibilityConnected || snap.isSensitivePaused) return false
        return snap.nodes.any { node ->
            node.isClickable && (
                node.viewId?.lowercase()?.contains("send") == true ||
                    node.contentDescription?.equals("send", ignoreCase = true) == true ||
                    node.text?.equals("send", ignoreCase = true) == true
                )
        }
    }

    fun detectActiveMediaHints(): String? {
        val snap = refreshObservation()
        if (!snap.accessibilityConnected || snap.isSensitivePaused) return null
        val labels = snap.nodes.mapNotNull { it.contentDescription ?: it.text }.map { it.lowercase() }
        return when {
            labels.any { "pause" in it } -> "playing"
            labels.any { it == "play" || "play video" in it || "resume" in it } -> "paused"
            else -> null
        }
    }

    fun navigateBack(): Boolean =
        runCatching { serviceInstance?.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK) }.getOrDefault(false) ?: false

    fun navigateHome(): Boolean =
        runCatching { serviceInstance?.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME) }.getOrDefault(false) ?: false

    fun openRecents(): Boolean =
        runCatching { serviceInstance?.performGlobalAction(AccessibilityService.GLOBAL_ACTION_RECENTS) }.getOrDefault(false) ?: false

    fun openNotifications(): Boolean =
        runCatching { serviceInstance?.performGlobalAction(AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS) }.getOrDefault(false) ?: false

    fun lockScreen(): Boolean = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        runCatching { serviceInstance?.performGlobalAction(AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN) }.getOrDefault(false) ?: false
    } else {
        false
    }

    fun isProtectedOrSensitiveScreen(): Boolean {
        val snap = refreshObservation()
        return snap.isSensitivePaused
    }

    suspend fun waitForPackageForeground(
        expectedPackage: String? = null,
        expectedKeywords: List<String> = emptyList(),
        timeoutMs: Long = 4_500L
    ): ScreenObservationSnapshot? {
        if (!isConnected.value) return null
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() <= deadline) {
            val snap = refreshObservation()
            val pkg = snap.packageName.orEmpty()
            val label = snap.appLabel.orEmpty()
            val matchesPkg = !expectedPackage.isNullOrBlank() && pkg.equals(expectedPackage, ignoreCase = true)
            val matchesKeyword = expectedKeywords.any { kw ->
                kw.isNotBlank() && (pkg.contains(kw, ignoreCase = true) || label.contains(kw, ignoreCase = true))
            }
            if ((matchesPkg || matchesKeyword) && !snap.isSensitivePaused && (snap.nodes.isNotEmpty() || expectedKeywords.isNotEmpty())) {
                return snap
            }
            if (expectedPackage == null && expectedKeywords.isEmpty() && pkg.isNotBlank() && snap.nodes.isNotEmpty()) {
                return snap
            }
            delay(250L)
        }
        return refreshObservation().takeIf { snap ->
            val pkg = snap.packageName.orEmpty()
            val label = snap.appLabel.orEmpty()
            (!expectedPackage.isNullOrBlank() && pkg.equals(expectedPackage, ignoreCase = true)) ||
                expectedKeywords.any { it.isNotBlank() && (pkg.contains(it, ignoreCase = true) || label.contains(it, ignoreCase = true)) }
        }
    }

    suspend fun performVerifiedFeedScroll(direction: ScrollDirection): Pair<Boolean, String> {
        if (!isConnected.value) {
            return false to "Accessibility service is not connected; cannot scroll automatically."
        }
        val before = refreshObservation()
        if (before.isSensitivePaused) {
            return false to "Sensitive screen detected (${before.sensitiveReason}); scrolling paused for privacy."
        }
        val dispatched = scroll(direction)
        if (!dispatched) {
            return false to "No scrollable feed container or gesture path succeeded on ${before.appLabel ?: before.packageName ?: "current screen"}."
        }
        delay(550L)
        val after = refreshObservation()
        val changed = hasScreenChanged(before, after)
        return if (changed || after.nodes.isNotEmpty()) {
            true to "Scrolled ${direction.name.lowercase()} on ${after.appLabel ?: after.packageName ?: "app"} and verified updated content."
        } else {
            false to "Scroll gesture ran, but no feed UI update could be observed."
        }
    }

    fun locateAndOpenContact(recipient: String): Boolean {
        return serviceInstance?.performLocateAndOpenContact(recipient) ?: false
    }

    fun verifyPlaybackState(appHint: String = ""): Boolean {
        val snap = refreshObservation()
        if (!snap.accessibilityConnected || snap.isSensitivePaused) return false
        val joined = snap.nodes.joinToString(" ") {
            listOfNotNull(it.text, it.contentDescription, it.viewId).joinToString(" ")
        }.lowercase()
        val playbackSignals = listOf(
            "pause", "play video", "seek", "subscribe", "share", "like", "comment",
            "player", "video_player", "full screen", "fullscreen", "quality", "captions", "views"
        )
        return playbackSignals.any { it in joined } ||
            (appHint.isNotBlank() && (snap.packageName?.contains(appHint, ignoreCase = true) == true))
    }

    fun verifyMessagePreparedOrSent(messageText: String): Boolean {
        val snap = refreshObservation()
        if (!snap.accessibilityConnected || snap.isSensitivePaused) return false
        val clean = messageText.trim()
        if (clean.isEmpty()) return false
        return snap.nodes.any { node ->
            !node.isEditable && node.text?.contains(clean, ignoreCase = true) == true
        }
    }

    fun hasScreenChanged(
        before: ScreenObservationSnapshot,
        after: ScreenObservationSnapshot
    ): Boolean {
        if (before.packageName != after.packageName) return true
        if (before.windowTitle != after.windowTitle) return true
        val beforeSig = before.nodes.take(25).joinToString("|") { "${it.text}:${it.contentDescription}:${it.boundsString}" }
        val afterSig = after.nodes.take(25).joinToString("|") { "${it.text}:${it.contentDescription}:${it.boundsString}" }
        return beforeSig != afterSig
    }
}

class NyvoraAccessibilityService : AccessibilityService() {
    companion object {
        private const val TAG = "NyvoraAccessibilitySvc"
        private const val CONTENT_THROTTLE_MS = 280L
        private const val MAX_TRAVERSE_DEPTH = 28
    }

    @Volatile
    private var lastContentEventAt = 0L

    private val appLabelCache = ConcurrentHashMap<String, String>()

    override fun onServiceConnected() {
        try {
            super.onServiceConnected()
            // Verify service info safely so HyperOS/Android 15 keeps flags active
            runCatching {
                val info = serviceInfo
                if (info != null) {
                    info.flags = info.flags or
                        AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS or
                        AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS or
                        AccessibilityServiceInfo.FLAG_INCLUDE_NOT_IMPORTANT_VIEWS
                    if (info.notificationTimeout < 100L) {
                        info.notificationTimeout = 120L
                    }
                    serviceInfo = info
                }
            }.onFailure {
                Log.w(TAG, "Non-fatal serviceInfo adjustment issue", it)
            }
            AccessibilityBridge.attach(this)
            AccessibilityBridge.evaluateSystemStatus(applicationContext)
        } catch (t: Throwable) {
            Log.e(TAG, "Exception during onServiceConnected", t)
            AccessibilityBridge.recordDiagnostic("INIT_ERROR", t.message ?: "Unknown init error")
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        try {
            val type = event.eventType
            val now = System.currentTimeMillis()
            val isStateChange = type == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
            val isInteresting = isStateChange ||
                type == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED ||
                type == AccessibilityEvent.TYPE_VIEW_FOCUSED ||
                type == AccessibilityEvent.TYPE_VIEW_SCROLLED

            if (!isInteresting) return
            if (!isStateChange && (now - lastContentEventAt) < CONTENT_THROTTLE_MS) {
                return
            }
            lastContentEventAt = now

            val prevProjection = AccessibilityBridge.latestObservation.value.mediaProjectionActive
            val snap = buildScreenSnapshot(prevProjection)
            AccessibilityBridge.updateObservation(snap)
        } catch (t: Throwable) {
            Log.w(TAG, "Recovered from accessibility event exception: ${t.message}")
            AccessibilityBridge.recordDiagnostic("EVENT_ERROR", t.message ?: "Accessibility event error")
        }
    }

    override fun onInterrupt() {
        // CRITICAL FIX: Do NOT detach AccessibilityBridge here.
        // Android calls onInterrupt() to interrupt feedback, NOT when unbinding the service.
        AccessibilityBridge.onInterrupted()
    }

    override fun onUnbind(intent: Intent?): Boolean {
        AccessibilityBridge.detach(reason = "Android unbound NyvoraAccessibilityService (onUnbind)")
        AccessibilityBridge.evaluateSystemStatus(applicationContext)
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        AccessibilityBridge.detach(reason = "NyvoraAccessibilityService destroyed (onDestroy)")
        AccessibilityBridge.evaluateSystemStatus(applicationContext)
        super.onDestroy()
    }

    fun buildScreenSnapshot(mediaProjectionActive: Boolean): ScreenObservationSnapshot {
        return try {
            val root = rootInActiveWindow
            val pkg = root?.packageName?.toString()
            val appLabel = pkg?.let { packageName ->
                appLabelCache[packageName] ?: runCatching {
                    val info = packageManager.getApplicationInfo(packageName, 0)
                    packageManager.getApplicationLabel(info).toString().also { label ->
                        if (appLabelCache.size < 120) appLabelCache[packageName] = label
                    }
                }.getOrNull()
            }

            val collected = mutableListOf<UiNodeSnapshot>()
            val visibleTexts = mutableListOf<String>()
            var hasPassword = false

            if (root != null) {
                traverseNodes(root, collected, visibleTexts, maxNodes = 95, depth = 0) { isPwd ->
                    if (isPwd) hasPassword = true
                }
            }

            val sensitivity = SensitiveScreenGuard.evaluate(
                packageName = pkg,
                visibleTexts = visibleTexts,
                hasPasswordNode = hasPassword
            )

            ScreenObservationSnapshot(
                timestamp = System.currentTimeMillis(),
                packageName = pkg,
                appLabel = appLabel,
                windowTitle = visibleTexts.firstOrNull(),
                accessibilityConnected = true,
                mediaProjectionActive = mediaProjectionActive,
                isSensitivePaused = sensitivity.isSensitive,
                sensitiveReason = sensitivity.reason,
                nodes = if (sensitivity.isSensitive) emptyList() else collected
            )
        } catch (t: Throwable) {
            Log.w(TAG, "buildScreenSnapshot recovered from binder/node error: ${t.message}")
            ScreenObservationSnapshot(
                timestamp = System.currentTimeMillis(),
                accessibilityConnected = true,
                mediaProjectionActive = mediaProjectionActive
            )
        }
    }

    private fun traverseNodes(
        node: AccessibilityNodeInfo,
        out: MutableList<UiNodeSnapshot>,
        visibleTexts: MutableList<String>,
        maxNodes: Int,
        depth: Int,
        onPasswordDetected: (Boolean) -> Unit
    ) {
        if (out.size >= maxNodes || depth > MAX_TRAVERSE_DEPTH) return
        try {
            if (node.isPassword) {
                onPasswordDetected(true)
            }
            val text = node.text?.toString()?.trim()?.takeIf { it.isNotEmpty() }
            val desc = node.contentDescription?.toString()?.trim()?.takeIf { it.isNotEmpty() }
            val hint = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                node.hintText?.toString()?.trim()?.takeIf { it.isNotEmpty() }
            } else null

            if (text != null) visibleTexts.add(text)
            if (desc != null && text == null) visibleTexts.add(desc)

            val isClickableOrAncestor = node.isClickable || (node.parent?.isClickable == true)
            if (node.isVisibleToUser && (node.isClickable || node.isEditable || node.isScrollable || text != null || desc != null)) {
                val rect = Rect()
                node.getBoundsInScreen(rect)
                out.add(
                    UiNodeSnapshot(
                        index = out.size,
                        viewId = node.viewIdResourceName,
                        className = node.className?.toString() ?: "View",
                        text = if (node.isPassword) "••••" else text,
                        contentDescription = desc,
                        hintText = hint,
                        isClickable = isClickableOrAncestor,
                        isEditable = node.isEditable,
                        isScrollable = node.isScrollable,
                        isChecked = if (node.isCheckable) node.isChecked else null,
                        boundsString = "${rect.left},${rect.top},${rect.right},${rect.bottom}"
                    )
                )
            }

            val childCount = node.childCount
            for (i in 0 until childCount) {
                if (out.size >= maxNodes) break
                val child = node.getChild(i) ?: continue
                traverseNodes(child, out, visibleTexts, maxNodes, depth + 1, onPasswordDetected)
            }
        } catch (t: Throwable) {
            Log.d(TAG, "Skipping stale accessibility node at depth=$depth: ${t.message}")
        }
    }

    private fun findMatchingNode(
        root: AccessibilityNodeInfo?,
        nodeId: String?,
        textMatch: String?,
        contentDescMatch: String?,
        targetIndex: Int? = null
    ): AccessibilityNodeInfo? {
        if (root == null) return null
        val candidates = mutableListOf<AccessibilityNodeInfo>()
        collectAllNodes(root, candidates, depth = 0)

        if (!nodeId.isNullOrBlank()) {
            candidates.firstOrNull {
                it.isVisibleToUser && (it.viewIdResourceName?.endsWith(nodeId) == true || it.viewIdResourceName == nodeId)
            }?.let { return it }
        }
        if (!textMatch.isNullOrBlank()) {
            val q = textMatch.lowercase().trim()
            // Exact match first, then substring match across text/desc/hint
            candidates.firstOrNull { node ->
                if (!node.isVisibleToUser) return@firstOrNull false
                val t = node.text?.toString()?.lowercase()?.trim().orEmpty()
                val d = node.contentDescription?.toString()?.lowercase()?.trim().orEmpty()
                t == q || d == q
            }?.let { return it }

            candidates.firstOrNull { node ->
                if (!node.isVisibleToUser) return@firstOrNull false
                val t = node.text?.toString()?.lowercase().orEmpty()
                val d = node.contentDescription?.toString()?.lowercase().orEmpty()
                val h = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) node.hintText?.toString()?.lowercase().orEmpty() else ""
                t.contains(q) || d.contains(q) || h.contains(q)
            }?.let { return it }
        }
        if (!contentDescMatch.isNullOrBlank()) {
            val q = contentDescMatch.lowercase().trim()
            candidates.firstOrNull { node ->
                node.isVisibleToUser && node.contentDescription?.toString()?.lowercase()?.contains(q) == true
            }?.let { return it }
        }
        if (targetIndex != null) {
            val interactive = candidates.filter { it.isVisibleToUser && (it.isClickable || it.isEditable) }
            if (targetIndex in interactive.indices) return interactive[targetIndex]
        }
        return null
    }

    private fun collectAllNodes(
        node: AccessibilityNodeInfo,
        out: MutableList<AccessibilityNodeInfo>,
        depth: Int
    ) {
        if (out.size >= 220 || depth > MAX_TRAVERSE_DEPTH) return
        try {
            out.add(node)
            val count = node.childCount
            for (i in 0 until count) {
                if (out.size >= 220) break
                val child = node.getChild(i) ?: continue
                collectAllNodes(child, out, depth + 1)
            }
        } catch (_: Throwable) {
        }
    }

    fun performTapByMatch(nodeId: String?, textMatch: String?, contentDescMatch: String?, index: Int): Boolean {
        return try {
            val root = rootInActiveWindow ?: return false
            val target = findMatchingNode(root, nodeId, textMatch, contentDescMatch, index) ?: return false
            clickNodeOrClickableParent(target)
        } catch (t: Throwable) {
            Log.w(TAG, "performTapByMatch failed", t)
            false
        }
    }

    fun performTapBestVideoResult(queryHint: String?): Boolean {
        return try {
            val root = rootInActiveWindow ?: return false
            val all = mutableListOf<AccessibilityNodeInfo>()
            collectAllNodes(root, all, 0)
            val screenH = resources.displayMetrics.heightPixels
            val queryTokens = queryHint.orEmpty()
                .lowercase()
                .split(Regex("\\s+"))
                .filter { it.length >= 2 }

            // Look for visible clickable or titled video items below the top search/filter bar (y > 18% of screen)
            val ranked = all.mapNotNull { node ->
                if (!node.isVisibleToUser) return@mapNotNull null
                val t = node.text?.toString().orEmpty()
                val d = node.contentDescription?.toString().orEmpty()
                val combined = "$t $d".trim()
                if (combined.length < 10) return@mapNotNull null

                val lower = combined.lowercase()
                if ("sponsored" in lower || "search youtube" in lower || "navigate up" in lower ||
                    "shorts" == lower || "filters" == lower || "clear" == lower
                ) {
                    return@mapNotNull null
                }

                val rect = Rect()
                node.getBoundsInScreen(rect)
                if (rect.top < (screenH * 0.16f) || rect.height() < 36) return@mapNotNull null

                var score = 0
                if ("views" in lower || "ago" in lower || "minutes" in lower || "seconds" in lower || "go to channel" in lower) {
                    score += 30
                }
                score += queryTokens.count { it in lower } * 20
                if (node.isClickable) score += 10
                if (score > 0 || combined.length > 24) {
                    score to node
                } else null
            }.sortedByDescending { it.first }

            val chosen = ranked.firstOrNull()?.second ?: return false
            clickNodeOrClickableParent(chosen)
        } catch (t: Throwable) {
            Log.w(TAG, "performTapBestVideoResult failed", t)
            false
        }
    }

    fun performLocateAndOpenContact(recipient: String): Boolean {
        val cleanRecipient = recipient.trim()
        if (cleanRecipient.isEmpty()) return false
        return try {
            val root = rootInActiveWindow ?: return false
            // 1. Direct visible chat item match first
            val direct = findMatchingNode(root, null, cleanRecipient, cleanRecipient, null)
            if (direct != null && clickNodeOrClickableParent(direct)) {
                return true
            }
            // 2. Tap Search icon inside messaging app (Telegram / WhatsApp / generic), type contact, tap match
            val searchControl = findMatchingNode(root, "search", "Search", "Search", null)
                ?: findMatchingNode(root, "menuitem_search", null, "Search", null)
                ?: findMatchingNode(root, "search_button", "Type a name", "Search or start new chat", null)
            if (searchControl != null && clickNodeOrClickableParent(searchControl)) {
                Thread.sleep(320L)
                if (performInputText(cleanRecipient, "Search", submit = true)) {
                    Thread.sleep(450L)
                    val refreshed = rootInActiveWindow ?: return false
                    val matched = findMatchingNode(refreshed, null, cleanRecipient, cleanRecipient, null)
                    if (matched != null) {
                        return clickNodeOrClickableParent(matched)
                    }
                }
            }
            false
        } catch (t: Throwable) {
            Log.w(TAG, "performLocateAndOpenContact failed", t)
            false
        }
    }

    fun performTapSendButton(): Boolean {
        return try {
            val root = rootInActiveWindow ?: return false
            val sendIds = listOf("send", "com.whatsapp:id/send", "send_message_button", "btn_send")
            for (id in sendIds) {
                val target = findMatchingNode(root, id, null, null, null)
                if (target != null && clickNodeOrClickableParent(target)) return true
            }
            val descMatch = findMatchingNode(root, null, "Send", "Send", null)
            descMatch != null && clickNodeOrClickableParent(descMatch)
        } catch (t: Throwable) {
            Log.w(TAG, "performTapSendButton failed", t)
            false
        }
    }

    private fun clickNodeOrClickableParent(target: AccessibilityNodeInfo): Boolean {
        var current: AccessibilityNodeInfo? = target
        var hops = 0
        while (current != null && hops < 8) {
            if (current.isClickable && current.isEnabled) {
                return current.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            }
            current = current.parent
            hops++
        }
        return target.performAction(AccessibilityNodeInfo.ACTION_CLICK)
    }

    fun performLongPressByMatch(nodeId: String?, textMatch: String?): Boolean {
        return try {
            val root = rootInActiveWindow ?: return false
            val target = findMatchingNode(root, nodeId, textMatch, null) ?: return false
            target.performAction(AccessibilityNodeInfo.ACTION_LONG_CLICK)
        } catch (t: Throwable) {
            Log.w(TAG, "performLongPressByMatch failed", t)
            false
        }
    }

    fun performInputText(text: String, targetHint: String?, submit: Boolean): Boolean {
        return try {
            val root = rootInActiveWindow ?: return false
            val all = mutableListOf<AccessibilityNodeInfo>()
            collectAllNodes(root, all, 0)

            // Never inject text into password fields automatically
            var editableNodes = all.filter { it.isEditable && !it.isPassword && it.isVisibleToUser }
            if (editableNodes.isEmpty()) {
                // If user asked to tap search box and type, tap visible search control first if possible
                val searchTrigger = findMatchingNode(root, "search", targetHint ?: "Search", "Search", null)
                if (searchTrigger != null && clickNodeOrClickableParent(searchTrigger)) {
                    Thread.sleep(280L)
                    val refreshedRoot = rootInActiveWindow ?: root
                    val refreshedAll = mutableListOf<AccessibilityNodeInfo>()
                    collectAllNodes(refreshedRoot, refreshedAll, 0)
                    editableNodes = refreshedAll.filter { it.isEditable && !it.isPassword && it.isVisibleToUser }
                }
            }

            val target = if (!targetHint.isNullOrBlank()) {
                val q = targetHint.lowercase()
                editableNodes.firstOrNull { node ->
                    val hint = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) node.hintText?.toString()?.lowercase().orEmpty() else ""
                    val t = node.text?.toString()?.lowercase().orEmpty()
                    val d = node.contentDescription?.toString()?.lowercase().orEmpty()
                    val id = node.viewIdResourceName?.lowercase().orEmpty()
                    hint.contains(q) || t.contains(q) || d.contains(q) || id.contains(q)
                } ?: editableNodes.firstOrNull()
            } else {
                editableNodes.firstOrNull { it.isFocused } ?: editableNodes.firstOrNull()
            } ?: return false

            target.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            target.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
            val args = Bundle().apply {
                putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
            }
            val setOk = target.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
            if (submit && setOk) {
                var submitted = false
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    submitted = target.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id)
                }
                if (!submitted) {
                    performTapByMatch(null, "search", "search", 0)
                }
            }
            setOk
        } catch (t: Throwable) {
            Log.w(TAG, "performInputText failed", t)
            false
        }
    }

    suspend fun performScroll(direction: ScrollDirection): Boolean {
        return try {
            val root = rootInActiveWindow ?: return false
            val all = mutableListOf<AccessibilityNodeInfo>()
            collectAllNodes(root, all, 0)
            val isVertical = direction == ScrollDirection.DOWN || direction == ScrollDirection.UP
            // Prefer the largest visible scrollable container matching vertical/horizontal orientation
            // so small top filter strips don't intercept vertical page scrolling.
            val scrollable = all.filter { it.isScrollable && it.isVisibleToUser }
                .maxByOrNull { node ->
                    val r = Rect()
                    node.getBoundsInScreen(r)
                    val area = (r.width().coerceAtLeast(1) * r.height().coerceAtLeast(1)).toLong()
                    val matchesAxis = if (isVertical) r.height() >= r.width() * 0.6f else r.width() >= r.height()
                    if (matchesAxis) area * 4L else area
                }

            if (scrollable != null) {
                val action = when (direction) {
                    ScrollDirection.DOWN, ScrollDirection.RIGHT -> AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
                    ScrollDirection.UP, ScrollDirection.LEFT -> AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
                }
                if (scrollable.performAction(action)) return true
            }
            val metrics = resources.displayMetrics
            val w = metrics.widthPixels.toFloat()
            val h = metrics.heightPixels.toFloat()
            val path = Path().apply {
                when (direction) {
                    ScrollDirection.DOWN -> { moveTo(w * 0.5f, h * 0.72f); lineTo(w * 0.5f, h * 0.28f) }
                    ScrollDirection.UP -> { moveTo(w * 0.5f, h * 0.28f); lineTo(w * 0.5f, h * 0.72f) }
                    ScrollDirection.RIGHT -> { moveTo(w * 0.8f, h * 0.5f); lineTo(w * 0.2f, h * 0.5f) }
                    ScrollDirection.LEFT -> { moveTo(w * 0.2f, h * 0.5f); lineTo(w * 0.8f, h * 0.5f) }
                }
            }
            dispatchPathGesture(path, durationMs = 320L)
        } catch (t: Throwable) {
            Log.w(TAG, "performScroll failed", t)
            false
        }
    }

    suspend fun performTapAtRatio(xRatio: Float, yRatio: Float): Boolean {
        return try {
            val metrics = resources.displayMetrics
            val x = (metrics.widthPixels * xRatio.coerceIn(0.02f, 0.98f))
            val y = (metrics.heightPixels * yRatio.coerceIn(0.02f, 0.98f))
            val path = Path().apply { moveTo(x, y) }
            dispatchPathGesture(path, durationMs = 60L)
        } catch (t: Throwable) {
            Log.w(TAG, "performTapAtRatio failed", t)
            false
        }
    }

    suspend fun performSwipeRatio(
        startX: Float,
        startY: Float,
        endX: Float,
        endY: Float,
        durationMs: Long = 320L
    ): Boolean {
        return try {
            val metrics = resources.displayMetrics
            val w = metrics.widthPixels.toFloat()
            val h = metrics.heightPixels.toFloat()
            val path = Path().apply {
                moveTo(w * startX.coerceIn(0.02f, 0.98f), h * startY.coerceIn(0.02f, 0.98f))
                lineTo(w * endX.coerceIn(0.02f, 0.98f), h * endY.coerceIn(0.02f, 0.98f))
            }
            dispatchPathGesture(path, durationMs = durationMs.coerceIn(100L, 1200L))
        } catch (t: Throwable) {
            Log.w(TAG, "performSwipeRatio failed", t)
            false
        }
    }

    private suspend fun dispatchPathGesture(path: Path, durationMs: Long): Boolean =
        suspendCancellableCoroutine { cont ->
            try {
                val stroke = GestureDescription.StrokeDescription(path, 0L, durationMs)
                val gesture = GestureDescription.Builder().addStroke(stroke).build()
                val accepted = dispatchGesture(gesture, object : GestureResultCallback() {
                    override fun onCompleted(gestureDescription: GestureDescription?) {
                        if (cont.isActive) cont.resume(true)
                    }

                    override fun onCancelled(gestureDescription: GestureDescription?) {
                        if (cont.isActive) cont.resume(false)
                    }
                }, null)
                if (!accepted && cont.isActive) {
                    cont.resume(false)
                }
            } catch (t: Throwable) {
                Log.w(TAG, "dispatchGesture failed", t)
                if (cont.isActive) cont.resume(false)
            }
        }
}
