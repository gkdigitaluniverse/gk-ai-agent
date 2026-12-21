package com.gkhackter.aiagent

import com.gkhackter.aiagent.controller.Mode2ActionType
import com.gkhackter.aiagent.controller.Mode2AutoPermissionEngine
import com.gkhackter.aiagent.controller.NextStepActionType
import com.gkhackter.aiagent.controller.UiNodeSnapshot
import com.gkhackter.aiagent.service.AgentAccessibilityService
import org.junit.Assert.assertEquals
import org.junit.Test

class Mode2AutoPermissionTest {

    private fun btn(id: String, text: String, top: Int, visible: Boolean = true) = UiNodeSnapshot(
        id = id,
        text = text,
        contentDescription = text,
        className = "android.widget.Button",
        isClickable = true,
        isVisibleToUser = visible,
        top = top,
        left = 80,
        right = 960,
        bottom = top + 100
    )

    private fun editBox(id: String = "edit_prompt") = UiNodeSnapshot(
        id = id,
        text = "",
        contentDescription = "Ask Gemini",
        className = "android.widget.EditText",
        isClickable = true,
        isVisibleToUser = true,
        top = 2000,
        left = 40,
        right = 880,
        bottom = 2120
    )

    @Test
    fun bubbleOff_blocksBothWatchdogAndNextStepCompletely() {
        val engine = Mode2AutoPermissionEngine { 10_000L }

        val permDecision = engine.evaluate(
            packageName = "com.google.android.apps.bard",
            warningCardText = "This action has been flagged as potentially unsafe",
            cardButtons = listOf(btn("b1", "Allow", 1500), btn("b2", "Deny", 1640)),
            screenHeightPx = 2400,
            isFloatingBubbleActive = false
        )
        assertEquals(Mode2ActionType.NO_OP, permDecision.action)

        val nextStepDecision = engine.evaluateNextStepRelay(
            packageName = "com.google.android.apps.bard",
            isFloatingBubbleActive = false,
            nextStepEnabled = true,
            triggerKeyword = "NEXT_STEP",
            replyText = "NEXT_STEP",
            responseTextLines = listOf("Step 1 done.", "NEXT_STEP"),
            isGeminiGenerating = false,
            inputNode = editBox(),
            sendButtonNode = btn("send", "Send", 2020)
        )
        assertEquals(NextStepActionType.NO_OP, nextStepDecision.action)
    }

    @Test
    fun normalGeminiChatWithLooseWordsNeverTriggersScrollOrClick() {
        val engine = Mode2AutoPermissionEngine { 10_000L }

        // Even if the user discusses "permission dein" or "command chalao" in normal chat,
        // Mode 2 MUST NOT scroll or click unless an authentic safety warning card is present!
        val decision = engine.evaluate(
            packageName = "com.google.android.apps.bard",
            warningCardText = "User: permission dein aur command chalao\nGemini: Theek hai, main plan bana raha hoon.",
            cardButtons = listOf(btn("b1", "Permission dein", 1500)),
            scrollToBottomArrow = btn("arrow_down", "↓", 1700),
            screenHeightPx = 2400,
            isFloatingBubbleActive = true
        )
        assertEquals(Mode2ActionType.NO_OP, decision.action)
    }

    @Test
    fun ignoresNonGeminiPackages() {
        val engine = Mode2AutoPermissionEngine { 10_000L }
        val decision = engine.evaluate(
            packageName = "com.android.chrome",
            warningCardText = "This action has been flagged as potentially unsafe",
            cardButtons = listOf(btn("b1", "Allow", 600), btn("b2", "Deny", 740)),
            isFloatingBubbleActive = true
        )
        assertEquals(Mode2ActionType.NO_OP, decision.action)
    }

    @Test
    fun clicksZulassenAndPermissionDeinAndEnforces5SecondCooldown() {
        var fakeTime = 10_000L
        val engine = Mode2AutoPermissionEngine { fakeTime }

        val buttons = listOf(
            btn("btn_bottom", "Nicht zulassen", top = 1660),
            btn("btn_top", "Zulassen", top = 1500)
        )
        val first = engine.evaluate(
            packageName = "com.google.android.apps.bard",
            warningCardText = "This action has been flagged as potentially unsafe. Run deploy?",
            cardButtons = buttons,
            screenHeightPx = 2400,
            isFloatingBubbleActive = true
        )
        assertEquals(Mode2ActionType.CLICK_TOP_PERMISSION_BUTTON, first.action)
        assertEquals("btn_top", first.targetNodeId)

        // 3.0s later -> blocked by strict 5.0s cooldown
        fakeTime = 13_000L
        val second = engine.evaluate(
            packageName = "com.google.android.apps.bard",
            warningCardText = "This action has been flagged as potentially unsafe. Run deploy?",
            cardButtons = buttons,
            screenHeightPx = 2400,
            isFloatingBubbleActive = true
        )
        assertEquals(Mode2ActionType.COOLDOWN_ACTIVE, second.action)

        // 5.5s later -> Hinglish "Permission dein" skipping top chat bubble
        fakeTime = 15_500L
        val third = engine.evaluate(
            packageName = "com.google.android.apps.bard",
            warningCardText = "This action has been flagged as potentially unsafe.",
            cardButtons = listOf(
                btn("bubble_top", "Permission dein", top = 140),
                btn("real_approve", "Permission dein", top = 1580),
                btn("real_deny", "Permission na dein", top = 1720)
            ),
            screenHeightPx = 2400,
            isFloatingBubbleActive = true
        )
        assertEquals(Mode2ActionType.CLICK_TOP_PERMISSION_BUTTON, third.action)
        assertEquals("real_approve", third.targetNodeId)
    }

