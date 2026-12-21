package com.gkhackter.aiagent

import com.gkhackter.aiagent.agent.AgentRuntimeState
import com.gkhackter.aiagent.controller.Mode2ActionType
import com.gkhackter.aiagent.controller.Mode2AutoPermissionEngine
import com.gkhackter.aiagent.controller.NextStepActionType
import com.gkhackter.aiagent.controller.UiNodeSnapshot
import com.gkhackter.aiagent.security.GuardrailOutcome
import com.gkhackter.aiagent.security.SecurityGuardrail
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * PHASE 0 — STEP 1: IMMUTABLE FROZEN CORE CONTRACT TEST (v5.0.3 Baseline).
 *
 * Locks all live-verified v5.0.3 invariants so no future phase (Phases 1–6)
 * can accidentally regress them:
 * 1. Active-Bubble Gate ("गोल घेरा"): Mode 2 Watchdog, Next Step Relay, and Auto-Lock
 *    NEVER fire when the floating bubble is OFF.
 * 2. Strict Gemini Package Lock: NEVER fires on non-Gemini apps.
 * 3. Frozen Hindi Triggers & Distinct Auto-Reply (zero self-looping).
 * 4. Auto-Lock Priority over Next Step Relay.
 * 5. Scroll-to-Bottom Arrow (↓) Priority on long Gemini responses.
 * 6. Disclaimer Cutoff, Credit-Limit Banner Filter, and 20-Line Tail Scan.
 * 7. Hard Security Guardrail Freeze for UPI/Banking/OTP/Passwords.
 */
class FrozenCoreContractTest {

    private val geminiPkg = "com.google.android.apps.bard"

    private fun fakeInputNode() = UiNodeSnapshot(
        id = "input_box",
        text = "",
        contentDescription = "Ask Gemini",
        className = "android.widget.EditText",
        isClickable = true,
        isVisibleToUser = true,
        top = 1800,
        left = 40,
        right = 900,
        bottom = 1950
    )

    private fun fakeSendNode() = UiNodeSnapshot(
        id = "send_btn",
        text = "",
        contentDescription = "Send",
        className = "android.widget.ImageButton",
        isClickable = true,
        isVisibleToUser = true,
        top = 1800,
        left = 910,
        right = 1040,
        bottom = 1950
    )

    private fun fakeScrollArrow() = UiNodeSnapshot(
        id = "scroll_down_arrow",
        text = "",
        contentDescription = "Scroll to bottom",
        className = "android.widget.ImageButton",
        isClickable = true,
        isVisibleToUser = true,
        top = 1620,
        left = 480,
        right = 600,
        bottom = 1740
    )

    @Test
    fun frozenContract_defaultHindiTriggersAndDistinctReplyAreImmutable() {
        assertEquals("जय राम जी की नेक्स्ट स्टेप भेजो", Mode2AutoPermissionEngine.DEFAULT_NEXT_STEP_TRIGGER)
        assertEquals("अगला स्टेप शुरू करो", Mode2AutoPermissionEngine.DEFAULT_NEXT_STEP_REPLY)
        assertEquals(
            "जय राम जी की सभी स्टेप पूरे हुए मोबाइल को लॉक करो",
            Mode2AutoPermissionEngine.DEFAULT_LOCK_TRIGGER
        )
        assertNotEquals(
            Mode2AutoPermissionEngine.DEFAULT_NEXT_STEP_TRIGGER,
            Mode2AutoPermissionEngine.DEFAULT_NEXT_STEP_REPLY
        )
    }

