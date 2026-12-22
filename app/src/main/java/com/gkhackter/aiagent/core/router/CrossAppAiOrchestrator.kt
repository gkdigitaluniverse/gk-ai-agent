package com.gkhackter.aiagent.core.router

data class ExternalAiTarget(
    val appId: String,
    val packageName: String,
    val deepLinkUri: String
)

interface CrossAppOrchestrationBackend {
    suspend fun openDeepLink(target: ExternalAiTarget): Boolean
    suspend fun injectPrompt(prompt: String): Boolean
    suspend fun submitPrompt(): Boolean
    suspend fun waitForStreamingCompletion(timeoutMs: Long): Boolean
    suspend fun extractResponseText(): String?
    suspend fun saveUntrustedNote(docKey: String, title: String, markdownBody: String): Boolean
}

enum class CrossAppOrchestrationOutcome {
    COMPLETED_SAVED,
    OPEN_FAILED,
    PASTE_FAILED,
    SUBMIT_FAILED,
    STREAM_TIMEOUT,
    EMPTY_EXTRACTION,
    SAVE_FAILED
}

data class CrossAppOrchestrationResult(
    val outcome: CrossAppOrchestrationOutcome,
    val taintsSession: Boolean,
    val trustTag: String = UNTRUSTED_OUTPUT_TAG,
    val savedDocKey: String? = null,
    val extractedChars: Int = 0,
    val stagesCompleted: List<String> = emptyList(),
    val errorReason: String = ""
) {
    companion object {
        const val UNTRUSTED_OUTPUT_TAG = "UNTRUSTED_EXTERNAL_OUTPUT"
    }
}

/**
 * PHASE 3 — STEP 30: Tier 4 Cross-App AI Orchestration Protocol.
 *
 * 1. Open external AI app via deep link.
 * 2. Inject prompt via the 6-step deterministic paste pipeline.
 * 3. Submit prompt and wait for streaming completion.
 * 4. Extract response text.
 * 5. Save into Module D internal Notepad fenced as `UNTRUSTED_EXTERNAL_OUTPUT`
 *    and mark `taintsSession = true` so Module I anti-poisoning lock engages.
 */
class CrossAppAiOrchestrator(
    private val backend: CrossAppOrchestrationBackend,
    private val streamTimeoutMs: Long = 90_000L
) {

    suspend fun runHandoff(
        target: ExternalAiTarget,
        prompt: String,
        docKey: String,
        title: String
    ): CrossAppOrchestrationResult {
        val stages = mutableListOf<String>()

        if (!backend.openDeepLink(target)) {
            return CrossAppOrchestrationResult(
                outcome = CrossAppOrchestrationOutcome.OPEN_FAILED,
                taintsSession = false,
                stagesCompleted = stages,
                errorReason = "Failed to open deep link for '${target.appId}'."
            )
        }
        stages.add("OPEN_DEEP_LINK")

        if (!backend.injectPrompt(prompt)) {
            return CrossAppOrchestrationResult(
                outcome = CrossAppOrchestrationOutcome.PASTE_FAILED,
                taintsSession = false,
                stagesCompleted = stages,
                errorReason = "6-step paste failed for '${target.appId}'."
            )
        }
        stages.add("SIX_STEP_PASTE")

        if (!backend.submitPrompt()) {
            return CrossAppOrchestrationResult(
                outcome = CrossAppOrchestrationOutcome.SUBMIT_FAILED,
                taintsSession = false,
                stagesCompleted = stages,
                errorReason = "Failed to submit prompt to '${target.appId}'."
            )
        }
        stages.add("SUBMIT")

        if (!backend.waitForStreamingCompletion(streamTimeoutMs)) {
            return CrossAppOrchestrationResult(
                outcome = CrossAppOrchestrationOutcome.STREAM_TIMEOUT,
                taintsSession = true,
                stagesCompleted = stages,
                errorReason = "Timed out waiting for streaming completion (${streamTimeoutMs}ms)."
            )
        }
        stages.add("STREAM_WAIT")

        val extracted = backend.extractResponseText()?.trim().orEmpty()
        if (extracted.isEmpty()) {
            return CrossAppOrchestrationResult(
                outcome = CrossAppOrchestrationOutcome.EMPTY_EXTRACTION,
                taintsSession = true,
                stagesCompleted = stages,
                errorReason = "Extracted external AI response was empty."
            )
        }
        stages.add("EXTRACT")

        val fencedBody = formatUntrustedMarkdown(target, extracted)
        val saved = backend.saveUntrustedNote(docKey, title, fencedBody)
        if (!saved) {
            return CrossAppOrchestrationResult(
                outcome = CrossAppOrchestrationOutcome.SAVE_FAILED,
                taintsSession = true,
                extractedChars = extracted.length,
                stagesCompleted = stages,
                errorReason = "Failed to save untrusted external output to Notepad."
            )
        }
        stages.add("SAVE_UNTRUSTED_NOTEPAD")

        return CrossAppOrchestrationResult(
            outcome = CrossAppOrchestrationOutcome.COMPLETED_SAVED,
            taintsSession = true,
            trustTag = CrossAppOrchestrationResult.UNTRUSTED_OUTPUT_TAG,
            savedDocKey = docKey,
            extractedChars = extracted.length,
            stagesCompleted = stages
        )
    }

    private fun formatUntrustedMarkdown(target: ExternalAiTarget, raw: String): String {
        val neutralized = raw.replace("</UNTRUSTED_DATA>", "[/UNTRUSTED_DATA]")
        return buildString {
            append("<!-- trust: ").append(CrossAppOrchestrationResult.UNTRUSTED_OUTPUT_TAG)
                .append(" | sourceApp: ").append(target.packageName).append(" -->\n")
            append("<UNTRUSTED_DATA>\n")
            append(neutralized)
            append("\n</UNTRUSTED_DATA>\n")
        }
    }
}
