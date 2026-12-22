package com.gkhackter.aiagent.modules.scripts

/**
 * Module B — Automatic 1-Step VLM Self-Healing (Step 39).
 *
 * Flow:
 * 1. A 0-API DSL replay reports `DslRunStatus.HEALING_REQUIRED` with `failedStepId`.
 * 2. Exactly ONE Tier 2 VLM repair call is issued via [SelectorRepairAdvisor].
 * 3. On valid high-confidence repair (`>= 0.60`), the previous `dslJson` is archived
 *    for rollback, only the broken step selector is patched, version bumps, `failCount`
 *    resets to 0, state returns to `HEALTHY`, and `HEALED` is logged to `script_run_logs`.
 * 4. After 3 consecutive failed heals, the script is auto-paused (`PAUSED_FAILS`, `isEnabled = false`).
 */
object SelfHealConstants {
    const val STATE_HEALTHY = "HEALTHY"
    const val STATE_HEALING_REQUIRED = "HEALING_REQUIRED"
    const val STATE_PAUSED_FAILS = "PAUSED_FAILS"
    const val MAX_CONSECUTIVE_FAILS = 3
    const val MIN_HEAL_CONFIDENCE = 0.60
}

data class HealProposal(
    val repairedSelector: DslSelector,
    val confidence: Double,
    val reason: String = ""
)

data class HealRollbackRecord(
    val scriptId: Long,
    val previousVersion: Int,
    val previousDslJson: String,
    val failedStepId: String,
    val archivedAtMs: Long
)

/**
 * Single Tier 2 VLM repair boundary (mocked in JVM tests, wired to ModelRouter on device).
 */
interface SelectorRepairAdvisor {
    suspend fun proposeRepair(
        script: MicroScriptRecord,
        failedStepId: String,
        failedSelector: DslSelector?,
        liveNodes: List<DslUiNode>
    ): HealProposal?
}

sealed interface HealOutcome {
    data class NotRequired(val script: MicroScriptRecord) : HealOutcome
    data class Healed(
        val updatedScript: MicroScriptRecord,
        val patchedDslJson: String,
        val rollback: HealRollbackRecord
    ) : HealOutcome
    data class RetryLater(
        val updatedScript: MicroScriptRecord,
        val errorCode: String,
        val reason: String
    ) : HealOutcome
    data class PausedAfterMaxFails(
        val updatedScript: MicroScriptRecord,
        val reason: String
    ) : HealOutcome
}

