package com.gkhackter.aiagent.modules.scripts

import kotlin.math.max
import kotlin.math.min
import org.json.JSONArray
import org.json.JSONObject

/**
 * Module B — JSON Action DSL Engine (Step 35).
 *
 * Provides deterministic, 0-API replay of structured UI action scripts with:
 * - Weighted multi-attribute selector resolution:
 *   `resourceId (0.45) > contentDesc (0.25) > exactText (0.20) > role+bounds (0.10)`.
 * - Clamped 100–200 ms pacing between actions for reliable zero-API replay.
 * - Safe `{{variable}}` template substitution.
 * - Clean `HEALING_REQUIRED` signaling when a required selector misses (feeds Step 39 VLM heal).
 */
object DslConstants {
    const val MIN_PACING_MS = 100L
    const val MAX_PACING_MS = 200L
    const val DEFAULT_PACING_MS = 150L
    const val WEIGHT_RESOURCE_ID = 0.45
    const val WEIGHT_CONTENT_DESC = 0.25
    const val WEIGHT_EXACT_TEXT = 0.20
    const val WEIGHT_ROLE = 0.04
    const val WEIGHT_BOUNDS = 0.06
    const val DEFAULT_MIN_CONFIDENCE = 0.08
    const val MAX_SCRIPT_STEPS = 64

    fun clampPacingMs(ms: Long): Long = ms.coerceIn(MIN_PACING_MS, MAX_PACING_MS)
}

data class DslBounds(
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int
) {
    val width: Int get() = (right - left).coerceAtLeast(0)
    val height: Int get() = (bottom - top).coerceAtLeast(0)
    val area: Long get() = width.toLong() * height.toLong()
    val centerX: Int get() = left + width / 2
    val centerY: Int get() = top + height / 2

    fun iou(other: DslBounds): Double {
        val ix1 = max(left, other.left)
        val iy1 = max(top, other.top)
        val ix2 = min(right, other.right)
        val iy2 = min(bottom, other.bottom)
        if (ix2 <= ix1 || iy2 <= iy1) return 0.0
        val inter = (ix2 - ix1).toLong() * (iy2 - iy1).toLong()
        val union = area + other.area - inter
        return if (union <= 0L) 0.0 else inter.toDouble() / union.toDouble()
    }
}

data class DslUiNode(
    val nodeId: String,
    val packageName: String = "",
    val resourceId: String? = null,
    val contentDesc: String? = null,
    val text: String? = null,
    val role: String? = null,
    val bounds: DslBounds? = null,
    val isClickable: Boolean = false,
    val isEditable: Boolean = false,
    val isEnabled: Boolean = true
)

data class DslSelector(
    val resourceId: String? = null,
    val contentDesc: String? = null,
    val exactText: String? = null,
    val role: String? = null,
    val bounds: DslBounds? = null,
    val minConfidence: Double = DslConstants.DEFAULT_MIN_CONFIDENCE
) {
    fun isEmpty(): Boolean =
        resourceId.isNullOrBlank() &&
            contentDesc.isNullOrBlank() &&
            exactText.isNullOrBlank() &&
            role.isNullOrBlank() &&
            bounds == null
}

enum class DslActionType {
    CLICK,
    LONG_CLICK,
    SET_TEXT,
    SWIPE,
    WAIT,
    KEY_BACK,
    ASSERT_TEXT
}

data class DslStep(
    val id: String,
    val action: DslActionType,
    val selector: DslSelector? = null,
    val value: String? = null,
    val waitAfterMs: Long = DslConstants.DEFAULT_PACING_MS,
    val maxRetries: Int = 1,
    val optional: Boolean = false
)

data class DslScript(
    val scriptId: String,
    val name: String,
    val version: Int = 1,
    val targetPackage: String = "",
    val defaultPacingMs: Long = DslConstants.DEFAULT_PACING_MS,
    val steps: List<DslStep>
)

data class SelectorMatch(
    val node: DslUiNode,
    val score: Double,
    val highestAttributeRank: Int,
    val matchedAttributes: List<String>
)

