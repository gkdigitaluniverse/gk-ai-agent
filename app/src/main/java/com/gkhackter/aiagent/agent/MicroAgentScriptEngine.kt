package com.gkhackter.aiagent.agent

import com.gkhackter.aiagent.data.AgentDao
import com.gkhackter.aiagent.data.AutomationScriptEntity
import kotlinx.coroutines.delay
import org.json.JSONArray
import org.json.JSONObject

data class MicroScriptStep(
    val action: String, // tap_text, tap_desc, type_text, swipe, open_app, wait, press_back
    val targetText: String = "",
    val contentDesc: String = "",
    val textInput: String = "",
    val waitMs: Long = 100L,
    val fallbackX: Int = -1,
    val fallbackY: Int = -1
)

data class SelfHealPatch(
    val newTargetText: String,
    val newContentDesc: String,
    val tapX: Int,
    val tapY: Int
)

data class MicroScriptRunResult(
    val success: Boolean,
    val stepsExecuted: Int,
    val selfHealedSteps: Int,
    val apiCallsUsed: Int,
    val message: String
)

interface MicroScriptHardwareBridge {
    suspend fun executeLocalStep(step: MicroScriptStep): Boolean
    suspend fun attemptSelfHealWithGear1AndSoM(
        scriptName: String,
        failedStep: MicroScriptStep
    ): SelfHealPatch?
    fun isGuardrailBlocked(): String?
}

/**
 * GK v5.0 Step 2 — 0-API Local Micro-Agent Script Engine + Auto Self-Healing:
 * - Runs saved Room DB `automation_scripts` locally at 100ms/step with ZERO AI API calls.
 * - Supports triggers: `ON_TEXT_APPEARS`, `SCHEDULE_DAILY`, `MANUAL_RUN`.
 * - Auto Self-Healing: if any step fails to find its target after 3 seconds (3000ms),
 *   invokes Gear 1 + Set-of-Mark screenshot for that single step AND auto-patches the saved
 *   script in Room DB so future runs return to 0-API!
 */
