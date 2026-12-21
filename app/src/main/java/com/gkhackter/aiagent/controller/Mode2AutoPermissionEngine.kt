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
    SEND_NEXT_STEP_PROMPT
}

data class NextStepDecision(
    val action: NextStepActionType,
    val inputNodeId: String? = null,
    val sendButtonNodeId: String? = null,
    val replyText: String = "",
    val reason: String = ""
)

/**
 * Mode 2 (v5.0.1): Unified 100% Offline Gemini Watchdog + Built-in Auto Next Step Relay (0 API).
 *
 * Hard Guarantees:
 * 1. NEVER fires unless the floating bubble ("गोल घेरा") is actively running (`isFloatingBubbleActive == true`).
 * 2. Strict Gemini package lock (`com.google.android.apps.bard`, `com.google.android.googlequicksearchbox`).
 * 3. Zero false-positive scrolling on normal Gemini chats: requires an authentic Gemini safety-card
 *    warning marker (never loose chat words like "permission dein" or "command chalao").
 * 4. 5-second cooldown on permission clicks; 15-second cooldown + message-signature deduplication on
 *    `NEXT_STEP` auto-relay so the same response is never sent twice.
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
    private var lastHandledNextStepSignature: String = ""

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
     * Built-in 0-API Auto Next Step Relay inside Mode 2:
     * Detects when Gemini finishes a step and outputs the isolated trigger keyword (default `NEXT_STEP`),
     * then automatically pastes `replyText` into Gemini's prompt box and taps Send — ONLY when the
     * floating bubble is active.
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
        sendButtonNode: UiNodeSnapshot? = null
    ): NextStepDecision {
        if (!isFloatingBubbleActive) {
            return NextStepDecision(NextStepActionType.NO_OP, reason = "फ्लोटिंग गोल घेरा बंद है")
        }
        if (!nextStepEnabled) {
            return NextStepDecision(NextStepActionType.NO_OP, reason = "Auto Next Step बंद है")
        }
        if (packageName !in ALLOWED_GEMINI_PACKAGES) {
            return NextStepDecision(NextStepActionType.NO_OP, reason = "गैर-Gemini ऐप")
        }
        if (isGeminiGenerating) {
            return NextStepDecision(NextStepActionType.WAITING_GENERATION, reason = "Gemini अभी जवाब लिख रहा है")
        }

        val cleanTrigger = triggerKeyword.trim().ifEmpty { DEFAULT_NEXT_STEP_TRIGGER }
        val cleanReply = replyText.trim().ifEmpty { DEFAULT_NEXT_STEP_TRIGGER }
        val now = clockMs()
        if (lastNextStepSentMs > 0L && (now - lastNextStepSentMs) < NEXT_STEP_COOLDOWN_MS) {
            return NextStepDecision(NextStepActionType.COOLDOWN_ACTIVE, reason = "Next Step कूलडाउन सक्रिय")
        }

        // Match trigger keyword as a standalone line or isolated token in the visible Gemini response
        val matchedIndex = responseTextLines.indexOfLast { line ->
            val trimmed = line.trim()
            trimmed.equals(cleanTrigger, ignoreCase = true) ||
                Regex("(^|\\s)${Regex.escape(cleanTrigger)}(\\s|$|[.!?,:])", RegexOption.IGNORE_CASE)
                    .containsMatchIn(trimmed)
        }
        if (matchedIndex < 0) {
            return NextStepDecision(NextStepActionType.NO_OP, reason = "ट्रिगर '$cleanTrigger' नहीं मिला")
        }

        val targetInput = inputNode
        if (targetInput == null || !targetInput.isVisibleToUser || !targetInput.isEnabled) {
            return NextStepDecision(NextStepActionType.NO_OP, reason = "Gemini प्रॉम्प्ट बॉक्स नहीं मिला")
        }

        // Build a deterministic signature from lines around the matched trigger to avoid double-sending
        val windowStart = (matchedIndex - 2).coerceAtLeast(0)
        val windowEnd = (matchedIndex + 2).coerceAtMost(responseTextLines.lastIndex)
        val signature = responseTextLines.subList(windowStart, windowEnd + 1)
            .joinToString("|") { it.trim() }
            .take(240)
        if (signature.isNotEmpty() && signature == lastHandledNextStepSignature) {
            return NextStepDecision(NextStepActionType.ALREADY_HANDLED, reason = "यह NEXT_STEP पहले भेजा जा चुका है")
        }

        lastHandledNextStepSignature = signature
        lastNextStepSentMs = now
        return NextStepDecision(
            action = NextStepActionType.SEND_NEXT_STEP_PROMPT,
            inputNodeId = targetInput.id,
            sendButtonNodeId = sendButtonNode?.takeIf { it.isVisibleToUser && it.isClickable && it.isEnabled }?.id,
            replyText = cleanReply,
            reason = "'$cleanTrigger' मिला — '$cleanReply' भेजने के लिए तैयार (0 API)"
        )
    }

    fun resetStateForTest() {
        lastClickTimestampMs = 0L
        lastScrollTimestampMs = 0L
        lastNextStepSentMs = 0L
        lastHandledNextStepSignature = ""
    }

    fun resetCooldownForTest() = resetStateForTest()

    companion object {
        val ALLOWED_GEMINI_PACKAGES = setOf(
            "com.google.android.apps.bard",
            "com.google.android.googlequicksearchbox"
        )
        const val FLAGGED_WARNING_TEXT = "This action has been flagged as potentially unsafe"
        const val DEFAULT_NEXT_STEP_TRIGGER = "NEXT_STEP"
        const val COOLDOWN_MS = 5_000L
        const val SCROLL_COOLDOWN_MS = 1_800L
        const val NEXT_STEP_COOLDOWN_MS = 15_000L

        /**
         * Strict Gemini safety-card markers ONLY.
         * Deliberately excludes loose chat words ("permission dein", "command chalao", etc.)
         * so normal Gemini conversations NEVER trigger false scrolls or clicks.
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
