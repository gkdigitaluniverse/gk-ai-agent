package com.gkhackter.aiagent

import com.gkhackter.aiagent.controller.HitlHandoffEngine
import com.gkhackter.aiagent.controller.HitlState
import com.gkhackter.aiagent.security.RiskLevel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * PHASE 2 — STEP 17: Unit contract test verifying HitlHandoffEngine PAUSED_HITL transitions,
 * Resume/Skip actions, and exact 3-minute unattended timeout audit logging.
 */
class HitlHandoffEngineTest {

    @Test
    fun pauseAndResume_transitionsAndLogsAuditEvents() {
        var now = 10_000L
        val engine = HitlHandoffEngine(clockMs = { now })

        engine.pauseForHuman(
            requestId = "r1",
            title = "Payment Approval",
            reason = "Confirm payment in app",
            riskLevel = RiskLevel.STRONG_CONFIRM
        )
        assertEquals(HitlState.PAUSED_HITL, engine.state.value)
        assertEquals(180L, engine.remainingSeconds())

        now += 5_000L
        assertTrue(engine.resume("r1"))
        assertEquals(HitlState.RESUMED, engine.state.value)
        assertEquals(2, engine.auditLog.value.size)
        assertEquals(HitlState.PAUSED_HITL, engine.auditLog.value[0].state)
        assertEquals(HitlState.RESUMED, engine.auditLog.value[1].state)
    }

    @Test
    fun skip_transitionsToSkipped() {
        val engine = HitlHandoffEngine(clockMs = { 50_000L })
        engine.pauseForHuman("r2", "OTP Required", "Enter OTP manually", RiskLevel.HARD_BLOCK)
        assertTrue(engine.skip("r2"))
        assertEquals(HitlState.SKIPPED, engine.state.value)
        assertFalse(engine.resume("r2"))
    }

    @Test
    fun checkTimeout_triggersExactlyAt3MinutesAndLogsOnce() {
        var now = 100_000L
        val engine = HitlHandoffEngine(clockMs = { now })
        engine.pauseForHuman("r3", "Login Required", "Human login needed", RiskLevel.HARD_BLOCK)

        now = 100_000L + 179_999L
        assertFalse(engine.checkTimeout())
        assertEquals(HitlState.PAUSED_HITL, engine.state.value)

        now = 100_000L + 180_000L
        assertTrue(engine.checkTimeout())
        assertEquals(HitlState.TIMED_OUT, engine.state.value)
        assertFalse(engine.checkTimeout())
        assertEquals(HitlState.TIMED_OUT, engine.auditLog.value.last().state)
    }
}
