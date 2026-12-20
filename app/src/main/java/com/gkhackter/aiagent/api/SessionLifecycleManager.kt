package com.gkhackter.aiagent.api

import com.gkhackter.aiagent.data.MemoryLogger
import com.gkhackter.aiagent.security.SecurePreferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 5-Step Zero-Amnesia Auto-Resume Lifecycle Manager:
 * - Initial connect (resetCount == 0): does NOT spam a fake resume prompt — stays clean and responsive.
 * - Tracks the user's ACTUAL latest voice/text command in `activeGoal` + `lastAction` so if a
 *   9m30s limit reset or GoAway happens, memory.txt restores the EXACT ongoing task without amnesia.
 * - Prevents tight 5-second reconnect loops with backoff + single-flight reconnect guard.
 */
class SessionLifecycleManager(
    private val scope: CoroutineScope,
    private val prefs: SecurePreferences,
    private val failover: ModelFailoverManager,
    private val memoryLogger: MemoryLogger,
    private val liveClient: GeminiLiveClient,
    private val onRequestFreshScreenshot: () -> Unit
) {
    private var resetTimerJob: Job? = null
    private var reconnectJob: Job? = null
    private var lastResumptionHandle: String? = null
    @Volatile
    private var activeGoal: String = ""
    @Volatile
    private var lastAction: String = "प्रारंभ"
    @Volatile
    private var resetCount: Int = 0
    @Volatile
    private var consecutiveErrors: Int = 0
    @Volatile
    private var isRunning: Boolean = false
    private val isReconnecting = AtomicBoolean(false)

    fun startSession(mainGoal: String, systemInstruction: String) {
        activeGoal = mainGoal
        lastAction = "नया सत्र प्रारंभ"
        resetCount = 0
        consecutiveErrors = 0
        isRunning = true
        isReconnecting.set(false)
        openConnection(systemInstruction, useResumptionHandle = false)
        scheduleProactiveReset(systemInstruction)
    }

    /** Records the user's real voice or text instruction so reconnects NEVER forget the ongoing task. */
    fun recordUserGoal(goalText: String) {
        val clean = goalText.trim()
        if (clean.isNotEmpty()) {
            activeGoal = clean
            lastAction = "यूज़र कमांड: ${clean.take(120)}"
        }
    }

    fun recordActionMilestone(actionSummary: String) {
        val clean = actionSummary.trim()
        if (clean.isNotEmpty()) {
            lastAction = clean.take(160)
        }
    }

    fun onResumptionHandleUpdated(handle: String) {
        lastResumptionHandle = handle
    }

    fun onSetupComplete() {
        consecutiveErrors = 0
        isReconnecting.set(false)
        // ONLY inject memory.txt resume prompt on an actual reconnect/limit reset (resetCount > 0)!
        if (resetCount > 0 && activeGoal.isNotBlank()) {
            val resumePrompt = memoryLogger.buildSessionResumePrompt(activeGoal, lastAction)
            liveClient.sendTextInstruction(resumePrompt)
        }
        onRequestFreshScreenshot()
    }

    fun onGoAwayReceived(systemInstruction: String) {
        if (!isRunning) return
        scheduleReconnect(
            systemInstruction = systemInstruction,
            isPoisoned1011 = false,
            tryHandle = true,
            delayMs = 500L
        )
    }

    fun onConnectionError(code: Int, isPoisoned1011: Boolean, systemInstruction: String) {
        if (!isRunning) return
        val currentModel = failover.selectLiveModel()
        if (code == 429 || code == 1007 || code == 1008 || isPoisoned1011) {
            failover.markModelRateLimitedOrFailed(currentModel)
        }
        consecutiveErrors += 1
        // Exponential backoff prevents tight reset loops
        val backoffMs = when {
            consecutiveErrors <= 1 -> 2_000L
            consecutiveErrors == 2 -> 4_000L
            else -> 8_000L
        }
        scheduleReconnect(
            systemInstruction = systemInstruction,
            isPoisoned1011 = true,
            tryHandle = false,
            delayMs = backoffMs
        )
    }

    fun stopSession() {
        isRunning = false
        isReconnecting.set(false)
        resetTimerJob?.cancel()
        resetTimerJob = null
        reconnectJob?.cancel()
        reconnectJob = null
        lastResumptionHandle = null
        liveClient.closeCleanly()
    }

    fun getResetCount(): Int = resetCount

    private fun scheduleProactiveReset(systemInstruction: String) {
        resetTimerJob?.cancel()
        resetTimerJob = scope.launch {
            while (isRunning) {
                delay(PROACTIVE_RESET_MS)
                if (isRunning) {
                    // Scheduled 9m30s limit reset discards handle and resumes cleanly with memory.txt
                    scheduleReconnect(
                        systemInstruction = systemInstruction,
                        isPoisoned1011 = false,
                        tryHandle = false,
                        delayMs = 200L
                    )
                }
            }
        }
    }

    private fun scheduleReconnect(
        systemInstruction: String,
        isPoisoned1011: Boolean,
        tryHandle: Boolean,
        delayMs: Long
    ) {
        if (!isRunning) return
        if (!isReconnecting.compareAndSet(false, true)) return
        reconnectJob?.cancel()
        reconnectJob = scope.launch {
            try {
                if (delayMs > 0L) delay(delayMs)
                if (!isRunning) return@launch
                resetCount += 1
                liveClient.closeCleanly()
                if (isPoisoned1011 || !tryHandle) {
                    lastResumptionHandle = null
                }
                openConnection(systemInstruction, useResumptionHandle = tryHandle && !isPoisoned1011)
            } finally {
                isReconnecting.set(false)
            }
        }
    }

    private fun openConnection(systemInstruction: String, useResumptionHandle: Boolean) {
        val apiKey = prefs.geminiApiKey
        if (apiKey.isBlank()) return
        val modelId = failover.selectLiveModel()
        val handle = if (useResumptionHandle) lastResumptionHandle else null
        liveClient.connect(
            apiKey = apiKey,
            modelId = modelId,
            systemInstruction = systemInstruction,
            resumptionHandle = handle
        )
    }

    companion object {
        // 9 minutes 30 seconds proactive reset (safely below 10-minute WebSocket limit)
        const val PROACTIVE_RESET_MS = 9 * 60 * 1000L + 30 * 1000L
    }
}
