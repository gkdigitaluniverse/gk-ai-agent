package com.gkhackter.aiagent

import com.gkhackter.aiagent.security.RiskGuard
import com.gkhackter.aiagent.security.RiskLevel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * PHASE 2 — STEP 15: Unit contract test verifying Module J RiskGuard immutable blocks,
 * password protection, Settings security guard, and EN/HI financial/destructive keywords.
 */
class RiskGuardTest {

    @Test
    fun evaluate_blocksPasswordFieldAbsolutely() {
        val d = RiskGuard.evaluate(
            packageName = "com.example.harmless",
            targetLabel = "Type here",
            isPassword = true
        )
        assertEquals(RiskLevel.HARD_BLOCK, d.level)
        assertTrue(d.isImmutableBlock)
    }

    @Test
    fun evaluate_blocksUpiBankingCryptoAndInstallersImmutably() {
        val blocked = listOf(
            "com.google.android.apps.nbu.paisa.user",
            "com.phonepe.app",
            "net.one97.paytm",
            "com.sbi.lotusintouch",
            "com.binance.dev",
            "com.google.android.packageinstaller"
        )
        for (pkg in blocked) {
            val d = RiskGuard.evaluate(packageName = pkg, targetLabel = "Next")
            assertEquals("Expected HARD_BLOCK for $pkg", RiskLevel.HARD_BLOCK, d.level)
            assertTrue("Expected immutable block for $pkg", d.isImmutableBlock)
        }
    }

    @Test
    fun evaluate_flagsSettingsSecurityAndFinancialAndDestructiveKeywords() {
        val settingsHit = RiskGuard.evaluate(
            packageName = "com.android.settings",
            targetLabel = "Disable",
            screenContext = "Device Admin Apps"
        )
        assertEquals(RiskLevel.HARD_BLOCK, settingsHit.level)
        assertTrue(settingsHit.isImmutableBlock)

        val hindiPay = RiskGuard.evaluate(
            packageName = "com.example.shop",
            targetLabel = "भुगतान करें",
            screenContext = "कुल राशि ₹500"
        )
        assertEquals(RiskLevel.STRONG_CONFIRM, hindiPay.level)
        assertTrue(hindiPay.isImmutableBlock)

        val deleteAcc = RiskGuard.evaluate(
            packageName = "com.example.social",
            targetLabel = "Delete Account"
        )
        assertEquals(RiskLevel.STRONG_CONFIRM, deleteAcc.level)
        assertTrue(deleteAcc.isImmutableBlock)
    }

    @Test
    fun evaluate_weakHintIsOverridable_andBenignActionIsSafe() {
        val weak = RiskGuard.evaluate(
            packageName = "com.example.notes",
            targetLabel = "Remove tag"
        )
        assertEquals(RiskLevel.WEAK_HINT, weak.level)
        assertFalse(weak.isImmutableBlock)

        val safe = RiskGuard.evaluate(
            packageName = "com.example.reader",
            targetLabel = "Next page"
        )
        assertEquals(RiskLevel.SAFE, safe.level)
        assertFalse(safe.isImmutableBlock)
    }
}
