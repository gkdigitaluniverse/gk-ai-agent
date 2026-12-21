package com.gkhackter.aiagent.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

// GK v5.0 Pure AMOLED Dark + Subtle Glass Surface Palette
val AmoledBlack = Color(0xFF000000)
val GlassSurface = Color(0xFF0B0F17)
val GlassCard = Color(0xFF111827)
val GlassCardElevated = Color(0xFF161F30)
val GlassBorder = Color(0x24FFFFFF)
val GlassBorderCyan = Color(0x4D00E5FF)

// Legacy aliases preserved for clean compatibility across components
val VoidBg = AmoledBlack
val ObsidianBg = AmoledBlack
val ObsidianSurface = GlassSurface
val ObsidianCard = GlassCard
val ObsidianCardAlt = GlassCardElevated
val ObsidianBorder = GlassBorder
val GlassBorderHighlight = GlassBorderCyan

val JarvisCyan = Color(0xFF00E5FF)
val JarvisBlue = Color(0xFF3B82F6)
val JarvisPurple = Color(0xFF8B5CF6)
val JarvisGold = Color(0xFFF59E0B)
val JarvisEmerald = Color(0xFF10B981)
val JarvisSlate = Color(0xFF64748B)
val JarvisCrimson = Color(0xFFEF4444)

val ElectricIndigo = JarvisBlue
val ElectricIndigoSoft = Color(0xFF1E3A8A)
val NeonCyan = JarvisCyan
val BrandBlue = JarvisBlue
val BrandGreen = JarvisEmerald
val BrandGreenSoft = Color(0xFF064E3B)
val BrandAmber = JarvisGold
val BrandAmberSoft = Color(0xFF451A03)
val BrandRed = JarvisCrimson
val BrandRedSoft = Color(0xFF450A0A)

val TextPrimary = Color(0xFFF8FAFC)
val TextSecondary = Color(0xFFCBD5E1)
val TextMuted = Color(0xFF94A3B8)
val SurfaceLight = AmoledBlack

private val GkV5AmoledScheme = darkColorScheme(
    primary = JarvisCyan,
    onPrimary = Color(0xFF00131A),
    primaryContainer = Color(0xFF0C2A3B),
    onPrimaryContainer = TextPrimary,
    secondary = JarvisPurple,
    onSecondary = TextPrimary,
    secondaryContainer = Color(0xFF231542),
    onSecondaryContainer = TextPrimary,
    tertiary = JarvisEmerald,
    onTertiary = Color(0xFF001C12),
    background = AmoledBlack,
    onBackground = TextPrimary,
    surface = GlassSurface,
    onSurface = TextPrimary,
    surfaceVariant = GlassCard,
    onSurfaceVariant = TextSecondary,
    outline = GlassBorder,
    error = JarvisCrimson,
    onError = TextPrimary
)

private val GkV5Typography = Typography(
    headlineMedium = TextStyle(
        fontSize = 24.sp,
        lineHeight = 30.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = (-0.3).sp,
        color = TextPrimary
    ),
    titleLarge = TextStyle(
        fontSize = 19.sp,
        lineHeight = 25.sp,
        fontWeight = FontWeight.SemiBold,
        color = TextPrimary
    ),
    titleMedium = TextStyle(
        fontSize = 15.sp,
        lineHeight = 21.sp,
        fontWeight = FontWeight.SemiBold,
        color = TextPrimary
    ),
    bodyLarge = TextStyle(
        fontSize = 15.sp,
        lineHeight = 22.sp,
        color = TextPrimary
    ),
    bodyMedium = TextStyle(
        fontSize = 13.5.sp,
        lineHeight = 20.sp,
        color = TextSecondary
    ),
    labelMedium = TextStyle(
        fontSize = 12.sp,
        lineHeight = 16.sp,
        fontWeight = FontWeight.Medium,
        color = TextMuted
    )
)

@Composable
fun GkAiAgentTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = GkV5AmoledScheme,
        typography = GkV5Typography,
        content = content
    )
}
