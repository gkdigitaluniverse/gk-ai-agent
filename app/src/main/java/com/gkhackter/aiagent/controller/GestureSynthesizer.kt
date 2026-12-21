package com.gkhackter.aiagent.controller

import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.os.Build
import android.view.WindowInsets
import android.view.WindowManager
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

/**
 * Pure 2D screen coordinate in pixels.
 */
data class GesturePoint(val x: Float, val y: Float)

/**
 * System gesture exclusion margins in pixels (mirrors `WindowInsets.Type.systemGestures()`).
 */
data class SystemGestureMargins(
    val left: Int = DEFAULT_SIDE_PX,
    val top: Int = DEFAULT_TOP_PX,
    val right: Int = DEFAULT_SIDE_PX,
    val bottom: Int = DEFAULT_BOTTOM_PX
) {
    companion object {
        const val DEFAULT_SIDE_PX = 48
        const val DEFAULT_TOP_PX = 64
        const val DEFAULT_BOTTOM_PX = 84
    }
}

/**
 * Safe-area clamping guard preventing synthesized gestures from accidentally triggering
 * OS Back-swipe, Home-bar, or Notification shade system gestures.
 */
object EdgeGuard {

    /**
     * Reads live `WindowInsets.Type.systemGestures()` on Android 11+ (API 30+),
     * falling back to conservative defaults on older APIs.
     */
    fun readSystemGestureMargins(windowManager: WindowManager?): SystemGestureMargins {
        if (windowManager == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            return SystemGestureMargins()
        }
        return runCatching {
            val insets = windowManager.currentWindowMetrics.windowInsets
                .getInsetsIgnoringVisibility(WindowInsets.Type.systemGestures())
            SystemGestureMargins(
                left = insets.left.coerceAtLeast(16),
                top = insets.top.coerceAtLeast(24),
                right = insets.right.coerceAtLeast(16),
                bottom = insets.bottom.coerceAtLeast(24)
            )
        }.getOrDefault(SystemGestureMargins())
    }

    /**
     * Clamps a single coordinate safely inside `[left + extra, screenW - right - extra]`
     * and `[top + extra, screenH - bottom - extra]`.
     */
    fun clampPoint(
        x: Float,
        y: Float,
        screenWidth: Int,
        screenHeight: Int,
        margins: SystemGestureMargins = SystemGestureMargins(),
        extraPaddingPx: Int = 8
    ): GesturePoint {
        val minX = (margins.left + extraPaddingPx).toFloat().coerceAtMost(screenWidth / 2f)
        val maxX = (screenWidth - margins.right - extraPaddingPx).toFloat().coerceAtLeast(minX)
        val minY = (margins.top + extraPaddingPx).toFloat().coerceAtMost(screenHeight / 2f)
        val maxY = (screenHeight - margins.bottom - extraPaddingPx).toFloat().coerceAtLeast(minY)
        return GesturePoint(
            x = x.coerceIn(minX, maxX),
            y = y.coerceIn(minY, maxY)
        )
    }

    /** Returns true when `(x, y)` lies strictly inside the safe non-system-gesture zone. */
    fun isSafePoint(
        x: Float,
        y: Float,
        screenWidth: Int,
        screenHeight: Int,
        margins: SystemGestureMargins = SystemGestureMargins(),
        extraPaddingPx: Int = 8
    ): Boolean {
        val clamped = clampPoint(x, y, screenWidth, screenHeight, margins, extraPaddingPx)
        return clamped.x == x && clamped.y == y
    }
}

/**
 * Pure JVM-testable description of a single synthesized stroke (cubic Bézier or polyline).
 */
data class SynthesizedStroke(
    val waypoints: List<GesturePoint>,
    val durationMs: Long
)

/**
 * PHASE 2 — STEP 14: Natural Human-Like Gesture Synthesizer + EdgeGuard.
 *
 * Generates cubic Bézier swipes with controlled micro-jitter, subtle tap offsets,
 * and symmetric multi-stroke pinch/rotate gestures—always clamped clear of system gesture edges.
 */
object GestureSynthesizer {

    const val DEFAULT_SWIPE_DURATION_MS = 320L
    const val DEFAULT_TAP_DURATION_MS = 55L
    const val DEFAULT_PINCH_DURATION_MS = 420L
    const val DEFAULT_ROTATE_DURATION_MS = 480L
    private const val MIN_STROKE_DURATION_MS = 40L
    private const val MAX_STROKE_DURATION_MS = 2_000L

