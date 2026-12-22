package com.gkhackter.aiagent.modules.scripts

import kotlinx.coroutines.delay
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
class QuickJsSandboxRuntimeTest {

    @Test
    fun sandboxPolicy_blocksForbiddenApisAndOversizedScripts() {
        val badSnippets = listOf(
            "eval('1+1')",
            "fetch('https://evil.example')",
            "const r = require('fs');",
            "new WebSocket('wss://example')",
            "Runtime." + "getRuntime().exec('ls')"
        )
        for (snippet in badSnippets) {
            val res = QuickJsSandboxPolicy.validate(snippet)
            assertFalse("Expected block for: $snippet", res.allowed)
            assertEquals("FORBIDDEN_API", res.errorCode)
        }

        val huge = "a".repeat(QuickJsLimits.MAX_SOURCE_BYTES + 1)
        val hugeRes = QuickJsSandboxPolicy.validate(huge)
        assertFalse(hugeRes.allowed)
        assertEquals("SOURCE_TOO_LARGE", hugeRes.errorCode)
    }

    @Test
    fun runScript_executesValidScriptAndPersistsRunLog() = runBlocking {
        val repo = FakeScriptRepository()
        val bridge = FakeBridge(result = QuickJsHostCallResult(ok = true, output = "clicked_ok", bridgeCallsUsed = 2))
        val runtime = QuickJsSandboxRuntime(bridge = bridge, repository = repo)

        val script = MicroScriptRecord(
            scriptId = 7L,
            name = "Quick Like",
            dslJson = "{}",
            quickJsSource = "click({resourceId: 'com.app:id/like'});"
        )
        val res = runtime.runScript(script, nowMs = 10_000L)
        assertEquals(ScriptRunStatus.SUCCESS, res.status)
        assertEquals(2, res.bridgeCallsUsed)
        assertEquals(1, bridge.invocations)

        val logs = repo.getLogsForScript(7L)
        assertEquals(1, logs.size)
        assertEquals("SUCCESS", logs[0].status)
    }

    @Test
    fun runScript_timesOutHungScriptAndLogsFailed() = runBlocking {
        val repo = FakeScriptRepository()
        val bridge = FakeBridge(delayBeforeReturnMs = 500L)
        val runtime = QuickJsSandboxRuntime(
            bridge = bridge,
            repository = repo,
            totalTimeoutMs = 80L
        )
        val script = MicroScriptRecord(
            scriptId = 9L,
            name = "Infinite Loop",
            dslJson = "{}",
            quickJsSource = "wait(99999);"
        )
        val res = runtime.runScript(script, nowMs = 20_000L)
        assertEquals(ScriptRunStatus.FAILED, res.status)
        assertEquals("TIMED_OUT", res.errorCode)
        assertEquals("FAILED", repo.getLogsForScript(9L).first().status)
    }

    @Test
    fun runScript_enforcesAnrRateLimiterAndPausedState() = runBlocking {
        val repo = FakeScriptRepository()
        val bridge = FakeBridge(result = QuickJsHostCallResult(ok = true, output = "ok", bridgeCallsUsed = 1))
        val runtime = QuickJsSandboxRuntime(
            bridge = bridge,
            repository = repo,
            rateLimiter = ScriptAnrRateLimiter(maxRunsPerMinute = 2, minInterRunGapMs = 500L)
        )
        val script = MicroScriptRecord(
            scriptId = 3L,
            name = "Fast Script",
            dslJson = "{}",
            quickJsSource = "click({exactText: 'Go'});"
        )

        val first = runtime.runScript(script, nowMs = 1_000L)
        val tooSoon = runtime.runScript(script, nowMs = 1_100L)
        assertEquals(ScriptRunStatus.SUCCESS, first.status)
        assertEquals("ANR_RATE_LIMITED", tooSoon.errorCode)

        val paused = script.copy(healState = "PAUSED_FAILS")
        val pausedRes = runtime.runScript(paused, nowMs = 5_000L)
        assertEquals("SCRIPT_DISABLED", pausedRes.errorCode)
        assertTrue(bridge.invocations == 1)
    }

    private class FakeBridge(
        private val result: QuickJsHostCallResult = QuickJsHostCallResult(true, "ok", 1),
        private val delayBeforeReturnMs: Long = 0L
    ) : QuickJsEngineBridge {
        var invocations = 0

        override suspend fun evalSandboxed(
            source: String,
            variables: Map<String, String>,
            maxBridgeCalls: Int,
            stepTimeoutMs: Long
        ): QuickJsHostCallResult {
            invocations++
            if (delayBeforeReturnMs > 0L) delay(delayBeforeReturnMs)
            return result
        }
    }

    private class FakeScriptRepository : ScriptRepository {
        private var nextId = 1L
        private val scripts = linkedMapOf<Long, MicroScriptRecord>()
        private val logs = mutableListOf<ScriptRunLogRecord>()

        override suspend fun upsertScript(script: MicroScriptRecord): Long {
            val id = if (script.scriptId > 0L) script.scriptId else nextId++
            scripts[id] = script.copy(scriptId = id)
            return id
        }

        override suspend fun getEnabledScripts(): List<MicroScriptRecord> =
            scripts.values.filter { it.isEnabled }

        override suspend fun insertRunLog(log: ScriptRunLogRecord): Long {
            val id = logs.size + 1L
            logs.add(log.copy(runId = id))
            return id
        }

        override suspend fun getLogsForScript(scriptId: Long, limit: Int): List<ScriptRunLogRecord> =
            logs.filter { it.scriptId == scriptId }.takeLast(limit).reversed()
    }
}
