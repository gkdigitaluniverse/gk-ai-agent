package com.gkhackter.aiagent

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import com.gkhackter.aiagent.modules.webview.BrowserDomainPolicy
import com.gkhackter.aiagent.modules.webview.BrowserRouteAction
import com.gkhackter.aiagent.ui.screens.BrowserWorkspaceScreen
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
class BrowserWorkspaceTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val allowlist = setOf("docs.example.com", "github.com")

    @Test
    fun domainPolicy_blocksBankingHandsOffOAuthAndAllowsAllowlisted() {
        val bank = BrowserDomainPolicy.evaluate("https://retail.onlinesbi.sbi/login", allowlist + "onlinesbi.sbi")
        assertEquals(BrowserRouteAction.BLOCK_BANKING_DOMAIN, bank.action)

        val oauthGoogle = BrowserDomainPolicy.evaluate("https://accounts.google.com/o/oauth2/v2/auth", allowlist)
        assertEquals(BrowserRouteAction.HANDOFF_CUSTOM_TAB_OAUTH, oauthGoogle.action)

        val oauthGithub = BrowserDomainPolicy.evaluate("https://github.com/login/oauth/authorize", allowlist)
        assertEquals(BrowserRouteAction.HANDOFF_CUSTOM_TAB_OAUTH, oauthGithub.action)

        val allowed = BrowserDomainPolicy.evaluate("https://docs.example.com/start", allowlist)
        assertEquals(BrowserRouteAction.ALLOW_SUPERVISED_WEBVIEW, allowed.action)

        val denied = BrowserDomainPolicy.evaluate("https://random-site.net/page", allowlist)
        assertEquals(BrowserRouteAction.BLOCK_NOT_ALLOWLISTED, denied.action)

        val http = BrowserDomainPolicy.evaluate("http://docs.example.com/start", allowlist)
        assertEquals(BrowserRouteAction.BLOCK_INVALID_URL, http.action)
    }

    @Test
    fun browserWorkspaceScreen_rendersBannerAllowlistAndTriggersWipe() {
        var typedUrl = ""
        var openClicked = false
        var wipeClicked = false
        val decision = BrowserDomainPolicy.evaluate("https://accounts.google.com/o/oauth2/v2/auth", allowlist)

        composeRule.setContent {
            GkTheme(darkTheme = true) {
                BrowserWorkspaceScreen(
                    urlInput = "https://accounts.google.com",
                    allowedDomains = allowlist,
                    lastDecision = decision,
                    wipeConfirmationMessage = "Cookies & cache wiped.",
                    onUrlChange = { typedUrl = it },
                    onOpenUrl = { openClicked = true },
                    onOneTapWipe = { wipeClicked = true }
                )
            }
        }

        composeRule.onNodeWithText("Supervised Browser").assertIsDisplayed()
        composeRule.onNodeWithTag("browser_route_banner").assertIsDisplayed()
        composeRule.onNodeWithText("HANDOFF_CUSTOM_TAB_OAUTH").assertIsDisplayed()
        composeRule.onNodeWithText("Cookies & cache wiped.").assertIsDisplayed()

        composeRule.onNodeWithTag("browser_url_input").performTextReplacement("https://docs.example.com")
        assertEquals("https://docs.example.com", typedUrl)

        composeRule.onNodeWithTag("browser_open_button").performClick()
        assertTrue(openClicked)

        composeRule.onNodeWithTag("browser_wipe_button").performClick()
        assertTrue(wipeClicked)
    }
}
