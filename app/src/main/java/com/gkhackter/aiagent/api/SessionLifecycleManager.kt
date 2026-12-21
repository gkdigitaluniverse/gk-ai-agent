package com.gkhackter.aiagent.api

import com.gkhackter.aiagent.agent.AgentRuntimeState
import com.gkhackter.aiagent.agent.FeedItemType
import com.gkhackter.aiagent.data.MemoryLogger
import com.gkhackter.aiagent.security.SecurePreferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean

/**
 * GK v5.0 Zero-Amnesia Auto-Resume Lifecycle Manager using Gear 3 (Live Voice Companion):
 * - Uses ThreeGearModelRouter.selectGear3LiveVoice() (gemini-4-live -> gemini-3.8-live -> ...).
 * - Multi-account ApiKeyPoolManager rotation on 429/401/403.
 * - Split Memory injection + proactive 9.5m seamless reconnect.
 */
class SessionLifecycleManager(
    private val scope: CoroutineScope,
    private val prefs: SecurePreferences,
    private val router: ThreeGearModelRouter,
    private val keyPool: ApiKeyPoolManager,
    private val memoryLogger: MemoryLogger,
    private val liveClient: GeminiLiveClient,
    private val onRequestFreshScreenshot: () -> Unit,
    private val onAllKeysExhausted: ((String) -> Unit)? = null
) {
    private var resetTimerJob: Job? = null
    private var reconnectJob: Job? = null
    private var lastResumptionHandle: String? = null

    @Volatile private var activeGoal: String = ""
    @Volatile private var lastAction: String = "प्रारंभ"
    @Volatile private var activeQueueId: Long = 0L
    @Volatile private var activeChatId: Long = 0L
    @Volatile private var isFreshNewChat: Boolean = false
    @Volatile private var allowTaskComplete: Boolean = false
    @Volatile private var currentModelId: String = ""
    @Volatile private var currentKeyId: String? = null
    @Volatile private var resetCount: Int = 0
    @Volatile private var consecutiveErrors: Int = 0
    @Volatile private var isRunning: Boolean = false
    private val isReconnecting = AtomicBoolean(false)

    fun startSession(
        mainGoal: String,
        systemInstruction: String,
        queueId: Long = 0L,
        allowTaskCompleteTool: Boolean = false,
        chatId: Long = 0L,
        freshNewChat: Boolean = false
    ) {
        activeGoal = mainGoal
        activeQueueId = queueId
        activeChatId = chatId
        isFreshNewChat = freshNewChat
        allowTaskComplete = allowTaskCompleteTool
        lastAction = "नया सत्र प्रारंभ"
        resetCount = 0
        consecutiveErrors = 0
        isRunning = true
        isReconnecting.set(false)
        openConnection(systemInstruction, useResumptionHandle = false)
        scheduleProactiveReset(systemInstruction)
    }

    fun updateActiveChatId(chatId: Long) {
        activeChatId = chatId
    }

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

    fun getCurrentModelId(): String = currentModelId

    fun onSetupComplete() {
        consecutiveErrors = 0
        isReconnecting.set(false)
        keyPool.markKeySuccess(currentKeyId)

        scope.launch(Dispatchers.IO) {
            val bootstrap = try {
                memoryLogger.buildContextBootstrapBlock(
                    queueId = activeQueueId,
                    isReconnect = resetCount > 0,
                    activeGoal = activeGoal,
                    lastAction = lastAction,
                    chatId = activeChatId,
                    isFreshNewChat = isFreshNewChat
                )
            } catch (_: Throwable) {
                ""
            }
            if (bootstrap.isNotBlank() && isRunning) {
                liveClient.sendTextInstruction(bootstrap)
            }
            onRequestFreshScreenshot()
        }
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

        if (code == 429 || code == 401 || code == 403) {
            keyPool.markKeyFailed(currentKeyId, code, "Live API $code")
            if (!keyPool.hasAnyUsableKey()) {
                onAllKeysExhausted?.invoke("सभी API Keys की auth/कोटा सीमा समाप्त हो गई है ($code)। कृपया Settings में Keys जाँचें।")
                return
            }
            AgentRuntimeState.addFeedItem(
                FeedItemType.SYSTEM_ALERT,
                "API Key कोटा/त्रुटि ($code) — अगले अकाउंट पर ऑटो-स्विच हो रहा है..."
            )
        }

        if (code == 429 || code == 1007 || code == 1008 || isPoisoned1011) {
            val failedModel = currentModelId.ifBlank { router.selectGear3LiveVoice() }
            router.markModelRateLimitedOrFailed(failedModel)
        }

        consecutiveErrors += 1
        val backoffMs = when {
            code == 429 || code == 401 || code == 403 -> 1_200L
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

    fun clearGoalState() {
        activeGoal = ""
        lastAction = "नई चैट"
        activeQueueId = 0L
        activeChatId = 0L
        isFreshNewChat = true
        lastResumptionHandle = null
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
                    scheduleReconnect(
                        systemInstruction = systemInstruction,
                        isPoisoned1011 = false,
                        tryHandle = !lastResumptionHandle.isNullOrBlank(),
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
        val selectedKey = keyPool.selectActiveKey()
        val apiKey = selectedKey?.apiKey ?: prefs.geminiApiKey
        if (apiKey.isBlank()) {
            onAllKeysExhausted?.invoke("कोई सक्रिय Gemini API Key नहीं मिली।")
            return
        }
        currentKeyId = selectedKey?.id
        val modelId = router.selectGear3LiveVoice()
        currentModelId = modelId
        AgentRuntimeState.setActiveModelAndGear(modelId, ModelGear.GEAR_3_LIVE_VOICE.label)
        val handle = if (useResumptionHandle) lastResumptionHandle else null
        liveClient.connect(
            apiKey = apiKey,
            modelId = modelId,
            systemInstruction = systemInstruction,
            resumptionHandle = handle,
            voiceName = prefs.selectedVoiceName,
            allowTaskCompleteTool = allowTaskComplete
        )
    }

    companion object {
        const val PROACTIVE_RESET_MS = 9 * 60 * 1000L + 30 * 1000L
    }
}
