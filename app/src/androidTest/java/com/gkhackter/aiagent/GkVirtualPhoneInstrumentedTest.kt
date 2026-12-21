package com.gkhackter.aiagent

import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.gkhackter.aiagent.agent.AgentRuntimeState
import com.gkhackter.aiagent.ui.MainActivity
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Real Virtual Android Phone (Emulator) Instrumented UI Test:
 * Runs on an actual Android Virtual Device in GitHub Actions to verify app launch,
 * Setup -> Home navigation, zero background bubble activation on startup, and core UI controls.
 */
@RunWith(AndroidJUnit4::class)
class GkVirtualPhoneInstrumentedTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    @Test
    fun appLaunchesCleanly_bubbleStartsOff_andNavigatesToHome() {
        // On fresh launch, floating bubble MUST be OFF so Watchdog & Next Step never run uninvited
        assertFalse(AgentRuntimeState.isFloatingBubbleActive.value)

        // If on initial SetupScreen, scroll the LazyColumn to "GK v5.0 शुरू करें" and tap it
        val onSetupScreen = runCatching {
            composeRule.onNode(hasTestTag("setup_lazy_list")).fetchSemanticsNode()
            true
        }.getOrDefault(false)

        if (onSetupScreen) {
            composeRule.onNodeWithTag("setup_lazy_list")
                .performScrollToNode(hasText("GK v5.0 शुरू करें"))
            composeRule.onNodeWithText("GK v5.0 शुरू करें").performClick()
            composeRule.waitForIdle()
        } else {
            val startBtn = runCatching {
                composeRule.onNodeWithText("GK v5.0 शुरू करें").fetchSemanticsNode()
                true
            }.getOrDefault(false)
            if (startBtn) {
                composeRule.onNodeWithText("GK v5.0 शुरू करें").performClick()
                composeRule.waitForIdle()
            }
        }

        // Verify primary Home controls render on the virtual Android screen
        composeRule.onNodeWithText("लाइव शुरू").assertExists()
        composeRule.onNodeWithText("⚡ वॉचडॉग").assertExists()
    }
}
