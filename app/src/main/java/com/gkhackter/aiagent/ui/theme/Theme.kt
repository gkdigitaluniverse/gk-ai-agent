package com.gkhackter.aiagent.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

val ObsidianBg = Color(0xFF070B14)
val ObsidianSurface = Color(0xFF0F172A)
val ObsidianCard = Color(0xFF151E32)
val ObsidianCardAlt = Color(0xFF1B2740)
val ObsidianBorder = Color(0xFF26334D)

val ElectricIndigo = Color(0xFF6366F1)
val ElectricIndigoSoft = Color(0xFF312E81)
val NeonCyan = Color(0xFF22D3EE)
val BrandBlue = ElectricIndigo
val BrandGreen = Color(0xFF10B981)
val BrandGreenSoft = Color(0xFF064E3B)
val BrandAmber = Color(0xFFF59E0B)
val BrandAmberSoft = Color(0xFF451A03)
val BrandRed = Color(0xFFEF4444)
val BrandRedSoft = Color(0xFF450A0A)

val TextPrimary = Color(0xFFF8FAFC)
val TextSecondary = Color(0xFFCBD5E1)
val TextMuted = Color(0xFF94A3B8)
val SurfaceLight = ObsidianBg

private val ObsidianColorScheme = darkColorScheme(
    primary = ElectricIndigo,
    onPrimary = Color.White,
    primaryContainer = ElectricIndigoSoft,
    onPrimaryContainer = Color(0xFFE0E7FF),
    secondary = BrandGreen,
    onSecondary = Color(0xFF022C22),
    secondaryContainer = BrandGreenSoft,
    onSecondaryContainer = Color(0xFFA7F3D0),
    tertiary = NeonCyan,
    onTertiary = Color(0xFF083344),
    error = BrandRed,
    onError = Color.White,
    errorContainer = BrandRedSoft,
    onErrorContainer = Color(0xFFFECACA),
    background = ObsidianBg,
    onBackground = TextPrimary,
    surface = ObsidianSurface,
    onSurface = TextPrimary,
    surfaceVariant = ObsidianCard,
    onSurfaceVariant = TextMuted,
    outline = ObsidianBorder
)

private val AppTypography = Typography(
    headlineMedium = TextStyle(
        fontWeight = FontWeight.ExtraBold,
        fontSize = 24.sp,
        lineHeight = 30.sp,
        color = TextPrimary
    ),
    titleLarge = TextStyle(
        fontWeight = FontWeight.Bold,
        fontSize = 20.sp,
        lineHeight = 26.sp,
        color = TextPrimary
    ),
    titleMedium = TextStyle(
        fontWeight = FontWeight.Bold,
        fontSize = 16.sp,
        lineHeight = 22.sp,
        color = TextPrimary
    ),
    bodyLarge = TextStyle(
        fontWeight = FontWeight.Normal,
        fontSize = 15.sp,
        lineHeight = 22.sp,
        color = TextPrimary
    ),
    bodyMedium = TextStyle(
        fontWeight = FontWeight.Normal,
        fontSize = 13.sp,
        lineHeight = 19.sp,
        color = TextSecondary
    )
)

@Composable
fun GkAiAgentTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = ObsidianColorScheme,
        typography = AppTypography,
        content = content
    )
}
