package com.gkhackter.aiagent.perception

import android.accessibilityservice.AccessibilityService
import android.graphics.Bitmap
import android.os.Build
import android.view.Display
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import java.io.ByteArrayOutputStream
import java.util.concurrent.Executor
import kotlin.coroutines.resume
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Pure JVM-testable result of a RAM-only screenshot capture.
 * Never touches `/sdcard/` or external storage.
 */
sealed class RamScreenshotResult {
    data class Success(
        val jpegBytes: ByteArray,
        val width: Int,
        val height: Int,
        val capturedAtMs: Long,
        val attemptsUsed: Int
    ) : RamScreenshotResult() {
        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (other !is Success) return false
            return width == other.width &&
                height == other.height &&
                capturedAtMs == other.capturedAtMs &&
                attemptsUsed == other.attemptsUsed &&
                jpegBytes.contentEquals(other.jpegBytes)
        }

        override fun hashCode(): Int {
            var result = jpegBytes.contentHashCode()
            result = 31 * result + width
            result = 31 * result + height
            result = 31 * result + capturedAtMs.hashCode()
            result = 31 * result + attemptsUsed
            return result
        }
    }

    data class Failure(
        val errorCode: Int,
        val message: String,
        val attemptsUsed: Int
    ) : RamScreenshotResult()
}

/**
 * Deterministic token-bucket rate limiter enforcing a minimum gap between
 * consecutive `AccessibilityService.takeScreenshot()` Binder calls.
 */
class ScreenshotRateLimiter(
    val minIntervalMs: Long = DEFAULT_MIN_INTERVAL_MS,
    private val clockMs: () -> Long = { System.currentTimeMillis() }
) {
    private var lastCaptureMs: Long = -minIntervalMs

    @Synchronized
    fun requiredWaitMs(): Long {
        val elapsed = clockMs() - lastCaptureMs
        return if (elapsed >= minIntervalMs) 0L else (minIntervalMs - elapsed)
    }

    @Synchronized
    fun markCaptured() {
        lastCaptureMs = clockMs()
    }

    @Synchronized
    fun reset() {
        lastCaptureMs = -minIntervalMs
    }

    companion object {
        const val DEFAULT_MIN_INTERVAL_MS = 350L
    }
}

/**
 * PHASE 2 — STEP 12: RAM-Only `AccessibilityService.takeScreenshot()` Pipeline.
 *
 * Guarantees:
 * - 350 ms token-bucket rate limiting between captures.
 * - Single 360 ms retry on Android `ERROR_TAKE_SCREENSHOT_INTERVAL_TIME_SHORT` (code 3).
 * - Aspect-preserving downscale to max 1,280 px longest edge entirely in RAM.
 * - Zero `/sdcard/` or temporary file writes.
 * - Leak-proof `HardwareBuffer.close()` and intermediate `Bitmap.recycle()` in `finally` blocks.
 */
object RamScreenshotPipeline {

    const val MAX_EDGE_PX = 1280
    const val MIN_INTERVAL_MS = 350L
    const val ERROR_INTERVAL_TIME_SHORT = 3
    const val RETRY_DELAY_CODE_3_MS = 360L
    const val ERROR_API_UNSUPPORTED = -100
    const val ERROR_NULL_BUFFER = -101
    const val DEFAULT_JPEG_QUALITY = 82

    data class ScaledSize(val width: Int, val height: Int)

    /**
     * Pure helper returning target dimensions with longest edge <= [maxEdgePx],
     * preserving aspect ratio and never upscaling smaller frames.
     */
    fun computeDownscaledSize(
        srcWidth: Int,
        srcHeight: Int,
        maxEdgePx: Int = MAX_EDGE_PX
    ): ScaledSize {
        if (srcWidth <= 0 || srcHeight <= 0) return ScaledSize(0, 0)
        val longest = max(srcWidth, srcHeight)
        if (longest <= maxEdgePx) return ScaledSize(srcWidth, srcHeight)
        val scale = maxEdgePx.toDouble() / longest.toDouble()
        val w = (srcWidth * scale).roundToInt().coerceAtLeast(1)
        val h = (srcHeight * scale).roundToInt().coerceAtLeast(1)
        return ScaledSize(w, h)
    }

    /**
     * Pure retry decision helper: retry once after 360 ms ONLY on error code 3
     * (`ERROR_TAKE_SCREENSHOT_INTERVAL_TIME_SHORT`).
     */
    fun shouldRetryOnError(errorCode: Int, attemptIndex: Int, maxRetries: Int = 1): Boolean =
        errorCode == ERROR_INTERVAL_TIME_SHORT && attemptIndex < maxRetries

