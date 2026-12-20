package com.gkhackter.aiagent

import com.gkhackter.aiagent.controller.WakeWordController
import com.gkhackter.aiagent.security.GuardrailOutcome
import com.gkhackter.aiagent.security.SecurityGuardrail
import com.gkhackter.aiagent.service.AgentAccessibilityService
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Unit tests verifying GK v4.3 features:
 * - Smart Autonomy (OTP strictly never bypassable; non-OTP sensitive step pauses then allows on explicit override)
 * - Hands-Free "जय श्री राम" / "Jai Shri Ram" Wake-Word matching & command extraction
 * - Phase 4 Smart Web Portal URL Resolution (Google Flow, Kaggle, GitHub, auto Google Search)
 */
class Phase2And3FeaturesTest {

    @Test
    fun otpAndSmsRemainStrictlyBlockedEvenWhenUserOverrideIsActive() {
        val otpRes = SecurityGuardrail.evaluateScreenAndAction(
            packageName = "com.android.chrome",
            visibleText = "Enter OTP sent to your mobile number",
            sensitiveOverrideActive = true
        )
        assertFalse("OTP must NEVER be allowed even with override", otpRes.isAllowed)
        assertEquals(GuardrailOutcome.PAUSE_CAPTCHA_OR_OTP, otpRes.outcome)
        assertFalse(otpRes.isUserOverridable)

        val smsRes = SecurityGuardrail.evaluateScreenAndAction(
            packageName = "com.google.android.apps.messaging",
            visibleText = "Messages",
            sensitiveOverrideActive = true
        )
        assertFalse("SMS/OTP app must NEVER be allowed even with override", smsRes.isAllowed)
        assertEquals(GuardrailOutcome.BLOCK_PACKAGE, smsRes.outcome)
        assertFalse(smsRes.isUserOverridable)
    }

    @Test
    fun nonOtpSensitiveStepPausesFirstThenAllowsOnExplicitOverride() {
        val paused = SecurityGuardrail.evaluateScreenAndAction(
            packageName = "com.android.chrome",
            visibleText = "Sign in to your account",
            isPasswordField = true,
            sensitiveOverrideActive = false
        )
        assertFalse(paused.isAllowed)
        assertEquals(GuardrailOutcome.PAUSE_PASSWORD_FIELD, paused.outcome)
        assertTrue(paused.isUserOverridable)
        assertTrue(paused.reason.contains("गोपनीय जानकारी"))

        val overridden = SecurityGuardrail.evaluateScreenAndAction(
            packageName = "com.android.chrome",
            visibleText = "Sign in to your account",
            isPasswordField = true,
            sensitiveOverrideActive = true
        )
        assertTrue(overridden.isAllowed)
    }

    @Test
    fun detectsExplicitHindiAndEnglishSensitiveOverridePhrases() {
        assertTrue(SecurityGuardrail.detectUserSensitiveOverride("मेरे पास टाइम नहीं है, तुम ही कर दो"))
        assertTrue(SecurityGuardrail.detectUserSensitiveOverride("time nahi hai tum hi kar do"))
        assertFalse(SecurityGuardrail.detectUserSensitiveOverride("YouTube खोलो"))
        assertFalse(SecurityGuardrail.detectUserSensitiveOverride("रुक जाओ"))
    }

    @Test
    fun wakeWordMatchesJaiShriRamInHindiAndEnglishAndExtractsTrailingCommand() {
        assertTrue(WakeWordController.matchesWakePhrase("जय श्री राम इंस्टाग्राम खोलो"))
        assertTrue(WakeWordController.matchesWakePhrase("Jai Shri Ram Google Flow kholo"))
        assertTrue(WakeWordController.matchesWakePhrase("Jay Shree Ram"))
        assertFalse(WakeWordController.matchesWakePhrase("Hello world"))

        assertEquals("इंस्टाग्राम खोलो", WakeWordController.extractCommandAfterWake("जय श्री राम इंस्टाग्राम खोलो"))
        assertEquals("Google Flow kholo", WakeWordController.extractCommandAfterWake("Jai Shri Ram Google Flow kholo"))
    }

    @Test
    fun smartUrlResolverRoutesGoogleFlowKaggleAndSearchQueriesDirectly() {
        assertEquals(
            "https://labs.google/fx/tools/flow",
            AgentAccessibilityService.resolveSmartUrl("Google Flow")
        )
        assertEquals(
            "https://www.kaggle.com",
            AgentAccessibilityService.resolveSmartUrl("Kaggle")
        )
        assertEquals(
            "https://github.com/trending",
            AgentAccessibilityService.resolveSmartUrl("GitHub Trending")
        )
        assertTrue(
            AgentAccessibilityService.resolveSmartUrl("Ram Hanuman milan video")
                .startsWith("https://www.google.com/search?q=")
        )
    }
}
