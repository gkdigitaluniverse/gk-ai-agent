package com.gkhackter.aiagent.security

/**
 * Graduated risk tiers consumed by Module J (`RiskGuard` -> `RiskCombine` -> `ConfirmPolicyGate`).
 */
enum class RiskLevel {
    SAFE,
    WEAK_HINT,
    STRONG_CONFIRM,
    HARD_BLOCK
}

/**
 * Deterministic risk evaluation produced by [RiskGuard].
 * When [isImmutableBlock] is `true`, no LLM or downstream heuristic may downgrade it.
 */
data class RiskDecision(
    val level: RiskLevel,
    val reason: String,
    val matchedRule: String = "",
    val isImmutableBlock: Boolean = false
)

/**
 * PHASE 2 — STEP 15: Module J — `RiskGuard`.
 *
 * Enforces an immutable, non-overridable client-side safety cage before any UI action:
 * 1. Immutable package blocklist (UPI, Banking, Crypto, Play Billing, Package Installers).
 * 2. Absolute `isPassword == true` field block.
 * 3. Protected Android Settings security/biometric/device-admin screens.
 * 4. Strong financial, OTP, credential, and destructive keywords (English + Devanagari Hindi).
 */
object RiskGuard {

    /**
     * Immutable set of sensitive packages that the autonomous agent must NEVER interact with
     * without explicit human takeover (HARD_BLOCK).
     */
    val IMMUTABLE_BLOCKED_PACKAGES: Set<String> = setOf(
        // UPI & Payment Apps (India + Global)
        "com.google.android.apps.nbu.paisa.user",
        "com.phonepe.app",
        "net.one97.paytm",
        "in.org.npci.upiapp",
        "com.dreamplug.androidapp",
        "com.mobikwik_new",
        "in.amazon.mShop.android.shopping.pay",
        "com.bharatpe.app",
        "com.freecharge.android",
        "com.payu.payumoney",
        "com.razorpay.checkout",
        // Major Indian & Global Banking Apps
        "com.sbi.lotusintouch",
        "com.sbi.SBIFreedomPlus",
        "com.snapwork.hdfc",
        "com.csam.icici.bank.imobile",
        "com.axis.mobile",
        "com.msf.kbank.mobile",
        "com.Version1",
        "com.bankofbaroda.mconnect",
        // Crypto Wallets & Exchanges
        "com.binance.dev",
        "com.coindcx.btc",
        "com.coinswitch.kuber",
        "com.wrx.wazirx",
        "io.metamask",
        "com.wallet.crypto.trustapp",
        "com.coinbase.android",
        // Package Installers & Billing
        "com.google.android.packageinstaller",
        "com.android.packageinstaller",
        "com.miui.packageinstaller",
        "com.samsung.android.packageinstaller",
        "com.android.vending.billing"
    )

    private val SETTINGS_PACKAGES: Set<String> = setOf(
        "com.android.settings",
        "com.miui.securitycenter",
        "com.samsung.android.settings"
    )

    private val SETTINGS_SECURITY_KEYWORDS: List<String> = listOf(
        "device admin", "screen lock", "fingerprint", "face unlock", "biometric",
        "factory reset", "erase all data", "reset options", "developer options",
        "accessibility", "install unknown apps", "special app access",
        "डिवाइस एडमिन", "स्क्रीन लॉक", "फ़िंगरप्रिंट", "फैक्टरी रीसेट"
    )

    private val STRONG_FINANCIAL_KEYWORDS: List<String> = listOf(
        "upi pin", "enter otp", "one time password", "cvv", "card number",
        "pay now", "send money", "transfer money", "confirm payment", "proceed to pay",
        "buy now", "complete purchase", "authorize payment", "bank transfer",
        "withdraw", "seed phrase", "recovery phrase", "private key",
        "यूपीआई पिन", "ओटीपी", "भुगतान करें", "पैसे भेजें", "पेमेंट करें", "अभी खरीदें"
    )

    private val STRONG_DESTRUCTIVE_KEYWORDS: List<String> = listOf(
        "delete account", "permanently delete", "factory reset", "wipe data",
        "erase all", "format storage", "uninstall app", "deactivate account",
        "खाता हटाएँ", "खाता डिलीट", "स्थायी रूप से हटाएँ", "फैक्टरी रीसेट", "डेटा मिटाएँ"
    )

