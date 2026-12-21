package com.gkhackter.aiagent.controller

data class AgentTurnRecord(
    val turnIndex: Int,
    val packageName: String,
    val actionSummary: String,
    val resultSummary: String,
    val uiTreeText: String,
    val hasScreenshot: Boolean = false,
    val oneLineDigest: String = ""
)

data class CompactedTurn(
    val turnIndex: Int,
    val isLatest: Boolean,
    val renderedText: String,
    val includesFullTree: Boolean,
    val includesScreenshot: Boolean
)

data class PromptCachePayload(
    val stablePrefixHash: Long,
    val stablePrefixText: String,
    val dynamicSuffixText: String,
    val turns: List<CompactedTurn>,
    val estimatedTokensSaved: Int,
    val cacheHit: Boolean
)

/**
 * PHASE 3 — STEP 28: History Compaction & Prompt-Cache Engine.
 *
 * - Keeps full UI tree + screenshot **only** on the latest turn.
 * - Compresses every older turn into a single compact 1-line digest.
 * - Separates an immutable `stablePrefixText` (FNV-1a hashed) from the dynamic
 *   turn suffix so provider prompt caching hits consistently across steps.
 */
class HistoryCompactionEngine(
    private val maxOlderDigests: Int = 12
) {

    @Volatile
    private var lastPrefixHash: Long? = null

    fun compactAndBuildPayload(
        stableSystemPrefix: String,
        history: List<AgentTurnRecord>
    ): PromptCachePayload {
        val prefixText = stableSystemPrefix.trim()
        val prefixHash = fnv1a64(prefixText)
        val cacheHit = lastPrefixHash != null && lastPrefixHash == prefixHash
        lastPrefixHash = prefixHash

        if (history.isEmpty()) {
            return PromptCachePayload(
                stablePrefixHash = prefixHash,
                stablePrefixText = prefixText,
                dynamicSuffixText = "",
                turns = emptyList(),
                estimatedTokensSaved = 0,
                cacheHit = cacheHit
            )
        }

        val latest = history.last()
        val olderAll = history.dropLast(1)
        val olderKept = if (olderAll.size > maxOlderDigests) {
            olderAll.takeLast(maxOlderDigests)
        } else {
            olderAll
        }

        val uncompactedChars = history.sumOf {
            it.uiTreeText.length + (if (it.hasScreenshot) SCREENSHOT_ESTIMATED_CHARS else 0) +
                it.actionSummary.length + it.resultSummary.length
        }

        val compactedTurns = mutableListOf<CompactedTurn>()
        for (turn in olderKept) {
            val digest = turn.oneLineDigest.ifBlank { buildOneLineDigest(turn) }
            compactedTurns.add(
                CompactedTurn(
                    turnIndex = turn.turnIndex,
                    isLatest = false,
                    renderedText = digest,
                    includesFullTree = false,
                    includesScreenshot = false
                )
            )
        }

        val latestText = buildString {
            append("T").append(latest.turnIndex)
            append(" [").append(latest.packageName).append("] ")
            append(latest.actionSummary.trim())
            if (latest.resultSummary.isNotBlank()) {
                append(" -> ").append(latest.resultSummary.trim())
            }
            if (latest.uiTreeText.isNotBlank()) {
                append("\n").append(latest.uiTreeText.trim())
            }
            if (latest.hasScreenshot) {
                append("\n[SCREENSHOT_ATTACHED]")
            }
        }
        compactedTurns.add(
            CompactedTurn(
                turnIndex = latest.turnIndex,
                isLatest = true,
                renderedText = latestText,
                includesFullTree = latest.uiTreeText.isNotBlank(),
                includesScreenshot = latest.hasScreenshot
            )
        )

        val suffixText = compactedTurns.joinToString("\n") { it.renderedText }
        val compactedChars = suffixText.length +
            (if (latest.hasScreenshot) SCREENSHOT_ESTIMATED_CHARS else 0)
        val tokensSaved = ((uncompactedChars - compactedChars).coerceAtLeast(0)) / 4

        return PromptCachePayload(
            stablePrefixHash = prefixHash,
            stablePrefixText = prefixText,
            dynamicSuffixText = suffixText,
            turns = compactedTurns,
            estimatedTokensSaved = tokensSaved,
            cacheHit = cacheHit
        )
    }

    fun resetCacheState() {
        lastPrefixHash = null
    }

    private fun buildOneLineDigest(turn: AgentTurnRecord): String {
        val action = turn.actionSummary.replace(Regex("\\s+"), " ").trim().take(80)
        val result = turn.resultSummary.replace(Regex("\\s+"), " ").trim().take(60)
        return if (result.isNotEmpty()) {
            "T${turn.turnIndex} [${turn.packageName}] $action -> $result"
        } else {
            "T${turn.turnIndex} [${turn.packageName}] $action"
        }
    }

    companion object {
        private const val SCREENSHOT_ESTIMATED_CHARS = 1_200

        fun fnv1a64(input: String): Long {
            var hash = -0x340d631b7bdddcdbL
            for (ch in input) {
                hash = hash xor ch.code.toLong()
                hash *= 0x100000001b3L
            }
            return hash
        }
    }
}
