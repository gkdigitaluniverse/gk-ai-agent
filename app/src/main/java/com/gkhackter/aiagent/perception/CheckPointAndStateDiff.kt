package com.gkhackter.aiagent.perception

import kotlin.math.hypot
import kotlin.math.roundToInt

data class ControlSnapshot(
    val key: String,
    val label: String,
    val centerX: Int,
    val centerY: Int,
    val className: String,
    val isClickable: Boolean = true,
    val isPassword: Boolean = false
)

data class ScreenStateSnapshot(
    val packageName: String,
    val treeHash: Long,
    val controls: List<ControlSnapshot>,
    val visibleTexts: List<String> = emptyList()
)

enum class CheckPointStatus {
    PROCEED,
    RETARGETED,
    STOPPED
}

data class CheckPointDecision(
    val status: CheckPointStatus,
    val targetX: Int? = null,
    val targetY: Int? = null,
    val reason: String = "",
    val shiftDistancePx: Int = 0
)

/**
 * PHASE 3 — STEP 25: Live pre-touch `checkPoint` verifier.
 *
 * Re-reads the live UI snapshot immediately before injecting any tap:
 * - Aborts with `STOPPED` if the foreground package changed.
 * - Aborts with `STOPPED` if the target control vanished or became a password field.
 * - Returns `RETARGETED` with updated coordinates if the control shifted on screen.
 * - Returns `PROCEED` when the control matches in place.
 */
object CheckPointVerifier {

    fun verifyBeforeTouch(
        expectedPackage: String,
        planned: ControlSnapshot,
        live: ScreenStateSnapshot
    ): CheckPointDecision {
        if (live.packageName != expectedPackage) {
            return CheckPointDecision(
                status = CheckPointStatus.STOPPED,
                reason = "Package changed from '$expectedPackage' to '${live.packageName}'."
            )
        }

        val liveMatch = live.controls.firstOrNull { it.key.isNotBlank() && it.key == planned.key }
            ?: live.controls.firstOrNull {
                it.label.equals(planned.label, ignoreCase = true) &&
                    it.className == planned.className &&
                    it.isClickable
            }
            ?: return CheckPointDecision(
                status = CheckPointStatus.STOPPED,
                reason = "Target control '${planned.label.ifBlank { planned.key }}' vanished."
            )

        if (liveMatch.isPassword) {
            return CheckPointDecision(
                status = CheckPointStatus.STOPPED,
                reason = "Refusing touch: target control became a password field."
            )
        }

        val dx = (liveMatch.centerX - planned.centerX).toDouble()
        val dy = (liveMatch.centerY - planned.centerY).toDouble()
        val dist = hypot(dx, dy).roundToInt()

        return if (dist > 0) {
            CheckPointDecision(
                status = CheckPointStatus.RETARGETED,
                targetX = liveMatch.centerX,
                targetY = liveMatch.centerY,
                reason = "Control shifted by ${dist}px; retargeted to (${liveMatch.centerX},${liveMatch.centerY}).",
                shiftDistancePx = dist
            )
        } else {
            CheckPointDecision(
                status = CheckPointStatus.PROCEED,
                targetX = liveMatch.centerX,
                targetY = liveMatch.centerY,
                reason = "Control verified in place.",
                shiftDistancePx = 0
            )
        }
    }
}

data class StateDiffReport(
    val packageChanged: Boolean,
    val treeHashChanged: Boolean,
    val addedTexts: List<String>,
    val removedTexts: List<String>,
    val addedControls: List<String>,
    val removedControls: List<String>,
    val summaryLine: String
)

/**
 * PHASE 3 — STEP 25: Compact Before/After State Diff generator for LLM verification steps.
 */
object StateDiffGenerator {

    private const val MAX_DIFF_ITEMS = 8

    fun diff(before: ScreenStateSnapshot, after: ScreenStateSnapshot): StateDiffReport {
        val pkgChanged = before.packageName != after.packageName
        val hashChanged = before.treeHash != after.treeHash

        val beforeTexts = before.visibleTexts.map { it.trim() }.filter { it.isNotEmpty() }.toSet()
        val afterTexts = after.visibleTexts.map { it.trim() }.filter { it.isNotEmpty() }.toSet()
        val addedTexts = (afterTexts - beforeTexts).take(MAX_DIFF_ITEMS)
        val removedTexts = (beforeTexts - afterTexts).take(MAX_DIFF_ITEMS)

        val beforeControls = before.controls.map { controlDescriptor(it) }.toSet()
        val afterControls = after.controls.map { controlDescriptor(it) }.toSet()
        val addedControls = (afterControls - beforeControls).take(MAX_DIFF_ITEMS)
        val removedControls = (beforeControls - afterControls).take(MAX_DIFF_ITEMS)

        val summary = when {
            pkgChanged -> "App switched: ${before.packageName} -> ${after.packageName}."
            !hashChanged && addedTexts.isEmpty() && removedTexts.isEmpty() &&
                addedControls.isEmpty() && removedControls.isEmpty() -> "No visual state change detected."
            else -> buildString {
                append("State changed:")
                if (addedTexts.isNotEmpty()) append(" +${addedTexts.size} text")
                if (removedTexts.isNotEmpty()) append(" -${removedTexts.size} text")
                if (addedControls.isNotEmpty()) append(" +${addedControls.size} control")
                if (removedControls.isNotEmpty()) append(" -${removedControls.size} control")
                append('.')
            }
        }

        return StateDiffReport(
            packageChanged = pkgChanged,
            treeHashChanged = hashChanged,
            addedTexts = addedTexts,
            removedTexts = removedTexts,
            addedControls = addedControls,
            removedControls = removedControls,
            summaryLine = summary
        )
    }

    private fun controlDescriptor(c: ControlSnapshot): String {
        val name = c.label.ifBlank { c.key }.ifBlank { c.className }
        return "$name@${c.className.substringAfterLast('.')}"
    }
}
