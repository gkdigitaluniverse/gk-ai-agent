package com.gkhackter.aiagent.voice

import com.gkhackter.aiagent.service.EnqueueOutcome
import com.gkhackter.aiagent.service.NonPreemptiveFifoQueueEngine
import com.gkhackter.aiagent.service.QueueClock

/**
 * Low-latency visual state for the Voice Companion front-end.
 */
enum class VoiceCompanionMode {
    IDLE,
    LISTENING,
    THINKING,
    SPEAKING,
    BARGED_IN
}

/**
 * Execution tier assigned when dispatching a heavy phone task asynchronously.
 */
enum class VoiceDispatchTier {
    INSTANT_VOICE_ONLY,
    TIER_0_FAST_SCRIPT,
    TIER_1_ACCESSIBILITY,
    TIER_2_HEAVY_MULTI_APP
}

/**
 * Summary row displayed in the Voice Companion UI for queued background tasks.
 */
data class DispatchedVoiceTask(
    val enqueueSeq: Long,
    val taskKey: String,
    val utterance: String,
    val tier: VoiceDispatchTier,
    val accepted: Boolean,
    val statusLabel: String
)

/**
 * Immutable UI state rendered by `VoiceCompanionScreen`.
 */
data class VoiceCompanionUiState(
    val mode: VoiceCompanionMode = VoiceCompanionMode.IDLE,
    val liveTranscript: String = "",
    val activeProviderLabel: String = "CPU",
    val isSocketHealthy: Boolean = true,
    val dispatchedTasks: List<DispatchedVoiceTask> = emptyList(),
    val lastInstantReply: String? = null
)

/**
 * Result returned by [VoiceCompanionDispatcher.handleUtterance].
 */
data class VoiceDispatchOutcome(
    val tier: VoiceDispatchTier,
    val handledOnVoiceThread: Boolean,
    val enqueueOutcome: EnqueueOutcome? = null,
    val instantReplyText: String? = null
)

/**
 * Phase 6 — Step 57: Voice Companion Async FIFO Dispatcher.
 *
 * Keeps Gemini Live Voice strictly a low-latency conversational front-end by routing
 * heavy multi-step phone actions asynchronously into [NonPreemptiveFifoQueueEngine]
 * across Tier 0–2 execution lanes.
 */
class VoiceCompanionDispatcher(
    private val queueEngine: NonPreemptiveFifoQueueEngine,
    private val clock: QueueClock = QueueClock { System.currentTimeMillis() }
) {
    private val history = mutableListOf<DispatchedVoiceTask>()

    var mode: VoiceCompanionMode = VoiceCompanionMode.IDLE
        private set

    fun classifyTier(utterance: String): VoiceDispatchTier {
        val text = utterance.trim().lowercase()
        if (text.isBlank()) return VoiceDispatchTier.INSTANT_VOICE_ONLY

        if (text.contains("run script") || text.contains("स्क्रिप्ट")) {
            return VoiceDispatchTier.TIER_0_FAST_SCRIPT
        }

        val heavyMultiAppKeywords = listOf(
            "compare", "research", "download", "backup", "upload", "sync all",
            "build", "export", "report", "multiple", "across apps", "तुलना", "रिपोर्ट"
        )
        if (heavyMultiAppKeywords.any { text.contains(it) }) {
            return VoiceDispatchTier.TIER_2_HEAVY_MULTI_APP
        }

        val accessibilityKeywords = listOf(
            "open ", "tap ", "click ", "scroll", "type ", "send ", "message ",
            "search ", "settings", "toggle", "खोलो", "भेजो", "सर्च"
        )
        if (accessibilityKeywords.any { text.contains(it) }) {
            return VoiceDispatchTier.TIER_1_ACCESSIBILITY
        }

        val scriptKeywords = listOf(
            "script", "schedule", "timer", "remind", "note ", "नोट"
        )
        if (scriptKeywords.any { text.contains(it) }) {
            return VoiceDispatchTier.TIER_0_FAST_SCRIPT
        }

        return VoiceDispatchTier.INSTANT_VOICE_ONLY
    }

    suspend fun handleUtterance(utterance: String, taskKeyPrefix: String = "voice"): VoiceDispatchOutcome {
        val cleaned = utterance.trim()
        val tier = classifyTier(cleaned)

        if (tier == VoiceDispatchTier.INSTANT_VOICE_ONLY) {
            mode = VoiceCompanionMode.SPEAKING
            return VoiceDispatchOutcome(
                tier = tier,
                handledOnVoiceThread = true,
                enqueueOutcome = null,
                instantReplyText = "Answering live: $cleaned"
            )
        }

        // Dispatch heavy work asynchronously to Tier 0-2 FIFO queue without blocking voice session
        val now = clock.nowMs()
        val taskKey = "${taskKeyPrefix}_${tier.name.lowercase()}_${cleaned.hashCode().toUInt()}"
        val payloadJson = """{"source":"voice","tier":"${tier.name}","utterance":"${escapeJson(cleaned)}"}"""
        val outcome = queueEngine.enqueue(
            taskKey = taskKey,
            triggerAtEpochMs = now,
            payloadJson = payloadJson,
            deduplicateActiveKey = true
        )

        val record = DispatchedVoiceTask(
            enqueueSeq = outcome.enqueueSeq,
            taskKey = taskKey,
            utterance = cleaned,
            tier = tier,
            accepted = outcome.accepted,
            statusLabel = if (outcome.accepted) "QUEUED" else outcome.reason
        )
        history.add(0, record)
        if (history.size > MAX_UI_HISTORY) {
            history.removeAt(history.lastIndex)
        }
        mode = VoiceCompanionMode.LISTENING

        return VoiceDispatchOutcome(
            tier = tier,
            handledOnVoiceThread = false,
            enqueueOutcome = outcome,
            instantReplyText = null
        )
    }

    fun onBargeIn() {
        mode = VoiceCompanionMode.BARGED_IN
    }

    fun snapshot(
        liveTranscript: String = "",
        activeProviderLabel: String = "CPU",
        isSocketHealthy: Boolean = true,
        lastInstantReply: String? = null
    ): VoiceCompanionUiState {
        return VoiceCompanionUiState(
            mode = mode,
            liveTranscript = liveTranscript,
            activeProviderLabel = activeProviderLabel,
            isSocketHealthy = isSocketHealthy,
            dispatchedTasks = history.toList(),
            lastInstantReply = lastInstantReply
        )
    }

    private fun escapeJson(raw: String): String {
        return raw
            .replace("\\", "\\\\")
            .replace("\"", "\\\"")
            .replace("\n", "\\n")
    }

    companion object {
        const val MAX_UI_HISTORY: Int = 20
    }
}
