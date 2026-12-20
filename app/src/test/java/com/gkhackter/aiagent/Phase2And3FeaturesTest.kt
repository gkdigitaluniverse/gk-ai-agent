package com.gkhackter.aiagent

import com.gkhackter.aiagent.controller.WakeWordController
import com.gkhackter.aiagent.security.GuardrailOutcome
import com.gkhackter.aiagent.security.SecurityGuardrail
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Unit tests verifying Phase 3 Smart Autonomy (OTP strictly never bypassable,
 * non-OTP sensitive override works ONLY with explicit user command) and
 * Hands-Free "OK GK" Wake-Word matching in both Hindi and English.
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
    fun wakeWordMatchesHindiAndEnglishOkGkAndExtractsTrailingCommand() {
        assertTrue(WakeWordController.matchesWakePhrase("OK GK YouTube kholo"))
        assertTrue(WakeWordController.matchesWakePhrase("ओके जीके आज का ट्रेंडिंग बताओ"))
        assertTrue(WakeWordController.matchesWakePhrase("Okay GK"))
        assertFalse(WakeWordController.matchesWakePhrase("Hello world"))

        assertEquals("YouTube kholo", WakeWordController.extractCommandAfterWake("OK GK YouTube kholo"))
        assertEquals("आज का ट्रेंडिंग बताओ", WakeWordController.extractCommandAfterWake("ओके जीके आज का ट्रेंडिंग बताओ"))
    }
}
