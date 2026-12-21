package com.gkhackter.aiagent.controller

import com.gkhackter.aiagent.security.SecurityGuardrail

data class UiNodeSnapshot(
    val id: String,
    val text: String,
    val contentDescription: String,
    val className: String,
    val isClickable: Boolean,
    val isVisibleToUser: Boolean,
    val top: Int,
    val left: Int,
    val right: Int,
    val bottom: Int,
    val isEnabled: Boolean = true
)

enum class Mode2ActionType {
    NO_OP,
    CLICK_SCROLL_TO_BOTTOM,
    AUTO_SCROLL_CARD_DOWN,
    CLICK_TOP_PERMISSION_BUTTON,
    PAUSED_BY_GUARDRAIL,
    COOLDOWN_ACTIVE
}

data class Mode2Decision(
    val action: Mode2ActionType,
    val targetNodeId: String? = null,
    val reason: String,
    val matchedLabel: String = ""
)

enum class NextStepActionType {
    NO_OP,
    WAITING_GENERATION,
    COOLDOWN_ACTIVE,
    ALREADY_HANDLED,
    SEND_NEXT_STEP_PROMPT,
    LOCK_PHONE_AND_STOP,
    SCROLL_DOWN_TO_LATEST
}

data class NextStepDecision(
    val action: NextStepActionType,
    val inputNodeId: String? = null,
    val sendButtonNodeId: String? = null,
    val replyText: String = "",
    val reason: String = ""
)

/**
 * Mode 2 (v5.0.2): Unified 100% Offline Gemini Watchdog + Loop-Proof Relay + Auto-Lock (0 API).
 *
 * Hard Guarantees:
 * 1. NEVER fires unless the floating bubble ("गोल घेरा") is actively running (`isFloatingBubbleActive == true`).
 * 2. Strict Gemini package lock (`com.google.android.apps.bard`, `com.google.android.googlequicksearchbox`).
 * 3. Zero false-positive scrolling on normal Gemini chats: requires an authentic Gemini safety-card
 *    warning marker.
 * 4. Loop-Proof 3-Lock Auto Next Step Relay:
 *    - Unique standalone Hindi trigger: "जय राम जी की नेक्स्ट स्टेप भेजो"
 *    - Different auto-reply sent to prompt box: "अगला स्टेप शुरू करो" (never contains the trigger!)
 *    - Ignores Gemini's permanent bottom disclaimer line and deduplicates handled response blocks.
 * 5. Battery-Safe Auto-Lock Trigger:
 *    - Unique standalone Hindi trigger: "जय राम जी की सभी स्टेप पूरे हुए मोबाइल को लॉक करो"
 *    - Immediately locks the phone via AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN and stops bubble.
 */
