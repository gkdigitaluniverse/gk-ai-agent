package com.gkhackter.aiagent

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import com.gkhackter.aiagent.ui.MainActivity
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * End-to-End Jetpack Compose + Robolectric UI verification across all 4 screens:
 * Home (mic, Mode 1, Mode 2, black overlay, emergency stop),
 * Scheduler (chips + adding a schedule),
 * Setup Wizard (5 traffic-light permission cards),
 * Settings (name, API key, save, memory.txt clear).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp")
class MainAppComposeUiTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    @Test
    fun fullEndToEndNavigationAndControlsWorkWithoutCrash() {
        // 1. Home Screen checks
        composeRule.onNodeWithText("GK AI एजेंट").assertIsDisplayed()
        composeRule.onNodeWithTag("mic_card").assertIsDisplayed().performClick()
        composeRule.onNodeWithTag("switch_mode1").performClick()
        composeRule.onNodeWithTag("switch_mode2").performClick()
        composeRule.onNodeWithTag("switch_black_overlay").performClick()
        composeRule.onNodeWithTag("btn_emergency_stop").performScrollTo().performClick()

        // 2. Scheduler Tab checks
        composeRule.onNodeWithTag("nav_schedule").performClick()
        composeRule.onNodeWithTag("chip_weekly").performClick()
        composeRule.onNodeWithTag("input_schedule_title").performTextInput("रात का रिसर्च")
        composeRule.onNodeWithTag("input_schedule_prompt").performTextInput("ब्राउज़र डेटा चेक करें")
        composeRule.onNodeWithTag("btn_save_schedule").performScrollTo().performClick()

        // 3. Traffic-Light Setup Wizard checks
        composeRule.onNodeWithTag("nav_setup").performClick()
        composeRule.onNodeWithTag("perm_accessibility").assertIsDisplayed()
        composeRule.onNodeWithTag("perm_overlay").assertIsDisplayed()
        composeRule.onNodeWithTag("perm_mic").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("perm_alarm").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("perm_battery").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("btn_refresh_perms").performScrollTo().performClick()

        // 4. Settings Tab checks (EncryptedPrefs save + memory.txt viewer clear)
        composeRule.onNodeWithTag("nav_settings").performClick()
        composeRule.onNodeWithTag("input_user_name").assertIsDisplayed()
        composeRule.onNodeWithTag("input_api_key").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("btn_save_settings").performScrollTo().performClick()
        composeRule.onNodeWithTag("btn_clear_memory").performScrollTo().performClick()
        composeRule.onNodeWithTag("memory_viewer_text").performScrollTo().assertIsDisplayed()
    }
}
