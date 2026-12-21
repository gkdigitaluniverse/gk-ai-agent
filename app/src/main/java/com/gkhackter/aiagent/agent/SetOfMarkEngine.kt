package com.gkhackter.aiagent.agent

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import java.io.ByteArrayOutputStream

data class IndexedUiNode(
    val index: Int,
    val label: String,
    val contentDesc: String,
    val className: String,
    val isClickable: Boolean,
    val isEditable: Boolean,
    val centerX: Int,
    val centerY: Int,
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int
)

/**
 * GK v5.0 Step 3 — Text-First Compact UI Map (~250 tokens) + Set-of-Mark (SoM) Vision Clicker:
 * - Builds an ultra-compact numbered UI map (~250 tokens / ~1000 chars) so Gear 1 executes fast.
 * - Draws crisp red/yellow `[1]`, `[2]`, `[3]` boxes on screenshots ONLY when unlabeled icons,
 *   WebView/Canvas surfaces, or a failed text-first tap requires visual grounding.
 */
object SetOfMarkEngine {

    const val MAX_COMPACT_MAP_CHARS = 1050

    /**
     * Generates a compact ~250-token text map of interactive/visible elements on screen.
     */
    fun buildCompactUiMap(
        packageName: String,
        nodes: List<IndexedUiNode>,
        maxChars: Int = MAX_COMPACT_MAP_CHARS
    ): String {
        val sb = StringBuilder()
        sb.append("APP:").append(packageName.ifBlank { "unknown" }).append('\n')
        for (n in nodes) {
            val role = when {
                n.isEditable -> "in"
                n.className.contains("Button", ignoreCase = true) -> "btn"
                n.className.contains("WebView", ignoreCase = true) -> "web"
                n.isClickable -> "tap"
                else -> "txt"
            }
            val display = n.label.ifBlank { n.contentDesc }.replace('\n', ' ').trim().take(28)
            val line = if (display.isNotEmpty()) {
                "[${n.index}] $role:\"$display\" (${n.centerX},${n.centerY})\n"
            } else {
                "[${n.index}] $role:UNLABELED (${n.centerX},${n.centerY})\n"
            }
            if (sb.length + line.length > maxChars) break
            sb.append(line)
        }
        return sb.toString().trim()
    }

    /**
     * Returns true when the screen contains unlabeled clickable icons or WebView/Canvas elements
     * that warrant escalating from Text-First to Set-of-Mark (SoM) Vision Clicker.
     */
    fun shouldEscalateToSetOfMark(
        nodes: List<IndexedUiNode>,
        lastTextTapFailed: Boolean
    ): Boolean {
        if (lastTextTapFailed) return true
        if (nodes.isEmpty()) return true
        val hasWebOrCanvas = nodes.any {
            it.className.contains("WebView", ignoreCase = true) ||
                it.className.contains("SurfaceView", ignoreCase = true) ||
                it.className.contains("Canvas", ignoreCase = true)
        }
        val clickableNodes = nodes.filter { it.isClickable }
        val unlabeledClickableCount = clickableNodes.count { it.label.isBlank() && it.contentDesc.isBlank() }
        val highUnlabeledRatio = clickableNodes.isNotEmpty() &&
            (unlabeledClickableCount.toFloat() / clickableNodes.size.toFloat()) >= 0.45f
        return hasWebOrCanvas || highUnlabeledRatio
    }

    /**
     * Draws crisp high-contrast red/yellow bounding boxes and `[1]`, `[2]`, `[3]` badges
     * directly onto a mutable copy of the screenshot Bitmap.
     */
    fun drawSetOfMarkOverlay(
        source: Bitmap,
        nodes: List<IndexedUiNode>,
        maxMarks: Int = 35
    ): Bitmap {
        val out = source.copy(Bitmap.Config.ARGB_8888, true) ?: Bitmap.createBitmap(source.width.coerceAtLeast(1), source.height.coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)

        val boxPaintRed = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#FF2D2D")
            style = Paint.Style.STROKE
            strokeWidth = 4f
        }
        val boxPaintYellow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#FFD600")
            style = Paint.Style.STROKE
            strokeWidth = 3f
        }
        val badgeBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#E6FF1E1E")
            style = Paint.Style.FILL
        }
        val badgeBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#FFD600")
            style = Paint.Style.STROKE
            strokeWidth = 2.5f
        }
        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 26f
            isFakeBoldText = true
        }

        val candidates = nodes.filter { it.right > it.left && it.bottom > it.top }.take(maxMarks)
        for (node in candidates) {
            val rect = RectF(
                node.left.toFloat().coerceIn(0f, out.width.toFloat()),
                node.top.toFloat().coerceIn(0f, out.height.toFloat()),
                node.right.toFloat().coerceIn(0f, out.width.toFloat()),
                node.bottom.toFloat().coerceIn(0f, out.height.toFloat())
            )
            // Outer red + inner yellow highlight for maximum Vision model readability
            canvas.drawRect(rect, boxPaintRed)
            canvas.drawRect(
                RectF(rect.left + 2f, rect.top + 2f, (rect.right - 2f).coerceAtLeast(rect.left), (rect.bottom - 2f).coerceAtLeast(rect.top)),
                boxPaintYellow
            )

            val tag = "[${node.index}]"
            val textBounds = Rect()
            textPaint.getTextBounds(tag, 0, tag.length, textBounds)
            val padX = 8f
            val padY = 6f
            val badgeW = textBounds.width() + padX * 2
            val badgeH = textBounds.height() + padY * 2
            val bx = rect.left.coerceIn(0f, (out.width - badgeW).coerceAtLeast(0f))
            val by = (rect.top - badgeH).coerceAtLeast(0f)
            val badgeRect = RectF(bx, by, bx + badgeW, by + badgeH)

            canvas.drawRoundRect(badgeRect, 6f, 6f, badgeBgPaint)
            canvas.drawRoundRect(badgeRect, 6f, 6f, badgeBorderPaint)
            canvas.drawText(tag, bx + padX, by + badgeH - padY, textPaint)
        }
        return out
    }

    fun compressBitmapToJpeg(bitmap: Bitmap, maxWidth: Int = 720, quality: Int = 70): ByteArray {
        val scaled = if (bitmap.width > maxWidth && bitmap.width > 0) {
            val ratio = maxWidth.toFloat() / bitmap.width.toFloat()
            val targetH = (bitmap.height * ratio).toInt().coerceAtLeast(1)
            Bitmap.createScaledBitmap(bitmap, maxWidth, targetH, true)
        } else {
            bitmap
        }
        val baos = ByteArrayOutputStream()
        scaled.compress(Bitmap.CompressFormat.JPEG, quality, baos)
        if (scaled !== bitmap) scaled.recycle()
        return baos.toByteArray()
    }
}
