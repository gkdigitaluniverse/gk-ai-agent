package com.gkhackter.aiagent.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Dual Local Memory ("Zero-Amnesia"):
 * Syncs structured progress into Room DB (agent_memory) and a human-readable
 * local memory.txt file so 10-minute WebSocket session resets never lose progress.
 */
class MemoryLogger(
    private val context: Context,
    private val dao: AgentDao
) {
    private val memoryFile: File
        get() = File(context.filesDir, "memory.txt")

    private val _memoryText = MutableStateFlow(readMemoryText())
    val memoryText: StateFlow<String> = _memoryText.asStateFlow()

    private val recentTurns = ArrayDeque<String>(MAX_VERBATIM_TURNS)
    private val timeFormat = SimpleDateFormat("HH:mm:ss", Locale.US)

    @Synchronized
    fun readMemoryText(): String {
        return if (memoryFile.exists()) {
            memoryFile.readText(Charsets.UTF_8).ifBlank { EMPTY_PLACEHOLDER }
        } else {
            EMPTY_PLACEHOLDER
        }
    }

    /**
     * Tool handler for Gemini Live update_memory(step_summary, next_action, saved_data).
     */
    suspend fun updateMemory(
        queueId: Long,
        mainGoal: String,
        stepSummary: String,
        nextAction: String,
        savedData: String = "",
        resetCount: Int = 0
    ) {
        val stamp = timeFormat.format(Date())
        val entry = buildString {
            append("[$stamp] पूर्ण: $stepSummary")
            if (savedData.isNotBlank()) append(" | डेटा: $savedData")
            append(" -> अगला: $nextAction")
        }

        synchronized(this) {
            if (recentTurns.size >= MAX_VERBATIM_TURNS) {
                recentTurns.removeFirst()
            }
            recentTurns.addLast(entry)

            val existing = if (memoryFile.exists()) memoryFile.readText(Charsets.UTF_8) else ""
            val compactedLines = existing.lines()
                .filter { it.startsWith("• ") || it.startsWith("[") }
                .takeLast(MAX_COMPACTED_BULLETS)

            val fullDoc = buildString {
                appendLine("=== मुख्य लक्ष्य (Main Goal) ===")
                appendLine(mainGoal)
                appendLine()
                appendLine("=== अंतिम एक्शन (Next Action) ===")
                appendLine(nextAction)
                appendLine()
                appendLine("=== संक्षिप्त प्रगति (Progress Log) ===")
                compactedLines.forEach { line ->
                    val normalized = if (line.startsWith("• ")) line else "• $line"
                    appendLine(normalized)
                }
                appendLine("• $entry")
            }
            memoryFile.writeText(fullDoc, Charsets.UTF_8)
            _memoryText.value = fullDoc
        }

        val existingDb = dao.getMemoryForTask(queueId)
        val updatedEntity = AgentMemoryEntity(
            memoryId = existingDb?.memoryId ?: 0,
            queueId = queueId,
            mainGoal = mainGoal,
            progressLog = _memoryText.value,
            lastAction = nextAction,
            resetCount = resetCount,
            updatedAtMs = System.currentTimeMillis()
        )
        dao.upsertMemory(updatedEntity)
    }

    fun buildSessionResumePrompt(mainGoal: String, lastAction: String): String {
        val currentSummary = readMemoryText()
        return buildString {
            appendLine("सेशन ऑटो-रिज़्यूम (Zero-Amnesia प्रोटोकॉल):")
            appendLine("मुख्य लक्ष्य: $mainGoal")
            appendLine("अंतिम एक्शन: $lastAction")
            appendLine("हालिया प्रगति (memory.txt):")
            appendLine(currentSummary.takeLast(2000))
            appendLine("अब ठीक इसी चरण से आगे बढ़ें।")
        }
    }

    suspend fun clearMemory() {
        synchronized(this) {
            recentTurns.clear()
            if (memoryFile.exists()) {
                memoryFile.delete()
            }
            _memoryText.value = EMPTY_PLACEHOLDER
        }
        dao.clearAllMemory()
    }

    companion object {
        private const val MAX_VERBATIM_TURNS = 6
        private const val MAX_COMPACTED_BULLETS = 24
        const val EMPTY_PLACEHOLDER = "अभी कोई मेमोरी लॉग नहीं है।"
    }
}
