package com.gkhackter.aiagent.data

import android.content.Context
import com.gkhackter.aiagent.agent.AgentRuntimeState
import com.gkhackter.aiagent.agent.MissionStepUi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 3-Layer Persistent Long-Term Memory ("Zero-Amnesia v3"):
 * - Layer 1: Durable user facts & preferences (user_memory_facts)
 * - Layer 2: Multi-step mission checklist & progress (mission_missions + mission_steps)
 * - Layer 3: Rolling conversation summary + persisted last 6 verbatim turns (session_summaries)
 * Also mirrors human-readable progress into local memory.txt.
 */
class MemoryLogger(
    private val context: Context,
    private val dao: AgentDao
) {
    private val memoryFile: File
        get() = File(context.filesDir, "memory.txt")

    private val _memoryText = MutableStateFlow(readMemoryText())
    val memoryText: StateFlow<String> = _memoryText.asStateFlow()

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
     * Layer 1: Save or update a permanent user preference or project fact.
     */
    suspend fun saveUserFact(
        factKey: String,
        factValue: String,
        category: String = "PREFERENCE",
        pinned: Boolean = false
    ) {
        val cleanKey = factKey.trim().lowercase(Locale.US).replace(Regex("\\s+"), "_")
        val cleanVal = factValue.trim()
        if (cleanKey.isEmpty() || cleanVal.isEmpty()) return
        dao.upsertFact(
            UserMemoryFactEntity(
                factKey = cleanKey,
                category = category.uppercase(Locale.US),
                factValue = cleanVal,
                isPinned = pinned,
                updatedAtMs = System.currentTimeMillis()
            )
        )
        refreshMemoryTxtMirror("Fact saved: $cleanKey = $cleanVal")
    }

    /**
     * Layer 2: Create or update an active multi-step mission checklist.
     */
    suspend fun upsertMissionPlan(
        queueId: Long,
        title: String,
        mainGoal: String,
        stepInstructions: List<String>
    ): Long {
        val existing = dao.getActiveMission(queueId)
        val now = System.currentTimeMillis()
        val missionId = dao.upsertMission(
            MissionChecklistEntity(
                missionId = existing?.missionId ?: 0L,
                queueId = queueId,
                title = title.ifBlank { mainGoal.take(40) },
                mainGoal = mainGoal,
                status = "ACTIVE",
                currentStepIndex = 0,
                resetCount = existing?.resetCount ?: 0,
                lastAction = stepInstructions.firstOrNull() ?: mainGoal,
                createdAtMs = existing?.createdAtMs ?: now,
                updatedAtMs = now
            )
        )
        if (stepInstructions.isNotEmpty()) {
            dao.deleteStepsForMission(missionId)
            val entities = stepInstructions.mapIndexed { idx, instr ->
                MissionStepEntity(
                    missionId = missionId,
                    stepOrder = idx + 1,
                    instruction = instr.trim(),
                    status = if (idx == 0) "IN_PROGRESS" else "PENDING",
                    updatedAtMs = now
                )
            }
            dao.upsertSteps(entities)
            publishMissionStepsToUi(missionId)
        }
        return missionId
    }

    suspend fun markMissionStep(
        queueId: Long,
        stepOrder: Int,
        status: String,
        note: String = ""
    ) {
        val mission = dao.getActiveMission(queueId) ?: return
        val now = System.currentTimeMillis()
        val normalized = status.uppercase(Locale.US).let {
            if (it in setOf("PENDING", "IN_PROGRESS", "DONE", "SKIPPED", "BLOCKED")) it else "DONE"
        }
        dao.updateStepByOrder(mission.missionId, stepOrder, normalized, note.take(160), now)
        if (normalized == "DONE" || normalized == "SKIPPED") {
            val steps = dao.getStepsForMission(mission.missionId)
            val nextPending = steps.firstOrNull { it.status == "PENDING" }
            if (nextPending != null) {
                dao.updateStepByOrder(mission.missionId, nextPending.stepOrder, "IN_PROGRESS", "", now)
            }
        }
        publishMissionStepsToUi(mission.missionId)
    }

    suspend fun countRemainingSteps(queueId: Long): Int {
        val mission = dao.getActiveMission(queueId) ?: return 0
        val steps = dao.getStepsForMission(mission.missionId)
        return steps.count { it.status == "PENDING" || it.status == "IN_PROGRESS" }
    }

    suspend fun setActiveMissionStatus(queueId: Long, status: String) {
        val mission = dao.getActiveMission(queueId) ?: return
        dao.updateMissionStatus(mission.missionId, status, System.currentTimeMillis())
    }

    suspend fun publishMissionStepsToUi(missionId: Long) {
        val steps = dao.getStepsForMission(missionId)
        AgentRuntimeState.setMissionSteps(
            steps.map {
                MissionStepUi(
                    stepOrder = it.stepOrder,
                    instruction = it.instruction,
                    status = it.status,
                    resultNote = it.resultNote
                )
            }
        )
        val activeStep = steps.firstOrNull { it.status == "IN_PROGRESS" }
        if (activeStep != null) {
            AgentRuntimeState.setCurrentStepLabel("Step ${activeStep.stepOrder}/${steps.size}: ${activeStep.instruction}")
        }
    }

    /**
     * Layer 3: Persists the last 6 verbatim turns and folds older turns into rollingSummary.
     */
    suspend fun appendTurnAndCompact(queueId: Long, role: String, text: String) {
        val clean = text.trim()
        if (clean.isEmpty()) return
        val sessionKey = if (queueId == 0L) "manual_global" else "queue_$queueId"
        val existing = dao.getSessionSummary(sessionKey)
        val turns = mutableListOf<String>()
        if (existing != null && existing.recentTurnsJson.isNotBlank()) {
            try {
                val arr = JSONArray(existing.recentTurnsJson)
                for (i in 0 until arr.length()) {
                    arr.optString(i).takeIf { it.isNotBlank() }?.let { turns.add(it) }
                }
            } catch (_: Throwable) {
            }
        }

        val stamp = timeFormat.format(Date())
        turns.add("[$stamp] $role: ${clean.take(220)}")

        var rolling = existing?.rollingSummary ?: ""
        while (turns.size > MAX_VERBATIM_TURNS) {
            val overflow = turns.removeAt(0)
            rolling = if (rolling.isBlank()) "• $overflow" else "$rolling\n• $overflow"
        }
        if (rolling.length > MAX_ROLLING_SUMMARY_CHARS) {
            rolling = rolling.takeLast(MAX_ROLLING_SUMMARY_CHARS)
        }

        val outArr = JSONArray()
        turns.forEach { outArr.put(it) }

        dao.upsertSessionSummary(
            SessionSummaryEntity(
                summaryId = existing?.summaryId ?: 0L,
                sessionKey = sessionKey,
                rollingSummary = rolling,
                recentTurnsJson = outArr.toString(),
                lastResetReason = existing?.lastResetReason ?: "",
                turnCount = (existing?.turnCount ?: 0) + 1,
                updatedAtMs = System.currentTimeMillis()
            )
        )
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
        dao.upsertMemory(
            AgentMemoryEntity(
                memoryId = existingDb?.memoryId ?: 0,
                queueId = queueId,
                mainGoal = mainGoal,
                progressLog = _memoryText.value,
                lastAction = nextAction,
                resetCount = resetCount,
                updatedAtMs = System.currentTimeMillis()
            )
        )
        appendTurnAndCompact(queueId, "MEMORY", "$stepSummary -> $nextAction")
    }

    private fun refreshMemoryTxtMirror(note: String) {
        synchronized(this) {
            val stamp = timeFormat.format(Date())
            val existing = if (memoryFile.exists()) memoryFile.readText(Charsets.UTF_8) else ""
            val updated = if (existing.isBlank() || existing == EMPTY_PLACEHOLDER) {
                "• [$stamp] $note"
            } else {
                "$existing\n• [$stamp] $note"
            }.takeLast(4000)
            memoryFile.writeText(updated, Charsets.UTF_8)
            _memoryText.value = updated
        }
    }

    /**
     * Builds the compact 3-Layer Persistent Memory Bootstrap block (<= 2500 chars)
     * injected on BOTH brand-new sessions AND 9m30s/GoAway reconnects so the agent NEVER forgets.
     */
    suspend fun buildContextBootstrapBlock(
        queueId: Long,
        isReconnect: Boolean,
        activeGoal: String,
        lastAction: String
    ): String {
        val facts = dao.getTopFacts(limit = 15)
        val mission = dao.getActiveMission(queueId) ?: if (queueId == 0L) dao.getLatestActiveManualMission() else null
        val steps = if (mission != null) dao.getStepsForMission(mission.missionId) else emptyList()
        if (mission != null && steps.isNotEmpty()) {
            publishMissionStepsToUi(mission.missionId)
        }
        val sessionKey = if (queueId == 0L) "manual_global" else "queue_$queueId"
        val summary = dao.getSessionSummary(sessionKey)

        val hasAnyMemory = facts.isNotEmpty() || mission != null || summary != null ||
            (isReconnect && activeGoal.isNotBlank())
        if (!hasAnyMemory) return ""

        val block = buildString {
            appendLine(
                if (isReconnect) "=== सेशन ऑटो-रिज़्यूम मेमोरी (Zero-Amnesia) ==="
                else "=== स्थायी लॉन्ग-टर्म मेमोरी (पिछली बातचीत और संदर्भ) ==="
            )
            if (facts.isNotEmpty()) {
                appendLine("[यूज़र की स्थायी जानकारी]")
                val factsText = facts.joinToString("\n") { "- ${it.factKey}: ${it.factValue}" }.take(600)
                appendLine(factsText)
            }
            if (mission != null || activeGoal.isNotBlank()) {
                appendLine("[सक्रिय मिशन]")
                appendLine("लक्ष्य: ${mission?.mainGoal ?: activeGoal}")
                if (lastAction.isNotBlank()) appendLine("अंतिम एक्शन: $lastAction")
                if (steps.isNotEmpty()) {
                    val checklist = steps.joinToString("\n") { s ->
                        val mark = when (s.status) {
                            "DONE" -> "[x]"
                            "IN_PROGRESS" -> "[>]"
                            "BLOCKED" -> "[!]"
                            else -> "[ ]"
                        }
                        "$mark ${s.stepOrder}. ${s.instruction}${if (s.resultNote.isNotBlank()) " (${s.resultNote})" else ""}"
                    }.take(800)
                    appendLine(checklist)
                }
            }
            if (summary != null) {
                if (summary.rollingSummary.isNotBlank()) {
                    appendLine("[पिछला सार]")
                    appendLine(summary.rollingSummary.takeLast(500))
                }
                val turns = mutableListOf<String>()
                try {
                    val arr = JSONArray(summary.recentTurnsJson)
                    for (i in 0 until arr.length()) {
                        arr.optString(i).takeIf { it.isNotBlank() }?.let { turns.add(it) }
                    }
                } catch (_: Throwable) {
                }
                if (turns.isNotEmpty()) {
                    appendLine("[हालिया बातचीत]")
                    appendLine(turns.takeLast(6).joinToString("\n").takeLast(600))
                }
            }
            appendLine("कृपया इस संदर्भ को याद रखते हुए काम आगे बढ़ाएँ।")
        }
        return block.take(MAX_BOOTSTRAP_CHARS)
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
            if (memoryFile.exists()) {
                memoryFile.delete()
            }
            _memoryText.value = EMPTY_PLACEHOLDER
        }
        dao.clearAllMemory()
        dao.clearAllFacts()
        dao.clearAllMissions()
        dao.clearAllSessionSummaries()
        AgentRuntimeState.setMissionSteps(emptyList())
    }

    companion object {
        private const val MAX_VERBATIM_TURNS = 6
        private const val MAX_COMPACTED_BULLETS = 24
        private const val MAX_ROLLING_SUMMARY_CHARS = 1500
        private const val MAX_BOOTSTRAP_CHARS = 2500
        const val EMPTY_PLACEHOLDER = "अभी कोई मेमोरी लॉग नहीं है।"
    }
}
