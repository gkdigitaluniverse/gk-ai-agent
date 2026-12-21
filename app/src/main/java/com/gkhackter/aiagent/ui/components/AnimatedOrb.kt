package com.gkhackter.aiagent.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.gkhackter.aiagent.agent.JarvisVisualState
import com.gkhackter.aiagent.ui.theme.GkDesignTokens

/**
 * PHASE 1 — STEP 8: Precision Hardware-Grade Animated Companion Orb.
 *
 * Uses UI/UX Pro Max Industrial Slate + Signal Emerald tokens (zero neon purple/cyan slop),
 * calibrated state-reactive breathing synced to voice amplitude, and concentric orbital rings.
 */
@Composable
fun AnimatedOrb(
    visualState: JarvisVisualState,
    amplitude: Float,
    isLiveActive: Boolean,
    size: Dp = 132.dp,
    onClick: () -> Unit
) {
    val transition = rememberInfiniteTransition(label = "gk_os_orb")
    val pulse by transition.animateFloat(
        initialValue = 0.95f,
        targetValue = 1.05f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = if (isLiveActive) 1350 else 2600, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "orb_pulse"
    )
    val orbitAngle by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(
                durationMillis = if (visualState == JarvisVisualState.THINKING_ACTING) 2200 else 6400,
                easing = LinearEasing
            ),
            repeatMode = RepeatMode.Restart
        ),
        label = "orb_rotate"
    )

    val (primaryColor, secondaryColor) = when (visualState) {
        JarvisVisualState.CONNECTED_LISTENING ->
            GkDesignTokens.Colors.SignalEmeraldLight to GkDesignTokens.Colors.SignalEmerald
        JarvisVisualState.THINKING_ACTING ->
            GkDesignTokens.Colors.StatusInfo to GkDesignTokens.Colors.SignalEmerald
        JarvisVisualState.SPEAKING ->
            GkDesignTokens.Colors.SignalEmeraldLight to GkDesignTokens.Colors.StatusInfo
        JarvisVisualState.TAMPER_ALERT ->
            GkDesignTokens.Colors.StatusDangerLight to GkDesignTokens.Colors.StatusWarning
        JarvisVisualState.PAUSED_MUTED ->
            GkDesignTokens.Colors.SlateSecondary to GkDesignTokens.Colors.SlatePrimary
    }

    val ampBoost = 1f + (amplitude.coerceIn(0f, 1f) * 0.12f)
    val scale = pulse * ampBoost

    Box(
        modifier = Modifier
            .size(size)
            .semantics {
                contentDescription = if (isLiveActive) "माइक म्यूट या अनम्यूट करें" else "लाइव सत्र शुरू करें"
            }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                role = Role.Button,
                onClick = onClick
            ),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.size(size)) {
            val cx = this.size.width / 2f
            val cy = this.size.height / 2f
            val center = Offset(cx, cy)
            val baseR = (this.size.minDimension / 2f) * 0.58f * scale

            // 1. Subtle calibrated ambient halo
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        primaryColor.copy(alpha = if (isLiveActive) 0.34f else 0.14f),
                        secondaryColor.copy(alpha = 0.08f),
                        Color.Transparent
                    ),
                    center = center,
                    radius = baseR * 1.62f
                ),
                radius = baseR * 1.62f,
                center = center
            )

            // 2. Precision concentric telemetry arcs
            rotate(degrees = orbitAngle, pivot = center) {
                val ringR = baseR * 1.18f
                drawArc(
                    color = primaryColor.copy(alpha = 0.78f),
                    startAngle = 0f,
                    sweepAngle = 110f,
                    useCenter = false,
                    topLeft = Offset(cx - ringR, cy - ringR),
                    size = Size(ringR * 2f, ringR * 2f),
                    style = Stroke(width = 3.5f, cap = StrokeCap.Round)
                )
                drawArc(
                    color = secondaryColor.copy(alpha = 0.52f),
                    startAngle = 180f,
                    sweepAngle = 88f,
                    useCenter = false,
                    topLeft = Offset(cx - ringR, cy - ringR),
                    size = Size(ringR * 2f, ringR * 2f),
                    style = Stroke(width = 2.5f, cap = StrokeCap.Round)
                )
            }

            // 3. Hardware-grade shaded core sphere
            val lightCenter = Offset(cx - baseR * 0.28f, cy - baseR * 0.30f)
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        Color.White.copy(alpha = 0.88f),
                        primaryColor.copy(alpha = 0.96f),
                        secondaryColor.copy(alpha = 0.94f),
                        GkDesignTokens.Colors.DarkBackground
                    ),
                    center = lightCenter,
                    radius = baseR * 1.48f
                ),
                radius = baseR,
                center = center
            )

            // 4. Crisp specular highlight
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        Color.White.copy(alpha = 0.50f),
                        Color.Transparent
                    ),
                    center = Offset(cx - baseR * 0.32f, cy - baseR * 0.34f),
                    radius = baseR * 0.38f
                ),
                radius = baseR * 0.38f,
                center = Offset(cx - baseR * 0.32f, cy - baseR * 0.34f)
            )
        }
    }
}
