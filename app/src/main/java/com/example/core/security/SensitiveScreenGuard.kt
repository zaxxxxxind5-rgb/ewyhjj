package com.example.core.security

/**
 * Guards against reading, capturing, or storing sensitive UI content such as passwords,
 * PINs, OTPs, banking applications, and payment authorization screens.
 */
object SensitiveScreenGuard {

    data class SensitivityCheckResult(
        val isSensitive: Boolean,
        val reason: String? = null
    )

    private val sensitivePackageTokens = listOf(
        "bank", "wallet", "paypal", "paytm", "easypaisa", "jazzcash", "sadapay", "nayapay",
        "hbl", "meezan", "alfalah", "ubl", "mcb", "faysal", "binance", "coinbase",
        "authenticator", "1password", "bitwarden", "lastpass", "keepass", "venmo", "stripe",
        "com.google.android.apps.walletnfcrel", "com.android.settings.password"
    )

    private val sensitiveTextTokens = listOf(
        "enter password", "current password", "new password", "confirm password",
        "enter pin", "enter your pin", "mpin", "tpin", "cvv", "card number",
        "one-time password", "verification code", "2fa code", "otp code",
        "biometric", "fingerprint required", "authorize payment", "confirm payment",
        "bank account", "iban", "routing number", "secret recovery phrase", "seed phrase"
    )

    fun evaluate(
        packageName: String?,
        visibleTexts: List<String>,
        hasPasswordNode: Boolean,
        isSecureWindowFlagDetected: Boolean = false
    ): SensitivityCheckResult {
        if (isSecureWindowFlagDetected) {
            return SensitivityCheckResult(true, "Window marked FLAG_SECURE by system")
        }
        if (hasPasswordNode) {
            return SensitivityCheckResult(true, "Password or masked credential field detected")
        }
        val pkgLower = packageName.orEmpty().lowercase()
        val matchedPkg = sensitivePackageTokens.firstOrNull { pkgLower.contains(it) }
        if (matchedPkg != null) {
            return SensitivityCheckResult(true, "Protected financial/auth app ($matchedPkg)")
        }
        val combinedText = visibleTexts.joinToString(" ").lowercase()
        val matchedKeyword = sensitiveTextTokens.firstOrNull { combinedText.contains(it) }
        if (matchedKeyword != null) {
            return SensitivityCheckResult(true, "Sensitive screen context ($matchedKeyword)")
        }
        return SensitivityCheckResult(false, null)
    }

    fun isHighRiskUserIntent(userIntent: String): Boolean {
        val lower = userIntent.lowercase()
        val highRiskTokens = listOf(
            "send money", "transfer money", "pay ", "payment", "purchase", "buy ",
            "checkout", "delete all", "erase ", "factory reset", "format ",
            "change password", "disable lock", "post publicly", "publish ",
            "paise bhejo", "payment karo", "khareed", "delete kar do"
        )
        return highRiskTokens.any { lower.contains(it) }
    }
}
