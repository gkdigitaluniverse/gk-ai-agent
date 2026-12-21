package com.gkhackter.aiagent.perception

import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo

/**
 * Pure, JVM-testable snapshot of an Android UI node produced by [TreeCompressor.fromAccessibilityNode].
 * Keeps all perception logic deterministic and decoupled from live Binder IPC objects.
 */
data class RawUiNode(
    val className: String = "",
    val viewId: String = "",
    val text: String = "",
    val contentDesc: String = "",
    val left: Int = 0,
    val top: Int = 0,
    val right: Int = 0,
    val bottom: Int = 0,
    val clickable: Boolean = false,
    val editable: Boolean = false,
    val checkable: Boolean = false,
    val checked: Boolean = false,
    val scrollable: Boolean = false,
    val canScrollBackward: Boolean = false,
    val canScrollForward: Boolean = false,
    val enabled: Boolean = true,
    val visibleToUser: Boolean = true,
    val isPassword: Boolean = false,
    val children: List<RawUiNode> = emptyList()
) {
    val centerX: Int get() = (left + right) / 2
    val centerY: Int get() = (top + bottom) / 2
    val width: Int get() = (right - left).coerceAtLeast(0)
    val height: Int get() = (bottom - top).coerceAtLeast(0)
}

/**
 * Single indexed interactive/readable item emitted by [TreeCompressor].
 * Maps 1-to-1 with LLM action targets so clicks use exact `(cx, cy)` coordinates.
 */
data class IndexedUiElement(
    val index: Int,
    val role: String,
    val label: String,
    val centerX: Int,
    val centerY: Int,
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int,
    val viewIdShort: String,
    val flags: String,
    val isPassword: Boolean
)

/**
 * Compressed representation of a screen UI hierarchy strictly capped to a 250–700 token budget.
 */
data class CompressedUiTree(
    val packageName: String,
    val formattedText: String,
    val elements: List<IndexedUiElement>,
    val hasMoreAbove: Boolean,
    val hasMoreBelow: Boolean,
    val estimatedTokens: Int,
    val omittedCount: Int,
    val treeHash: String
)

/**
 * PHASE 2 — STEP 11: Deterministic UI Tree Compressor.
 *
 * Converts verbose Android Accessibility hierarchies into a compact single-line indexed
 * representation with `(cx, cy)` centers, child text folding, `more-above`/`more-below`
 * scroll markers, automatic password redaction, and a hard 250–700 token budget.
 */
object TreeCompressor {

    const val MIN_TOKEN_BUDGET = 250
    const val DEFAULT_TOKEN_BUDGET = 650
    const val MAX_TOKEN_BUDGET = 700
    private const val MAX_TRAVERSAL_DEPTH = 40
    private const val MAX_RAW_NODES = 600
    private const val MAX_LABEL_CHARS = 72
    const val REDACTED_PASSWORD = "***REDACTED_PASSWORD***"

    /**
     * Safely converts a live [AccessibilityNodeInfo] tree into a pure [RawUiNode] tree.
     * Guards against infinite recursion, oversized trees, and invisible nodes.
     */
    fun fromAccessibilityNode(
        root: AccessibilityNodeInfo?,
        maxDepth: Int = MAX_TRAVERSAL_DEPTH
    ): RawUiNode? {
        if (root == null) return null
        val counter = intArrayOf(0)
        return convertNode(root, depth = 0, maxDepth = maxDepth, counter = counter)
    }

    private fun convertNode(
        node: AccessibilityNodeInfo,
        depth: Int,
        maxDepth: Int,
        counter: IntArray
    ): RawUiNode? {
        if (depth > maxDepth || counter[0] >= MAX_RAW_NODES) return null
        counter[0]++

        val rect = Rect()
        node.getBoundsInScreen(rect)
        val actionIds = node.actionList.map { it.id }
        val canScrollBack = actionIds.contains(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_BACKWARD.id)
        val canScrollFwd = actionIds.contains(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_FORWARD.id)

        val children = mutableListOf<RawUiNode>()
        val count = node.childCount
        for (i in 0 until count) {
            if (counter[0] >= MAX_RAW_NODES) break
            val child = node.getChild(i) ?: continue
            convertNode(child, depth + 1, maxDepth, counter)?.let { children.add(it) }
        }

        val isPassword = node.isPassword
        val rawText = if (isPassword) "" else node.text?.toString().orEmpty()
        val rawDesc = if (isPassword) "" else node.contentDescription?.toString().orEmpty()

        return RawUiNode(
            className = node.className?.toString().orEmpty(),
            viewId = node.viewIdResourceName?.toString().orEmpty(),
            text = rawText,
            contentDesc = rawDesc,
            left = rect.left,
            top = rect.top,
            right = rect.right,
            bottom = rect.bottom,
            clickable = node.isClickable,
            editable = node.isEditable,
            checkable = node.isCheckable,
            checked = node.isChecked,
            scrollable = node.isScrollable,
            canScrollBackward = canScrollBack,
            canScrollForward = canScrollFwd,
            enabled = node.isEnabled,
            visibleToUser = node.isVisibleToUser,
            isPassword = isPassword,
            children = children
        )
    }

