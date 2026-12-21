package com.gkhackter.aiagent.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/**
 * PHASE 1 — STEP 7: Clean migration bridge from legacy v5.0 neon palette to
 * the new UI/UX Pro Max Industrial Slate + Signal Emerald `GkTheme`.
 *
 * Legacy color aliases are remapped away from AI purple/cyan slop so existing screens
 * immediately shed the old look while Steps 8–10 refactor each screen individually.
 */
val AmoledBlack = GkDesignTokens.Colors.DarkBackground
val GlassSurface = GkDesignTokens.Colors.DarkSurface
val GlassCard = GkDesignTokens.Colors.DarkSurfaceElevated
val GlassCardElevated = GkDesignTokens.Colors.DarkSurfaceHighest
val GlassBorder = GkDesignTokens.Colors.DarkBorder
val GlassBorderCyan = Color(0x5222C55E)

val VoidBg = AmoledBlack
val ObsidianBg = AmoledBlack
val ObsidianSurface = GlassSurface
val ObsidianCard = GlassCard
val ObsidianCardAlt = GlassCardElevated
val ObsidianBorder = GlassBorder
val GlassBorderHighlight = GlassBorderCyan

// Remapped away from old neon cyan/purple AI-slop
val JarvisCyan = GkDesignTokens.Colors.SignalEmeraldLight
val JarvisBlue = GkDesignTokens.Colors.StatusInfo
val JarvisPurple = GkDesignTokens.Colors.SlatePrimary
val JarvisGold = GkDesignTokens.Colors.StatusWarning
val JarvisEmerald = GkDesignTokens.Colors.SignalEmerald
val JarvisSlate = GkDesignTokens.Colors.DarkTextSecondary
val JarvisCrimson = GkDesignTokens.Colors.StatusDangerLight

val ElectricIndigo = GkDesignTokens.Colors.SignalEmerald
val ElectricIndigoSoft = GkDesignTokens.Colors.SignalEmeraldContainerDark
val NeonCyan = GkDesignTokens.Colors.SignalEmeraldLight
val BrandBlue = GkDesignTokens.Colors.StatusInfo
val BrandGreen = GkDesignTokens.Colors.SignalEmerald
val BrandGreenSoft = GkDesignTokens.Colors.SignalEmeraldContainerDark
val BrandAmber = GkDesignTokens.Colors.StatusWarning
val BrandAmberSoft = GkDesignTokens.Colors.StatusWarningContainerDark
val BrandRed = GkDesignTokens.Colors.StatusDangerLight
val BrandRedSoft = GkDesignTokens.Colors.StatusDangerContainerDark

val TextPrimary = GkDesignTokens.Colors.DarkTextPrimary
val TextSecondary = Color(0xFFCBD5E1)
val TextMuted = GkDesignTokens.Colors.DarkTextSecondary
val SurfaceLight = GkDesignTokens.Colors.LightBackground

@Composable
fun GkAiAgentTheme(content: @Composable () -> Unit) {
    GkTheme(darkTheme = true, content = content)
}
