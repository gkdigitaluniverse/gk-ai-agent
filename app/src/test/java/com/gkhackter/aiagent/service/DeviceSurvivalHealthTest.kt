package com.gkhackter.aiagent.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DeviceSurvivalHealthTest {

    @Test
    fun `OEM detection maps all 6 major manufacturers and aliases accurately`() {
        assertEquals(OemFamily.XIAOMI, OemSurvivalHealthChecker.detectOem("Xiaomi"))
        assertEquals(OemFamily.XIAOMI, OemSurvivalHealthChecker.detectOem("Redmi"))
        assertEquals(OemFamily.XIAOMI, OemSurvivalHealthChecker.detectOem("POCO"))
        assertEquals(OemFamily.SAMSUNG, OemSurvivalHealthChecker.detectOem("samsung"))
        assertEquals(OemFamily.ONEPLUS, OemSurvivalHealthChecker.detectOem("OnePlus"))
        assertEquals(OemFamily.OPPO, OemSurvivalHealthChecker.detectOem("OPPO"))
        assertEquals(OemFamily.OPPO, OemSurvivalHealthChecker.detectOem("realme"))
        assertEquals(OemFamily.VIVO, OemSurvivalHealthChecker.detectOem("vivo"))
        assertEquals(OemFamily.VIVO, OemSurvivalHealthChecker.detectOem("iQOO"))
        assertEquals(OemFamily.MOTOROLA, OemSurvivalHealthChecker.detectOem("motorola"))
        assertEquals(OemFamily.GENERIC, OemSurvivalHealthChecker.detectOem("UnknownBrand"))
    }

    @Test
    fun `all 6 supported OEM guides contain actionable steps`() {
        val supported = OemSurvivalHealthChecker.allSupportedOems()
        assertEquals(6, supported.size)
        for (oem in supported) {
            val guide = OemSurvivalHealthChecker.getGuide(oem)
            assertTrue("Guide for ${oem.name} should have at least 2 steps", guide.steps.size >= 2)
            assertTrue(guide.riskNote.isNotBlank())
        }
    }

    @Test
    fun `healthy snapshot produces 100 percent score and no alert`() {
        val now = 100_000_000L
        val report = OemSurvivalHealthChecker.evaluate(
            DeviceSurvivalSnapshot(
                manufacturer = "Xiaomi",
                isAccessibilityEnabled = true,
                isBatteryUnrestricted = true,
                canScheduleExactAlarms = true,
                areNotificationsEnabled = true,
                lastHealthyAccessibilityHeartbeatMs = now - 60_000L,
                nowMs = now
            )
        )
        assertEquals(100, report.healthScorePercent)
        assertEquals(AccessibilityAlertLevel.HEALTHY, report.alertLevel)
        assertNull(report.alertMessage)
        assertTrue(report.failingChecks.isEmpty())
    }

    @Test
    fun `revoked Accessibility triggers URGENT_REVOKED alert`() {
        val now = 100_000_000L
        val report = OemSurvivalHealthChecker.evaluate(
            DeviceSurvivalSnapshot(
                manufacturer = "Samsung",
                isAccessibilityEnabled = false,
                isBatteryUnrestricted = true,
                canScheduleExactAlarms = true,
                areNotificationsEnabled = true,
                lastHealthyAccessibilityHeartbeatMs = now - 10_000L,
                nowMs = now
            )
        )
        assertEquals(75, report.healthScorePercent)
        assertEquals(AccessibilityAlertLevel.URGENT_REVOKED, report.alertLevel)
        assertNotNull(report.alertMessage)
        assertTrue(report.alertMessage!!.contains("URGENT"))
        assertTrue(report.failingChecks.contains("ACCESSIBILITY_REVOKED"))
    }

    @Test
    fun `stale Accessibility heartbeat triggers DEGRADED_CHECK_REQUIRED alert`() {
        val now = 100_000_000L
        val report = OemSurvivalHealthChecker.evaluate(
            DeviceSurvivalSnapshot(
                manufacturer = "OnePlus",
                isAccessibilityEnabled = true,
                isBatteryUnrestricted = true,
                canScheduleExactAlarms = true,
                areNotificationsEnabled = true,
                lastHealthyAccessibilityHeartbeatMs = now - OemSurvivalHealthChecker.HEARTBEAT_STALE_THRESHOLD_MS,
                nowMs = now
            )
        )
        assertEquals(AccessibilityAlertLevel.DEGRADED_CHECK_REQUIRED, report.alertLevel)
        assertNotNull(report.alertMessage)
        assertTrue(report.alertMessage!!.contains("stale"))
    }
}
