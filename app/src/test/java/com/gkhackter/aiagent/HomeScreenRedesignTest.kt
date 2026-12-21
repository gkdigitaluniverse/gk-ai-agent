package com.gkhackter.aiagent

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import com.gkhackter.aiagent.agent.AgentFeedItem
import com.gkhackter.aiagent.agent.FeedItemType
import com.gkhackter.aiagent.agent.JarvisVisualState
import com.gkhackter.aiagent.ui.screens.HomeScreenContent
import com.gkhackter.aiagent.ui.theme.GkTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * PHASE 1 — STEP 8: Headless Robolectric Compose UI test verifying the redesigned
 * HomeScreen renders required frozen labels, feed bubbles, and fires all callbacks cleanly.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class HomeScreenRedesignTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun homeScreen_idleState_displaysRequiredControlsAndSendsCommand() {
        var primaryClicked = false
        var watchdogClicked = false
        var screen1FpsClicked = false
        var sentCommand = ""

        composeRule.setContent {
            GkTheme(darkTheme = true) {
                HomeScreenContent(
                    isLive = false,
                    visualState = JarvisVisualState.PAUSED_MUTED,
                    statusText = "GK v5.0 तैयार • बोलें या टाइप करें",
                    activeGear = "Gear 1 • Local",
                    activeModel = "3-Gear Router तैयार",
                    micMuted = false,
                    liveScreenActive = false,
                    bubbleActive = false,
                    amplitude = 0f,
                    feed = emptyList(),
                    checkpointSummary = "",
                    onOrbClick = {},
                    onPrimaryLiveToggle = { primaryClicked = true },
                    onToggleMicMute = {},
                    onToggleWatchdogBubble = { watchdogClicked = true },
                    onToggleLiveScreen1Fps = { screen1FpsClicked = true },
                    onSendCommand = { sentCommand = it }
                )
            }
        }

        // Preserve exact instrumented-test labels
        composeRule.onNodeWithText("IDLE").assertIsDisplayed()
        composeRule.onNodeWithText("लाइव शुरू").assertIsDisplayed().performClick()
        composeRule.onNodeWithText("⚡ वॉचडॉग").assertIsDisplayed().performClick()
        composeRule.onNodeWithText("1 FPS").assertIsDisplayed().performClick()
        composeRule.onNodeWithText("GK AI Agent v5.0").assertIsDisplayed()

        // Command composer submission via testTag + performTextReplacement
        composeRule.onNodeWithTag("home_command_input").performTextReplacement("मौसम बताओ")
        composeRule.onNodeWithContentDescription("कमांड भेजें").performClick()

        assertTrue(primaryClicked)
        assertTrue(watchdogClicked)
        assertTrue(screen1FpsClicked)
        assertEquals("मौसम बताओ", sentCommand)
    }

    @Test
    fun homeScreen_liveStateWithFeed_rendersBubblesAndActiveControls() {
        var muteClicked = false
        val sampleFeed = listOf(
            AgentFeedItem(
                id = 1L,
                type = FeedItemType.USER_TEXT,
                text = "अगला स्टेप शुरू करो",
                timestamp = "21:05"
            ),
            AgentFeedItem(
                id = 2L,
                type = FeedItemType.AI_REPLY,
                text = "स्टेप 8 पूरा हुआ।",
                timestamp = "21:06"
            )
        )

        composeRule.setContent {
            GkTheme(darkTheme = false) {
                HomeScreenContent(
                    isLive = true,
                    visualState = JarvisVisualState.CONNECTED_LISTENING,
                    statusText = "लाइव सुन रहा है...",
                    activeGear = "Gear 2 • Live",
                    activeModel = "gemini-2.5-flash",
                    micMuted = false,
                    liveScreenActive = true,
                    bubbleActive = true,
                    amplitude = 0.45f,
                    feed = sampleFeed,
                    checkpointSummary = "Step 8 Active",
                    onOrbClick = {},
                    onPrimaryLiveToggle = {},
                    onToggleMicMute = { muteClicked = true },
                    onToggleWatchdogBubble = {},
                    onToggleLiveScreen1Fps = {},
                    onSendCommand = {}
                )
            }
        }

        composeRule.onNodeWithText("LIVE").assertIsDisplayed()
        composeRule.onNodeWithText("रोकें").assertIsDisplayed()
        composeRule.onNodeWithText("⚡ घेरा ON").assertIsDisplayed()
        composeRule.onNodeWithText("Step 8 Active").assertIsDisplayed()
        composeRule.onNodeWithText("अगला स्टेप शुरू करो").assertExists()
        composeRule.onNodeWithText("स्टेप 8 पूरा हुआ।").assertExists()
        composeRule.onNodeWithText("माइक").assertIsDisplayed().performClick()

        assertTrue(muteClicked)
    }
}