    /**
     * Computes a tap point with tiny human micro-jitter clamped strictly inside [EdgeGuard].
     */
    fun buildTapPoint(
        x: Float,
        y: Float,
        screenWidth: Int,
        screenHeight: Int,
        margins: SystemGestureMargins = SystemGestureMargins(),
        jitterPx: Float = 2.5f,
        random: Random = Random.Default
    ): GesturePoint {
        val jx = if (jitterPx > 0f) (random.nextFloat() * 2f - 1f) * jitterPx else 0f
        val jy = if (jitterPx > 0f) (random.nextFloat() * 2f - 1f) * jitterPx else 0f
        return EdgeGuard.clampPoint(x + jx, y + jy, screenWidth, screenHeight, margins)
    }

    /**
     * Samples a smooth cubic Bézier swipe curve between start and end with perpendicular
     * human arc curvature and micro-jitter, clamped safely inside [EdgeGuard].
     */
    fun buildCubicBezierSwipe(
        startX: Float,
        startY: Float,
        endX: Float,
        endY: Float,
        screenWidth: Int,
        screenHeight: Int,
        margins: SystemGestureMargins = SystemGestureMargins(),
        durationMs: Long = DEFAULT_SWIPE_DURATION_MS,
        steps: Int = 12,
        jitterPx: Float = 2.0f,
        random: Random = Random.Default
    ): SynthesizedStroke {
        val p0 = EdgeGuard.clampPoint(startX, startY, screenWidth, screenHeight, margins)
        val p3 = EdgeGuard.clampPoint(endX, endY, screenWidth, screenHeight, margins)
        val dx = p3.x - p0.x
        val dy = p3.y - p0.y
        val dist = hypot(dx.toDouble(), dy.toDouble()).toFloat().coerceAtLeast(1f)

        // Unit perpendicular vector for gentle human arc
        val nx = -dy / dist
        val ny = dx / dist
        val arcMag = (dist * 0.08f).coerceAtMost(42f)
        val sign = if (random.nextBoolean()) 1f else -1f

        val p1 = EdgeGuard.clampPoint(
            p0.x + dx * 0.30f + nx * arcMag * sign,
            p0.y + dy * 0.30f + ny * arcMag * sign,
            screenWidth, screenHeight, margins
        )
        val p2 = EdgeGuard.clampPoint(
            p0.x + dx * 0.72f + nx * arcMag * 0.65f * sign,
            p0.y + dy * 0.72f + ny * arcMag * 0.65f * sign,
            screenWidth, screenHeight, margins
        )

        val safeSteps = steps.coerceIn(4, 32)
        val pts = mutableListOf<GesturePoint>()
        for (i in 0..safeSteps) {
            val t = i.toFloat() / safeSteps.toFloat()
            val u = 1f - t
            val bx = (u * u * u * p0.x) +
                (3f * u * u * t * p1.x) +
                (3f * u * t * t * p2.x) +
                (t * t * t * p3.x)
            val by = (u * u * u * p0.y) +
                (3f * u * u * t * p1.y) +
                (3f * u * t * t * p2.y) +
                (t * t * t * p3.y)

            // Keep exact start/end endpoints; apply micro-jitter only on interior points
            val isInterior = i in 1 until safeSteps
            val jx = if (isInterior && jitterPx > 0f) (random.nextFloat() * 2f - 1f) * jitterPx else 0f
            val jy = if (isInterior && jitterPx > 0f) (random.nextFloat() * 2f - 1f) * jitterPx else 0f
            pts.add(EdgeGuard.clampPoint(bx + jx, by + jy, screenWidth, screenHeight, margins))
        }

        return SynthesizedStroke(
            waypoints = pts,
            durationMs = durationMs.coerceIn(MIN_STROKE_DURATION_MS, MAX_STROKE_DURATION_MS)
        )
    }

