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
import com.gkhackter.aiagent.agent.JarvisVisualState
import com.gkhackter.aiagent.agent.LiveConnectionState
import com.gkhackter.aiagent.agent.OrchestratorHardwareBridge
import com.gkhackter.aiagent.api.GeminiLiveClient
import com.gkhackter.aiagent.api.GeminiLiveListener
import com.gkhackter.aiagent.api.LiveToolCall
import com.gkhackter.aiagent.api.ModelFailoverManager
import com.gkhackter.aiagent.api.SessionLifecycleManager
import com.gkhackter.aiagent.api.SupabaseRealtimeBridge
import com.gkhackter.aiagent.controller.FullDuplexAudioEngine
import com.gkhackter.aiagent.controller.KillSwitchColorState
import com.gkhackter.aiagent.controller.TamperGuardController
import com.gkhackter.aiagent.api.GeminiPlannerClient
import com.gkhackter.aiagent.data.AgentModeType
import com.gkhackter.aiagent.data.InternalNotesVault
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
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.TimeUnit
import kotlin.random.Random

/**
 * 24x7 Autonomous Jarvis Foreground Service (`specialUse` type):
 * - Manual Live mode: stays continuously active until user taps Stop (NEVER ends after opening an app!),
 *   loads 3-layer persistent Room memory on start & reconnect, supports Library Silent Mode,
 *   full loudspeaker + auto-mute while AI speaks, and multi-account API key rotation.
 * - Unattended Scheduled mode: WakeBridge + 0% Black Overlay + Smart Anti-Theft Guard (Sensor + Touch
 *   tamper -> instant GLOBAL_ACTION_LOCK_SCREEN + safe pause) + 3-min HITL grace timer + FIFO Auto-Sleep.
 */
