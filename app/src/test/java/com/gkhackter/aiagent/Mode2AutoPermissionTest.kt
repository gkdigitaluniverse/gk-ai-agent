package com.gkhackter.aiagent

import com.gkhackter.aiagent.controller.Mode2ActionType
import com.gkhackter.aiagent.controller.Mode2AutoPermissionEngine
import com.gkhackter.aiagent.controller.UiNodeSnapshot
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

    @Test
    fun ignoresNonGeminiPackages() {
        val engine = Mode2AutoPermissionEngine { 10_000L }
        val decision = engine.evaluate(
            packageName = "com.android.chrome",
            warningCardText = "This action has been flagged as potentially unsafe",
            cardButtons = listOf(btn("b1", "Allow", 600), btn("b2", "Deny", 740))
        )
        assertEquals(Mode2ActionType.NO_OP, decision.action)
    }

    @Test
    fun clicksZulassenAndPermissionDeinAndEnforcesCooldown() {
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
            screenHeightPx = 2400
        )
        assertEquals(Mode2ActionType.CLICK_TOP_PERMISSION_BUTTON, first.action)
        assertEquals("btn_top", first.targetNodeId)

        // 1.5s later -> blocked by 2.5s cooldown
        fakeTime = 11_500L
        val second = engine.evaluate(
            packageName = "com.google.android.apps.bard",
            warningCardText = "This action has been flagged as potentially unsafe. Run deploy?",
            cardButtons = buttons,
            screenHeightPx = 2400
        )
        assertEquals(Mode2ActionType.COOLDOWN_ACTIVE, second.action)

        // 3.5s later -> Hinglish "Permission dein" skipping top chat bubble
        fakeTime = 13_500L
        val third = engine.evaluate(
            packageName = "com.google.android.apps.bard",
            warningCardText = "Command chalao. This action has been flagged as potentially unsafe.",
            cardButtons = listOf(
                btn("bubble_top", "Permission dein", top = 140),
                btn("real_approve", "Permission dein", top = 1580),
                btn("real_deny", "Permission na dein", top = 1720)
            ),
            screenHeightPx = 2400
        )
        assertEquals(Mode2ActionType.CLICK_TOP_PERMISSION_BUTTON, third.action)
        assertEquals("real_approve", third.targetNodeId)
    }

    @Test
    fun clicksScrollToBottomArrowWhenButtonsAreHidden() {
        val engine = Mode2AutoPermissionEngine { 10_000L }
        val arrow = btn("arrow_down", "", top = 1600, visible = true)
        val decision = engine.evaluate(
            packageName = "com.google.android.apps.bard",
            warningCardText = "This action has been flagged as potentially unsafe",
            cardButtons = listOf(btn("b1", "Allow", 2000, visible = false)),
            scrollToBottomArrow = arrow,
            screenHeightPx = 2400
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
            screenHeightPx = 2400
        )
        assertEquals(Mode2ActionType.PAUSED_BY_GUARDRAIL, dangerous.action)

        val onlyDeny = engine.evaluate(
            packageName = "com.google.android.apps.bard",
            warningCardText = "This action has been flagged as potentially unsafe",
            cardButtons = listOf(btn("deny", "Permission na dein", 1640)),
            screenHeightPx = 2400
        )
        assertEquals(Mode2ActionType.AUTO_SCROLL_CARD_DOWN, onlyDeny.action)
    }
}
