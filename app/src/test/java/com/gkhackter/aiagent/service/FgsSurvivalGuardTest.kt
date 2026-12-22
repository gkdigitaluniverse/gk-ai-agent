package com.gkhackter.aiagent.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class FgsSurvivalGuardTest {

    @Test
    fun startForeground_withinOneSecondPromotesCleanlyAndLogsAudit() {
        val events = mutableListOf<FgsAuditEvent>()
        val guard = FgsSurvivalGuard(auditSink = { events.add(it) })

        guard.onServiceCreate(nowMs = 1_000L)
        val res = guard.onStartForegroundCalled(
            fgsType = FgsConstants.FGS_TYPE_SPECIAL_USE,
            nowMs = 1_420L
        )

        assertTrue(res.ok)
        assertTrue(res.withinSla)
        assertEquals(420L, res.elapsedMs)
        assertNull(res.errorCode)
        assertEquals(FgsLifecycleState.FOREGROUND_ACTIVE, guard.state)
        assertEquals(listOf("FGS_CREATED", "FGS_PROMOTED_OK"), events.map { it.eventType })
    }

    @Test
    fun startForeground_overOneSecondLogsSlaBreachAndWrongTypeFails() {
        val events = mutableListOf<FgsAuditEvent>()
        val guard = FgsSurvivalGuard(auditSink = { events.add(it) })

        guard.onServiceCreate(nowMs = 1_000L)
        val slow = guard.onStartForegroundCalled(
            fgsType = FgsConstants.FGS_TYPE_SPECIAL_USE,
            nowMs = 2_500L
        )
        assertTrue(slow.ok)
        assertFalse(slow.withinSla)
        assertEquals("START_FOREGROUND_SLOW", slow.errorCode)

        val bad = guard.onStartForegroundCalled(fgsType = 0, nowMs = 2_600L)
        assertFalse(bad.ok)
        assertEquals("MISSING_SPECIAL_USE_TYPE", bad.errorCode)
        assertEquals(FgsLifecycleState.FAILED_CONFIG, guard.state)
    }

    @Test
    fun onTimeout_callsSafeStopExactlyOnceAndLogsTimeout() {
        val events = mutableListOf<FgsAuditEvent>()
        val guard = FgsSurvivalGuard(auditSink = { events.add(it) })
        var stopCalls = 0

        guard.onServiceCreate(nowMs = 1_000L)
        guard.onStartForegroundCalled(FgsConstants.FGS_TYPE_SPECIAL_USE, nowMs = 1_100L)

        val first = guard.onTimeout(startId = 7, fgsType = FgsConstants.FGS_TYPE_SPECIAL_USE, nowMs = 60_000L) {
            stopCalls++
        }
        val second = guard.onTimeout(startId = 7, fgsType = FgsConstants.FGS_TYPE_SPECIAL_USE, nowMs = 60_500L) {
            stopCalls++
        }

        assertTrue(first)
        assertFalse(second)
        assertEquals(1, stopCalls)
        assertEquals(FgsLifecycleState.TIMED_OUT_SHUTDOWN, guard.state)
        assertTrue(events.any { it.eventType == "FGS_TIMEOUT_STOP" })

        guard.onServiceDestroy(nowMs = 61_000L)
        assertEquals(FgsLifecycleState.STOPPED, guard.state)
    }

    @Test
    fun validateSubtypeJustification_acceptsManifestStringAndRejectsShortValues() {
        val guard = FgsSurvivalGuard()
        assertTrue(
            guard.validateSubtypeJustification(
                "User-authorized 24x7 autonomous AI mobile agent and non-preemptive FIFO task scheduler"
            )
        )
        assertFalse(guard.validateSubtypeJustification(""))
        assertFalse(guard.validateSubtypeJustification("bg task"))
    }
}