class MicroAgentScriptEngine(
    private val dao: AgentDao,
    private val stepDelayMs: Long = DEFAULT_STEP_DELAY_MS,
    private val retryTimeoutMs: Long = SELF_HEAL_TIMEOUT_MS,
    private val retryPollMs: Long = 250L
) {

    suspend fun runScript(
        script: AutomationScriptEntity,
        bridge: MicroScriptHardwareBridge
    ): MicroScriptRunResult {
        val steps = parseSteps(script.stepsJson).toMutableList()
        if (steps.isEmpty()) {
            return MicroScriptRunResult(
                success = false,
                stepsExecuted = 0,
                selfHealedSteps = 0,
                apiCallsUsed = 0,
                message = "स्क्रिप्ट '${script.name}' में कोई स्टेप नहीं है।"
            )
        }

        var executed = 0
        var selfHealed = 0
        var apiCalls = 0
        var patched = false

        for (i in steps.indices) {
            val blocked = bridge.isGuardrailBlocked()
            if (blocked != null) {
                return finishAndPersist(
                    script = script,
                    steps = steps,
                    patched = patched,
                    result = MicroScriptRunResult(
                        success = false,
                        stepsExecuted = executed,
                        selfHealedSteps = selfHealed,
                        apiCallsUsed = apiCalls,
                        message = "गार्डरेल सक्रिय: $blocked"
                    )
                )
            }

            val step = steps[i]
            if (step.action == "wait") {
                delay(step.waitMs.coerceAtLeast(50L))
                executed++
                continue
            }

            // Try local 0-API execution up to 3 seconds (retryTimeoutMs)
            var stepSucceeded = false
            var elapsed = 0L
            while (elapsed <= retryTimeoutMs) {
                if (bridge.executeLocalStep(step)) {
                    stepSucceeded = true
                    break
                }
                if (elapsed >= retryTimeoutMs) break
                delay(retryPollMs)
                elapsed += retryPollMs
            }

            if (!stepSucceeded) {
                // Step 2 Auto Self-Healing: invoke Gear 1 + Set-of-Mark screenshot for this step
                apiCalls++
                val healPatch = bridge.attemptSelfHealWithGear1AndSoM(script.name, step)
                if (healPatch != null) {
                    val healedStep = step.copy(
                        targetText = healPatch.newTargetText.ifBlank { step.targetText },
                        contentDesc = healPatch.newContentDesc.ifBlank { step.contentDesc },
                        fallbackX = healPatch.tapX,
                        fallbackY = healPatch.tapY
                    )
                    steps[i] = healedStep
                    patched = true
                    selfHealed++
                    stepSucceeded = bridge.executeLocalStep(healedStep)
                }
            }

            if (!stepSucceeded) {
                return finishAndPersist(
                    script = script,
                    steps = steps,
                    patched = patched,
                    result = MicroScriptRunResult(
                        success = false,
                        stepsExecuted = executed,
                        selfHealedSteps = selfHealed,
                        apiCallsUsed = apiCalls,
                        message = "स्टेप #${i + 1} (${step.action}) Self-Heal के बाद भी विफल रहा।"
                    )
                )
            }

            executed++
            if (stepDelayMs > 0L) delay(stepDelayMs)
        }

        val summary = if (selfHealed > 0) {
            "पूर्ण ($executed स्टेप, $selfHealed Auto Self-Healed & DB पैच्ड)"
        } else {
            "पूर्ण ($executed स्टेप, 0 API कॉल)"
        }
        return finishAndPersist(
            script = script,
            steps = steps,
            patched = patched,
            result = MicroScriptRunResult(
                success = true,
                stepsExecuted = executed,
                selfHealedSteps = selfHealed,
                apiCallsUsed = apiCalls,
                message = summary
            )
        )
    }

    private suspend fun finishAndPersist(
        script: AutomationScriptEntity,
        steps: List<MicroScriptStep>,
        patched: Boolean,
        result: MicroScriptRunResult
    ): MicroScriptRunResult {
        val updated = script.copy(
            stepsJson = if (patched) serializeSteps(steps) else script.stepsJson,
            runCount = script.runCount + 1,
            selfHealCount = script.selfHealCount + result.selfHealedSteps,
            lastRunEpochMs = System.currentTimeMillis(),
            lastResult = result.message
        )
        dao.updateAutomationScript(updated)
        return result
    }

    companion object {
        const val DEFAULT_STEP_DELAY_MS = 100L
        const val SELF_HEAL_TIMEOUT_MS = 3_000L

        fun parseSteps(stepsJson: String): List<MicroScriptStep> {
            return try {
                val arr = JSONArray(stepsJson)
                (0 until arr.length()).mapNotNull { i ->
                    val o = arr.optJSONObject(i) ?: return@mapNotNull null
                    val action = o.optString("action").trim().lowercase()
                    if (action.isEmpty()) return@mapNotNull null
                    MicroScriptStep(
                        action = action,
                        targetText = o.optString("targetText", ""),
                        contentDesc = o.optString("contentDesc", ""),
                        textInput = o.optString("textInput", ""),
                        waitMs = o.optLong("waitMs", 100L),
                        fallbackX = o.optInt("fallbackX", -1),
                        fallbackY = o.optInt("fallbackY", -1)
                    )
                }
            } catch (_: Throwable) {
                emptyList()
            }
        }

        fun serializeSteps(steps: List<MicroScriptStep>): String {
            val arr = JSONArray()
            for (s in steps) {
                arr.put(
                    JSONObject()
                        .put("action", s.action)
                        .put("targetText", s.targetText)
                        .put("contentDesc", s.contentDesc)
                        .put("textInput", s.textInput)
                        .put("waitMs", s.waitMs)
                        .put("fallbackX", s.fallbackX)
                        .put("fallbackY", s.fallbackY)
                )
            }
            return arr.toString()
        }
    }
}
