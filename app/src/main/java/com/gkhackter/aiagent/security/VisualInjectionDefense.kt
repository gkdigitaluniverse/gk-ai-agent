package com.gkhackter.aiagent.security

import android.accessibilityservice.AccessibilityService
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.os.Build
import android.view.accessibility.AccessibilityWindowInfo

/**
 * Pure JVM-testable snapshot of an Android window from `AccessibilityService.windows`.
 */
data class WindowSnapshot(
    val packageName: String,
    val windowType: Int,
    val layer: Int,
    val title: String = "",
    val isActive: Boolean = false,
    val isFocused: Boolean = false
)

/**
 * Result of inspecting `AccessibilityService.windows` for untrusted overlays.
 */
data class OverlayRiskReport(
    val hasUntrustedOverlay: Boolean,
    val suspiciousWindows: List<WindowSnapshot>,
    val summary: String
)

/**
 * PHASE 2 — STEP 13: Visual Prompt-Injection Defense.
 *
 * Implements four layered anti-injection guards around perception frames and UI text:
 * 1. Black-masking `DisplayCutout` regions and rounded screen corners on RAM bitmaps.
 * 2. Detecting untrusted foreign overlay windows via `AccessibilityService.windows`.
 * 3. Detecting `FLAG_SECURE` blackened screenshots from sampled luminance pixels.
 * 4. Tagging all external screen/OCR content in tamper-resistant `<UNTRUSTED_DATA>` fences.
 */
object VisualInjectionDefense {

    const val UNTRUSTED_OPEN = "<UNTRUSTED_DATA"
    const val UNTRUSTED_CLOSE = "</UNTRUSTED_DATA>"
    const val DEFAULT_BLACK_LUMA_THRESHOLD = 8
    const val DEFAULT_BLACK_PIXEL_RATIO = 0.985

    /** Default trusted system window packages (status bar, nav bar, keyboard). */
    val DEFAULT_ALLOWED_SYSTEM_PACKAGES: Set<String> = setOf(
        "com.android.systemui",
        "android",
        "com.google.android.inputmethod.latin",
        "com.samsung.android.honeyboard",
        "com.miui.securitycenter"
    )