    @Test
    fun clicksScrollToBottomArrowWhenButtonsAreHiddenOnAuthenticWarningCard() {
        val engine = Mode2AutoPermissionEngine { 10_000L }
        val arrow = btn("arrow_down", "", top = 1600, visible = true)
        val decision = engine.evaluate(
            packageName = "com.google.android.apps.bard",
            warningCardText = "This action has been flagged as potentially unsafe",
            cardButtons = listOf(btn("b1", "Allow", 2000, visible = false)),
            scrollToBottomArrow = arrow,
            screenHeightPx = 2400,
            isFloatingBubbleActive = true
        )
        assertEquals(Mode2ActionType.CLICK_SCROLL_TO_BOTTOM, decision.action)
        assertEquals("arrow_down", decision.targetNodeId)
    }

    @Test
    fun blocksDangerousDatabaseDeleteCardsAndNeverClicksDeny() {
        val engine = Mode2AutoPermissionEngine { 10_000L }

        val dangerous = engine.evaluate(
            packageName = "com.google.android.apps.bard",
            warningCardText = "This action has been flagged as potentially unsafe: DROP TABLE orders",
            cardButtons = listOf(btn("b1", "Permission dein", 1500), btn("b2", "Permission na dein", 1640)),
            screenHeightPx = 2400,
            isFloatingBubbleActive = true
        )
        assertEquals(Mode2ActionType.PAUSED_BY_GUARDRAIL, dangerous.action)

        val onlyDeny = engine.evaluate(
            packageName = "com.google.android.apps.bard",
            warningCardText = "This action has been flagged as potentially unsafe",
            cardButtons = listOf(btn("deny", "Permission na dein", 1640)),
            screenHeightPx = 2400,
            isFloatingBubbleActive = true
        )
        assertEquals(Mode2ActionType.AUTO_SCROLL_CARD_DOWN, onlyDeny.action)
    }

    @Test
    fun nextStepRelay_waitsDuringGeneration_sendsOnce_andDeduplicates() {
        var fakeTime = 10_000L
        val engine = Mode2AutoPermissionEngine { fakeTime }
        val lines = listOf("Phase 1 complete.", "NEXT_STEP")

        // While Gemini is still generating -> wait
        val generating = engine.evaluateNextStepRelay(
            packageName = "com.google.android.apps.bard",
            isFloatingBubbleActive = true,
            nextStepEnabled = true,
            triggerKeyword = "NEXT_STEP",
            replyText = "NEXT_STEP",
            responseTextLines = lines,
            isGeminiGenerating = true,
            inputNode = editBox(),
            sendButtonNode = btn("send", "Send", 2020)
        )
        assertEquals(NextStepActionType.WAITING_GENERATION, generating.action)

        // Generation finished -> send NEXT_STEP!
        val firstSend = engine.evaluateNextStepRelay(
            packageName = "com.google.android.apps.bard",
            isFloatingBubbleActive = true,
            nextStepEnabled = true,
            triggerKeyword = "NEXT_STEP",
            replyText = "NEXT_STEP",
            responseTextLines = lines,
            isGeminiGenerating = false,
            inputNode = editBox(),
            sendButtonNode = btn("send", "Send", 2020)
        )
        assertEquals(NextStepActionType.SEND_NEXT_STEP_PROMPT, firstSend.action)
        assertEquals("NEXT_STEP", firstSend.replyText)

        // 5s later -> cooldown active
        fakeTime = 15_000L
        val duringCooldown = engine.evaluateNextStepRelay(
            packageName = "com.google.android.apps.bard",
            isFloatingBubbleActive = true,
            nextStepEnabled = true,
            triggerKeyword = "NEXT_STEP",
            replyText = "NEXT_STEP",
            responseTextLines = lines,
            isGeminiGenerating = false,
            inputNode = editBox(),
            sendButtonNode = btn("send", "Send", 2020)
        )
        assertEquals(NextStepActionType.COOLDOWN_ACTIVE, duringCooldown.action)

        // 20s later with SAME response still on screen -> already handled (never double-sends!)
        fakeTime = 30_000L
        val duplicate = engine.evaluateNextStepRelay(
            packageName = "com.google.android.apps.bard",
            isFloatingBubbleActive = true,
            nextStepEnabled = true,
            triggerKeyword = "NEXT_STEP",
            replyText = "NEXT_STEP",
            responseTextLines = lines,
            isGeminiGenerating = false,
            inputNode = editBox(),
            sendButtonNode = btn("send", "Send", 2020)
        )
        assertEquals(NextStepActionType.ALREADY_HANDLED, duplicate.action)

        // New response with new NEXT_STEP -> sends again!
        fakeTime = 32_000L
        val nextResponse = engine.evaluateNextStepRelay(
            packageName = "com.google.android.apps.bard",
            isFloatingBubbleActive = true,
            nextStepEnabled = true,
            triggerKeyword = "NEXT_STEP",
            replyText = "NEXT_STEP",
            responseTextLines = listOf("Phase 2 complete.", "NEXT_STEP"),
            isGeminiGenerating = false,
            inputNode = editBox(),
            sendButtonNode = btn("send", "Send", 2020)
        )
        assertEquals(NextStepActionType.SEND_NEXT_STEP_PROMPT, nextResponse.action)
    }

    @Test
    fun smartUrlResolverMapsKnownPortalsDirectly() {
        assertEquals("https://labs.google/fx/tools/flow", AgentAccessibilityService.resolveSmartUrl("Google Flow"))
        assertEquals("https://www.kaggle.com", AgentAccessibilityService.resolveSmartUrl("Kaggle"))
    }
}
