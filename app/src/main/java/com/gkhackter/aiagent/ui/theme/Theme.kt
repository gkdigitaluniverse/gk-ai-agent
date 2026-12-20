package com.gkhackter.aiagent.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

val BrandBlue = Color(0xFF2563EB)
val BrandBlueSoft = Color(0xFFDBEAFE)
val BrandGreen = Color(0xFF16A34A)
val BrandGreenSoft = Color(0xFFDCFCE7)
val BrandYellow = Color(0xFFEAB308)
val BrandYellowSoft = Color(0xFFFEF9C3)
val BrandRed = Color(0xFFDC2626)
val BrandRedSoft = Color(0xFFFEE2E2)
val SurfaceLight = Color(0xFFF8FAFC)
val TextPrimary = Color(0xFF0F172A)
val TextMuted = Color(0xFF64748B)

private val GkLightColorScheme = lightColorScheme(
    primary = BrandBlue,
    onPrimary = Color.White,
    primaryContainer = BrandBlueSoft,
    onPrimaryContainer = Color(0xFF1E3A8A),
    secondary = BrandGreen,
    onSecondary = Color.White,
    background = SurfaceLight,
    onBackground = TextPrimary,
    surface = Color.White,
    onSurface = TextPrimary,
    error = BrandRed,
    onError = Color.White
)

private val GkTypography = Typography(
    titleLarge = TextStyle(fontSize = 22.sp, fontWeight = FontWeight.ExtraBold, color = TextPrimary),
    titleMedium = TextStyle(fontSize = 17.sp, fontWeight = FontWeight.Bold, color = TextPrimary),
    bodyLarge = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.Medium, color = TextPrimary),
    bodyMedium = TextStyle(fontSize = 13.sp, fontWeight = FontWeight.Normal, color = TextMuted)
)

@Composable
fun GkAiAgentTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = GkLightColorScheme,
        typography = GkTypography,
        content = content
    )
}
