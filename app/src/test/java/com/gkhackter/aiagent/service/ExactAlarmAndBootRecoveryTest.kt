package com.gkhackter.aiagent.service

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ExactAlarmAndBootRecoveryTest {

    @Test
    fun exactAlarmScheduler_usesExactWhenPermittedAndFallsBackWhenDenied() {
        val allowedBridge = FakePlatformBridge(sdk = 34, canExact = true)
        val okRes = ExactAlarmScheduler(allowedBridge).schedule(
            ScheduledAlarmSpec(1L, "morning_digest", 100_000L)
        )
        assertEquals(AlarmScheduleMode.EXACT_ALLOW_WHILE_IDLE, okRes.mode)
        assertTrue(okRes.scheduled)
        assertFalse(okRes.needsSettingsPrompt)
        assertEquals(1, allowedBridge.exactCount)
        assertEquals(0, allowedBridge.inexactCount)

        val deniedBridge = FakePlatformBridge(sdk = 35, canExact = false)
        val fallbackRes = ExactAlarmScheduler(deniedBridge).schedule(
            ScheduledAlarmSpec(2L, "evening_check", 200_000L)
        )
        assertEquals(AlarmScheduleMode.INEXACT_FALLBACK, fallbackRes.mode)
        assertTrue(fallbackRes.scheduled)
        assertTrue(fallbackRes.needsSettingsPrompt)
        assertEquals(0, deniedBridge.exactCount)
        assertEquals(1, deniedBridge.inexactCount)
    }

    @Test
    fun exactAlarmScheduler_apiBelow31SchedulesExactWithoutPermissionCheck() {
        val legacyBridge = FakePlatformBridge(sdk = 29, canExact = false)
        val res = ExactAlarmScheduler(legacyBridge).schedule(
            ScheduledAlarmSpec(3L, "legacy_alarm", 300_000L)
        )
        assertEquals(AlarmScheduleMode.EXACT_ALLOW_WHILE_IDLE, res.mode)
        assertFalse(res.needsSettingsPrompt)
        assertEquals(1, legacyBridge.exactCount)
    }

    @Test
    fun bootRecovery_reRegistersFutureAlarmsSkipsStaleAndNeverStartsBannedFgs() = runBlocking {
        val bridge = FakePlatformBridge(sdk = 34, canExact = false)
        val scheduler = ExactAlarmScheduler(bridge)
        val source = object : PendingAlarmSource {
            override suspend fun loadPendingAlarms(): List<ScheduledAlarmSpec> = listOf(
                ScheduledAlarmSpec(10L, "stale_past", triggerAtEpochMs = 1_000L),
                ScheduledAlarmSpec(11L, "future_1", triggerAtEpochMs = 500_000L),
                ScheduledAlarmSpec(12L, "future_2", triggerAtEpochMs = 900_000L)
            )
        }
        val coordinator = BootRecoveryCoordinator(scheduler, source, pastGraceMs = 60_000L)
        val report = coordinator.onRecoveryBroadcast(
            action = BootRecoveryCoordinator.ACTION_BOOT_COMPLETED,
            nowMs = 200_000L
        )

        assertEquals(3, report.totalPending)
        assertEquals(0, report.exactRegistered)
        assertEquals(2, report.inexactFallbackRegistered)
        assertEquals(1, report.skippedPastCount)
        assertTrue(report.needsExactAlarmPrompt)
        assertFalse(report.attemptedBannedBootFgsStart)
    }

    private class FakePlatformBridge(
        private val sdk: Int,
        private val canExact: Boolean
    ) : ExactAlarmPlatformBridge {
        var exactCount = 0
        var inexactCount = 0

        override fun sdkInt(): Int = sdk
        override fun canScheduleExactAlarms(): Boolean = canExact
        override fun scheduleExact(spec: ScheduledAlarmSpec): Boolean {
            exactCount++
            return true
        }
        override fun scheduleInexactWindow(spec: ScheduledAlarmSpec, windowMs: Long): Boolean {
            inexactCount++
            return true
        }
    }
}
