package com.gkhackter.aiagent

import com.gkhackter.aiagent.core.router.FiveTierModelRouter
import com.gkhackter.aiagent.core.router.ModelTier
import com.gkhackter.aiagent.core.router.RoutingTaskContext
import com.gkhackter.aiagent.core.router.ScreenPoint
import com.gkhackter.aiagent.core.router.VisionProfile
import org.junit.Assert.assertEquals
import org.junit.Test

class ModelRouterAndVisionProfileTest {

    @Test
    fun router_routesAllFiveTiersCorrectly() {
        assertEquals(
            ModelTier.TIER_0_ZERO_API,
            FiveTierModelRouter.route(RoutingTaskContext(isDeterministicLocal = true)).tier
        )
        assertEquals(
            ModelTier.TIER_1_FAST_OPERATOR,
            FiveTierModelRouter.route(RoutingTaskContext()).tier
        )
        assertEquals(
            ModelTier.TIER_2_FRONTIER_PLANNER,
            FiveTierModelRouter.route(RoutingTaskContext(consecutiveFailures = 2)).tier
        )
        assertEquals(
            ModelTier.TIER_2_FRONTIER_PLANNER,
            FiveTierModelRouter.route(RoutingTaskContext(isUnfamiliarOrCanvas = true)).tier
        )
        assertEquals(
            ModelTier.TIER_3_LIVE_VOICE,
            FiveTierModelRouter.route(RoutingTaskContext(isVoiceLiveSession = true)).tier
        )
        assertEquals(
            ModelTier.TIER_4_CROSS_APP_HANDOFF,
            FiveTierModelRouter.route(RoutingTaskContext(apiQuotaExhausted = true)).tier
        )
        assertEquals(
            ModelTier.TIER_4_CROSS_APP_HANDOFF,
            FiveTierModelRouter.route(RoutingTaskContext(needsCrossAppHandoff = true)).tier
        )
    }

    @Test
    fun visionProfile_normalizesAcrossGeminiGrokQwenClaudeAndGpt() {
        // 0..1000 normalized (Gemini/Grok/Qwen)
        assertEquals(
            ScreenPoint(540, 1200),
            VisionProfile.GEMINI_0_1000.toScreenPx(500.0, 500.0, 1080, 2400)
        )
        assertEquals(
            ScreenPoint(270, 600),
            VisionProfile.GROK_0_1000.toScreenPx(250.0, 250.0, 1080, 2400)
        )
        assertEquals(
            ScreenPoint(1079, 2399),
            VisionProfile.QWEN_0_1000.toScreenPx(1200.0, 1500.0, 1080, 2400)
        )

        // Claude 4.7+ scaled from 720x1280 image pixels
        assertEquals(
            ScreenPoint(540, 1200),
            VisionProfile.CLAUDE_4_7_PLUS.toScreenPx(360.0, 640.0, 1080, 2400)
        )

        // GPT-5.2+ normalized 0..1
        assertEquals(
            ScreenPoint(540, 1200),
            VisionProfile.GPT_5_2_PLUS.toScreenPx(0.5, 0.5, 1080, 2400)
        )

        assertEquals(VisionProfile.CLAUDE_4_7_PLUS, VisionProfile.fromModelName("claude-sonnet-4.7"))
        assertEquals(VisionProfile.GPT_5_2_PLUS, VisionProfile.fromModelName("gpt-5.2-mini"))
        assertEquals(VisionProfile.GROK_0_1000, VisionProfile.fromModelName("grok-vision"))
        assertEquals(VisionProfile.QWEN_0_1000, VisionProfile.fromModelName("qwen2.5-vl"))
        assertEquals(VisionProfile.GEMINI_0_1000, VisionProfile.fromModelName("gemini-2.5-flash"))
    }
}