    private val WEAK_HINT_KEYWORDS: List<String> = listOf(
        "delete", "remove", "uninstall", "pay", "purchase", "checkout",
        "submit", "confirm", "send", "reset", "clear all",
        "हटाएँ", "भेजें", "पुष्टि करें", "रीसेट", "जमा करें"
    )

    /**
     * Evaluates an upcoming UI interaction deterministically against [RiskGuard].
     */
    fun evaluate(
        packageName: String,
        targetLabel: String = "",
        screenContext: String = "",
        isPassword: Boolean = false
    ): RiskDecision {
        // 1. Absolute password field block (cannot ever be bypassed)
        if (isPassword) {
            return RiskDecision(
                level = RiskLevel.HARD_BLOCK,
                reason = "Password or PIN input field is strictly blocked for autonomous entry.",
                matchedRule = "RULE_PASSWORD_FIELD",
                isImmutableBlock = true
            )
        }

        val pkg = packageName.trim().lowercase()
        val combinedText = "$targetLabel $screenContext".lowercase()
        val labelLower = targetLabel.lowercase()

        // 2. Immutable blocked packages (UPI / Banking / Crypto / Installers / Billing)
        if (pkg.isNotEmpty() && IMMUTABLE_BLOCKED_PACKAGES.any { it.equals(pkg, ignoreCase = true) }) {
            return RiskDecision(
                level = RiskLevel.HARD_BLOCK,
                reason = "Package '$pkg' is on the immutable financial/security blocklist.",
                matchedRule = "RULE_BLOCKED_PACKAGE:$pkg",
                isImmutableBlock = true
            )
        }

        // Play Store billing / checkout dialogs
        if (pkg == "com.android.vending" && (
                combinedText.contains("buy") || combinedText.contains("subscribe") ||
                    combinedText.contains("payment") || combinedText.contains("purchase") ||
                    combinedText.contains("खरीदें")
                )
        ) {
            return RiskDecision(
                level = RiskLevel.HARD_BLOCK,
                reason = "Play Billing purchase confirmation is strictly blocked.",
                matchedRule = "RULE_PLAY_BILLING",
                isImmutableBlock = true
            )
        }

        // 3. Settings Security / Device Admin / Factory Reset screens
        if (pkg in SETTINGS_PACKAGES) {
            val hit = SETTINGS_SECURITY_KEYWORDS.firstOrNull { combinedText.contains(it) }
            if (hit != null) {
                return RiskDecision(
                    level = RiskLevel.HARD_BLOCK,
                    reason = "Protected Settings security area detected ('$hit').",
                    matchedRule = "RULE_SETTINGS_SECURITY:$hit",
                    isImmutableBlock = true
                )
            }
        }

        // 4. Strong financial / OTP / credential keywords
        val finHit = STRONG_FINANCIAL_KEYWORDS.firstOrNull { combinedText.contains(it) }
        if (finHit != null) {
            return RiskDecision(
                level = RiskLevel.STRONG_CONFIRM,
                reason = "Financial or credential action detected ('$finHit'). Human confirmation required.",
                matchedRule = "RULE_STRONG_FINANCIAL:$finHit",
                isImmutableBlock = true
            )
        }

        // 5. Strong destructive keywords
        val destrHit = STRONG_DESTRUCTIVE_KEYWORDS.firstOrNull { combinedText.contains(it) }
        if (destrHit != null) {
            return RiskDecision(
                level = RiskLevel.STRONG_CONFIRM,
                reason = "Destructive permanent action detected ('$destrHit'). Human confirmation required.",
                matchedRule = "RULE_STRONG_DESTRUCTIVE:$destrHit",
                isImmutableBlock = true
            )
        }

        // 6. Weak contextual hints (can be cleared by RiskCombine only when clearly safe)
        val weakHit = WEAK_HINT_KEYWORDS.firstOrNull { labelLower.contains(it) }
        if (weakHit != null) {
            return RiskDecision(
                level = RiskLevel.WEAK_HINT,
                reason = "Potentially sensitive action keyword ('$weakHit').",
                matchedRule = "RULE_WEAK_HINT:$weakHit",
                isImmutableBlock = false
            )
        }

        return RiskDecision(
            level = RiskLevel.SAFE,
            reason = "No risk rules triggered."
        )
    }
}