    /**
     * Compresses a [RawUiNode] tree into a compact single-line indexed representation.
     */
    fun compress(
        root: RawUiNode?,
        packageName: String = "",
        maxTokenBudget: Int = DEFAULT_TOKEN_BUDGET
    ): CompressedUiTree {
        val budget = maxTokenBudget.coerceIn(MIN_TOKEN_BUDGET, MAX_TOKEN_BUDGET)
        if (root == null) {
            val emptyText = "pkg=${packageName.ifBlank { "unknown" }} [empty]"
            return CompressedUiTree(
                packageName = packageName,
                formattedText = emptyText,
                elements = emptyList(),
                hasMoreAbove = false,
                hasMoreBelow = false,
                estimatedTokens = estimateTokens(emptyText),
                omittedCount = 0,
                treeHash = fnv1a64Hex(emptyText)
            )
        }

        val candidates = mutableListOf<IndexedUiElement>()
        var hasMoreAbove = false
        var hasMoreBelow = false
        var nextIndex = 1

        fun walk(node: RawUiNode) {
            if (!node.visibleToUser) return
            if (node.scrollable) {
                if (node.canScrollBackward) hasMoreAbove = true
                if (node.canScrollForward) hasMoreBelow = true
            }

            val interactive = node.clickable || node.editable || node.checkable || node.isPassword
            val directLabel = when {
                node.isPassword -> REDACTED_PASSWORD
                node.text.isNotBlank() -> cleanLabel(node.text)
                node.contentDesc.isNotBlank() -> cleanLabel(node.contentDesc)
                else -> ""
            }

            if (interactive && node.width > 0 && node.height > 0) {
                // Child text folding: pull labels from non-interactive descendants into this container line
                val folded = if (directLabel.isNotBlank()) directLabel else foldChildLabels(node)
                val shortId = shortViewId(node.viewId)
                val flags = buildFlags(node)
                candidates.add(
                    IndexedUiElement(
                        index = nextIndex++,
                        role = shortRole(node.className),
                        label = folded,
                        centerX = node.centerX,
                        centerY = node.centerY,
                        left = node.left,
                        top = node.top,
                        right = node.right,
                        bottom = node.bottom,
                        viewIdShort = shortId,
                        flags = flags,
                        isPassword = node.isPassword
                    )
                )
                // Only recurse into children if they contain nested interactive controls
                node.children.forEach { child ->
                    if (subtreeHasInteractiveOrScroll(child)) {
                        walk(child)
                    }
                }
                return
            }

            // Emit standalone readable text nodes that carry meaningful content
            if (directLabel.isNotBlank() && node.width > 0 && node.height > 0 && node.children.isEmpty()) {
                candidates.add(
                    IndexedUiElement(
                        index = nextIndex++,
                        role = shortRole(node.className),
                        label = directLabel,
                        centerX = node.centerX,
                        centerY = node.centerY,
                        left = node.left,
                        top = node.top,
                        right = node.right,
                        bottom = node.bottom,
                        viewIdShort = shortViewId(node.viewId),
                        flags = buildFlags(node),
                        isPassword = false
                    )
                )
                return
            }

            node.children.forEach { walk(it) }
        }

        walk(root)

        val headerParts = mutableListOf("pkg=${packageName.ifBlank { "unknown" }}")
        if (hasMoreAbove) headerParts.add("more-above")
        if (hasMoreBelow) headerParts.add("more-below")
        val header = headerParts.joinToString(" | ")

        val sb = StringBuilder(header)
        val emitted = mutableListOf<IndexedUiElement>()
        var omitted = 0

        for (el in candidates) {
            val line = "\n" + formatElementLine(el)
            // Reserve ~14 tokens for truncation footer if needed
            val projectedTokens = estimateTokens(sb.toString() + line) + 14
            if (projectedTokens > budget) {
                omitted = candidates.size - emitted.size
                break
            }
            sb.append(line)
            emitted.add(el)
        }

        if (omitted > 0) {
            sb.append("\n... [truncated: ").append(omitted).append(" nodes omitted]")
        }

        val finalText = sb.toString()
        return CompressedUiTree(
            packageName = packageName,
            formattedText = finalText,
            elements = emitted,
            hasMoreAbove = hasMoreAbove,
            hasMoreBelow = hasMoreBelow,
            estimatedTokens = estimateTokens(finalText),
            omittedCount = omitted,
            treeHash = fnv1a64Hex(finalText)
        )
    }

