package com.gkhackter.aiagent.data

import android.content.Context
import com.gkhackter.aiagent.agent.AgentFeedItem
import com.gkhackter.aiagent.agent.AgentRuntimeState
import com.gkhackter.aiagent.agent.FeedItemType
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
 * Phase 2 Split Memory Architecture ("Zero-Amnesia v4.1"):
 * 1. Global User Profile Memory (`profile_memory.txt` + `user_memory_facts`):
 *    Sent on EVERY New Chat AND resumed Old Chat. Contains ONLY permanent user identity/preferences.
 * 2. Isolated Per-Chat Compressed Memory (`chat_<chatId>_memory.txt` + `chat_sessions.compressedMemory` + `session_summaries`):
 *    Sent ONLY when resuming that exact chat! Starting a New Chat NEVER leaks old tasks or hijacks the agent.
 * 3. Full User-Visible Transcript (`chat_messages`):
 *    Stored per `chatId` so the user can browse Chat History like Gemini and resume any past chat.
 */
class MemoryLogger(
    private val context: Context,
    private val dao: AgentDao
) {
    private val memoryFile: File
        get() = File(context.filesDir, "memory.txt")

    private val profileMemoryFile: File
        get() = File(context.filesDir, "profile_memory.txt")

    private fun chatMemoryFile(chatId: Long): File =
        File(context.filesDir, "chat_${chatId}_memory.txt")

    private val _memoryText = MutableStateFlow(readMemoryText())
    val memoryText: StateFlow<String> = _memoryText.asStateFlow()

    private val timeFormat = SimpleDateFormat("HH:mm:ss", Locale.US)

    @Synchronized
    fun readMemoryText(): String {
        val profile = if (profileMemoryFile.exists()) profileMemoryFile.readText(Charsets.UTF_8).trim() else ""
        val legacy = if (memoryFile.exists()) memoryFile.readText(Charsets.UTF_8).trim() else ""
        return buildString {
            if (profile.isNotBlank()) {
                appendLine("=== यूज़र प्रोफ़ाइल मेमोरी (Global Profile) ===")
                appendLine(profile)
                appendLine()
            }
            if (legacy.isNotBlank()) {
                appendLine(legacy)
            }
        }.trim().ifBlank { EMPTY_PLACEHOLDER }
    }

    /**
     * Phase 2: Creates a new ChatSessionEntity if none is active, or returns the active chatId.
     */
    suspend fun ensureActiveChatSession(initialTitleHint: String = ""): Long {
        val currentId = AgentRuntimeState.activeChatId.value
        val now = System.currentTimeMillis()
        if (currentId > 0L) {
            val existing = dao.getChatSession(currentId)
            if (existing != null) {
                if ((existing.title == "नई चैट" || existing.title == "New Chat") && initialTitleHint.isNotBlank()) {
                    val newTitle = initialTitleHint.trim().take(36)
                    dao.updateChatTitle(currentId, newTitle, now)
                    AgentRuntimeState.setActiveChat(currentId, newTitle)
                }
                return currentId
            }
        }
        val cleanTitle = initialTitleHint.trim().take(36).ifBlank { "नई चैट" }
        val newId = dao.insertChatSession(
            ChatSessionEntity(
                title = cleanTitle,
                compressedMemory = "",
                createdAtMs = now,
                updatedAtMs = now
            )
        )
        AgentRuntimeState.setActiveChat(newId, cleanTitle)
        return newId
    }

    /**
     * Phase 2: Starts a completely clean New Chat (resets activeChatId to 0L & clears UI feed/missions).
     * Old chats remain safely stored in Room DB for resuming anytime.
     */
    fun resetToFreshNewChat() {
        AgentRuntimeState.setActiveChat(0L, "नई चैट")
        AgentRuntimeState.clearFeed()
    }

    /**
     * Phase 2: Loads an existing past chat from Room DB into the visible UI feed and sets it active.
     */
    suspend fun openExistingChat(chatId: Long): ChatSessionEntity? {
        val session = dao.getChatSession(chatId) ?: return null
        AgentRuntimeState.setActiveChat(session.chatId, session.title)
        val msgs = dao.getMessagesForChat(chatId)
        val feedItems = msgs.map { m ->
            val type = runCatching { FeedItemType.valueOf(m.role) }.getOrDefault(FeedItemType.ACTION_MILESTONE)
            AgentFeedItem(
                id = m.messageId,
                type = type,
                text = m.text,
                timestamp = m.timestampLabel
            )
        }
        AgentRuntimeState.replaceFeed(feedItems)
        AgentRuntimeState.setMissionSteps(emptyList())
        return session
    }

    /**
     * Phase 2: Persists a user-visible message into `chat_messages` AND updates the per-chat compressed memory file.
     */
    suspend fun recordChatMessage(chatId: Long, type: FeedItemType, text: String) {
        val clean = text.trim()
        if (clean.isEmpty()) return
        val resolvedChatId = if (chatId > 0L) chatId else ensureActiveChatSession(
            if (type == FeedItemType.USER_TEXT || type == FeedItemType.USER_VOICE) clean else ""
        )
        val stamp = timeFormat.format(Date())
        val now = System.currentTimeMillis()
        dao.insertChatMessage(
            ChatMessageEntity(
                chatId = resolvedChatId,
                role = type.name,
                text = clean,
                timestampLabel = stamp,
                createdAtMs = now
            )
        )
        // Auto-title chat on first user message
        if (type == FeedItemType.USER_TEXT || type == FeedItemType.USER_VOICE) {
            val session = dao.getChatSession(resolvedChatId)
            if (session != null && (session.title == "नई चैट" || session.title == "New Chat")) {
                val newTitle = clean.take(36)
                dao.updateChatTitle(resolvedChatId, newTitle, now)
                if (AgentRuntimeState.activeChatId.value == resolvedChatId) {
                    AgentRuntimeState.setActiveChat(resolvedChatId, newTitle)
                }
            }
        }
        // Update isolated per-chat compressed memory (skip noisy system alerts)
        if (type != FeedItemType.SYSTEM_ALERT) {
            val roleTag = when (type) {
                FeedItemType.USER_TEXT, FeedItemType.USER_VOICE -> "USER"
                FeedItemType.AI_REPLY -> "GK"
                FeedItemType.ACTION_MILESTONE -> "ACTION"
                FeedItemType.SYSTEM_ALERT -> "ALERT"
            }
            appendToChatCompressedMemory(resolvedChatId, roleTag, clean)
        }
    }

    private suspend fun appendToChatCompressedMemory(chatId: Long, roleTag: String, text: String) {
        if (chatId <= 0L) return
        val stamp = timeFormat.format(Date())
        val line = "[$stamp] $roleTag: ${text.take(180)}"
        val existing = dao.getChatSession(chatId)?.compressedMemory.orEmpty()
        val lines = existing.lines().filter { it.isNotBlank() }.toMutableList()
        lines.add(line)
        val compacted = lines.takeLast(16).joinToString("\n").takeLast(MAX_CHAT_MEMORY_CHARS)
        dao.updateChatCompressedMemory(chatId, compacted, System.currentTimeMillis())
        synchronized(this) {
            try {
                chatMemoryFile(chatId).writeText(compacted, Charsets.UTF_8)
            } catch (_: Throwable) {
            }
        }
    }

    suspend fun deleteChat(chatId: Long) {
        dao.deleteChatSession(chatId)
        synchronized(this) {
            try {
                chatMemoryFile(chatId).delete()
            } catch (_: Throwable) {
            }
        }
        if (AgentRuntimeState.activeChatId.value == chatId) {
            resetToFreshNewChat()
        }
    }

    /**
     * Layer 1: Save or update a permanent User Profile fact (shared across ALL chats).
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
        syncProfileMemoryFile()
    }

    private suspend fun syncProfileMemoryFile() {
        val facts = dao.getTopFacts(limit = 30)
        val doc = facts.joinToString("\n") { "- [${it.category}] ${it.factKey}: ${it.factValue}" }
        synchronized(this) {
            profileMemoryFile.writeText(doc, Charsets.UTF_8)
            _memoryText.value = readMemoryText()
        }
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
     * Layer 3: Persists the last 6 verbatim turns scoped strictly to `chatId` (or `queueId` for schedules).
     */
    suspend fun appendTurnAndCompact(queueId: Long, role: String, text: String, chatId: Long = 0L) {
        val clean = text.trim()
        if (clean.isEmpty()) return
        val sessionKey = when {
            queueId > 0L -> "queue_$queueId"
            chatId > 0L -> "chat_$chatId"
            else -> "manual_global"
        }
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
        resetCount: Int = 0,
        chatId: Long = 0L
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
            _memoryText.value = readMemoryText()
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
        if (chatId > 0L) {
            appendToChatCompressedMemory(chatId, "MEMORY", "$stepSummary -> $nextAction")
        }
        appendTurnAndCompact(queueId, "MEMORY", "$stepSummary -> $nextAction", chatId)
    }

    /**
     * Phase 2 Split Memory Bootstrap:
     * - For a FRESH NEW CHAT (`isFreshNewChat == true` and `!isReconnect`):
     *   Sends ONLY User Profile Memory (`user_memory_facts`) so old chats/tasks NEVER hijack the new chat!
     * - For RESUMING AN OLD CHAT (`chatId > 0` with existing memory) or a 9.5m RECONNECT:
     *   Sends User Profile Memory + THAT specific chat's compressed memory + recent turns (and active mission if scheduled/reconnect).
     */
    suspend fun buildContextBootstrapBlock(
        queueId: Long,
        isReconnect: Boolean,
        activeGoal: String,
        lastAction: String,
        chatId: Long = 0L,
        isFreshNewChat: Boolean = false
    ): String {
        val facts = dao.getTopFacts(limit = 15)

        // Fresh New Chat: ONLY send User Profile Memory! Zero leakage from previous chats.
        if (isFreshNewChat && !isReconnect && queueId == 0L) {
            if (facts.isEmpty()) return ""
            return buildString {
                appendLine("=== लेयर 1: कोर यूज़र प्रोफ़ाइल मेमोरी (नई चैट) ===")
                appendLine(facts.joinToString("\n") { "- ${it.factKey}: ${it.factValue}" }.take(900))
                appendLine("यह एक बिल्कुल नई चैट है। लेयर 2 (पिछली चैट) खाली है—किसी पुराने अधूरे काम पर मत जाओ, सिर्फ़ यूज़र के नए निर्देश पर काम करो।")
            }.take(MAX_BOOTSTRAP_CHARS)
        }

        val chatSession = if (chatId > 0L) dao.getChatSession(chatId) else null
        val sessionKey = when {
            queueId > 0L -> "queue_$queueId"
            chatId > 0L -> "chat_$chatId"
            else -> "manual_global"
        }
        val summary = dao.getSessionSummary(sessionKey)
        val mission = if (queueId > 0L || isReconnect) {
            dao.getActiveMission(queueId)
        } else {
            null
        }
        val steps = if (mission != null) dao.getStepsForMission(mission.missionId) else emptyList()
        if (mission != null && steps.isNotEmpty()) {
            publishMissionStepsToUi(mission.missionId)
        }

        val hasChatMemory = !chatSession?.compressedMemory.isNullOrBlank()
        val hasAnyMemory = facts.isNotEmpty() || hasChatMemory || mission != null || summary != null ||
            (isReconnect && activeGoal.isNotBlank())
        if (!hasAnyMemory) return ""

        val block = buildString {
            appendLine(
                if (isReconnect) "=== सेशन ऑटो-रिज़्यूम मेमोरी (Zero-Amnesia) ==="
                else "=== चैट और प्रोफ़ाइल मेमोरी (${chatSession?.title ?: "सक्रिय चैट"}) ==="
            )
            if (facts.isNotEmpty()) {
                appendLine("[लेयर 1: कोर यूज़र प्रोफ़ाइल मेमोरी]")
                appendLine(facts.joinToString("\n") { "- ${it.factKey}: ${it.factValue}" }.take(600))
            }
            if (hasChatMemory) {
                appendLine("[लेयर 2: सिर्फ़ इसी चैट की वर्किंग मेमोरी]")
                appendLine(chatSession!!.compressedMemory.takeLast(900))
            }
            if (mission != null || (isReconnect && activeGoal.isNotBlank())) {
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
                    }.take(700)
                    appendLine(checklist)
                }
            }
            if (summary != null && !hasChatMemory) {
                if (summary.rollingSummary.isNotBlank()) {
                    appendLine("[पिछला सार]")
                    appendLine(summary.rollingSummary.takeLast(450))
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
                    appendLine(turns.takeLast(6).joinToString("\n").takeLast(550))
                }
            }
            appendLine("कृपया इसी चैट के संदर्भ को याद रखते हुए काम आगे बढ़ाएँ।")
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
            if (memoryFile.exists()) memoryFile.delete()
            if (profileMemoryFile.exists()) profileMemoryFile.delete()
            context.filesDir.listFiles { f -> f.name.startsWith("chat_") && f.name.endsWith("_memory.txt") }
                ?.forEach { it.delete() }
            _memoryText.value = EMPTY_PLACEHOLDER
        }
        dao.clearAllMemory()
        dao.clearAllFacts()
        dao.clearAllMissions()
        dao.clearAllSessionSummaries()
        dao.clearAllChatSessions()
        resetToFreshNewChat()
    }

    companion object {
        private const val MAX_VERBATIM_TURNS = 6
        private const val MAX_COMPACTED_BULLETS = 24
        private const val MAX_ROLLING_SUMMARY_CHARS = 1500
        private const val MAX_CHAT_MEMORY_CHARS = 1600
        private const val MAX_BOOTSTRAP_CHARS = 2500
        const val EMPTY_PLACEHOLDER = "अभी कोई मेमोरी लॉग नहीं है।"
    }
}
