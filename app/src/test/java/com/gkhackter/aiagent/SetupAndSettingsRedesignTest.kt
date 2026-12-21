package com.gkhackter.aiagent

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import com.gkhackter.aiagent.security.ApiKeyEntry
import com.gkhackter.aiagent.ui.PermissionStatusSnapshot
import com.gkhackter.aiagent.ui.screens.SettingsScreenContent
import com.gkhackter.aiagent.ui.screens.SetupScreenContent
import com.gkhackter.aiagent.ui.theme.GkTheme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * PHASE 1 — STEP 9: Headless Robolectric Compose UI test verifying redesigned
 * SetupScreen and SettingsScreen preserve all frozen labels, Restricted Settings guide,
 * and interactive callbacks using LazyColumn performScrollToNode.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SetupAndSettingsRedesignTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun setupScreen_displaysReadinessAndRestrictedGuideAndStartButton() {
        var doneClicked = false
        var appInfoOpened = false

        composeRule.setContent {
            GkTheme(darkTheme = true) {
                SetupScreenContent(
                    perms = PermissionStatusSnapshot(
                        accessibilityEnabled = true,
                        overlayEnabled = false,
                        micEnabled = true,
                        notificationsEnabled = true,
                        exactAlarmEnabled = false,
                        batteryUnrestricted = false
                    ),
                    showDoneButton = true,
                    onOpenAccessibility = {},
                    onOpenOverlay = {},
                    onRequestRuntimePermissions = {},
                    onOpenExactAlarm = {},
                    onOpenBattery = {},
                    onOpenAppInfo = { appInfoOpened = true },
                    onRefresh = {},
                    onDone = { doneClicked = true }
                )
            }
        }

        composeRule.onNodeWithText("GK v5.0 अनुमतियाँ और सेटअप").assertIsDisplayed()
        composeRule.onNodeWithText("3/6").assertIsDisplayed()

        // Scroll LazyColumn to Restricted Settings guide, expand, and open App Info
        composeRule.onNodeWithTag("setup_lazy_list")
            .performScrollToNode(hasText("Android 13–16 / HyperOS Restricted Settings गाइड"))
        composeRule.onNodeWithText("Android 13–16 / HyperOS Restricted Settings गाइड").performClick()

        composeRule.onNodeWithTag("setup_lazy_list")
            .performScrollToNode(hasText("App Info खोलें"))
        composeRule.onNodeWithText("App Info खोलें").performClick()

        // Scroll LazyColumn to exact instrumented-test label and tap it
        composeRule.onNodeWithTag("setup_lazy_list")
            .performScrollToNode(hasText("GK v5.0 शुरू करें"))
        composeRule.onNodeWithText("GK v5.0 शुरू करें").assertExists().performClick()

        assertTrue(appInfoOpened)
        assertTrue(doneClicked)
    }

    @Test
    fun settingsScreen_rendersKeyPoolTogglesAndAdvancedSection() {
        var verifyClicked = false

        composeRule.setContent {
            GkTheme(darkTheme = false) {
                SettingsScreenContent(
                    apiKeys = listOf(ApiKeyEntry(id = "k1", label = "मुख्य", apiKey = "AIzaTest123456")),
                    apiTestMsg = "OK",
                    bridgeTestMsg = "",
                    selectedVoice = "Kore",
                    silentMode = false,
                    wakeWordEnabled = true,
                    mode2Enabled = true,
                    mode2NextStepEnabled = true,
                    mode2AutoLockEnabled = true,
                    blackOverlay = false,
                    antiTheft = false,
                    userName = "GK HACKTER",
                    g1Init = "gemini-2.0-flash",
                    g2Init = "gemini-2.0-pro",
                    g3Init = "gemini-2.0-flash-live",
                    supaUrlInit = "",
                    supaAnonInit = "",
                    devIdInit = "",
                    onToggleApiKey = { _, _ -> },
                    onRemoveApiKey = {},
                    onAddApiKey = { _, _ -> },
                    onTestAndVerifyModels = { verifyClicked = true },
                    onSetWakeWord = {},
                    onSetMode2 = {},
                    onSetMode2NextStep = {},
                    onSetMode2AutoLock = {},
                    onSetSilentMode = {},
                    onSetBlackOverlay = {},
                    onSetAntiTheft = {},
                    onSetUserDisplayName = {},
                    onSetVoiceName = {},
                    onSaveAdvanced = { _, _, _, _, _, _ -> },
                    onTestBridge = {}
                )
            }
        }

        composeRule.onNodeWithText("Gemini API Keys और 3-Gear Auto-Verify").assertIsDisplayed()
        composeRule.onNodeWithText("मुख्य").assertIsDisplayed()

        composeRule.onNodeWithTag("settings_lazy_list")
            .performScrollToNode(hasText("Auto-Verify"))
        composeRule.onNodeWithText("Auto-Verify").performClick()

        composeRule.onNodeWithTag("settings_lazy_list")
            .performScrollToNode(hasText("Advanced / Developer"))
        composeRule.onNodeWithText("Advanced / Developer").performClick()

        composeRule.onNodeWithTag("settings_lazy_list")
            .performScrollToNode(hasText("एडवांस्ड सेव करें"))
        composeRule.onNodeWithText("एडवांस्ड सेव करें").assertExists()

        assertTrue(verifyClicked)
    }
}
