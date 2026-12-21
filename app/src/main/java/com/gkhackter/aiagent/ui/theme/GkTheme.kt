package com.gkhackter.aiagent.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/**
 * PHASE 1 — STEP 7: Brand-new GK AI Agent Material 3 Theme.
 *
 * Replaces all old neon cyan/purple AI-generated styling with the UI/UX Pro Max
 * Industrial Slate + Signal Emerald design system supporting both Dark and Light modes.
 */
private val GkDarkColorScheme = darkColorScheme(
    primary = GkDesignTokens.Colors.SignalEmeraldLight,
    onPrimary = Color(0xFF052E16),
    primaryContainer = GkDesignTokens.Colors.SignalEmeraldContainerDark,
    onPrimaryContainer = GkDesignTokens.Colors.DarkTextPrimary,
    secondary = Color(0xFF94A3B8),
    onSecondary = Color(0xFF0F172A),
    secondaryContainer = GkDesignTokens.Colors.DarkSurfaceHighest,
    onSecondaryContainer = GkDesignTokens.Colors.DarkTextPrimary,
    tertiary = GkDesignTokens.Colors.StatusInfo,
    onTertiary = Color(0xFF082F49),
    background = GkDesignTokens.Colors.DarkBackground,
    onBackground = GkDesignTokens.Colors.DarkTextPrimary,
    surface = GkDesignTokens.Colors.DarkSurface,
    onSurface = GkDesignTokens.Colors.DarkTextPrimary,
    surfaceVariant = GkDesignTokens.Colors.DarkSurfaceElevated,
    onSurfaceVariant = GkDesignTokens.Colors.DarkTextSecondary,
    outline = GkDesignTokens.Colors.DarkBorder,
    outlineVariant = Color(0xFF1E293B),
    error = GkDesignTokens.Colors.StatusDangerLight,
    onError = Color(0xFFFFFFFF),
    errorContainer = GkDesignTokens.Colors.StatusDangerContainerDark,
    onErrorContainer = Color(0xFFFECACA)
)

private val GkLightColorScheme = lightColorScheme(
    primary = GkDesignTokens.Colors.SignalEmerald,
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = GkDesignTokens.Colors.SignalEmeraldContainerLight,
    onPrimaryContainer = Color(0xFF064E3B),
    secondary = GkDesignTokens.Colors.SlatePrimary,
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = GkDesignTokens.Colors.LightSurfaceElevated,
    onSecondaryContainer = GkDesignTokens.Colors.LightTextPrimary,
    tertiary = GkDesignTokens.Colors.StatusInfo,
    onTertiary = Color(0xFFFFFFFF),
    background = GkDesignTokens.Colors.LightBackground,
    onBackground = GkDesignTokens.Colors.LightTextPrimary,
    surface = GkDesignTokens.Colors.LightSurface,
    onSurface = GkDesignTokens.Colors.LightTextPrimary,
    surfaceVariant = GkDesignTokens.Colors.LightSurfaceElevated,
    onSurfaceVariant = GkDesignTokens.Colors.LightTextSecondary,
    outline = GkDesignTokens.Colors.LightBorder,
    outlineVariant = GkDesignTokens.Colors.LightSurfaceHighest,
    error = GkDesignTokens.Colors.StatusDanger,
    onError = Color(0xFFFFFFFF),
    errorContainer = GkDesignTokens.Colors.StatusDangerContainerLight,
    onErrorContainer = Color(0xFF7F1D1D)
)

val GkTypography = Typography(
    displayLarge = TextStyle(
        fontSize = GkDesignTokens.TypeScale.DisplayLarge,
        lineHeight = 36.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = (-0.6).sp
    ),
    headlineMedium = TextStyle(
        fontSize = GkDesignTokens.TypeScale.HeadlineMedium,
        lineHeight = 28.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = (-0.3).sp
    ),
    titleLarge = TextStyle(
        fontSize = GkDesignTokens.TypeScale.TitleLarge,
        lineHeight = 24.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = (-0.2).sp
    ),
    titleMedium = TextStyle(
        fontSize = GkDesignTokens.TypeScale.TitleMedium,
        lineHeight = 22.sp,
        fontWeight = FontWeight.SemiBold
    ),
    bodyLarge = TextStyle(
        fontSize = GkDesignTokens.TypeScale.BodyLarge,
        lineHeight = 22.sp,
        fontWeight = FontWeight.Normal
    ),
    bodyMedium = TextStyle(
        fontSize = GkDesignTokens.TypeScale.BodyMedium,
        lineHeight = 20.sp,
        fontWeight = FontWeight.Normal
    ),
    labelLarge = TextStyle(
        fontSize = GkDesignTokens.TypeScale.LabelLarge,
        lineHeight = 18.sp,
        fontWeight = FontWeight.SemiBold
    ),
    labelMedium = TextStyle(
        fontSize = GkDesignTokens.TypeScale.LabelMedium,
        lineHeight = 16.sp,
        fontWeight = FontWeight.Medium
    ),
    labelSmall = TextStyle(
        fontSize = GkDesignTokens.TypeScale.LabelSmall,
        lineHeight = 14.sp,
        fontWeight = FontWeight.Medium
    )
)

val GkShapes = Shapes(
    extraSmall = RoundedCornerShape(GkDesignTokens.Radii.Chip),
    small = RoundedCornerShape(GkDesignTokens.Radii.Button),
    medium = RoundedCornerShape(GkDesignTokens.Radii.Input),
    large = RoundedCornerShape(GkDesignTokens.Radii.Card),
    extraLarge = RoundedCornerShape(GkDesignTokens.Radii.Sheet)
)

@Composable
fun GkTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = if (darkTheme) GkDarkColorScheme else GkLightColorScheme,
        typography = GkTypography,
        shapes = GkShapes,
        content = content
    )
}
