package com.gkhackter.aiagent

import android.view.WindowManager
import com.gkhackter.aiagent.controller.KillSwitchColorState
import com.gkhackter.aiagent.controller.OverlayController
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * PHASE 1 — STEP 10: Contract test verifying OverlayController Industrial Slate + Signal Emerald
 * palette invariants, TYPE_ACCESSIBILITY_OVERLAY priority, and ACTION_SCREEN_OFF brick-safety flags.
 */
class OverlaySafetyContractTest {

    @Test
    fun screenOffBrickSafety_addsNotTouchableAndNotFocusableFlags() {
        val baseFlags = WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
        val safeFlags = OverlayController.applyScreenOffBrickSafetyFlags(baseFlags, screenIsOff = true)

        assertTrue((safeFlags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE) != 0)
        assertTrue((safeFlags and WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE) != 0)
        assertTrue((safeFlags and WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN) != 0)

        val unchanged = OverlayController.applyScreenOffBrickSafetyFlags(baseFlags, screenIsOff = false)
        assertEquals(baseFlags, unchanged)
    }

    @Test
    fun pickOverlayWindowType_prefersAccessibilityOverlayWhenAllowed() {
        assertEquals(
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            OverlayController.pickOverlayWindowType(
                canDrawOverlays = true,
                allowAccessibilityFallback = true,
                preferAccessibilityOverlay = true
            )
        )
        assertEquals(
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            OverlayController.pickOverlayWindowType(
                canDrawOverlays = true,
                allowAccessibilityFallback = false,
                preferAccessibilityOverlay = false
            )
        )
        assertNull(
            OverlayController.pickOverlayWindowType(
                canDrawOverlays = false,
                allowAccessibilityFallback = false
            )
        )
    }

    @Test
    fun overlayPalette_usesIndustrialSlateAndEmerald_zeroNeonPurpleOrCyan() {
        val allPalette = listOf(
            OverlayController.HEX_SURFACE_DARK,
            OverlayController.HEX_SURFACE_ELEVATED,
            OverlayController.HEX_BORDER_SLATE,
            OverlayController.HEX_BORDER_EMERALD,
            OverlayController.HEX_EMERALD,
            OverlayController.HEX_EMERALD_BRIGHT,
            OverlayController.HEX_INFO,
            OverlayController.HEX_WARNING,
            OverlayController.HEX_DANGER,
            OverlayController.HEX_DANGER_BRIGHT
        ).joinToString(",")

        assertFalse(allPalette.contains("00D4FF", ignoreCase = true))
        assertFalse(allPalette.contains("8B5CF6", ignoreCase = true))
        assertFalse(allPalette.contains("EC4899", ignoreCase = true))
        assertEquals(3, KillSwitchColorState.entries.size)
    }
}