    /**
     * Captures the screen entirely in RAM with strict rate limiting, code-3 retry,
     * 1,280 px downscaling, and leak-proof `HardwareBuffer.close()`.
     */
    suspend fun capture(
        service: AccessibilityService,
        executor: Executor,
        rateLimiter: ScreenshotRateLimiter = ScreenshotRateLimiter(MIN_INTERVAL_MS),
        maxEdgePx: Int = MAX_EDGE_PX,
        jpegQuality: Int = DEFAULT_JPEG_QUALITY
    ): RamScreenshotResult {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            return RamScreenshotResult.Failure(
                errorCode = ERROR_API_UNSUPPORTED,
                message = "takeScreenshot requires Android 11 (API 30+)",
                attemptsUsed = 0
            )
        }

        val initialWait = rateLimiter.requiredWaitMs()
        if (initialWait > 0L) {
            delay(initialWait)
        }

        var attempt = 0
        while (true) {
            rateLimiter.markCaptured()
            val result = captureSingleFrameApi30(service, executor, maxEdgePx, jpegQuality, attempt + 1)
            if (result is RamScreenshotResult.Failure && shouldRetryOnError(result.errorCode, attempt)) {
                attempt++
                delay(RETRY_DELAY_CODE_3_MS)
                continue
            }
            return result
        }
    }

    private suspend fun captureSingleFrameApi30(
        service: AccessibilityService,
        executor: Executor,
        maxEdgePx: Int,
        jpegQuality: Int,
        attemptNumber: Int
    ): RamScreenshotResult = suspendCancellableCoroutine { cont ->
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            cont.resume(
                RamScreenshotResult.Failure(ERROR_API_UNSUPPORTED, "Unsupported API", attemptNumber)
            )
            return@suspendCancellableCoroutine
        }

        try {
            service.takeScreenshot(
                Display.DEFAULT_DISPLAY,
                executor,
                object : AccessibilityService.TakeScreenshotCallback {
                    override fun onSuccess(screenshot: AccessibilityService.ScreenshotResult) {
                        val buffer = screenshot.hardwareBuffer
                        var hwBitmap: Bitmap? = null
                        var swBitmap: Bitmap? = null
                        var scaledBitmap: Bitmap? = null
                        try {
                            hwBitmap = Bitmap.wrapHardwareBuffer(buffer, screenshot.colorSpace)
                            if (hwBitmap == null) {
                                if (cont.isActive) {
                                    cont.resume(
                                        RamScreenshotResult.Failure(
                                            ERROR_NULL_BUFFER,
                                            "wrapHardwareBuffer returned null",
                                            attemptNumber
                                        )
                                    )
                                }
                                return
                            }
                            swBitmap = hwBitmap.copy(Bitmap.Config.ARGB_8888, false)
                            if (swBitmap == null) {
                                if (cont.isActive) {
                                    cont.resume(
                                        RamScreenshotResult.Failure(
                                            ERROR_NULL_BUFFER,
                                            "Failed to copy hardware bitmap to RAM",
                                            attemptNumber
                                        )
                                    )
                                }
                                return
                            }

                            val target = computeDownscaledSize(swBitmap.width, swBitmap.height, maxEdgePx)
                            val outBitmap = if (target.width != swBitmap.width || target.height != swBitmap.height) {
                                scaledBitmap = Bitmap.createScaledBitmap(swBitmap, target.width, target.height, true)
                                scaledBitmap
                            } else {
                                swBitmap
                            }

                            val stream = ByteArrayOutputStream()
                            outBitmap.compress(Bitmap.CompressFormat.JPEG, jpegQuality.coerceIn(30, 95), stream)
                            val bytes = stream.toByteArray()

                            if (cont.isActive) {
                                cont.resume(
                                    RamScreenshotResult.Success(
                                        jpegBytes = bytes,
                                        width = target.width,
                                        height = target.height,
                                        capturedAtMs = System.currentTimeMillis(),
                                        attemptsUsed = attemptNumber
                                    )
                                )
                            }
                        } finally {
                            // Leak-proof cleanup in strict reverse allocation order
                            try {
                                scaledBitmap?.recycle()
                            } catch (_: Throwable) {
                            }
                            try {
                                swBitmap?.recycle()
                            } catch (_: Throwable) {
                            }
                            try {
                                hwBitmap?.recycle()
                            } catch (_: Throwable) {
                            }
                            try {
                                buffer.close()
                            } catch (_: Throwable) {
                            }
                        }
                    }

                    override fun onFailure(errorCode: Int) {
                        if (cont.isActive) {
                            cont.resume(
                                RamScreenshotResult.Failure(
                                    errorCode = errorCode,
                                    message = "takeScreenshot failed with code $errorCode",
                                    attemptsUsed = attemptNumber
                                )
                            )
                        }
                    }
                }
            )
        } catch (t: Throwable) {
            if (cont.isActive) {
                cont.resume(
                    RamScreenshotResult.Failure(
                        errorCode = -1,
                        message = t.message ?: "Unexpected screenshot error",
                        attemptsUsed = attemptNumber
                    )
                )
            }
        }
    }
}
