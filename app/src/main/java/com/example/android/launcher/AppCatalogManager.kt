package com.example.android.launcher

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.provider.Settings
import android.util.Log
import com.example.android.capabilities.AppCapabilityRegistry
import com.example.domain.models.AppInstallStatus
import com.example.domain.models.InstalledAppCapability
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext

data class AppInstallLookupResult(
    val query: String,
    val status: AppInstallStatus,
    val matchedApp: InstalledAppCapability? = null,
    val candidates: List<InstalledAppCapability> = emptyList(),
    val detailMessage: String
)

data class AppLaunchOutcome(
    val success: Boolean,
    val status: AppInstallStatus,
    val usedLaunchSender: Boolean = false,
    val detailMessage: String
)

data class PlayStoreRedirectOutcome(
    val success: Boolean,
    val channelUsed: String, // "play_store_app", "play_store_web", "google_search", "none"
    val targetUri: String,
    val message: String
)

data class AppManagementOutcome(
    val success: Boolean,
    val operation: String,
    val packageName: String?,
    val requiresUserAction: Boolean = false,
    val limitationNote: String? = null,
    val message: String
)

/**
 * Universal Android application discovery, fuzzy/package-alias matching, capability-adapter
 * discovery, explicit app-management operations, Play Store / official web redirection, and
 * dynamic install/uninstall cache manager supporting Android 11–15.
 */
