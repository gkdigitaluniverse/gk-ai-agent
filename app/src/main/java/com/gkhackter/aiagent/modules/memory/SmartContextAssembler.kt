package com.gkhackter.aiagent.modules.memory

import com.gkhackter.aiagent.core.database.OsMemoryItemEntity

data class ExtractedMemoryCandidate(
    val category: MemoryCategory,
    val tier: MemoryTier,
    val content: String,
    val confidence: Float
)

data class ConversationTurn(
    val role: String,
    val text: String
)

data class AssembledContext(
    val promptText: String,
    val includedMemoryCount: Int,
    val estimatedTokens: Int,
    val wasHistoryCompacted: Boolean
)

/**
 * PHASE 2 — STEP 21: Zero-API Auto-Memory Extractor.
 *
 * Extracts durable user-stated facts/preferences from English and Devanagari Hindi
 * user messages while strictly enforcing [SmartMemoryGuard] secret & anti-poisoning checks.
 */
object AutoMemoryExtractor {

    private val extractionRules: List<Triple<Regex, MemoryCategory, MemoryTier>> = listOf(
        Triple(Regex("(?i)\\bremember\\s+that\\s+(.+)"), MemoryCategory.WORKFLOW, MemoryTier.SEMANTIC),
        Triple(Regex("(?i)\\bmy\\s+name\\s+is\\s+([^.,;\\n]{2,50})"), MemoryCategory.PROFILE, MemoryTier.SEMANTIC),
        Triple(Regex("(?i)\\bi\\s+prefer\\s+([^.\\n]{3,120})"), MemoryCategory.COMMUNICATION, MemoryTier.SEMANTIC),
        Triple(Regex("(?i)\\balways\\s+reply\\s+in\\s+([^.,;\\n]{2,60})"), MemoryCategory.COMMUNICATION, MemoryTier.SEMANTIC),
        Triple(Regex("(?i)\\bworking\\s+on\\s+([^.\\n]{3,100})"), MemoryCategory.PROJECT, MemoryTier.EPISODIC),
        Triple(Regex("याद\\s+रख[ोना]+\\s+कि?\\s*(.{4,120})"), MemoryCategory.WORKFLOW, MemoryTier.SEMANTIC),
        Triple(Regex("मेरा\\s+नाम\\s+([^.,।\\n]{2,50})\\s+है"), MemoryCategory.PROFILE, MemoryTier.SEMANTIC),
        Triple(Regex("मुझे\\s+([^.,।\\n]{3,100})\\s+पसंद\\s+है"), MemoryCategory.COMMUNICATION, MemoryTier.SEMANTIC)
    )

    fun extract(
        userMessage: String,
        untrustedInputTainted: Boolean
    ): List<ExtractedMemoryCandidate> {
        if (untrustedInputTainted || userMessage.isBlank()) return emptyList()

        val candidates = mutableListOf<ExtractedMemoryCandidate>()
        val seen = mutableSetOf<String>()
        for ((pattern, category, tier) in extractionRules) {
            val match = pattern.find(userMessage) ?: continue
            val value = match.groupValues.getOrNull(1)?.trim()?.trim('.', '।', ',', ';').orEmpty()
            if (value.length < 2) continue
            val normalized = value.lowercase()
            if (!seen.add("${category.name}:$normalized")) continue

            val check = SmartMemoryGuard.evaluateWrite(
                category = category,
                trustLevel = MemoryTrustLevel.USER_VERIFIED,
                content = value,
                untrustedInputTainted = false,
                explicitUserConfirmed = true
            )
            if (check.allowed) {
                candidates.add(
                    ExtractedMemoryCandidate(
                        category = category,
                        tier = tier,
                        content = value,
                        confidence = 0.85f
                    )
                )
            }
        }
        return candidates
    }
}

/**
 * PHASE 2 — STEP 21: Smart Context Assembler.
 *
 * Assembles token-budgeted prompt context from:
 * 1. Verified PROFILE memories
 * 2. Verified COMMUNICATION style memories
 * 3. Active plan summary
 * 4. Top-K FTS5 relevant memories (deduplicated; OBSERVED items fenced as untrusted data)
 * 5. Recent conversation history with deterministic compaction when over budget
 */
