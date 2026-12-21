package com.gkhackter.aiagent

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import com.gkhackter.aiagent.ui.theme.GkDesignTokens
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.max
import kotlin.math.min

/**
 * PHASE 1 — STEP 6: Design Token Contrast, Accessibility & Anti-AI-Slop Contract Test.
 * Verifies WCAG AA (>= 4.5:1) contrast on primary & secondary text across both Dark & Light modes,
 * >= 48dp minimum touch targets, and 4dp spacing discipline.
 */
class GkDesignTokensTest {

    private fun contrastRatio(foreground: Color, background: Color): Double {
        val l1 = foreground.luminance().toDouble()
        val l2 = background.luminance().toDouble()
        val bright = max(l1, l2)
        val dark = min(l1, l2)
        return (bright + 0.05) / (dark + 0.05)
    }

    @Test
    fun darkTheme_textAndSurfaceContrastMeetsWcagAA() {
        val bg = GkDesignTokens.Colors.DarkBackground
        val surface = GkDesignTokens.Colors.DarkSurface
        val primary = GkDesignTokens.Colors.DarkTextPrimary
        val secondary = GkDesignTokens.Colors.DarkTextSecondary

        assertTrue("Dark primary on bg >= 4.5", contrastRatio(primary, bg) >= 4.5)
        assertTrue("Dark primary on surface >= 4.5", contrastRatio(primary, surface) >= 4.5)
        assertTrue("Dark secondary on bg >= 4.5", contrastRatio(secondary, bg) >= 4.5)
        assertTrue("Dark secondary on surface >= 4.5", contrastRatio(secondary, surface) >= 4.5)
    }

    @Test
    fun lightTheme_textAndSurfaceContrastMeetsWcagAA() {
        val bg = GkDesignTokens.Colors.LightBackground
        val surface = GkDesignTokens.Colors.LightSurface
        val primary = GkDesignTokens.Colors.LightTextPrimary
        val secondary = GkDesignTokens.Colors.LightTextSecondary

        assertTrue("Light primary on bg >= 4.5", contrastRatio(primary, bg) >= 4.5)
        assertTrue("Light primary on surface >= 4.5", contrastRatio(primary, surface) >= 4.5)
        assertTrue("Light secondary on bg >= 4.5", contrastRatio(secondary, bg) >= 4.5)
        assertTrue("Light secondary on surface >= 4.5", contrastRatio(secondary, surface) >= 4.5)
    }

    @Test
    fun accessibility_touchTargetsAndSpacingFollow4dpGrid() {
        assertTrue(GkDesignTokens.Spacing.MinTouchTarget.value >= 48f)
        assertTrue(GkDesignTokens.Spacing.Xxs.value % 4f == 0f)
        assertTrue(GkDesignTokens.Spacing.Xs.value % 4f == 0f)
        assertTrue(GkDesignTokens.Spacing.Md.value % 4f == 0f)
        assertTrue(GkDesignTokens.Spacing.Xl.value % 4f == 0f)
    }
}
