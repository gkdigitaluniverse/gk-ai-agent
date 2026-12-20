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
    val reason: String,
    val isUserOverridable: Boolean = false
) {
    val isAllowed: Boolean get() = outcome == GuardrailOutcome.ALLOW
}

/**
 * Smart Security Guardrail (GK v4.2):
 * - OTP & Captcha are STRICTLY NON-BYPASSABLE (never auto-filled even on user override).
 * - Sensitive data (API keys, password fields, banking/payment, destructive actions):
 *   First pauses politely ("यहाँ आपकी गोपनीय जानकारी है, कृपया आप खुद कर लें।").
 *   Proceeds ONLY if the user explicitly grants a temporary override
 *   ("मेरे पास टाइम नहीं है, तुम ही कर दो").
 * - Normal apps (YouTube, Instagram, ChatGPT, Chrome, etc.) execute seamlessly without nags.
 */
object SecurityGuardrail {

    const val POLITE_SENSITIVE_PAUSE_PROMPT =
        "यहाँ आपकी गोपनीय जानकारी है, कृपया आप खुद कर लें। (अगर समय नहीं है तो बोलें: 'मेरे पास टाइम नहीं है, तुम ही कर दो')"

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
        // SMS / OTP Apps (Strictly non-overridable)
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

    private val NON_OVERRIDABLE_SMS_OTP_PACKAGES: Set<String> = setOf(
        "com.google.android.apps.messaging",
        "com.android.mms",
        "com.samsung.android.messaging",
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

    private val EXPLICIT_OVERRIDE_PHRASES: List<String> = listOf(
        "मेरे पास टाइम नहीं है",
        "मेरे पास समय नहीं है",
        "तुम ही कर दो",
        "तुम कर दो",
        "खुद कर दो",
        "time nahi hai",
        "time nhi hai",
        "tum hi kar do",
        "tum kar do",
        "aap hi kar do",
        "do it yourself",
        "go ahead and do it"
    )

    /**
     * Returns true ONLY when the user explicitly authorizes GK to handle a paused non-OTP sensitive step.
     */
    fun detectUserSensitiveOverride(userText: String): Boolean {
        val lower = userText.trim().lowercase()
        if (lower.isEmpty()) return false
        return EXPLICIT_OVERRIDE_PHRASES.any { lower.contains(it.lowercase()) }
    }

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
        setupCompleted: Boolean = true,
        sensitiveOverrideActive: Boolean = false
    ): GuardrailResult {
        val lowerPkg = packageName?.lowercase().orEmpty()

        // 1. OTP / Captcha / SMS / Authenticator are ALWAYS blocked — NEVER bypassable!
        if (lowerPkg.isNotEmpty() && NON_OVERRIDABLE_SMS_OTP_PACKAGES.any { it.equals(lowerPkg, ignoreCase = true) }) {
            return GuardrailResult(
                GuardrailOutcome.BLOCK_PACKAGE,
                "सुरक्षा ब्लॉकलिस्ट: OTP/SMS ऐप ($packageName) पर ऑटोमेशन स्थायी रूप से बंद है।",
                isUserOverridable = false
            )
        }
        val lowerText = visibleText.lowercase()
        val matchedCaptcha = CAPTCHA_AND_OTP_KEYWORDS.firstOrNull { lowerText.contains(it) }
        if (matchedCaptcha != null) {
            return GuardrailResult(
                GuardrailOutcome.PAUSE_CAPTCHA_OR_OTP,
                "OTP/Captcha सत्यापन ('$matchedCaptcha') मिला — सुरक्षा नियम के अनुसार OTP कभी ऑटो-फ़िल नहीं होगा।",
                isUserOverridable = false
            )
        }

        // 2. Blocked sensitive packages (banking / password managers / post-setup Settings)
        if (isPackageBlocked(packageName, setupCompleted)) {
            if (sensitiveOverrideActive && !lowerPkg.contains("authenticator")) {
                return GuardrailResult(GuardrailOutcome.ALLOW, "यूज़र की स्पष्ट अनुमति से अस्थायी रूप से अनुमत")
            }
            return GuardrailResult(
                GuardrailOutcome.BLOCK_PACKAGE,
                "सुरक्षा ब्लॉकलिस्ट: $packageName पर ऑटोमेशन रोका गया। $POLITE_SENSITIVE_PAUSE_PROMPT",
                isUserOverridable = true
            )
        }

        // 3. Password / FLAG_SECURE fields
        if (isPasswordField || isFlagSecure) {
            if (sensitiveOverrideActive) {
                return GuardrailResult(GuardrailOutcome.ALLOW, "यूज़र की स्पष्ट अनुमति से लॉगिन/पासवर्ड चरण अनुमत")
            }
            return GuardrailResult(
                GuardrailOutcome.PAUSE_PASSWORD_FIELD,
                "पासवर्ड या सुरक्षित स्क्रीन मिली — $POLITE_SENSITIVE_PAUSE_PROMPT",
                isUserOverridable = true
            )
        }

        // 4. Sensitive financial / destructive actions
        val matchedDestructive = DESTRUCTIVE_AND_FINANCIAL_KEYWORDS.firstOrNull { lowerText.contains(it) }
        if (matchedDestructive != null) {
            if (sensitiveOverrideActive) {
                return GuardrailResult(GuardrailOutcome.ALLOW, "यूज़र की स्पष्ट अनुमति से संवेदनशील क्रिया अनुमत")
            }
            return GuardrailResult(
                GuardrailOutcome.PAUSE_SENSITIVE_ACTION,
                "संवेदनशील क्रिया ('$matchedDestructive') मिली — $POLITE_SENSITIVE_PAUSE_PROMPT",
                isUserOverridable = true
            )
        }

        return GuardrailResult(GuardrailOutcome.ALLOW, "सुरक्षित")
    }
}
