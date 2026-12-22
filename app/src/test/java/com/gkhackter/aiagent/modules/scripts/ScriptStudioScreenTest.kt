package com.gkhackter.aiagent.modules.scripts

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextReplacement
import com.gkhackter.aiagent.ui.screens.ScriptStudioScreen
import com.gkhackter.aiagent.ui.theme.GkAiAgentTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ScriptStudioScreenTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun scriptStudioScreen_runsTogglesFiltersAndShowsHealHistory() {
        var ranId: Long? = null
        var toggledId: Long? = null
        var rollbackId: Long? = null
        var savedTuple: Triple<Long, String, String>? = null

        val scripts = listOf(
            MicroScriptRecord(
                scriptId = 1L,
                name = "Morning Digest",
                dslJson = "{\"steps\":[]}",
                triggerType = "SCHEDULE",
                healState = SelfHealConstants.STATE_HEALTHY,
                isEnabled = true
            ),
            MicroScriptRecord(
                scriptId = 2L,
                name = "Broken Flow",
                dslJson = "{\"steps\":[1]}",
                triggerType = "ON_TEXT_APPEARS",
                failCount = 3,
                healState = SelfHealConstants.STATE_PAUSED_FAILS,
                isEnabled = false
            )
        )

        val logs = mapOf(
            1L to listOf(
                ScriptRunLogRecord(10L, 1L, "HEALED", 220L, "Patched step=s1", 5_000L),
                ScriptRunLogRecord(11L, 1L, "SUCCESS", 140L, "ok", 6_000L)
            )
        )

        composeTestRule.setContent {
            GkAiAgentTheme {
                ScriptStudioScreen(
                    scripts = scripts,
                    logsByScriptId = logs,
                    onRunScript = { ranId = it.scriptId },
                    onToggleEnabled = { toggledId = it.scriptId },
                    onSaveEdit = { id, name, dsl -> savedTuple = Triple(id, name, dsl) },
                    onRollbackHeal = { rollbackId = it.scriptId }
                )
            }
        }

        // Run & Logs & Rollback on script 1
        composeTestRule.onNodeWithTag("studio_run_1").performClick()
        assertEquals(1L, ranId)

        composeTestRule.onNodeWithTag("studio_logs_1").performClick()
        composeTestRule.onNodeWithTag("studio_logs_panel_1").assertIsDisplayed()
        composeTestRule.onNodeWithTag("studio_rollback_1").performClick()
        assertEquals(1L, rollbackId)

        // Toggle pause
        composeTestRule.onNodeWithTag("studio_toggle_1").performClick()
        assertEquals(1L, toggledId)

        // Edit dialog
        composeTestRule.onNodeWithTag("studio_edit_1").performClick()
        composeTestRule.onNodeWithTag("studio_editor_dialog").assertIsDisplayed()
        composeTestRule.onNodeWithTag("studio_edit_name").performTextReplacement("Morning Digest v2")
        composeTestRule.onNodeWithTag("studio_edit_save_btn").performClick()
        assertTrue(savedTuple != null)
        assertEquals("Morning Digest v2", savedTuple!!.second)

        // Filter to Paused & verify script 2
        composeTestRule.onNodeWithTag("studio_filter_paused").performClick()
        composeTestRule.onNodeWithTag("script_studio_list")
            .performScrollToNode(hasTestTag("studio_script_2"))
        composeTestRule.onNodeWithTag("studio_script_2").assertIsDisplayed()
    }
}
