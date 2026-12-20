package com.gkhackter.aiagent.controller

import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import com.gkhackter.aiagent.agent.AgentRuntimeState
import com.gkhackter.aiagent.agent.FeedItemType
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Hands-Free "जय श्री राम" (Jai Shri Ram) Background Wake-Word Controller (GK v4.3):
 * - Listens with low-power on-device SpeechRecognizer while no Live Gemini session is active.
 * - Automatically pauses during active Live sessions so FullDuplexAudioEngine has exclusive mic access.
 * - Lock-State Aware:
 *   * If device is UNLOCKED: immediately triggers onWakeTriggered(commandAfterWake).
 *   * If device is LOCKED: speaks a polite Hindi prompt via HumanAlertSpeaker asking the user to unlock,
 *     and registers a one-shot ACTION_USER_PRESENT receiver to start immediately upon unlock.
 */
class WakeWordController(
    private val context: Context,
    private val alertSpeaker: HumanAlertSpeaker,
    private val onWakeTriggered: (trailingCommand: String) -> Unit
) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val isEnabled = AtomicBoolean(false)
    private var speechRecognizer: SpeechRecognizer? = null
    private var pendingCommandAfterUnlock: String? = null
    private var unlockReceiver: BroadcastReceiver? = null

    fun start() {
        if (!isEnabled.compareAndSet(false, true)) return
        mainHandler.post { startListeningInternal() }
    }

    fun stop() {
        isEnabled.set(false)
        pendingCommandAfterUnlock = null
        mainHandler.removeCallbacksAndMessages(null)
        unregisterUnlockReceiver()
        mainHandler.post { destroyRecognizer() }
    }

    fun pauseForLiveSession() {
        mainHandler.removeCallbacksAndMessages(null)
        mainHandler.post { destroyRecognizer() }
    }

    fun resumeAfterLiveSession() {
        if (isEnabled.get()) {
            mainHandler.postDelayed({ startListeningInternal() }, 800L)
        }
    }

    private fun startListeningInternal() {
        if (!isEnabled.get() || AgentRuntimeState.isSessionActive.value) return
        if (!SpeechRecognizer.isRecognitionAvailable(context)) return

        destroyRecognizer()
        try {
            val recognizer = SpeechRecognizer.createSpeechRecognizer(context)
            recognizer.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {}
                override fun onBeginningOfSpeech() {}
                override fun onRmsChanged(rmsdB: Float) {}
                override fun onBufferReceived(buffer: ByteArray?) {}
                override fun onEndOfSpeech() {}

                override fun onError(error: Int) {
                    val backoff = if (error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY) 1_500L else 700L
                    scheduleRestart(backoff)
                }

                override fun onResults(results: Bundle?) {
                    val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION).orEmpty()
                    if (handleSpokenCandidates(matches)) return
                    scheduleRestart(400L)
                }

                override fun onPartialResults(partialResults: Bundle?) {
                    val matches = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION).orEmpty()
                    handleSpokenCandidates(matches)
                }

                override fun onEvent(eventType: Int, params: Bundle?) {}
            })

            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, "hi-IN")
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 4)
            }
            speechRecognizer = recognizer
            recognizer.startListening(intent)
        } catch (_: Throwable) {
            scheduleRestart(2_000L)
        }
    }

    private fun handleSpokenCandidates(candidates: List<String>): Boolean {
        for (raw in candidates) {
            if (matchesWakePhrase(raw)) {
                val trailing = extractCommandAfterWake(raw)
                destroyRecognizer()
                handleWakeDetected(trailing)
                return true
            }
        }
        return false
    }

    private fun handleWakeDetected(trailingCommand: String) {
        val km = context.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
        val isLocked = km?.isKeyguardLocked == true
        if (!isLocked) {
            AgentRuntimeState.addFeedItem(
                FeedItemType.ACTION_MILESTONE,
                "🙏 \"जय श्री राम\" सुना गया — GK तुरंत लाइव शुरू!"
            )
            onWakeTriggered(trailingCommand)
        } else {
            pendingCommandAfterUnlock = trailingCommand
            AgentRuntimeState.addFeedItem(
                FeedItemType.SYSTEM_ALERT,
                "🔒 \"जय श्री राम\" सुना गया, लेकिन फ़ोन लॉक है — अनलॉक करते ही GK शुरू होगा।"
            )
            alertSpeaker.speak("जय श्री राम। फ़ोन लॉक है — कृपया पहले फ़ोन अनलॉक कर दें, मैं तुरंत काम शुरू कर दूँगा।")
            registerUnlockReceiver()
        }
    }

    private fun registerUnlockReceiver() {
        unregisterUnlockReceiver()
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                if (intent?.action == Intent.ACTION_USER_PRESENT) {
                    val cmd = pendingCommandAfterUnlock ?: ""
                    pendingCommandAfterUnlock = null
                    unregisterUnlockReceiver()
                    AgentRuntimeState.addFeedItem(
                        FeedItemType.ACTION_MILESTONE,
                        "🔓 फ़ोन अनलॉक हुआ — \"जय श्री राम\" कमांड तुरंत शुरू!"
                    )
                    onWakeTriggered(cmd)
                }
            }
        }
        unlockReceiver = receiver
        try {
            context.registerReceiver(receiver, IntentFilter(Intent.ACTION_USER_PRESENT))
        } catch (_: Throwable) {
        }
    }

    private fun unregisterUnlockReceiver() {
        val r = unlockReceiver ?: return
        unlockReceiver = null
        try {
            context.unregisterReceiver(r)
        } catch (_: Throwable) {
        }
    }

    private fun scheduleRestart(delayMs: Long) {
        if (!isEnabled.get() || AgentRuntimeState.isSessionActive.value) return
        mainHandler.removeCallbacksAndMessages(null)
        mainHandler.postDelayed({ startListeningInternal() }, delayMs)
    }

    private fun destroyRecognizer() {
        try {
            speechRecognizer?.cancel()
            speechRecognizer?.destroy()
        } catch (_: Throwable) {
        }
        speechRecognizer = null
    }

    companion object {
        private val WAKE_PATTERNS = listOf(
            "जय श्री राम",
            "जय श्रीराम",
            "जय सिया राम",
            "जय सियाराम",
            "जय सीताराम",
            "jai shri ram",
            "jai shree ram",
            "jay shri ram",
            "jay shree ram",
            "jai sri ram",
            "jay sri ram",
            "jai siya ram",
            "jay siya ram"
        )

        fun matchesWakePhrase(spokenText: String): Boolean {
            val normalized = spokenText.trim().lowercase().replace(Regex("\\s+"), " ")
            if (normalized.isEmpty()) return false
            return WAKE_PATTERNS.any { normalized.contains(it) }
        }

        fun extractCommandAfterWake(spokenText: String): String {
            val normalized = spokenText.trim().replace(Regex("\\s+"), " ")
            val lower = normalized.lowercase()
            for (pattern in WAKE_PATTERNS) {
                val idx = lower.indexOf(pattern)
                if (idx >= 0) {
                    return normalized.substring((idx + pattern.length).coerceAtMost(normalized.length)).trim()
                }
            }
            return ""
        }
    }
}
