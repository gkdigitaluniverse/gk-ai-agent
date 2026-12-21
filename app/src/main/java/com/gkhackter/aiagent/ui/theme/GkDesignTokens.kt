package com.gkhackter.aiagent.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * PHASE 1 — STEP 6: GK AI Agent Bespoke Design Tokens.
 *
 * Generated with `nextlevelbuilder/ui-ux-pro-max-skill` (`--stack jetpack-compose`)
 * using Industrial Slate + Signal Emerald (Light) and Obsidian Graphite + Signal Emerald (Dark).
 *
 * Design Philosophy:
 * - Zero generic AI purple/pink neon gradients.
 * - Calm, hardware-grade Android OS control center aesthetic (inspired by precision Swiss UI).
 * - WCAG AA contrast-verified text & surface pairings across both Light and Dark themes.
 * - Strict 4dp spacing rhythm and >=48dp minimum interactive touch targets.
 */
object GkDesignTokens {

    object Colors {
        // Brand & Signal Accents (Industrial Slate + Emerald — zero purple slop)
        val SignalEmerald = Color(0xFF059669)
        val SignalEmeraldLight = Color(0xFF22C55E)
        val SignalEmeraldContainerDark = Color(0xFF064E3B)
        val SignalEmeraldContainerLight = Color(0xFFD1FAE5)

        val SlatePrimary = Color(0xFF334155)
        val SlateSecondary = Color(0xFF475569)

        // Semantic Status Colors (never rely on color alone — always pair with icon/label)
        val StatusWarning = Color(0xFFD97706)
        val StatusWarningContainerDark = Color(0xFF451A03)
        val StatusWarningContainerLight = Color(0xFFFEF3C7)

        val StatusDanger = Color(0xFFDC2626)
        val StatusDangerLight = Color(0xFFEF4444)
        val StatusDangerContainerDark = Color(0xFF450A0A)
        val StatusDangerContainerLight = Color(0xFFFEE2E2)

        val StatusInfo = Color(0xFF0284C7)

        // Dark Theme — Obsidian Graphite Surfaces (OLED battery-friendly)
        val DarkBackground = Color(0xFF090D16)
        val DarkSurface = Color(0xFF0F1623)
        val DarkSurfaceElevated = Color(0xFF161F30)
        val DarkSurfaceHighest = Color(0xFF1E293B)
        val DarkBorder = Color(0xFF273449)
        val DarkTextPrimary = Color(0xFFF8FAFC)
        val DarkTextSecondary = Color(0xFF94A3B8)

        // Light Theme — Crisp Architectural Slate-White Surfaces
        val LightBackground = Color(0xFFF8FAFC)
        val LightSurface = Color(0xFFFFFFFF)
        val LightSurfaceElevated = Color(0xFFF1F5F9)
        val LightSurfaceHighest = Color(0xFFE2E8F0)
        val LightBorder = Color(0xFFE2E8F0)
        val LightTextPrimary = Color(0xFF0F172A)
        val LightTextSecondary = Color(0xFF475569)
    }

    object Spacing {
        val Xxs = 4.dp
        val Xs = 8.dp
        val Sm = 12.dp
        val Md = 16.dp
        val Lg = 20.dp
        val Xl = 24.dp
        val Xxl = 32.dp
        val ScreenHorizontal = 16.dp
        val MinTouchTarget = 48.dp
    }

    object Radii {
        val Chip = 10.dp
        val Button = 12.dp
        val Input = 16.dp
        val Card = 18.dp
        val Sheet = 24.dp
        val Pill = 999.dp
    }

    object Elevation {
        val Flat = 0.dp
        val Subtle = 1.dp
        val Card = 2.dp
        val Floating = 6.dp
    }

    object TypeScale {
        val DisplayLarge = 30.sp
        val HeadlineMedium = 22.sp
        val TitleLarge = 18.sp
        val TitleMedium = 16.sp
        val BodyLarge = 15.sp
        val BodyMedium = 14.sp
        val LabelLarge = 13.sp
        val LabelMedium = 12.sp
        val LabelSmall = 11.sp
    }

    object Motion {
        const val QuickMs = 150
        const val StandardMs = 240
        const val EmphasizedMs = 360
        const val StaggerStepMs = 45
    }
}
