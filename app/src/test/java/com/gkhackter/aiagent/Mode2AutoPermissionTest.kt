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
    fun bubbleOff_blocksWatchdogNextStepAndAutoLockCompletely() {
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
            triggerKeyword = Mode2AutoPermissionEngine.DEFAULT_NEXT_STEP_TRIGGER,
            replyText = Mode2AutoPermissionEngine.DEFAULT_NEXT_STEP_REPLY,
            responseTextLines = listOf("स्टेप 1 पूरा हुआ।", Mode2AutoPermissionEngine.DEFAULT_NEXT_STEP_TRIGGER),
            isGeminiGenerating = false,
            inputNode = editBox(),
            sendButtonNode = btn("send", "Send", 2020)
        )
        assertEquals(NextStepActionType.NO_OP, nextStepDecision.action)

        val lockDecision = engine.evaluateNextStepRelay(
            packageName = "com.google.android.apps.bard",
            isFloatingBubbleActive = false,
            nextStepEnabled = true,
            triggerKeyword = Mode2AutoPermissionEngine.DEFAULT_NEXT_STEP_TRIGGER,
            replyText = Mode2AutoPermissionEngine.DEFAULT_NEXT_STEP_REPLY,
            responseTextLines = listOf(Mode2AutoPermissionEngine.DEFAULT_LOCK_TRIGGER),
            isGeminiGenerating = false,
            inputNode = editBox(),
            autoLockEnabled = true,
            lockTriggerKeyword = Mode2AutoPermissionEngine.DEFAULT_LOCK_TRIGGER
        )
        assertEquals(NextStepActionType.NO_OP, lockDecision.action)
    }

    @Test
    fun normalGeminiChatWithLooseWordsNeverTriggersScrollOrClick() {
        val engine = Mode2AutoPermissionEngine { 10_000L }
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

        fakeTime = 13_000L
        val second = engine.evaluate(
            packageName = "com.google.android.apps.bard",
            warningCardText = "This action has been flagged as potentially unsafe. Run deploy?",
            cardButtons = buttons,
            screenHeightPx = 2400,
            isFloatingBubbleActive = true
        )
        assertEquals(Mode2ActionType.COOLDOWN_ACTIVE, second.action)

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
    fun nextStepRelay_filtersDisclaimer_ignoresEmbeddedText_sendsDifferentReply_andNeverLoops() {
        var fakeTime = 10_000L
        val engine = Mode2AutoPermissionEngine { fakeTime }

        // Embedded inside a sentence explanation -> MUST NOT trigger!
        val embedded = engine.evaluateNextStepRelay(
            packageName = "com.google.android.apps.bard",
            isFloatingBubbleActive = true,
            nextStepEnabled = true,
            triggerKeyword = Mode2AutoPermissionEngine.DEFAULT_NEXT_STEP_TRIGGER,
            replyText = Mode2AutoPermissionEngine.DEFAULT_NEXT_STEP_REPLY,
            responseTextLines = listOf(
                "उदाहरण के लिए आप '${Mode2AutoPermissionEngine.DEFAULT_NEXT_STEP_TRIGGER}' लिख सकते हैं।",
                "Gemini एक एआई है और इससे ग़लतियाँ हो सकती हैं।",
                "आगे क्या ..."
            ),
            isGeminiGenerating = false,
            inputNode = editBox(),
            sendButtonNode = btn("send", "Send", 2020)
        )
        assertEquals(NextStepActionType.NO_OP, embedded.action)

        // Authentic standalone trigger line right above Gemini disclaimer
        val realLines = listOf(
            "फेज़ 1 का काम पूरा हो गया।",
            Mode2AutoPermissionEngine.DEFAULT_NEXT_STEP_TRIGGER,
            "Gemini एक एआई है और इससे ग़लतियाँ हो सकती हैं।",
            "आगे क्या ..."
        )

        // Still generating -> wait
        val gen = engine.evaluateNextStepRelay(
            packageName = "com.google.android.apps.bard",
            isFloatingBubbleActive = true,
            nextStepEnabled = true,
            triggerKeyword = Mode2AutoPermissionEngine.DEFAULT_NEXT_STEP_TRIGGER,
            replyText = Mode2AutoPermissionEngine.DEFAULT_NEXT_STEP_REPLY,
            responseTextLines = realLines,
            isGeminiGenerating = true,
            inputNode = editBox(),
            sendButtonNode = btn("send", "Send", 2020)
        )
        assertEquals(NextStepActionType.WAITING_GENERATION, gen.action)

        // Done generating -> sends DIFFERENT reply text ("अगला स्टेप शुरू करो")
        val firstSend = engine.evaluateNextStepRelay(
            packageName = "com.google.android.apps.bard",
            isFloatingBubbleActive = true,
            nextStepEnabled = true,
            triggerKeyword = Mode2AutoPermissionEngine.DEFAULT_NEXT_STEP_TRIGGER,
            replyText = Mode2AutoPermissionEngine.DEFAULT_NEXT_STEP_REPLY,
            responseTextLines = realLines,
            isGeminiGenerating = false,
            inputNode = editBox(),
            sendButtonNode = btn("send", "Send", 2020)
        )
        assertEquals(NextStepActionType.SEND_NEXT_STEP_PROMPT, firstSend.action)
        assertEquals(Mode2AutoPermissionEngine.DEFAULT_NEXT_STEP_REPLY, firstSend.replyText)

        // 30s later, even after our own sent bubble ("अगला स्टेप शुरू करो") appears below -> NEVER loops!
        fakeTime = 40_000L
        val afterReplySent = engine.evaluateNextStepRelay(
            packageName = "com.google.android.apps.bard",
            isFloatingBubbleActive = true,
            nextStepEnabled = true,
            triggerKeyword = Mode2AutoPermissionEngine.DEFAULT_NEXT_STEP_TRIGGER,
            replyText = Mode2AutoPermissionEngine.DEFAULT_NEXT_STEP_REPLY,
            responseTextLines = realLines + Mode2AutoPermissionEngine.DEFAULT_NEXT_STEP_REPLY,
            isGeminiGenerating = false,
            inputNode = editBox(),
            sendButtonNode = btn("send", "Send", 2020)
        )
        assertEquals(NextStepActionType.ALREADY_HANDLED, afterReplySent.action)

        // Brand-new response for Phase 2 -> triggers cleanly again!
        fakeTime = 45_000L
        val phase2 = engine.evaluateNextStepRelay(
            packageName = "com.google.android.apps.bard",
            isFloatingBubbleActive = true,
            nextStepEnabled = true,
            triggerKeyword = Mode2AutoPermissionEngine.DEFAULT_NEXT_STEP_TRIGGER,
            replyText = Mode2AutoPermissionEngine.DEFAULT_NEXT_STEP_REPLY,
            responseTextLines = listOf(
                "फेज़ 2 का काम पूरा हो गया।",
                Mode2AutoPermissionEngine.DEFAULT_NEXT_STEP_TRIGGER,
                "Gemini एक एआई है और इससे ग़लतियाँ हो सकती हैं।"
            ),
            isGeminiGenerating = false,
            inputNode = editBox(),
            sendButtonNode = btn("send", "Send", 2020)
        )
        assertEquals(NextStepActionType.SEND_NEXT_STEP_PROMPT, phase2.action)
    }

    @Test
    fun autoLockTrigger_takesPriorityAndFiresOnce() {
        var fakeTime = 10_000L
        val engine = Mode2AutoPermissionEngine { fakeTime }
        val lines = listOf(
            "सभी काम सत्यापित हो गए हैं।",
            Mode2AutoPermissionEngine.DEFAULT_NEXT_STEP_TRIGGER,
            Mode2AutoPermissionEngine.DEFAULT_LOCK_TRIGGER,
            "Gemini एक एआई है और इससे ग़लतियाँ हो सकती हैं।"
        )

        val lock1 = engine.evaluateNextStepRelay(
            packageName = "com.google.android.apps.bard",
            isFloatingBubbleActive = true,
            nextStepEnabled = true,
            triggerKeyword = Mode2AutoPermissionEngine.DEFAULT_NEXT_STEP_TRIGGER,
            replyText = Mode2AutoPermissionEngine.DEFAULT_NEXT_STEP_REPLY,
            responseTextLines = lines,
            isGeminiGenerating = false,
            inputNode = editBox(),
            autoLockEnabled = true,
            lockTriggerKeyword = Mode2AutoPermissionEngine.DEFAULT_LOCK_TRIGGER
        )
        assertEquals(NextStepActionType.LOCK_PHONE_AND_STOP, lock1.action)

        // 45s later with same screen -> ALREADY_HANDLED (never loops!)
        fakeTime = 55_000L
        val lock2 = engine.evaluateNextStepRelay(
            packageName = "com.google.android.apps.bard",
            isFloatingBubbleActive = true,
            nextStepEnabled = true,
            triggerKeyword = Mode2AutoPermissionEngine.DEFAULT_NEXT_STEP_TRIGGER,
            replyText = Mode2AutoPermissionEngine.DEFAULT_NEXT_STEP_REPLY,
            responseTextLines = lines,
            isGeminiGenerating = false,
            inputNode = editBox(),
            autoLockEnabled = true,
            lockTriggerKeyword = Mode2AutoPermissionEngine.DEFAULT_LOCK_TRIGGER
        )
        assertEquals(NextStepActionType.ALREADY_HANDLED, lock2.action)
    }

    @Test
    fun nextStepRelay_ignoresCreditBannerBelowDisclaimer_checks20Lines_andClicksScrollArrow() {
        var fakeTime = 10_000L
        val engine = Mode2AutoPermissionEngine { fakeTime }

        // Simulates exact Screenshot_20261221-180637.png layout with credit limit banner below disclaimer
        val screenshotLines = buildList {
            add("लाइव लूप टेस्ट — स्टेप 1 / 4")
            add(Mode2AutoPermissionEngine.DEFAULT_NEXT_STEP_TRIGGER)
            repeat(12) { add("अतिरिक्त जानकारी लाइन #$it") }
            add("Gemini एक एआई है और इससे ग़लतियाँ हो सकती हैं।")
            add("तय सीमा से ज़्यादा इस्तेमाल ...")
            add("ज़्यादा एआई क्रेडिट पाएँ")
            add("आगे क्या करना है?")
        }

        // First: if circular scroll-to-bottom ↓ arrow is visible, tap it FIRST!
        val scrollArrow = btn("arrow_down", "↓", 1700)
        val scrollDecision = engine.evaluateNextStepRelay(
            packageName = "com.google.android.apps.bard",
            isFloatingBubbleActive = true,
            nextStepEnabled = true,
            triggerKeyword = Mode2AutoPermissionEngine.DEFAULT_NEXT_STEP_TRIGGER,
            replyText = Mode2AutoPermissionEngine.DEFAULT_NEXT_STEP_REPLY,
            responseTextLines = screenshotLines,
            isGeminiGenerating = false,
            inputNode = editBox(),
            sendButtonNode = btn("send", "Send", 2020),
            scrollToBottomArrow = scrollArrow
        )
        assertEquals(NextStepActionType.SCROLL_DOWN_TO_LATEST, scrollDecision.action)

        // Second: once at bottom (no ↓ arrow), trigger found even 13 lines above disclaimer!
        fakeTime = 12_500L
        val sendDecision = engine.evaluateNextStepRelay(
            packageName = "com.google.android.apps.bard",
            isFloatingBubbleActive = true,
            nextStepEnabled = true,
            triggerKeyword = Mode2AutoPermissionEngine.DEFAULT_NEXT_STEP_TRIGGER,
            replyText = Mode2AutoPermissionEngine.DEFAULT_NEXT_STEP_REPLY,
            responseTextLines = screenshotLines,
            isGeminiGenerating = false,
            inputNode = editBox(),
            sendButtonNode = btn("send", "Send", 2020),
            scrollToBottomArrow = null
        )
        assertEquals(NextStepActionType.SEND_NEXT_STEP_PROMPT, sendDecision.action)
        assertEquals(Mode2AutoPermissionEngine.DEFAULT_NEXT_STEP_REPLY, sendDecision.replyText)
    }

    @Test
    fun smartUrlResolverMapsKnownPortalsDirectly() {
        assertEquals("https://labs.google/fx/tools/flow", AgentAccessibilityService.resolveSmartUrl("Google Flow"))
        assertEquals("https://www.kaggle.com", AgentAccessibilityService.resolveSmartUrl("Kaggle"))
    }
}
