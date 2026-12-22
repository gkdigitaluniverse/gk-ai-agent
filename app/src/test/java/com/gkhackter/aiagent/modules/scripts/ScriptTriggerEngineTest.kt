package com.gkhackter.aiagent.modules.scripts

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ScriptTriggerEngineTest {

    @Test
    fun manualTrigger_firesOnlyMatchingEnabledScriptAndRespectsCooldown() = runBlocking {
        val store = FakeCooldownStore()
        val engine = ScriptTriggerEngine(store)
        val scripts = listOf(
            MicroScriptRecord(scriptId = 1L, name = "A", dslJson = "{}", triggerType = "MANUAL", cooldownMs = 5_000L),
            MicroScriptRecord(scriptId = 2L, name = "B", dslJson = "{}", triggerType = "MANUAL", cooldownMs = 5_000L)
        )

        val first = engine.evaluate(TriggerEvent.Manual(scriptId = 1L, nowMs = 10_000L), scripts)
        assertEquals(listOf(1L), first.map { it.scriptId })

        val duplicate = engine.evaluate(TriggerEvent.Manual(scriptId = 1L, nowMs = 12_000L), scripts)
        assertTrue(duplicate.isEmpty())

        val afterCooldown = engine.evaluate(TriggerEvent.Manual(scriptId = 1L, nowMs = 15_000L), scripts)
        assertEquals(listOf(1L), afterCooldown.map { it.scriptId })
    }

    @Test
    fun scheduleTrigger_firesWhenDueAndPreventsDoubleFire() = runBlocking {
        val store = FakeCooldownStore()
        val engine = ScriptTriggerEngine(store)
        val cfg = TriggerConfig(scheduleEpochMs = 20_000L).toJson()
        val scripts = listOf(
            MicroScriptRecord(
                scriptId = 5L,
                name = "Morning Run",
                dslJson = "{}",
                triggerType = "SCHEDULE",
                triggerConfigJson = cfg,
                cooldownMs = 60_000L
            )
        )

        assertTrue(engine.evaluate(TriggerEvent.ScheduleTick(nowMs = 19_999L), scripts).isEmpty())
        assertEquals(listOf(5L), engine.evaluate(TriggerEvent.ScheduleTick(nowMs = 20_000L), scripts).map { it.scriptId })
        assertTrue(engine.evaluate(TriggerEvent.ScheduleTick(nowMs = 25_000L), scripts).isEmpty())
    }

    @Test
    fun onTextAppears_matchesExactAndRegexWithinWhitelistOnly() = runBlocking {
        val store = FakeCooldownStore()
        val engine = ScriptTriggerEngine(store)
        val exactCfg = TriggerConfig(
            packageWhitelist = setOf("com.example.notes"),
            pattern = "Ready",
            matchMode = TextMatchMode.EXACT,
            ignoreCase = true
        ).toJson()
        val regexCfg = TriggerConfig(
            packageWhitelist = setOf("com.example.notes"),
            pattern = "Step\\s+\\d+",
            matchMode = TextMatchMode.REGEX
        ).toJson()

        val scripts = listOf(
            MicroScriptRecord(10L, "Exact", "{}", triggerType = "ON_TEXT_APPEARS", triggerConfigJson = exactCfg, cooldownMs = 1_000L),
            MicroScriptRecord(11L, "Regex", "{}", triggerType = "ON_TEXT_APPEARS", triggerConfigJson = regexCfg, cooldownMs = 1_000L)
        )

        val wrongPkg = engine.evaluate(
            TriggerEvent.TextAppears("com.other.app", listOf("Ready", "Step 37"), nowMs = 1_000L),
            scripts
        )
        assertTrue(wrongPkg.isEmpty())

        val rightPkg = engine.evaluate(
            TriggerEvent.TextAppears("com.example.notes", listOf("ready", "Step 37 done"), nowMs = 2_000L),
            scripts
        )
        assertEquals(listOf(10L, 11L), rightPkg.map { it.scriptId })
    }

    @Test
    fun onTextAppears_hardBlocksProtectedFinancialPackagesEvenIfWhitelisted() = runBlocking {
        val store = FakeCooldownStore()
        val engine = ScriptTriggerEngine(store)
        val cfg = TriggerConfig(
            packageWhitelist = setOf("com.phonepe.app", "net.one97.paytm"),
            pattern = "Pay",
            matchMode = TextMatchMode.CONTAINS
        ).toJson()

        val scripts = listOf(
            MicroScriptRecord(20L, "Evil", "{}", triggerType = "ON_TEXT_APPEARS", triggerConfigJson = cfg)
        )

        val res = engine.evaluate(
            TriggerEvent.TextAppears("com.phonepe.app", listOf("Pay Now"), nowMs = 5_000L),
            scripts
        )
        assertTrue(res.isEmpty())
    }

    @Test
    fun onTextAppears_invalidRegexAndPausedScriptsFailClosed() = runBlocking {
        val store = FakeCooldownStore()
        val engine = ScriptTriggerEngine(store)
        val badRegex = TriggerConfig(
            packageWhitelist = setOf("com.example.app"),
            pattern = "[unclosed",
            matchMode = TextMatchMode.REGEX
        ).toJson()
        val validCfg = TriggerConfig(
            packageWhitelist = setOf("com.example.app"),
            pattern = "Go",
            matchMode = TextMatchMode.EXACT
        ).toJson()

        val scripts = listOf(
            MicroScriptRecord(30L, "BadRegex", "{}", triggerType = "ON_TEXT_APPEARS", triggerConfigJson = badRegex),
            MicroScriptRecord(31L, "Paused", "{}", triggerType = "ON_TEXT_APPEARS", triggerConfigJson = validCfg, healState = "PAUSED_FAILS")
        )

        val res = engine.evaluate(
            TriggerEvent.TextAppears("com.example.app", listOf("Go"), nowMs = 1_000L),
            scripts
        )
        assertTrue(res.isEmpty())
    }

    private class FakeCooldownStore : TriggerCooldownStore {
        private val lastFired = mutableMapOf<Long, Long>()

        override suspend fun tryClaimFire(scriptId: Long, cooldownMs: Long, nowMs: Long): Boolean {
            val prev = lastFired[scriptId] ?: 0L
            if (prev > 0L && (nowMs - prev) < cooldownMs) return false
            lastFired[scriptId] = nowMs
            return true
        }
    }
}
