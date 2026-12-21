package com.gkhackter.aiagent

import androidx.compose.foundation.layout.Column
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material3.Text
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.gkhackter.aiagent.ui.components.GkActionCard
import com.gkhackter.aiagent.ui.components.GkChip
import com.gkhackter.aiagent.ui.components.GkSectionHeader
import com.gkhackter.aiagent.ui.components.GkStatusPill
import com.gkhackter.aiagent.ui.components.GkStatusTone
import com.gkhackter.aiagent.ui.components.GkTopBar
import com.gkhackter.aiagent.ui.theme.GkTheme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * PHASE 1 — STEP 7: Headless Robolectric Compose UI test verifying all reusable
 * UI/UX Pro Max components render and handle clicks cleanly inside GkTheme.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class GkComponentsTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun gkComponents_renderAndInvokeClickCallbacks() {
        var cardClicked = false
        var chipClicked = false
        var sectionClicked = false

        composeRule.setContent {
            GkTheme(darkTheme = true) {
                Column {
                    GkTopBar(
                        title = "GK AI Agent",
                        subtitle = "ऑपरेटिंग कंट्रोल सेंटर"
                    )
                    GkStatusPill(label = "वॉचडॉग सक्रिय", tone = GkStatusTone.ACTIVE)
                    GkSectionHeader(
                        title = "त्वरित कंट्रोल",
                        actionLabel = "सभी देखें",
                        onActionClick = { sectionClicked = true }
                    )
                    GkActionCard(
                        title = "ऑटोमेशन इंजन",
                        subtitle = "0-API लोकल स्क्रिप्ट चलाएँ",
                        icon = Icons.Filled.Bolt,
                        badge = "0-API",
                        onClick = { cardClicked = true }
                    )
                    GkChip(
                        label = "सक्रिय",
                        selected = true,
                        onClick = { chipClicked = true }
                    )
                    Text("Ready")
                }
            }
        }

        composeRule.onNodeWithText("GK AI Agent").assertIsDisplayed()
        composeRule.onNodeWithText("वॉचडॉग सक्रिय").assertIsDisplayed()
        composeRule.onNodeWithText("0-API").assertIsDisplayed()

        composeRule.onNodeWithText("सभी देखें").performClick()
        composeRule.onNodeWithText("ऑटोमेशन इंजन").performClick()
        composeRule.onNodeWithText("सक्रिय").performClick()

        assertTrue(sectionClicked)
        assertTrue(cardClicked)
        assertTrue(chipClicked)
    }
}