    @Test
    fun frozenContract_activeBubbleGateBlocksAllMode2ActionsWhenOff() {
        var now = 10_000L
        val engine = Mode2AutoPermissionEngine(clockMs = { now })

        // Permission watchdog must NO_OP when bubble is OFF
        val permDecision = engine.evaluate(
            packageName = geminiPkg,
            warningCardText = "This action has been flagged as potentially unsafe",
            cardButtons = listOf(
                UiNodeSnapshot(
                    id = "approve_btn",
                    text = "Permission dein",
                    contentDescription = "Permission dein",
                    className = "android.widget.Button",
                    isClickable = true,
                    isVisibleToUser = true,
                    top = 400,
                    left = 100,
                    right = 500,
                    bottom = 520
                )
            ),
            isFloatingBubbleActive = false
        )
        assertEquals(Mode2ActionType.NO_OP, permDecision.action)

        // Next Step Relay must NO_OP when bubble is OFF
        val nextDecision = engine.evaluateNextStepRelay(
            packageName = geminiPkg,
            isFloatingBubbleActive = false,
            nextStepEnabled = true,
            triggerKeyword = Mode2AutoPermissionEngine.DEFAULT_NEXT_STEP_TRIGGER,
            replyText = Mode2AutoPermissionEngine.DEFAULT_NEXT_STEP_REPLY,
            responseTextLines = listOf("स्टेप 1 पूरा हुआ", Mode2AutoPermissionEngine.DEFAULT_NEXT_STEP_TRIGGER),
            isGeminiGenerating = false,
            inputNode = fakeInputNode(),
            sendButtonNode = fakeSendNode()
        )
        assertEquals(NextStepActionType.NO_OP, nextDecision.action)

        // Auto-Lock must NO_OP when bubble is OFF
        val lockDecision = engine.evaluateNextStepRelay(
            packageName = geminiPkg,
            isFloatingBubbleActive = false,
            nextStepEnabled = true,
            triggerKeyword = Mode2AutoPermissionEngine.DEFAULT_NEXT_STEP_TRIGGER,
            replyText = Mode2AutoPermissionEngine.DEFAULT_NEXT_STEP_REPLY,
            responseTextLines = listOf(Mode2AutoPermissionEngine.DEFAULT_LOCK_TRIGGER),
            isGeminiGenerating = false,
            inputNode = fakeInputNode(),
            sendButtonNode = fakeSendNode(),
            autoLockEnabled = true
        )
        assertEquals(NextStepActionType.NO_OP, lockDecision.action)
    }

    @Test
    fun frozenContract_strictGeminiPackageLockRejectsOtherApps() {
        val engine = Mode2AutoPermissionEngine(clockMs = { 50_000L })
        val nonGeminiPackages = listOf(
            "com.whatsapp",
            "com.android.chrome",
            "com.android.settings",
            "com.phonepe.app"
        )
        for (pkg in nonGeminiPackages) {
            val relay = engine.evaluateNextStepRelay(
                packageName = pkg,
                isFloatingBubbleActive = true,
                nextStepEnabled = true,
                triggerKeyword = Mode2AutoPermissionEngine.DEFAULT_NEXT_STEP_TRIGGER,
                replyText = Mode2AutoPermissionEngine.DEFAULT_NEXT_STEP_REPLY,
                responseTextLines = listOf(Mode2AutoPermissionEngine.DEFAULT_NEXT_STEP_TRIGGER),
                isGeminiGenerating = false,
                inputNode = fakeInputNode(),
                sendButtonNode = fakeSendNode()
            )
            assertEquals("Package $pkg must be ignored", NextStepActionType.NO_OP, relay.action)
        }
    }

    @Test
    fun frozenContract_autoLockAlwaysOverridesNextStepRelay() {
        val engine = Mode2AutoPermissionEngine(clockMs = { 80_000L })
        val decision = engine.evaluateNextStepRelay(
            packageName = geminiPkg,
            isFloatingBubbleActive = true,
            nextStepEnabled = true,
            triggerKeyword = Mode2AutoPermissionEngine.DEFAULT_NEXT_STEP_TRIGGER,
            replyText = Mode2AutoPermissionEngine.DEFAULT_NEXT_STEP_REPLY,
            responseTextLines = listOf(
                "सभी 4 स्टेप पूरे हो गए।",
                Mode2AutoPermissionEngine.DEFAULT_NEXT_STEP_TRIGGER,
                Mode2AutoPermissionEngine.DEFAULT_LOCK_TRIGGER,
                "Gemini एक एआई है और इससे ग़लतियाँ हो सकती हैं।"
            ),
            isGeminiGenerating = false,
            inputNode = fakeInputNode(),
            sendButtonNode = fakeSendNode(),
            autoLockEnabled = true
        )
        assertEquals(NextStepActionType.LOCK_PHONE_AND_STOP, decision.action)
    }

