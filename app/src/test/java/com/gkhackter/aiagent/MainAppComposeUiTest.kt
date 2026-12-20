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
 * End-to-End Jetpack Compose + Robolectric UI verification across Onboarding + all 4 v2.0.0 screens:
 * First-launch Onboarding, Home (Live Status, Voice Orb, Text Command Bar, Mode 1/2),
 * Scheduler, Setup Wizard (7 permissions + night-only black overlay), and Settings.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp")
class MainAppComposeUiTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    @Test
    fun fullEndToEndOnboardingAndFourTabFlowWorksWithoutCrash() {
        // 0. First-launch Onboarding appears automatically
        composeRule.onNodeWithTag("onboarding_api_key").assertIsDisplayed()
        composeRule.onNodeWithTag("btn_finish_onboarding").performScrollTo().performClick()

        // 1. Home Screen checks
        composeRule.onNodeWithText("GK AI एजेंट").assertIsDisplayed()
        composeRule.onNodeWithTag("card_live_status").assertIsDisplayed()
        composeRule.onNodeWithTag("btn_voice_mic").assertIsDisplayed().performClick()
        composeRule.onNodeWithTag("input_text_command").performScrollTo().performTextInput("Instagram खोलो")
        composeRule.onNodeWithTag("btn_send_command").performClick()
        composeRule.onNodeWithTag("switch_mode1").performScrollTo().performClick()
        composeRule.onNodeWithTag("switch_mode2").performScrollTo().performClick()

        // 2. Scheduler Tab checks
        composeRule.onNodeWithTag("nav_schedule").performClick()
        composeRule.onNodeWithTag("chip_weekly").performClick()
        composeRule.onNodeWithTag("input_schedule_title").performTextInput("रात का रिसर्च")
        composeRule.onNodeWithTag("input_schedule_prompt").performTextInput("ब्राउज़र डेटा चेक करें")
        composeRule.onNodeWithTag("btn_save_schedule").performScrollTo().performClick()

        // 3. Setup Wizard Tab checks (all 7 permissions + night-only black overlay)
        composeRule.onNodeWithTag("nav_setup").performClick()
        composeRule.onNodeWithTag("btn_perm_accessibility").assertIsDisplayed()
        composeRule.onNodeWithTag("btn_perm_overlay").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("btn_perm_mic").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("btn_perm_notifications").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("btn_perm_alarm").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("btn_perm_battery").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("btn_perm_fsi").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("switch_black_overlay").performScrollTo().performClick()
        composeRule.onNodeWithTag("btn_refresh_permissions").performScrollTo().performClick()

        // 4. Settings Tab checks
        composeRule.onNodeWithTag("nav_settings").performClick()
        composeRule.onNodeWithTag("input_user_name").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("input_api_key").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("btn_save_settings").performScrollTo().performClick()
        composeRule.onNodeWithTag("btn_clear_memory").performScrollTo().performClick()
        composeRule.onNodeWithTag("memory_viewer_text").performScrollTo().assertIsDisplayed()
    }
}