    private fun subtreeHasInteractiveOrScroll(node: RawUiNode): Boolean {
        if (!node.visibleToUser) return false
        if (node.clickable || node.editable || node.checkable || node.scrollable || node.isPassword) return true
        return node.children.any { subtreeHasInteractiveOrScroll(it) }
    }

    private fun foldChildLabels(node: RawUiNode): String {
        val parts = mutableListOf<String>()
        fun collect(cur: RawUiNode) {
            if (!cur.visibleToUser || parts.size >= 4) return
            if (cur.isPassword) {
                parts.add(REDACTED_PASSWORD)
                return
            }
            val t = cur.text.ifBlank { cur.contentDesc }
            if (t.isNotBlank()) {
                val cleaned = cleanLabel(t)
                if (cleaned.isNotBlank() && cleaned !in parts) {
                    parts.add(cleaned)
                }
            }
            cur.children.forEach { child ->
                if (!child.clickable && !child.editable && !child.checkable) {
                    collect(child)
                }
            }
        }
        node.children.forEach { child -> collect(child) }
        return parts.joinToString(" • ").take(MAX_LABEL_CHARS)
    }

    private fun formatElementLine(el: IndexedUiElement): String {
        val sb = StringBuilder()
        sb.append('[').append(el.index).append("] ").append(el.role)
        if (el.label.isNotBlank()) {
            sb.append(" \"").append(el.label).append('"')
        }
        sb.append(" (").append(el.centerX).append(',').append(el.centerY).append(')')
        if (el.viewIdShort.isNotBlank()) {
            sb.append(" #").append(el.viewIdShort)
        }
        if (el.flags.isNotBlank()) {
            sb.append(" {").append(el.flags).append('}')
        }
        return sb.toString()
    }

    private fun buildFlags(node: RawUiNode): String {
        val f = mutableListOf<String>()
        if (node.clickable) f.add("clk")
        if (node.editable) f.add("edt")
        if (node.checkable) f.add(if (node.checked) "chk:1" else "chk:0")
        if (node.scrollable) f.add("scr")
        if (!node.enabled) f.add("dis")
        if (node.isPassword) f.add("pwd")
        return f.joinToString(",")
    }

    private fun shortRole(className: String): String {
        val simple = className.substringAfterLast('.').ifBlank { "Node" }
        return when (simple) {
            "AppCompatTextView", "MaterialTextView" -> "Text"
            "TextView" -> "Text"
            "AppCompatButton", "MaterialButton" -> "Btn"
            "Button" -> "Btn"
            "AppCompatImageButton", "ImageButton" -> "ImgBtn"
            "AppCompatImageView", "ImageView" -> "Img"
            "AppCompatEditText", "EditText" -> "Input"
            "CheckBox", "AppCompatCheckBox" -> "Chk"
            "Switch", "SwitchCompat", "MaterialSwitch" -> "Switch"
            "LinearLayout", "FrameLayout", "RelativeLayout", "ConstraintLayout", "ViewGroup" -> "Group"
            else -> simple.take(12)
        }
    }

    private fun shortViewId(viewId: String): String {
        if (viewId.isBlank()) return ""
        return viewId.substringAfter(":id/", viewId.substringAfterLast('/')).take(24)
    }

    private fun cleanLabel(raw: String): String =
        raw.replace(Regex("\\s+"), " ").trim().take(MAX_LABEL_CHARS)

    /** Deterministic conservative token estimate (~4 chars per token). */
    fun estimateTokens(text: String): Int = if (text.isEmpty()) 0 else (text.length + 3) / 4

    /** Fast deterministic 64-bit FNV-1a hex hash for IdleWaiter & ScreenWatch change detection. */
    fun fnv1a64Hex(text: String): String {
        var hash = -0x340d631b7bdddcdbL
        for (ch in text) {
            hash = hash xor ch.code.toLong()
            hash *= 0x100000001b3L
        }
        return java.lang.Long.toUnsignedString(hash, 16).padStart(16, '0')
    }
}
