package com.gkhackter.aiagent

import com.gkhackter.aiagent.controller.BatchExecutionBackend
import com.gkhackter.aiagent.controller.BatchExecutionOutcome
import com.gkhackter.aiagent.controller.BatchStepKind
import com.gkhackter.aiagent.controller.GuardedBatchExecutor
import com.gkhackter.aiagent.controller.PlannedBatchStep
import com.gkhackter.aiagent.controller.UiPlanBatch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GuardedBatchPlannerTest {

    private class FakeBatchBackend(
        private val visibleLabels: Set<String>,
        private val toggles: Map<String, Boolean> = emptyMap(),
        private val delayedLabels: Map<String, Int> = emptyMap()
    ) : BatchExecutionBackend {
        private val seenCounts = mutableMapOf<String, Int>()
        val tapped = mutableListOf<String>()

        override suspend fun findVisibleLabel(label: String): Boolean {
            if (label !in visibleLabels) return false
            val count = (seenCounts[label] ?: 0) + 1
            seenCounts[label] = count
            val minAttempt = delayedLabels[label] ?: 1
            return count >= minAttempt
        }

        override suspend fun readToggleState(label: String): Boolean? = toggles[label]

        override suspend fun tapLabel(label: String): Boolean {
            tapped.add(label)
            return true
        }
    }

    @Test
    fun validatePlan_rejectsMoreThanEightSteps() {
        val steps = (1..9).map { PlannedBatchStep("s$it", BatchStepKind.TAP_LABEL, "Label $it") }
        val executor = GuardedBatchExecutor(FakeBatchBackend(emptySet()), delayFn = {})
        val validation = executor.validatePlan(UiPlanBatch("big", steps))
        assertFalse(validation.allowed)
        assertEquals("BATCH_LIMIT_EXCEEDED", validation.errorCode)
    }

    @Test
    fun validatePlan_enforcesSingleStepForRiskyUnfamiliarAndCanvas() {
        val executor = GuardedBatchExecutor(FakeBatchBackend(emptySet()), delayFn = {})
        val twoSafeSteps = listOf(
            PlannedBatchStep("s1", BatchStepKind.TAP_LABEL, "A"),
            PlannedBatchStep("s2", BatchStepKind.TAP_LABEL, "B")
        )

        val unfamiliar = executor.validatePlan(UiPlanBatch("u", twoSafeSteps, isFamiliarApp = false))
        assertFalse(unfamiliar.allowed)
        assertTrue(unfamiliar.singleStepOnly)
        assertEquals("SINGLE_STEP_REQUIRED", unfamiliar.errorCode)

        val canvas = executor.validatePlan(UiPlanBatch("c", twoSafeSteps, isCanvasScreen = true))
        assertFalse(canvas.allowed)
        assertTrue(canvas.singleStepOnly)

        val risky = executor.validatePlan(
            UiPlanBatch(
                "r",
                listOf(
                    PlannedBatchStep("s1", BatchStepKind.TAP_LABEL, "Open"),
                    PlannedBatchStep("s2", BatchStepKind.RISKY_ACTION, "Confirm", isRisky = true)
                )
            )
        )
        assertFalse(risky.allowed)
        assertTrue(risky.singleStepOnly)

        val singleRisky = executor.validatePlan(
            UiPlanBatch("sr", listOf(PlannedBatchStep("s1", BatchStepKind.RISKY_ACTION, "Confirm", isRisky = true)))
        )
        assertTrue(singleRisky.allowed)
        assertTrue(singleRisky.singleStepOnly)
    }

    @Test
    fun execute_polls150msAndSkipsAlreadySatisfiedToggle() = runBlocking {
        val delays = mutableListOf<Long>()
        val backend = FakeBatchBackend(
            visibleLabels = setOf("Settings", "Wi-Fi", "Dark Mode"),
            toggles = mapOf("Wi-Fi" to true, "Dark Mode" to false),
            delayedLabels = mapOf("Dark Mode" to 2)
        )
        val executor = GuardedBatchExecutor(backend, labelPollMs = 150L, delayFn = { delays.add(it) })

        val report = executor.execute(
            UiPlanBatch(
                "p1",
                listOf(
                    PlannedBatchStep("s1", BatchStepKind.TAP_LABEL, "Settings"),
                    PlannedBatchStep("s2", BatchStepKind.STATE_GUARDED_TOGGLE, "Wi-Fi", desiredToggleState = true),
                    PlannedBatchStep("s3", BatchStepKind.STATE_GUARDED_TOGGLE, "Dark Mode", desiredToggleState = true)
                )
            )
        )

        assertEquals(BatchExecutionOutcome.COMPLETED, report.outcome)
        assertEquals(listOf("s1", "s3"), report.executedStepIds)
        assertEquals(listOf("s2"), report.skippedAlreadySatisfied)
        assertEquals(listOf("Settings", "Dark Mode"), backend.tapped)
        assertEquals(listOf(150L), delays)
    }

    @Test
    fun execute_abortsOnMissingLabelTimeout() = runBlocking {
        val backend = FakeBatchBackend(visibleLabels = setOf("Settings"))
        val executor = GuardedBatchExecutor(backend, labelPollMs = 150L, maxLabelWaitPolls = 3, delayFn = {})

        val report = executor.execute(
            UiPlanBatch(
                "p2",
                listOf(
                    PlannedBatchStep("s1", BatchStepKind.TAP_LABEL, "Settings"),
                    PlannedBatchStep("s2", BatchStepKind.TAP_LABEL, "Missing Button")
                )
            )
        )

        assertEquals(BatchExecutionOutcome.ABORTED_LABEL_TIMEOUT, report.outcome)
        assertEquals("s2", report.failedStepId)
        assertEquals(listOf("s1"), report.executedStepIds)
    }
}