class AppCatalogManager(
    private val context: Context,
    private val capabilityRegistry: AppCapabilityRegistry = AppCapabilityRegistry()
) {
    companion object {
        private const val TAG = "AppCatalogManager"
        private const val CACHE_TTL_MS = 90_000L

        /**
         * Well-known official package IDs for common apps including regional variants (e.g. TikTok).
         * Used both for universal detection and verified Play Store detail links.
         */
        val KNOWN_PACKAGE_VARIANTS: Map<String, List<String>> = mapOf(
            "tiktok" to listOf(
                "com.zhiliaoapp.musically",
                "com.ss.android.ugc.trill",
                "com.ss.android.ugc.aweme",
                "com.zhiliaoapp.musically.go",
                "com.ss.android.ugc.trill.go"
            ),
            "youtube" to listOf(
                "com.google.android.youtube",
                "com.google.android.apps.youtube.music"
            ),
            "whatsapp" to listOf(
                "com.whatsapp",
                "com.whatsapp.w4b"
            ),
            "telegram" to listOf(
                "org.telegram.messenger",
                "org.telegram.messenger.web",
                "org.thunderdog.challegram",
                "nekox.messenger"
            ),
            "instagram" to listOf(
                "com.instagram.android",
                "com.instagram.lite"
            ),
            "facebook" to listOf(
                "com.facebook.katana",
                "com.facebook.lite"
            ),
            "snapchat" to listOf("com.snapchat.android"),
            "chrome" to listOf("com.android.chrome"),
            "maps" to listOf("com.google.android.apps.maps"),
            "spotify" to listOf("com.spotify.music"),
            "play store" to listOf("com.android.vending"),
            "gallery" to listOf(
                "com.miui.gallery",
                "com.google.android.apps.photos",
                "com.sec.android.gallery3d"
            )
        )

        val LABEL_ALIAS_GROUPS: Map<String, List<String>> = mapOf(
            "yt" to listOf("youtube"),
            "youtube" to listOf("youtube"),
            "tiktok" to listOf("tiktok", "tik tok", "musically", "douyin", "tiktok lite"),
            "tik tok" to listOf("tiktok", "tik tok", "musically", "douyin"),
            "wa" to listOf("whatsapp", "whatsapp business"),
            "whatsapp" to listOf("whatsapp", "whatsapp business"),
            "tg" to listOf("telegram", "telegram x"),
            "telegram" to listOf("telegram", "telegram x"),
            "insta" to listOf("instagram", "instagram lite"),
            "instagram" to listOf("instagram", "instagram lite"),
            "fb" to listOf("facebook", "facebook lite"),
            "facebook" to listOf("facebook", "facebook lite"),
            "maps" to listOf("google maps", "maps"),
            "play store" to listOf("google play store", "play store"),
            "playstore" to listOf("google play store", "play store"),
            "browser" to listOf("chrome", "mi browser", "browser"),
            "files" to listOf("file manager", "files", "documents"),
            "gallery" to listOf("gallery", "photos", "miui.gallery", "album"),
            "my gallery" to listOf("gallery", "photos", "miui.gallery", "album"),
            "photos" to listOf("photos", "gallery"),
            "camera" to listOf("camera"),
            "calculator" to listOf("calculator"),
            "clock" to listOf("clock", "alarm"),
            "contacts" to listOf("contacts"),
            "messages" to listOf("messages", "mms"),
            "settings" to listOf("settings")
        )
    }

    private val pm: PackageManager = context.packageManager

    @Volatile
    private var cachedApps: List<InstalledAppCapability> = emptyList()

    @Volatile
    private var cachedSystemIncluded: Boolean = true

    @Volatile
    private var cachedAtMs: Long = 0L

    private val _appsFlow = MutableStateFlow<List<InstalledAppCapability>>(emptyList())
    val appsFlow: StateFlow<List<InstalledAppCapability>> = _appsFlow.asStateFlow()

    private val _latestInstalledApp = MutableStateFlow<InstalledAppCapability?>(null)
    val latestInstalledApp: StateFlow<InstalledAppCapability?> = _latestInstalledApp.asStateFlow()

    fun invalidateCache() {
        cachedAtMs = 0L
    }

    suspend fun onPackageLifecycleEvent(action: String, packageName: String?) {
        invalidateCache()
        val refreshed = discoverInstalledApps(includeSystemLaunchables = true, forceRefresh = true)
        if ((action == Intent.ACTION_PACKAGE_ADDED || action == Intent.ACTION_PACKAGE_REPLACED) && !packageName.isNullOrBlank()) {
            val found = refreshed.firstOrNull { it.packageName == packageName }
            if (found != null) {
                _latestInstalledApp.value = found
            }
        } else if (action == Intent.ACTION_PACKAGE_REMOVED && !packageName.isNullOrBlank()) {
            if (_latestInstalledApp.value?.packageName == packageName) {
                _latestInstalledApp.value = null
            }
        }
    }

    suspend fun discoverInstalledApps(
        includeSystemLaunchables: Boolean = true,
        forceRefresh: Boolean = false
    ): List<InstalledAppCapability> = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        if (!forceRefresh &&
            cachedApps.isNotEmpty() &&
            cachedSystemIncluded == includeSystemLaunchables &&
            (now - cachedAtMs) < CACHE_TTL_MS
        ) {
            return@withContext cachedApps
        }

        // 1. Launcher intent activities (primary user-facing entry points + activity class names)
        val launcherIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val resolvedLaunchers = queryActivitiesCompat(launcherIntent)
        val launchablePkgMap = mutableMapOf<String, String>()
        val launcherActivityMap = mutableMapOf<String, String>()
        for (ri in resolvedLaunchers) {
            val ai = ri.activityInfo ?: continue
            val pkg = ai.packageName ?: continue
            if (pkg == context.packageName) continue
            val label = runCatching { ri.loadLabel(pm)?.toString()?.trim() }.getOrNull().orEmpty()
            if (pkg !in launchablePkgMap || label.isNotEmpty()) {
                launchablePkgMap[pkg] = label
            }
            if (pkg !in launcherActivityMap && !ai.name.isNullOrBlank()) {
                launcherActivityMap[pkg] = ai.name
            }
        }

        // Batch-query capability intents once instead of per-package IPC calls
        val actionSearchPackages = queryPackagesSupporting(Intent.ACTION_SEARCH) +
            queryPackagesSupporting(Intent.ACTION_WEB_SEARCH)
        val mediaPlaySearchPackages = queryPackagesSupporting(MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH)
        val searchPackages = actionSearchPackages + mediaPlaySearchPackages
        val sendPackages = queryPackagesSupporting(Intent.ACTION_SEND)
        val viewPackages = queryPackagesSupporting(Intent.ACTION_VIEW)
        val browsableHttpsPackages = queryPackagesSupportingIntent(
            Intent(Intent.ACTION_VIEW, Uri.parse("https://example.com")).addCategory(Intent.CATEGORY_BROWSABLE)
        )
        val audioViewPackages = queryPackagesSupportingIntent(
            Intent(Intent.ACTION_VIEW).setType("audio/*")
        )
        val videoViewPackages = queryPackagesSupportingIntent(
            Intent(Intent.ACTION_VIEW).setType("video/*")
        )
        val geoViewPackages = queryPackagesSupportingIntent(
            Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=test"))
        )
        val marketViewPackages = queryPackagesSupportingIntent(
            Intent(Intent.ACTION_VIEW, Uri.parse("market://search?q=test"))
        )
        val smsPackages = queryPackagesSupportingIntent(
            Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:000"))
        )
        val mailPackages = queryPackagesSupportingIntent(
            Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:test@example.com"))
        )
        val documentOpenPackages = queryPackagesSupportingIntent(
            Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*")
        ) + queryPackagesSupportingIntent(
            Intent(Intent.ACTION_GET_CONTENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*")
        )

        // 2. Full installed packages scan including disabled / non-launcher / regional variants
        val allInstalledMap = linkedMapOf<String, ApplicationInfo>()
        runCatching {
            val installedList = getInstalledApplicationsCompat()
            for (info in installedList) {
                if (info.packageName != context.packageName) {
                    allInstalledMap[info.packageName] = info
                }
            }
        }.onFailure {
            Log.w(TAG, "getInstalledApplications failed, falling back to queryIntentActivities + direct probe", it)
        }

        // Add any launcher-resolved apps even if OEM filtered getInstalledApplications
        for (ri in resolvedLaunchers) {
            val ai = ri.activityInfo?.applicationInfo ?: continue
            if (ai.packageName != context.packageName) {
                allInstalledMap.putIfAbsent(ai.packageName, ai)
            }
        }

        // 3. Direct package probe for declared well-known packages (covers HyperOS / strict visibility edge cases)
        KNOWN_PACKAGE_VARIANTS.values.flatten().forEach { pkg ->
            if (pkg !in allInstalledMap) {
                getApplicationInfoCompat(pkg)?.let { ai ->
                    allInstalledMap[pkg] = ai
                }
            }
        }

        val results = mutableListOf<InstalledAppCapability>()
        for ((pkg, appInfo) in allInstalledMap) {
            val isSystem = (appInfo.flags and ApplicationInfo.FLAG_SYSTEM) != 0
            val isLaunchable = pkg in launchablePkgMap || pm.getLaunchIntentForPackage(pkg) != null
            val isEnabled = appInfo.enabled

            // Keep all launchable user/system apps, plus all non-system installed apps (even disabled or no-launcher)
            // plus any known curated apps so lookup can distinguish disabled vs no-launcher vs missing.
            val isKnownApp = KNOWN_PACKAGE_VARIANTS.values.any { pkg in it }
            if (!isLaunchable && isSystem && !isKnownApp) continue
            if (!includeSystemLaunchables && isSystem && !isKnownApp) continue

            val rawLabel = launchablePkgMap[pkg]?.takeIf { it.isNotBlank() }
                ?: runCatching { pm.getApplicationLabel(appInfo)?.toString()?.trim() }.getOrNull().orEmpty()
                ?: ""
            val label = rawLabel.ifBlank { inferFriendlyNameFromPackage(pkg) }

            val pkgInfo = getPackageInfoCompat(pkg)
            val searchSupported = pkg in searchPackages
            val mediaPlaySearchSupported = pkg in mediaPlaySearchPackages
            val mediaContentViewSupported = pkg in audioViewPackages || pkg in videoViewPackages
            val browsableSupported = pkg in browsableHttpsPackages
            val smsSupported = pkg in smsPackages
            val mailSupported = pkg in mailPackages
            val docOpenSupported = pkg in documentOpenPackages
            val sendSupported = pkg in sendPackages
            val viewSupported = pkg in viewPackages || browsableSupported || mediaContentViewSupported

            val schemes = buildList {
                if (browsableSupported) { add("https"); add("http") }
                if (pkg in geoViewPackages) add("geo")
                if (pkg in marketViewPackages) add("market")
                if (smsSupported) add("smsto")
                if (mailSupported) add("mailto")
            }

            val caps = buildList {
                if (isLaunchable && isEnabled) add("open")
                if (!isEnabled) add("disabled")
                if (isLaunchable && isEnabled) add("navigate")
                if (!isLaunchable) add("no_launcher")
                if (searchSupported) add("search")
                if (mediaPlaySearchSupported) add("media_play_search")
                if (mediaContentViewSupported) add("media_view")
                if (browsableSupported) add("browse_web")
                if (smsSupported) add("sms_compose")
                if (mailSupported) add("email_compose")
                if (docOpenSupported) add("document_open")
                if (sendSupported) add("share")
                if (viewSupported) add("view")
                add("scroll")
                add("tap")
            }

            val preliminary = InstalledAppCapability(
                packageName = pkg,
                appName = label,
                supportsSearchIntent = searchSupported,
                supportsViewIntent = viewSupported,
                supportsSendIntent = sendSupported,
                categoryHint = inferCategory(pkg, label),
                capabilities = caps,
                isLaunchable = isLaunchable,
                isEnabled = isEnabled,
                isSystemApp = isSystem,
                firstInstallTime = pkgInfo?.firstInstallTime ?: 0L,
                lastUpdateTime = pkgInfo?.lastUpdateTime ?: 0L,
                launcherActivity = launcherActivityMap[pkg],
                supportsBrowsableView = browsableSupported,
                supportsMediaPlaySearch = mediaPlaySearchSupported,
                supportsMediaContentView = mediaContentViewSupported,
                supportsMailTo = mailSupported,
                supportsSmsTo = smsSupported,
                supportsDocumentOpen = docOpenSupported,
                supportedSchemes = schemes
            )
            results.add(
                preliminary.copy(
                    discoveredAdapters = capabilityRegistry.resolveAdapterIds(preliminary)
                )
            )
        }

        val sorted = results.sortedWith(
            compareByDescending<InstalledAppCapability> { it.isLaunchable && it.isEnabled }
                .thenBy { it.appName.lowercase() }
        )
        cachedApps = sorted
        cachedSystemIncluded = includeSystemLaunchables
        cachedAtMs = System.currentTimeMillis()
        _appsFlow.value = sorted
        if (_latestInstalledApp.value == null) {
            _latestInstalledApp.value = sorted
                .filter { !it.isSystemApp && it.firstInstallTime > 0L }
                .maxByOrNull { it.firstInstallTime }
        }
        sorted
    }

    private fun queryActivitiesCompat(intent: Intent) =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.queryIntentActivities(intent, PackageManager.ResolveInfoFlags.of(0L))
        } else {
            @Suppress("DEPRECATION")
            pm.queryIntentActivities(intent, 0)
        }

    private fun getInstalledApplicationsCompat(): List<ApplicationInfo> {
        val flags = PackageManager.MATCH_DISABLED_COMPONENTS
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.getInstalledApplications(PackageManager.ApplicationInfoFlags.of(flags.toLong()))
        } else {
            @Suppress("DEPRECATION")
            pm.getInstalledApplications(flags)
        }
    }

    private fun getApplicationInfoCompat(packageName: String): ApplicationInfo? {
        return try {
            val flags = PackageManager.MATCH_DISABLED_COMPONENTS
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getApplicationInfo(packageName, PackageManager.ApplicationInfoFlags.of(flags.toLong()))
            } else {
                @Suppress("DEPRECATION")
                pm.getApplicationInfo(packageName, flags)
            }
        } catch (_: PackageManager.NameNotFoundException) {
            null
        } catch (_: Exception) {
            null
        }
    }

    private fun getPackageInfoCompat(packageName: String): PackageInfo? {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(0L))
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageInfo(packageName, 0)
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun inferFriendlyNameFromPackage(pkg: String): String {
        for ((friendly, pkgs) in KNOWN_PACKAGE_VARIANTS) {
            if (pkg in pkgs) {
                return friendly.replaceFirstChar { it.uppercase() }
            }
        }
        return pkg.substringAfterLast('.').replaceFirstChar { it.uppercase() }
    }

    private fun queryPackagesSupporting(action: String): Set<String> {
        return queryPackagesSupportingIntent(Intent(action))
    }

    private fun queryPackagesSupportingIntent(intent: Intent): Set<String> {
        return try {
            val matches = queryActivitiesCompat(intent)
            matches.mapNotNull { it.activityInfo?.packageName }.toSet()
        } catch (_: Exception) {
            emptySet()
        }
    }

    private fun inferCategory(pkg: String, label: String): String {
        val lower = "$pkg $label".lowercase()
        return when {
            "tiktok" in lower || "musically" in lower || "trill" in lower || "aweme" in lower -> "Social Video"
            "youtube" in lower || "vlc" in lower || "mxtech" in lower || "video" in lower -> "Video"
            "spotify" in lower || "music" in lower || "ytm" in lower || "audio" in lower -> "Music"
            "whatsapp" in lower || "telegram" in lower || "messaging" in lower || "signal" in lower || "instagram" in lower || "facebook" in lower -> "Messaging & Social"
            "chrome" in lower || "browser" in lower || "firefox" in lower || "googlequicksearchbox" in lower -> "Browser & Search"
            "maps" in lower -> "Navigation"
            "vending" in lower || "play store" in lower -> "App Store"
            "gallery" in lower || "photos" in lower || "camera" in lower -> "Media & Camera"
            "file" in lower || "documentsui" in lower || "download" in lower -> "Files & Downloads"
            else -> "General App"
        }
    }

    suspend fun findBestAppMatches(query: String): List<InstalledAppCapability> {
        val clean = normalizeAppToken(query)
        if (clean.isEmpty()) return emptyList()

        val rawLower = query.trim().lowercase()
        val candidateTerms = (LABEL_ALIAS_GROUPS[rawLower] ?: LABEL_ALIAS_GROUPS[clean] ?: listOf(rawLower, clean)).distinct()
        val knownPkgMatches = KNOWN_PACKAGE_VARIANTS[rawLower].orEmpty() +
            KNOWN_PACKAGE_VARIANTS[clean].orEmpty()

        val all = discoverInstalledApps(includeSystemLaunchables = true)

        return all.mapNotNull { app ->
            val nameLower = app.appName.lowercase()
            val nameNorm = normalizeAppToken(app.appName)
            val pkgLower = app.packageName.lowercase()

            var bestScore = 0
            if (pkgLower in knownPkgMatches) {
                bestScore = 115
            }

            for ((idx, term) in candidateTerms.withIndex()) {
                val termNorm = normalizeAppToken(term)
                val penalty = idx * 6
                val rawScore = when {
                    nameLower == term || nameNorm == termNorm || pkgLower == term -> 108
                    nameLower.startsWith(term) || nameNorm.startsWith(termNorm) -> 92
                    nameLower.contains(term) || (termNorm.length >= 3 && nameNorm.contains(termNorm)) -> 78
                    termNorm.length >= 3 && pkgLower.contains(termNorm) -> 70
                    term.split(" ").filter { it.length >= 2 }.let { tokens ->
                        tokens.isNotEmpty() && tokens.all { token -> nameLower.contains(token) }
                    } -> 60
                    else -> 0
                }
                if (rawScore > 0) {
                    bestScore = maxOf(bestScore, (rawScore - penalty).coerceAtLeast(15))
                }
            }
            if (bestScore > 0) {
                // Boost enabled + launchable variants over disabled/no-launcher ones
                val launchBoost = if (app.isLaunchable && app.isEnabled) 20 else if (app.isEnabled) 5 else 0
                (bestScore + launchBoost) to app
            } else null
        }.sortedByDescending { it.first }.map { it.second }
    }

    /**
     * Checks installed status with full distinction between Launchable, Installed-without-launcher,
     * Disabled, and Not Installed. Performs a direct PackageManager fallback check for well-known
     * packages before reporting Not Installed.
     */
    suspend fun lookupApp(query: String): AppInstallLookupResult {
        val matches = findBestAppMatches(query)
        val primary = matches.firstOrNull()
        if (primary != null) {
            return when {
                !primary.isEnabled -> AppInstallLookupResult(
                    query = query,
                    status = AppInstallStatus.DISABLED,
                    matchedApp = primary,
                    candidates = matches,
                    detailMessage = "${primary.appName} (${primary.packageName}) is installed on your device, but it is currently disabled in system settings."
                )
                !primary.isLaunchable -> AppInstallLookupResult(
                    query = query,
                    status = AppInstallStatus.INSTALLED_NO_LAUNCHER,
                    matchedApp = primary,
                    candidates = matches,
                    detailMessage = "${primary.appName} (${primary.packageName}) is installed, though it does not expose a standard home launcher screen."
                )
                else -> AppInstallLookupResult(
                    query = query,
                    status = AppInstallStatus.LAUNCHABLE,
                    matchedApp = primary,
                    candidates = matches,
                    detailMessage = "${primary.appName} (${primary.packageName}) is installed and ready to open."
                )
            }
        }

        // Direct fallback check via PackageManager for exact known package variants before declaring missing
        val cleanKey = normalizeAppToken(query)
        val knownPkgs = KNOWN_PACKAGE_VARIANTS[query.trim().lowercase()].orEmpty() +
            KNOWN_PACKAGE_VARIANTS[cleanKey].orEmpty()
        for (pkg in knownPkgs.distinct()) {
            val ai = withContext(Dispatchers.IO) { getApplicationInfoCompat(pkg) }
            if (ai != null) {
                invalidateCache()
                val refreshed = discoverInstalledApps(includeSystemLaunchables = true, forceRefresh = true)
                refreshed.firstOrNull { it.packageName == pkg }?.let { found ->
                    return AppInstallLookupResult(
                        query = query,
                        status = if (!found.isEnabled) AppInstallStatus.DISABLED
                        else if (!found.isLaunchable) AppInstallStatus.INSTALLED_NO_LAUNCHER
                        else AppInstallStatus.LAUNCHABLE,
                        matchedApp = found,
                        candidates = listOf(found),
                        detailMessage = "${found.appName} (${found.packageName}) was found on your device."
                    )
                }
            }
        }

        return AppInstallLookupResult(
            query = query,
            status = AppInstallStatus.NOT_INSTALLED,
            matchedApp = null,
            candidates = emptyList(),
            detailMessage = "\"$query\" is not installed on your device."
        )
    }

    fun launchPackage(packageName: String): Boolean {
        return launchPackageDetailed(packageName).success
    }

    fun launchPackageDetailed(packageName: String): AppLaunchOutcome {
        val ai = getApplicationInfoCompat(packageName)
        if (ai != null && !ai.enabled) {
            return AppLaunchOutcome(
                success = false,
                status = AppInstallStatus.DISABLED,
                detailMessage = "Package $packageName is installed but currently disabled."
            )
        }

        // Strategy 1: Standard getLaunchIntentForPackage
        val launchIntent = pm.getLaunchIntentForPackage(packageName)?.apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        }
        if (launchIntent != null) {
            try {
                context.startActivity(launchIntent)
                return AppLaunchOutcome(
                    success = true,
                    status = AppInstallStatus.LAUNCHABLE,
                    detailMessage = "Launched $packageName via launcher intent."
                )
            } catch (e: Exception) {
                Log.w(TAG, "getLaunchIntentForPackage startActivity failed for $packageName", e)
            }
        }

        // Strategy 2: Android 13+ getLaunchIntentSenderForPackage (reliable under background/visibility rules)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            try {
                val sender = pm.getLaunchIntentSenderForPackage(packageName)
                sender.sendIntent(context, 0, null, null, null)
                return AppLaunchOutcome(
                    success = true,
                    status = AppInstallStatus.LAUNCHABLE,
                    usedLaunchSender = true,
                    detailMessage = "Launched $packageName via PackageManager IntentSender."
                )
            } catch (e: Exception) {
                Log.w(TAG, "getLaunchIntentSenderForPackage failed for $packageName", e)
            }
        }

        // Strategy 3: Query any launcher activity inside target package explicitly
        try {
            val targeted = Intent(Intent.ACTION_MAIN).apply {
                addCategory(Intent.CATEGORY_LAUNCHER)
                setPackage(packageName)
            }
            val resolved = queryActivitiesCompat(targeted).firstOrNull()?.activityInfo
            if (resolved != null) {
                val explicit = Intent(Intent.ACTION_MAIN).apply {
                    addCategory(Intent.CATEGORY_LAUNCHER)
                    setClassName(resolved.packageName, resolved.name)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
                }
                context.startActivity(explicit)
                return AppLaunchOutcome(
                    success = true,
                    status = AppInstallStatus.LAUNCHABLE,
                    detailMessage = "Launched $packageName via resolved launcher activity."
                )
            }
        } catch (e: Exception) {
            Log.w(TAG, "Explicit launcher activity fallback failed for $packageName", e)
        }

        return if (ai != null) {
            AppLaunchOutcome(
                success = false,
                status = AppInstallStatus.INSTALLED_NO_LAUNCHER,
                detailMessage = "$packageName is installed, but has no launchable launcher activity."
            )
        } else {
            AppLaunchOutcome(
                success = false,
                status = AppInstallStatus.NOT_INSTALLED,
                detailMessage = "$packageName is not installed."
            )
        }
    }

    fun getRecentlyInstalledApps(limit: Int = 5): List<InstalledAppCapability> {
        return cachedApps
            .filter { !it.isSystemApp && it.isLaunchable }
            .sortedByDescending { maxOf(it.firstInstallTime, it.lastUpdateTime) }
            .take(limit)
    }

    /**
     * Redirects cleanly when an app is missing or user asks to download/install an app:
     * Priority 1: Google Play Store app (exact verified package ID or Play Store search)
     * Priority 2: Google Play Store website in browser
     * Priority 3: Official Google Web Search fallback
     * Never links to third-party APK sites and never triggers silent installation.
     */
    fun openPlayStoreOrWebFallback(
        appQuery: String,
        knownPackageId: String? = null
    ): PlayStoreRedirectOutcome {
        val cleanQuery = appQuery.trim().ifEmpty { "app" }
        val normalizedKey = normalizeAppToken(cleanQuery)
        val verifiedPkg = knownPackageId?.takeIf { it.contains('.') }
            ?: KNOWN_PACKAGE_VARIANTS[cleanQuery.lowercase()]?.firstOrNull()
            ?: KNOWN_PACKAGE_VARIANTS[normalizedKey]?.firstOrNull()

        val encodedQuery = Uri.encode(cleanQuery)
        val marketUri = if (verifiedPkg != null) {
            "market://details?id=$verifiedPkg"
        } else {
            "market://search?q=$encodedQuery&c=apps"
        }
        val playWebUrl = if (verifiedPkg != null) {
            "https://play.google.com/store/apps/details?id=$verifiedPkg"
        } else {
            "https://play.google.com/store/search?q=$encodedQuery&c=apps"
        }

        // Priority 1: Google Play Store native app
        try {
            val playIntent = Intent(Intent.ACTION_VIEW, Uri.parse(marketUri)).apply {
                setPackage("com.android.vending")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (playIntent.resolveActivity(pm) != null) {
                context.startActivity(playIntent)
                return PlayStoreRedirectOutcome(
                    success = true,
                    channelUsed = "play_store_app",
                    targetUri = marketUri,
                    message = "Opened Google Play Store listing for \"$cleanQuery\"."
                )
            }
        } catch (e: Exception) {
            Log.w(TAG, "Play Store native launch failed for $cleanQuery", e)
        }

        // Priority 2: Official Play Store HTTPS website via browser
        try {
            val webPlayIntent = Intent(Intent.ACTION_VIEW, Uri.parse(playWebUrl)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (webPlayIntent.resolveActivity(pm) != null) {
                context.startActivity(webPlayIntent)
                return PlayStoreRedirectOutcome(
                    success = true,
                    channelUsed = "play_store_web",
                    targetUri = playWebUrl,
                    message = "Google Play app isn't available; opened official Play Store page in browser for \"$cleanQuery\"."
                )
            }
        } catch (e: Exception) {
            Log.w(TAG, "Play Store web fallback failed for $cleanQuery", e)
        }

        // Priority 3: Official Google Web Search fallback
        val googleSearchUrl = "https://www.google.com/search?q=${Uri.encode("$cleanQuery official app google play")}"
        try {
            val searchIntent = Intent(Intent.ACTION_WEB_SEARCH).apply {
                putExtra("query", "$cleanQuery official app")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (searchIntent.resolveActivity(pm) != null) {
                context.startActivity(searchIntent)
                return PlayStoreRedirectOutcome(
                    success = true,
                    channelUsed = "google_search",
                    targetUri = googleSearchUrl,
                    message = "Opened Google Search for \"$cleanQuery official app\"."
                )
            }
            val browserSearch = Intent(Intent.ACTION_VIEW, Uri.parse(googleSearchUrl)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (browserSearch.resolveActivity(pm) != null) {
                context.startActivity(browserSearch)
                return PlayStoreRedirectOutcome(
                    success = true,
                    channelUsed = "google_search",
                    targetUri = googleSearchUrl,
                    message = "Opened official web search for \"$cleanQuery\"."
                )
            }
        } catch (e: Exception) {
            Log.w(TAG, "Google search fallback failed for $cleanQuery", e)
        }

        return PlayStoreRedirectOutcome(
            success = false,
            channelUsed = "none",
            targetUri = playWebUrl,
            message = "Could not open Google Play Store or a browser on this device. Search \"$cleanQuery\" on Play Store manually."
        )
    }

    /**
     * Dynamically resolves search/deep-link intents for ANY installed app based on its discovered
     * Android capabilities (ACTION_SEARCH, MEDIA_PLAY_FROM_SEARCH, geo/market/https deep links,
     * ACTION_WEB_SEARCH), without capping support to a hardcoded app list.
     * Returns false when no direct intent applies so callers fall back to Accessibility UI search.
     */
    fun tryOfficialAppSearchIntent(appQuery: String, searchQuery: String): Boolean {
        val cleanApp = appQuery.lowercase().trim()
        val rawQuery = searchQuery.trim()
        if (rawQuery.isEmpty()) return false
        val encoded = Uri.encode(rawQuery)
        val cachedMatch = findCachedMatchSync(cleanApp)

        return try {
            val candidates = mutableListOf<Intent>()

            // 1. Dynamically probe discovered capabilities on the matched package FIRST
            if (cachedMatch != null && cachedMatch.isEnabled) {
                val pkg = cachedMatch.packageName
                if (cachedMatch.supportsMediaPlaySearch) {
                    candidates.add(
                        Intent(MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH).apply {
                            setPackage(pkg)
                            putExtra(MediaStore.EXTRA_MEDIA_FOCUS, "vnd.android.cursor.item/*")
                            putExtra("query", rawQuery)
                        }
                    )
                }
                if (cachedMatch.supportsSearchIntent) {
                    candidates.add(
                        Intent(Intent.ACTION_SEARCH).apply {
                            setPackage(pkg)
                            putExtra("query", rawQuery)
                        }
                    )
                }
                if ("geo" in cachedMatch.supportedSchemes) {
                    candidates.add(
                        Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=$encoded")).apply {
                            setPackage(pkg)
                        }
                    )
                }
                if ("market" in cachedMatch.supportedSchemes) {
                    candidates.add(
                        Intent(Intent.ACTION_VIEW, Uri.parse("market://search?q=$encoded&c=apps")).apply {
                            setPackage(pkg)
                        }
                    )
                }
                if (cachedMatch.supportsBrowsableView) {
                    candidates.add(
                        Intent(Intent.ACTION_WEB_SEARCH).apply {
                            setPackage(pkg)
                            putExtra("query", rawQuery)
                        }
                    )
                }
            }

            // 2. Targeted official URI enhancements when known schema patterns resolve
            when {
                "youtube" in cleanApp -> {
                    candidates.add(
                        Intent(Intent.ACTION_SEARCH).apply {
                            setPackage("com.google.android.youtube")
                            putExtra("query", rawQuery)
                        }
                    )
                    candidates.add(
                        Intent(Intent.ACTION_VIEW, Uri.parse("https://www.youtube.com/results?search_query=$encoded")).apply {
                            setPackage("com.google.android.youtube")
                        }
                    )
                }
                "spotify" in cleanApp || "music" in cleanApp -> {
                    candidates.add(
                        Intent(MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH).apply {
                            putExtra(MediaStore.EXTRA_MEDIA_FOCUS, "vnd.android.cursor.item/*")
                            putExtra("query", rawQuery)
                        }
                    )
                }
                "maps" in cleanApp -> {
                    candidates.add(
                        Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=$encoded")).apply {
                            setPackage("com.google.android.apps.maps")
                        }
                    )
                }
                "play" in cleanApp -> {
                    candidates.add(
                        Intent(Intent.ACTION_VIEW, Uri.parse("market://search?q=$encoded&c=apps"))
                    )
                }
                "chrome" in cleanApp || "google" in cleanApp || "browser" in cleanApp -> {
                    candidates.add(
                        Intent(Intent.ACTION_WEB_SEARCH).apply { putExtra("query", rawQuery) }
                    )
                }
            }

            for (intent in candidates) {
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                if (intent.resolveActivity(pm) != null) {
                    context.startActivity(intent)
                    return true
                }
            }
            false
        } catch (e: Exception) {
            Log.w(TAG, "Dynamic search intent failed for $appQuery", e)
            false
        }
    }

    /**
     * Explicit App Management operations with strict non-root honesty:
     * Open != Back != Dismiss from Recents != Force Stop != Uninstall.
     */
    suspend fun executeAppManagement(
        operation: String,
        appQuery: String,
        explicitPackageName: String? = null
    ): AppManagementOutcome {
        val op = operation.trim().lowercase()
        val resolvedPkg = explicitPackageName?.takeIf { it.isNotBlank() }
            ?: lookupApp(appQuery).matchedApp?.packageName
        val displayLabel = cachedApps.firstOrNull { it.packageName == resolvedPkg }?.appName
            ?: appQuery.ifBlank { resolvedPkg ?: "app" }

        return when (op) {
            "open", "launch" -> {
                if (resolvedPkg == null) {
                    AppManagementOutcome(false, op, null, message = "\"$appQuery\" is not installed on your device.")
                } else {
                    val launch = launchPackageDetailed(resolvedPkg)
                    AppManagementOutcome(launch.success, op, resolvedPkg, message = launch.detailMessage)
                }
            }
            "app_info", "settings", "details" -> {
                if (resolvedPkg == null) {
                    AppManagementOutcome(false, op, null, message = "\"$appQuery\" is not installed on your device.")
                } else {
                    val ok = openAppInfoSettings(resolvedPkg)
                    AppManagementOutcome(
                        success = ok,
                        operation = op,
                        packageName = resolvedPkg,
                        message = if (ok) "Opened App Info settings for $displayLabel ($resolvedPkg)." else "Could not open App Info for $displayLabel."
                    )
                }
            }
            "uninstall", "delete", "remove" -> {
                if (resolvedPkg == null) {
                    AppManagementOutcome(false, op, null, message = "\"$appQuery\" is not installed on your device.")
                } else {
                    val ok = requestUninstallPackage(resolvedPkg)
                    AppManagementOutcome(
                        success = ok,
                        operation = op,
                        packageName = resolvedPkg,
                        requiresUserAction = true,
                        limitationNote = "Android requires your explicit confirmation in the system uninstall dialog.",
                        message = if (ok) "Opened Android uninstall confirmation for $displayLabel." else "Unable to launch uninstall dialog for $displayLabel."
                    )
                }
            }
            "force_stop", "kill" -> {
                val openedInfo = if (resolvedPkg != null) openAppInfoSettings(resolvedPkg) else false
                val note = explainForceStopLimitation(displayLabel)
                AppManagementOutcome(
                    success = false,
                    operation = op,
                    packageName = resolvedPkg,
                    requiresUserAction = true,
                    limitationNote = note,
                    message = if (openedInfo) "$note Opened App Info for $displayLabel so you can tap Force Stop directly." else note
                )
            }
            else -> AppManagementOutcome(
                success = false,
                operation = op,
                packageName = resolvedPkg,
                message = "Unsupported app management operation: $operation."
            )
        }
    }

    fun openAppInfoSettings(packageName: String): Boolean {
        return try {
            val intent = Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.parse("package:$packageName")
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
            true
        } catch (e: Exception) {
            Log.w(TAG, "Failed opening App Info for $packageName", e)
            false
        }
    }

    fun requestUninstallPackage(packageName: String): Boolean {
        return try {
            val intent = Intent(Intent.ACTION_DELETE, Uri.parse("package:$packageName")).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            true
        } catch (e: Exception) {
            Log.w(TAG, "Failed launching uninstall dialog for $packageName", e)
            false
        }
    }

    fun explainForceStopLimitation(appLabel: String): String {
        return "Android 14/15 prohibits non-rooted third-party apps from force-stopping $appLabel. Navigating away or dismissing from Recents is different from force-stopping."
    }

    private fun findCachedMatchSync(cleanQuery: String): InstalledAppCapability? {
        if (cleanQuery.isBlank() || cachedApps.isEmpty()) return null
        val norm = normalizeAppToken(cleanQuery)
        val knownPkgs = KNOWN_PACKAGE_VARIANTS[cleanQuery].orEmpty() + KNOWN_PACKAGE_VARIANTS[norm].orEmpty()
        return cachedApps.firstOrNull { app ->
            app.packageName.lowercase() in knownPkgs ||
                app.appName.lowercase() == cleanQuery ||
                normalizeAppToken(app.appName) == norm ||
                (norm.length >= 3 && app.packageName.lowercase().contains(norm))
        }
    }

    private fun normalizeAppToken(raw: String): String {
        return raw.lowercase().replace(Regex("[^a-z0-9]"), "")
    }
}
