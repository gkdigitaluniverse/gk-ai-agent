package com.gkhackter.aiagent.core.router

import kotlin.math.roundToInt

enum class ModelTier {
    TIER_0_ZERO_API,
    TIER_1_FAST_OPERATOR,
    TIER_2_FRONTIER_PLANNER,
    TIER_3_LIVE_VOICE,
    TIER_4_CROSS_APP_HANDOFF
}

data class RoutingTaskContext(
    val isDeterministicLocal: Boolean = false,
    val isVoiceLiveSession: Boolean = false,
    val needsCrossAppHandoff: Boolean = false,
    val isUnfamiliarOrCanvas: Boolean = false,
    val consecutiveFailures: Int = 0,
    val apiQuotaExhausted: Boolean = false,
    val isComplexPlanning: Boolean = false
)

data class ModelRouteDecision(
    val tier: ModelTier,
    val modelHint: String,
    val reason: String
)

/**
 * PHASE 3 — STEP 29: 5-Tier Model Router.
 *
 * Routes each task to the lowest-cost tier capable of handling it reliably:
 * - Tier 0: 0-API local rules/watchdog/FTS5/deterministic scripts
 * - Tier 1: Fast operator for routine UI steps
 * - Tier 2: Frontier planner for complex planning, Canvas/unfamiliar UI, or recovery
 * - Tier 3: Realtime live voice model
 * - Tier 4: Cross-app AI handoff (when requested or API quota exhausted)
 */
object FiveTierModelRouter {

    private const val RECOVERY_FAILURE_THRESHOLD = 2

    fun route(context: RoutingTaskContext): ModelRouteDecision {
        return when {
            context.isDeterministicLocal -> ModelRouteDecision(
                tier = ModelTier.TIER_0_ZERO_API,
                modelHint = "local-deterministic-engine",
                reason = "Handled locally with zero API calls."
            )
            context.needsCrossAppHandoff || context.apiQuotaExhausted -> ModelRouteDecision(
                tier = ModelTier.TIER_4_CROSS_APP_HANDOFF,
                modelHint = "cross-app-ai-handoff",
                reason = if (context.apiQuotaExhausted) {
                    "API quota exhausted; routing to cross-app AI handoff."
                } else {
                    "Explicit cross-app AI handoff requested."
                }
            )
            context.isVoiceLiveSession -> ModelRouteDecision(
                tier = ModelTier.TIER_3_LIVE_VOICE,
                modelHint = "gemini-live-audio",
                reason = "Realtime bidirectional voice session."
            )
            context.isComplexPlanning ||
                context.isUnfamiliarOrCanvas ||
                context.consecutiveFailures >= RECOVERY_FAILURE_THRESHOLD -> ModelRouteDecision(
                tier = ModelTier.TIER_2_FRONTIER_PLANNER,
                modelHint = "frontier-planner-reasoning",
                reason = "Complex planning, unfamiliar/Canvas screen, or failure recovery (>= $RECOVERY_FAILURE_THRESHOLD)."
            )
            else -> ModelRouteDecision(
                tier = ModelTier.TIER_1_FAST_OPERATOR,
                modelHint = "fast-ui-operator",
                reason = "Routine single-screen UI operation."
            )
        }
    }
}

enum class VisionCoordinateSpace {
    NORMALIZED_0_1000,
    NORMALIZED_0_1,
    IMAGE_PIXELS
}

data class ScreenPoint(val x: Int, val y: Int)

/**
 * PHASE 3 — STEP 29: `VisionProfile` coordinate normalizer.
 *
 * Converts model-native grounding coordinates into clamped physical Android screen pixels
 * across Gemini/Grok/Qwen (`0..1000`), GPT-5.2+ (`0..1`), and Claude 4.7+ (image pixels).
 */
data class VisionProfile(
    val id: String,
    val coordinateSpace: VisionCoordinateSpace,
    val refWidthPx: Int = 1080,
    val refHeightPx: Int = 1920
) {
    fun toScreenPx(
        rawX: Double,
        rawY: Double,
        screenWidthPx: Int,
        screenHeightPx: Int
    ): ScreenPoint {
        val safeW = screenWidthPx.coerceAtLeast(1)
        val safeH = screenHeightPx.coerceAtLeast(1)

        val mappedX: Double
        val mappedY: Double
        when (coordinateSpace) {
            VisionCoordinateSpace.NORMALIZED_0_1000 -> {
                mappedX = (rawX / 1000.0) * safeW
                mappedY = (rawY / 1000.0) * safeH
            }
            VisionCoordinateSpace.NORMALIZED_0_1 -> {
                mappedX = rawX * safeW
                mappedY = rawY * safeH
            }
            VisionCoordinateSpace.IMAGE_PIXELS -> {
                val scaleX = safeW.toDouble() / refWidthPx.coerceAtLeast(1)
                val scaleY = safeH.toDouble() / refHeightPx.coerceAtLeast(1)
                mappedX = rawX * scaleX
                mappedY = rawY * scaleY
            }
        }

        val clampedX = mappedX.roundToInt().coerceIn(0, safeW - 1)
        val clampedY = mappedY.roundToInt().coerceIn(0, safeH - 1)
        return ScreenPoint(clampedX, clampedY)
    }

    companion object {
        val GEMINI_0_1000 = VisionProfile("gemini-0-1000", VisionCoordinateSpace.NORMALIZED_0_1000)
        val GROK_0_1000 = VisionProfile("grok-0-1000", VisionCoordinateSpace.NORMALIZED_0_1000)
        val QWEN_0_1000 = VisionProfile("qwen-0-1000", VisionCoordinateSpace.NORMALIZED_0_1000)
        val CLAUDE_4_7_PLUS = VisionProfile(
            id = "claude-4.7-plus-px",
            coordinateSpace = VisionCoordinateSpace.IMAGE_PIXELS,
            refWidthPx = 720,
            refHeightPx = 1280
        )
        val GPT_5_2_PLUS = VisionProfile("gpt-5.2-plus-unit", VisionCoordinateSpace.NORMALIZED_0_1)

        fun fromModelName(modelName: String): VisionProfile {
            val lower = modelName.trim().lowercase()
            return when {
                "claude" in lower -> CLAUDE_4_7_PLUS
                "gpt-5" in lower || "openai" in lower -> GPT_5_2_PLUS
                "grok" in lower -> GROK_0_1000
                "qwen" in lower -> QWEN_0_1000
                else -> GEMINI_0_1000
            }
        }
    }
}
