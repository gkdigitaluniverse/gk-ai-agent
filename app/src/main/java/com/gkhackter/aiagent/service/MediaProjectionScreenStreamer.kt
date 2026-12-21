package com.gkhackter.aiagent.service

import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.os.Handler
import android.os.HandlerThread
import android.util.DisplayMetrics
import java.io.ByteArrayOutputStream
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * GK v5.0 Step 4 — True MediaProjection 1 FPS Live Screen Streamer:
 * - Captures real screen frames via VirtualDisplay + ImageReader.
 * - Strictly throttles emission to 1 FPS (min 1000ms between frames) to protect bandwidth and TPM.
 * - Downscales to max 720px width JPEG (quality 65) and pipes frames directly to Gemini Live API.
 */
class MediaProjectionScreenStreamer(
    private val minFrameIntervalMs: Long = ONE_FPS_INTERVAL_MS,
    private val maxWidthPx: Int = 720,
    private val jpegQuality: Int = 65
) {
    private var mediaProjection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null
    private var handlerThread: HandlerThread? = null
    private var bgHandler: Handler? = null

    private val running = AtomicBoolean(false)
    private val lastFrameSentMs = AtomicLong(0L)

    fun isStreaming(): Boolean = running.get()

    fun start(
        projection: MediaProjection,
        metrics: DisplayMetrics,
        onJpegFrame: (ByteArray) -> Unit,
        onStopped: () -> Unit = {}
    ) {
        if (!running.compareAndSet(false, true)) return

        val width = metrics.widthPixels.coerceAtLeast(360)
        val height = metrics.heightPixels.coerceAtLeast(640)
        val scale = if (width > maxWidthPx) maxWidthPx.toFloat() / width.toFloat() else 1f
        val capW = (width * scale).toInt().coerceAtLeast(360)
        val capH = (height * scale).toInt().coerceAtLeast(640)
        val density = metrics.densityDpi.coerceAtLeast(160)

        handlerThread = HandlerThread("gk_v5_screen_1fps").apply { start() }
        bgHandler = Handler(handlerThread!!.looper)

        mediaProjection = projection.apply {
            registerCallback(object : MediaProjection.Callback() {
                override fun onStop() {
                    stop()
                    onStopped()
                }
            }, bgHandler)
        }

        imageReader = ImageReader.newInstance(capW, capH, PixelFormat.RGBA_8888, 2).apply {
            setOnImageAvailableListener({ reader ->
                val image = try {
                    reader.acquireLatestImage()
                } catch (_: Throwable) {
                    null
                } ?: return@setOnImageAvailableListener

                try {
                    val now = System.currentTimeMillis()
                    if (!shouldEmitFrame(lastFrameSentMs.get(), now, minFrameIntervalMs)) {
                        return@setOnImageAvailableListener
                    }
                    lastFrameSentMs.set(now)

                    val plane = image.planes.firstOrNull() ?: return@setOnImageAvailableListener
                    val buffer = plane.buffer
                    val pixelStride = plane.pixelStride
                    val rowStride = plane.rowStride
                    val rowPadding = rowStride - pixelStride * capW
                    val paddedWidth = capW + rowPadding / pixelStride

                    val rawBmp = Bitmap.createBitmap(paddedWidth, capH, Bitmap.Config.ARGB_8888)
                    rawBmp.copyPixelsFromBuffer(buffer)
                    val cropped = if (paddedWidth != capW) {
                        Bitmap.createBitmap(rawBmp, 0, 0, capW, capH).also { rawBmp.recycle() }
                    } else {
                        rawBmp
                    }

                    val baos = ByteArrayOutputStream()
                    cropped.compress(Bitmap.CompressFormat.JPEG, jpegQuality, baos)
                    cropped.recycle()
                    val bytes = baos.toByteArray()
                    if (bytes.isNotEmpty() && running.get()) {
                        onJpegFrame(bytes)
                    }
                } catch (_: Throwable) {
                } finally {
                    try {
                        image.close()
                    } catch (_: Throwable) {
                    }
                }
            }, bgHandler)
        }

        virtualDisplay = mediaProjection?.createVirtualDisplay(
            "GK_v5_Live_1FPS",
            capW,
            capH,
            density,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            imageReader!!.surface,
            null,
            bgHandler
        )
    }

    fun stop() {
        if (!running.compareAndSet(true, false)) return
        try { virtualDisplay?.release() } catch (_: Throwable) {}
        try { imageReader?.close() } catch (_: Throwable) {}
        try { mediaProjection?.stop() } catch (_: Throwable) {}
        try { handlerThread?.quitSafely() } catch (_: Throwable) {}
        virtualDisplay = null
        imageReader = null
        mediaProjection = null
        handlerThread = null
        bgHandler = null
    }

    companion object {
        const val ONE_FPS_INTERVAL_MS = 1_000L

        fun shouldEmitFrame(lastSentMs: Long, nowMs: Long, minIntervalMs: Long = ONE_FPS_INTERVAL_MS): Boolean {
            return lastSentMs == 0L || (nowMs - lastSentMs) >= minIntervalMs
        }
    }
}
