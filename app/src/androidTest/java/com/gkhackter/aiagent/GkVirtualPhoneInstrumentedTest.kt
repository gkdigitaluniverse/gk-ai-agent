package com.gkhackter.aiagent

import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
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

        // If on initial SetupScreen, tap "GK v5.0 शुरू करें" to enter HomeScreen
        val startBtn = runCatching {
            composeRule.onNodeWithText("GK v5.0 शुरू करें").fetchSemanticsNode()
            true
        }.getOrDefault(false)

        if (startBtn) {
            composeRule.onNodeWithText("GK v5.0 शुरू करें").performClick()
            composeRule.waitForIdle()
        }

        // Verify primary Home controls render on the virtual Android screen
        composeRule.onNodeWithText("लाइव शुरू").assertExists()
        composeRule.onNodeWithText("⚡ वॉचडॉग").assertExists()
    }
}
