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
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.gkhackter.aiagent.agent.JarvisVisualState
import com.gkhackter.aiagent.ui.theme.JarvisBlue
import com.gkhackter.aiagent.ui.theme.JarvisCrimson
import com.gkhackter.aiagent.ui.theme.JarvisCyan
import com.gkhackter.aiagent.ui.theme.JarvisEmerald
import com.gkhackter.aiagent.ui.theme.JarvisGold
import com.gkhackter.aiagent.ui.theme.JarvisPurple
import com.gkhackter.aiagent.ui.theme.JarvisSlate

/**
 * GK v5.0 Step 5 — 3D-Depth Smooth Animated Orb:
 * Multi-layered radial lighting, rotating orbital arcs, specular rim highlight,
 * and state-reactive breathing synced to voice amplitude.
 */
@Composable
fun AnimatedOrb(
    visualState: JarvisVisualState,
    amplitude: Float,
    isLiveActive: Boolean,
    size: Dp = 156.dp,
    onClick: () -> Unit
) {
    val transition = rememberInfiniteTransition(label = "gk_v5_orb")
    val pulse by transition.animateFloat(
        initialValue = 0.94f,
        targetValue = 1.06f,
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
            animation = tween(durationMillis = if (visualState == JarvisVisualState.THINKING_ACTING) 2200 else 5800, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "orb_rotate"
    )

    val (primaryColor, secondaryColor) = when (visualState) {
        JarvisVisualState.CONNECTED_LISTENING -> JarvisCyan to JarvisBlue
        JarvisVisualState.THINKING_ACTING -> JarvisPurple to JarvisGold
        JarvisVisualState.SPEAKING -> JarvisEmerald to JarvisCyan
        JarvisVisualState.TAMPER_ALERT -> JarvisCrimson to JarvisGold
        JarvisVisualState.PAUSED_MUTED -> JarvisSlate to Color(0xFF334155)
    }

    val ampBoost = 1f + (amplitude.coerceIn(0f, 1f) * 0.14f)
    val scale = pulse * ampBoost

    Box(
        modifier = Modifier
            .size(size)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick
            ),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.size(size)) {
            val cx = this.size.width / 2f
            val cy = this.size.height / 2f
            val center = Offset(cx, cy)
            val baseR = (this.size.minDimension / 2f) * 0.62f * scale

            // 1. Ambient outer halo
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        primaryColor.copy(alpha = if (isLiveActive) 0.42f else 0.18f),
                        secondaryColor.copy(alpha = 0.10f),
                        Color.Transparent
                    ),
                    center = center,
                    radius = baseR * 1.65f
                ),
                radius = baseR * 1.65f,
                center = center
            )

            // 2. Rotating dual 3D orbital rings
            rotate(degrees = orbitAngle, pivot = center) {
                val ringR = baseR * 1.18f
                drawArc(
                    color = primaryColor.copy(alpha = 0.72f),
                    startAngle = 0f,
                    sweepAngle = 115f,
                    useCenter = false,
                    topLeft = Offset(cx - ringR, cy - ringR),
                    size = Size(ringR * 2f, ringR * 2f),
                    style = Stroke(width = 3.5f, cap = StrokeCap.Round)
                )
                drawArc(
                    color = secondaryColor.copy(alpha = 0.55f),
                    startAngle = 180f,
                    sweepAngle = 95f,
                    useCenter = false,
                    topLeft = Offset(cx - ringR, cy - ringR),
                    size = Size(ringR * 2f, ringR * 2f),
                    style = Stroke(width = 2.5f, cap = StrokeCap.Round)
                )
            }

            // 3. 3D-shaded core sphere (offset light source for realistic spherical depth)
            val lightCenter = Offset(cx - baseR * 0.30f, cy - baseR * 0.32f)
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        Color.White.copy(alpha = 0.92f),
                        primaryColor.copy(alpha = 0.95f),
                        secondaryColor.copy(alpha = 0.92f),
                        Color(0xFF04070F)
                    ),
                    center = lightCenter,
                    radius = baseR * 1.45f
                ),
                radius = baseR,
                center = center
            )

            // 4. Crisp top-left glass specular highlight
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        Color.White.copy(alpha = 0.58f),
                        Color.Transparent
                    ),
                    center = Offset(cx - baseR * 0.34f, cy - baseR * 0.36f),
                    radius = baseR * 0.42f
                ),
                radius = baseR * 0.42f,
                center = Offset(cx - baseR * 0.34f, cy - baseR * 0.36f)
            )
        }
    }
}
