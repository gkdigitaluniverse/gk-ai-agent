package com.gkhackter.aiagent

import com.gkhackter.aiagent.security.GuardrailOutcome
import com.gkhackter.aiagent.security.SecurityGuardrail
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SecurityGuardrailTest {

    @Test
    fun blocksAllUpiBankingSmsAndPasswordApps() {
        val sensitiveApps = listOf(
            "com.phonepe.app",
            "com.google.android.apps.nbu.paisa.user",
            "net.one97.paytm",
            "com.sbi.lotusintouch",
            "com.snapwork.hdfc",
            "com.google.android.apps.messaging",
            "com.x8bit.bitwarden",
            "com.agilebits.onepassword"
        )
        sensitiveApps.forEach { pkg ->
            val res = SecurityGuardrail.evaluateScreenAndAction(pkg, "Normal screen", setupCompleted = true)
            assertFalse("Must block $pkg", res.isAllowed)
            assertEquals(GuardrailOutcome.BLOCK_PACKAGE, res.outcome)
        }
    }

    @Test
    fun blocksSettingsOnlyAfterSetupCompleted() {
        assertTrue(SecurityGuardrail.evaluateScreenAndAction("com.android.settings", "Accessibility", setupCompleted = false).isAllowed)
        assertFalse(SecurityGuardrail.evaluateScreenAndAction("com.android.settings", "Accessibility", setupCompleted = true).isAllowed)
    }

    @Test
    fun pausesOnCaptchaOtpPasswordAndDestructiveDatabaseActions() {
        val captcha = SecurityGuardrail.evaluateScreenAndAction("com.android.chrome", "Please complete Cloudflare Turnstile Verify you are human")
        assertEquals(GuardrailOutcome.PAUSE_CAPTCHA_OR_OTP, captcha.outcome)

        val otp = SecurityGuardrail.evaluateScreenAndAction("com.android.chrome", "Enter OTP sent to your phone")
        assertEquals(GuardrailOutcome.PAUSE_CAPTCHA_OR_OTP, otp.outcome)

        val dbDelete = SecurityGuardrail.evaluateScreenAndAction("com.android.chrome", "Run SQL: DROP TABLE users; delete database")
        assertEquals(GuardrailOutcome.PAUSE_SENSITIVE_ACTION, dbDelete.outcome)

        val payment = SecurityGuardrail.evaluateScreenAndAction("com.android.chrome", "Click Pay Now to confirm payment")
        assertEquals(GuardrailOutcome.PAUSE_SENSITIVE_ACTION, payment.outcome)

        val pwd = SecurityGuardrail.evaluateScreenAndAction("com.android.chrome", "Login", isPasswordField = true)
        assertEquals(GuardrailOutcome.PAUSE_PASSWORD_FIELD, pwd.outcome)
    }

    @Test
    fun allowsNormalResearchInChromeAndGemini() {
        assertTrue(SecurityGuardrail.evaluateScreenAndAction("com.android.chrome", "Android Kotlin Jetpack Compose docs").isAllowed)
        assertTrue(SecurityGuardrail.evaluateScreenAndAction("com.google.android.apps.bard", "Gemini response ready").isAllowed)
    }
}