enum class DslRunStatus {
    SUCCEEDED,
    HEALING_REQUIRED,
    FAILED,
    INVALID_SCRIPT
}

data class DslStepLog(
    val stepId: String,
    val action: DslActionType,
    val ok: Boolean,
    val matchedNodeId: String? = null,
    val matchScore: Double = 0.0,
    val pacingMsApplied: Long = 0L,
    val note: String = ""
)

data class DslRunReport(
    val scriptId: String,
    val status: DslRunStatus,
    val stepsExecuted: Int,
    val stepLogs: List<DslStepLog>,
    val totalDurationMs: Long,
    val failedStepId: String? = null,
    val failedSelector: DslSelector? = null,
    val apiCallsUsed: Int = 0
)

/**
 * Resolves `{{variable}}` placeholders safely inside script text/selector fields.
 */
object DslTemplateResolver {
    private val pattern = Regex("\\{\\{\\s*([a-zA-Z0-9_.-]+)\\s*\\}\\}")

    fun resolve(template: String?, variables: Map<String, String>): String? {
        if (template == null) return null
        return pattern.replace(template) { match ->
            val key = match.groupValues[1]
            variables[key] ?: match.value
        }
    }

    fun resolveSelector(selector: DslSelector?, variables: Map<String, String>): DslSelector? {
        if (selector == null) return null
        return selector.copy(
            resourceId = resolve(selector.resourceId, variables),
            contentDesc = resolve(selector.contentDesc, variables),
            exactText = resolve(selector.exactText, variables),
            role = resolve(selector.role, variables)
        )
    }
}

/**
 * Weighted multi-attribute selector matcher:
 * `resourceId > contentDesc > exactText > role+bounds`.
 */
class WeightedSelectorResolver {

    fun resolve(selector: DslSelector, nodes: List<DslUiNode>): SelectorMatch? {
        if (selector.isEmpty() || nodes.isEmpty()) return null
        var best: SelectorMatch? = null

        for (node in nodes) {
            val candidate = scoreNode(selector, node) ?: continue
            if (candidate.score < selector.minConfidence) continue
            if (best == null || compareMatches(candidate, best) > 0) {
                best = candidate
            }
        }
        return best
    }

    fun scoreNode(selector: DslSelector, node: DslUiNode): SelectorMatch? {
        var score = 0.0
        var highestRank = 0
        val matched = mutableListOf<String>()

        if (!selector.resourceId.isNullOrBlank() &&
            !node.resourceId.isNullOrBlank() &&
            node.resourceId.equals(selector.resourceId, ignoreCase = false)
        ) {
            score += DslConstants.WEIGHT_RESOURCE_ID
            highestRank = max(highestRank, RANK_RESOURCE_ID)
            matched.add("resourceId")
        }

        if (!selector.contentDesc.isNullOrBlank() &&
            !node.contentDesc.isNullOrBlank() &&
            node.contentDesc.trim().equals(selector.contentDesc.trim(), ignoreCase = false)
        ) {
            score += DslConstants.WEIGHT_CONTENT_DESC
            highestRank = max(highestRank, RANK_CONTENT_DESC)
            matched.add("contentDesc")
        }

        if (!selector.exactText.isNullOrBlank() &&
            !node.text.isNullOrBlank() &&
            node.text.trim().equals(selector.exactText.trim(), ignoreCase = false)
        ) {
            score += DslConstants.WEIGHT_EXACT_TEXT
            highestRank = max(highestRank, RANK_EXACT_TEXT)
            matched.add("exactText")
        }

        if (!selector.role.isNullOrBlank() &&
            !node.role.isNullOrBlank() &&
            node.role.trim().equals(selector.role.trim(), ignoreCase = true)
        ) {
            score += DslConstants.WEIGHT_ROLE
            highestRank = max(highestRank, RANK_ROLE_BOUNDS)
            matched.add("role")
        }

        if (selector.bounds != null && node.bounds != null) {
            val iou = selector.bounds.iou(node.bounds)
            if (iou >= 0.5) {
                score += DslConstants.WEIGHT_BOUNDS * iou
                highestRank = max(highestRank, RANK_ROLE_BOUNDS)
                matched.add("bounds")
            }
        }

        if (matched.isEmpty()) return null
        return SelectorMatch(
            node = node,
            score = score,
            highestAttributeRank = highestRank,
            matchedAttributes = matched
        )
    }