class AgentForegroundService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var wakeLock: PowerManager.WakeLock? = null
    private var orchestrator: AgentOrchestrator? = null
    private var supabaseBridge: SupabaseRealtimeBridge? = null
    private var tamperGuard: TamperGuardController? = null
    private val internalNotesVault: InternalNotesVault by lazy { InternalNotesVault(this) }
    private val turboHttpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(12, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }

    @Volatile
    private var activeLiveClient: GeminiLiveClient? = null
    @Volatile
    private var activeAudioEngine: FullDuplexAudioEngine? = null
    @Volatile
    private var activeLifecycleManager: SessionLifecycleManager? = null
    @Volatile
    private var manualSessionJob: Job? = null
    @Volatile
    private var activeCompletionSignal: CompletableDeferred<Pair<TaskQueueStatus, String>>? = null
    @Volatile
    private var activeQueueId: Long = 0L

    override fun onCreate() {
        super.onCreate()
        createNotificationChannels()
        val app = GkAiAgentApp.instance
        val failover = ModelFailoverManager(app.securePrefs)
        supabaseBridge = SupabaseRealtimeBridge(app.securePrefs)
        tamperGuard = TamperGuardController(this) { reason ->
            handleTamperSecurityLock(reason)
        }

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
                    armAntiTheftIfEnabled()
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
                    disarmAntiTheft()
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

                override fun cleanupOverlayWithoutLocking() {
                    disarmAntiTheft()
                    stopActiveLiveTransport()
                    releaseCpuWakeLock()
                    AgentAccessibilityService.instance?.hideAllOverlays()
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
            disarmAntiTheft()
            manualSessionJob?.cancel()
            manualSessionJob = null
            activeCompletionSignal?.complete(TaskQueueStatus.FAILED to "यूज़र द्वारा स्टॉप किया गया।")
            orchestrator?.emergencyStopAll(lockScreen = false)
            stopActiveLiveTransport()
            AgentAccessibilityService.instance?.hideAllOverlays()
            releaseCpuWakeLock()
            AgentRuntimeState.setState(LiveConnectionState.DISCONNECTED, "Jarvis बंद किया गया")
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

        if (action == ACTION_TOGGLE_SILENT_MODE) {
            val prefs = GkAiAgentApp.instance.securePrefs
            val next = !prefs.silentLibraryMode
            prefs.silentLibraryMode = next
            AgentRuntimeState.setSilentLibraryMode(next)
            if (next) {
                activeAudioEngine?.flushOutputOnBargeIn()
                AgentRuntimeState.addFeedItem(
                    FeedItemType.SYSTEM_ALERT,
                    "🔇 लाइब्रेरी साइलेंट मोड चालू — लाइव जवाब स्क्रीन कैप्शन पर दिखेंगे।"
                )
            } else {
                AgentRuntimeState.addFeedItem(
                    FeedItemType.SYSTEM_ALERT,
                    "🔊 लाउडस्पीकर आवाज़ फिर से चालू।"
                )
            }
            return START_STICKY
        }

        val notification = buildNotification("GK Jarvis सक्रिय", 0)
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
                    serviceScope.launch {
                        GkAiAgentApp.instance.memoryLogger.appendTurnAndCompact(activeQueueId, "USER", text)
                    }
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
                val scheduleId = intent.getLongExtra(EXTRA_SCHEDULE_ID, -1L).takeIf { it > 0L }
                val modeType = intent.getStringExtra(EXTRA_MODE_TYPE) ?: AgentModeType.MODE_1_AI_CONTROL.name
                if (prompt.isNotBlank()) {
                    serviceScope.launch {
                        orchestrator?.enqueueAndProcess(
                            TaskQueueEntity(
                                scheduleId = scheduleId,
                                title = title,
                                promptText = prompt,
                                modeType = modeType,
                                maxDurationMinutes = maxMinutes
                            )
                        )
                    }
                }
            }
        }
        return START_STICKY
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        // Defensive Android 15+ compliance
        stopActiveLiveTransport()
        disarmAntiTheft()
        releaseCpuWakeLock()
        stopSelf()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        disarmAntiTheft()
        manualSessionJob?.cancel()
        supabaseBridge?.disconnect()
        stopActiveLiveTransport()
        releaseCpuWakeLock()
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun armAntiTheftIfEnabled() {
        val prefs = GkAiAgentApp.instance.securePrefs
        if (!prefs.antiTheftEnabled) return
        val sensitivity = prefs.antiTheftSensitivity
        tamperGuard?.arm(sensitivity)
        AgentAccessibilityService.instance?.armUnattendedTamperGuard(sensitivity) { reason ->
            handleTamperSecurityLock(reason)
        }
    }

    private fun disarmAntiTheft() {
        tamperGuard?.disarm()
        AgentAccessibilityService.instance?.disarmUnattendedTamperGuard()
    }

    /**
     * Smart Anti-Theft immediate response:
     * 1. Lock screen IMMEDIATELY (lowest latency).
     * 2. Stop live transport & disarm sensors.
     * 3. Persist PAUSED_TAMPER_LOCK in Room DB + memory.
     * 4. Post high-priority local alert notification.
     */
    private fun handleTamperSecurityLock(reason: String) {
        AgentAccessibilityService.instance?.lockScreenAutoSleep()
        disarmAntiTheft()
        stopActiveLiveTransport()
        releaseCpuWakeLock()

        AgentRuntimeState.setVisualStateOverride(JarvisVisualState.TAMPER_ALERT)
        AgentRuntimeState.setState(
            LiveConnectionState.PAUSED_NEEDS_HUMAN,
            "🔒 एंटी-थेफ़्ट सुरक्षा लॉक सक्रिय ($reason)"
        )
        AgentRuntimeState.addFeedItem(
            FeedItemType.SYSTEM_ALERT,
            "🔒 अनधिकृत स्पर्श/मूवमेंट मिला — फ़ोन तुरंत लॉक करके सेशन सुरक्षित पॉज़ किया गया।"
        )

        serviceScope.launch {
            try {
                GkAiAgentApp.instance.memoryLogger.setActiveMissionStatus(activeQueueId, "PAUSED_TAMPER")
                GkAiAgentApp.instance.memoryLogger.appendTurnAndCompact(
                    activeQueueId,
                    "SECURITY",
                    "Anti-theft lock triggered ($reason)"
                )
            } catch (_: Throwable) {
            }
        }
        activeCompletionSignal?.complete(
            TaskQueueStatus.PAUSED_TAMPER_LOCK to "एंटी-थेफ़्ट सुरक्षा लॉक ($reason)"
        )
        postTamperAlertNotification(reason)
    }

    private fun postTamperAlertNotification(reason: String) {
        val openIntent = PendingIntent.getActivity(
            this,
            901,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notif = NotificationCompat.Builder(this, CHANNEL_WAKE_ID)
            .setSmallIcon(android.R.drawable.ic_lock_lock)
            .setContentTitle("🔒 GK Jarvis सुरक्षा लॉक")
            .setContentText("शेड्यूल के दौरान अनधिकृत छेड़छाड़ ($reason) पर फ़ोन लॉक किया गया।")
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(openIntent)
            .build()
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(TAMPER_NOTIFICATION_ID, notif)
    }

    private fun startManualLiveSession(initialText: String) {
        manualSessionJob?.cancel()
        val failover = ModelFailoverManager(GkAiAgentApp.instance.securePrefs)
        manualSessionJob = serviceScope.launch {
            acquireCpuWakeLock() // Never auto-lock during active manual session
            try {
                runLiveSession(
                    queueId = 0L,
                    title = "लाइव Jarvis सेशन",
                    initialPrompt = initialText,
                    isUnattendedSchedule = false,
                    maxDurationMinutes = 720,
                    failover = failover
                )
            } finally {
                releaseCpuWakeLock()
            }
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
        val keyPool = app.apiKeyPoolManager
        val activeKey = keyPool.selectActiveKey()
        if (activeKey == null && app.securePrefs.geminiApiKey.isBlank()) {
            val err = "सेटिंग्स में Gemini API Key दर्ज नहीं है।"
            AgentRuntimeState.setState(LiveConnectionState.ERROR, err, error = err)
            AgentRuntimeState.addFeedItem(FeedItemType.SYSTEM_ALERT, "⚠️ $err")
            return TaskQueueStatus.FAILED to err
        }

        activeQueueId = queueId
        val selectedModel = failover.selectLiveModel()
        AgentRuntimeState.setState(
            LiveConnectionState.CONNECTING,
            "Jarvis से जुड़ रहा है...",
            model = selectedModel
        )
        AgentRuntimeState.addFeedItem(
            FeedItemType.ACTION_MILESTONE,
            "🔌 $selectedModel (${activeKey?.label ?: "Primary"}) से कनेक्ट हो रहा है..."
        )

        if (!isUnattendedSchedule) {
            AgentAccessibilityService.instance?.showFloatingPill("Jarvis कनेक्ट हो रहा है...")
        }

        val completionSignal = CompletableDeferred<Pair<TaskQueueStatus, String>>()
        activeCompletionSignal = completionSignal
        val userName = app.securePrefs.userDisplayName
        val systemPrompt = buildString {
            append("आप GK Jarvis हैं—$userName के 10x अल्ट्रा-फ़ास्ट पर्सनल Android AI एजेंट। ")
            append("हमेशा बहुत संक्षिप्त (4–8 शब्द) हिंदी में बोलें—लंबी बातें या अंग्रेज़ी सोच बिल्कुल न बोलें, सीधे टूल कॉल करें! ")
            append("10x टर्बो स्पीड नियम: ")
            append("1) किसी वेबसाइट या पेज (जैसे GitHub Trending, YouTube सर्च, न्यूज़) पर जाने के लिए धीमे एड्रेस बार टाइपिंग के बजाय सीधे open_url या तेज़ रिसर्च के लिए web_fetch कॉल करें। ")
            append("2) स्क्रीन पर किसी बटन/लिंक पर क्लिक करने के लिए पहले tap_text कॉल करें (यह 50ms में सटीक क्लिक करता है), ज़रूरत हो तभी tap(x,y) या swipe करें। ")
            append("3) सख़्त डेटा सुरक्षा नियम (ZERO DATA LOSS): यूज़र की किसी भी पुरानी नोट, Google Keep नोट, फ़ाइल या API Key को कभी भी एडिट, ओवरराइट या डिलीट न करें! रिसर्च, ट्रेंडिंग लिस्ट या ड्राफ़्ट हमेशा पहले save_internal_note से Jarvis के अपने सेफ़ नोट्स में सेव करें। अगर यूज़र अलग से Google Keep में कॉपी करने को कहे, तभी पहले बिल्कुल नई खाली नोट (+) बनाएँ। ")
            append("4) ऐप खोलने के लिए open_app, स्क्रीन टेक्स्ट के लिए read_screen, और कीबोर्ड की भाषा हिंदी/इंग्लिश होने का ध्यान रखें—सर्च/टेक्स्ट के लिए सीधे type_text या open_url इस्तेमाल करें। ")
            append("4) काम के बीच कभी रुकें नहीं—एक टूल का रिस्पॉन्स मिलते ही तुरंत अगला टूल कॉल करें जब तक पूरा काम खत्म न हो जाए। ")
            append("5) Captcha/OTP/भुगतान दिखने पर तुरंत pause_for_human कॉल करें। ")
            if (!isUnattendedSchedule) {
                append("महत्वपूर्ण: पूरा काम खत्म होने पर भी सेशन बंद न करें—हमेशा सक्रिय रहकर अगले निर्देश की प्रतीक्षा करें।")
            } else {
                append("महत्वपूर्ण: सभी निर्धारित उप-कार्य पूरे होने और सत्यापित होने के बाद ही task_complete कॉल करें।")
            }
        }

        var lastActivityMs = System.currentTimeMillis()
        var lastToolCallMs = 0L
        var autoContinueNudges = 0
        var autoContinueJob: Job? = null
        var isPausedForHuman = false

        val liveClient = GeminiLiveClient(object : GeminiLiveListener {
            override fun onSetupComplete() {
                lastActivityMs = System.currentTimeMillis()
                val activeNow = activeLifecycleManager?.getCurrentModelId()?.ifBlank { failover.selectLiveModel() }
                    ?: failover.selectLiveModel()
                AgentRuntimeState.setState(
                    LiveConnectionState.CONNECTED_LISTENING,
                    if (isUnattendedSchedule) "शेड्यूल सक्रिय: $title" else "Jarvis लाइव • सुन रहा हूँ",
                    model = activeNow
                )
                val isFirstConnect = (activeLifecycleManager?.getResetCount() ?: 0) == 0
                if (isFirstConnect) {
                    AgentRuntimeState.addFeedItem(
                        FeedItemType.ACTION_MILESTONE,
                        "✅ Jarvis लाइव तैयार है ($activeNow) — बोलें या स्क्रीन पर काम दें।"
                    )
                    if (initialPrompt.isNotBlank()) {
                        activeLifecycleManager?.recordUserGoal(initialPrompt)
                        val lowerGoal = initialPrompt.lowercase()
                        val isBigTask = initialPrompt.length >= 35 ||
                            lowerGoal.contains("रिसर्च") || lowerGoal.contains("trending") ||
                            lowerGoal.contains("youtube") || lowerGoal.contains("वीडियो") ||
                            lowerGoal.contains("रिपोर्ट") || lowerGoal.contains("research")
                        if (isBigTask) {
                            serviceScope.launch {
                                try {
                                    val planner = GeminiPlannerClient(failover, keyPool)
                                    val key = keyPool.selectActiveKey()?.apiKey ?: app.securePrefs.geminiApiKey
                                    val steps = planner.planSandboxToBrowserSteps(key, initialPrompt)
                                    if (steps.isNotEmpty()) {
                                        app.memoryLogger.upsertMissionPlan(
                                            queueId,
                                            title.ifBlank { "ऑटो-प्लान मिशन" },
                                            initialPrompt,
                                            steps.map { "${it.targetApp}: ${it.instruction}" }
                                        )
                                        AgentRuntimeState.addFeedItem(
                                            FeedItemType.ACTION_MILESTONE,
                                            "🧠 स्मार्ट प्लानर (Free Flash-Lite): ${steps.size} सुरक्षित चरण तैयार!"
                                        )
                                    }
                                } catch (_: Throwable) {
                                }
                            }
                        }
                        activeLiveClient?.sendTextInstruction(initialPrompt)
                    }
                } else {
                    AgentRuntimeState.addFeedItem(
                        FeedItemType.ACTION_MILESTONE,
                        "🔄 9.5m सेशन रीफ़्रेश पूरा — 3-लेयर मेमोरी से काम जारी।"
                    )
                }
                AgentAccessibilityService.instance?.updateFloatingPill(
                    if (isUnattendedSchedule) title else "Jarvis • लाइव",
                    KillSwitchColorState.GREEN_ACTIVE
                )
                activeLifecycleManager?.onSetupComplete()
            }

            override fun onAudioOutputPcm24k(pcmBytes: ByteArray) {
                lastActivityMs = System.currentTimeMillis()
                if (!AgentRuntimeState.isSilentLibraryMode.value) {
                    AgentRuntimeState.setState(LiveConnectionState.AI_SPEAKING, "Jarvis बोल रहा है...")
                }
                activeAudioEngine?.playPcm24k(pcmBytes)
            }

            override fun onTurnComplete() {
                lastActivityMs = System.currentTimeMillis()
                if (!isPausedForHuman && AgentRuntimeState.isSessionActive.value) {
                    AgentRuntimeState.setState(
                        LiveConnectionState.CONNECTED_LISTENING,
                        if (isUnattendedSchedule) "शेड्यूल सक्रिय: $title" else "Jarvis लाइव • सुन रहा हूँ"
                    )
                    // Auto-Continue Mission Driver: if mission steps are still pending and model stopped without calling a tool, nudge it within 2s!
                    autoContinueJob?.cancel()
                    autoContinueJob = serviceScope.launch {
                        delay(2_000L)
                        if (isPausedForHuman || completionSignal.isCompleted || !AgentRuntimeState.isSessionActive.value) return@launch
                        val remaining = runCatching { app.memoryLogger.countRemainingSteps(queueId) }.getOrDefault(0)
                        val idleSinceTool = System.currentTimeMillis() - lastToolCallMs
                        if (remaining > 0 && idleSinceTool >= 1_900L && autoContinueNudges < 8 && activeLiveClient?.isReady() == true) {
                            autoContinueNudges++
                            val acc = AgentAccessibilityService.instance
                            val (pkg, snippet) = acc?.readVisibleScreenText() ?: ("" to "")
                            acc?.captureCompressedScreenshot(maxDimensionPx = 384) { jpeg ->
                                if (jpeg != null) activeLiveClient?.sendCompressedScreenshot(jpeg)
                            }
                            activeLiveClient?.sendTextInstruction(
                                "[AUTO-CONTINUE] अभी $remaining चरण बाकी हैं। बिना रुके तुरंत अगला टूल (open_url/web_fetch/open_app/tap_text) कॉल करो! स्क्रीन: $pkg (${snippet.take(180)})"
                            )
                        }
                    }
                }
            }

            override fun onUserTranscript(text: String) {
                lastActivityMs = System.currentTimeMillis()
                AgentRuntimeState.addFeedItem(FeedItemType.USER_VOICE, text)
                activeLifecycleManager?.recordUserGoal(text)
                serviceScope.launch {
                    app.memoryLogger.appendTurnAndCompact(queueId, "USER", text)
                }
            }

            override fun onAssistantTranscript(text: String) {
                lastActivityMs = System.currentTimeMillis()
                AgentRuntimeState.addFeedItem(FeedItemType.AI_REPLY, text)
                serviceScope.launch {
                    app.memoryLogger.appendTurnAndCompact(queueId, "JARVIS", text)
                }
            }

            override fun onToolCall(call: LiveToolCall) {
                lastActivityMs = System.currentTimeMillis()
                lastToolCallMs = lastActivityMs
                autoContinueNudges = 0
                autoContinueJob?.cancel()
                serviceScope.launch {
                    handleLiveToolCall(
                        call = call,
                        queueId = queueId,
                        mainGoal = initialPrompt.ifBlank { title },
                        isUnattendedSchedule = isUnattendedSchedule,
                        onPausedForHuman = { isPausedForHuman = true },
                        completionSignal = completionSignal
                    )
                }
            }

            override fun onInterrupted() {
                activeAudioEngine?.flushOutputOnBargeIn()
                AgentRuntimeState.setState(LiveConnectionState.CONNECTED_LISTENING, "Jarvis • सुन रहा हूँ")
            }

            override fun onGoAway(timeLeft: String) {
                AgentRuntimeState.addFeedItem(
                    FeedItemType.ACTION_MILESTONE,
                    "🔄 सेशन रीफ़्रेश हो रहा है ($timeLeft)..."
                )
                activeLifecycleManager?.onGoAwayReceived(systemPrompt)
            }

            override fun onSessionResumptionUpdate(newHandle: String) {
                activeLifecycleManager?.onResumptionHandleUpdated(newHandle)
            }

            override fun onUsageTokens(totalTokens: Long) {
                failover.recordTokenUsage(totalTokens)
                AgentRuntimeState.addTokensUsed(totalTokens)
            }

            override fun onError(code: Int, message: String, isPoisoned1011: Boolean) {
                AgentRuntimeState.addFeedItem(FeedItemType.SYSTEM_ALERT, "⚠️ त्रुटि ($code): $message")
                activeLifecycleManager?.onConnectionError(code, isPoisoned1011, systemPrompt)
            }

            override fun onClosed(code: Int, reason: String) {
                if (!completionSignal.isCompleted && code != 1000 && AgentRuntimeState.isSessionActive.value) {
                    activeLifecycleManager?.onConnectionError(code, code == 1011, systemPrompt)
                }
            }
        })
        activeLiveClient = liveClient

        val audioEngine = FullDuplexAudioEngine(
            scope = serviceScope,
            onPcmChunk16k = { pcm ->
                lastActivityMs = System.currentTimeMillis()
                liveClient.sendPcmAudio16k(pcm)
            },
            onAutoMuteChanged = { isAutoMuted ->
                if (!isAutoMuted && !isPausedForHuman && AgentRuntimeState.isSessionActive.value) {
                    AgentRuntimeState.setState(
                        LiveConnectionState.CONNECTED_LISTENING,
                        if (isUnattendedSchedule) "शेड्यूल सक्रिय: $title" else "Jarvis लाइव • सुन रहा हूँ"
                    )
                }
            }
        )
        activeAudioEngine = audioEngine
        val startUnmuted = !isUnattendedSchedule
        audioEngine.start(startUnmuted = startUnmuted)
        AgentRuntimeState.setMicMuted(!startUnmuted)

        val lifecycleManager = SessionLifecycleManager(
            scope = serviceScope,
            prefs = app.securePrefs,
            failover = failover,
            keyPool = keyPool,
            memoryLogger = app.memoryLogger,
            liveClient = liveClient,
            onRequestFreshScreenshot = {
                AgentAccessibilityService.instance?.captureCompressedScreenshot(
                    maxDimensionPx = 384,
                    onSecureWindowDetected = {
                        if (isUnattendedSchedule && !isPausedForHuman) {
                            isPausedForHuman = true
                            AgentAccessibilityService.instance?.setKillSwitchPaused("सुरक्षित स्क्रीन (FLAG_SECURE)")
                            serviceScope.launch {
                                delay(HITL_UNATTENDED_GRACE_MS)
                                if (isPausedForHuman && !completionSignal.isCompleted) {
                                    completionSignal.complete(
                                        TaskQueueStatus.NEEDS_HUMAN_REVIEW to "सुरक्षित स्क्रीन (FLAG_SECURE) पर 3 मिनट बाद सुरक्षित स्किप।"
                                    )
                                }
                            }
                        }
                    }
                ) { jpeg ->
                    if (jpeg != null) {
                        lastActivityMs = System.currentTimeMillis()
                        liveClient.sendCompressedScreenshot(jpeg)
                    }
                }
            },
            onAllKeysExhausted = { errMsg ->
                AgentRuntimeState.setState(LiveConnectionState.ERROR, errMsg, error = errMsg)
                AgentRuntimeState.addFeedItem(FeedItemType.SYSTEM_ALERT, "❌ $errMsg")
                completionSignal.complete(TaskQueueStatus.FAILED to errMsg)
            }
        )
        activeLifecycleManager = lifecycleManager
        lifecycleManager.startSession(
            mainGoal = initialPrompt.ifBlank { title },
            systemInstruction = systemPrompt,
            queueId = queueId,
            allowTaskCompleteTool = isUnattendedSchedule
        )

        // Continuous screenshot + guardrail + 120s-inactivity keepalive loop (NEVER resets session!)
        val monitorJob = serviceScope.launch {
            val deadline = if (isUnattendedSchedule) {
                System.currentTimeMillis() + maxDurationMinutes.coerceAtLeast(1) * 60_000L
            } else {
                Long.MAX_VALUE // Manual Live sessions NEVER auto-timeout; only user Stop ends them
            }

            while (isActive && !completionSignal.isCompleted && System.currentTimeMillis() < deadline) {
                delay(Random.nextLong(2_200L, 3_200L))
                if (isPausedForHuman) continue

                val acc = AgentAccessibilityService.instance
                if (acc != null) {
                    val (pkg, visibleText) = acc.readVisibleScreenText()
                    val guard = SecurityGuardrail.evaluateScreenAndAction(
                        packageName = pkg,
                        visibleText = visibleText,
                        setupCompleted = app.securePrefs.setupCompleted
                    )
                    if (!guard.isAllowed) {
                        isPausedForHuman = true
                        acc.setKillSwitchPaused(guard.reason)
                        AgentRuntimeState.setState(LiveConnectionState.PAUSED_NEEDS_HUMAN, guard.reason)
                        AgentRuntimeState.addFeedItem(FeedItemType.SYSTEM_ALERT, "🛑 ${guard.reason}")
                        if (isUnattendedSchedule) {
                            // Blueprint Page 10: 3-minute HITL grace window before advancing FIFO queue
                            launch {
                                delay(HITL_UNATTENDED_GRACE_MS)
                                if (isPausedForHuman && !completionSignal.isCompleted) {
                                    completionSignal.complete(TaskQueueStatus.NEEDS_HUMAN_REVIEW to guard.reason)
                                }
                            }
                        }
                        continue
                    }

                    // Send fresh screenshot ONLY when AI isn't actively speaking
                    if (app.securePrefs.mode1Enabled && liveClient.isReady() && !audioEngine.isAiSpeaking()) {
                        acc.captureCompressedScreenshot(maxDimensionPx = 384) { jpeg ->
                            if (jpeg != null) {
                                lastActivityMs = System.currentTimeMillis()
                                liveClient.sendCompressedScreenshot(jpeg)
                            }
                        }
                    }
                }

                // Prevent 120-second client inactivity WebSocket close (code 1008)
                if (liveClient.isReady() && System.currentTimeMillis() - lastActivityMs > 55_000L) {
                    lastActivityMs = System.currentTimeMillis()
                    liveClient.sendTextInstruction("[keepalive]")
                }
            }

            if (isUnattendedSchedule && !completionSignal.isCompleted) {
                completionSignal.complete(TaskQueueStatus.COMPLETED to "शेड्यूल समयावधि पूर्ण हुई।")
            }
        }

        return try {
            completionSignal.await()
        } finally {
            autoContinueJob?.cancel()
            monitorJob.cancel()
            activeCompletionSignal = null
            stopActiveLiveTransport()
            if (!isUnattendedSchedule) {
                AgentAccessibilityService.instance?.hideAllOverlays()
                if (AgentRuntimeState.connectionState.value != LiveConnectionState.ERROR) {
                    AgentRuntimeState.setState(LiveConnectionState.DISCONNECTED, "तैयार है • बोलें या लिखकर काम दें")
                }
            }
        }
    }

    private suspend fun handleLiveToolCall(
        call: LiveToolCall,
        queueId: Long,
        mainGoal: String,
        isUnattendedSchedule: Boolean,
        onPausedForHuman: () -> Unit,
        completionSignal: CompletableDeferred<Pair<TaskQueueStatus, String>>
    ) {
        val acc = AgentAccessibilityService.instance
        val dm = resources.displayMetrics
        val responseJson = JSONObject()
        val memoryLogger = GkAiAgentApp.instance.memoryLogger

        when (call.name) {
            "open_app" -> {
                val appName = call.args.optString("app_name", "")
                AgentRuntimeState.setState(LiveConnectionState.EXECUTING_ACTION, "$appName खोल रहा हूँ...")
                val (ok, msg) = acc?.openAppByName(appName) ?: (false to "Accessibility Service चालू नहीं है।")
                activeLifecycleManager?.recordActionMilestone(msg)
                AgentRuntimeState.addFeedItem(FeedItemType.ACTION_MILESTONE, "🚀 $msg")
                if (ok && acc != null) {
                    delay(420L)
                    val (pkg, snippet) = acc.readVisibleScreenText()
                    responseJson.put("post_package", pkg).put("post_screen_snippet", snippet.take(500))
                    acc.captureCompressedScreenshot(maxDimensionPx = 384) { jpeg ->
                        if (jpeg != null) activeLiveClient?.sendCompressedScreenshot(jpeg)
                    }
                }
                responseJson.put("ok", ok).put("message", msg)
            }
            "open_url" -> {
                val url = call.args.optString("url", "")
                AgentRuntimeState.setState(LiveConnectionState.EXECUTING_ACTION, "⚡ सीधे खोल रहा हूँ: ${url.take(32)}")
                val (ok, msg) = acc?.openUrlDirectly(url) ?: (false to "Accessibility Service चालू नहीं है।")
                activeLifecycleManager?.recordActionMilestone(msg)
                AgentRuntimeState.addFeedItem(FeedItemType.ACTION_MILESTONE, "⚡ $msg")
                if (ok && acc != null) {
                    delay(450L)
                    val (pkg, snippet) = acc.readVisibleScreenText()
                    responseJson.put("post_package", pkg).put("post_screen_snippet", snippet.take(500))
                    acc.captureCompressedScreenshot(maxDimensionPx = 384) { jpeg ->
                        if (jpeg != null) activeLiveClient?.sendCompressedScreenshot(jpeg)
                    }
                }
                responseJson.put("ok", ok).put("message", msg)
            }
            "tap_text" -> {
                val targetText = call.args.optString("text", "")
                val label = call.args.optString("label", "'$targetText' क्लिक")
                AgentRuntimeState.setState(LiveConnectionState.EXECUTING_ACTION, "⚡ $label")
                val (ok, msg) = acc?.tapElementByText(targetText) ?: (false to "Accessibility Service चालू नहीं है।")
                activeLifecycleManager?.recordActionMilestone(msg)
                AgentRuntimeState.addFeedItem(FeedItemType.ACTION_MILESTONE, "⚡ $msg")
                if (ok && acc != null) {
                    delay(220L)
                    val (pkg, snippet) = acc.readVisibleScreenText()
                    responseJson.put("post_package", pkg).put("post_screen_snippet", snippet.take(500))
                }
                responseJson.put("ok", ok).put("message", msg)
            }
            "web_fetch" -> {
                val rawUrl = call.args.optString("url", "").trim()
                val normalizedUrl = if (rawUrl.startsWith("http://", true) || rawUrl.startsWith("https://", true)) rawUrl else "https://$rawUrl"
                AgentRuntimeState.setState(LiveConnectionState.EXECUTING_ACTION, "⚡ तेज़ वेब डेटा ला रहा हूँ...")
                AgentRuntimeState.addFeedItem(FeedItemType.ACTION_MILESTONE, "⚡ टर्बो वेब रिसर्च: ${normalizedUrl.take(45)}")
                val (ok, bodyText) = fetchUrlCleanText(normalizedUrl)
                responseJson.put("ok", ok).put("url", normalizedUrl).put("content", bodyText)
            }
            "tap" -> {
                val nx = call.args.optInt("x", 500).coerceIn(0, 1000)
                val ny = call.args.optInt("y", 500).coerceIn(0, 1000)
                val label = call.args.optString("label", "स्क्रीन टैप")
                AgentRuntimeState.setState(LiveConnectionState.EXECUTING_ACTION, label)
                activeLifecycleManager?.recordActionMilestone(label)
                AgentRuntimeState.addFeedItem(FeedItemType.ACTION_MILESTONE, "👆 $label")
                acc?.performHumanTap(nx / 1000f * dm.widthPixels, ny / 1000f * dm.heightPixels)
                if (acc != null) {
                    delay(220L)
                    val (pkg, snippet) = acc.readVisibleScreenText()
                    responseJson.put("post_package", pkg).put("post_screen_snippet", snippet.take(500))
                }
                responseJson.put("ok", acc != null).put("label", label)
            }
            "swipe" -> {
                val x1 = call.args.optInt("x1", 500) / 1000f * dm.widthPixels
                val y1 = call.args.optInt("y1", 750) / 1000f * dm.heightPixels
                val x2 = call.args.optInt("x2", 500) / 1000f * dm.widthPixels
                val y2 = call.args.optInt("y2", 250) / 1000f * dm.heightPixels
                val label = call.args.optString("label", "स्क्रीन स्क्रॉल")
                AgentRuntimeState.setState(LiveConnectionState.EXECUTING_ACTION, label)
                activeLifecycleManager?.recordActionMilestone(label)
                AgentRuntimeState.addFeedItem(FeedItemType.ACTION_MILESTONE, "↕️ $label")
                acc?.performCurvedSwipe(x1, y1, x2, y2)
                if (acc != null) {
                    delay(220L)
                    val (_, snippet) = acc.readVisibleScreenText()
                    responseJson.put("post_screen_snippet", snippet.take(500))
                }
                responseJson.put("ok", acc != null)
            }
            "type_text" -> {
                val text = call.args.optString("text", "")
                val appendIfNonEmpty = call.args.optBoolean("append_if_non_empty", false)
                AgentRuntimeState.setState(LiveConnectionState.EXECUTING_ACTION, "सुरक्षित टेक्स्ट जांच...")
                val (ok, msg) = acc?.typeTextIntoFocusedNode(text, appendIfNonEmpty)
                    ?: (false to "Accessibility Service चालू नहीं है।")
                activeLifecycleManager?.recordActionMilestone(msg)
                AgentRuntimeState.addFeedItem(
                    if (ok) FeedItemType.ACTION_MILESTONE else FeedItemType.SYSTEM_ALERT,
                    if (ok) "⌨️ टाइप किया: ${text.take(40)}" else msg
                )
                responseJson.put("ok", ok).put("message", msg)
            }
            "save_internal_note" -> {
                val nTitle = call.args.optString("title", "Jarvis_Research")
                val nContent = call.args.optString("content", "")
                val nAppend = call.args.optBoolean("append", true)
                val (ok, msg) = internalNotesVault.saveOrAppendNote(nTitle, nContent, nAppend)
                activeLifecycleManager?.recordActionMilestone(msg)
                AgentRuntimeState.addFeedItem(FeedItemType.ACTION_MILESTONE, "📒 $msg")
                responseJson.put("ok", ok).put("message", msg)
            }
            "read_internal_notes" -> {
                val nTitle = call.args.optString("title", "")
                if (nTitle.isBlank()) {
                    val summary = internalNotesVault.listNotesSummary()
                    responseJson.put("ok", true).put("notes", summary)
                } else {
                    val (ok, txt) = internalNotesVault.readNote(nTitle)
                    responseJson.put("ok", ok).put("content", txt)
                }
            }
            "press_back" -> {
                val ok = acc?.pressBackGlobal() ?: false
                AgentRuntimeState.addFeedItem(FeedItemType.ACTION_MILESTONE, "◀️ बैक दबाया")
                responseJson.put("ok", ok)
            }
            "press_home" -> {
                val ok = acc?.pressHomeGlobal() ?: false
                AgentRuntimeState.addFeedItem(FeedItemType.ACTION_MILESTONE, "🏠 होम स्क्रीन पर गया")
                responseJson.put("ok", ok)
            }
            "read_screen" -> {
                val (pkg, txt) = acc?.readVisibleScreenText() ?: ("" to "Accessibility Service बंद है।")
                responseJson.put("package", pkg).put("text", txt.take(2500))
            }
            "remember_fact" -> {
                val key = call.args.optString("fact_key", "")
                val value = call.args.optString("fact_value", "")
                val cat = call.args.optString("category", "PREFERENCE")
                memoryLogger.saveUserFact(key, value, cat, pinned = true)
                AgentRuntimeState.addFeedItem(FeedItemType.ACTION_MILESTONE, "🧠 स्थायी याद किया: $key")
                responseJson.put("ok", true)
            }
            "plan_mission" -> {
                val mTitle = call.args.optString("title", mainGoal)
                val rawSteps = call.args.optString("steps_csv", "")
                val stepList = rawSteps.split("|", ",", "\n")
                    .map { it.trim() }
                    .filter { it.isNotEmpty() }
                memoryLogger.upsertMissionPlan(queueId, mTitle, mainGoal, stepList)
                AgentRuntimeState.addFeedItem(
                    FeedItemType.ACTION_MILESTONE,
                    "📋 मिशन प्लान बना (${stepList.size} चरण): $mTitle"
                )
                responseJson.put("ok", true).put("steps_count", stepList.size)
            }
            "update_mission_step" -> {
                val order = call.args.optInt("step_order", 1)
                val status = call.args.optString("status", "DONE")
                val note = call.args.optString("note", "")
                memoryLogger.markMissionStep(queueId, order, status, note)
                AgentRuntimeState.addFeedItem(
                    FeedItemType.ACTION_MILESTONE,
                    "☑️ चरण $order -> $status${if (note.isNotBlank()) " ($note)" else ""}"
                )
                responseJson.put("ok", true)
            }
            "update_memory" -> {
                val summary = call.args.optString("step_summary", "")
                val next = call.args.optString("next_action", "")
                val data = call.args.optString("saved_data", "")
                activeLifecycleManager?.recordActionMilestone("$summary -> $next")
                memoryLogger.updateMemory(
                    queueId = queueId,
                    mainGoal = mainGoal,
                    stepSummary = summary,
                    nextAction = next,
                    savedData = data,
                    resetCount = activeLifecycleManager?.getResetCount() ?: 0
                )
                responseJson.put("ok", true)
            }
            "pause_for_human" -> {
                val reason = call.args.optString("reason", "मानवीय सत्यापन आवश्यक")
                onPausedForHuman()
                acc?.setKillSwitchPaused(reason)
                AgentRuntimeState.setState(LiveConnectionState.PAUSED_NEEDS_HUMAN, reason)
                AgentRuntimeState.addFeedItem(FeedItemType.SYSTEM_ALERT, "⏸️ $reason")
                memoryLogger.setActiveMissionStatus(queueId, "PAUSED_HUMAN")
                responseJson.put("ok", true).put("paused", true)
                activeLiveClient?.sendToolResponse(call.id, call.name, responseJson)
                if (isUnattendedSchedule) {
                    serviceScope.launch {
                        delay(HITL_UNATTENDED_GRACE_MS)
                        if (!completionSignal.isCompleted) {
                            completionSignal.complete(TaskQueueStatus.NEEDS_HUMAN_REVIEW to reason)
                        }
                    }
                }
                return
            }
            "task_complete" -> {
                val summary = call.args.optString("summary", "कार्य पूर्ण हुआ।")
                if (!isUnattendedSchedule) {
                    // Manual Live mode NEVER terminates on AI's task_complete!
                    AgentRuntimeState.addFeedItem(FeedItemType.ACTION_MILESTONE, "✅ $summary (Jarvis अभी सक्रिय है)")
                    responseJson.put("ok", true)
                        .put("session_status", "stay_active_listening")
                        .put("note", "Keep session open and wait for the user's next instruction.")
                    activeLiveClient?.sendToolResponse(call.id, call.name, responseJson)
                    AgentRuntimeState.setState(LiveConnectionState.CONNECTED_LISTENING, "Jarvis लाइव • सुन रहा हूँ")
                    return
                }
                val remaining = memoryLogger.countRemainingSteps(queueId)
                if (remaining > 0) {
                    responseJson.put("ok", false)
                        .put("error", "अभी $remaining उप-कार्य बाकी हैं। कृपया पहले उन्हें पूरा करें।")
                    activeLiveClient?.sendToolResponse(call.id, call.name, responseJson)
                    return
                }
                memoryLogger.setActiveMissionStatus(queueId, "COMPLETED")
                AgentRuntimeState.addFeedItem(FeedItemType.ACTION_MILESTONE, "✅ $summary")
                responseJson.put("ok", true)
                activeLiveClient?.sendToolResponse(call.id, call.name, responseJson)
                completionSignal.complete(TaskQueueStatus.COMPLETED to summary)
                return
            }
            else -> {
                responseJson.put("ok", false).put("error", "Unknown tool ${call.name}")
            }
        }

        activeLiveClient?.sendToolResponse(call.id, call.name, responseJson)
        if (AgentRuntimeState.isSessionActive.value) {
            AgentRuntimeState.setState(LiveConnectionState.CONNECTED_LISTENING, "Jarvis लाइव • सुन रहा हूँ")
        }
    }

    /** Ultra-fast background HTML-to-text fetcher so research tasks run 10x faster than manual browser scrolling. */
    private fun fetchUrlCleanText(url: String): Pair<Boolean, String> {
        return try {
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/126.0 Mobile Safari/537.36")
                .build()
            turboHttpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    return false to "HTTP ${resp.code} त्रुटि"
                }
                val raw = resp.body?.string().orEmpty()
                val cleaned = raw
                    .replace(Regex("(?is)<script[^>]*>.*?</script>"), " ")
                    .replace(Regex("(?is)<style[^>]*>.*?</style>"), " ")
                    .replace(Regex("(?is)<svg[^>]*>.*?</svg>"), " ")
                    .replace(Regex("<[^>]+>"), " ")
                    .replace("&amp;", "&")
                    .replace("&lt;", "<")
                    .replace("&gt;", ">")
                    .replace("&quot;", "\"")
                    .replace(Regex("\\s+"), " ")
                    .trim()
                true to cleaned.take(4_500)
            }
        } catch (t: Throwable) {
            false to "वेब फेच विफल: ${t.message}"
        }
    }

    private fun stopActiveLiveTransport() {
        activeLifecycleManager?.stopSession()
        activeLifecycleManager = null
        activeAudioEngine?.stop()
        activeAudioEngine = null
        activeLiveClient?.closeCleanly()
        activeLiveClient = null
    }

    private fun acquireCpuWakeLock() {
        if (wakeLock?.isHeld == true) return
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "GkAiAgent::JarvisWakeLock").apply {
            acquire(12 * 60 * 60 * 1000L)
        }
    }

    private fun releaseCpuWakeLock() {
        if (wakeLock?.isHeld == true) {
            try {
                wakeLock?.release()
            } catch (_: Throwable) {
            }
        }
        wakeLock = null
    }

    private fun triggerWakeBridgeFullScreenIntent(taskTitle: String) {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val wakeIntent = Intent(this, WakeBridgeActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val fullScreenPendingIntent = PendingIntent.getActivity(
            this,
            5001,
            wakeIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val canFullScreen = Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE ||
            nm.canUseFullScreenIntent()

        val builder = NotificationCompat.Builder(this, CHANNEL_WAKE_ID)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle("GK Jarvis कार्य प्रारंभ")
            .setContentText(taskTitle)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setAutoCancel(true)
        if (canFullScreen) {
            builder.setFullScreenIntent(fullScreenPendingIntent, true)
        } else {
            builder.setContentIntent(fullScreenPendingIntent)
        }
        nm.notify(WAKE_NOTIFICATION_ID, builder.build())
    }

    private fun updateNotification(title: String, queuedCount: Int) {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(NOTIFICATION_ID, buildNotification(title, queuedCount))
    }

    private fun buildNotification(title: String, queuedCount: Int): Notification {
        val openAppIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val stopIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, AgentForegroundService::class.java).apply { action = ACTION_EMERGENCY_STOP },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val contentText = if (queuedCount > 0) {
            "प्रतीक्षा सूची में $queuedCount और कार्य"
        } else {
            "24×7 स्वायत्त Jarvis मोड सक्रिय"
        }
        return NotificationCompat.Builder(this, CHANNEL_SERVICE_ID)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle(title)
            .setContentText(contentText)
            .setOngoing(true)
            .setContentIntent(openAppIntent)
            .addAction(android.R.drawable.ic_delete, "तुरंत बंद करें", stopIntent)
            .build()
    }

    private fun createNotificationChannels() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(
            NotificationChannel(
                CHANNEL_SERVICE_ID,
                "GK Jarvis 24x7 सेवा",
                NotificationManager.IMPORTANCE_LOW
            )
        )
        nm.createNotificationChannel(
            NotificationChannel(
                CHANNEL_WAKE_ID,
                "शेड्यूल वेक और सुरक्षा अलर्ट",
                NotificationManager.IMPORTANCE_HIGH
            )
        )
    }

    companion object {
        private const val CHANNEL_SERVICE_ID = "gk_agent_fgs_channel"
        private const val CHANNEL_WAKE_ID = "gk_agent_wake_channel"
        private const val NOTIFICATION_ID = 1001
        private const val WAKE_NOTIFICATION_ID = 1002
        private const val TAMPER_NOTIFICATION_ID = 1003
        private const val HITL_UNATTENDED_GRACE_MS = 3 * 60 * 1000L

        const val ACTION_START_MANUAL_LIVE = "com.gkhackter.aiagent.ACTION_START_MANUAL_LIVE"
        const val ACTION_SEND_TEXT_COMMAND = "com.gkhackter.aiagent.ACTION_SEND_TEXT_COMMAND"
        const val ACTION_TOGGLE_MUTE = "com.gkhackter.aiagent.ACTION_TOGGLE_MUTE"
        const val ACTION_TOGGLE_SILENT_MODE = "com.gkhackter.aiagent.ACTION_TOGGLE_SILENT_MODE"
        const val ACTION_ENQUEUE_SCHEDULE = "com.gkhackter.aiagent.ACTION_ENQUEUE_SCHEDULE"
        const val ACTION_EMERGENCY_STOP = "com.gkhackter.aiagent.ACTION_EMERGENCY_STOP"

        const val EXTRA_TASK_TITLE = "extra_task_title"
        const val EXTRA_TASK_PROMPT = "extra_task_prompt"
        const val EXTRA_MAX_MINUTES = "extra_max_minutes"
        const val EXTRA_SCHEDULE_ID = "extra_schedule_id"
        const val EXTRA_MODE_TYPE = "extra_mode_type"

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
            val intent = Intent(context, AgentForegroundService::class.java).apply {
                action = ACTION_TOGGLE_MUTE
            }
            try {
                context.startForegroundService(intent)
            } catch (_: Throwable) {
                context.startService(intent)
            }
        }

        fun toggleSilentLibraryMode(context: Context) {
            val intent = Intent(context, AgentForegroundService::class.java).apply {
                action = ACTION_TOGGLE_SILENT_MODE
            }
            try {
                context.startForegroundService(intent)
            } catch (_: Throwable) {
                context.startService(intent)
            }
        }

        fun enqueueTask(
            context: Context,
            title: String,
            prompt: String,
            maxMinutes: Int = 60,
            scheduleId: Long? = null,
            modeType: String = AgentModeType.MODE_1_AI_CONTROL.name
        ) {
            val intent = Intent(context, AgentForegroundService::class.java).apply {
                action = ACTION_ENQUEUE_SCHEDULE
                putExtra(EXTRA_TASK_TITLE, title)
                putExtra(EXTRA_TASK_PROMPT, prompt)
                putExtra(EXTRA_MAX_MINUTES, maxMinutes)
                if (scheduleId != null) putExtra(EXTRA_SCHEDULE_ID, scheduleId)
                putExtra(EXTRA_MODE_TYPE, modeType)
            }
            context.startForegroundService(intent)
        }

        fun stopAll(context: Context) {
            val intent = Intent(context, AgentForegroundService::class.java).apply {
                action = ACTION_EMERGENCY_STOP
            }
            try {
                context.startService(intent)
            } catch (_: Throwable) {
                try {
                    context.startForegroundService(intent)
                } catch (_: Throwable) {
                }
            }
        }
    }
}