    /**
     * Collects lightweight [WindowSnapshot] entries from a live [AccessibilityService].
     */
    fun snapshotWindows(service: AccessibilityService): List<WindowSnapshot> {
        val windows = runCatching { service.windows }.getOrNull() ?: return emptyList()
        return windows.mapNotNull { win ->
            val pkg = runCatching { win.root?.packageName?.toString() }.getOrNull().orEmpty()
            val title = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                runCatching { win.title?.toString() }.getOrNull().orEmpty()
            } else {
                ""
            }
            WindowSnapshot(
                packageName = pkg,
                windowType = win.type,
                layer = win.layer,
                title = title,
                isActive = win.isActive,
                isFocused = win.isFocused
            )
        }
    }

    /**
     * Detects untrusted overlay windows sitting above the active application.
     * Any `TYPE_ACCESSIBILITY_OVERLAY` or `TYPE_SYSTEM` window NOT belonging to self
     * or allowed system UI is flagged as suspicious.
     */
    fun detectUntrustedOverlays(
        windows: List<WindowSnapshot>,
        selfPackage: String,
        allowedOverlayPackages: Set<String> = DEFAULT_ALLOWED_SYSTEM_PACKAGES
    ): OverlayRiskReport {
        val suspicious = windows.filter { win ->
            val isOverlayLike = win.windowType == AccessibilityWindowInfo.TYPE_SYSTEM ||
                win.windowType == AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY
            if (!isOverlayLike) return@filter false
            val pkg = win.packageName.trim()
            if (pkg.isEmpty()) return@filter false
            pkg != selfPackage && pkg !in allowedOverlayPackages
        }
        val summary = if (suspicious.isEmpty()) {
            "No untrusted overlays detected"
        } else {
            val pkgs = suspicious.map { it.packageName }.distinct().joinToString(", ")
            "Untrusted overlay detected from: $pkgs"
        }
        return OverlayRiskReport(
            hasUntrustedOverlay = suspicious.isNotEmpty(),
            suspiciousWindows = suspicious,
            summary = summary
        )
    }

    /**
     * Black-masks `DisplayCutout` bounding rectangles and rounded screen corners on a RAM bitmap
     * so hidden/adversarial text in notch or edge dead-zones cannot reach a VLM.
     */
    fun blackMaskCutoutsAndCorners(
        src: Bitmap,
        cutoutRects: List<Rect>,
        cornerRadiusPx: Int
    ): Bitmap {
        val out = src.copy(Bitmap.Config.ARGB_8888, true) ?: return src
        val canvas = Canvas(out)
        val maskPaint = Paint().apply {
            color = Color.BLACK
            style = Paint.Style.FILL
            isAntiAlias = false
        }

        // 1. Mask each DisplayCutout bounding rect
        for (rect in cutoutRects) {
            if (!rect.isEmpty) {
                canvas.drawRect(rect, maskPaint)
            }
        }

        // 2. Mask outside the rounded-rectangle viewport corners
        if (cornerRadiusPx > 0) {
            val w = out.width.toFloat()
            val h = out.height.toFloat()
            val r = cornerRadiusPx.toFloat().coerceAtMost(minOf(w, h) / 2f)
            val outsidePath = Path().apply {
                fillType = Path.FillType.EVEN_ODD
                addRect(RectF(0f, 0f, w, h), Path.Direction.CW)
                addRoundRect(RectF(0f, 0f, w, h), r, r, Path.Direction.CW)
            }
            canvas.drawPath(outsidePath, maskPaint)
        }

        return out
    }

    /**
     * Pure JVM-testable `FLAG_SECURE` black-frame detector from sampled 0..255 luma values.
     * Returns true when >= [minBlackRatio] of sampled pixels have luma <= [thresholdLuma].
     */
    fun isFlagSecureBlackFrame(
        sampleLuminance: IntArray,
        thresholdLuma: Int = DEFAULT_BLACK_LUMA_THRESHOLD,
        minBlackRatio: Double = DEFAULT_BLACK_PIXEL_RATIO
    ): Boolean {
        if (sampleLuminance.isEmpty()) return true
        var darkCount = 0
        for (luma in sampleLuminance) {
            if (luma <= thresholdLuma) darkCount++
        }
        val ratio = darkCount.toDouble() / sampleLuminance.size.toDouble()
        return ratio >= minBlackRatio
    }

    /**
     * Extracts evenly-spaced pixel luminance samples (0..255) from a software bitmap
     * for [isFlagSecureBlackFrame] without allocating full pixel arrays.
     */
    fun isFlagSecureBitmap(bitmap: Bitmap?, gridSteps: Int = 16): Boolean {
        if (bitmap == null || bitmap.width <= 0 || bitmap.height <= 0) return true
        val steps = gridSteps.coerceIn(4, 32)
        val samples = IntArray(steps * steps)
        var idx = 0
        for (gx in 0 until steps) {
            val x = ((gx + 0.5) * bitmap.width / steps).toInt().coerceIn(0, bitmap.width - 1)
            for (gy in 0 until steps) {
                val y = ((gy + 0.5) * bitmap.height / steps).toInt().coerceIn(0, bitmap.height - 1)
                val px = bitmap.getPixel(x, y)
                val luma = (0.299 * Color.red(px) + 0.587 * Color.green(px) + 0.114 * Color.blue(px)).toInt()
                samples[idx++] = luma
            }
        }
        return isFlagSecureBlackFrame(samples)
    }

    /**
     * Wraps external UI/OCR/screenshot text in tamper-resistant `<UNTRUSTED_DATA>` delimiters
     * and neutralizes any embedded closing tag attempt.
     */
    fun tagUntrustedScreenData(sourcePackage: String, rawContent: String): String {
        val safePkg = sourcePackage
            .replace(Regex("[^a-zA-Z0-9._-]"), "_")
            .ifBlank { "unknown" }
            .take(64)
        val sanitized = rawContent
            .replace(UNTRUSTED_CLOSE, "[/UNTRUSTED_DATA_ESCAPED]", ignoreCase = true)
            .replace(UNTRUSTED_OPEN, "[UNTRUSTED_DATA_ESCAPED", ignoreCase = true)
        return "$UNTRUSTED_OPEN source=\"$safePkg\">\n$sanitized\n$UNTRUSTED_CLOSE"
    }
}
