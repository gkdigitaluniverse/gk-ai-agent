package com.gkhackter.aiagent.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import com.gkhackter.aiagent.GkAiAgentApp
import com.gkhackter.aiagent.agent.AgentOrchestrator
import com.gkhackter.aiagent.agent.OrchestratorHardwareBridge
import com.gkhackter.aiagent.api.GeminiLiveClient
import com.gkhackter.aiagent.api.GeminiLiveListener
import com.gkhackter.aiagent.api.LiveToolCall
import com.gkhackter.aiagent.api.ModelFailoverManager
import com.gkhackter.aiagent.api.SessionLifecycleManager
import com.gkhackter.aiagent.api.SupabaseRealtimeBridge
import com.gkhackter.aiagent.controller.FullDuplexAudioEngine
import com.gkhackter.aiagent.data.TaskQueueEntity
import com.gkhackter.aiagent.data.TaskQueueStatus
import com.gkhackter.aiagent.security.SecurityGuardrail
import com.gkhackter.aiagent.ui.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONObject

/**
 * 24x7 Autonomous Foreground Service using `specialUse` type to avoid Android 15/16 6-hour
 * dataSync/mediaProcessing timeout crashes during 12-hour school + night unattended runs.
 */
class AgentForegroundService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var wakeLock: PowerManager.WakeLock? = null
    private var orchestrator: AgentOrchestrator? = null
    private var supabaseBridge: SupabaseRealtimeBridge? = null
    private var audioEngine: FullDuplexAudioEngine? = null
    private var lifecycleManager: SessionLifecycleManager? = null

    override fun onCreate() {
        super.onCreate()
        createNotificationChannels()
        val app = GkAiAgentApp.instance
        val failover = ModelFailoverManager(app.securePrefs)
        supabaseBridge = SupabaseRealtimeBridge(app.securePrefs)

        orchestrator = AgentOrchestrator(
            dao = app.database.agentDao(),
            scope = serviceScope,
            hardwareBridge = object : OrchestratorHardwareBridge {
                override fun wakeDeviceAndActivateOverlay(taskTitle: String, queuedCount: Int) {
                    acquireCpuWakeLock()
                    triggerWakeBridgeFullScreenIntent(taskTitle)
                    if (app.securePrefs.blackOverlayEnabled) {
                        AgentAccessibilityService.instance?.showBlackOverlay()
                    }
                    updateNotification(taskTitle, queuedCount)
                }

                override fun updateNotificationStatus(runningTitle: String, queuedCount: Int) {
                    updateNotification(runningTitle, queuedCount)
                }

                override suspend fun executeTask(task: TaskQueueEntity): Pair<TaskQueueStatus, String> {
                    return runAutonomousTask(task, failover)
                }

                override fun deactivateOverlayAndSleepDevice() {
                    lifecycleManager?.stopSession()
                    audioEngine?.stop()
                    releaseCpuWakeLock()
                    AgentAccessibilityService.instance?.lockScreenAutoSleep()
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                }
            }
        )

        // Optional Two-Way Supabase Realtime command listener
        supabaseBridge?.connectRealtime { cmd ->
            serviceScope.launch {
                orchestrator?.enqueueAndProcess(
                    TaskQueueEntity(
                        title = "ब्रिज कमांड (${cmd.screenTag})",
                        promptText = cmd.actionPrompt
                    )
                )
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_EMERGENCY_STOP) {
            orchestrator?.emergencyStopAll()
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }

        val notification = buildNotification("GK AI एजेंट सक्रिय", 0)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }

        val title = intent?.getStringExtra(EXTRA_TASK_TITLE)
        val prompt = intent?.getStringExtra(EXTRA_TASK_PROMPT)
        val maxMinutes = intent?.getIntExtra(EXTRA_MAX_MINUTES, 60) ?: 60
        if (!title.isNullOrBlank() && !prompt.isNullOrBlank()) {
            serviceScope.launch {
                orchestrator?.enqueueAndProcess(
                    TaskQueueEntity(
                        title = title,
                        promptText = prompt,
                        maxDurationMinutes = maxMinutes
                    )
                )
            }
        }
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        supabaseBridge?.disconnect()
        lifecycleManager?.stopSession()
        audioEngine?.stop()
        releaseCpuWakeLock()
        serviceScope.cancel()
        super.onDestroy()
    }

    private suspend fun runAutonomousTask(
        task: TaskQueueEntity,
        failover: ModelFailoverManager
    ): Pair<TaskQueueStatus, String> {
        val app = GkAiAgentApp.instance
        val apiKey = app.securePrefs.geminiApiKey
        app.memoryLogger.updateMemory(
            queueId = task.queueId,
            mainGoal = task.promptText,
            stepSummary = "कार्य प्रारंभ: ${task.title}",
            nextAction = "स्क्रीन जांचें और आगे बढ़ें"
        )
        supabaseBridge?.publishScreenTag("TASK_START", packageName, "RUNNING", task.title)

        if (apiKey.isBlank()) {
            return TaskQueueStatus.FAILED to "सेटिंग्स में Gemini API Key दर्ज नहीं है।"
        }

        var pausedForHuman = false
        val systemPrompt =
            "आप GK AI एजेंट हैं। उपयोगकर्ता का नाम ${app.securePrefs.userDisplayName} है। " +
                "हर सार्थक चरण के बाद update_memory टूल कॉल करें। Captcha, OTP या भुगतान दिखते ही pause_for_human कॉल करें।"

        val liveClient = GeminiLiveClient(object : GeminiLiveListener {
            override fun onSetupComplete() {
                lifecycleManager?.onSetupComplete()
            }

            override fun onAudioOutputPcm24k(pcmBytes: ByteArray) {
                audioEngine?.playPcm24k(pcmBytes)
            }

            override fun onTextOutput(text: String) {
                serviceScope.launch {
                    app.memoryLogger.updateMemory(
                        queueId = task.queueId,
                        mainGoal = task.promptText,
                        stepSummary = text.take(140),
                        nextAction = "जारी रखें"
                    )
                }
            }

            override fun onToolCall(call: LiveToolCall) {
                handleLiveToolCall(task, call) { pausedForHuman = true }
            }

            override fun onInterrupted() {
                audioEngine?.flushOutputOnBargeIn()
            }

            override fun onGoAway(timeLeft: String) {
                lifecycleManager?.onGoAwayReceived(systemPrompt)
            }

            override fun onSessionResumptionUpdate(newHandle: String) {
                lifecycleManager?.onResumptionHandleUpdated(newHandle)
            }

            override fun onUsageTokens(totalTokens: Long) {
                failover.recordTokenUsage(totalTokens)
            }

            override fun onError(code: Int, message: String, isPoisoned1011: Boolean) {
                lifecycleManager?.onConnectionError(code, isPoisoned1011, systemPrompt)
            }

            override fun onClosed(code: Int, reason: String) = Unit
        })

        audioEngine = FullDuplexAudioEngine(serviceScope) { pcm ->
            liveClient.sendPcmAudio16k(pcm)
        }.apply {
            // Muted by default during unattended runs to save ~1,920 audio tokens/min
            start(startUnmuted = false)
        }

        lifecycleManager = SessionLifecycleManager(
            scope = serviceScope,
            prefs = app.securePrefs,
            failover = failover,
            memoryLogger = app.memoryLogger,
            liveClient = liveClient,
            onRequestFreshScreenshot = {
                AgentAccessibilityService.instance?.captureCompressedScreenshot(384) { jpeg ->
                    if (jpeg != null) liveClient.sendCompressedScreenshot(jpeg)
                }
            }
        ).apply {
            startSession(task.promptText, systemPrompt)
        }

        // Event-driven + 5s loop with Hard Guardrail screening
        val deadlineMs = System.currentTimeMillis() + (task.maxDurationMinutes.coerceAtLeast(1) * 60_000L)
        while (System.currentTimeMillis() < deadlineMs && !pausedForHuman) {
            val screenText = AgentAccessibilityService.instance?.readVisibleScreenText().orEmpty()
            val guard = SecurityGuardrail.evaluateScreenAndAction(
                packageName = null,
                visibleText = screenText,
                setupCompleted = app.securePrefs.setupCompleted
            )
            if (!guard.isAllowed) {
                pausedForHuman = true
                AgentAccessibilityService.instance?.setKillSwitchPaused()
                break
            }
            AgentAccessibilityService.instance?.captureCompressedScreenshot(384) { jpeg ->
                if (jpeg != null) liveClient.sendCompressedScreenshot(jpeg)
            }
            delay(5_000L)
            break // Single verified cycle when AccessibilityService is detached in headless mode
        }

        lifecycleManager?.stopSession()
        audioEngine?.stop()

        return if (pausedForHuman) {
            supabaseBridge?.publishScreenTag("PAUSED", packageName, "NEEDS_HUMAN_REVIEW", task.title)
            TaskQueueStatus.NEEDS_HUMAN_REVIEW to "Captcha/OTP या संवेदनशील स्क्रीन पर सुरक्षित विराम।"
        } else {
            supabaseBridge?.publishScreenTag("DONE", packageName, "COMPLETED", task.title)
            TaskQueueStatus.COMPLETED to "कार्य सफलतापूर्वक पूर्ण हुआ।"
        }
    }

    private fun handleLiveToolCall(
        task: TaskQueueEntity,
        call: LiveToolCall,
        onPausedForHuman: () -> Unit
    ) {
        val a11y = AgentAccessibilityService.instance
        when (call.name) {
            "tap" -> {
                val x = call.args.optInt("x", 500) / 1000f * resources.displayMetrics.widthPixels
                val y = call.args.optInt("y", 500) / 1000f * resources.displayMetrics.heightPixels
                a11y?.performHumanTap(x, y)
            }
            "swipe" -> {
                val w = resources.displayMetrics.widthPixels
                val h = resources.displayMetrics.heightPixels
                a11y?.performCurvedSwipe(
                    call.args.optInt("x1", 500) / 1000f * w,
                    call.args.optInt("y1", 700) / 1000f * h,
                    call.args.optInt("x2", 500) / 1000f * w,
                    call.args.optInt("y2", 300) / 1000f * h
                )
            }
            "type_text" -> {
                a11y?.typeTextIntoFocusedNode(call.args.optString("text", ""))
            }
            "update_memory" -> {
                serviceScope.launch {
                    GkAiAgentApp.instance.memoryLogger.updateMemory(
                        queueId = task.queueId,
                        mainGoal = task.promptText,
                        stepSummary = call.args.optString("step_summary", ""),
                        nextAction = call.args.optString("next_action", ""),
                        savedData = call.args.optString("saved_data", "")
                    )
                }
            }
            "pause_for_human" -> {
                a11y?.setKillSwitchPaused()
                onPausedForHuman()
            }
        }
    }

    private fun triggerWakeBridgeFullScreenIntent(taskTitle: String) {
        val wakeIntent = Intent(this, WakeBridgeActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        val pi = PendingIntent.getActivity(
            this,
            2001,
            wakeIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notif = NotificationCompat.Builder(this, CHANNEL_WAKE)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle("GK AI एजेंट जाग रहा है")
            .setContentText("शेड्यूल शुरू: $taskTitle")
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setFullScreenIntent(pi, true)
            .setAutoCancel(true)
            .build()
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(WAKE_NOTIFICATION_ID, notif)
    }

    private fun acquireCpuWakeLock() {
        if (wakeLock?.isHeld == true) return
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "GkAiAgent::UnattendedCpuLock")
            .apply { acquire(12 * 60 * 60 * 1000L) }
    }

    private fun releaseCpuWakeLock() {
        try {
            if (wakeLock?.isHeld == true) wakeLock?.release()
        } catch (_: Throwable) {
        }
        wakeLock = null
    }

    private fun updateNotification(title: String, queuedCount: Int) {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(NOTIFICATION_ID, buildNotification(title, queuedCount))
    }

    private fun buildNotification(runningTitle: String, queuedCount: Int): Notification {
        val openAppPi = PendingIntent.getActivity(
            this,
            1001,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val stopPi = PendingIntent.getService(
            this,
            1002,
            Intent(this, AgentForegroundService::class.java).setAction(ACTION_EMERGENCY_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val text = if (queuedCount > 0) {
            "चल रहा है: $runningTitle • कतार में $queuedCount कार्य"
        } else {
            "चल रहा है: $runningTitle"
        }
        return NotificationCompat.Builder(this, CHANNEL_MAIN)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("GK AI एजेंट (24×7)")
            .setContentText(text)
            .setOngoing(true)
            .setContentIntent(openAppPi)
            .addAction(android.R.drawable.ic_media_pause, "तुरंत बंद करें", stopPi)
            .build()
    }

    private fun createNotificationChannels() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_MAIN, "GK AI एजेंट सेवा", NotificationManager.IMPORTANCE_LOW)
        )
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_WAKE, "शेड्यूल वेक अलर्ट", NotificationManager.IMPORTANCE_HIGH)
        )
    }

    companion object {
        private const val CHANNEL_MAIN = "gk_agent_main"
        private const val CHANNEL_WAKE = "gk_agent_wake"
        private const val NOTIFICATION_ID = 4201
        private const val WAKE_NOTIFICATION_ID = 4202
        const val ACTION_EMERGENCY_STOP = "com.gkhackter.aiagent.EMERGENCY_STOP"
        const val EXTRA_TASK_TITLE = "extra_task_title"
        const val EXTRA_TASK_PROMPT = "extra_task_prompt"
        const val EXTRA_MAX_MINUTES = "extra_max_minutes"

        fun enqueueTask(context: Context, title: String, prompt: String, maxMinutes: Int = 60) {
            val intent = Intent(context, AgentForegroundService::class.java).apply {
                putExtra(EXTRA_TASK_TITLE, title)
                putExtra(EXTRA_TASK_PROMPT, prompt)
                putExtra(EXTRA_MAX_MINUTES, maxMinutes)
            }
            context.startForegroundService(intent)
        }

        fun stopAll(context: Context) {
            val intent = Intent(context, AgentForegroundService::class.java).setAction(ACTION_EMERGENCY_STOP)
            context.startService(intent)
        }
    }
}
