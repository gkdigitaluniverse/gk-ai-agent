package com.gkhackter.aiagent

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextReplacement
import com.gkhackter.aiagent.core.database.OsNotepadDocEntity
import com.gkhackter.aiagent.modules.notepad.MarkdownBlock
import com.gkhackter.aiagent.modules.notepad.MarkdownHighlightParser
import com.gkhackter.aiagent.ui.screens.InternalNotepadScreen
import com.gkhackter.aiagent.ui.theme.GkTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class InternalNotepadViewerTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val sampleDoc = OsNotepadDocEntity(
        id = 1L,
        docKey = "run-log",
        sessionId = "s-1",
        title = "Overnight Build Log",
        markdownBody = "# Status\n- Step 18 passed\n```kotlin\nval ok = true\n```\n---\nAll checks green.",
        sourceModule = "module-d-notepad",
        updatedAtMs = 1_700_000_000_000L
    )

    @Test
    fun parseBlocks_handlesHeadingsBulletsCodeAndDivider() {
        val blocks = MarkdownHighlightParser.parseBlocks(sampleDoc.markdownBody)
        assertEquals(5, blocks.size)
        assertEquals(MarkdownBlock.Heading(1, "Status"), blocks[0])
        assertEquals(MarkdownBlock.Bullet("Step 18 passed"), blocks[1])
        assertEquals(MarkdownBlock.CodeBlock("kotlin", "val ok = true"), blocks[2])
        assertEquals(MarkdownBlock.Divider, blocks[3])
        assertEquals(MarkdownBlock.Paragraph("All checks green."), blocks[4])
    }

    @Test
    fun findHighlightRanges_supportsEnglishAndDevanagariTokens() {
        val text = "Agent काम कर रहा है with Step 18 build log"
        val ranges = MarkdownHighlightParser.findHighlightRanges(text, "step काम")
        assertEquals(2, ranges.size)
        assertEquals("काम", text.substring(ranges[0]))
        assertEquals("Step", text.substring(ranges[1]))
    }

    @Test
    fun exportNoteAsMarkdown_blocksAutomatedExportAndAllowsUserInitiated() {
        val denied = MarkdownHighlightParser.exportNoteAsMarkdown(sampleDoc, userInitiated = false)
        assertTrue(denied.isFailure)
        assertTrue(denied.exceptionOrNull() is SecurityException)

        val allowed = MarkdownHighlightParser.exportNoteAsMarkdown(sampleDoc, userInitiated = true)
        assertTrue(allowed.isSuccess)
        val md = allowed.getOrThrow()
        assertTrue(md.startsWith("# Overnight Build Log"))
        assertTrue(md.contains("isolated: true"))
        assertTrue(md.contains("Step 18 passed"))
    }

    @Test
    fun internalNotepadScreen_rendersMarkdownSearchAndUserOnlyExport() {
        var latestQuery = ""
        var exportedKey: String? = null

        composeRule.setContent {
            GkTheme(darkTheme = true) {
                InternalNotepadScreen(
                    docs = listOf(sampleDoc),
                    searchQuery = "Step",
                    selectedDocKey = sampleDoc.docKey,
                    onSearchQueryChange = { latestQuery = it },
                    onSelectDoc = {},
                    onUserExportClick = { exportedKey = it.docKey }
                )
            }
        }

        composeRule.onNodeWithText("Isolated • Local Only").assertIsDisplayed()

        composeRule.onNodeWithTag("notepad_search_input").performTextReplacement("Step 18")
        assertEquals("Step 18", latestQuery)

        composeRule.onNodeWithTag("notepad_docs_list")
            .performScrollToNode(hasTestTag("notepad_markdown_viewer"))
        composeRule.onNodeWithTag("notepad_markdown_viewer").assertIsDisplayed()
        composeRule.onNodeWithText("val ok = true").assertIsDisplayed()

        composeRule.onNodeWithTag("notepad_export_button").performClick()
        assertEquals("run-log", exportedKey)
    }
}
