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
import com.gkhackter.aiagent.agent.AgentRuntimeState
import com.gkhackter.aiagent.agent.FeedItemType
import com.gkhackter.aiagent.agent.LiveConnectionState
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
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONObject
import kotlin.random.Random

/**
 * 24x7 Autonomous Foreground Service (`specialUse` type):
 * - Manual Live Voice / Text mode: unmuted mic, auto-mutes mic while AI speaks (zero self-echo!),
 *   full loudspeaker output, continuous 3-7s screenshot stream WITHOUT resetting session,
 *   resets ONLY on 9m30s limit / GoAway / genuine error with Zero-Amnesia memory.txt restore.
 * - Unattended Scheduled mode: WakeBridge + 0% Black Overlay + muted mic + FIFO queue + Auto-Sleep on empty queue.
 */
class AgentForegroundService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var wakeLock: PowerManager.WakeLock? = null
    private var orchestrator: AgentOrchestrator? = null
    private var supabaseBridge: SupabaseRealtimeBridge? = null

    @Volatile
    private var activeLiveClient: GeminiLiveClient? = null
    @Volatile
    private var activeAudioEngine: FullDuplexAudioEngine? = null
    @Volatile
    private var activeLifecycleManager: SessionLifecycleManager? = null
    @Volatile
    private var manualSessionJob: Job? = null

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
                        AgentAccessibilityService.instance?.showBlackOverlayForUnattended(taskTitle)
                    } else {
                        AgentAccessibilityService.instance?.showFloatingPill(taskTitle)
                    }
                    updateNotification("शेड्यूल: $taskTitle", queuedCount)
                }

                override fun updateNotificationStatus(runningTitle: String, queuedCount: Int) {
                    updateNotification("शेड्यूल: $runningTitle", queuedCount)
                }

                override suspend fun executeTask(task: TaskQueueEntity): Pair<TaskQueueStatus, String> {
                    return runLiveSession(
                        queueId = task.queueId,
                        title = task.title,
                        initialPrompt = task.promptText,
                        isUnattendedSchedule = true,
                        maxDurationMinutes = task.maxDurationMinutes,
                        failover = failover
                    )
                }

                override fun deactivateOverlayAndSleepDevice() {
                    stopActiveLiveTransport()
                    releaseCpuWakeLock()
                    AgentAccessibilityService.instance?.lockScreenAutoSleep()
                    AgentRuntimeState.setState(
                        LiveConnectionState.DISCONNECTED,
                        "शेड्यूल पूर्ण • फ़ोन सुरक्षित स्लीप मोड में"
                    )
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                }
            }
        )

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
        val action = intent?.action

        if (action == ACTION_EMERGENCY_STOP) {
            manualSessionJob?.cancel()
            manualSessionJob = null
            stopActiveLiveTransport()
            AgentAccessibilityService.instance?.hideAllOverlays()
            releaseCpuWakeLock()
            AgentRuntimeState.setState(LiveConnectionState.DISCONNECTED, "एजेंट बंद किया गया")
            AgentRuntimeState.addFeedItem(FeedItemType.SYSTEM_ALERT, "🔴 सेशन बंद कर दिया गया।")
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }

        if (action == ACTION_TOGGLE_MUTE) {
            val nextMuted = !(activeAudioEngine?.isMuted() ?: false)
            activeAudioEngine?.setMuted(nextMuted)
            AgentRuntimeState.setMicMuted(nextMuted)
            return START_STICKY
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

        when (action) {
            ACTION_START_MANUAL_LIVE -> {
                val initialText = intent.getStringExtra(EXTRA_TASK_PROMPT).orEmpty()
                startManualLiveSession(initialText)
            }
            ACTION_SEND_TEXT_COMMAND -> {
                val text = intent.getStringExtra(EXTRA_TASK_PROMPT).orEmpty()
                if (text.isNotBlank()) {
                    AgentRuntimeState.addFeedItem(FeedItemType.USER_TEXT, text)
                    activeLifecycleManager?.recordUserGoal(text)
                    val client = activeLiveClient
                    if (client != null && client.isReady()) {
                        AgentRuntimeState.setState(LiveConnectionState.EXECUTING_ACTION, "कमांड भेजा गया...")
                        client.sendTextInstruction(text)
                    } else {
                        startManualLiveSession(text)
                    }
                }
            }
            ACTION_ENQUEUE_SCHEDULE -> {
                val title = intent.getStringExtra(EXTRA_TASK_TITLE) ?: "शेड्यूल्ड कार्य"
                val prompt = intent.getStringExtra(EXTRA_TASK_PROMPT).orEmpty()
                val maxMinutes = intent.getIntExtra(EXTRA_MAX_MINUTES, 60)
                if (prompt.isNotBlank()) {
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
            }
        }
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        manualSessionJob?.cancel()
        supabaseBridge?.disconnect()
        stopActiveLiveTransport()
        releaseCpuWakeLock()
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun startManualLiveSession(initialText: String) {
        manualSessionJob?.cancel()
        val failover = ModelFailoverManager(GkAiAgentApp.instance.securePrefs)
        manualSessionJob = serviceScope.launch {
            runLiveSession(
                queueId = 0L,
                title = "लाइव वॉइस सेशन",
                initialPrompt = initialText,
                isUnattendedSchedule = false,
                maxDurationMinutes = 180,
                failover = failover
            )
        }
    }

    private suspend fun runLiveSession(
        queueId: Long,
        title: String,
        initialPrompt: String,
        isUnattendedSchedule: Boolean,
        maxDurationMinutes: Int,
        failover: ModelFailoverManager
    ): Pair<TaskQueueStatus, String> {
        val app = GkAiAgentApp.instance
        val apiKey = app.securePrefs.geminiApiKey
        if (apiKey.isBlank()) {
            val err = "सेटिंग्स में Gemini API Key दर्ज नहीं है।"
            AgentRuntimeState.setState(LiveConnectionState.ERROR, err, error = err)
            AgentRuntimeState.addFeedItem(FeedItemType.SYSTEM_ALERT, "⚠️ $err")
            return TaskQueueStatus.FAILED to err
        }

        val selectedModel = failover.selectLiveModel()
        AgentRuntimeState.setState(
            LiveConnectionState.CONNECTING,
            "Gemini Live से जुड़ रहा है...",
            model = selectedModel
        )
        AgentRuntimeState.addFeedItem(FeedItemType.ACTION_MILESTONE, "🔌 $selectedModel से कनेक्ट हो रहा है...")

        if (!isUnattendedSchedule) {
            AgentAccessibilityService.instance?.showFloatingPill("कनेक्ट हो रहा है...")
        }

        val completionSignal = CompletableDeferred<Pair<TaskQueueStatus, String>>()
        val userName = app.securePrefs.userDisplayName
        val systemPrompt = buildString {
            append("आप GK AI एजेंट हैं—$userName का पर्सनल Android असिस्टेंट। ")
            append("हमेशा सरल, संक्षिप्त हिंदी में बोलें। हर सेकंड स्पैम न करें, लेकिन हर ज़रूरी माइलस्टोन पर छोटा अपडेट दें ")
            append("(जैसे 'Instagram खोल रहा हूँ', 'सर्च बॉक्स पर टैप किया', 'काम पूरा हो गया')। ")
            append("हर कुछ सेकंड में आने वाले स्क्रीनशॉट का उपयोग करके स्क्रीन देखकर काम आगे बढ़ाएँ। ")
            append("किसी भी ऐप को खोलने के लिए open_app टूल, स्क्रीन पढ़ने के लिए read_screen, टैप के लिए tap, और ")
            append("Captcha/OTP/भुगतान दिखने पर तुरंत pause_for_human टूल कॉल करें।")
        }

        val liveClient = GeminiLiveClient(object : GeminiLiveListener {
            override fun onSetupComplete() {
                val activeNow = failover.selectLiveModel()
                AgentRuntimeState.setState(
                    LiveConnectionState.CONNECTED_LISTENING,
                    if (isUnattendedSchedule) "शेड्यूल सक्रिय: $title" else "लाइव • सुन रहा हूँ",
                    model = activeNow
                )
                val isFirstConnect = (activeLifecycleManager?.getResetCount() ?: 0) == 0
                if (isFirstConnect) {
                    AgentRuntimeState.addFeedItem(
                        FeedItemType.ACTION_MILESTONE,
                        "✅ Gemini Live जुड़ गया! अब बोलें या कमांड दें।"
                    )
                } else {
                    AgentRuntimeState.addFeedItem(
                        FeedItemType.ACTION_MILESTONE,
                        "🔄 सेशन लिमिट रीसेट पूरा — मेमोरी से काम जारी।"
                    )
                }
                AgentAccessibilityService.instance?.updateFloatingPill(
                    if (isUnattendedSchedule) title else "लाइव • सुन रहा हूँ"
                )
                activeLifecycleManager?.onSetupComplete()
                if (isFirstConnect && initialPrompt.isNotBlank()) {
                    activeLiveClient?.sendTextInstruction(initialPrompt)
                }
            }

            override fun onAudioOutputPcm24k(pcmBytes: ByteArray) {
                AgentRuntimeState.setState(LiveConnectionState.AI_SPEAKING, "AI बोल रहा है (माइक ऑटो-म्यूट)...")
                activeAudioEngine?.playPcm24k(pcmBytes)
            }

            override fun onTurnComplete() {
                // Once AI finishes its turn (and audio tail drains), status returns to listening
                if (activeAudioEngine?.isAiSpeaking() != true) {
                    AgentRuntimeState.setState(
                        LiveConnectionState.CONNECTED_LISTENING,
                        if (isUnattendedSchedule) "शेड्यूल सक्रिय: $title" else "लाइव • सुन रहा हूँ"
                    )
                }
            }

            override fun onUserTranscript(text: String) {
                AgentRuntimeState.addFeedItem(FeedItemType.USER_VOICE, text)
                activeLifecycleManager?.recordUserGoal(text)
            }

            override fun onAssistantTranscript(text: String) {
                AgentRuntimeState.addFeedItem(FeedItemType.AI_REPLY, text)
            }

            override fun onToolCall(call: LiveToolCall) {
                serviceScope.launch {
                    handleLiveToolCall(queueId, title, call, completionSignal)
                }
            }

            override fun onInterrupted() {
                activeAudioEngine?.flushOutputOnBargeIn()
                AgentRuntimeState.setState(LiveConnectionState.CONNECTED_LISTENING, "लाइव • सुन रहा हूँ")
            }

            override fun onGoAway(timeLeft: String) {
                AgentRuntimeState.addFeedItem(FeedItemType.ACTION_MILESTONE, "🔄 सेशन सीमा पास ($timeLeft) — Zero-Amnesia रीसेट...")
                activeLifecycleManager?.onGoAwayReceived(systemPrompt)
            }

            override fun onSessionResumptionUpdate(newHandle: String) {
                activeLifecycleManager?.onResumptionHandleUpdated(newHandle)
            }

            override fun onUsageTokens(totalTokens: Long) {
                failover.recordTokenUsage(totalTokens)
            }

            override fun onError(code: Int, message: String, isPoisoned1011: Boolean) {
                val errText = "कनेक्शन त्रुटि ($code): $message"
                AgentRuntimeState.setState(LiveConnectionState.ERROR, errText, error = errText)
                AgentRuntimeState.addFeedItem(FeedItemType.SYSTEM_ALERT, "⚠️ $errText")
                if (code == 400 || code == 401 || code == 403 || code == 404) {
                    completionSignal.complete(TaskQueueStatus.FAILED to errText)
                } else {
                    activeLifecycleManager?.onConnectionError(code, isPoisoned1011, systemPrompt)
                }
            }

            override fun onClosed(code: Int, reason: String) {
                if (!completionSignal.isCompleted && code == 1000 && activeLifecycleManager == null) {
                    completionSignal.complete(TaskQueueStatus.COMPLETED to "सेशन समाप्त")
                }
            }
        })
        activeLiveClient = liveClient

        // Full-volume loudspeaker + Auto-mute mic whenever AI speaks (zero self-echo!)
        val audioEngine = FullDuplexAudioEngine(
            scope = serviceScope,
            onPcmChunk16k = { pcm -> liveClient.sendPcmAudio16k(pcm) },
            onAutoMuteChanged = { aiSpeaking ->
                if (!aiSpeaking && liveClient.isReady()) {
                    AgentRuntimeState.setState(
                        LiveConnectionState.CONNECTED_LISTENING,
                        if (isUnattendedSchedule) "शेड्यूल सक्रिय: $title" else "लाइव • सुन रहा हूँ"
                    )
                }
            }
        ).apply {
            start(startUnmuted = !isUnattendedSchedule)
        }
        activeAudioEngine = audioEngine
        AgentRuntimeState.setMicMuted(isUnattendedSchedule)

        val lifecycle = SessionLifecycleManager(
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
        )
        activeLifecycleManager = lifecycle
        lifecycle.startSession(initialPrompt, systemPrompt)

        // Continuous 3-7s randomized screenshot + guardrail loop (NEVER resets session!)
        val monitorJob = serviceScope.launch {
            val deadlineMs = System.currentTimeMillis() + (maxDurationMinutes.coerceAtLeast(1) * 60_000L)
            while (isActive && !completionSignal.isCompleted && System.currentTimeMillis() < deadlineMs) {
                // 3-7s randomized cadence per blueprint (avg ~5s)
                delay(Random.nextLong(3_500L, 6_500L))
                if (completionSignal.isCompleted) break
                val a11y = AgentAccessibilityService.instance
                if (a11y != null && liveClient.isReady()) {
                    val activePkg = try {
                        a11y.rootInActiveWindow?.packageName?.toString()
                    } catch (_: Throwable) {
                        null
                    }
                    val screenText = a11y.readVisibleScreenText()
                    val guard = SecurityGuardrail.evaluateScreenAndAction(
                        packageName = activePkg,
                        visibleText = screenText,
                        setupCompleted = app.securePrefs.setupCompleted
                    )
                    if (!guard.isAllowed) {
                        a11y.setKillSwitchPaused("सुरक्षा विराम")
                        AgentRuntimeState.setState(LiveConnectionState.PAUSED_NEEDS_HUMAN, guard.reason)
                        AgentRuntimeState.addFeedItem(FeedItemType.SYSTEM_ALERT, "🛡️ ${guard.reason}")
                        if (isUnattendedSchedule) {
                            completionSignal.complete(TaskQueueStatus.NEEDS_HUMAN_REVIEW to guard.reason)
                            break
                        }
                    } else if ((app.securePrefs.mode1Enabled || isUnattendedSchedule) && audioEngine.isAiSpeaking().not()) {
                        a11y.captureCompressedScreenshot(384) { jpeg ->
                            if (jpeg != null) liveClient.sendCompressedScreenshot(jpeg)
                        }
                    }
                }
            }
            if (!completionSignal.isCompleted) {
                completionSignal.complete(TaskQueueStatus.COMPLETED to "समय-सीमा पूर्ण")
            }
        }

        val result = try {
            completionSignal.await()
        } finally {
            monitorJob.cancel()
            stopActiveLiveTransport()
            if (!isUnattendedSchedule) {
                AgentAccessibilityService.instance?.hideAllOverlays()
                AgentRuntimeState.setState(LiveConnectionState.DISCONNECTED, "तैयार है • बोलें या लिखकर काम दें")
            }
        }
        return result
    }

    private suspend fun handleLiveToolCall(
        queueId: Long,
        goal: String,
        call: LiveToolCall,
        completionSignal: CompletableDeferred<Pair<TaskQueueStatus, String>>
    ) {
        val a11y = AgentAccessibilityService.instance
        val responseJson = JSONObject()

        when (call.name) {
            "open_app" -> {
                val appName = call.args.optString("app_name", "")
                val milestone = "📱 $appName खोल रहा हूँ..."
                activeLifecycleManager?.recordActionMilestone(milestone)
                AgentRuntimeState.setState(LiveConnectionState.EXECUTING_ACTION, milestone)
                AgentRuntimeState.addFeedItem(FeedItemType.ACTION_MILESTONE, milestone)
                a11y?.updateFloatingPill(milestone)

                if (a11y == null) {
                    responseJson.put("ok", false).put("error", "Accessibility सेवा चालू नहीं है।")
                    AgentRuntimeState.addFeedItem(FeedItemType.SYSTEM_ALERT, "⚠️ ऐप खोलने के लिए सेटअप टैब में Accessibility चालू करें।")
                } else {
                    val (ok, msg) = a11y.openAppByName(appName)
                    responseJson.put("ok", ok).put("message", msg)
                    AgentRuntimeState.addFeedItem(FeedItemType.ACTION_MILESTONE, if (ok) "✅ $msg" else "⚠️ $msg")
                }
            }
            "tap" -> {
                val label = call.args.optString("label", "स्क्रीन पर टैप")
                val x = call.args.optInt("x", 500) / 1000f * resources.displayMetrics.widthPixels
                val y = call.args.optInt("y", 500) / 1000f * resources.displayMetrics.heightPixels
                val milestone = "👆 $label"
                activeLifecycleManager?.recordActionMilestone(milestone)
                AgentRuntimeState.setState(LiveConnectionState.EXECUTING_ACTION, milestone)
                AgentRuntimeState.addFeedItem(FeedItemType.ACTION_MILESTONE, milestone)
                a11y?.updateFloatingPill(milestone)
                a11y?.performHumanTap(x, y)
                responseJson.put("ok", a11y != null)
            }
            "swipe" -> {
                val label = call.args.optString("label", "स्क्रॉल कर रहा हूँ")
                val w = resources.displayMetrics.widthPixels
                val h = resources.displayMetrics.heightPixels
                activeLifecycleManager?.recordActionMilestone("↕️ $label")
                AgentRuntimeState.setState(LiveConnectionState.EXECUTING_ACTION, "↕️ $label")
                AgentRuntimeState.addFeedItem(FeedItemType.ACTION_MILESTONE, "↕️ $label")
                a11y?.updateFloatingPill(label)
                a11y?.performCurvedSwipe(
                    call.args.optInt("x1", 500) / 1000f * w,
                    call.args.optInt("y1", 700) / 1000f * h,
                    call.args.optInt("x2", 500) / 1000f * w,
                    call.args.optInt("y2", 300) / 1000f * h
                )
                responseJson.put("ok", a11y != null)
            }
            "type_text" -> {
                val txt = call.args.optString("text", "")
                activeLifecycleManager?.recordActionMilestone("⌨️ टाइप: ${txt.take(30)}")
                AgentRuntimeState.addFeedItem(FeedItemType.ACTION_MILESTONE, "⌨️ टाइप कर रहा हूँ: ${txt.take(30)}")
                val ok = a11y?.typeTextIntoFocusedNode(txt) ?: false
                responseJson.put("ok", ok)
            }
            "press_back" -> {
                activeLifecycleManager?.recordActionMilestone("⬅️ बैक बटन")
                AgentRuntimeState.addFeedItem(FeedItemType.ACTION_MILESTONE, "⬅️ बैक बटन दबाया")
                responseJson.put("ok", a11y?.pressBackGlobal() ?: false)
            }
            "press_home" -> {
                activeLifecycleManager?.recordActionMilestone("🏠 होम स्क्रीन")
                AgentRuntimeState.addFeedItem(FeedItemType.ACTION_MILESTONE, "🏠 होम स्क्रीन पर गया")
                responseJson.put("ok", a11y?.pressHomeGlobal() ?: false)
            }
            "read_screen" -> {
                val txt = a11y?.readVisibleScreenText().orEmpty().take(2000)
                responseJson.put("ok", a11y != null).put("screen_text", txt)
            }
            "update_memory" -> {
                val step = call.args.optString("step_summary", "")
                val next = call.args.optString("next_action", "")
                val saved = call.args.optString("saved_data", "")
                GkAiAgentApp.instance.memoryLogger.updateMemory(queueId, goal, step, next, saved)
                activeLifecycleManager?.recordActionMilestone(step)
                AgentRuntimeState.addFeedItem(FeedItemType.ACTION_MILESTONE, "🧠 मेमोरी सेव: $step")
                responseJson.put("ok", true)
            }
            "pause_for_human" -> {
                val reason = call.args.optString("reason", "वेरिफ़िकेशन आवश्यक")
                a11y?.setKillSwitchPaused(reason)
                AgentRuntimeState.setState(LiveConnectionState.PAUSED_NEEDS_HUMAN, reason)
                AgentRuntimeState.addFeedItem(FeedItemType.SYSTEM_ALERT, "🛡️ $reason")
                responseJson.put("ok", true).put("status", "paused_for_human")
                activeLiveClient?.sendToolResponse(call.id, call.name, responseJson)
                return
            }
            "task_complete" -> {
                val summary = call.args.optString("summary", "कार्य पूर्ण हुआ।")
                AgentRuntimeState.addFeedItem(FeedItemType.ACTION_MILESTONE, "✅ $summary")
                responseJson.put("ok", true)
                activeLiveClient?.sendToolResponse(call.id, call.name, responseJson)
                completionSignal.complete(TaskQueueStatus.COMPLETED to summary)
                return
            }
            else -> responseJson.put("ok", false).put("error", "Unknown tool: ${call.name}")
        }

        activeLiveClient?.sendToolResponse(call.id, call.name, responseJson)
        AgentRuntimeState.setState(LiveConnectionState.CONNECTED_LISTENING, "लाइव • सुन रहा हूँ")
    }

    private fun stopActiveLiveTransport() {
        activeLifecycleManager?.stopSession()
        activeLifecycleManager = null
        activeLiveClient?.closeCleanly()
        activeLiveClient = null
        activeAudioEngine?.stop()
        activeAudioEngine = null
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
            .setContentTitle("GK AI एजेंट शेड्यूल")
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
        val text = if (queuedCount > 0) "$runningTitle • कतार में $queuedCount कार्य" else runningTitle
        return NotificationCompat.Builder(this, CHANNEL_MAIN)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("GK AI एजेंट")
            .setContentText(text)
            .setOngoing(true)
            .setContentIntent(openAppPi)
            .addAction(android.R.drawable.ic_media_pause, "बंद करें", stopPi)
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
        const val ACTION_START_MANUAL_LIVE = "com.gkhackter.aiagent.START_MANUAL_LIVE"
        const val ACTION_SEND_TEXT_COMMAND = "com.gkhackter.aiagent.SEND_TEXT_COMMAND"
        const val ACTION_ENQUEUE_SCHEDULE = "com.gkhackter.aiagent.ENQUEUE_SCHEDULE"
        const val ACTION_TOGGLE_MUTE = "com.gkhackter.aiagent.TOGGLE_MUTE"

        const val EXTRA_TASK_TITLE = "extra_task_title"
        const val EXTRA_TASK_PROMPT = "extra_task_prompt"
        const val EXTRA_MAX_MINUTES = "extra_max_minutes"

        fun startManualLive(context: Context, initialPrompt: String = "") {
            val intent = Intent(context, AgentForegroundService::class.java).apply {
                action = ACTION_START_MANUAL_LIVE
                putExtra(EXTRA_TASK_PROMPT, initialPrompt)
            }
            context.startForegroundService(intent)
        }

        fun sendTextCommand(context: Context, text: String) {
            val intent = Intent(context, AgentForegroundService::class.java).apply {
                action = ACTION_SEND_TEXT_COMMAND
                putExtra(EXTRA_TASK_PROMPT, text)
            }
            context.startForegroundService(intent)
        }

        fun toggleMute(context: Context) {
            val intent = Intent(context, AgentForegroundService::class.java).setAction(ACTION_TOGGLE_MUTE)
            context.startService(intent)
        }

        fun enqueueTask(context: Context, title: String, prompt: String, maxMinutes: Int = 60) {
            val intent = Intent(context, AgentForegroundService::class.java).apply {
                action = ACTION_ENQUEUE_SCHEDULE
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
