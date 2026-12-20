package com.gkhackter.aiagent.agent

import com.gkhackter.aiagent.api.GeminiPlannerClient
import com.gkhackter.aiagent.api.PlannerStep
import com.gkhackter.aiagent.data.MemoryLogger
import com.gkhackter.aiagent.security.SecurityGuardrail

data class WorkflowReport(
    val completedSteps: Int,
    val totalSteps: Int,
    val pausedForHuman: Boolean,
    val messageForGeminiChat: String
)

/**
 * Mode 1 Specialized Closed-Loop Workflow: Sandbox-to-Browser Automation.
 * 1. Extract latest Gemini chat instructions from AccessibilityNodeInfo tree (0 screenshot tokens).
 * 2. Break into ordered JSON steps via Flash-Lite planner (gemini-3.5-flash-lite).
 * 3. Execute steps in Chrome/target app while checking Hard Guardrail & Reflector verification.
 * 4. Return to com.google.android.apps.bard and send completion report.
 */
class SandboxToBrowserWorkflow(
    private val plannerClient: GeminiPlannerClient,
    private val memoryLogger: MemoryLogger
) {
    suspend fun planAndExecute(
        queueId: Long,
        apiKey: String,
        geminiChatInstruction: String,
        executeStepOnDevice: suspend (PlannerStep) -> Pair<Boolean, String>
    ): WorkflowReport {
        val steps = plannerClient.planSandboxToBrowserSteps(apiKey, geminiChatInstruction)
        if (steps.isEmpty()) {
            return WorkflowReport(
                completedSteps = 0,
                totalSteps = 0,
                pausedForHuman = false,
                messageForGeminiChat = "ब्राउज़र के लिए कोई अतिरिक्त चरण नहीं मिला।"
            )
        }

        var completed = 0
        for (step in steps) {
            val guard = SecurityGuardrail.evaluateScreenAndAction(
                packageName = step.targetApp,
                visibleText = step.instruction,
                setupCompleted = true
            )
            if (!guard.isAllowed) {
                memoryLogger.updateMemory(
                    queueId = queueId,
                    mainGoal = geminiChatInstruction.take(120),
                    stepSummary = "चरण ${step.stepIndex} पर सुरक्षित विराम: ${guard.reason}",
                    nextAction = "यूज़र सत्यापन के बाद पुनः प्रारंभ"
                )
                return WorkflowReport(
                    completedSteps = completed,
                    totalSteps = steps.size,
                    pausedForHuman = true,
                    messageForGeminiChat = guard.reason
                )
            }

            val (ok, detail) = executeStepOnDevice(step)
            if (ok) {
                completed++
                memoryLogger.updateMemory(
                    queueId = queueId,
                    mainGoal = geminiChatInstruction.take(120),
                    stepSummary = "चरण ${step.stepIndex} पूर्ण (${step.targetApp}): $detail",
                    nextAction = if (completed < steps.size) "चरण ${step.stepIndex + 1}" else "Gemini को रिपोर्ट भेजें"
                )
            } else {
                return WorkflowReport(
                    completedSteps = completed,
                    totalSteps = steps.size,
                    pausedForHuman = true,
                    messageForGeminiChat = "चरण ${step.stepIndex} में बाधा: $detail"
                )
            }
        }

        return WorkflowReport(
            completedSteps = completed,
            totalSteps = steps.size,
            pausedForHuman = false,
            messageForGeminiChat = COMPLETION_REPLY_HINDI
        )
    }

    companion object {
        const val GEMINI_PACKAGE = "com.google.android.apps.bard"
        const val COMPLETION_REPLY_HINDI = "ब्राउज़र का बचा हुआ काम पूरा हो गया है, आगे की कार्यवाही चालू करें"
    }
}