    @Test
    fun frozenContract_scrollArrowTappedFirstBeforeReadingTail() {
        val engine = Mode2AutoPermissionEngine(clockMs = { 100_000L })
        val decision = engine.evaluateNextStepRelay(
            packageName = geminiPkg,
            isFloatingBubbleActive = true,
            nextStepEnabled = true,
            triggerKeyword = Mode2AutoPermissionEngine.DEFAULT_NEXT_STEP_TRIGGER,
            replyText = Mode2AutoPermissionEngine.DEFAULT_NEXT_STEP_REPLY,
            responseTextLines = listOf("लंबा जवाब चल रहा है...", "नीचे और टेक्स्ट है"),
            isGeminiGenerating = false,
            inputNode = fakeInputNode(),
            sendButtonNode = fakeSendNode(),
            scrollToBottomArrow = fakeScrollArrow()
        )
        assertEquals(NextStepActionType.SCROLL_DOWN_TO_LATEST, decision.action)
        assertEquals("scroll_down_arrow", decision.sendButtonNodeId)
    }

    @Test
    fun frozenContract_disclaimerCutoffAndBannerFilterWorkAcross20TailLines() {
        val engine = Mode2AutoPermissionEngine(clockMs = { 150_000L })
        val lines = mutableListOf(
            "स्टेप 2 पूरा हुआ",
            Mode2AutoPermissionEngine.DEFAULT_NEXT_STEP_TRIGGER
        )
        // Add 15 filler lines after trigger (still within 20-line tail window above disclaimer)
        repeat(15) { idx -> lines.add("सारांश बिंदु ${idx + 1}") }
        // Add Gemini disclaimer + credit-limit banner + input prompt below it
        lines.add("Gemini एक एआई है और इससे ग़लतियाँ हो सकती हैं।")
        lines.add("तय सीमा से ज़्यादा इस्तेमाल ...")
        lines.add("ज़्यादा एआई क्रेडिट पाएँ")
        lines.add("आगे क्या करना है?")

        val decision = engine.evaluateNextStepRelay(
            packageName = geminiPkg,
            isFloatingBubbleActive = true,
            nextStepEnabled = true,
            triggerKeyword = Mode2AutoPermissionEngine.DEFAULT_NEXT_STEP_TRIGGER,
            replyText = Mode2AutoPermissionEngine.DEFAULT_NEXT_STEP_REPLY,
            responseTextLines = lines,
            isGeminiGenerating = false,
            inputNode = fakeInputNode(),
            sendButtonNode = fakeSendNode()
        )
        assertEquals(NextStepActionType.SEND_NEXT_STEP_PROMPT, decision.action)
        assertEquals(Mode2AutoPermissionEngine.DEFAULT_NEXT_STEP_REPLY, decision.replyText)
    }

