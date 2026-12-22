package com.gkhackter.aiagent.service

import android.view.WindowManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WakeBridgeAndOledCurtainTest {

    @Test
    fun `unlocked device proceeds immediately without dismiss`() {
        val decision = WakeBridgePolicy.evaluateWakeState(
            isKeyguardLocked = false,
            isKeyguardSecure = false,
            isDeviceLocked = false
        )
        assertEquals(WakeBridgeOutcome.WAKE_ALREADY_UNLOCKED, decision.outcome)
        assertFalse(decision.shouldRequestDismiss)
        assertFalse(decision.shouldDeferTask)
    }

    @Test
    fun `non-secure swipe lock allows official requestDismissKeyguard`() {
        val decision = WakeBridgePolicy.evaluateWakeState(
            isKeyguardLocked = true,
            isKeyguardSecure = false,
            isDeviceLocked = false
        )
        assertEquals(WakeBridgeOutcome.DISMISS_NON_SECURE_LOCK, decision.outcome)
        assertTrue(decision.shouldRequestDismiss)
        assertFalse(decision.shouldDeferTask)
    }

    @Test
    fun `secure PIN or biometric lock cleanly defers with DEVICE_LOCKED_SECURE`() {
        val decision = WakeBridgePolicy.evaluateWakeState(
            isKeyguardLocked = true,
            isKeyguardSecure = true,
            isDeviceLocked = true
        )
        assertEquals(WakeBridgeOutcome.DEVICE_LOCKED_SECURE, decision.outcome)
        assertFalse(decision.shouldRequestDismiss)
        assertTrue(decision.shouldDeferTask)
        assertEquals("SECURE_KEYGUARD_PRESENT_DEFER", decision.reason)
    }

    @Test
    fun `OLED curtain spec uses pure black #000000 and TYPE_ACCESSIBILITY_OVERLAY`() {
        val spec = OledCurtainSpec()
        assertEquals("#000000", spec.colorHex)
        assertEquals(0xFF000000.toInt(), spec.colorArgb)
        assertEquals(WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY, spec.windowType)
        assertTrue(spec.screenBrightness in 0.01f..0.05f)
        assertTrue(spec.isNotFocusable)
        assertTrue(spec.keepScreenOn)
    }

    @Test
    fun `OLED curtain refuses banking UPI apps and auto-dismisses on foreground switch`() {
        val controller = OledPowerSaverCurtainController()

        val blocked = controller.tryActivate(
            hasAccessibilityService = true,
            isAutomationRunning = true,
            isHitlActive = false,
            foregroundPackage = "com.google.android.apps.nbu.paisa.user"
        )
        assertFalse(blocked.allowCurtain)
        assertEquals("PROTECTED_APP_FOREGROUND", blocked.reason)
        assertFalse(controller.isActive)

        val allowed = controller.tryActivate(
            hasAccessibilityService = true,
            isAutomationRunning = true,
            isHitlActive = false,
            foregroundPackage = "com.example.reader"
        )
        assertTrue(allowed.allowCurtain)
        assertTrue(controller.isActive)

        // Switching to a UPI/bank app must auto-dismiss immediately
        val autoDismissed = controller.onForegroundChanged("com.phonepe.app")
        assertTrue(autoDismissed)
        assertFalse(controller.isActive)
        assertEquals("PROTECTED_APP_FOREGROUND", controller.lastDismissReason)
    }

    @Test
    fun `OLED curtain refuses activation during HITL handoff and allows user escape gesture`() {
        val controller = OledPowerSaverCurtainController()

        val hitlBlocked = controller.tryActivate(
            hasAccessibilityService = true,
            isAutomationRunning = true,
            isHitlActive = true,
            foregroundPackage = "com.example.reader"
        )
        assertFalse(hitlBlocked.allowCurtain)
        assertEquals("HITL_HANDOFF_ACTIVE", hitlBlocked.reason)

        controller.tryActivate(
            hasAccessibilityService = true,
            isAutomationRunning = true,
            isHitlActive = false,
            foregroundPackage = "com.example.reader"
        )
        assertTrue(controller.isActive)
        assertTrue(controller.onUserEscapeGesture())
        assertFalse(controller.isActive)
        assertEquals("USER_ESCAPE_GESTURE", controller.lastDismissReason)
    }
}
