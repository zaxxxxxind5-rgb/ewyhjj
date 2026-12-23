package com.example.android.capabilities

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log
import com.example.android.launcher.AppCatalogManager
import com.example.domain.models.InstalledAppCapability
import com.example.domain.models.ScreenObservationSnapshot
import java.net.URLEncoder

data class BrowserActionOutcome(
    val success: Boolean,
    val action: String,
    val normalizedUrl: String? = null,
    val browserUsed: String? = null,
    val userActionRequiredReason: String? = null,
    val message: String
)

/**
 * Dynamic web & browser automation helper.
 * - Discovers installed browsers via ACTION_VIEW https:// + CATEGORY_BROWSABLE.
 * - Validates and normalizes URLs strictly (rejecting javascript:/file:/content:/intent: schemes).
 * - Detects login, CAPTCHA, OTP/2FA, and payment checkout screens so automation pauses honestly
 *   for user control instead of attempting to bypass security checks.
 */
class BrowserAutomationManager(
    private val context: Context,
    private val appCatalog: AppCatalogManager
) {
    companion object {
        private const val TAG = "BrowserAutomation"

        private val BLOCKED_SCHEMES = listOf("javascript:", "file:", "content:", "intent:", "data:", "vbscript:")

        private val RESTRICTED_AUTH_SIGNALS = listOf(
            "verify you are human", "i'm not a robot", "recaptcha", "hcaptcha", "cloudflare",
            "enter password", "sign in to continue", "two-factor", "2-step verification",
            "one-time password", "enter otp", "security check"
        )

        private val PAYMENT_SIGNALS = listOf(
            "card number", "cvv", "expiry date", "complete payment", "pay now",
            "place your order", "checkout", "billing address"
        )
    }

    suspend fun discoverInstalledBrowsers(): List<InstalledAppCapability> {
        return appCatalog.discoverInstalledApps(includeSystemLaunchables = true).filter { app ->
            app.isEnabled && (app.supportsBrowsableView || "browser_adapter" in app.discoveredAdapters)
        }
    }

    fun normalizeAndValidateUrl(raw: String): String? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null
        val lower = trimmed.lowercase()
        if (BLOCKED_SCHEMES.any { lower.startsWith(it) }) {
            return null
        }
        val candidate = when {
            lower.startsWith("https://") || lower.startsWith("http://") -> trimmed
            trimmed.contains('.') && !trimmed.contains(' ') -> "https://$trimmed"
            else -> return null
        }
        return runCatching {
            val uri = Uri.parse(candidate)
            val scheme = uri.scheme?.lowercase()
            val host = uri.host
            if ((scheme == "https" || scheme == "http") && !host.isNullOrBlank()) {
                candidate
            } else {
                null
            }
        }.getOrNull()
    }

    fun buildSearchUrl(query: String, engineBaseUrl: String? = null): String {
        val encoded = URLEncoder.encode(query.trim(), "UTF-8")
        return if (!engineBaseUrl.isNullOrBlank() && normalizeAndValidateUrl(engineBaseUrl) != null) {
            val cleanBase = engineBaseUrl.trim()
            if ("{query}" in cleanBase) cleanBase.replace("{query}", encoded)
            else {
                val sep = if ("?" in cleanBase) "&" else "?"
                "$cleanBase${sep}q=$encoded"
            }
        } else {
            "https://www.google.com/search?q=$encoded"
        }
    }

    suspend fun openUrl(rawUrl: String, targetBrowserQuery: String? = null): BrowserActionOutcome {
        val validated = normalizeAndValidateUrl(rawUrl)
            ?: return BrowserActionOutcome(
                success = false,
                action = "open_url",
                message = "Refused invalid or unsafe URL: \"$rawUrl\". Only valid http/https links are opened."
            )

        val preferredBrowser = if (!targetBrowserQuery.isNullOrBlank()) {
            discoverInstalledBrowsers().firstOrNull {
                it.appName.contains(targetBrowserQuery, ignoreCase = true) ||
                    it.packageName.contains(targetBrowserQuery, ignoreCase = true)
            }
        } else null

        return try {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(validated)).apply {
                addCategory(Intent.CATEGORY_BROWSABLE)
                if (preferredBrowser != null) setPackage(preferredBrowser.packageName)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (intent.resolveActivity(context.packageManager) != null) {
                context.startActivity(intent)
                val label = preferredBrowser?.appName ?: "default browser"
                BrowserActionOutcome(
                    success = true,
                    action = "open_url",
                    normalizedUrl = validated,
                    browserUsed = label,
                    message = "Opened $validated in $label."
                )
            } else {
                // Retry without package restriction if requested browser disappeared
                val genericIntent = Intent(Intent.ACTION_VIEW, Uri.parse(validated)).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(genericIntent)
                BrowserActionOutcome(
                    success = true,
                    action = "open_url",
                    normalizedUrl = validated,
                    browserUsed = "system browser",
                    message = "Opened $validated in your system browser."
                )
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed opening URL $validated", e)
            BrowserActionOutcome(
                success = false,
                action = "open_url",
                normalizedUrl = validated,
                message = "No browser app could open $validated."
            )
        }
    }

    suspend fun searchInBrowser(query: String, targetBrowserQuery: String? = null): BrowserActionOutcome {
        val clean = query.trim()
        if (clean.isEmpty()) {
            return BrowserActionOutcome(
                success = false,
                action = "search",
                message = "Please specify what you want to search in the browser."
            )
        }
        val url = buildSearchUrl(clean)
        val res = openUrl(url, targetBrowserQuery)
        return res.copy(
            action = "search",
            message = if (res.success) "Searched \"$clean\" in ${res.browserUsed}." else res.message
        )
    }

    /**
     * Checks observed screen text to respect CAPTCHAs, logins, 2FA, and payment confirmations.
     */
    fun detectRestrictedPageSignals(snapshot: ScreenObservationSnapshot): String? {
        if (snapshot.isSensitivePaused) {
            return snapshot.sensitiveReason ?: "Sensitive screen detected"
        }
        val joined = snapshot.nodes.joinToString(" ") {
            listOfNotNull(it.text, it.contentDescription, it.hintText).joinToString(" ")
        }.lowercase()
        if (RESTRICTED_AUTH_SIGNALS.any { it in joined }) {
            return "Login, CAPTCHA, or security verification detected — please complete it directly on screen."
        }
        if (PAYMENT_SIGNALS.any { it in joined }) {
            return "Payment or checkout screen detected — please review and complete payment manually."
        }
        return null
    }
}
