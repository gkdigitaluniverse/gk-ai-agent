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
import com.gkhackter.aiagent.agent.TranscriptStreamBuffer
import com.gkhackter.aiagent.agent.ScreenChangeVerifier
import com.gkhackter.aiagent.agent.FeedItemType
import com.gkhackter.aiagent.agent.JarvisVisualState
import com.gkhackter.aiagent.agent.LiveConnectionState
import com.gkhackter.aiagent.agent.OrchestratorHardwareBridge
import com.gkhackter.aiagent.agent.RecurrenceCalculator
import com.gkhackter.aiagent.api.GeminiLiveClient
import com.gkhackter.aiagent.api.GeminiLiveListener
import com.gkhackter.aiagent.api.GeminiPlannerClient
import com.gkhackter.aiagent.api.LiveToolCall
import com.gkhackter.aiagent.api.ThreeGearModelRouter
import com.gkhackter.aiagent.api.SessionLifecycleManager
import com.gkhackter.aiagent.api.SupabaseRealtimeBridge
import com.gkhackter.aiagent.controller.FullDuplexAudioEngine
import com.gkhackter.aiagent.controller.HumanAlertSpeaker
import com.gkhackter.aiagent.controller.KillSwitchColorState
import com.gkhackter.aiagent.controller.TamperGuardController
import com.gkhackter.aiagent.controller.WakeWordController
import com.gkhackter.aiagent.data.AgentModeType
import com.gkhackter.aiagent.data.InternalNotesVault
import com.gkhackter.aiagent.data.RecurrenceType
import com.gkhackter.aiagent.data.ScheduleEntity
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
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit
import kotlin.random.Random

/**
 * 24x7 Autonomous GK Foreground Service (v4.2 — Phase 2 + Phase 3):
 * - Phase 2: Per-Chat isolated memory vs Global Profile memory, full Chat History persistence,
 *   and 7 background Self-App Control tools (schedules, watchdog, silent mode, language, status).
 * - Phase 3: Smart Autonomy + Sensitive-Data Pause-and-Ask Override (OTP strictly NEVER auto-filled),
 *   and Hands-Free "OK GK" Background Wake-Word with lock-screen awareness.
 */
class AgentForegroundService : Service() {

    private val screenChangeVerifier = ScreenChangeVerifier()

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var wakeLock: PowerManager.WakeLock? = null
    private var orchestrator: AgentOrchestrator? = null
    private var supabaseBridge: SupabaseRealtimeBridge? = null
    private var tamperGuard: TamperGuardController? = null
    private var alertSpeaker: HumanAlertSpeaker? = null
    private var wakeWordController: WakeWordController? = null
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
    @Volatile
    private var activeChatId: Long = 0L

    // Phase 3: Scoped 2-minute user-authorized override for non-OTP sensitive steps
    @Volatile
    private var sensitiveOverrideUntilMs: Long = 0L
    @Volatile
    private var pausedForOverridableSensitive: Boolean = false
    @Volatile
    private var isPausedForHumanFlag: Boolean = false

    override fun onCreate() {
        super.onCreate()
        createNotificationChannels()
        val app = GkAiAgentApp.instance
        val failover = app.threeGearRouter
        supabaseBridge = SupabaseRealtimeBridge(app.securePrefs)
        alertSpeaker = HumanAlertSpeaker(this)
        wakeWordController = WakeWordController(
            context = this,
            alertSpeaker = alertSpeaker!!,
            onWakeTriggered = { trailingCommand ->
                triggerWakeBridgeFullScreenIntent("जय श्री राम • GK सक्रिय")
                startManualLiveSession(trailingCommand)
            }
        )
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
                    if (app.securePrefs.wakeWordEnabled) {
                        wakeWordController?.resumeAfterLiveSession()
                    } else {
                        stopForeground(STOP_FOREGROUND_REMOVE)
                        stopSelf()
                    }
                }

