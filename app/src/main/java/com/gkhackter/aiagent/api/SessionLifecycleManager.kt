package com.gkhackter.aiagent.api

import com.gkhackter.aiagent.data.MemoryLogger
import com.gkhackter.aiagent.security.SecurePreferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * 5-Step Zero-Amnesia Auto-Resume Lifecycle Manager:
 * 1. Clean Close old WebSocket (avoids 120s idle 1008 leak)
 * 2. Screenshot buffer GC
 * 3. Fresh Handshake (discards poisoned sessionResumption handle on 1011 or 9m30s scheduled reset)
 * 4. Memory Injection (Main Goal + memory.txt summary + last action)
 * 5. Fresh Compressed Screenshot frame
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
    private var lastResumptionHandle: String? = null
    private var activeGoal: String = ""
    private var lastAction: String = "प्रारंभ"
    private var resetCount: Int = 0
    private var isRunning: Boolean = false

    fun startSession(mainGoal: String, systemInstruction: String) {
        activeGoal = mainGoal
        lastAction = "नया सत्र प्रारंभ"
        resetCount = 0
        isRunning = true
        openConnection(systemInstruction, useResumptionHandle = false)
        scheduleProactiveReset(systemInstruction)
    }

    fun onResumptionHandleUpdated(handle: String) {
        lastResumptionHandle = handle
    }

    fun onSetupComplete() {
        val resumePrompt = memoryLogger.buildSessionResumePrompt(activeGoal, lastAction)
        liveClient.sendTextInstruction(resumePrompt)
        onRequestFreshScreenshot()
    }

    fun onGoAwayReceived(systemInstruction: String) {
        if (!isRunning) return
        performAutoResumeCycle(
            systemInstruction = systemInstruction,
            isPoisoned1011 = false,
            tryHandle = true
        )
    }

    fun onConnectionError(code: Int, isPoisoned1011: Boolean, systemInstruction: String) {
        if (!isRunning) return
        val currentModel = failover.selectLiveModel()
        if (code == 429 || isPoisoned1011) {
            failover.markModelRateLimitedOrFailed(currentModel)
        }
        performAutoResumeCycle(
            systemInstruction = systemInstruction,
            isPoisoned1011 = true,
            tryHandle = false
        )
    }

    fun stopSession() {
        isRunning = false
        resetTimerJob?.cancel()
        resetTimerJob = null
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
                    // Scheduled 9m30s reset always discards handle and starts fresh + memory.txt
                    performAutoResumeCycle(
                        systemInstruction = systemInstruction,
                        isPoisoned1011 = false,
                        tryHandle = false
                    )
                }
            }
        }
    }

    private fun performAutoResumeCycle(
        systemInstruction: String,
        isPoisoned1011: Boolean,
        tryHandle: Boolean
    ) {
        resetCount += 1
        // Step 1: Clean Close
        liveClient.closeCleanly()
        // Step 2: Explicit hint to release old screenshot buffers
        if (isPoisoned1011 || !tryHandle) {
            lastResumptionHandle = null
        }
        // Step 3: Fresh handshake (Steps 4 & 5 trigger automatically in onSetupComplete)
        openConnection(systemInstruction, useResumptionHandle = tryHandle && !isPoisoned1011)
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
