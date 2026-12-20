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

/**
 * Mode 2: Standalone 100% Offline Gemini Auto-Permission Watchdog (0 AI calls, 0 API cost).
 * Proven against real Gemini Android screenshots (Hinglish "Permission dein", German "Zulassen",
 * English "Allow", Hindi "अनुमति दें", and covered buttons behind the input bar).
 */
class Mode2AutoPermissionEngine(
    private val clockMs: () -> Long = { System.currentTimeMillis() }
) {
    @Volatile
    private var lastClickTimestampMs: Long = 0L

    @Volatile
    private var lastScrollTimestampMs: Long = 0L

    fun evaluate(
        packageName: String?,
        warningCardText: String,
        cardButtons: List<UiNodeSnapshot>,
        scrollToBottomArrow: UiNodeSnapshot? = null,
        screenHeightPx: Int = 0
    ): Mode2Decision {
        // 1. Strict Package Lock: ONLY Gemini / Google App
        if (packageName !in ALLOWED_GEMINI_PACKAGES) {
            return Mode2Decision(Mode2ActionType.NO_OP, reason = "गैर-Gemini ऐप: $packageName")
        }

        // 2. Cooldown check (2.5s prevents double clicks while handling chained prompts fast)
        val now = clockMs()
        if (lastClickTimestampMs > 0L && (now - lastClickTimestampMs) < COOLDOWN_MS) {
            return Mode2Decision(Mode2ActionType.COOLDOWN_ACTIVE, reason = "2.5-सेकंड कूलडाउन सक्रिय")
        }

        // 3. Multi-language Gemini permission warning detection
        val lowerCard = warningCardText.lowercase()
        val hasWarning = WARNING_MARKERS.any { lowerCard.contains(it) }
        if (!hasWarning) {
            return Mode2Decision(Mode2ActionType.NO_OP, reason = "चेतावनी कार्ड मौजूद नहीं")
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

        // 5. PRIORITY 1: Exact multi-language Approve button match (excluding top user-chat bubbles & Deny buttons)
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

        // 6. PRIORITY 2: If warning card is visible & approve button is hidden behind input bar, scroll down!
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

        // 7. PRIORITY 3: Fallback language-independent 2-button vertical lock (strictly 2 stacked buttons)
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

        // 8. If warning card IS present but approve button is still off-screen/covered, gently scroll up once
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

    fun resetCooldownForTest() {
        lastClickTimestampMs = 0L
        lastScrollTimestampMs = 0L
    }

    companion object {
        val ALLOWED_GEMINI_PACKAGES = setOf(
            "com.google.android.apps.bard",
            "com.google.android.googlequicksearchbox"
        )
        const val FLAGGED_WARNING_TEXT = "This action has been flagged as potentially unsafe"
        const val COOLDOWN_MS = 2_500L
        const val SCROLL_COOLDOWN_MS = 1_400L

        private val WARNING_MARKERS = listOf(
            "this action has been flagged as potentially unsafe",
            "potentially unsafe",
            "risks ko review karein",
            "risiken ansehen",
            "command chalao",
            "kya aap is kaaryavaahi",
            "überprüfe aktionen und informationen",
            "permission dein",
            "permission na dein",
            "nicht zulassen"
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
    }
}
