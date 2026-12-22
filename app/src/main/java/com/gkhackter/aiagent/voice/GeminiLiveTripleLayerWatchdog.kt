package com.gkhackter.aiagent.voice

/**
 * Configuration for the Gemini Live WebSocket Triple-Layer Watchdog (Step 56).
 */
data class LiveSocketConfig(
    val audioInputMimeType: String = REQUIRED_AUDIO_MIME,
    val enableContextWindowCompression: Boolean = true,
    val pingIntervalMs: Long = DEFAULT_PING_INTERVAL_MS,
    val zombieTimeoutMs: Long = DEFAULT_ZOMBIE_TIMEOUT_MS,
    val proactiveRotationMs: Long = DEFAULT_PROACTIVE_ROTATION_MS,
    val coldFallbackMaxTurns: Int = DEFAULT_COLD_SUMMARY_TURNS
) {
    companion object {
        const val REQUIRED_AUDIO_MIME: String = "audio/pcm;rate=16000"
        const val DEFAULT_PING_INTERVAL_MS: Long = 15_000L
        const val DEFAULT_ZOMBIE_TIMEOUT_MS: Long = 45_000L
        const val DEFAULT_PROACTIVE_ROTATION_MS: Long = 510_000L // 8.5 minutes
        const val DEFAULT_COLD_SUMMARY_TURNS: Int = 5
    }
}

data class LiveTurnRecord(
    val role: String,
    val text: String,
    val timestampMs: Long
)

enum class LiveWatchdogAction {
    NONE,
    SEND_PING,
    PROACTIVE_ROTATE_WITH_RESUMPTION,
    RECONNECT_ZOMBIE_TIMEOUT,
    COLD_RECONNECT_WITH_5_TURN_SUMMARY
}

data class LiveWatchdogDecision(
    val action: LiveWatchdogAction,
    val resumptionHandle: String? = null,
    val coldSummaryPrompt: String? = null,
    val reason: String
)

/**
 * Phase 6 — Step 56: Gemini Live WebSocket Triple-Layer Watchdog.
 *
 * - Layer 1: 15-second keepalive ping + 45-second zombie-socket timeout reconnect.
 * - Layer 2: Proactive 8.5-minute (510 s) `sessionResumption` rotation before server 10-min cutoff.
 * - Layer 3: Cold 5-turn summary reconnect fallback on fatal close codes `1007`, `1008`, `1011`.
 * - Enforces `audio/pcm;rate=16000` input MIME and `contextWindowCompression` in setup JSON.
 */