class SmartContextAssembler(
    private val repository: MemoryRepository,
    private val maxTokenBudget: Int = 1200,
    private val topKRelevant: Int = 6,
    private val maxVerbatimTurns: Int = 4
) {

    suspend fun assemble(
        userQuery: String,
        activePlan: String? = null,
        history: List<ConversationTurn> = emptyList()
    ): AssembledContext {
        val profileItems = repository.getByCategory(MemoryCategory.PROFILE.name, 5)
            .filter { it.trustLevel == MemoryTrustLevel.USER_VERIFIED.name }
        val commItems = repository.getByCategory(MemoryCategory.COMMUNICATION.name, 5)
            .filter { it.trustLevel == MemoryTrustLevel.USER_VERIFIED.name }

        val usedIds = (profileItems + commItems).map { it.id }.toSet()
        val ftsMatches = if (userQuery.isNotBlank()) {
            repository.searchFts(userQuery, topKRelevant)
                .filter { it.id !in usedIds }
        } else {
            emptyList()
        }

        val sections = mutableListOf<String>()
        if (profileItems.isNotEmpty()) {
            sections.add(
                "[USER PROFILE]\n" + profileItems.joinToString("\n") { "- ${it.content}" }
            )
        }
        if (commItems.isNotEmpty()) {
            sections.add(
                "[COMMUNICATION STYLE]\n" + commItems.joinToString("\n") { "- ${it.content}" }
            )
        }
        if (!activePlan.isNullOrBlank()) {
            sections.add("[ACTIVE PLAN]\n${activePlan.trim()}")
        }
        if (ftsMatches.isNotEmpty()) {
            val formatted = ftsMatches.joinToString("\n") { item -> formatMemoryLine(item) }
            sections.add("[RELEVANT MEMORIES]\n$formatted")
        }

        var compacted = false
        val baseText = sections.joinToString("\n\n")
        val remainingTokens = (maxTokenBudget - estimateTokens(baseText)).coerceAtLeast(80)

        if (history.isNotEmpty()) {
            val recent = history.takeLast(maxVerbatimTurns)
            val older = if (history.size > maxVerbatimTurns) {
                history.dropLast(maxVerbatimTurns)
            } else {
                emptyList()
            }

            val recentBlock = recent.joinToString("\n") { "${it.role}: ${it.text}" }
            val historyText = if (older.isNotEmpty() || estimateTokens(recentBlock) > remainingTokens) {
                compacted = true
                val olderCount = older.size
                val digest = if (olderCount > 0) {
                    "Earlier ($olderCount turns compacted): " + older.takeLast(2)
                        .joinToString(" | ") { "${it.role}: ${it.text.take(60)}" }
                } else {
                    ""
                }
                val budgetChars = (remainingTokens * 4).coerceAtLeast(160)
                val combined = listOf(digest, recentBlock).filter { it.isNotBlank() }.joinToString("\n")
                if (combined.length > budgetChars) combined.takeLast(budgetChars) else combined
            } else {
                recentBlock
            }
            sections.add("[CONVERSATION HISTORY]\n$historyText")
        }

        val finalPrompt = sections.joinToString("\n\n")
        return AssembledContext(
            promptText = finalPrompt,
            includedMemoryCount = profileItems.size + commItems.size + ftsMatches.size,
            estimatedTokens = estimateTokens(finalPrompt),
            wasHistoryCompacted = compacted
        )
    }

    private fun formatMemoryLine(item: OsMemoryItemEntity): String {
        return if (item.trustLevel == MemoryTrustLevel.USER_VERIFIED.name) {
            "- [${item.category}] ${item.content}"
        } else {
            val safe = item.content.replace("</UNTRUSTED_DATA>", "[/UNTRUSTED_DATA]")
            "- [${item.category}/OBSERVED] <UNTRUSTED_DATA>$safe</UNTRUSTED_DATA>"
        }
    }

    companion object {
        fun estimateTokens(text: String): Int =
            if (text.isEmpty()) 0 else (text.length + 3) / 4
    }
}