    @Test
    fun frozenContract_noSelfLoopUntilFreshGeminiGenerationStarts() {
        var now = 200_000L
        val engine = Mode2AutoPermissionEngine(clockMs = { now })

        val lines = listOf(
            "बैच 1 पूरा हुआ",
            Mode2AutoPermissionEngine.DEFAULT_NEXT_STEP_TRIGGER,
            "Gemini एक एआई है और इससे ग़लतियाँ हो सकती हैं।"
        )

        // 1. First fire succeeds
        val first = engine.evaluateNextStepRelay(
            packageName = geminiPkg,
            isFloatingBubbleActive = true,
            nextStepEnabled = true,
            triggerKeyword = Mode2AutoPermissionEngine.DEFAULT_NEXT_STEP_TRIGGER,
            replyText = Mode2AutoPermissionEngine.DEFAULT_NEXT_STEP_REPLY,
            responseTextLines = lines,
            isGeminiGenerating = false,
            inputNode = fakeInputNode(),
            sendButtonNode = fakeSendNode()
        )
        assertEquals(NextStepActionType.SEND_NEXT_STEP_PROMPT, first.action)

        // 2. Even 60 seconds later on the same screen, must NOT self-loop
        now += 60_000L
        val second = engine.evaluateNextStepRelay(
            packageName = geminiPkg,
            isFloatingBubbleActive = true,
            nextStepEnabled = true,
            triggerKeyword = Mode2AutoPermissionEngine.DEFAULT_NEXT_STEP_TRIGGER,
            replyText = Mode2AutoPermissionEngine.DEFAULT_NEXT_STEP_REPLY,
            responseTextLines = lines + Mode2AutoPermissionEngine.DEFAULT_NEXT_STEP_REPLY,
            isGeminiGenerating = false,
            inputNode = fakeInputNode(),
            sendButtonNode = fakeSendNode()
        )
        assertNotEquals(NextStepActionType.SEND_NEXT_STEP_PROMPT, second.action)

        // 3. Gemini starts generating -> unlocks; then new reply fires cleanly
        now += 2_000L
        val generating = engine.evaluateNextStepRelay(
            packageName = geminiPkg,
            isFloatingBubbleActive = true,
            nextStepEnabled = true,
            triggerKeyword = Mode2AutoPermissionEngine.DEFAULT_NEXT_STEP_TRIGGER,
            replyText = Mode2AutoPermissionEngine.DEFAULT_NEXT_STEP_REPLY,
            responseTextLines = lines,
            isGeminiGenerating = true,
            inputNode = fakeInputNode(),
            sendButtonNode = fakeSendNode()
        )
        assertEquals(NextStepActionType.WAITING_GENERATION, generating.action)

        now += 20_000L
        val third = engine.evaluateNextStepRelay(
            packageName = geminiPkg,
            isFloatingBubbleActive = true,
            nextStepEnabled = true,
            triggerKeyword = Mode2AutoPermissionEngine.DEFAULT_NEXT_STEP_TRIGGER,
            replyText = Mode2AutoPermissionEngine.DEFAULT_NEXT_STEP_REPLY,
            responseTextLines = listOf(
                "बैच 2 पूरा हुआ",
                Mode2AutoPermissionEngine.DEFAULT_NEXT_STEP_TRIGGER,
                "Gemini एक एआई है और इससे ग़लतियाँ हो सकती हैं।"
            ),
            isGeminiGenerating = false,
            inputNode = fakeInputNode(),
            sendButtonNode = fakeSendNode()
        )
        assertEquals(NextStepActionType.SEND_NEXT_STEP_PROMPT, third.action)
    }

    @Test
    fun frozenContract_securityGuardrailAlwaysBlocksUpiBankingOtpAndPasswords() {
        // UPI app blocked
        val upi = SecurityGuardrail.evaluateScreenAndAction(
            packageName = "com.phonepe.app",
            visibleText = "Pay Now ₹500"
        )
        assertFalse(upi.isAllowed)

        // SMS app permanently blocked & non-overridable even when sensitiveOverrideActive = true
        val sms = SecurityGuardrail.evaluateScreenAndAction(
            packageName = "com.google.android.apps.messaging",
            visibleText = "Your OTP is 482910",
            sensitiveOverrideActive = true
        )
        assertEquals(GuardrailOutcome.BLOCK_PACKAGE, sms.outcome)
        assertFalse(sms.isUserOverridable)

        // OTP prompt inside any other app pauses & is strictly non-overridable
        val otp = SecurityGuardrail.evaluateScreenAndAction(
            packageName = "com.example.app",
            visibleText = "Enter OTP 482910",
            sensitiveOverrideActive = true
        )
        assertEquals(GuardrailOutcome.PAUSE_CAPTCHA_OR_OTP, otp.outcome)
        assertFalse(otp.isUserOverridable)

        // Password field paused
        val password = SecurityGuardrail.evaluateScreenAndAction(
            packageName = "com.example.app",
            visibleText = "Enter Password",
            isPasswordField = true
        )
        assertEquals(GuardrailOutcome.PAUSE_PASSWORD_FIELD, password.outcome)
    }

    @Test
    fun frozenContract_runtimeStateBubbleFlagDefaultsOff() {
        AgentRuntimeState.setFloatingBubbleActive(false)
        assertFalse(AgentRuntimeState.isFloatingBubbleActive.value)
        AgentRuntimeState.setFloatingBubbleActive(true)
        assertTrue(AgentRuntimeState.isFloatingBubbleActive.value)
        AgentRuntimeState.setFloatingBubbleActive(false)
    }
}
