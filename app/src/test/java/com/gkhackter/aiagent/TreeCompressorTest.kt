package com.gkhackter.aiagent

import com.gkhackter.aiagent.perception.RawUiNode
import com.gkhackter.aiagent.perception.TreeCompressor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * PHASE 2 — STEP 11: Unit contract test verifying TreeCompressor single-line indexing,
 * child text folding, (cx,cy) centers, scroll markers, password redaction, and token budget cap.
 */
class TreeCompressorTest {

    @Test
    fun compress_foldsChildText_emitsCentersScrollMarkersAndRedactsPassword() {
        val root = RawUiNode(
            className = "androidx.recyclerview.widget.RecyclerView",
            scrollable = true,
            canScrollBackward = true,
            canScrollForward = true,
            right = 1080,
            bottom = 2400,
            children = listOf(
                RawUiNode(
                    className = "android.widget.LinearLayout",
                    viewId = "com.example:id/chat_row",
                    clickable = true,
                    left = 0, top = 200, right = 1080, bottom = 400,
                    children = listOf(
                        RawUiNode(
                            className = "android.widget.TextView",
                            text = "GK HACKTER",
                            left = 100, top = 220, right = 600, bottom = 290
                        ),
                        RawUiNode(
                            className = "android.widget.TextView",
                            text = "2 unread",
                            left = 100, top = 300, right = 400, bottom = 360
                        )
                    )
                ),
                RawUiNode(
                    className = "android.widget.EditText",
                    viewId = "com.example:id/password_input",
                    text = "super-secret-pin-9999",
                    editable = true,
                    isPassword = true,
                    left = 40, top = 500, right = 1040, bottom = 620
                ),
                RawUiNode(
                    className = "android.widget.Button",
                    viewId = "com.example:id/send_btn",
                    text = "Send",
                    clickable = true,
                    left = 800, top = 2000, right = 1040, bottom = 2160
                )
            )
        )

        val result = TreeCompressor.compress(root, packageName = "com.example.chat")

        assertTrue(result.hasMoreAbove)
        assertTrue(result.hasMoreBelow)
        assertTrue(result.formattedText.contains("more-above"))
        assertTrue(result.formattedText.contains("more-below"))

        // Child text folded into single container line with center (540,300)
        assertTrue(result.formattedText.contains("GK HACKTER • 2 unread"))
        assertTrue(result.formattedText.contains("(540,300)"))
        assertTrue(result.formattedText.contains("#chat_row"))

        // Password field MUST be redacted
        assertFalse(result.formattedText.contains("super-secret-pin-9999"))
        assertTrue(result.formattedText.contains(TreeCompressor.REDACTED_PASSWORD))

        // Send button exact center (920,2080)
        val sendEl = result.elements.first { it.label == "Send" }
        assertEquals(920, sendEl.centerX)
        assertEquals(2080, sendEl.centerY)
        assertEquals("send_btn", sendEl.viewIdShort)
    }

    @Test
    fun compress_enforcesStrictTokenBudgetAndReportsOmittedCount() {
        val manyButtons = (1..120).map { i ->
            RawUiNode(
                className = "android.widget.Button",
                viewId = "com.example:id/btn_$i",
                text = "Action Item Number $i With Extra Description",
                clickable = true,
                left = 0, top = i * 10, right = 1000, bottom = i * 10 + 100
            )
        }
        val root = RawUiNode(
            className = "android.widget.FrameLayout",
            right = 1080,
            bottom = 2400,
            children = manyButtons
        )

        val capped = TreeCompressor.compress(root, packageName = "com.example.big", maxTokenBudget = 300)
        assertTrue("Expected <= 300 tokens, got ${capped.estimatedTokens}", capped.estimatedTokens <= 300)
        assertTrue("Expected omitted nodes > 0", capped.omittedCount > 0)
        assertTrue(capped.formattedText.contains("truncated:"))
    }

    @Test
    fun compress_hashChangesDeterministicallyWhenTreeChanges() {
        val a = RawUiNode(
            className = "android.widget.Button",
            text = "Allow",
            clickable = true,
            left = 100, top = 100, right = 300, bottom = 200
        )
        val b = a.copy(text = "Deny")
        val h1 = TreeCompressor.compress(a, "pkg").treeHash
        val h2 = TreeCompressor.compress(a, "pkg").treeHash
        val h3 = TreeCompressor.compress(b, "pkg").treeHash

        assertEquals(h1, h2)
        assertNotEquals(h1, h3)
    }
}