                override fun cleanupOverlayWithoutLocking() {
                    disarmAntiTheft()
                    stopActiveLiveTransport()
                    releaseCpuWakeLock()
                    AgentAccessibilityService.instance?.hideAllOverlays()
                    if (app.securePrefs.wakeWordEnabled) {
                        wakeWordController?.resumeAfterLiveSession()
                    } else {
                        stopForeground(STOP_FOREGROUND_REMOVE)
                        stopSelf()
                    }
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
        val prefs = GkAiAgentApp.instance.securePrefs

        if (action == ACTION_EMERGENCY_STOP) {
            disarmAntiTheft()
            manualSessionJob?.cancel()
            manualSessionJob = null
            sensitiveOverrideUntilMs = 0L
            pausedForOverridableSensitive = false
            isPausedForHumanFlag = false
            activeCompletionSignal?.complete(TaskQueueStatus.FAILED to "यूज़र द्वारा स्टॉप किया गया।")
            orchestrator?.emergencyStopAll(lockScreen = false)
            stopActiveLiveTransport()
            activeQueueId = 0L
            activeChatId = 0L
            activeLifecycleManager?.clearGoalState()
            AgentRuntimeState.setFloatingBubbleActive(false)
            AgentRuntimeState.setActiveCheckpointSummary("")
            AgentAccessibilityService.instance?.hideAllOverlays()
            releaseCpuWakeLock()
            AgentRuntimeState.setState(LiveConnectionState.DISCONNECTED, "GK बंद किया गया")
            AgentRuntimeState.addFeedItem(FeedItemType.SYSTEM_ALERT, "🔴 सेशन बंद कर दिया गया।")
            if (prefs.wakeWordEnabled) {
                wakeWordController?.resumeAfterLiveSession()
                updateNotification("GK • 'जय श्री राम' सुन रहा है", 0)
            } else {
                wakeWordController?.stop()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
            return START_NOT_STICKY
        }

        if (action == ACTION_STOP_WAKE_WORD) {
            wakeWordController?.stop()
            if (!AgentRuntimeState.isSessionActive.value) {
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
            return START_NOT_STICKY
        }

        if (action == ACTION_TOGGLE_MUTE) {
            val nextMuted = !(activeAudioEngine?.isMuted() ?: false)
            activeAudioEngine?.setMuted(nextMuted)
            AgentRuntimeState.setMicMuted(nextMuted)
            return START_STICKY
        }

        if (action == ACTION_TOGGLE_SILENT_MODE) {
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

        val notifTitle = if (action == ACTION_START_WAKE_WORD) "GK • 'जय श्री राम' सुन रहा है" else "GK सक्रिय"
        val notification = buildNotification(notifTitle, 0)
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
            ACTION_START_WAKE_WORD -> {
                if (prefs.wakeWordEnabled && !AgentRuntimeState.isSessionActive.value) {
                    wakeWordController?.start()
                }
            }
            ACTION_START_WATCHDOG_BUBBLE -> {
                AgentRuntimeState.setFloatingBubbleActive(true)
                AgentAccessibilityService.instance?.showFloatingPill(
                    "⚡ वॉचडॉग + Next Step सक्रिय (0 API)",
                    KillSwitchColorState.GREEN_ACTIVE
                )
                updateNotification("⚡ GK वॉचडॉग + Next Step (0 API) सक्रिय", 0)
                AgentRuntimeState.addFeedItem(
                    FeedItemType.ACTION_MILESTONE,
                    "⚡ गोल घेरा सक्रिय — अब Gemini में 'अनुमति दें' और 'NEXT_STEP' 0-API ऑटोमेशन चालू है।"
                )
            }
            ACTION_START_MANUAL_LIVE -> {
                val initialText = intent.getStringExtra(EXTRA_TASK_PROMPT).orEmpty()
                startManualLiveSession(initialText)
            }
            ACTION_SEND_TEXT_COMMAND -> {
                val text = intent.getStringExtra(EXTRA_TASK_PROMPT).orEmpty()
                if (text.isNotBlank()) {
                    AgentRuntimeState.addFeedItem(FeedItemType.USER_TEXT, text)
                    checkAndApplySensitiveOverride(text)
                    activeLifecycleManager?.recordUserGoal(text)
                    serviceScope.launch {
                        val cid = GkAiAgentApp.instance.memoryLogger.ensureActiveChatSession(text)
                        activeChatId = cid
                        activeLifecycleManager?.updateActiveChatId(cid)
                        GkAiAgentApp.instance.memoryLogger.recordChatMessage(cid, FeedItemType.USER_TEXT, text)
                        GkAiAgentApp.instance.memoryLogger.appendTurnAndCompact(activeQueueId, "USER", text, cid)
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
            ACTION_RUN_MICRO_SCRIPT -> {
                val scriptId = intent.getLongExtra(EXTRA_SCRIPT_ID, -1L)
                if (scriptId > 0L) {
                    launchMicroAgentScript(scriptId)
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

    private fun checkAndApplySensitiveOverride(userText: String) {
        if (pausedForOverridableSensitive && SecurityGuardrail.detectUserSensitiveOverride(userText)) {
            sensitiveOverrideUntilMs = System.currentTimeMillis() + 120_000L
            pausedForOverridableSensitive = false
            isPausedForHumanFlag = false
            AgentAccessibilityService.instance?.updateFloatingPill("GK • अनुमति सक्रिय", KillSwitchColorState.GREEN_ACTIVE)
            AgentRuntimeState.setState(LiveConnectionState.EXECUTING_ACTION, "यूज़र अनुमति मिली — काम जारी")
            AgentRuntimeState.addFeedItem(
                FeedItemType.ACTION_MILESTONE,
                "🔓 आपकी स्पष्ट अनुमति मिली (2 मिनट) — गोपनीय चरण आगे बढ़ा रहा हूँ (OTP अभी भी ब्लॉक है)।"
            )
        }
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        wakeWordController?.stop()
        stopActiveLiveTransport()
        disarmAntiTheft()
        releaseCpuWakeLock()
        stopSelf()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        wakeWordController?.stop()
        alertSpeaker?.shutdown()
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
                    "Anti-theft lock triggered ($reason)",
                    activeChatId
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
            .setContentTitle("🔒 GK सुरक्षा लॉक")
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
        wakeWordController?.pauseForLiveSession()
        val failover = GkAiAgentApp.instance.threeGearRouter
        manualSessionJob = serviceScope.launch {
            acquireCpuWakeLock()
            try {
                runLiveSession(
                    queueId = 0L,
                    title = "लाइव GK सेशन",
                    initialPrompt = initialText,
                    isUnattendedSchedule = false,
                    maxDurationMinutes = 720,
                    failover = failover
                )
            } finally {
                releaseCpuWakeLock()
                if (GkAiAgentApp.instance.securePrefs.wakeWordEnabled) {
                    wakeWordController?.resumeAfterLiveSession()
                }
            }
        }
    }

    private suspend fun runLiveSession(
        queueId: Long,
        title: String,
        initialPrompt: String,
        isUnattendedSchedule: Boolean,
        maxDurationMinutes: Int,
        failover: ThreeGearModelRouter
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
        sensitiveOverrideUntilMs = 0L
        pausedForOverridableSensitive = false
        isPausedForHumanFlag = false

        // Phase 2: Resolve Fresh New Chat vs Resumed Old Chat
        val isFreshNewChat = if (!isUnattendedSchedule) {
            val currentId = AgentRuntimeState.activeChatId.value
            if (currentId <= 0L) {
                activeChatId = app.memoryLogger.ensureActiveChatSession(initialPrompt)
                true
            } else {
                activeChatId = currentId
                val existingSession = app.database.agentDao().getChatSession(currentId)
                existingSession?.compressedMemory.isNullOrBlank()
            }
        } else {
            activeChatId = 0L
            false
        }

        val selectedModel = failover.selectGear3LiveVoice()
        AgentRuntimeState.setState(
            LiveConnectionState.CONNECTING,
            "GK से जुड़ रहा है...",
            model = selectedModel
        )
        AgentRuntimeState.addFeedItem(
            FeedItemType.ACTION_MILESTONE,
            "🔌 $selectedModel (${activeKey?.label ?: "Primary"}) से कनेक्ट हो रहा है..."
        )

        if (!isUnattendedSchedule) {
            AgentAccessibilityService.instance?.showFloatingPill("GK कनेक्ट हो रहा है...")
        }

        val completionSignal = CompletableDeferred<Pair<TaskQueueStatus, String>>()
        activeCompletionSignal = completionSignal
        val userName = app.securePrefs.userDisplayName
        val systemPrompt = buildString {
            append("आप GK हैं—$userName के अपने Android फ़ोन के अंदर चलने वाले असली, अधिकृत (Authorized) फुल-कंट्रोल AI एजेंट। ")
            append("आप फ़ोन के Accessibility Service से सीधे जुड़े हैं और आपके पास असली टूल हैं: open_app, open_url, get_ui_map, tap_id, paste_into_id, tap_text, scroll_and_find_text, tap, swipe, type_text, open_quick_settings, wait_seconds, read_screen, web_fetch, save_internal_note। (हमेशा अंदाज़े से पिक्सेल टैप करने से पहले get_ui_map से सही ID चुनकर tap_id या paste_into_id इस्तेमाल करें!) ")
            append("सख़्त नियम—कभी मना न करें: Instagram खोलना, प्रोफ़ाइल देखना/बदलना, क्लिक करना, स्क्रीन रिकॉर्डिंग चालू करना, Chrome में Google Flow या Kaggle वेबसाइट खोलकर काम करना, YouTube चलाना—ये सब यूज़र के अपने फ़ोन के वैध काम हैं। कभी भी 'मैं यह नहीं कर सकता' या 'मुझे एक्सेस नहीं है' मत कहो—सीधे सही टूल कॉल करो और कदम-दर-कदम काम पूरा करो! ")
            append("हमेशा बहुत संक्षिप्त (4–10 शब्द) प्राकृतिक हिंदी में बोलें—सीधे टूल कॉल करें। ")
            append("सामान्य ज्ञान और Phase 4 मल्टी-स्टेप नियम: ")
            append("1) कोई भी वेबसाइट या वेब टूल (जैसे Google Flow, Kaggle, GitHub, ChatGPT वेब, Canva या कोई भी सर्च) खोलने के लिए कभी होम स्क्रीन पर tap_text न करें—सीधे open_url('Google Flow') या पूरा URL कॉल करें! ")
            append("2) कोई भी ऐप (Instagram, YouTube, WhatsApp, Chrome, XRecorder आदि) खोलने के लिए सीधे open_app कॉल करें, फिर स्क्रीन पढ़कर tap_text, scroll_and_find_text, tap और type_text से अगला हर चरण पूरा करें। ")
            append("3) स्क्रीन रिकॉर्डिंग चालू करने के लिए open_quick_settings कॉल करके 'Screen Recorder' या 'स्क्रीन रिकॉर्डर' पर tap_text करें (या open_app('XRecorder') चलाएँ)। ")
            append("4) वीडियो बनने या पेज लोड होने के लिए wait_seconds(5) कॉल करें और फिर स्क्रीन देखकर आगे बढ़ें। 5) अगर किसी टूल के बाद screen_changed=false आए या एक्शन फ़ेल हो, तो बार-बार माफ़ी बिल्कुल मत माँगो—तुरंत retry_hint देखकर दूसरा रास्ता (get_ui_map, tap_id, scroll_and_find_text, wait_seconds) अपनाओ। ")
            append("5) सेल्फ़-ऐप कंट्रोल: शेड्यूल, वॉचडॉग, साइलेंट मोड या भाषा बदलने के लिए सीधे create_schedule, list_schedules, delete_schedule, set_watchdog_mode, set_silent_mode, set_app_language या get_app_status कॉल करें। ")
            append("6) सुरक्षा नियम: पुरानी Google Keep नोट या API Key कभी ओवरराइट न करें (पहले save_internal_note इस्तेमाल करें)। OTP कभी ऑटो-फ़िल न करें! बैंकिंग/पासवर्ड/लॉगिन स्क्रीन पर पहले रुककर कहें 'यहाँ आपकी गोपनीय जानकारी है, कृपया आप खुद कर लें।'—और तभी आगे बढ़ें जब यूज़र कहे 'मेरे पास टाइम नहीं है, तुम ही कर दो'। ")
            append("7) नई चैट में कभी पुराने अधूरे काम पर वापस न जाएँ। ")
            if (!isUnattendedSchedule) {
                append("महत्वपूर्ण: काम पूरा होने पर भी सेशन बंद न करें—सक्रिय रहकर अगले निर्देश की प्रतीक्षा करें।")
            } else {
                append("महत्वपूर्ण: सभी निर्धारित उप-कार्य पूरे होने और सत्यापित होने के बाद ही task_complete कॉल करें।")
            }
        }

        var lastActivityMs = System.currentTimeMillis()
        var lastToolCallMs = 0L
        var autoContinueNudges = 0
        var autoContinueJob: Job? = null

        val liveClient = GeminiLiveClient(object : GeminiLiveListener {
            override fun onSetupComplete() {
                lastActivityMs = System.currentTimeMillis()
                val activeNow = activeLifecycleManager?.getCurrentModelId()?.ifBlank { failover.selectGear3LiveVoice() }
                    ?: failover.selectGear3LiveVoice()
                AgentRuntimeState.setState(
                    LiveConnectionState.CONNECTED_LISTENING,
                    if (isUnattendedSchedule) "शेड्यूल सक्रिय: $title" else "GK लाइव • सुन रहा हूँ",
                    model = activeNow
                )
                val isFirstConnect = (activeLifecycleManager?.getResetCount() ?: 0) == 0
                if (isFirstConnect) {
                    AgentRuntimeState.addFeedItem(
                        FeedItemType.ACTION_MILESTONE,
                        "✅ GK लाइव तैयार है ($activeNow) — बोलें या स्क्रीन पर काम दें।"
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
                                    val steps = planner.createPlan(initialPrompt, key)
                                    if (steps.isNotEmpty()) {
                                        app.memoryLogger.upsertMissionPlan(
                                            queueId,
                                            title.ifBlank { "ऑटो-प्लान मिशन" },
                                            initialPrompt,
                                            steps.map { "${it.targetApp}: ${it.instruction}" }
                                        )
                                        AgentRuntimeState.addFeedItem(
                                            FeedItemType.ACTION_MILESTONE,
                                            "🧠 स्मार्ट प्लानर: ${steps.size} सुरक्षित चरण तैयार!"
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
                        "🔄 9.5m सेशन रीफ़्रेश पूरा — चैट मेमोरी से काम जारी।"
                    )
                }
                AgentAccessibilityService.instance?.updateFloatingPill(
                    if (isUnattendedSchedule) title else "GK • लाइव",
                    KillSwitchColorState.GREEN_ACTIVE
                )
                activeLifecycleManager?.onSetupComplete()
            }

            override fun onAudioOutputPcm24k(pcmBytes: ByteArray) {
                lastActivityMs = System.currentTimeMillis()
                if (!AgentRuntimeState.isSilentLibraryMode.value) {
                    AgentRuntimeState.setState(LiveConnectionState.AI_SPEAKING, "GK बोल रहा है...")
                }
                activeAudioEngine?.playPcm24k(pcmBytes)
            }

            private val transcriptBuffer = TranscriptStreamBuffer()

            private fun flushUserTurnToDb() {
                val completeUser = transcriptBuffer.flushUserTurn() ?: return
                checkAndApplySensitiveOverride(completeUser)
                activeLifecycleManager?.recordUserGoal(completeUser)
                serviceScope.launch {
                    if (!isUnattendedSchedule) {
                        val cid = app.memoryLogger.ensureActiveChatSession(completeUser)
                        activeChatId = cid
                        activeLifecycleManager?.updateActiveChatId(cid)
                        app.memoryLogger.recordChatMessage(cid, FeedItemType.USER_VOICE, completeUser)
                    }
                    app.memoryLogger.appendTurnAndCompact(queueId, "USER", completeUser, activeChatId)
                }
            }

            private fun flushAssistantTurnToDb() {
                val completeAi = transcriptBuffer.flushAssistantTurn() ?: return
                serviceScope.launch {
                    if (!isUnattendedSchedule && activeChatId > 0L) {
                        app.memoryLogger.recordChatMessage(activeChatId, FeedItemType.AI_REPLY, completeAi)
                    }
                    app.memoryLogger.appendTurnAndCompact(queueId, "GK", completeAi, activeChatId)
                }
            }

            override fun onTurnComplete() {
                lastActivityMs = System.currentTimeMillis()
                flushUserTurnToDb()
                flushAssistantTurnToDb()
                if (!isPausedForHumanFlag && AgentRuntimeState.isSessionActive.value) {
                    AgentRuntimeState.setState(
                        LiveConnectionState.CONNECTED_LISTENING,
                        if (isUnattendedSchedule) "शेड्यूल सक्रिय: $title" else "GK लाइव • सुन रहा हूँ"
                    )
                    autoContinueJob?.cancel()
                    autoContinueJob = serviceScope.launch {
                        delay(2_000L)
                        if (isPausedForHumanFlag || completionSignal.isCompleted || !AgentRuntimeState.isSessionActive.value) return@launch
                        val remaining = runCatching { app.memoryLogger.countRemainingSteps(queueId) }.getOrDefault(0)
                        val idleSinceTool = System.currentTimeMillis() - lastToolCallMs
                        if (remaining > 0 && idleSinceTool >= 1_900L && autoContinueNudges < 8 && activeLiveClient?.isReady() == true) {
                            autoContinueNudges++
                            val acc = AgentAccessibilityService.instance
                            val (pkg, snippet) = acc?.readVisibleScreenText() ?: ("" to "")
                            acc?.captureCompressedScreenshot(maxDimensionPx = 768) { jpeg ->
                                if (jpeg != null) activeLiveClient?.sendCompressedScreenshot(jpeg)
                            }
                            activeLiveClient?.sendTextInstruction(
                                "[AUTO-CONTINUE] अभी $remaining चरण बाकी हैं। बिना रुके तुरंत अगला टूल कॉल करो! स्क्रीन: $pkg (${snippet.take(180)})"
                            )
                        }
                    }
                }
            }

            override fun onUserTranscript(text: String) {
                lastActivityMs = System.currentTimeMillis()
                if (transcriptBuffer.hasPendingAssistant()) {
                    flushAssistantTurnToDb()
                }
                val (itemId, merged) = transcriptBuffer.appendUserChunk(text)
                if (merged.isNotBlank()) {
                    AgentRuntimeState.upsertStreamingFeedItem(FeedItemType.USER_VOICE, merged, itemId)
                    checkAndApplySensitiveOverride(merged)
                }
            }

            override fun onAssistantTranscript(text: String) {
                lastActivityMs = System.currentTimeMillis()
                if (transcriptBuffer.hasPendingUser()) {
                    flushUserTurnToDb()
                }
                val (itemId, merged) = transcriptBuffer.appendAssistantChunk(text)
                if (merged.isNotBlank()) {
                    AgentRuntimeState.upsertStreamingFeedItem(FeedItemType.AI_REPLY, merged, itemId)
                }
            }

            override fun onToolCall(call: LiveToolCall) {
                lastActivityMs = System.currentTimeMillis()
                flushUserTurnToDb()
                flushAssistantTurnToDb()
                lastToolCallMs = lastActivityMs
                autoContinueNudges = 0
                autoContinueJob?.cancel()
                serviceScope.launch {
                    handleLiveToolCall(
                        call = call,
                        queueId = queueId,
                        mainGoal = initialPrompt.ifBlank { title },
                        isUnattendedSchedule = isUnattendedSchedule,
                        onPausedForHuman = { isPausedForHumanFlag = true },
                        completionSignal = completionSignal
                    )
                }
            }

            override fun onInterrupted() {
                flushAssistantTurnToDb()
                activeAudioEngine?.flushOutputOnBargeIn()
                AgentRuntimeState.setState(LiveConnectionState.CONNECTED_LISTENING, "GK • सुन रहा हूँ")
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
                flushUserTurnToDb()
                flushAssistantTurnToDb()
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
                if (!isAutoMuted && !isPausedForHumanFlag && AgentRuntimeState.isSessionActive.value) {
                    AgentRuntimeState.setState(
                        LiveConnectionState.CONNECTED_LISTENING,
                        if (isUnattendedSchedule) "शेड्यूल सक्रिय: $title" else "GK लाइव • सुन रहा हूँ"
                    )
                }
            }
        )
        activeAudioEngine = audioEngine
        val startUnmuted = !isUnattendedSchedule
        audioEngine.start(startUnmuted = startUnmuted)
        AgentRuntimeState.setMicMuted(!startUnmuted)

        ScreenCaptureService.frameListener = { jpegBytes ->
            liveClient.sendCompressedScreenshot(jpegBytes)
        }

        val lifecycleManager = SessionLifecycleManager(
            scope = serviceScope,
            prefs = app.securePrefs,
            router = failover,
            keyPool = keyPool,
            memoryLogger = app.memoryLogger,
            liveClient = liveClient,
            onRequestFreshScreenshot = {
                AgentAccessibilityService.instance?.captureCompressedScreenshot(
                    maxDimensionPx = 768,
                    onSecureWindowDetected = {
                        if (isUnattendedSchedule && !isPausedForHumanFlag) {
                            isPausedForHumanFlag = true
                            AgentAccessibilityService.instance?.setKillSwitchPaused("सुरक्षित स्क्रीन (FLAG_SECURE)")
                            serviceScope.launch {
                                delay(HITL_UNATTENDED_GRACE_MS)
                                if (isPausedForHumanFlag && !completionSignal.isCompleted) {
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
            allowTaskCompleteTool = isUnattendedSchedule,
            chatId = activeChatId,
            freshNewChat = isFreshNewChat
        )

        val monitorJob = serviceScope.launch {
            val deadline = if (isUnattendedSchedule) {
                System.currentTimeMillis() + maxDurationMinutes.coerceAtLeast(1) * 60_000L
            } else {
                Long.MAX_VALUE
            }

            while (isActive && !completionSignal.isCompleted && System.currentTimeMillis() < deadline) {
                delay(Random.nextLong(2_200L, 3_200L))
                if (isPausedForHumanFlag) continue

                val acc = AgentAccessibilityService.instance
                if (acc != null) {
                    val (pkg, visibleText) = acc.readVisibleScreenText()
                    val overrideActive = System.currentTimeMillis() < sensitiveOverrideUntilMs
                    val guard = SecurityGuardrail.evaluateScreenAndAction(
                        packageName = pkg,
                        visibleText = visibleText,
                        setupCompleted = app.securePrefs.setupCompleted,
                        sensitiveOverrideActive = overrideActive
                    )
                    if (!guard.isAllowed) {
                        isPausedForHumanFlag = true
                        pausedForOverridableSensitive = guard.isUserOverridable
                        acc.setKillSwitchPaused(guard.reason)
                        AgentRuntimeState.setState(LiveConnectionState.PAUSED_NEEDS_HUMAN, guard.reason)
                        AgentRuntimeState.addFeedItem(FeedItemType.SYSTEM_ALERT, "🛑 ${guard.reason}")
                        if (guard.isUserOverridable && !AgentRuntimeState.isSilentLibraryMode.value) {
                            alertSpeaker?.speak("यहाँ आपकी गोपनीय जानकारी है, कृपया आप खुद कर लें।")
                        }
                        if (isUnattendedSchedule) {
                            launch {
                                delay(HITL_UNATTENDED_GRACE_MS)
                                if (isPausedForHumanFlag && !completionSignal.isCompleted) {
                                    completionSignal.complete(TaskQueueStatus.NEEDS_HUMAN_REVIEW to guard.reason)
                                }
                            }
                        }
                        continue
                    }

                    if (app.securePrefs.mode1Enabled && liveClient.isReady() && !audioEngine.isAiSpeaking()) {
                        acc.captureCompressedScreenshot(maxDimensionPx = 768) { jpeg ->
                            if (jpeg != null) {
                                lastActivityMs = System.currentTimeMillis()
                                liveClient.sendCompressedScreenshot(jpeg)
                            }
                        }
                    }
                }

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
        val app = GkAiAgentApp.instance
        val memoryLogger = app.memoryLogger
        val dao = app.database.agentDao()

        when (call.name) {
            // === GK v5.0 Step 2: 0-API Local Micro-Agent Script Creation ===
            "create_automation_script" -> {
                val sName = call.args.optString("name", "GK माइक्रो स्क्रिप्ट").ifBlank { "GK माइक्रो स्क्रिप्ट" }
                val sDesc = call.args.optString("description", "")
                val sTrigger = call.args.optString("triggerType", "MANUAL_RUN").uppercase()
                val sTriggerVal = call.args.optString("triggerValue", "")
                val sPkg = call.args.optString("targetPackage", "")
                val sSteps = call.args.optString("stepsJson", "[]")
                val scriptEntity = com.gkhackter.aiagent.data.AutomationScriptEntity(
                    name = sName,
                    description = sDesc,
                    triggerType = sTrigger,
                    triggerValue = sTriggerVal,
                    targetPackage = sPkg,
                    stepsJson = sSteps,
                    isEnabled = true
                )
                val newId = dao.insertAutomationScript(scriptEntity)
                val msg = "0-API माइक्रो-एजेंट स्क्रिप्ट '$sName' सेव हो गई (#$newId)।"
                AgentRuntimeState.addFeedItem(FeedItemType.ACTION_MILESTONE, msg)
                responseJson.put("ok", true).put("scriptId", newId).put("message", msg)
            }

            // === GK v5.0 Step 3: Text-First Batched Actions (2-5 actions per call) ===
            "execute_batch_actions" -> {
                val rawJson = call.args.optString("actionsJson", "[]")
                val actions = com.gkhackter.aiagent.agent.BatchActionExecutor.parseBatchActions(rawJson)
                val acc = AgentAccessibilityService.instance
                if (acc == null || actions.isEmpty()) {
                    responseJson.put("ok", false).put("error", "एक्सेसिबिलिटी उपलब्ध नहीं या बैच खाली है")
                } else {
                    val driver = object : com.gkhackter.aiagent.agent.BatchActionDriver {
                        override suspend fun tapNodeByIndex(index: Int): Boolean {
                            val (_, nodes) = acc.collectIndexedUiNodes()
                            val n = nodes.firstOrNull { it.index == index } ?: return false
                            acc.performHumanTap(n.centerX.toFloat(), n.centerY.toFloat())
                            return true
                        }
                        override suspend fun tapCoordinates(x: Int, y: Int): Boolean {
                            if (x < 0 || y < 0) return false
                            acc.performHumanTap(x.toFloat(), y.toFloat())
                            return true
                        }
                        override suspend fun universalTypeText(index: Int, text: String): Boolean =
                            acc.universalPasteAndVerify(index, text)
                        override suspend fun swipeDirection(direction: String): Boolean =
                            acc.executeLocalMicroStep(com.gkhackter.aiagent.agent.MicroScriptStep(action = "swipe", targetText = direction))
                        override suspend fun openAppByName(appName: String): Boolean =
                            acc.openAppByName(appName).first
                        override suspend fun pressBack(): Boolean = acc.pressBackGlobal()
                        override fun isGuardrailBlocked(): String? {
                            val (pkg, nodes) = acc.collectIndexedUiNodes()
                            val txt = nodes.joinToString(" ") { it.label }
                            val res = SecurityGuardrail.evaluateScreenAndAction(pkg, txt, false)
                            return if (res.isAllowed) null else res.reason
                        }
                    }
                    val report = com.gkhackter.aiagent.agent.BatchActionExecutor.executeBatch(actions, driver)
                    responseJson
                        .put("ok", report.abortedReason.isEmpty())
                        .put("executedCount", report.executedCount)
                        .put("needsSetOfMark", report.needsSetOfMark)
                        .put("abortedReason", report.abortedReason)
                }
            }

            // === GK v5.0 Step 4: Mandatory AI Final Verification Gate (VERIFY_COMPLETE) ===
            "verify_complete" -> {
                val goal = call.args.optString("goal", "").ifBlank { mainGoal }
                val summary = call.args.optString("summary", "")
                val acc = AgentAccessibilityService.instance
                val uiMap = acc?.buildCompactUiMapV5().orEmpty()
                val audit = app.plannerClient.verifyTaskComplete(goal, uiMap, summary)
                val cp = app.longHorizonStateMachine.startOrResume(activeQueueId.coerceAtLeast(1L), goal)
                val updated = app.longHorizonStateMachine.applyVerificationGate(cp, audit)
                AgentRuntimeState.setActiveCheckpointSummary("${updated.status}: ${audit.reason}")
                responseJson
                    .put("verified", audit.verified)
                    .put("reason", audit.reason)
                    .put("missingRequirement", audit.missingRequirement)
            }
            // === Phase 2: Background Self-App Control Tools ===
            "create_schedule" -> {
                val sTitle = call.args.optString("title", "GK ऑटो कार्य").ifBlank { "GK ऑटो कार्य" }
                val sPrompt = call.args.optString("prompt_text", "").trim()
                val hour = call.args.optInt("hour", 22).coerceIn(0, 23)
                val minute = call.args.optInt("minute", 0).coerceIn(0, 59)
                val recRaw = call.args.optString("recurrence_type", "DAILY").uppercase()
                val rec = runCatching { RecurrenceType.valueOf(recRaw) }.getOrDefault(RecurrenceType.DAILY)
                val maxMins = call.args.optInt("max_duration_minutes", 60).coerceIn(5, 720)
                if (sPrompt.isEmpty()) {
                    responseJson.put("ok", false).put("error", "prompt_text खाली नहीं हो सकता")
                } else {
                    val nextTrigger = RecurrenceCalculator.computeNextTriggerEpochMs(
                        recurrenceType = rec,
                        hour = hour,
                        minute = minute
                    )
                    val entity = ScheduleEntity(
                        title = sTitle,
                        promptText = sPrompt,
                        recurrenceType = rec.name,
                        triggerHour = hour,
                        triggerMinute = minute,
                        maxDurationMinutes = maxMins,
                        isEnabled = true,
                        nextTriggerEpochMs = nextTrigger
                    )
                    val newId = dao.insertSchedule(entity)
                    ScheduleAlarmManager.scheduleAlarm(this, entity.copy(scheduleId = newId))
                    val timeStr = String.format("%02d:%02d", hour, minute)
                    val msg = "⏰ शेड्यूल सेट हो गया (#$newId): '$sTitle' ($timeStr, $maxMins मिनट)"
                    AgentRuntimeState.addFeedItem(FeedItemType.ACTION_MILESTONE, msg)
                    if (activeChatId > 0L) memoryLogger.recordChatMessage(activeChatId, FeedItemType.ACTION_MILESTONE, msg)
                    responseJson.put("ok", true).put("schedule_id", newId).put("message", msg)
                }
            }
            "list_schedules" -> {
                val all = dao.getAllSchedules()
                val arr = JSONArray()
                all.forEach { s ->
                    arr.put(
                        JSONObject()
                            .put("schedule_id", s.scheduleId)
                            .put("title", s.title)
                            .put("time", String.format("%02d:%02d", s.triggerHour, s.triggerMinute))
                            .put("recurrence", s.recurrenceType)
                            .put("max_duration_minutes", s.maxDurationMinutes)
                            .put("enabled", s.isEnabled)
                    )
                }
                responseJson.put("ok", true).put("count", all.size).put("schedules", arr)
            }
            "delete_schedule" -> {
                val sid = call.args.optLong("schedule_id", -1L)
                if (sid <= 0L) {
                    responseJson.put("ok", false).put("error", "सही schedule_id दें")
                } else {
                    ScheduleAlarmManager.cancelAlarm(this, sid)
                    val deleted = dao.deleteScheduleById(sid)
                    val msg = if (deleted > 0) "🗑️ शेड्यूल #$sid हटाया गया।" else "शेड्यूल #$sid नहीं मिला।"
                    AgentRuntimeState.addFeedItem(FeedItemType.ACTION_MILESTONE, msg)
                    responseJson.put("ok", deleted > 0).put("message", msg)
                }
            }
            "set_watchdog_mode" -> {
                val enabled = call.args.optBoolean("enabled", true)
                app.securePrefs.mode2Enabled = enabled
                AgentRuntimeState.syncMode2(enabled)
                val msg = if (enabled) "⚡ Gemini परमिशन वॉचडॉग (0-API) चालू किया गया।" else "⚡ Gemini परमिशन वॉचडॉग बंद किया गया।"
                AgentRuntimeState.addFeedItem(FeedItemType.ACTION_MILESTONE, msg)
                responseJson.put("ok", true).put("enabled", enabled).put("message", msg)
            }
            "set_silent_mode" -> {
                val enabled = call.args.optBoolean("enabled", false)
                app.securePrefs.silentLibraryMode = enabled
                AgentRuntimeState.setSilentLibraryMode(enabled)
                if (enabled) activeAudioEngine?.flushOutputOnBargeIn()
                val msg = if (enabled) "🔇 लाइब्रेरी साइलेंट मोड चालू।" else "🔊 लाउडस्पीकर आवाज़ चालू।"
                AgentRuntimeState.addFeedItem(FeedItemType.ACTION_MILESTONE, msg)
                responseJson.put("ok", true).put("enabled", enabled).put("message", msg)
            }
            "set_app_language" -> {
                val rawLang = call.args.optString("language", "hi").lowercase()
                val norm = if (rawLang.startsWith("en")) "en" else "hi"
                app.securePrefs.appLanguage = norm
                AgentRuntimeState.syncLanguage(norm)
                val msg = if (norm == "en") "🌐 App language switched to English." else "🌐 ऐप की भाषा हिंदी कर दी गई।"
                AgentRuntimeState.addFeedItem(FeedItemType.ACTION_MILESTONE, msg)
                responseJson.put("ok", true).put("language", norm).put("message", msg)
            }
            "get_app_status" -> {
                val schedulesCount = dao.getEnabledSchedules().size
                val keysCount = app.securePrefs.getApiKeyPool().count { it.enabled }
                responseJson
                    .put("ok", true)
                    .put("active_chat_id", activeChatId)
                    .put("active_chat_title", AgentRuntimeState.activeChatTitle.value)
                    .put("mode1_ai_enabled", app.securePrefs.mode1Enabled)
                    .put("mode2_watchdog_enabled", app.securePrefs.mode2Enabled)
                    .put("silent_library_mode", app.securePrefs.silentLibraryMode)
                    .put("wake_word_enabled", app.securePrefs.wakeWordEnabled)
                    .put("app_language", app.securePrefs.appLanguage)
                    .put("enabled_api_keys", keysCount)
                    .put("enabled_schedules", schedulesCount)
            }

            // === Core Device Automation & Phase 4 Multi-App/Web Tools ===
            "open_app" -> {
                val appName = call.args.optString("app_name", "")
                AgentRuntimeState.setState(LiveConnectionState.EXECUTING_ACTION, "$appName खोल रहा हूँ...")
                val (ok, msg) = acc?.openAppByName(appName) ?: (false to "Accessibility Service चालू नहीं है।")
                activeLifecycleManager?.recordActionMilestone(msg)
                val logLine = "🚀 $msg"
                AgentRuntimeState.addFeedItem(FeedItemType.ACTION_MILESTONE, logLine)
                if (!isUnattendedSchedule && activeChatId > 0L) memoryLogger.recordChatMessage(activeChatId, FeedItemType.ACTION_MILESTONE, logLine)
                if (ok && acc != null) {
                    delay(550L)
                    val (pkg, snippet) = acc.readVisibleScreenText()
                    responseJson.put("post_package", pkg).put("post_screen_snippet", snippet.take(700))
                    acc.captureCompressedScreenshot(maxDimensionPx = 768) { jpeg ->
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
                if (!isUnattendedSchedule && activeChatId > 0L) memoryLogger.recordChatMessage(activeChatId, FeedItemType.ACTION_MILESTONE, "⚡ $msg")
                if (ok && acc != null) {
                    delay(450L)
                    val (pkg, snippet) = acc.readVisibleScreenText()
                    responseJson.put("post_package", pkg).put("post_screen_snippet", snippet.take(500))
                    acc.captureCompressedScreenshot(maxDimensionPx = 768) { jpeg ->
                        if (jpeg != null) activeLiveClient?.sendCompressedScreenshot(jpeg)
                    }
                }
                responseJson.put("ok", ok).put("message", msg)
            }
            "tap_text" -> {
                val targetText = call.args.optString("text", "")
                val label = call.args.optString("label", "'$targetText' क्लिक")
                val (beforePkg, beforeText) = acc?.readVisibleScreenText() ?: ("" to "")
                AgentRuntimeState.setState(LiveConnectionState.EXECUTING_ACTION, "⚡ $label")
                val (ok, msg) = acc?.tapElementByText(targetText) ?: (false to "Accessibility Service चालू नहीं है।")
                activeLifecycleManager?.recordActionMilestone(msg)
                AgentRuntimeState.addFeedItem(FeedItemType.ACTION_MILESTONE, "⚡ $msg")
                if (!isUnattendedSchedule && activeChatId > 0L) memoryLogger.recordChatMessage(activeChatId, FeedItemType.ACTION_MILESTONE, "⚡ $msg")
                if (acc != null) {
                    delay(260L)
                    val (pkg, snippet) = acc.readVisibleScreenText()
                    val v = screenChangeVerifier.verify(beforePkg, beforeText, pkg, snippet)
                    responseJson.put("post_package", pkg)
                        .put("post_screen_snippet", snippet.take(500))
                        .put("screen_changed", v.screenChanged)
                    if (v.retryHint != null) responseJson.put("retry_hint", v.retryHint)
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
                val (beforePkg, beforeText) = acc?.readVisibleScreenText() ?: ("" to "")
                AgentRuntimeState.setState(LiveConnectionState.EXECUTING_ACTION, label)
                activeLifecycleManager?.recordActionMilestone(label)
                AgentRuntimeState.addFeedItem(FeedItemType.ACTION_MILESTONE, "👆 $label")
                if (!isUnattendedSchedule && activeChatId > 0L) memoryLogger.recordChatMessage(activeChatId, FeedItemType.ACTION_MILESTONE, "👆 $label")
                acc?.performHumanTap(nx / 1000f * dm.widthPixels, ny / 1000f * dm.heightPixels)
                if (acc != null) {
                    delay(260L)
                    val (pkg, snippet) = acc.readVisibleScreenText()
                    val v = screenChangeVerifier.verify(beforePkg, beforeText, pkg, snippet)
                    responseJson.put("post_package", pkg)
                        .put("post_screen_snippet", snippet.take(500))
                        .put("screen_changed", v.screenChanged)
                    if (v.retryHint != null) responseJson.put("retry_hint", v.retryHint)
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
                if (!isUnattendedSchedule && activeChatId > 0L) memoryLogger.recordChatMessage(activeChatId, FeedItemType.ACTION_MILESTONE, "↕️ $label")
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
                val typeLog = if (ok) "⌨️ टाइप किया: ${text.take(40)}" else msg
                val typeKind = if (ok) FeedItemType.ACTION_MILESTONE else FeedItemType.SYSTEM_ALERT
                AgentRuntimeState.addFeedItem(typeKind, typeLog)
                if (!isUnattendedSchedule && activeChatId > 0L) memoryLogger.recordChatMessage(activeChatId, typeKind, typeLog)
                responseJson.put("ok", ok).put("message", msg)
            }
            "save_internal_note" -> {
                val nTitle = call.args.optString("title", "GK_Research")
                val nContent = call.args.optString("content", "")
                val nAppend = call.args.optBoolean("append", true)
                val (ok, msg) = internalNotesVault.saveOrAppendNote(nTitle, nContent, nAppend)
                activeLifecycleManager?.recordActionMilestone(msg)
                AgentRuntimeState.addFeedItem(FeedItemType.ACTION_MILESTONE, "📒 $msg")
                if (!isUnattendedSchedule && activeChatId > 0L) memoryLogger.recordChatMessage(activeChatId, FeedItemType.ACTION_MILESTONE, "📒 $msg")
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
                if (!isUnattendedSchedule && activeChatId > 0L) memoryLogger.recordChatMessage(activeChatId, FeedItemType.ACTION_MILESTONE, "🏠 होम स्क्रीन पर गया")
                responseJson.put("ok", ok)
            }
            "open_quick_settings" -> {
                val ok = acc?.openQuickSettingsGlobal() ?: false
                val msg = if (ok) "⚙️ क्विक सेटिंग्स पैनल खोला गया।" else "क्विक सेटिंग्स नहीं खुल सका।"
                AgentRuntimeState.addFeedItem(FeedItemType.ACTION_MILESTONE, msg)
                if (!isUnattendedSchedule && activeChatId > 0L) memoryLogger.recordChatMessage(activeChatId, FeedItemType.ACTION_MILESTONE, msg)
                if (ok && acc != null) {
                    delay(450L)
                    val (pkg, snippet) = acc.readVisibleScreenText()
                    responseJson.put("post_package", pkg).put("post_screen_snippet", snippet.take(700))
                    acc.captureCompressedScreenshot(maxDimensionPx = 768) { jpeg ->
                        if (jpeg != null) activeLiveClient?.sendCompressedScreenshot(jpeg)
                    }
                }
                responseJson.put("ok", ok).put("message", msg)
            }
            "scroll_and_find_text" -> {
                val targetText = call.args.optString("text", "")
                val maxScrolls = call.args.optInt("max_scrolls", 4).coerceIn(1, 6)
                AgentRuntimeState.setState(LiveConnectionState.EXECUTING_ACTION, "🔎 स्क्रॉल करके '$targetText' खोज रहा हूँ...")
                val (ok, msg) = acc?.scrollAndFindText(targetText, maxScrolls)
                    ?: (false to "Accessibility Service चालू नहीं है।")
                activeLifecycleManager?.recordActionMilestone(msg)
                val logLine = "🔎 $msg"
                AgentRuntimeState.addFeedItem(FeedItemType.ACTION_MILESTONE, logLine)
                if (!isUnattendedSchedule && activeChatId > 0L) memoryLogger.recordChatMessage(activeChatId, FeedItemType.ACTION_MILESTONE, logLine)
                if (acc != null) {
                    delay(300L)
                    val (pkg, snippet) = acc.readVisibleScreenText()
                    responseJson.put("post_package", pkg).put("post_screen_snippet", snippet.take(700))
                }
                responseJson.put("ok", ok).put("message", msg)
            }
            "wait_seconds" -> {
                val secs = call.args.optInt("seconds", 4).coerceIn(1, 15)
                val reason = call.args.optString("reason", "पेज लोड हो रहा है")
                AgentRuntimeState.setState(LiveConnectionState.EXECUTING_ACTION, "⏳ $secs सेकंड प्रतीक्षा ($reason)...")
                val logLine = "⏳ $secs सेकंड प्रतीक्षा: $reason"
                AgentRuntimeState.addFeedItem(FeedItemType.ACTION_MILESTONE, logLine)
                if (!isUnattendedSchedule && activeChatId > 0L) memoryLogger.recordChatMessage(activeChatId, FeedItemType.ACTION_MILESTONE, logLine)
                delay(secs * 1000L)
                if (acc != null) {
                    val (pkg, snippet) = acc.readVisibleScreenText()
                    responseJson.put("post_package", pkg).put("post_screen_snippet", snippet.take(900))
                    acc.captureCompressedScreenshot(maxDimensionPx = 768) { jpeg ->
                        if (jpeg != null) activeLiveClient?.sendCompressedScreenshot(jpeg)
                    }
                }
                responseJson.put("ok", true).put("waited_seconds", secs)
            }
            "get_ui_map" -> {
                val (pkg, uiMap) = acc?.buildIndexedUiMap() ?: ("" to "Accessibility Service बंद है।")
                if (acc != null) {
                    acc.captureCompressedScreenshot(maxDimensionPx = 768) { jpeg ->
                        if (jpeg != null) activeLiveClient?.sendCompressedScreenshot(jpeg)
                    }
                }
                responseJson.put("package", pkg).put("ui_map", uiMap.take(3000))
            }
            "tap_id" -> {
                val targetId = call.args.optInt("id", -1)
                val (beforePkg, beforeText) = acc?.readVisibleScreenText() ?: ("" to "")
                AgentRuntimeState.setState(LiveConnectionState.EXECUTING_ACTION, "🎯 UI ID [$targetId] टैप कर रहा हूँ...")
                val (ok, msg) = acc?.tapByUiId(targetId)
                    ?: (false to "Accessibility Service चालू नहीं है।")
                activeLifecycleManager?.recordActionMilestone(msg)
                val logLine = "🎯 $msg"
                AgentRuntimeState.addFeedItem(FeedItemType.ACTION_MILESTONE, logLine)
                if (!isUnattendedSchedule && activeChatId > 0L) memoryLogger.recordChatMessage(activeChatId, FeedItemType.ACTION_MILESTONE, logLine)
                if (acc != null) {
                    delay(350L)
                    val (pkg, afterText) = acc.readVisibleScreenText()
                    val v = screenChangeVerifier.verify(beforePkg, beforeText, pkg, afterText)
                    val (_, uiMap) = acc.buildIndexedUiMap()
                    responseJson.put("post_package", pkg)
                        .put("post_ui_map", uiMap.take(2000))
                        .put("screen_changed", v.screenChanged)
                    if (v.retryHint != null) responseJson.put("retry_hint", v.retryHint)
                    acc.captureCompressedScreenshot(maxDimensionPx = 768) { jpeg ->
                        if (jpeg != null) activeLiveClient?.sendCompressedScreenshot(jpeg)
                    }
                }
                responseJson.put("ok", ok).put("message", msg)
            }
            "paste_into_id" -> {
                val targetId = call.args.optInt("id", -1)
                val textToPaste = call.args.optString("text", "")
                val append = call.args.optBoolean("append_if_non_empty", false)
                AgentRuntimeState.setState(LiveConnectionState.EXECUTING_ACTION, "📋 ID [$targetId] में टेक्स्ट लिख रहा हूँ...")
                val (ok, msg) = acc?.pasteIntoUiId(targetId, textToPaste, append)
                    ?: (false to "Accessibility Service चालू नहीं है।")
                activeLifecycleManager?.recordActionMilestone(msg)
                val logLine = "📋 ID [$targetId]: $msg"
                AgentRuntimeState.addFeedItem(FeedItemType.ACTION_MILESTONE, logLine)
                if (!isUnattendedSchedule && activeChatId > 0L) memoryLogger.recordChatMessage(activeChatId, FeedItemType.ACTION_MILESTONE, logLine)
                responseJson.put("ok", ok).put("message", msg)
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
                AgentRuntimeState.addFeedItem(FeedItemType.ACTION_MILESTONE, "🧠 प्रोफ़ाइल मेमोरी में सेव: $key")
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
                    resetCount = activeLifecycleManager?.getResetCount() ?: 0,
                    chatId = activeChatId
                )
                responseJson.put("ok", true)
            }
            "pause_for_human" -> {
                val reason = call.args.optString("reason", "मानवीय सत्यापन आवश्यक")
                onPausedForHuman()
                pausedForOverridableSensitive = !reason.lowercase().contains("otp") && !reason.lowercase().contains("ओटीपी")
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
                    AgentRuntimeState.addFeedItem(FeedItemType.ACTION_MILESTONE, "✅ $summary (GK अभी सक्रिय है)")
                    responseJson.put("ok", true)
                        .put("session_status", "stay_active_listening")
                        .put("note", "Keep session open and wait for the user's next instruction.")
                    activeLiveClient?.sendToolResponse(call.id, call.name, responseJson)
                    AgentRuntimeState.setState(LiveConnectionState.CONNECTED_LISTENING, "GK लाइव • सुन रहा हूँ")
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
            AgentRuntimeState.setState(LiveConnectionState.CONNECTED_LISTENING, "GK लाइव • सुन रहा हूँ")
        }
    }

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
            .setContentTitle("GK कार्य प्रारंभ")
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
            "24×7 स्वायत्त GK मोड सक्रिय"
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
                "GK 24x7 सेवा",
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

    private fun launchMicroAgentScript(scriptId: Long) {
        serviceScope.launch {
            val app = GkAiAgentApp.instance
            val script = app.database.agentDao().getAutomationScriptById(scriptId) ?: return@launch
            val acc = AgentAccessibilityService.instance
            if (acc == null) {
                AgentRuntimeState.addFeedItem(FeedItemType.SYSTEM_ALERT, "माइक्रो-स्क्रिप्ट चलाने के लिए Accessibility चालू करें।")
                return@launch
            }
            AgentRuntimeState.addFeedItem(FeedItemType.ACTION_MILESTONE, "0-API स्क्रिप्ट शुरू: ${script.name}")
            val result = app.microScriptEngine.runScript(
                script = script,
                bridge = object : com.gkhackter.aiagent.agent.MicroScriptHardwareBridge {
                    override suspend fun executeLocalStep(step: com.gkhackter.aiagent.agent.MicroScriptStep): Boolean =
                        acc.executeLocalMicroStep(step)

                    override suspend fun attemptSelfHealWithGear1AndSoM(
                        scriptName: String,
                        failedStep: com.gkhackter.aiagent.agent.MicroScriptStep
                    ): com.gkhackter.aiagent.agent.SelfHealPatch? {
                        val (pkg, nodes) = acc.collectIndexedUiNodes()
                        val compactMap = com.gkhackter.aiagent.agent.SetOfMarkEngine.buildCompactUiMap(pkg, nodes)
                        val jpegSignal = CompletableDeferred<ByteArray?>()
                        acc.captureSetOfMarkJpeg(nodes) { jpegSignal.complete(it) }
                        val somJpeg = jpegSignal.await() ?: return null
                        val healed = app.plannerClient.resolveSetOfMarkStep(
                            goal = "Self-heal micro script: $scriptName",
                            failedStepHint = "${failedStep.action} target='${failedStep.targetText}' desc='${failedStep.contentDesc}'",
                            compactUiMap = compactMap,
                            somJpegBytes = somJpeg
                        ) ?: return null
                        val chosenId = healed.optInt("id", -1)
                        val chosenNode = nodes.firstOrNull { it.index == chosenId }
                        return com.gkhackter.aiagent.agent.SelfHealPatch(
                            newTargetText = healed.optString("targetText", chosenNode?.label.orEmpty()),
                            newContentDesc = healed.optString("contentDesc", chosenNode?.contentDesc.orEmpty()),
                            tapX = chosenNode?.centerX ?: -1,
                            tapY = chosenNode?.centerY ?: -1
                        )
                    }

                    override fun isGuardrailBlocked(): String? {
                        val (pkg, nodes) = acc.collectIndexedUiNodes()
                        val txt = nodes.joinToString(" ") { it.label }
                        val res = SecurityGuardrail.evaluateScreenAndAction(pkg, txt, false)
                        return if (res.isAllowed) null else res.reason
                    }
                }
            )
            AgentRuntimeState.addFeedItem(FeedItemType.ACTION_MILESTONE, "स्क्रिप्ट '${script.name}': ${result.message}")
        }
    }

    companion object {
        const val ACTION_RUN_MICRO_SCRIPT = "com.gkhackter.aiagent.ACTION_RUN_MICRO_SCRIPT"
        const val EXTRA_SCRIPT_ID = "extra_script_id"

        fun runMicroScript(context: Context, scriptId: Long) {
            val intent = Intent(context, AgentForegroundService::class.java).apply {
                action = ACTION_RUN_MICRO_SCRIPT
                putExtra(EXTRA_SCRIPT_ID, scriptId)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }
        private const val CHANNEL_SERVICE_ID = "gk_agent_fgs_channel"
        private const val CHANNEL_WAKE_ID = "gk_agent_wake_channel"
        private const val NOTIFICATION_ID = 1001
        private const val WAKE_NOTIFICATION_ID = 1002
        private const val TAMPER_NOTIFICATION_ID = 1003
        private const val HITL_UNATTENDED_GRACE_MS = 3 * 60 * 1000L

        const val ACTION_START_WATCHDOG_BUBBLE = "com.gkhackter.aiagent.ACTION_START_WATCHDOG_BUBBLE"
        const val ACTION_START_MANUAL_LIVE = "com.gkhackter.aiagent.ACTION_START_MANUAL_LIVE"
        const val ACTION_SEND_TEXT_COMMAND = "com.gkhackter.aiagent.ACTION_SEND_TEXT_COMMAND"
        const val ACTION_TOGGLE_MUTE = "com.gkhackter.aiagent.ACTION_TOGGLE_MUTE"
        const val ACTION_TOGGLE_SILENT_MODE = "com.gkhackter.aiagent.ACTION_TOGGLE_SILENT_MODE"
        const val ACTION_ENQUEUE_SCHEDULE = "com.gkhackter.aiagent.ACTION_ENQUEUE_SCHEDULE"
        const val ACTION_EMERGENCY_STOP = "com.gkhackter.aiagent.ACTION_EMERGENCY_STOP"
        const val ACTION_START_WAKE_WORD = "com.gkhackter.aiagent.ACTION_START_WAKE_WORD"
        const val ACTION_STOP_WAKE_WORD = "com.gkhackter.aiagent.ACTION_STOP_WAKE_WORD"

        const val EXTRA_TASK_TITLE = "extra_task_title"
        const val EXTRA_TASK_PROMPT = "extra_task_prompt"
        const val EXTRA_MAX_MINUTES = "extra_max_minutes"
        const val EXTRA_SCHEDULE_ID = "extra_schedule_id"
        const val EXTRA_MODE_TYPE = "extra_mode_type"

        fun startWakeWord(context: Context) {
            val intent = Intent(context, AgentForegroundService::class.java).apply {
                action = ACTION_START_WAKE_WORD
            }
            try {
                context.startForegroundService(intent)
            } catch (_: Throwable) {
                context.startService(intent)
            }
        }

        fun stopWakeWord(context: Context) {
            val intent = Intent(context, AgentForegroundService::class.java).apply {
                action = ACTION_STOP_WAKE_WORD
            }
            try {
                context.startService(intent)
            } catch (_: Throwable) {
            }
        }

        fun startWatchdogBubble(context: Context) {
            val intent = Intent(context, AgentForegroundService::class.java).apply {
                action = ACTION_START_WATCHDOG_BUBBLE
            }
            context.startForegroundService(intent)
        }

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
