package com.gkhackter.aiagent

import com.gkhackter.aiagent.perception.RamScreenshotPipeline
import com.gkhackter.aiagent.perception.ScreenshotRateLimiter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * PHASE 2 — STEP 12: Unit contract test verifying RAM-only screenshot pipeline
 * rate limiter (350 ms), error code 3 retry policy (360 ms), and 1,280 px downscaling.
 */
class RamScreenshotPipelineTest {

    @Test
    fun rateLimiter_enforces350msMinimumInterval() {
        var now = 1_000L
        val limiter = ScreenshotRateLimiter(minIntervalMs = 350L, clockMs = { now })

        // First call allowed immediately
        assertEquals(0L, limiter.requiredWaitMs())
        limiter.markCaptured()

        // 100 ms later -> must wait 250 ms
        now = 1_100L
        assertEquals(250L, limiter.requiredWaitMs())

        // 349 ms later -> must wait 1 ms
        now = 1_349L
        assertEquals(1L, limiter.requiredWaitMs())

        // 350 ms later -> allowed immediately
        now = 1_350L
        assertEquals(0L, limiter.requiredWaitMs())
    }

    @Test
    fun downscale_preservesAspectRatio_capsAt1280_neverUpscales() {
        // Portrait 1080x2400 -> 576x1280
        val portrait = RamScreenshotPipeline.computeDownscaledSize(1080, 2400, 1280)
        assertEquals(576, portrait.width)
        assertEquals(1280, portrait.height)

        // Landscape 2560x1440 -> 1280x720
        val landscape = RamScreenshotPipeline.computeDownscaledSize(2560, 1440, 1280)
        assertEquals(1280, landscape.width)
        assertEquals(720, landscape.height)

        // Already small 720x1080 -> unchanged (no upscale)
        val small = RamScreenshotPipeline.computeDownscaledSize(720, 1080, 1280)
        assertEquals(720, small.width)
        assertEquals(1080, small.height)
    }

    @Test
    fun retryPolicy_retriesOnceOnlyOnErrorCode3() {
        assertEquals(360L, RamScreenshotPipeline.RETRY_DELAY_CODE_3_MS)
        assertTrue(RamScreenshotPipeline.shouldRetryOnError(errorCode = 3, attemptIndex = 0))
        assertFalse(RamScreenshotPipeline.shouldRetryOnError(errorCode = 3, attemptIndex = 1))
        assertFalse(RamScreenshotPipeline.shouldRetryOnError(errorCode = 1, attemptIndex = 0))
        assertFalse(RamScreenshotPipeline.shouldRetryOnError(errorCode = 4, attemptIndex = 0))
    }
}
