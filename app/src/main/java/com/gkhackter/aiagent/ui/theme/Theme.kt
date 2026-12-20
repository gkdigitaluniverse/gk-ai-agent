package com.gkhackter.aiagent.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

val VoidBg = Color(0xFF03060D)
val ObsidianBg = VoidBg
val ObsidianSurface = Color(0xFF0B1221)
val ObsidianCard = Color(0xFF10192D)
val ObsidianCardAlt = Color(0xFF17233D)
val ObsidianBorder = Color(0xFF233252)
val GlassBorderHighlight = Color(0x4D38BDF8)

val JarvisBlue = Color(0xFF2563EB)
val JarvisCyan = Color(0xFF00D4FF)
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
val SurfaceLight = VoidBg

private val JarvisColorScheme = darkColorScheme(
    primary = JarvisBlue,
    onPrimary = Color.White,
    primaryContainer = ElectricIndigoSoft,
    onPrimaryContainer = Color(0xFFDBEAFE),
    secondary = JarvisEmerald,
    onSecondary = Color(0xFF022C22),
    secondaryContainer = BrandGreenSoft,
    onSecondaryContainer = Color(0xFFA7F3D0),
    tertiary = JarvisCyan,
    onTertiary = Color(0xFF083344),
    error = JarvisCrimson,
    onError = Color.White,
    errorContainer = BrandRedSoft,
    onErrorContainer = Color(0xFFFECACA),
    background = VoidBg,
    onBackground = TextPrimary,
    surface = ObsidianSurface,
    onSurface = TextPrimary,
    surfaceVariant = ObsidianCard,
    onSurfaceVariant = TextMuted,
    outline = ObsidianBorder
)

private val AppTypography = Typography(
    displaySmall = TextStyle(
        fontWeight = FontWeight.Black,
        fontSize = 28.sp,
        lineHeight = 36.sp,
        color = TextPrimary
    ),
    headlineMedium = TextStyle(
        fontWeight = FontWeight.ExtraBold,
        fontSize = 23.sp,
        lineHeight = 31.sp,
        color = TextPrimary
    ),
    titleLarge = TextStyle(
        fontWeight = FontWeight.Bold,
        fontSize = 19.sp,
        lineHeight = 26.sp,
        color = TextPrimary
    ),
    titleMedium = TextStyle(
        fontWeight = FontWeight.Bold,
        fontSize = 15.sp,
        lineHeight = 22.sp,
        color = TextPrimary
    ),
    bodyLarge = TextStyle(
        fontWeight = FontWeight.Normal,
        fontSize = 14.5.sp,
        lineHeight = 21.sp,
        color = TextPrimary
    ),
    bodyMedium = TextStyle(
        fontWeight = FontWeight.Normal,
        fontSize = 13.sp,
        lineHeight = 19.sp,
        color = TextSecondary
    ),
    labelMedium = TextStyle(
        fontWeight = FontWeight.SemiBold,
        fontSize = 11.sp,
        lineHeight = 15.sp,
        letterSpacing = 0.5.sp,
        color = TextMuted
    )
)

@Composable
fun GkAiAgentTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = JarvisColorScheme,
        typography = AppTypography,
        content = content
    )
}