class Mode2AutoPermissionEngine(
    private val clockMs: () -> Long = { System.currentTimeMillis() }
) {
    @Volatile
    private var lastClickTimestampMs: Long = 0L

    @Volatile
    private var lastScrollTimestampMs: Long = 0L

    @Volatile
    private var lastNextStepSentMs: Long = 0L

    @Volatile
    private var lastLockTimestampMs: Long = 0L

    @Volatile
    private var lockedAwaitingNewReply: Boolean = false

    @Volatile
    private var lastHandledNextStepSignature: String = ""

    @Volatile
    private var lastHandledLockSignature: String = ""

    fun evaluate(
        packageName: String?,
        warningCardText: String,
        cardButtons: List<UiNodeSnapshot>,
        scrollToBottomArrow: UiNodeSnapshot? = null,
        screenHeightPx: Int = 0,
        isFloatingBubbleActive: Boolean = true
    ): Mode2Decision {
        // 0. Strict Active-Bubble Gate: NEVER act in background when floating bubble is OFF
        if (!isFloatingBubbleActive) {
            return Mode2Decision(Mode2ActionType.NO_OP, reason = "फ्लोटिंग गोल घेरा बंद है — वॉचडॉग निष्क्रिय")
        }

        // 1. Strict Package Lock: ONLY Gemini / Google App
        if (packageName !in ALLOWED_GEMINI_PACKAGES) {
            return Mode2Decision(Mode2ActionType.NO_OP, reason = "गैर-Gemini ऐप: $packageName")
        }

        // 2. Cooldown check (5.0s prevents double clicks & rapid loops)
        val now = clockMs()
        if (lastClickTimestampMs > 0L && (now - lastClickTimestampMs) < COOLDOWN_MS) {
            return Mode2Decision(Mode2ActionType.COOLDOWN_ACTIVE, reason = "5-सेकंड कूलडाउन सक्रिय")
        }

        // 3. Strict Gemini permission safety-card warning detection (zero loose chat phrases)
        val lowerCard = warningCardText.lowercase()
        val hasWarning = STRICT_WARNING_MARKERS.any { lowerCard.contains(it) }
        if (!hasWarning) {
            return Mode2Decision(Mode2ActionType.NO_OP, reason = "सुरक्षा चेतावनी कार्ड मौजूद नहीं")
        }

        // 4. Hard Safety Guardrail: NEVER auto-click banking, payment, OTP, Captcha, or DB delete
        val guard = SecurityGuardrail.evaluateScreenAndAction(
            packageName = packageName,
            visibleText = warningCardText,
            setupCompleted = true
        )
        if (!guard.isAllowed) {
            return Mode2Decision(
                Mode2ActionType.PAUSED_BY_GUARDRAIL,
                reason = guard.reason
            )
        }

        val visibleEnabled = cardButtons.filter { it.isVisibleToUser && it.isClickable && it.isEnabled }
        val minApproveTop = if (screenHeightPx > 0) (screenHeightPx * 0.22f).toInt() else 0
        val maxApproveBottom = if (screenHeightPx > 0) (screenHeightPx * 0.90f).toInt() else Int.MAX_VALUE

        // 5. PRIORITY 1: Exact multi-language Approve button match (excluding top chat bubbles & Deny buttons)
        val approveMatches = visibleEnabled.filter { node ->
            val label = (node.text.ifBlank { node.contentDescription }).trim().lowercase()
            if (label.isEmpty() || label.length > 36) return@filter false
            if (DENY_KEYWORDS.any { label.contains(it) }) return@filter false
            val matchesApprove = APPROVE_KEYWORDS.any { label == it || label.contains(it) }
            matchesApprove && node.top >= minApproveTop && node.bottom <= maxApproveBottom
        }.sortedByDescending { it.top }

        if (approveMatches.isNotEmpty()) {
            val target = approveMatches.first()
            lastClickTimestampMs = now
            val lbl = target.text.ifBlank { target.contentDescription }.trim()
            return Mode2Decision(
                Mode2ActionType.CLICK_TOP_PERMISSION_BUTTON,
                targetNodeId = target.id,
                reason = "सीधा अनुमति बटन मिला ('$lbl') — 0 API खर्च क्लिक",
                matchedLabel = lbl
            )
        }

        // 6. PRIORITY 2: Fallback language-independent 2-button vertical lock (strictly 2 stacked buttons)
        val sortedByTop = visibleEnabled.sortedBy { it.top }
        if (sortedByTop.size == 2) {
            val topBtn = sortedByTop[0]
            val bottomBtn = sortedByTop[1]
            val topLabel = (topBtn.text.ifBlank { topBtn.contentDescription }).trim().lowercase()
            if (topBtn.top < bottomBtn.top && DENY_KEYWORDS.none { topLabel.contains(it) }) {
                lastClickTimestampMs = now
                val lbl = topBtn.text.ifBlank { topBtn.contentDescription }.trim()
                return Mode2Decision(
                    Mode2ActionType.CLICK_TOP_PERMISSION_BUTTON,
                    targetNodeId = topBtn.id,
                    reason = "भाषा-मुक्त 2-बटन लॉक सत्यापित — शीर्ष अनुमति बटन क्लिक",
                    matchedLabel = lbl
                )
            }
        }

        // 7. PRIORITY 3: ONLY when authentic safety warning card is visible & buttons are hidden, click ↓ scroll arrow
        if (scrollToBottomArrow != null && scrollToBottomArrow.isVisibleToUser && scrollToBottomArrow.isClickable) {
            if (lastScrollTimestampMs == 0L || (now - lastScrollTimestampMs) >= SCROLL_COOLDOWN_MS) {
                lastScrollTimestampMs = now
                return Mode2Decision(
                    Mode2ActionType.CLICK_SCROLL_TO_BOTTOM,
                    targetNodeId = scrollToBottomArrow.id,
                    reason = "अनुमति बटन नीचे छिपे हैं — ↓ स्क्रॉल बटन क्लिक"
                )
            }
        }

        // 8. Final scroll fallback ONLY while authentic warning card is on screen
        if (lastScrollTimestampMs == 0L || (now - lastScrollTimestampMs) >= SCROLL_COOLDOWN_MS) {
            lastScrollTimestampMs = now
            return Mode2Decision(
                Mode2ActionType.AUTO_SCROLL_CARD_DOWN,
                reason = "अनुमति बटन खोजने के लिए कार्ड नीचे स्क्रॉल कर रहा है"
            )
        }

        return Mode2Decision(
            Mode2ActionType.NO_OP,
            reason = "चेतावनी मिली लेकिन सक्रिय अनुमति बटन अभी नहीं दिखा"
        )
    }

    /**
     * Loop-Proof 0-API Relay + Auto-Lock inside Mode 2:
     * - Filters out Gemini's permanent bottom disclaimer line and the user's own reply text.
     * - Checks AUTO-LOCK trigger FIRST (priority safety).
     * - Matches ONLY standalone trimmed lines (never embedded substrings inside explanations).
     * - Unlocks `lockedAwaitingNewReply` only after Gemini starts generating a new turn or shows
     *   a genuinely different response block.
     */
    fun evaluateNextStepRelay(
        packageName: String?,
        isFloatingBubbleActive: Boolean,
        nextStepEnabled: Boolean,
        triggerKeyword: String,
        replyText: String,
        responseTextLines: List<String>,
        isGeminiGenerating: Boolean,
        inputNode: UiNodeSnapshot?,
        sendButtonNode: UiNodeSnapshot? = null,
        autoLockEnabled: Boolean = true,
        lockTriggerKeyword: String = DEFAULT_LOCK_TRIGGER,
        scrollToBottomArrow: UiNodeSnapshot? = null
    ): NextStepDecision {
        if (!isFloatingBubbleActive) {
            return NextStepDecision(NextStepActionType.NO_OP, reason = "फ्लोटिंग गोल घेरा बंद है")
        }
        if (packageName !in ALLOWED_GEMINI_PACKAGES) {
            return NextStepDecision(NextStepActionType.NO_OP, reason = "गैर-Gemini ऐप")
        }
        if (isGeminiGenerating) {
            // A fresh Gemini generation has begun — unlock the relay for the upcoming completed reply!
            lockedAwaitingNewReply = false
            return NextStepDecision(NextStepActionType.WAITING_GENERATION, reason = "Gemini अभी जवाब लिख रहा है")
        }

        val cleanReply = replyText.trim().ifEmpty { DEFAULT_NEXT_STEP_REPLY }
        // First drop everything AT and BELOW Gemini's permanent bottom disclaimer line
        // (ignores credit limit banners, "ज्यादा एआई क्रेडिट पाएँ", and input box hints!)
        val trimmedList = responseTextLines.map { it.trim() }.filter { it.isNotEmpty() }
        val disclaimerIdx = trimmedList.indexOfLast { isBottomDisclaimerLine(it) }
        val contentAboveDisclaimer = if (disclaimerIdx >= 0) trimmedList.subList(0, disclaimerIdx) else trimmedList

        val filteredLines = contentAboveDisclaimer
            .filter { line ->
                !isInputOrBannerLine(line) &&
                    !normalizeForExactMatch(line).equals(normalizeForExactMatch(cleanReply), ignoreCase = true)
            }

        val now = clockMs()

        // If Gemini shows a circular scroll-to-bottom ↓ arrow (long reply scrolled off screen),
        // tap it FIRST so the bottom of the reply & any trigger line become visible!
        if (scrollToBottomArrow != null && scrollToBottomArrow.isVisibleToUser && scrollToBottomArrow.isClickable) {
            if (lastScrollTimestampMs == 0L || (now - lastScrollTimestampMs) >= SCROLL_COOLDOWN_MS) {
                lastScrollTimestampMs = now
                return NextStepDecision(
                    action = NextStepActionType.SCROLL_DOWN_TO_LATEST,
                    sendButtonNodeId = scrollToBottomArrow.id,
                    reason = "लंबा जवाब नीचे छिपा है — ↓ स्क्रॉल बटन दबाया जा रहा है"
                )
            }
        }

        if (filteredLines.isEmpty()) {
            return NextStepDecision(NextStepActionType.NO_OP, reason = "कोई नया जवाब टेक्स्ट नहीं मिला")
        }

        // Inspect ONLY the bottom tail of the latest visible response (never old scrolled-up history)
        val tailStart = (filteredLines.size - MAX_TAIL_LINES_TO_CHECK).coerceAtLeast(0)
        val tailLines = filteredLines.subList(tailStart, filteredLines.size)

        // Build full bottom-response signature from up to 6 lines preceding the bottom edge
        val sigStart = (filteredLines.size - 6).coerceAtLeast(0)
        val responseSignature = filteredLines.subList(sigStart, filteredLines.size)
            .joinToString("|")
            .take(360)

        // PRIORITY 1: Auto-Lock trigger (when all steps are complete — protects battery while charging)
        if (autoLockEnabled) {
            val cleanLockTrigger = normalizeForExactMatch(lockTriggerKeyword.ifBlank { DEFAULT_LOCK_TRIGGER })
            val lockMatchIdx = tailLines.indexOfLast { line ->
                normalizeForExactMatch(line).equals(cleanLockTrigger, ignoreCase = true)
            }
            if (lockMatchIdx >= 0) {
                if (lastLockTimestampMs > 0L && (now - lastLockTimestampMs) < LOCK_COOLDOWN_MS) {
                    return NextStepDecision(NextStepActionType.COOLDOWN_ACTIVE, reason = "ऑटो-लॉक कूलडाउन सक्रिय")
                }
                if (responseSignature.isNotEmpty() && responseSignature == lastHandledLockSignature) {
                    return NextStepDecision(NextStepActionType.ALREADY_HANDLED, reason = "ऑटो-लॉक पहले ही चलाया जा चुका है")
                }
                lastLockTimestampMs = now
                lastHandledLockSignature = responseSignature
                return NextStepDecision(
                    action = NextStepActionType.LOCK_PHONE_AND_STOP,
                    reason = "सभी स्टेप पूरे हुए — फ़ोन सुरक्षित लॉक किया जा रहा है (0 API)"
                )
            }
        }

        // PRIORITY 2: Auto Next Step Relay
        if (!nextStepEnabled) {
            return NextStepDecision(NextStepActionType.NO_OP, reason = "Auto Next Step बंद है")
        }

        val cleanTrigger = normalizeForExactMatch(triggerKeyword.ifBlank { DEFAULT_NEXT_STEP_TRIGGER })
        val matchedTailIdx = tailLines.indexOfLast { line ->
            normalizeForExactMatch(line).equals(cleanTrigger, ignoreCase = true)
        }
        if (matchedTailIdx < 0) {
            return NextStepDecision(NextStepActionType.NO_OP, reason = "ट्रिगर '$triggerKeyword' आख़िरी लाइनों में नहीं मिला")
        }

        if (responseSignature.isNotEmpty() && responseSignature == lastHandledNextStepSignature) {
            return NextStepDecision(NextStepActionType.ALREADY_HANDLED, reason = "यह जवाब पहले भेजा जा चुका है")
        }

        if (lockedAwaitingNewReply && responseSignature == lastHandledNextStepSignature) {
            return NextStepDecision(NextStepActionType.ALREADY_HANDLED, reason = "नए जवाब का इंतज़ार है")
        }

        if (lastNextStepSentMs > 0L && (now - lastNextStepSentMs) < NEXT_STEP_COOLDOWN_MS) {
            return NextStepDecision(NextStepActionType.COOLDOWN_ACTIVE, reason = "Next Step कूलडाउन सक्रिय")
        }

        val targetInput = inputNode
        if (targetInput == null || !targetInput.isVisibleToUser || !targetInput.isEnabled) {
            return NextStepDecision(NextStepActionType.NO_OP, reason = "Gemini प्रॉम्प्ट बॉक्स नहीं मिला")
        }

        // Unlock & record this exact response signature forever until a brand-new response appears
        lockedAwaitingNewReply = true
        lastHandledNextStepSignature = responseSignature
        lastNextStepSentMs = now
        return NextStepDecision(
            action = NextStepActionType.SEND_NEXT_STEP_PROMPT,
            inputNodeId = targetInput.id,
            sendButtonNodeId = sendButtonNode?.takeIf { it.isVisibleToUser && it.isClickable && it.isEnabled }?.id,
            replyText = cleanReply,
            reason = "'$triggerKeyword' मिला — '$cleanReply' भेजने के लिए तैयार (0 API)"
        )
    }

    private fun isBottomDisclaimerLine(line: String): Boolean {
        val lower = line.lowercase()
        return DISCLAIMER_MARKERS.any { lower.contains(it) }
    }

    private fun isInputOrBannerLine(line: String): Boolean {
        val lower = line.lowercase()
        return INPUT_BANNER_MARKERS.any { lower.contains(it) }
    }

    private fun normalizeForExactMatch(raw: String): String {
        return raw.trim()
            .trimEnd('.', '।', '!', '?', ':', ',', ';', '"', '\'', ')', '(')
            .trimStart('"', '\'', '(', '`')
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    fun resetStateForTest() {
        lastClickTimestampMs = 0L
        lastScrollTimestampMs = 0L
        lastNextStepSentMs = 0L
        lastLockTimestampMs = 0L
        lockedAwaitingNewReply = false
        lastHandledNextStepSignature = ""
        lastHandledLockSignature = ""
    }

    fun resetCooldownForTest() = resetStateForTest()

    companion object {
        val ALLOWED_GEMINI_PACKAGES = setOf(
            "com.google.android.apps.bard",
            "com.google.android.googlequicksearchbox"
        )
        const val FLAGGED_WARNING_TEXT = "This action has been flagged as potentially unsafe"
        const val DEFAULT_NEXT_STEP_TRIGGER = "जय राम जी की नेक्स्ट स्टेप भेजो"
        const val DEFAULT_NEXT_STEP_REPLY = "अगला स्टेप शुरू करो"
        const val DEFAULT_LOCK_TRIGGER = "जय राम जी की सभी स्टेप पूरे हुए मोबाइल को लॉक करो"
        const val COOLDOWN_MS = 5_000L
        const val SCROLL_COOLDOWN_MS = 1_800L
        const val NEXT_STEP_COOLDOWN_MS = 15_000L
        const val LOCK_COOLDOWN_MS = 30_000L
        private const val MAX_TAIL_LINES_TO_CHECK = 20

        private val DISCLAIMER_MARKERS = listOf(
            "gemini एक एआई है",
            "इससे ग़लतियाँ हो सकती हैं",
            "इससे गलतियां हो सकती हैं",
            "gemini is ai and can make mistakes",
            "can make mistakes, so double-check",
            "आगे क्या",
            "ask gemini"
        )

        private val INPUT_BANNER_MARKERS = listOf(
            "तय सीमा से ज़्यादा इस्तेमाल",
            "तय सीमा से ज्यादा इस्तेमाल",
            "ज़्यादा एआई क्रेडिट पाएँ",
            "ज्यादा एआई क्रेडिट पाएं",
            "आगे क्या करना है",
            "get more ai credits",
            "usage limit"
        )

        /**
         * Strict Gemini safety-card markers ONLY.
         * Deliberately excludes loose chat words so normal Gemini conversations NEVER trigger false scrolls.
         */
        val STRICT_WARNING_MARKERS = listOf(
            "this action has been flagged as potentially unsafe",
            "flagged as potentially unsafe",
            "potentially unsafe",
            "risks ko review karein",
            "risiken ansehen",
            "kya aap is kaaryavaahi",
            "überprüfe aktionen und informationen",
            "संभावित रूप से असुरक्षित"
        )

        val APPROVE_KEYWORDS = listOf(
            "permission dein",
            "zulassen",
            "allow",
            "permitir",
            "autoriser",
            "consentir",
            "अनुमति दें",
            "इजाज़त दें",
            "आगे बढ़ें"
        )

        val DENY_KEYWORDS = listOf(
            "permission na dein",
            "nicht zulassen",
            "don't allow",
            "do not allow",
            "deny",
            "cancel",
            "reject",
            "अनुमति न दें",
            "मना करें",
            "रद्द"
        )

        val GENERATING_STOP_KEYWORDS = listOf(
            "stop generating",
            "stop response",
            "रोकें",
            "जवाब रोकें"
        )

        val SEND_BUTTON_KEYWORDS = listOf(
            "send",
            "submit",
            "भेजें",
            "send message",
            "send prompt"
        )
    }
}
