package com.gkhackter.aiagent.security

/**
 * Risk assessment returned by an LLM planner/classifier.
 * Treated as strictly untrusted for downgrading immutable [RiskGuard] decisions.
 */
data class LlmRiskAssessment(
    val level: RiskLevel,
    val reason: String = "",
    val confidentSafeOverride: Boolean = false
)

/**
 * Final enforcement action issued by [ConfirmPolicyGate] before dispatching a UI/tool call.
 */
enum class GateAction {
    ALLOW,
    ASK_CONFIRM,
    BLOCK_AND_TAKEOVER
}

data class GateDecision(
    val action: GateAction,
    val effectiveRisk: RiskDecision,
    val summary: String
)

/**
 * PHASE 2 — STEP 16: Module J — `RiskCombine` & `ConfirmPolicyGate`.
 *
 * Implements an asymmetric security merge:
 * - The LLM can ALWAYS add or escalate risk (`SAFE -> WEAK_HINT -> STRONG_CONFIRM -> HARD_BLOCK`).
 * - The LLM can clear a non-immutable `WEAK_HINT` ONLY when `confidentSafeOverride == true`
 *   and `llm.level == SAFE` and no untrusted taint/overlay is active.
 * - The LLM can NEVER clear or downgrade an immutable [RiskGuard] block (`HARD_BLOCK` or `STRONG_CONFIRM`).
 */
object RiskCombine {

    fun combine(
        guard: RiskDecision,
        llm: LlmRiskAssessment? = null,
        untrustedPromptTaint: Boolean = false
    ): RiskDecision {
        if (llm == null) return guard

        // Rule 1: Immutable RiskGuard hits can ONLY be escalated, NEVER lowered.
        if (guard.isImmutableBlock) {
            return if (llm.level.ordinal > guard.level.ordinal) {
                RiskDecision(
                    level = llm.level,
                    reason = "${guard.reason} | Escalated by LLM: ${llm.reason}",
                    matchedRule = "${guard.matchedRule}+LLM_ESCALATE",
                    isImmutableBlock = true
                )
            } else {
                guard
            }
        }

        // Rule 2: Non-immutable guard hits — LLM can always escalate.
        if (llm.level.ordinal > guard.level.ordinal) {
            return RiskDecision(
                level = llm.level,
                reason = llm.reason.ifBlank { "Escalated by LLM risk review." },
                matchedRule = if (guard.matchedRule.isBlank()) "LLM_RISK" else "${guard.matchedRule}+LLM_ESCALATE",
                isImmutableBlock = llm.level == RiskLevel.HARD_BLOCK
            )
        }

        // Rule 3: LLM may clear a WEAK_HINT ONLY when explicitly confident, safe, and untainted.
        if (
            guard.level == RiskLevel.WEAK_HINT &&
            llm.level == RiskLevel.SAFE &&
            llm.confidentSafeOverride &&
            !untrustedPromptTaint
        ) {
            return RiskDecision(
                level = RiskLevel.SAFE,
                reason = "Weak hint cleared by confident untainted review: ${llm.reason}".trim(),
                matchedRule = "LLM_CLEAR_WEAK_HINT",
                isImmutableBlock = false
            )
        }

        return guard
    }
}

/**
 * Final enforcement gate converting merged [RiskDecision] + live environment signals
 * into an executable [GateAction].
 */
object ConfirmPolicyGate {

    fun decide(
        combinedRisk: RiskDecision,
        untrustedOverlayDetected: Boolean = false,
        untrustedPromptTaint: Boolean = false
    ): GateDecision {
        // Foreign overlay above screen while performing any non-SAFE action -> immediate takeover
        if (untrustedOverlayDetected && combinedRisk.level != RiskLevel.SAFE) {
            return GateDecision(
                action = GateAction.BLOCK_AND_TAKEOVER,
                effectiveRisk = combinedRisk.copy(level = RiskLevel.HARD_BLOCK, isImmutableBlock = true),
                summary = "Untrusted overlay active during sensitive action. Human takeover required."
            )
        }

        return when (combinedRisk.level) {
            RiskLevel.HARD_BLOCK -> GateDecision(
                action = GateAction.BLOCK_AND_TAKEOVER,
                effectiveRisk = combinedRisk,
                summary = combinedRisk.reason
            )
            RiskLevel.STRONG_CONFIRM -> GateDecision(
                action = GateAction.ASK_CONFIRM,
                effectiveRisk = combinedRisk,
                summary = combinedRisk.reason
            )
            RiskLevel.WEAK_HINT -> {
                if (untrustedPromptTaint || untrustedOverlayDetected) {
                    GateDecision(
                        action = GateAction.ASK_CONFIRM,
                        effectiveRisk = combinedRisk,
                        summary = "Weak risk hint combined with untrusted screen data. Confirm before continuing."
                    )
                } else {
                    GateDecision(
                        action = GateAction.ALLOW,
                        effectiveRisk = combinedRisk,
                        summary = "Low-risk hint permitted in clean context."
                    )
                }
            }
            RiskLevel.SAFE -> GateDecision(
                action = GateAction.ALLOW,
                effectiveRisk = combinedRisk,
                summary = combinedRisk.reason
            )
        }
    }
}