    /**
     * Generates a pair of opposing radial strokes for pinch-in (zoom out) or pinch-out (zoom in).
     */
    fun buildPinchStrokes(
        centerX: Float,
        centerY: Float,
        startRadiusPx: Float,
        endRadiusPx: Float,
        screenWidth: Int,
        screenHeight: Int,
        margins: SystemGestureMargins = SystemGestureMargins(),
        angleDeg: Float = 0f,
        durationMs: Long = DEFAULT_PINCH_DURATION_MS
    ): Pair<SynthesizedStroke, SynthesizedStroke> {
        val rad = Math.toRadians(angleDeg.toDouble())
        val cosA = cos(rad).toFloat()
        val sinA = sin(rad).toFloat()
        val safeDur = durationMs.coerceIn(MIN_STROKE_DURATION_MS, MAX_STROKE_DURATION_MS)

        val f1Start = EdgeGuard.clampPoint(
            centerX + cosA * startRadiusPx,
            centerY + sinA * startRadiusPx,
            screenWidth, screenHeight, margins
        )
        val f1End = EdgeGuard.clampPoint(
            centerX + cosA * endRadiusPx,
            centerY + sinA * endRadiusPx,
            screenWidth, screenHeight, margins
        )
        val f2Start = EdgeGuard.clampPoint(
            centerX - cosA * startRadiusPx,
            centerY - sinA * startRadiusPx,
            screenWidth, screenHeight, margins
        )
        val f2End = EdgeGuard.clampPoint(
            centerX - cosA * endRadiusPx,
            centerY - sinA * endRadiusPx,
            screenWidth, screenHeight, margins
        )

        return SynthesizedStroke(listOf(f1Start, f1End), safeDur) to
            SynthesizedStroke(listOf(f2Start, f2End), safeDur)
    }

    /**
     * Generates two opposing circular arc strokes for a multi-touch rotate gesture.
     */
    fun buildRotateStrokes(
        centerX: Float,
        centerY: Float,
        radiusPx: Float,
        startAngleDeg: Float,
        sweepAngleDeg: Float,
        screenWidth: Int,
        screenHeight: Int,
        margins: SystemGestureMargins = SystemGestureMargins(),
        steps: Int = 10,
        durationMs: Long = DEFAULT_ROTATE_DURATION_MS
    ): Pair<SynthesizedStroke, SynthesizedStroke> {
        val safeSteps = steps.coerceIn(4, 24)
        val safeDur = durationMs.coerceIn(MIN_STROKE_DURATION_MS, MAX_STROKE_DURATION_MS)
        val f1 = mutableListOf<GesturePoint>()
        val f2 = mutableListOf<GesturePoint>()

        for (i in 0..safeSteps) {
            val frac = i.toFloat() / safeSteps.toFloat()
            val angle1 = Math.toRadians((startAngleDeg + sweepAngleDeg * frac).toDouble())
            val angle2 = angle1 + Math.PI
            f1.add(
                EdgeGuard.clampPoint(
                    centerX + (cos(angle1) * radiusPx).toFloat(),
                    centerY + (sin(angle1) * radiusPx).toFloat(),
                    screenWidth, screenHeight, margins
                )
            )
            f2.add(
                EdgeGuard.clampPoint(
                    centerX + (cos(angle2) * radiusPx).toFloat(),
                    centerY + (sin(angle2) * radiusPx).toFloat(),
                    screenWidth, screenHeight, margins
                )
            )
        }
        return SynthesizedStroke(f1, safeDur) to SynthesizedStroke(f2, safeDur)
    }

    /** Converts a [SynthesizedStroke] to an Android [Path]. */
    fun toAndroidPath(stroke: SynthesizedStroke): Path {
        val path = Path()
        if (stroke.waypoints.isEmpty()) return path
        val first = stroke.waypoints.first()
        path.moveTo(first.x, first.y)
        for (i in 1 until stroke.waypoints.size) {
            val pt = stroke.waypoints[i]
            path.lineTo(pt.x, pt.y)
        }
        return path
    }

    /** Builds a single-stroke Android [GestureDescription] from a [SynthesizedStroke]. */
    fun toGestureDescription(stroke: SynthesizedStroke): GestureDescription {
        return GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(toAndroidPath(stroke), 0L, stroke.durationMs))
            .build()
    }

    /** Builds a two-finger Android [GestureDescription] (pinch or rotate). */
    fun toMultiStrokeGestureDescription(
        strokes: Pair<SynthesizedStroke, SynthesizedStroke>
    ): GestureDescription {
        val (first, second) = strokes
        return GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(toAndroidPath(first), 0L, first.durationMs))
            .addStroke(GestureDescription.StrokeDescription(toAndroidPath(second), 0L, second.durationMs))
            .build()
    }

    /** Convenience helper returning integer pixel coordinates for logging. */
    fun formatPoint(pt: GesturePoint): String = "(${pt.x.roundToInt()},${pt.y.roundToInt()})"
}