class GeminiLiveTripleLayerWatchdog(
    val config: LiveSocketConfig = LiveSocketConfig()
) {
    private val recentTurns = ArrayDeque<LiveTurnRecord>()
    private var isConnected: Boolean = false
    private var sessionStartedMs: Long = 0L
    private var lastInboundActivityMs: Long = 0L
    private var lastPingSentMs: Long = 0L
    private var latestResumptionHandle: String? = null

    fun onConnected(nowMs: Long) {
        isConnected = true
        sessionStartedMs = nowMs
        lastInboundActivityMs = nowMs
        lastPingSentMs = nowMs
    }

    fun onInboundActivity(nowMs: Long) {
        lastInboundActivityMs = nowMs
    }

    fun onSessionResumptionHandle(handle: String?) {
        val cleaned = handle?.trim().orEmpty()
        if (cleaned.isNotEmpty()) {
            latestResumptionHandle = cleaned
        }
    }

    fun currentResumptionHandle(): String? = latestResumptionHandle

    fun recordTurn(role: String, text: String, timestampMs: Long) {
        val cleaned = text.trim()
        if (cleaned.isEmpty()) return
        if (recentTurns.size >= MAX_STORED_TURNS) {
            recentTurns.removeFirst()
        }
        recentTurns.addLast(LiveTurnRecord(role = role.trim(), text = cleaned, timestampMs = timestampMs))
    }

    fun buildSetupPayloadJson(
        modelName: String,
        resumptionHandle: String? = latestResumptionHandle,
        coldSummaryContext: String? = null
    ): String {
        val compressionBlock = if (config.enableContextWindowCompression) {
            ""","contextWindowCompression":{"slidingWindow":{}}"""
        } else {
            ""
        }
        val resumptionBlock = if (!resumptionHandle.isNullOrBlank()) {
            ""","sessionResumption":{"handle":"${escapeJson(resumptionHandle)}"}"""
        } else {
            ""","sessionResumption":{}"""
        }
        val summaryBlock = if (!coldSummaryContext.isNullOrBlank()) {
            ""","systemInstruction":{"parts":[{"text":"${escapeJson(coldSummaryContext)}"}]}"""
        } else {
            ""
        }
        return """{"setup":{"model":"${escapeJson(modelName)}"$compressionBlock$resumptionBlock$summaryBlock}}"""
    }

    fun buildAudioChunkPayloadJson(base64Pcm16: String): String {
        require(config.audioInputMimeType == LiveSocketConfig.REQUIRED_AUDIO_MIME) {
            "Gemini Live input MIME must be audio/pcm;rate=16000."
        }
        return """{"realtimeInput":{"mediaChunks":[{"mimeType":"${config.audioInputMimeType}","data":"${escapeJson(base64Pcm16)}"}]}}"""
    }

    /**
     * Evaluates Layer 1 (15s ping / 45s zombie timeout) and Layer 2 (8.5-min proactive rotation).
     */
    fun evaluateTick(nowMs: Long): LiveWatchdogDecision {
        if (!isConnected) {
            return LiveWatchdogDecision(
                action = LiveWatchdogAction.NONE,
                reason = "SOCKET_DISCONNECTED"
            )
        }

        // Layer 1A: 45-second zombie timeout
        val idleMs = nowMs - lastInboundActivityMs
        if (idleMs >= config.zombieTimeoutMs) {
            isConnected = false
            return LiveWatchdogDecision(
                action = LiveWatchdogAction.RECONNECT_ZOMBIE_TIMEOUT,
                resumptionHandle = latestResumptionHandle,
                coldSummaryPrompt = if (latestResumptionHandle == null) buildColdFiveTurnSummary() else null,
                reason = "ZOMBIE_TIMEOUT_${idleMs}MS"
            )
        }

        // Layer 2: Proactive 8.5-minute rotation before 10-minute session cap
        val sessionAgeMs = nowMs - sessionStartedMs
        if (sessionAgeMs >= config.proactiveRotationMs) {
            isConnected = false
            return LiveWatchdogDecision(
                action = LiveWatchdogAction.PROACTIVE_ROTATE_WITH_RESUMPTION,
                resumptionHandle = latestResumptionHandle,
                coldSummaryPrompt = if (latestResumptionHandle == null) buildColdFiveTurnSummary() else null,
                reason = "PROACTIVE_8_5_MIN_ROTATION"
            )
        }

        // Layer 1B: 15-second keepalive ping
        val sincePingMs = nowMs - lastPingSentMs
        if (sincePingMs >= config.pingIntervalMs) {
            lastPingSentMs = nowMs
            return LiveWatchdogDecision(
                action = LiveWatchdogAction.SEND_PING,
                reason = "KEEPALIVE_15S_PING"
            )
        }

        return LiveWatchdogDecision(
            action = LiveWatchdogAction.NONE,
            reason = "HEALTHY"
        )
    }

    /**
     * Layer 3: Handles WebSocket close codes. Fatal codes 1007, 1008, and 1011 drop the
     * stale resumption handle and rebuild context via a compact 5-turn cold summary.
     */
    fun onWebSocketClosed(closeCode: Int, closeReason: String = ""): LiveWatchdogDecision {
        isConnected = false
        return if (closeCode in COLD_FALLBACK_CLOSE_CODES) {
            latestResumptionHandle = null
            LiveWatchdogDecision(
                action = LiveWatchdogAction.COLD_RECONNECT_WITH_5_TURN_SUMMARY,
                resumptionHandle = null,
                coldSummaryPrompt = buildColdFiveTurnSummary(),
                reason = "COLD_FALLBACK_ON_$closeCode:${closeReason.ifBlank { "FATAL_WS_CLOSE" }}"
            )
        } else {
            LiveWatchdogDecision(
                action = LiveWatchdogAction.RECONNECT_ZOMBIE_TIMEOUT,
                resumptionHandle = latestResumptionHandle,
                coldSummaryPrompt = if (latestResumptionHandle == null) buildColdFiveTurnSummary() else null,
                reason = "TRANSIENT_WS_CLOSE_$closeCode"
            )
        }
    }

    fun buildColdFiveTurnSummary(): String {
        val tail = recentTurns.takeLast(config.coldFallbackMaxTurns)
        if (tail.isEmpty()) return "Resume live voice session cleanly."
        val formatted = tail.joinToString("\n") { "${it.role}: ${it.text}" }
        return "Session recovered cleanly. Recent ${tail.size} turns:\n$formatted"
    }

    private fun escapeJson(raw: String): String {
        return raw
            .replace("\\", "\\\\")
            .replace("\"", "\\\"")
            .replace("\n", "\\n")
            .replace("\r", "\\r")
    }

    companion object {
        const val MAX_STORED_TURNS: Int = 20
        val COLD_FALLBACK_CLOSE_CODES: Set<Int> = setOf(1007, 1008, 1011)
    }
}
