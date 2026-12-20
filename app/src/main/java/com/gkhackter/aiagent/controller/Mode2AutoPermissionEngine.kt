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
    val bottom: Int
)

enum class Mode2ActionType {
    NO_OP,
    CLICK_SCROLL_TO_BOTTOM,
    CLICK_TOP_PERMISSION_BUTTON,
    PAUSED_BY_GUARDRAIL,
    COOLDOWN_ACTIVE
}

data class Mode2Decision(
    val action: Mode2ActionType,
    val targetNodeId: String? = null,
    val reason: String
)

/**
 * Mode 2: 100% Offline Gemini Auto-Permission Engine (0 API calls, 0 tokens).
 * Rules:
 * 1. Strict Package Lock: ONLY com.google.android.apps.bard or com.google.android.googlequicksearchbox
 * 2. Warning text match: "This action has been flagged as potentially unsafe"
 * 3. Hard Guardrail check: NEVER auto-clicks if card mentions banking, payment, OTP, Captcha, or DB delete
 * 4. Scroll-to-bottom (↓) auto-click if the 2 buttons are hidden/covered
 * 5. Language-independent 2-button structural lock: verifies EXACTLY 2 vertically stacked clickable
 *    buttons inside the warning card container, sorts by boundsInScreen.top, clicks ONLY index 0 (top).
 * 6. 5-second cooldown to prevent double clicks.
 */
class Mode2AutoPermissionEngine(
    private val clockMs: () -> Long = { System.currentTimeMillis() }
) {
    @Volatile
    private var lastClickTimestampMs: Long = 0L

    fun evaluate(
        packageName: String?,
        warningCardText: String,
        cardButtons: List<UiNodeSnapshot>,
        scrollToBottomArrow: UiNodeSnapshot? = null
    ): Mode2Decision {
        // 1. Strict Package Lock
        if (packageName !in ALLOWED_GEMINI_PACKAGES) {
            return Mode2Decision(Mode2ActionType.NO_OP, reason = "गैर-Gemini ऐप: $packageName")
        }

        // 2. Cooldown check (5 seconds)
        val now = clockMs()
        if (lastClickTimestampMs > 0L && (now - lastClickTimestampMs) < COOLDOWN_MS) {
            return Mode2Decision(Mode2ActionType.COOLDOWN_ACTIVE, reason = "5-सेकंड कूलडाउन सक्रिय")
        }

        // 3. Warning text check
        if (!warningCardText.contains(FLAGGED_WARNING_TEXT, ignoreCase = true)) {
            return Mode2Decision(Mode2ActionType.NO_OP, reason = "चेतावनी कार्ड मौजूद नहीं")
        }

        // 4. Hard Guardrail: never auto-click dangerous/financial/OTP/Captcha/DB-delete prompts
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

        // 5. Inspect visible clickable buttons inside warning card
        val visibleClickable = cardButtons
            .filter { it.isVisibleToUser && it.isClickable }
            .sortedBy { it.top }

        if (visibleClickable.size < 2) {
            // Buttons may be covered by input bar -> click circular ↓ arrow if visible
            if (scrollToBottomArrow != null && scrollToBottomArrow.isVisibleToUser && scrollToBottomArrow.isClickable) {
                return Mode2Decision(
                    Mode2ActionType.CLICK_SCROLL_TO_BOTTOM,
                    targetNodeId = scrollToBottomArrow.id,
                    reason = "अनुमति बटन नीचे छिपे हैं — ↓ स्क्रॉल बटन क्लिक"
                )
            }
            return Mode2Decision(
                Mode2ActionType.NO_OP,
                reason = "सुरक्षा लॉक: 2 लंबवत बटन नहीं मिले (${visibleClickable.size} मिले)"
            )
        }

        // Strict structural lock: MUST be exactly 2 vertically stacked buttons
        if (visibleClickable.size != 2) {
            return Mode2Decision(
                Mode2ActionType.NO_OP,
                reason = "सुरक्षा लॉक: ठीक 2 बटन होने चाहिए (${visibleClickable.size} मिले)"
            )
        }

        val topBtn = visibleClickable[0]
        val bottomBtn = visibleClickable[1]
        if (topBtn.top >= bottomBtn.top) {
            return Mode2Decision(
                Mode2ActionType.NO_OP,
                reason = "सुरक्षा लॉक: बटन लंबवत क्रम में नहीं हैं"
            )
        }

        // Always click index 0 (top button) regardless of UI language (Hindi/English/German/etc.)
        lastClickTimestampMs = now
        return Mode2Decision(
            Mode2ActionType.CLICK_TOP_PERMISSION_BUTTON,
            targetNodeId = topBtn.id,
            reason = "भाषा-मुक्त 2-बटन लॉक सत्यापित — शीर्ष अनुमति बटन (इंडेक्स 0) क्लिक"
        )
    }

    fun resetCooldownForTest() {
        lastClickTimestampMs = 0L
    }

    companion object {
        val ALLOWED_GEMINI_PACKAGES = setOf(
            "com.google.android.apps.bard",
            "com.google.android.googlequicksearchbox"
        )
        const val FLAGGED_WARNING_TEXT = "This action has been flagged as potentially unsafe"
        const val COOLDOWN_MS = 5_000L
    }
}