    private fun compareMatches(a: SelectorMatch, b: SelectorMatch): Int {
        val scoreCmp = a.score.compareTo(b.score)
        if (scoreCmp != 0) return scoreCmp
        val rankCmp = a.highestAttributeRank.compareTo(b.highestAttributeRank)
        if (rankCmp != 0) return rankCmp
        val enabledCmp = a.node.isEnabled.compareTo(b.node.isEnabled)
        if (enabledCmp != 0) return enabledCmp
        return a.node.isClickable.compareTo(b.node.isClickable)
    }

    companion object {
        const val RANK_RESOURCE_ID = 4
        const val RANK_CONTENT_DESC = 3
        const val RANK_EXACT_TEXT = 2
        const val RANK_ROLE_BOUNDS = 1
    }
}

/**
 * Pure-Android `org.json` parser & serializer for JSON Action DSL scripts.
 */
object DslJsonParser {

    fun parse(jsonText: String): DslScript {
        val root = JSONObject(jsonText)
        val stepsArr = root.optJSONArray("steps") ?: JSONArray()
        val steps = buildList {
            for (i in 0 until stepsArr.length()) {
                val obj = stepsArr.getJSONObject(i)
                add(
                    DslStep(
                        id = obj.getString("id"),
                        action = DslActionType.valueOf(obj.getString("action").uppercase()),
                        selector = obj.optJSONObject("selector")?.let(::parseSelector),
                        value = if (obj.has("value") && !obj.isNull("value")) obj.getString("value") else null,
                        waitAfterMs = DslConstants.clampPacingMs(
                            obj.optLong("waitAfterMs", DslConstants.DEFAULT_PACING_MS)
                        ),
                        maxRetries = obj.optInt("maxRetries", 1).coerceIn(1, 3),
                        optional = obj.optBoolean("optional", false)
                    )
                )
            }
        }
        return DslScript(
            scriptId = root.getString("scriptId"),
            name = root.optString("name", root.getString("scriptId")),
            version = root.optInt("version", 1),
            targetPackage = root.optString("targetPackage", ""),
            defaultPacingMs = DslConstants.clampPacingMs(
                root.optLong("defaultPacingMs", DslConstants.DEFAULT_PACING_MS)
            ),
            steps = steps
        )
    }

    fun toJson(script: DslScript): String {
        val root = JSONObject()
            .put("scriptId", script.scriptId)
            .put("name", script.name)
            .put("version", script.version)
            .put("targetPackage", script.targetPackage)
            .put("defaultPacingMs", DslConstants.clampPacingMs(script.defaultPacingMs))
        val stepsArr = JSONArray()
        for (step in script.steps) {
            val obj = JSONObject()
                .put("id", step.id)
                .put("action", step.action.name)
                .put("waitAfterMs", DslConstants.clampPacingMs(step.waitAfterMs))
                .put("maxRetries", step.maxRetries)
                .put("optional", step.optional)
            if (step.value != null) obj.put("value", step.value)
            if (step.selector != null) obj.put("selector", serializeSelector(step.selector))
            stepsArr.put(obj)
        }
        root.put("steps", stepsArr)
        return root.toString()
    }

