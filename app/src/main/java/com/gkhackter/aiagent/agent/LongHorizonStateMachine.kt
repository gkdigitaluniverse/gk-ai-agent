package com.gkhackter.aiagent.agent

import com.gkhackter.aiagent.api.VerifyCompleteResult
import com.gkhackter.aiagent.data.AgentDao
import com.gkhackter.aiagent.data.CheckpointStatus
import com.gkhackter.aiagent.data.TaskCheckpointEntity
import org.json.JSONArray
import org.json.JSONObject

/**
 * GK v5.0 Step 4 — Smart Loading Guard:
 * Detects ProgressBar spinners, skeleton loaders, "Loading..." / "लोड हो रहा है" text,
 * or blank WebView frames so the agent waits 2–3s cleanly instead of pressing Back.
 */
object SmartLoadingGuard {

    private val LOADING_KEYWORDS = listOf(
        "loading", "please wait", "fetching", "syncing", "connecting",
        "लोड हो रहा", "कृपया प्रतीक्षा", "प्रतीक्षा करें", "buffering", "skeleton"
    )

    fun isScreenLoading(nodes: List<IndexedUiNode>, rawScreenText: String = ""): Boolean {
        if (nodes.isEmpty() && rawScreenText.isBlank()) return true
        val hasProgressBar = nodes.any {
            it.className.contains("ProgressBar", ignoreCase = true) ||
                it.className.contains("Shimmer", ignoreCase = true) ||
                it.className.contains("Skeleton", ignoreCase = true)
        }
        if (hasProgressBar) return true

        val combinedText = buildString {
            append(rawScreenText.lowercase())
            nodes.forEach {
                append(' ').append(it.label.lowercase())
                append(' ').append(it.contentDesc.lowercase())
            }
        }
        return LOADING_KEYWORDS.any { combinedText.contains(it) }
    }

    fun recommendedWaitMs(): Long = 2_500L
}

/**
 * GK v5.0 Step 4 — 10-Hour Task State Machine + Mandatory AI Final Verification (`VERIFY_COMPLETE`):
 * - Persists Room DB checkpoint (`goal`, `completedSteps`, `collectedData`, `nextStep`) after every step.
 * - Survives restarts, API rotations, and multi-hour sessions without losing state.
 * - Refuses to transition to `COMPLETED` (`DONE`) until `VERIFY_COMPLETE` AI audit confirms
 *   real target screen & saved output (crucial for dynamic daily data like Reels / YouTube Analytics).
 */
class LongHorizonStateMachine(
    private val dao: AgentDao
) {

    suspend fun startOrResume(taskId: Long, goal: String, initialNextStep: String = "लक्ष्य का पहला चरण शुरू करें"): TaskCheckpointEntity {
        val existing = dao.getCheckpointForTask(taskId)
        if (existing != null && existing.status != CheckpointStatus.COMPLETED.name) {
            return existing
        }
        val fresh = TaskCheckpointEntity(
            taskId = taskId,
            goal = goal,
            completedStepsJson = "[]",
            collectedDataJson = "{}",
            nextStep = initialNextStep,
            status = CheckpointStatus.ACTIVE.name,
            iterationCount = 0,
            verifyAttempts = 0,
            updatedAtEpochMs = System.currentTimeMillis()
        )
        val id = dao.upsertTaskCheckpoint(fresh)
        return fresh.copy(checkpointId = id)
    }

    suspend fun recordStepProgress(
        checkpoint: TaskCheckpointEntity,
        completedStepSummary: String,
        nextStep: String,
        collectedKey: String? = null,
        collectedValue: String? = null
    ): TaskCheckpointEntity {
        val completedArr = try {
            JSONArray(checkpoint.completedStepsJson)
        } catch (_: Throwable) {
            JSONArray()
        }
        if (completedStepSummary.isNotBlank()) {
            completedArr.put(completedStepSummary.take(180))
        }

        val dataObj = try {
            JSONObject(checkpoint.collectedDataJson)
        } catch (_: Throwable) {
            JSONObject()
        }
        if (!collectedKey.isNullOrBlank() && collectedValue != null) {
            dataObj.put(collectedKey, collectedValue)
        }

        val updated = checkpoint.copy(
            completedStepsJson = completedArr.toString(),
            collectedDataJson = dataObj.toString(),
            nextStep = nextStep,
            status = CheckpointStatus.ACTIVE.name,
            iterationCount = checkpoint.iterationCount + 1,
            updatedAtEpochMs = System.currentTimeMillis()
        )
        dao.upsertTaskCheckpoint(updated)
        return updated
    }

    suspend fun markPausedForLoading(checkpoint: TaskCheckpointEntity): TaskCheckpointEntity {
        val updated = checkpoint.copy(
            status = CheckpointStatus.PAUSED_LOADING.name,
            updatedAtEpochMs = System.currentTimeMillis()
        )
        dao.upsertTaskCheckpoint(updated)
        return updated
    }

    /**
     * Mandatory AI Final Verification Gate (`VERIFY_COMPLETE`):
     * NEVER transitions to COMPLETED unless `auditResult.verified == true`.
     * When false, updates `nextStep` with `missingRequirement` so the loop keeps working.
     */
    suspend fun applyVerificationGate(
        checkpoint: TaskCheckpointEntity,
        auditResult: VerifyCompleteResult
    ): TaskCheckpointEntity {
        val updated = if (auditResult.verified) {
            checkpoint.copy(
                status = CheckpointStatus.COMPLETED.name,
                nextStep = "DONE (AI Verified)",
                verifyAttempts = checkpoint.verifyAttempts + 1,
                lastVerifyReason = auditResult.reason,
                updatedAtEpochMs = System.currentTimeMillis()
            )
        } else {
            checkpoint.copy(
                status = CheckpointStatus.ACTIVE.name,
                nextStep = auditResult.missingRequirement.ifBlank {
                    "असत्यापित कार्य पूरा करें: ${auditResult.reason}"
                },
                verifyAttempts = checkpoint.verifyAttempts + 1,
                lastVerifyReason = "REJECTED: ${auditResult.reason}",
                updatedAtEpochMs = System.currentTimeMillis()
            )
        }
        dao.upsertTaskCheckpoint(updated)
        return updated
    }

    fun formatCompactCheckpointPrompt(checkpoint: TaskCheckpointEntity): String {
        val completedCount = try {
            JSONArray(checkpoint.completedStepsJson).length()
        } catch (_: Throwable) {
            0
        }
        return "Step#${checkpoint.iterationCount} | Done:$completedCount | Next:${checkpoint.nextStep.take(120)} | Data:${checkpoint.collectedDataJson.take(180)}"
    }
}