class VlmScriptSelfHealer(
    private val advisor: SelectorRepairAdvisor,
    private val repository: ScriptRepository,
    private val maxFailsBeforePause: Int = SelfHealConstants.MAX_CONSECUTIVE_FAILS,
    private val minConfidence: Double = SelfHealConstants.MIN_HEAL_CONFIDENCE
) {
    private val rollbackArchive = mutableMapOf<Long, HealRollbackRecord>()

    fun getLastRollback(scriptId: Long): HealRollbackRecord? = rollbackArchive[scriptId]

    suspend fun handleRunReport(
        script: MicroScriptRecord,
        report: DslRunReport,
        liveNodes: List<DslUiNode>,
        nowMs: Long = System.currentTimeMillis()
    ): HealOutcome {
        if (report.status != DslRunStatus.HEALING_REQUIRED || report.failedStepId.isNullOrBlank()) {
            return HealOutcome.NotRequired(script)
        }

        if (script.healState == SelfHealConstants.STATE_PAUSED_FAILS || !script.isEnabled) {
            return HealOutcome.PausedAfterMaxFails(
                updatedScript = script,
                reason = "Script is already paused after repeated failures."
            )
        }

        val failedStepId = report.failedStepId
        val parsed = runCatching { DslJsonParser.parse(script.dslJson) }.getOrNull()
            ?: return recordFailure(
                script = script,
                errorCode = "INVALID_DSL_JSON",
                reason = "Could not parse script DSL JSON for healing.",
                nowMs = nowMs
            )

        val stepIndex = parsed.steps.indexOfFirst { it.id == failedStepId }
        if (stepIndex < 0) {
            return recordFailure(
                script = script,
                errorCode = "STEP_NOT_FOUND",
                reason = "Failed step $failedStepId not found in script DSL.",
                nowMs = nowMs
            )
        }

        // Single Tier 2 VLM repair call
        val proposal = runCatching {
            advisor.proposeRepair(script, failedStepId, report.failedSelector, liveNodes)
        }.getOrNull()

        if (proposal == null ||
            proposal.repairedSelector.isEmpty() ||
            proposal.confidence < minConfidence
        ) {
            return recordFailure(
                script = script,
                errorCode = "HEAL_REJECTED",
                reason = "VLM repair proposal missing, empty, or below confidence $minConfidence.",
                nowMs = nowMs
            )
        }

        val rollback = HealRollbackRecord(
            scriptId = script.scriptId,
            previousVersion = parsed.version,
            previousDslJson = script.dslJson,
            failedStepId = failedStepId,
            archivedAtMs = nowMs
        )
        rollbackArchive[script.scriptId] = rollback

        val patchedSteps = parsed.steps.toMutableList()
        patchedSteps[stepIndex] = patchedSteps[stepIndex].copy(selector = proposal.repairedSelector)
        val patchedScriptObj = parsed.copy(
            version = parsed.version + 1,
            steps = patchedSteps
        )
        val patchedJson = DslJsonParser.toJson(patchedScriptObj)

        val updatedRecord = script.copy(
            dslJson = patchedJson,
            failCount = 0,
            healState = SelfHealConstants.STATE_HEALTHY,
            isEnabled = true,
            updatedAtMs = nowMs
        )
        repository.upsertScript(updatedRecord)
        repository.insertRunLog(
            ScriptRunLogRecord(
                scriptId = script.scriptId,
                status = ScriptRunStatus.HEALED.name,
                durationMs = report.totalDurationMs,
                detail = "Patched step=$failedStepId conf=${proposal.confidence} ${proposal.reason}".trim(),
                createdAtMs = nowMs
            )
        )
        return HealOutcome.Healed(
            updatedScript = updatedRecord,
            patchedDslJson = patchedJson,
            rollback = rollback
        )
    }

    suspend fun rollbackLastHeal(
        script: MicroScriptRecord,
        nowMs: Long = System.currentTimeMillis()
    ): MicroScriptRecord? {
        val archived = rollbackArchive.remove(script.scriptId) ?: return null
        val restored = script.copy(
            dslJson = archived.previousDslJson,
            healState = SelfHealConstants.STATE_HEALTHY,
            isEnabled = true,
            updatedAtMs = nowMs
        )
        repository.upsertScript(restored)
        return restored
    }

    private suspend fun recordFailure(
        script: MicroScriptRecord,
        errorCode: String,
        reason: String,
        nowMs: Long
    ): HealOutcome {
        val newFailCount = script.failCount + 1
        val shouldPause = newFailCount >= maxFailsBeforePause
        val updated = script.copy(
            failCount = newFailCount,
            healState = if (shouldPause) SelfHealConstants.STATE_PAUSED_FAILS else SelfHealConstants.STATE_HEALING_REQUIRED,
            isEnabled = !shouldPause,
            updatedAtMs = nowMs
        )
        repository.upsertScript(updated)
        repository.insertRunLog(
            ScriptRunLogRecord(
                scriptId = script.scriptId,
                status = ScriptRunStatus.FAILED.name,
                durationMs = 0L,
                detail = "$errorCode (fail=$newFailCount/$maxFailsBeforePause): $reason",
                createdAtMs = nowMs
            )
        )
        return if (shouldPause) {
            HealOutcome.PausedAfterMaxFails(updated, reason)
        } else {
            HealOutcome.RetryLater(updated, errorCode, reason)
        }
    }
}
