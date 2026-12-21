package com.gkhackter.aiagent.ui

import android.app.Application
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.gkhackter.aiagent.GkAiAgentApp
import com.gkhackter.aiagent.agent.AgentFeedItem
import com.gkhackter.aiagent.agent.AgentRuntimeState
import com.gkhackter.aiagent.agent.FeedItemType
import com.gkhackter.aiagent.agent.JarvisVisualState
import com.gkhackter.aiagent.agent.LiveConnectionState
import com.gkhackter.aiagent.agent.MissionStepUi
import com.gkhackter.aiagent.agent.RecurrenceCalculator
import com.gkhackter.aiagent.api.ApiKeyStatusSnapshot
import com.gkhackter.aiagent.api.SupabaseRealtimeBridge
import com.gkhackter.aiagent.data.AutomationScriptEntity
import com.gkhackter.aiagent.data.ChatSessionEntity
import com.gkhackter.aiagent.data.RecurrenceType
import com.gkhackter.aiagent.data.ScheduleEntity
import com.gkhackter.aiagent.data.ScriptTriggerType
import com.gkhackter.aiagent.data.TaskCheckpointEntity
import com.gkhackter.aiagent.data.TaskQueueEntity
import com.gkhackter.aiagent.security.ApiKeyEntry
import com.gkhackter.aiagent.service.AgentAccessibilityService
import com.gkhackter.aiagent.service.AgentForegroundService
import com.gkhackter.aiagent.service.ScheduleAlarmManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class PermissionStatusSnapshot(
    val accessibilityEnabled: Boolean = false,
    val overlayEnabled: Boolean = false,
    val micEnabled: Boolean = false,
    val notificationsEnabled: Boolean = false,
    val exactAlarmEnabled: Boolean = false,
    val batteryUnrestricted: Boolean = false
) {
    val readyCount: Int
        get() = listOf(
            accessibilityEnabled,
            overlayEnabled,
            micEnabled,
            notificationsEnabled,
            exactAlarmEnabled,
            batteryUnrestricted
        ).count { it }

    val allCoreReady: Boolean
        get() = accessibilityEnabled && overlayEnabled && micEnabled && notificationsEnabled
}

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val app: GkAiAgentApp = application as GkAiAgentApp
    private val dao = app.database.agentDao()
    private val prefs = app.securePrefs
    private val keyPool = app.apiKeyPoolManager
    private val router = app.threeGearRouter
    private val plannerClient = app.plannerClient

    val connectionState: StateFlow<LiveConnectionState> = AgentRuntimeState.connectionState
    val visualState: StateFlow<JarvisVisualState> = AgentRuntimeState.visualState
    val statusText: StateFlow<String> = AgentRuntimeState.statusBanner
    val activeModel: StateFlow<String> = AgentRuntimeState.activeModel
    val activeGearLabel: StateFlow<String> = AgentRuntimeState.activeGearLabel
    val activeKeyLabel: StateFlow<String> = AgentRuntimeState.activeKeyLabel
    val liveScreen1FpsActive: StateFlow<Boolean> = AgentRuntimeState.liveScreen1FpsActive
    val isFloatingBubbleActive: StateFlow<Boolean> = AgentRuntimeState.isFloatingBubbleActive
    val activeCheckpointSummary: StateFlow<String> = AgentRuntimeState.activeCheckpointSummary
    val micMuted: StateFlow<Boolean> = AgentRuntimeState.isMicMuted
    val silentLibraryMode: StateFlow<Boolean> = AgentRuntimeState.isSilentLibraryMode
    val antiTheftEnabled: StateFlow<Boolean> = AgentRuntimeState.isAntiTheftEnabled
    val selectedVoiceName: StateFlow<String> = AgentRuntimeState.selectedVoiceName
    val liveCaption: StateFlow<String> = AgentRuntimeState.liveCaption
    val currentStepLabel: StateFlow<String> = AgentRuntimeState.currentStepLabel
    val audioAmplitude: StateFlow<Float> = AgentRuntimeState.audioAmplitude
    val totalTokensUsed: StateFlow<Long> = AgentRuntimeState.totalTokensUsed
    val feed: StateFlow<List<AgentFeedItem>> = AgentRuntimeState.feed
    val missionSteps: StateFlow<List<MissionStepUi>> = AgentRuntimeState.missionSteps
    val lastError: StateFlow<String?> = AgentRuntimeState.lastError

    val schedules: StateFlow<List<ScheduleEntity>> = dao.observeSchedules()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val taskQueue: StateFlow<List<TaskQueueEntity>> = dao.observeTaskQueue()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val automationScripts: StateFlow<List<AutomationScriptEntity>> = dao.observeAutomationScripts()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val taskCheckpoints: StateFlow<List<TaskCheckpointEntity>> = dao.observeTaskCheckpoints()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val chatSessions: StateFlow<List<ChatSessionEntity>> = dao.observeChatSessions()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _activeChatId = MutableStateFlow(0L)
    val activeChatId: StateFlow<Long> = _activeChatId.asStateFlow()

    private val _activeChatTitle = MutableStateFlow("नई चैट")
    val activeChatTitle: StateFlow<String> = _activeChatTitle.asStateFlow()

    private val _permissions = MutableStateFlow(PermissionStatusSnapshot())
    val permissions: StateFlow<PermissionStatusSnapshot> = _permissions.asStateFlow()

    private val _onboardingCompleted = MutableStateFlow(prefs.onboardingCompleted)
    val onboardingCompleted: StateFlow<Boolean> = _onboardingCompleted.asStateFlow()

    private val _apiKeyPool = MutableStateFlow(prefs.getApiKeyPool())
    val apiKeyPool: StateFlow<List<ApiKeyEntry>> = _apiKeyPool.asStateFlow()

    private val _apiKeyStatuses = MutableStateFlow(keyPool.getStatusSnapshot())
    val apiKeyStatuses: StateFlow<List<ApiKeyStatusSnapshot>> = _apiKeyStatuses.asStateFlow()

    private val _apiTestStatus = MutableStateFlow("")
    val apiTestStatus: StateFlow<String> = _apiTestStatus.asStateFlow()

    private val _bridgeTestStatus = MutableStateFlow("")
    val bridgeTestStatus: StateFlow<String> = _bridgeTestStatus.asStateFlow()

    private val _mode2Enabled = MutableStateFlow(prefs.mode2OfflineWatchdogEnabled)
    val mode2Enabled: StateFlow<Boolean> = _mode2Enabled.asStateFlow()

    private val _mode2NextStepEnabled = MutableStateFlow(prefs.mode2NextStepRelayEnabled)
    val mode2NextStepEnabled: StateFlow<Boolean> = _mode2NextStepEnabled.asStateFlow()

    private val _mode2AutoLockEnabled = MutableStateFlow(prefs.mode2AutoLockEnabled)
    val mode2AutoLockEnabled: StateFlow<Boolean> = _mode2AutoLockEnabled.asStateFlow()

    private val _blackOverlayEnabled = MutableStateFlow(prefs.blackOverlayEnabled)
    val blackOverlayEnabled: StateFlow<Boolean> = _blackOverlayEnabled.asStateFlow()

    private val _wakeWordEnabled = MutableStateFlow(prefs.wakeWordEnabled)
    val wakeWordEnabled: StateFlow<Boolean> = _wakeWordEnabled.asStateFlow()

    private val _userDisplayName = MutableStateFlow(prefs.userDisplayName)
    val userDisplayName: StateFlow<String> = _userDisplayName.asStateFlow()

    private val _appLanguage = MutableStateFlow(prefs.appLanguage)
    val appLanguage: StateFlow<String> = _appLanguage.asStateFlow()

    private val _antiTheftOnlyUnattended = MutableStateFlow(prefs.antiTheftOnlyWhenUnattended)
    val antiTheftOnlyUnattended: StateFlow<Boolean> = _antiTheftOnlyUnattended.asStateFlow()

    private val _gear1ModelsCsv = MutableStateFlow(prefs.gear1ModelsCsv)
    val gear1ModelsCsv: StateFlow<String> = _gear1ModelsCsv.asStateFlow()

    private val _gear2ModelsCsv = MutableStateFlow(prefs.gear2ModelsCsv)
    val gear2ModelsCsv: StateFlow<String> = _gear2ModelsCsv.asStateFlow()

    private val _gear3LiveModelsCsv = MutableStateFlow(prefs.gear3LiveModelsCsv)
    val gear3LiveModelsCsv: StateFlow<String> = _gear3LiveModelsCsv.asStateFlow()

    private val _supabaseUrl = MutableStateFlow(prefs.supabaseUrl)
    val supabaseUrl: StateFlow<String> = _supabaseUrl.asStateFlow()

    private val _supabaseAnon = MutableStateFlow(prefs.supabaseAnonKey)
    val supabaseAnon: StateFlow<String> = _supabaseAnon.asStateFlow()

    private val _bridgeDeviceId = MutableStateFlow(prefs.bridgeDeviceId)
    val bridgeDeviceId: StateFlow<String> = _bridgeDeviceId.asStateFlow()

    init {
        refreshPermissions()
        refreshKeyStatuses()
        viewModelScope.launch {
            val latest = dao.getAllChatSessions().firstOrNull()
            if (latest != null) {
                loadChatSession(latest.chatId)
            } else {
                startFreshNewChat(resetUi = false)
            }
        }
        viewModelScope.launch {
            chatSessions.collectLatest { sessions ->
                val active = sessions.firstOrNull { it.chatId == _activeChatId.value }
                if (active != null) {
                    _activeChatTitle.value = active.title
                }
            }
        }
    }

    fun refreshPermissions() {
        val ctx = getApplication<Application>()
        val accessibilityOk = (AgentAccessibilityService.instance != null) || isAccessibilityEnabledInSettings(ctx)
        val overlayOk = Settings.canDrawOverlays(ctx)
        val micOk = ContextCompat.checkSelfPermission(ctx, android.Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        val notifOk = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(ctx, android.Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        } else {
            val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.areNotificationsEnabled()
        }
        val alarmOk = ScheduleAlarmManager.canScheduleExactAlarms(ctx)
        val pm = ctx.getSystemService(Context.POWER_SERVICE) as PowerManager
        val batteryOk = pm.isIgnoringBatteryOptimizations(ctx.packageName)

        _permissions.value = PermissionStatusSnapshot(
            accessibilityEnabled = accessibilityOk,
            overlayEnabled = overlayOk,
            micEnabled = micOk,
            notificationsEnabled = notifOk,
            exactAlarmEnabled = alarmOk,
            batteryUnrestricted = batteryOk
        )
    }

    fun completeOnboarding() {
        prefs.onboardingCompleted = true
        prefs.setupCompleted = true
        _onboardingCompleted.value = true
    }

    fun startFreshNewChat(resetUi: Boolean = true) {
        viewModelScope.launch {
            if (resetUi) {
                AgentForegroundService.stopAll(app)
            }
            app.memoryLogger.resetToFreshNewChat()
            val newId = dao.insertChatSession(ChatSessionEntity(title = "नई चैट"))
            _activeChatId.value = newId
            _activeChatTitle.value = "नई चैट"
            AgentRuntimeState.setActiveChat(newId, "नई चैट")
            if (resetUi) {
                AgentRuntimeState.clearFeed()
                AgentRuntimeState.setState(LiveConnectionState.DISCONNECTED, "नई चैट तैयार • GK v5.0")
            }
        }
    }

    fun loadChatSession(chatId: Long) {
        viewModelScope.launch {
            val session = dao.getChatSession(chatId) ?: return@launch
            _activeChatId.value = session.chatId
            _activeChatTitle.value = session.title
            AgentRuntimeState.setActiveChat(session.chatId, session.title)
            val msgs = dao.getMessagesForChat(chatId)
            val uiItems = msgs.map { m ->
                val type = runCatching { FeedItemType.valueOf(m.role) }.getOrDefault(FeedItemType.AI_REPLY)
                AgentFeedItem(id = m.messageId, type = type, text = m.text, timestamp = m.timestampLabel)
            }
            AgentRuntimeState.replaceFeed(uiItems)
        }
    }

    fun deleteChatSession(chatId: Long) {
        viewModelScope.launch {
            dao.deleteChatSession(chatId)
            if (_activeChatId.value == chatId) {
                val remaining = dao.getAllChatSessions().firstOrNull()
                if (remaining != null) {
                    loadChatSession(remaining.chatId)
                } else {
                    startFreshNewChat(resetUi = true)
                }
            }
        }
    }

    fun refreshKeyStatuses() {
        _apiKeyPool.value = prefs.getApiKeyPool()
        _apiKeyStatuses.value = keyPool.getStatusSnapshot()
    }

    fun addApiKeyToPool(label: String, apiKey: String) {
        val clean = apiKey.trim()
        if (clean.isEmpty()) return
        val updated = prefs.addOrUpdateApiKey(label, clean)
        _apiKeyPool.value = updated
        refreshKeyStatuses()
        _apiTestStatus.value = "API Key सेव हो गई। /v1beta/models Auto-Verify चलाएँ।"
    }

    fun removeApiKeyFromPool(id: String) {
        _apiKeyPool.value = prefs.removeApiKey(id)
        refreshKeyStatuses()
    }

    fun setApiKeyEnabled(id: String, enabled: Boolean) {
        _apiKeyPool.value = prefs.setApiKeyEnabled(id, enabled)
        refreshKeyStatuses()
    }

    fun testAndAutoVerifyModels() {
        viewModelScope.launch {
            val activeKey = keyPool.selectActiveKey()?.apiKey ?: prefs.geminiApiKey
            if (activeKey.isBlank()) {
                _apiTestStatus.value = "कृपया पहले कम से कम एक Gemini API Key जोड़ें।"
                return@launch
            }
            _apiTestStatus.value = "3-Gear /v1beta/models Auto-Verify चल रहा है..."
            val res = plannerClient.verifyApiKey(activeKey)
            _apiTestStatus.value = res.message
            refreshKeyStatuses()
        }
    }

    fun setVoiceName(voice: String) {
        prefs.selectedVoiceName = voice
        AgentRuntimeState.setSelectedVoiceName(voice)
    }

    fun toggleSilentLibraryMode(enabled: Boolean) {
        prefs.silentLibraryMode = enabled
        AgentRuntimeState.setSilentLibraryMode(enabled)
        AgentForegroundService.toggleSilentLibraryMode(app)
    }

    fun setAntiTheftEnabled(enabled: Boolean) {
        prefs.antiTheftEnabled = enabled
        AgentRuntimeState.setAntiTheftEnabled(enabled)
    }

    fun setAntiTheftOnlyUnattended(onlyUnattended: Boolean) {
        prefs.antiTheftOnlyWhenUnattended = onlyUnattended
        _antiTheftOnlyUnattended.value = onlyUnattended
    }

    fun setUserDisplayName(name: String) {
        prefs.userDisplayName = name
        _userDisplayName.value = prefs.userDisplayName
    }

    fun setAppLanguage(langCode: String) {
        prefs.appLanguage = langCode
        _appLanguage.value = langCode
    }

    fun setWakeWordEnabled(enabled: Boolean) {
        prefs.wakeWordEnabled = enabled
        _wakeWordEnabled.value = enabled
        if (enabled) {
            AgentForegroundService.startWakeWord(app)
        } else {
            AgentForegroundService.stopWakeWord(app)
        }
    }

    fun setMode2Enabled(enabled: Boolean) {
        prefs.mode2OfflineWatchdogEnabled = enabled
        _mode2Enabled.value = enabled
        AgentRuntimeState.syncMode2(enabled)
    }

    fun setMode2NextStepEnabled(enabled: Boolean) {
        prefs.mode2NextStepRelayEnabled = enabled
        _mode2NextStepEnabled.value = enabled
        AgentRuntimeState.syncMode2NextStep(enabled)
    }

    fun setMode2AutoLockEnabled(enabled: Boolean) {
        prefs.mode2AutoLockEnabled = enabled
        _mode2AutoLockEnabled.value = enabled
    }

    fun toggleWatchdogBubble() {
        if (isFloatingBubbleActive.value) {
            AgentForegroundService.stopAll(app)
        } else {
            prefs.mode2OfflineWatchdogEnabled = true
            _mode2Enabled.value = true
            AgentRuntimeState.syncMode2(true)
            AgentForegroundService.startWatchdogBubble(app)
        }
    }

    fun setBlackOverlayEnabled(enabled: Boolean) {
        prefs.blackOverlayEnabled = enabled
        _blackOverlayEnabled.value = enabled
    }

    fun saveAdvancedSettings(
        gear1Csv: String,
        gear2Csv: String,
        gear3Csv: String,
        supabaseUrl: String,
        supabaseAnon: String,
        deviceId: String
    ) {
        prefs.gear1ModelsCsv = gear1Csv
        prefs.gear2ModelsCsv = gear2Csv
        prefs.gear3LiveModelsCsv = gear3Csv
        prefs.supabaseUrl = supabaseUrl
        prefs.supabaseAnonKey = supabaseAnon
        prefs.bridgeDeviceId = deviceId
        _gear1ModelsCsv.value = prefs.gear1ModelsCsv
        _gear2ModelsCsv.value = prefs.gear2ModelsCsv
        _gear3LiveModelsCsv.value = prefs.gear3LiveModelsCsv
        _supabaseUrl.value = prefs.supabaseUrl
        _supabaseAnon.value = prefs.supabaseAnonKey
        _bridgeDeviceId.value = prefs.bridgeDeviceId
    }

    fun testSupabaseBridge() {
        viewModelScope.launch {
            _bridgeTestStatus.value = "कनेक्शन जाँचा जा रहा है..."
            val bridge = SupabaseRealtimeBridge(prefs)
            val (_, msg) = bridge.testConnection()
            _bridgeTestStatus.value = msg
        }
    }

    // === GK v5.0 Step 2: 0-API Micro-Agent Scripts ===

    fun createMicroScript(
        name: String,
        description: String,
        triggerType: ScriptTriggerType,
        triggerValue: String,
        targetPackage: String,
        stepsJson: String
    ) {
        viewModelScope.launch {
            dao.insertAutomationScript(
                AutomationScriptEntity(
                    name = name.trim().ifEmpty { "GK माइक्रो स्क्रिप्ट" },
                    description = description.trim(),
                    triggerType = triggerType.name,
                    triggerValue = triggerValue.trim(),
                    targetPackage = targetPackage.trim(),
                    stepsJson = stepsJson.trim().ifEmpty { "[]" },
                    isEnabled = true
                )
            )
        }
    }

    fun toggleMicroScript(script: AutomationScriptEntity, enabled: Boolean) {
        viewModelScope.launch {
            dao.updateAutomationScript(script.copy(isEnabled = enabled))
        }
    }

    fun deleteMicroScript(script: AutomationScriptEntity) {
        viewModelScope.launch {
            dao.deleteAutomationScript(script)
        }
    }

    fun runMicroScriptNow(scriptId: Long) {
        AgentForegroundService.runMicroScript(app, scriptId)
    }

    // === Live Companion & Schedules ===

    fun startManualLiveSession(prompt: String = "") {
        AgentForegroundService.startManualLive(app, prompt)
    }

    fun sendLiveTextCommand(text: String) {
        val clean = text.trim()
        if (clean.isEmpty()) return
        if (connectionState.value == LiveConnectionState.DISCONNECTED || connectionState.value == LiveConnectionState.ERROR) {
            AgentForegroundService.startManualLive(app, clean)
        } else {
            AgentForegroundService.sendTextCommand(app, clean)
        }
    }

    fun toggleMicMute() {
        AgentForegroundService.toggleMute(app)
    }

    fun stopAgentCompletely() {
        AgentForegroundService.stopAll(app)
    }

    fun createSchedule(
        title: String,
        promptText: String,
        recurrenceType: RecurrenceType,
        hour: Int,
        minute: Int,
        maxDurationMinutes: Int
    ) {
        viewModelScope.launch {
            val nextTrigger = RecurrenceCalculator.computeNextTriggerEpochMs(
                recurrenceType = recurrenceType,
                hour = hour,
                minute = minute
            )
            val entity = ScheduleEntity(
                title = title.trim().ifEmpty { "GK ऑटो कार्य" },
                promptText = promptText.trim(),
                recurrenceType = recurrenceType.name,
                triggerHour = hour,
                triggerMinute = minute,
                maxDurationMinutes = maxDurationMinutes.coerceIn(5, 720),
                isEnabled = true,
                nextTriggerEpochMs = nextTrigger
            )
            val newId = dao.insertSchedule(entity)
            ScheduleAlarmManager.scheduleAlarm(app, entity.copy(scheduleId = newId))
        }
    }

    fun toggleSchedule(schedule: ScheduleEntity, enabled: Boolean) {
        viewModelScope.launch {
            val updated = if (enabled) {
                val nextTrigger = RecurrenceCalculator.computeNextTriggerEpochMs(
                    recurrenceType = RecurrenceType.valueOf(schedule.recurrenceType),
                    hour = schedule.triggerHour,
                    minute = schedule.triggerMinute
                )
                schedule.copy(isEnabled = true, nextTriggerEpochMs = nextTrigger)
            } else {
                schedule.copy(isEnabled = false)
            }
            dao.updateSchedule(updated)
            if (enabled) {
                ScheduleAlarmManager.scheduleAlarm(app, updated)
            } else {
                ScheduleAlarmManager.cancelAlarm(app, updated.scheduleId)
            }
        }
    }

    fun deleteSchedule(schedule: ScheduleEntity) {
        viewModelScope.launch {
            ScheduleAlarmManager.cancelAlarm(app, schedule.scheduleId)
            dao.deleteSchedule(schedule)
        }
    }

    fun runScheduleNow(schedule: ScheduleEntity) {
        AgentForegroundService.enqueueTask(
            context = app,
            title = schedule.title,
            prompt = schedule.promptText,
            maxMinutes = schedule.maxDurationMinutes,
            scheduleId = schedule.scheduleId,
            modeType = schedule.modeType
        )
    }

    private fun isAccessibilityEnabledInSettings(ctx: Context): Boolean {
        return try {
            val enabled = Settings.Secure.getString(ctx.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
            enabled?.contains(ctx.packageName) == true
        } catch (_: Throwable) {
            false
        }
    }
}
