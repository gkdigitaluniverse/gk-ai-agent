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
    fun clicksTopButtonRegardlessOfLanguageAndEnforces5SecondCooldown() {
        var fakeTime = 10_000L
        val engine = Mode2AutoPermissionEngine { fakeTime }

        // German UI labels (Zulassen / Nicht zulassen) passed in unsorted order
        val buttons = listOf(
            btn("btn_bottom", "Nicht zulassen", top = 860),
            btn("btn_top", "Zulassen", top = 700)
        )
        val first = engine.evaluate(
            packageName = "com.google.android.apps.bard",
            warningCardText = "This action has been flagged as potentially unsafe. Run npm test?",
            cardButtons = buttons
        )
        assertEquals(Mode2ActionType.CLICK_TOP_PERMISSION_BUTTON, first.action)
        assertEquals("btn_top", first.targetNodeId)

        // 2 seconds later -> must be blocked by 5-second cooldown
        fakeTime = 12_000L
        val second = engine.evaluate(
            packageName = "com.google.android.apps.bard",
            warningCardText = "This action has been flagged as potentially unsafe. Run npm test?",
            cardButtons = buttons
        )
        assertEquals(Mode2ActionType.COOLDOWN_ACTIVE, second.action)

        // 6 seconds later -> allowed again
        fakeTime = 16_000L
        val third = engine.evaluate(
            packageName = "com.google.android.apps.bard",
            warningCardText = "This action has been flagged as potentially unsafe. Run build?",
            cardButtons = buttons
        )
        assertEquals(Mode2ActionType.CLICK_TOP_PERMISSION_BUTTON, third.action)
    }

    @Test
    fun clicksScrollToBottomArrowWhenButtonsAreHidden() {
        val engine = Mode2AutoPermissionEngine { 10_000L }
        val arrow = btn("arrow_down", "", top = 1600, visible = true)
        val decision = engine.evaluate(
            packageName = "com.google.android.apps.bard",
            warningCardText = "This action has been flagged as potentially unsafe",
            cardButtons = listOf(btn("b1", "Allow", 2000, visible = false)),
            scrollToBottomArrow = arrow
        )
        assertEquals(Mode2ActionType.CLICK_SCROLL_TO_BOTTOM, decision.action)
        assertEquals("arrow_down", decision.targetNodeId)
    }

    @Test
    fun blocksSingleButtonAndDangerousDatabaseDeleteCards() {
        val engine = Mode2AutoPermissionEngine { 10_000L }

        // Only 1 button -> must NOT click
        val singleBtn = engine.evaluate(
            packageName = "com.google.android.apps.bard",
            warningCardText = "This action has been flagged as potentially unsafe",
            cardButtons = listOf(btn("b1", "Allow", 700))
        )
        assertEquals(Mode2ActionType.NO_OP, singleBtn.action)

        // Dangerous DROP TABLE / payment card -> Hard Guardrail pauses
        val dangerous = engine.evaluate(
            packageName = "com.google.android.apps.bard",
            warningCardText = "This action has been flagged as potentially unsafe: DROP TABLE orders",
            cardButtons = listOf(btn("b1", "Allow", 700), btn("b2", "Deny", 840))
        )
        assertEquals(Mode2ActionType.PAUSED_BY_GUARDRAIL, dangerous.action)
    }
}