    private fun parseSelector(obj: JSONObject): DslSelector {
        val boundsObj = obj.optJSONObject("bounds")
        val bounds = boundsObj?.let {
            DslBounds(
                left = it.getInt("left"),
                top = it.getInt("top"),
                right = it.getInt("right"),
                bottom = it.getInt("bottom")
            )
        }
        return DslSelector(
            resourceId = obj.optStringOrNull("resourceId"),
            contentDesc = obj.optStringOrNull("contentDesc"),
            exactText = obj.optStringOrNull("exactText"),
            role = obj.optStringOrNull("role"),
            bounds = bounds,
            minConfidence = obj.optDouble("minConfidence", DslConstants.DEFAULT_MIN_CONFIDENCE)
        )
    }

    private fun serializeSelector(sel: DslSelector): JSONObject {
        val obj = JSONObject().put("minConfidence", sel.minConfidence)
        sel.resourceId?.let { obj.put("resourceId", it) }
        sel.contentDesc?.let { obj.put("contentDesc", it) }
        sel.exactText?.let { obj.put("exactText", it) }
        sel.role?.let { obj.put("role", it) }
        sel.bounds?.let { b ->
            obj.put(
                "bounds",
                JSONObject()
                    .put("left", b.left)
                    .put("top", b.top)
                    .put("right", b.right)
                    .put("bottom", b.bottom)
            )
        }
        return obj
    }

    private fun JSONObject.optStringOrNull(key: String): String? =
        if (has(key) && !isNull(key)) getString(key).takeIf { it.isNotBlank() } else null
}

/**
 * Execution adapter bridging `JsonActionDslEngine` to AccessibilityService or test fakes.
 */
interface DslExecutionDriver {
    suspend fun snapshotNodes(): List<DslUiNode>
    suspend fun click(node: DslUiNode): Boolean
    suspend fun longClick(node: DslUiNode): Boolean
    suspend fun setText(node: DslUiNode, text: String): Boolean
    suspend fun swipe(spec: String): Boolean
    suspend fun pressBack(): Boolean
    suspend fun sleepMs(durationMs: Long)
}

