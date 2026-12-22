package com.gkhackter.aiagent.service

/**
 * Result of inspecting the Android Keyguard before waking or dismissing the lock screen.
 */
enum class WakeBridgeOutcome {
    /** Device is already unlocked; task can proceed immediately. */
    WAKE_ALREADY_UNLOCKED,

    /** Lock screen is non-secure (Swipe/None); safe to call requestDismissKeyguard(). */
    DISMISS_NON_SECURE_LOCK,

    /**
     * Device is secured with PIN/Pattern/Password/Biometric.
     * Never attempts to bypass authentication; defers the task cleanly.
     */
    DEVICE_LOCKED_SECURE
}

/**
 * Structured decision returned by [WakeBridgePolicy.evaluateWakeState].
 */
data class WakeBridgeDecision(
    val outcome: WakeBridgeOutcome,
    val shouldRequestDismiss: Boolean,
    val shouldDeferTask: Boolean,
    val reason: String
)

/**
 * Pure policy engine for [WakeBridgeActivity] lock-screen wake and safe defer semantics.
 */
object WakeBridgePolicy {

    const val ACTION_DEFERRED_SECURE = "com.gkhackter.aiagent.action.WAKE_DEFERRED_SECURE"
    const val EXTRA_OUTCOME = "wake_bridge_outcome"
    const val EXTRA_REASON = "wake_bridge_reason"

    fun evaluateWakeState(
        isKeyguardLocked: Boolean,
        isKeyguardSecure: Boolean,
        isDeviceLocked: Boolean
    ): WakeBridgeDecision {
        return when {
            !isKeyguardLocked && !isDeviceLocked -> WakeBridgeDecision(
                outcome = WakeBridgeOutcome.WAKE_ALREADY_UNLOCKED,
                shouldRequestDismiss = false,
                shouldDeferTask = false,
                reason = "DEVICE_UNLOCKED"
            )

            isKeyguardSecure || isDeviceLocked -> WakeBridgeDecision(
                outcome = WakeBridgeOutcome.DEVICE_LOCKED_SECURE,
                shouldRequestDismiss = false,
                shouldDeferTask = true,
                reason = "SECURE_KEYGUARD_PRESENT_DEFER"
            )

            else -> WakeBridgeDecision(
                outcome = WakeBridgeOutcome.DISMISS_NON_SECURE_LOCK,
                shouldRequestDismiss = true,
                shouldDeferTask = false,
                reason = "NON_SECURE_LOCK_DISMISS_ALLOWED"
            )
        }
    }

    /**
     * Determines whether a deferred task may retry after a dismiss callback completes.
     */
    fun canProceedAfterCallback(
        succeeded: Boolean,
        isStillSecureLocked: Boolean
    ): Boolean = succeeded && !isStillSecureLocked
}
