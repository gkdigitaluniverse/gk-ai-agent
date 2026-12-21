package com.gkhackter.aiagent

import com.gkhackter.aiagent.perception.CheckPointStatus
import com.gkhackter.aiagent.perception.CheckPointVerifier
import com.gkhackter.aiagent.perception.ControlSnapshot
import com.gkhackter.aiagent.perception.ScreenStateSnapshot
import com.gkhackter.aiagent.perception.StateDiffGenerator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CheckPointAndStateDiffTest {

    private val sendBtn = ControlSnapshot(
        key = "btn_send",
        label = "Send",
        centerX = 500,
        centerY = 900,
        className = "android.widget.Button"
    )

    @Test
    fun checkPoint_proceedsWhenUnshifted() {
        val live = ScreenStateSnapshot("com.app.chat", 10L, listOf(sendBtn))
        val decision = CheckPointVerifier.verifyBeforeTouch("com.app.chat", sendBtn, live)
        assertEquals(CheckPointStatus.PROCEED, decision.status)
        assertEquals(500, decision.targetX)
        assertEquals(900, decision.targetY)
        assertEquals(0, decision.shiftDistancePx)
    }

    @Test
    fun checkPoint_retargetsWhenControlShifted() {
        val shifted = sendBtn.copy(centerX = 500, centerY = 960)
        val live = ScreenStateSnapshot("com.app.chat", 11L, listOf(shifted))
        val decision = CheckPointVerifier.verifyBeforeTouch("com.app.chat", sendBtn, live)
        assertEquals(CheckPointStatus.RETARGETED, decision.status)
        assertEquals(500, decision.targetX)
        assertEquals(960, decision.targetY)
        assertEquals(60, decision.shiftDistancePx)
    }

    @Test
    fun checkPoint_stopsOnPackageChangeVanishOrPasswordField() {
        val wrongPkg = ScreenStateSnapshot("com.evil.overlay", 12L, listOf(sendBtn))
        val d1 = CheckPointVerifier.verifyBeforeTouch("com.app.chat", sendBtn, wrongPkg)
        assertEquals(CheckPointStatus.STOPPED, d1.status)
        assertNull(d1.targetX)

        val vanished = ScreenStateSnapshot("com.app.chat", 13L, emptyList())
        val d2 = CheckPointVerifier.verifyBeforeTouch("com.app.chat", sendBtn, vanished)
        assertEquals(CheckPointStatus.STOPPED, d2.status)

        val becamePassword = ScreenStateSnapshot(
            "com.app.chat", 14L, listOf(sendBtn.copy(isPassword = true))
        )
        val d3 = CheckPointVerifier.verifyBeforeTouch("com.app.chat", sendBtn, becamePassword)
        assertEquals(CheckPointStatus.STOPPED, d3.status)
    }

    @Test
    fun stateDiff_reportsAddedRemovedTextsAndPackageSwitches() {
        val before = ScreenStateSnapshot(
            packageName = "com.app.chat",
            treeHash = 1L,
            controls = listOf(sendBtn),
            visibleTexts = listOf("Draft", "Hello")
        )
        val after = ScreenStateSnapshot(
            packageName = "com.app.chat",
            treeHash = 2L,
            controls = listOf(ControlSnapshot("btn_done", "Done", 500, 900, "android.widget.Button")),
            visibleTexts = listOf("Sent", "Hello")
        )

        val diff = StateDiffGenerator.diff(before, after)
        assertFalse(diff.packageChanged)
        assertTrue(diff.treeHashChanged)
        assertEquals(listOf("Sent"), diff.addedTexts)
        assertEquals(listOf("Draft"), diff.removedTexts)
        assertTrue(diff.addedControls.contains("Done@Button"))
        assertTrue(diff.removedControls.contains("Send@Button"))

        val noop = StateDiffGenerator.diff(before, before)
        assertEquals("No visual state change detected.", noop.summaryLine)

        val switched = StateDiffGenerator.diff(before, after.copy(packageName = "com.other.app"))
        assertTrue(switched.packageChanged)
        assertTrue(switched.summaryLine.contains("App switched:"))
    }
}
