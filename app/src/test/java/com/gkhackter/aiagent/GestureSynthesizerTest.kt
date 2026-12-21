package com.gkhackter.aiagent

import com.gkhackter.aiagent.controller.EdgeGuard
import com.gkhackter.aiagent.controller.GestureSynthesizer
import com.gkhackter.aiagent.controller.SystemGestureMargins
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/**
 * PHASE 2 — STEP 14: Unit contract test verifying EdgeGuard system-gesture clamping
 * and GestureSynthesizer cubic Bézier swipe, pinch, and rotate geometry invariants.
 */
class GestureSynthesizerTest {

    private val w = 1080
    private val h = 2400
    private val margins = SystemGestureMargins(left = 48, top = 64, right = 48, bottom = 84)

    @Test
    fun edgeGuard_clampsExtremeCoordinatesClearOfSystemGestures() {
        assertFalse(EdgeGuard.isSafePoint(0f, 500f, w, h, margins))
        assertFalse(EdgeGuard.isSafePoint(1079f, 500f, w, h, margins))
        assertFalse(EdgeGuard.isSafePoint(500f, 2390f, w, h, margins))

        val clampedLeft = EdgeGuard.clampPoint(2f, 500f, w, h, margins)
        val clampedBottom = EdgeGuard.clampPoint(540f, 2395f, w, h, margins)
        assertTrue(clampedLeft.x >= 56f)
        assertTrue(clampedBottom.y <= 2308f)
        assertTrue(EdgeGuard.isSafePoint(clampedLeft.x, clampedLeft.y, w, h, margins))
    }

    @Test
    fun cubicBezierSwipe_staysInsideSafeBoundsAndIsDeterministicWithSeed() {
        val s1 = GestureSynthesizer.buildCubicBezierSwipe(
            startX = 0f, startY = 1800f, endX = 1080f, endY = 600f,
            screenWidth = w, screenHeight = h, margins = margins,
            steps = 12, jitterPx = 2f, random = Random(42)
        )
        val s2 = GestureSynthesizer.buildCubicBezierSwipe(
            startX = 0f, startY = 1800f, endX = 1080f, endY = 600f,
            screenWidth = w, screenHeight = h, margins = margins,
            steps = 12, jitterPx = 2f, random = Random(42)
        )

        assertEquals(13, s1.waypoints.size)
        assertEquals(s1.waypoints, s2.waypoints)
        for (pt in s1.waypoints) {
            assertTrue("Unsafe point: $pt", EdgeGuard.isSafePoint(pt.x, pt.y, w, h, margins))
        }
    }

    @Test
    fun pinchAndRotate_produceSymmetricTwoFingerSafeStrokes() {
        val (p1, p2) = GestureSynthesizer.buildPinchStrokes(
            centerX = 540f, centerY = 1200f,
            startRadiusPx = 120f, endRadiusPx = 360f,
            screenWidth = w, screenHeight = h, margins = margins
        )
        assertEquals(2, p1.waypoints.size)
        assertEquals(2, p2.waypoints.size)
        assertTrue(p1.waypoints.last().x > p1.waypoints.first().x)
        assertTrue(p2.waypoints.last().x < p2.waypoints.first().x)

        val (r1, r2) = GestureSynthesizer.buildRotateStrokes(
            centerX = 540f, centerY = 1200f,
            radiusPx = 220f, startAngleDeg = 0f, sweepAngleDeg = 90f,
            screenWidth = w, screenHeight = h, margins = margins,
            steps = 8
        )
        assertEquals(9, r1.waypoints.size)
        assertEquals(9, r2.waypoints.size)
        for (pt in r1.waypoints + r2.waypoints) {
            assertTrue("Unsafe rotate point: $pt", EdgeGuard.isSafePoint(pt.x, pt.y, w, h, margins))
        }
    }
}
