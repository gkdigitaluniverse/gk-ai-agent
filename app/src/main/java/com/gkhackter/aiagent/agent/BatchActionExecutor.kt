package com.gkhackter.aiagent.agent

import kotlinx.coroutines.delay
import org.json.JSONArray
import org.json.JSONObject

data class BatchedUiAction(
    val action: String, // tap_id, tap_xy, type_text, swipe, open_app, press_back, wait, request_som, verify_complete
    val targetId: Int = -1,
    val x: Int = -1,
    val y: Int = -1,
    val text: String = "",
    val direction: String = "down",
    val appName: String = "",
    val waitMs: Long = 2000L,
    val reason: String = ""
)

data class BatchExecutionReport(
    val executedCount: Int,
    val totalPlanned: Int,
    val needsSetOfMark: Boolean = false,
    val requestedVerifyComplete: Boolean = false,
    val verifySummary: String = "",
    val abortedReason: String = ""
)

interface BatchActionDriver {
    suspend fun tapNodeByIndex(index: Int): Boolean
    suspend fun tapCoordinates(x: Int, y: Int): Boolean
    suspend fun universalTypeText(index: Int, text: String): Boolean
    suspend fun swipeDirection(direction: String): Boolean
    suspend fun openAppByName(appName: String): Boolean
    suspend fun pressBack(): Boolean
    fun isGuardrailBlocked(): String?
}

/**
 * GK v5.0 Step 3 — Text-First Batched Action Executor (2–5 actions per AI call):
 * Executes a batch of up to 5 sequential UI actions in a single Gear 1 round-trip
 * (5x–10x faster), aborting immediately on guardrail triggers or failed text taps
 * so the caller can seamlessly escalate to Set-of-Mark (SoM) Vision Clicker.
 */
object BatchActionExecutor {

    const val MAX_ACTIONS_PER_BATCH = 5

    fun parseBatchActions(rawJson: String): List<BatchedUiAction> {
        val start = rawJson.indexOf('[')
        val end = rawJson.lastIndexOf(']')
        if (start < 0 || end <= start) return emptyList()
        return try {
            val arr = JSONArray(rawJson.substring(start, end + 1))
            val out = mutableListOf<BatchedUiAction>()
            val limit = minOf(arr.length(), MAX_ACTIONS_PER_BATCH)
            for (i in 0 until limit) {
                val obj = arr.optJSONObject(i) ?: continue
                val act = obj.optString("action").trim().lowercase()
                if (act.isEmpty()) continue
                out.add(
                    BatchedUiAction(
                        action = act,
                        targetId = obj.optInt("id", -1),
                        x = obj.optInt("x", -1),
                        y = obj.optInt("y", -1),
                        text = obj.optString("text", ""),
                        direction = obj.optString("direction", "down"),
                        appName = obj.optString("app", ""),
                        waitMs = obj.optLong("ms", 2000L).coerceIn(100L, 10_000L),
                        reason = obj.optString("reason", obj.optString("summary", ""))
                    )
                )
            }
            out
        } catch (_: Throwable) {
            emptyList()
        }
    }

    suspend fun executeBatch(
        actions: List<BatchedUiAction>,
        driver: BatchActionDriver,
        interStepDelayMs: Long = 220L
    ): BatchExecutionReport {
        val capped = actions.take(MAX_ACTIONS_PER_BATCH)
        var executed = 0

        for (step in capped) {
            val blocked = driver.isGuardrailBlocked()
            if (blocked != null) {
                return BatchExecutionReport(
                    executedCount = executed,
                    totalPlanned = capped.size,
                    abortedReason = "Guardrail: $blocked"
                )
            }

            when (step.action) {
                "request_som" -> {
                    return BatchExecutionReport(
                        executedCount = executed,
                        totalPlanned = capped.size,
                        needsSetOfMark = true,
                        abortedReason = step.reason.ifBlank { "AI requested Set-of-Mark" }
                    )
                }
                "verify_complete" -> {
                    return BatchExecutionReport(
                        executedCount = executed,
                        totalPlanned = capped.size,
                        requestedVerifyComplete = true,
                        verifySummary = step.reason
                    )
                }
                "tap_id" -> {
                    val ok = driver.tapNodeByIndex(step.targetId)
                    if (!ok) {
                        return BatchExecutionReport(
                            executedCount = executed,
                            totalPlanned = capped.size,
                            needsSetOfMark = true,
                            abortedReason = "tap_id [${step.targetId}] विफल — Set-of-Mark एस्केलेशन"
                        )
                    }
                    executed++
                }
                "tap_xy" -> {
                    val ok = driver.tapCoordinates(step.x, step.y)
                    if (!ok) {
                        return BatchExecutionReport(
                            executedCount = executed,
                            totalPlanned = capped.size,
                            needsSetOfMark = true,
                            abortedReason = "tap_xy विफल"
                        )
                    }
                    executed++
                }
                "type_text" -> {
                    val ok = driver.universalTypeText(step.targetId, step.text)
                    if (!ok) {
                        return BatchExecutionReport(
                            executedCount = executed,
                            totalPlanned = capped.size,
                            needsSetOfMark = true,
                            abortedReason = "universalTypeText विफल"
                        )
                    }
                    executed++
                }
                "swipe" -> {
                    driver.swipeDirection(step.direction)
                    executed++
                }
                "open_app" -> {
                    driver.openAppByName(step.appName)
                    executed++
                }
                "press_back" -> {
                    driver.pressBack()
                    executed++
                }
                "wait" -> {
                    delay(step.waitMs)
                    executed++
                }
            }

            if (interStepDelayMs > 0L) delay(interStepDelayMs)
        }

        return BatchExecutionReport(
            executedCount = executed,
            totalPlanned = capped.size
        )
    }
}
