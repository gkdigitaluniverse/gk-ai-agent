package com.gkhackter.aiagent.modules.scripts

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class VlmScriptSelfHealerTest {

    private fun sampleScriptRecord(): MicroScriptRecord {
        val dsl = DslScript(
            scriptId = "demo_1",
            name = "Demo Script",
            version = 1,
            targetPackage = "com.example.app",
            steps = listOf(
                DslStep("s1", DslActionType.CLICK, DslSelector(resourceId = "com.example.app:id/old_btn")),
                DslStep("s2", DslActionType.CLICK, DslSelector(exactText = "Confirm"))
            )
        )
        return MicroScriptRecord(
            scriptId = 42L,
            name = "Demo Script",
            dslJson = DslJsonParser.toJson(dsl)
        )
    }

    @Test
    fun handleRunReport_patchesOnlyFailedStepArchivesRollbackAndLogsHealed() = runBlocking {
        val repo = FakeScriptRepository()
        val advisor = FakeAdvisor(
            proposal = HealProposal(
                repairedSelector = DslSelector(resourceId = "com.example.app:id/new_btn"),
                confidence = 0.88,
                reason = "renamed id"
            )
        )
        val healer = VlmScriptSelfHealer(advisor, repo)
        val script = sampleScriptRecord()
        repo.upsertScript(script)

        val report = DslRunReport(
            scriptId = "demo_1",
            status = DslRunStatus.HEALING_REQUIRED,
            stepsExecuted = 1,
            stepLogs = emptyList(),
            totalDurationMs = 150L,
            failedStepId = "s1",
            failedSelector = DslSelector(resourceId = "com.example.app:id/old_btn")
        )

        val outcome = healer.handleRunReport(script, report, emptyList(), nowMs = 9_000L)
        assertTrue(outcome is HealOutcome.Healed)
        val healed = outcome as HealOutcome.Healed
        assertEquals(1, advisor.calls)
        assertEquals(SelfHealConstants.STATE_HEALTHY, healed.updatedScript.healState)
        assertEquals(0, healed.updatedScript.failCount)

        val patched = DslJsonParser.parse(healed.patchedDslJson)
        assertEquals(2, patched.version)
        assertEquals("com.example.app:id/new_btn", patched.steps[0].selector?.resourceId)
        assertEquals("Confirm", patched.steps[1].selector?.exactText)
        assertEquals("HEALED", repo.getLogsForScript(42L).first().status)

        // Rollback restores exact original DSL JSON
        val rolledBack = healer.rollbackLastHeal(healed.updatedScript, nowMs = 10_000L)
        assertNotNull(rolledBack)
        assertEquals("com.example.app:id/old_btn", DslJsonParser.parse(rolledBack!!.dslJson).steps[0].selector?.resourceId)
    }

    @Test
    fun handleRunReport_autoPausesAfterThreeConsecutiveFailedHeals() = runBlocking {
        val repo = FakeScriptRepository()
        val advisor = FakeAdvisor(
            proposal = HealProposal(DslSelector(exactText = "Maybe"), confidence = 0.25)
        )
        val healer = VlmScriptSelfHealer(advisor, repo)
        var current = sampleScriptRecord()
        repo.upsertScript(current)

        val report = DslRunReport(
            scriptId = "demo_1",
            status = DslRunStatus.HEALING_REQUIRED,
            stepsExecuted = 1,
            stepLogs = emptyList(),
            totalDurationMs = 100L,
            failedStepId = "s1"
        )

        val r1 = healer.handleRunReport(current, report, emptyList(), 1_000L)
        assertTrue(r1 is HealOutcome.RetryLater)
        current = (r1 as HealOutcome.RetryLater).updatedScript
        assertEquals(1, current.failCount)

        val r2 = healer.handleRunReport(current, report, emptyList(), 2_000L)
        assertTrue(r2 is HealOutcome.RetryLater)
        current = (r2 as HealOutcome.RetryLater).updatedScript
        assertEquals(2, current.failCount)

        val r3 = healer.handleRunReport(current, report, emptyList(), 3_000L)
        assertTrue(r3 is HealOutcome.PausedAfterMaxFails)
        val paused = (r3 as HealOutcome.PausedAfterMaxFails).updatedScript
        assertEquals(SelfHealConstants.STATE_PAUSED_FAILS, paused.healState)
        assertFalse(paused.isEnabled)
    }

    @Test
    fun handleRunReport_doesNotCallAdvisorWhenSucceeded() = runBlocking {
        val repo = FakeScriptRepository()
        val advisor = FakeAdvisor(proposal = null)
        val healer = VlmScriptSelfHealer(advisor, repo)
        val script = sampleScriptRecord()

        val report = DslRunReport(
            scriptId = "demo_1",
            status = DslRunStatus.SUCCEEDED,
            stepsExecuted = 2,
            stepLogs = emptyList(),
            totalDurationMs = 300L
        )
        val outcome = healer.handleRunReport(script, report, emptyList())
        assertTrue(outcome is HealOutcome.NotRequired)
        assertEquals(0, advisor.calls)
    }

    private class FakeAdvisor(
        private val proposal: HealProposal?
    ) : SelectorRepairAdvisor {
        var calls = 0
        override suspend fun proposeRepair(
            script: MicroScriptRecord,
            failedStepId: String,
            failedSelector: DslSelector?,
            liveNodes: List<DslUiNode>
        ): HealProposal? {
            calls++
            return proposal
        }
    }

    private class FakeScriptRepository : ScriptRepository {
        private val items = linkedMapOf<Long, MicroScriptRecord>()
        private val logs = mutableListOf<ScriptRunLogRecord>()

        override suspend fun upsertScript(script: MicroScriptRecord): Long {
            val id = if (script.scriptId > 0L) script.scriptId else (items.size + 1L)
            items[id] = script.copy(scriptId = id)
            return id
        }

        override suspend fun getEnabledScripts(): List<MicroScriptRecord> =
            items.values.filter { it.isEnabled }

        override suspend fun insertRunLog(log: ScriptRunLogRecord): Long {
            val id = logs.size + 1L
            logs.add(log.copy(runId = id))
            return id
        }

        override suspend fun getLogsForScript(scriptId: Long, limit: Int): List<ScriptRunLogRecord> =
            logs.filter { it.scriptId == scriptId }.takeLast(limit).reversed()
    }
}
