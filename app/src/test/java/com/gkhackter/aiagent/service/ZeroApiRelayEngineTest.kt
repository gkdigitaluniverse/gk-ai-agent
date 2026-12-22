package com.gkhackter.aiagent.service

import com.gkhackter.aiagent.core.database.OsRelayRuleEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ZeroApiRelayEngineTest {

    private fun baseRule(
        ruleId: Long = 1L,
        allowlist: String = "com.example.chat, com.example.mail",
        pattern: String = "Next Step",
        isRegex: Boolean = false,
        cooldownMs: Long = 10_000L,
        maxPerHour: Int = 3,
        isEnabled: Boolean = true
    ) = OsRelayRuleEntity(
        ruleId = ruleId,
        name = "RelayRule_$ruleId",
        packageAllowlist = allowlist,
        pattern = pattern,
        isRegex = isRegex,
        cooldownMs = cooldownMs,
        lastFiredAtMs = 0L,
        maxPerHour = maxPerHour,
        isEnabled = isEnabled
    )

    @Test
    fun `allowlisted package matching literal pattern fires with zero API`() {
        val engine = ZeroApiRelayEngine(InMemoryRelayStateStore())
        val rule = baseRule()
        val res = engine.evaluate(
            IncomingRelayEvent("com.example.chat", "Task Update", "Ready for Next Step", 100_000L),
            listOf(rule)
        ).single()

        assertTrue(res.shouldFire)
        assertEquals("FIRED_ZERO_API", res.reason)
        assertEquals(64, res.dedupeHash.length)
    }

    @Test
    fun `protected UPI and banking packages are always blocked even if allowlisted`() {
        val engine = ZeroApiRelayEngine(InMemoryRelayStateStore())
        val rule = baseRule(allowlist = "com.google.android.apps.nbu.paisa.user, com.phonepe.app")
        val res = engine.evaluate(
            IncomingRelayEvent("com.google.android.apps.nbu.paisa.user", "OTP", "Next Step 1234", 100_000L),
            listOf(rule)
        ).single()

        assertFalse(res.shouldFire)
        assertEquals("PROTECTED_PACKAGE_BLOCKED", res.reason)
    }

    @Test
    fun `duplicate notification hash is suppressed inside dedupe window`() {
        val engine = ZeroApiRelayEngine(InMemoryRelayStateStore(), dedupeWindowMs = 60_000L)
        val rule = baseRule(cooldownMs = 1_000L)

        val first = engine.evaluate(
            IncomingRelayEvent("com.example.chat", "Alert", "Next Step now", 100_000L),
            listOf(rule)
        ).single()
        assertTrue(first.shouldFire)

        val duplicate = engine.evaluate(
            IncomingRelayEvent("com.example.chat", "Alert", "Next Step now", 120_000L),
            listOf(rule)
        ).single()
        assertFalse(duplicate.shouldFire)
        assertEquals("DUPLICATE_HASH_SUPPRESSED", duplicate.reason)
    }

    @Test
    fun `cooldown blocks rapid non-duplicate events`() {
        val engine = ZeroApiRelayEngine(InMemoryRelayStateStore())
        val rule = baseRule(cooldownMs = 15_000L)

        val first = engine.evaluate(
            IncomingRelayEvent("com.example.chat", "Msg 1", "Next Step A", 100_000L),
            listOf(rule)
        ).single()
        assertTrue(first.shouldFire)

        val tooSoon = engine.evaluate(
            IncomingRelayEvent("com.example.chat", "Msg 2", "Next Step B", 105_000L),
            listOf(rule)
        ).single()
        assertFalse(tooSoon.shouldFire)
        assertEquals("COOLDOWN_ACTIVE", tooSoon.reason)

        val afterCooldown = engine.evaluate(
            IncomingRelayEvent("com.example.chat", "Msg 3", "Next Step C", 120_000L),
            listOf(rule)
        ).single()
        assertTrue(afterCooldown.shouldFire)
    }

    @Test
    fun `hourly burst cap blocks excess fires and recovers after one hour`() {
        val engine = ZeroApiRelayEngine(InMemoryRelayStateStore())
        val rule = baseRule(cooldownMs = 1_000L, maxPerHour = 2)
        val t0 = 1_000_000L

        assertTrue(engine.evaluate(IncomingRelayEvent("com.example.chat", "1", "Next Step 1", t0), listOf(rule)).single().shouldFire)
        assertTrue(engine.evaluate(IncomingRelayEvent("com.example.chat", "2", "Next Step 2", t0 + 5_000L), listOf(rule)).single().shouldFire)

        val capped = engine.evaluate(IncomingRelayEvent("com.example.chat", "3", "Next Step 3", t0 + 10_000L), listOf(rule)).single()
        assertFalse(capped.shouldFire)
        assertEquals("HOURLY_BURST_CAP_REACHED", capped.reason)

        val afterHour = engine.evaluate(
            IncomingRelayEvent("com.example.chat", "4", "Next Step 4", t0 + ZeroApiRelayEngine.ONE_HOUR_MS + 10_000L),
            listOf(rule)
        ).single()
        assertTrue(afterHour.shouldFire)
    }

    @Test
    fun `regex mode matches valid regex and safely rejects malformed regex`() {
        val engine = ZeroApiRelayEngine(InMemoryRelayStateStore())
        val validRegexRule = baseRule(ruleId = 10L, pattern = "step\\s+\\d+", isRegex = true)
        val badRegexRule = baseRule(ruleId = 11L, pattern = "[unclosed(", isRegex = true)

        val results = engine.evaluate(
            IncomingRelayEvent("com.example.mail", "CI", "Completed step 49", 500_000L),
            listOf(validRegexRule, badRegexRule)
        )

        assertTrue(results[0].shouldFire)
        assertFalse(results[1].shouldFire)
        assertEquals("PATTERN_NO_MATCH", results[1].reason)
    }
}
