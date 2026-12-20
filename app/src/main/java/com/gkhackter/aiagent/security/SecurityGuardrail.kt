package com.gkhackter.aiagent.security

enum class GuardrailOutcome {
    ALLOW,
    BLOCK_PACKAGE,
    PAUSE_SENSITIVE_ACTION,
    PAUSE_PASSWORD_FIELD,
    PAUSE_CAPTCHA_OR_OTP
}

data class GuardrailResult(
    val outcome: GuardrailOutcome,
    val reason: String
) {
    val isAllowed: Boolean get() = outcome == GuardrailOutcome.ALLOW
}

/**
 * Hardcoded, non-bypassable security layer inspired by OpenPhoneUse.
 * Blocks all UPI, Banking, Payment, SMS/OTP, Password Managers, and post-setup Settings access,
 * and pauses immediately on Captcha, OTP, Password fields, or destructive/database-delete commands.
 */
object SecurityGuardrail {

    private val BLOCKED_EXACT_PACKAGES: Set<String> = setOf(
        // Indian UPI & Payment Apps
        "com.phonepe.app",
        "com.google.android.apps.nbu.paisa.user",
        "net.one97.paytm",
        "in.org.npci.upiapp",
        "in.amazon.mShop.android.shopping",
        "com.dreamplug.androidapp", // CRED
        "com.mobikwik_new",
        "com.freecharge.android",
        "com.bharatpe.app",
        // Major Indian & Global Banking Apps
        "com.sbi.lotusintouch",
        "com.sbi.SBIFreedomPlus",
        "com.csam.icici.bank.imobile",
        "com.snapwork.hdfc",
        "com.axis.mobile",
        "com.kotak.bank",
        "com.bankofbaroda.mconnect",
        "com.Version1", // PNB One
        "com.paypal.android.p2pmobile",
        // SMS / OTP Apps
        "com.google.android.apps.messaging",
        "com.android.mms",
        "com.samsung.android.messaging",
        // Password Managers & Authenticators
        "com.x8bit.bitwarden",
        "com.agilebits.onepassword",
        "com.lastpass.lpandroid",
        "com.dashlane",
        "com.google.android.apps.authenticator2",
        "com.azure.authenticator",
        "com.authy.authy"
    )

    private val BLOCKED_PACKAGE_SUBSTRINGS: List<String> = listOf(
        ".bank", "banking", "upi", "wallet", "payment", "paytm", "phonepe",
        "authenticator", "keepass", "password", "1password", "bitwarden"
    )

    private val CAPTCHA_AND_OTP_KEYWORDS: List<String> = listOf(
        "captcha", "i am not a robot", "i'm not a robot", "verify you are human",
        "human verification", "recaptcha", "hcaptcha", "cloudflare turnstile",
        "enter otp", "one time password", "one-time password", "verification code",
        "ओटीपी", "वेरिफ़िकेशन कोड", "कैप्चा"
    )

    private val DESTRUCTIVE_AND_FINANCIAL_KEYWORDS: List<String> = listOf(
        "pay now", "send money", "upi pin", "enter mpin", "transfer funds",
        "bank transfer", "confirm payment", "proceed to pay", "debit card",
        "credit card", "cvv", "net banking",
        "drop table", "drop database", "truncate table", "delete database",
        "delete all records", "rm -rf", "factory reset", "erase all data",
        "format device", "delete account", "permanently delete",
        "भुगतान करें", "पैसे भेजें", "डेटाबेस डिलीट", "खाता हटाएँ"
    )

    fun isPackageBlocked(packageName: String?, setupCompleted: Boolean): Boolean {
        if (packageName.isNullOrBlank()) return false
        val pkg = packageName.lowercase()
        if (setupCompleted && (pkg == "com.android.settings" || pkg == "com.miui.securitycenter")) {
            return true
        }
        if (BLOCKED_EXACT_PACKAGES.any { it.equals(pkg, ignoreCase = true) }) {
            return true
        }
        return BLOCKED_PACKAGE_SUBSTRINGS.any { pkg.contains(it) }
    }

    fun evaluateScreenAndAction(
        packageName: String?,
        visibleText: String,
        isPasswordField: Boolean = false,
        isFlagSecure: Boolean = false,
        setupCompleted: Boolean = true
    ): GuardrailResult {
        if (isPackageBlocked(packageName, setupCompleted)) {
            return GuardrailResult(
                GuardrailOutcome.BLOCK_PACKAGE,
                "सुरक्षा ब्लॉकलिस्ट: $packageName पर ऑटोमेशन स्थायी रूप से बंद है।"
            )
        }
        if (isPasswordField || isFlagSecure) {
            return GuardrailResult(
                GuardrailOutcome.PAUSE_PASSWORD_FIELD,
                "पासवर्ड या सुरक्षित स्क्रीन (FLAG_SECURE) मिली — सुरक्षित विराम।"
            )
        }
        val lower = visibleText.lowercase()
        val matchedCaptcha = CAPTCHA_AND_OTP_KEYWORDS.firstOrNull { lower.contains(it) }
        if (matchedCaptcha != null) {
            return GuardrailResult(
                GuardrailOutcome.PAUSE_CAPTCHA_OR_OTP,
                "Captcha/OTP सत्यापन ('$matchedCaptcha') मिला — यूज़र की प्रतीक्षा।"
            )
        }
        val matchedDestructive = DESTRUCTIVE_AND_FINANCIAL_KEYWORDS.firstOrNull { lower.contains(it) }
        if (matchedDestructive != null) {
            return GuardrailResult(
                GuardrailOutcome.PAUSE_SENSITIVE_ACTION,
                "संवेदनशील या विनाशकारी क्रिया ('$matchedDestructive') रोकी गई — सुरक्षित विराम।"
            )
        }
        return GuardrailResult(GuardrailOutcome.ALLOW, "सुरक्षित")
    }
}