class JsonActionDslEngine(
    private val driver: DslExecutionDriver,
    private val resolver: WeightedSelectorResolver = WeightedSelectorResolver()
) {

    suspend fun execute(
        script: DslScript,
        variables: Map<String, String> = emptyMap(),
        clockMs: () -> Long = { System.currentTimeMillis() }
    ): DslRunReport {
        if (script.steps.isEmpty() || script.steps.size > DslConstants.MAX_SCRIPT_STEPS) {
            return DslRunReport(
                scriptId = script.scriptId,
                status = DslRunStatus.INVALID_SCRIPT,
                stepsExecuted = 0,
                stepLogs = emptyList(),
                totalDurationMs = 0L,
                apiCallsUsed = 0
            )
        }

        val startMs = clockMs()
        val logs = mutableListOf<DslStepLog>()

        for (step in script.steps) {
            val resolvedSelector = DslTemplateResolver.resolveSelector(step.selector, variables)
            val resolvedValue = DslTemplateResolver.resolve(step.value, variables)
            val pacingMs = DslConstants.clampPacingMs(
                if (step.waitAfterMs > 0L) step.waitAfterMs else script.defaultPacingMs
            )

            val log = executeSingleStep(step, resolvedSelector, resolvedValue, pacingMs)
            logs.add(log)

            if (!log.ok) {
                if (step.optional) continue
                val status = if (log.note.startsWith("SELECTOR_MISS")) {
                    DslRunStatus.HEALING_REQUIRED
                } else {
                    DslRunStatus.FAILED
                }
                return DslRunReport(
                    scriptId = script.scriptId,
                    status = status,
                    stepsExecuted = logs.size,
                    stepLogs = logs,
                    totalDurationMs = (clockMs() - startMs).coerceAtLeast(0L),
                    failedStepId = step.id,
                    failedSelector = resolvedSelector,
                    apiCallsUsed = 0
                )
            }

            if (step.action != DslActionType.WAIT) {
                driver.sleepMs(pacingMs)
            }
        }

        return DslRunReport(
            scriptId = script.scriptId,
            status = DslRunStatus.SUCCEEDED,
            stepsExecuted = logs.size,
            stepLogs = logs,
            totalDurationMs = (clockMs() - startMs).coerceAtLeast(0L),
            apiCallsUsed = 0
        )
    }

    private suspend fun executeSingleStep(
        step: DslStep,
        selector: DslSelector?,
        value: String?,
        pacingMs: Long
    ): DslStepLog {
        return when (step.action) {
            DslActionType.WAIT -> {
                val waitMs = DslConstants.clampPacingMs(value?.toLongOrNull() ?: pacingMs)
                driver.sleepMs(waitMs)
                DslStepLog(step.id, step.action, ok = true, pacingMsApplied = waitMs, note = "waited")
            }

            DslActionType.KEY_BACK -> {
                val ok = driver.pressBack()
                DslStepLog(step.id, step.action, ok = ok, pacingMsApplied = pacingMs, note = if (ok) "ok" else "back_failed")
            }

            DslActionType.SWIPE -> {
                val ok = driver.swipe(value.orEmpty())
                DslStepLog(step.id, step.action, ok = ok, pacingMsApplied = pacingMs, note = if (ok) "ok" else "swipe_failed")
            }

            DslActionType.ASSERT_TEXT -> {
                val nodes = driver.snapshotNodes()
                val match = selector?.let { resolver.resolve(it, nodes) }
                val expected = value.orEmpty()
                val found = when {
                    match != null && expected.isBlank() -> true
                    match != null -> (match.node.text.orEmpty() + " " + match.node.contentDesc.orEmpty()).contains(expected)
                    else -> expected.isNotBlank() && nodes.any {
                        it.text.orEmpty().contains(expected) || it.contentDesc.orEmpty().contains(expected)
                    }
                }
                DslStepLog(
                    stepId = step.id,
                    action = step.action,
                    ok = found,
                    matchedNodeId = match?.node?.nodeId,
                    matchScore = match?.score ?: 0.0,
                    pacingMsApplied = pacingMs,
                    note = if (found) "assert_ok" else "SELECTOR_MISS:text_not_found"
                )
            }

            DslActionType.CLICK,
            DslActionType.LONG_CLICK,
            DslActionType.SET_TEXT -> runTargetedAction(step, selector, value, pacingMs)
        }
    }

    private suspend fun runTargetedAction(
        step: DslStep,
        selector: DslSelector?,
        value: String?,
        pacingMs: Long
    ): DslStepLog {
        if (selector == null || selector.isEmpty()) {
            return DslStepLog(
                stepId = step.id,
                action = step.action,
                ok = false,
                pacingMsApplied = pacingMs,
                note = "SELECTOR_MISS:empty_selector"
            )
        }

        val attempts = step.maxRetries.coerceIn(1, 3)
        var lastMatch: SelectorMatch? = null
        repeat(attempts) { attemptIdx ->
            val nodes = driver.snapshotNodes()
            val match = resolver.resolve(selector, nodes)
            lastMatch = match
            if (match != null) {
                val ok = when (step.action) {
                    DslActionType.CLICK -> driver.click(match.node)
                    DslActionType.LONG_CLICK -> driver.longClick(match.node)
                    DslActionType.SET_TEXT -> driver.setText(match.node, value.orEmpty())
                    else -> false
                }
                return DslStepLog(
                    stepId = step.id,
                    action = step.action,
                    ok = ok,
                    matchedNodeId = match.node.nodeId,
                    matchScore = match.score,
                    pacingMsApplied = pacingMs,
                    note = if (ok) "ok:${match.matchedAttributes.joinToString("+")}" else "action_failed"
                )
            }
            if (attemptIdx < attempts - 1) {
                driver.sleepMs(DslConstants.MIN_PACING_MS)
            }
        }

        return DslStepLog(
            stepId = step.id,
            action = step.action,
            ok = false,
            matchedNodeId = lastMatch?.node?.nodeId,
            matchScore = lastMatch?.score ?: 0.0,
            pacingMsApplied = pacingMs,
            note = "SELECTOR_MISS:no_node_matched"
        )
    }
}
