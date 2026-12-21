package com.gkhackter.aiagent.controller

enum class BatchStepKind {
    TAP_LABEL,
    STATE_GUARDED_TOGGLE,
    RISKY_ACTION,
    CANVAS_ACTION,
    UNFAMILIAR_APP_ACTION
}

data class PlannedBatchStep(
    val stepId: String,
    val kind: BatchStepKind,
    val targetLabel: String,
    val desiredToggleState: Boolean? = null,
    val isRisky: Boolean = false
)

data class UiPlanBatch(
    val planId: String,
    val steps: List<PlannedBatchStep>,
    val isFamiliarApp: Boolean = true,
    val isCanvasScreen: Boolean = false
)

data class BatchValidationResult(
    val allowed: Boolean,
    val singleStepOnly: Boolean,
    val errorCode: String = "OK",
    val reason: String = ""
)

enum class BatchExecutionOutcome {
    COMPLETED,
    ABORTED_LABEL_TIMEOUT,
    ABORTED_POLICY,
    ABORTED_ACTION_FAILED
}

data class BatchExecutionReport(
    val outcome: BatchExecutionOutcome,
    val executedStepIds: List<String>,
    val skippedAlreadySatisfied: List<String>,
    val failedStepId: String? = null,
    val reason: String = ""
)

interface BatchExecutionBackend {
    suspend fun findVisibleLabel(label: String): Boolean
    suspend fun readToggleState(label: String): Boolean?
    suspend fun tapLabel(label: String): Boolean
}

/**
 * PHASE 3 — STEP 27: Guarded Multi-Step Batching (`ui_plan`).
 *
 * - Caps batch size at **8 taps max**.
 * - Polls target label every **150 ms** before executing each step.
 * - Guards toggles so already-satisfied switches are skipped without flipping.
 * - Strictly enforces **single-step execution** for risky, unfamiliar-app, or Canvas screens.
 */
class GuardedBatchExecutor(
    private val backend: BatchExecutionBackend,
    private val labelPollMs: Long = 150L,
    private val maxLabelWaitPolls: Int = 4,
    private val delayFn: suspend (Long) -> Unit = { kotlinx.coroutines.delay(it) }
) {

    fun validatePlan(plan: UiPlanBatch): BatchValidationResult {
        if (plan.steps.isEmpty()) {
            return BatchValidationResult(
                allowed = false,
                singleStepOnly = false,
                errorCode = "EMPTY_PLAN",
                reason = "ui_plan must contain at least one step."
            )
        }
        if (plan.steps.size > MAX_BATCH_STEPS) {
            return BatchValidationResult(
                allowed = false,
                singleStepOnly = false,
                errorCode = "BATCH_LIMIT_EXCEEDED",
                reason = "ui_plan allows at most $MAX_BATCH_STEPS steps, got ${plan.steps.size}."
            )
        }

        val mustBeSingleStep = !plan.isFamiliarApp ||
            plan.isCanvasScreen ||
            plan.steps.any {
                it.isRisky ||
                    it.kind == BatchStepKind.RISKY_ACTION ||
                    it.kind == BatchStepKind.CANVAS_ACTION ||
                    it.kind == BatchStepKind.UNFAMILIAR_APP_ACTION
            }

        if (mustBeSingleStep && plan.steps.size > 1) {
            return BatchValidationResult(
                allowed = false,
                singleStepOnly = true,
                errorCode = "SINGLE_STEP_REQUIRED",
                reason = "Risky, unfamiliar-app, or Canvas actions must execute one step at a time."
            )
        }

        return BatchValidationResult(
            allowed = true,
            singleStepOnly = mustBeSingleStep
        )
    }

    suspend fun execute(plan: UiPlanBatch): BatchExecutionReport {
        val validation = validatePlan(plan)
        if (!validation.allowed) {
            return BatchExecutionReport(
                outcome = BatchExecutionOutcome.ABORTED_POLICY,
                executedStepIds = emptyList(),
                skippedAlreadySatisfied = emptyList(),
                reason = validation.reason
            )
        }

        val executed = mutableListOf<String>()
        val skipped = mutableListOf<String>()

        for (step in plan.steps) {
            val found = waitForLabel(step.targetLabel)
            if (!found) {
                return BatchExecutionReport(
                    outcome = BatchExecutionOutcome.ABORTED_LABEL_TIMEOUT,
                    executedStepIds = executed,
                    skippedAlreadySatisfied = skipped,
                    failedStepId = step.stepId,
                    reason = "Label '${step.targetLabel}' not visible after ${maxLabelWaitPolls * labelPollMs}ms."
                )
            }

            if (step.kind == BatchStepKind.STATE_GUARDED_TOGGLE && step.desiredToggleState != null) {
                val current = backend.readToggleState(step.targetLabel)
                if (current == step.desiredToggleState) {
                    skipped.add(step.stepId)
                    continue
                }
            }

            val ok = backend.tapLabel(step.targetLabel)
            if (!ok) {
                return BatchExecutionReport(
                    outcome = BatchExecutionOutcome.ABORTED_ACTION_FAILED,
                    executedStepIds = executed,
                    skippedAlreadySatisfied = skipped,
                    failedStepId = step.stepId,
                    reason = "Failed to tap '${step.targetLabel}'."
                )
            }
            executed.add(step.stepId)
        }

        return BatchExecutionReport(
            outcome = BatchExecutionOutcome.COMPLETED,
            executedStepIds = executed,
            skippedAlreadySatisfied = skipped
        )
    }

    private suspend fun waitForLabel(label: String): Boolean {
        repeat(maxLabelWaitPolls.coerceAtLeast(1)) { idx ->
            if (backend.findVisibleLabel(label)) return true
            if (idx < maxLabelWaitPolls - 1) {
                delayFn(labelPollMs)
            }
        }
        return false
    }

    companion object {
        const val MAX_BATCH_STEPS = 8
    }
}
