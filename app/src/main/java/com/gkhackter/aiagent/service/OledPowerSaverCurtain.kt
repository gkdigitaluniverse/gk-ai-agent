package com.gkhackter.aiagent.service

import android.graphics.PixelFormat
import android.view.WindowManager

/**
 * Immutable layout and appearance specification for the OLED #000000 Power-Saver Curtain
 * attached via [WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY].
 */
data class OledCurtainSpec(
    val colorHex: String = OLED_BLACK_HEX,
    val colorArgb: Int = OLED_BLACK_ARGB,
    val windowType: Int = WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
    val pixelFormat: Int = PixelFormat.OPAQUE,
    val screenBrightness: Float = MIN_SAFE_BRIGHTNESS,
    val isNotFocusable: Boolean = true,
    val isNotTouchModal: Boolean = true,
    val keepScreenOn: Boolean = true
) {
    fun toLayoutParams(): WindowManager.LayoutParams {
        var flags = WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
        if (isNotFocusable) flags = flags or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
        if (isNotTouchModal) flags = flags or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
        if (keepScreenOn) flags = flags or WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON

        return WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            windowType,
            flags,
            pixelFormat
        ).apply {
            screenBrightness = this@OledCurtainSpec.screenBrightness.coerceIn(MIN_SAFE_BRIGHTNESS, 1.0f)
        }
    }

    companion object {
        const val OLED_BLACK_HEX: String = "#000000"
        const val OLED_BLACK_ARGB: Int = 0xFF000000.toInt()
        const val MIN_SAFE_BRIGHTNESS: Float = 0.01f
    }
}

/**
 * Decision result for activating or keeping the OLED Power-Saver Curtain visible.
 */
data class OledCurtainGuardDecision(
    val allowCurtain: Boolean,
    val reason: String
)

/**
 * Safety state machine governing when the OLED #000000 Power-Saver Curtain
 * may be shown via TYPE_ACCESSIBILITY_OVERLAY and when it must immediately dismiss.
 */
class OledPowerSaverCurtainController(
    val spec: OledCurtainSpec = OledCurtainSpec(),
    private val protectedPackageKeywords: Set<String> = DEFAULT_PROTECTED_KEYWORDS
) {
    var isActive: Boolean = false
        private set

    var lastDismissReason: String? = null
        private set

    fun evaluateActivation(
        hasAccessibilityService: Boolean,
        isAutomationRunning: Boolean,
        isHitlActive: Boolean,
        foregroundPackage: String
    ): OledCurtainGuardDecision {
        if (!hasAccessibilityService) {
            return OledCurtainGuardDecision(false, "ACCESSIBILITY_OVERLAY_UNAVAILABLE")
        }
        if (isHitlActive) {
            return OledCurtainGuardDecision(false, "HITL_HANDOFF_ACTIVE")
        }
        if (!isAutomationRunning) {
            return OledCurtainGuardDecision(false, "NO_ACTIVE_AUTOMATION")
        }
        if (isProtectedPackage(foregroundPackage)) {
            return OledCurtainGuardDecision(false, "PROTECTED_APP_FOREGROUND")
        }
        return OledCurtainGuardDecision(true, "OLED_CURTAIN_SAFE")
    }

    fun tryActivate(
        hasAccessibilityService: Boolean,
        isAutomationRunning: Boolean,
        isHitlActive: Boolean,
        foregroundPackage: String
    ): OledCurtainGuardDecision {
        val decision = evaluateActivation(
            hasAccessibilityService = hasAccessibilityService,
            isAutomationRunning = isAutomationRunning,
            isHitlActive = isHitlActive,
            foregroundPackage = foregroundPackage
        )
        if (decision.allowCurtain) {
            isActive = true
            lastDismissReason = null
        } else if (isActive) {
            dismiss(decision.reason)
        }
        return decision
    }

    fun onForegroundChanged(foregroundPackage: String): Boolean {
        if (isActive && isProtectedPackage(foregroundPackage)) {
            dismiss("PROTECTED_APP_FOREGROUND")
            return true
        }
        return false
    }

    fun onUserEscapeGesture(): Boolean {
        if (!isActive) return false
        dismiss("USER_ESCAPE_GESTURE")
        return true
    }

    fun dismiss(reason: String) {
        isActive = false
        lastDismissReason = reason
    }

    fun isProtectedPackage(pkg: String): Boolean {
        if (pkg.isBlank()) return false
        val lower = pkg.lowercase()
        return protectedPackageKeywords.any { lower.contains(it) }
    }

    companion object {
        val DEFAULT_PROTECTED_KEYWORDS: Set<String> = setOf(
            "upi", "paytm", "phonepe", "paisa", "npci", "bhim",
            "bank", "sbi", "hdfc", "icici", "axis", "kotak",
            "authenticator", "password", "keyguard", "systemui"
        )
    }
}
