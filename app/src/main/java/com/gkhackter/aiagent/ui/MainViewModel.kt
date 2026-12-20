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
import com.gkhackter.aiagent.api.GeminiPlannerClient
import com.gkhackter.aiagent.api.ModelFailoverManager
import com.gkhackter.aiagent.api.SupabaseRealtimeBridge
import com.gkhackter.aiagent.data.ChatSessionEntity
import com.gkhackter.aiagent.data.RecurrenceType
import com.gkhackter.aiagent.data.ScheduleEntity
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
    val batteryUnrestricted: Boolean = false,
    val fullScreenIntentEnabled: Boolean = false
) {
    val readyCount: Int
        get() = listOf(
            accessibilityEnabled,
            overlayEnabled,
            micEnabled,
            notificationsEnabled,
            exactAlarmEnabled,
            batteryUnrestricted,
            fullScreenIntentEnabled
        ).count { it }

    val totalCount: Int = 7
    val allReady: Boolean get() = readyCount == totalCount
    val coreLiveReady: Boolean get() = accessibilityEnabled && overlayEnabled && micEnabled
}

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as GkAiAgentApp
    private val dao = app.database.agentDao()
    private val prefs = app.securePrefs
    private val keyPool = app.apiKeyPoolManager
    private val failover = ModelFailoverManager(prefs)
    private val plannerClient = GeminiPlannerClient(failover, keyPool)
    private val supabaseBridge = SupabaseRealtimeBridge(prefs)

    // Live reactive runtime state
    val connectionState: StateFlow<LiveConnectionState> = AgentRuntimeState.connectionState
    val visualState: StateFlow<JarvisVisualState> = AgentRuntimeState.visualState
    val statusBanner: StateFlow<String> = AgentRuntimeState.statusBanner
    val activeModel: StateFlow<String> = AgentRuntimeState.activeModel
    val activeKeyLabel: StateFlow<String> = AgentRuntimeState.activeKeyLabel
    val lastError: StateFlow<String?> = AgentRuntimeState.lastError
    val isMicMuted: StateFlow<Boolean> = AgentRuntimeState.isMicMuted
    val isSilentLibraryMode: StateFlow<Boolean> = AgentRuntimeState.isSilentLibraryMode
    val isAntiTheftEnabled: StateFlow<Boolean> = AgentRuntimeState.isAntiTheftEnabled
    val selectedVoiceName: StateFlow<String> = AgentRuntimeState.selectedVoiceName
    val isSessionActive: StateFlow<Boolean> = AgentRuntimeState.isSessionActive
    val liveCaption: StateFlow<String> = AgentRuntimeState.liveCaption
    val currentStepLabel: StateFlow<String> = AgentRuntimeState.currentStepLabel
    val audioAmplitude: StateFlow<Float> = AgentRuntimeState.audioAmplitude
    val totalTokensUsed: StateFlow<Long> = AgentRuntimeState.totalTokensUsed
    val missionSteps: StateFlow<List<MissionStepUi>> = AgentRuntimeState.missionSteps
    val liveFeed: StateFlow<List<AgentFeedItem>> = AgentRuntimeState.feed

    // Phase 2: Gemini-style Chat History
    val activeChatId: StateFlow<Long> = AgentRuntimeState.activeChatId
    val activeChatTitle: StateFlow<String> = AgentRuntimeState.activeChatTitle
    val chatSessions: StateFlow<List<ChatSessionEntity>> = dao.observeChatSessions()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val schedules: StateFlow<List<ScheduleEntity>> = dao.observeSchedules()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val taskQueue: StateFlow<List<TaskQueueEntity>> = dao.observeTaskQueue()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val memoryText: StateFlow<String> = app.memoryLogger.memoryText

    private val _onboardingDone = MutableStateFlow(prefs.onboardingCompleted)
    val onboardingDone: StateFlow<Boolean> = _onboardingDone.asStateFlow()

    private val _mode1Enabled = MutableStateFlow(prefs.mode1Enabled)
    val mode1Enabled: StateFlow<Boolean> = _mode1Enabled.asStateFlow()

    private val _mode2Enabled = MutableStateFlow(prefs.mode2Enabled)
    val mode2Enabled: StateFlow<Boolean> = _mode2Enabled.asStateFlow()

    private val _wakeWordEnabled = MutableStateFlow(prefs.wakeWordEnabled)
    val wakeWordEnabled: StateFlow<Boolean> = _wakeWordEnabled.asStateFlow()

    private val _appLanguage = MutableStateFlow(prefs.appLanguage)
    val appLanguage: StateFlow<String> = _appLanguage.asStateFlow()

    private val _blackOverlayEnabled = MutableStateFlow(prefs.blackOverlayEnabled)
    val blackOverlayEnabled: StateFlow<Boolean> = _blackOverlayEnabled.asStateFlow()

    private val _antiTheftSensitivity = MutableStateFlow(prefs.antiTheftSensitivity)
    val antiTheftSensitivity: StateFlow<String> = _antiTheftSensitivity.asStateFlow()

    private val _userDisplayName = MutableStateFlow(prefs.userDisplayName)
    val userDisplayName: StateFlow<String> = _userDisplayName.asStateFlow()

    private val _geminiApiKey = MutableStateFlow(prefs.geminiApiKey)
    val geminiApiKey: StateFlow<String> = _geminiApiKey.asStateFlow()

    private val _apiKeyPool = MutableStateFlow(prefs.getApiKeyPool())
    val apiKeyPool: StateFlow<List<ApiKeyEntry>> = _apiKeyPool.asStateFlow()

    private val _apiKeyStatuses = MutableStateFlow(keyPool.getStatusSnapshot())
    val apiKeyStatuses: StateFlow<List<ApiKeyStatusSnapshot>> = _apiKeyStatuses.asStateFlow()

    private val _supabaseUrl = MutableStateFlow(prefs.supabaseUrl)
    val supabaseUrl: StateFlow<String> = _supabaseUrl.asStateFlow()

    private val _supabaseAnonKey = MutableStateFlow(prefs.supabaseAnonKey)
    val supabaseAnonKey: StateFlow<String> = _supabaseAnonKey.asStateFlow()

    private val _liveModelsCsv = MutableStateFlow(prefs.liveModelFailoverCsv)
    val liveModelsCsv: StateFlow<String> = _liveModelsCsv.asStateFlow()

    private val _plannerModelsCsv = MutableStateFlow(prefs.plannerModelFailoverCsv)
    val plannerModelsCsv: StateFlow<String> = _plannerModelsCsv.asStateFlow()

    private val _apiTestMessage = MutableStateFlow("")
    val apiTestMessage: StateFlow<String> = _apiTestMessage.asStateFlow()

    private val _bridgeTestMessage = MutableStateFlow("")
    val bridgeTestMessage: StateFlow<String> = _bridgeTestMessage.asStateFlow()

    private val _autoPermissionClicks = MutableStateFlow(prefs.autoPermissionClickCount)
    val autoPermissionClicks: StateFlow<Int> = _autoPermissionClicks.asStateFlow()

    private val _permissions = MutableStateFlow(PermissionStatusSnapshot())
    val permissions: StateFlow<PermissionStatusSnapshot> = _permissions.asStateFlow()

    init {
        refreshPermissions()
        // Keep UI synced when GK AI uses background self-app control tools
        viewModelScope.launch {
            AgentRuntimeState.mode2Sync.collectLatest { enabled ->
                _mode2Enabled.value = prefs.mode2Enabled
            }
        }
        viewModelScope.launch {
            AgentRuntimeState.languageSync.collectLatest {
                _appLanguage.value = prefs.appLanguage
            }
        }
    }

    // Phase 2: Start Fresh New Chat (Profile Memory ONLY — never pulls old chat tasks!)
    fun startNewChat() {
        if (isSessionActive.value) {
            emergencyStopAll()
        }
        app.memoryLogger.resetToFreshNewChat()
    }

    // Phase 2: Open & Resume an existing past chat from Chat History
    fun openChatSession(chatId: Long) {
        if (isSessionActive.value) {
            emergencyStopAll()
        }
        viewModelScope.launch {
            app.memoryLogger.openExistingChat(chatId)
        }
    }

    fun deleteChatSession(chatId: Long) {
        viewModelScope.launch {
            app.memoryLogger.deleteChat(chatId)
        }
    }

    // Phase 3: Toggle Hands-Free "OK GK" Background Wake-Word
    fun setWakeWordEnabled(enabled: Boolean) {
        prefs.wakeWordEnabled = enabled
        _wakeWordEnabled.value = enabled
        runCatching {
            if (enabled) {
                AgentForegroundService.startWakeWord(getApplication())
            } else {
                AgentForegroundService.stopWakeWord(getApplication())
            }
        }
    }

    fun refreshPermissions() {
        val ctx = getApplication<Application>()
        val pm = ctx.getSystemService(Context.POWER_SERVICE) as PowerManager
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        val fsiGranted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            nm.canUseFullScreenIntent()
        } else {
            true
        }

        val notifGranted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                ctx,
                android.Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }

        val snap = PermissionStatusSnapshot(
            accessibilityEnabled = AgentAccessibilityService.instance != null,
            overlayEnabled = Settings.canDrawOverlays(ctx),
            micEnabled = ContextCompat.checkSelfPermission(
                ctx,
                android.Manifest.permission.RECORD_AUDIO
            ) == PackageManager.PERMISSION_GRANTED,
            notificationsEnabled = notifGranted,
            exactAlarmEnabled = ScheduleAlarmManager.canScheduleExactAlarms(ctx),
            batteryUnrestricted = pm.isIgnoringBatteryOptimizations(ctx.packageName),
            fullScreenIntentEnabled = fsiGranted
        )
        _permissions.value = snap
        _autoPermissionClicks.value = prefs.autoPermissionClickCount
        refreshKeyPoolState()
        if (snap.coreLiveReady) {
            prefs.setupCompleted = true
        }
    }

    private fun refreshKeyPoolState() {
        _apiKeyPool.value = prefs.getApiKeyPool()
        _geminiApiKey.value = prefs.geminiApiKey
        _apiKeyStatuses.value = keyPool.getStatusSnapshot()
    }

    fun completeOnboarding() {
        prefs.onboardingCompleted = true
        _onboardingDone.value = true
    }

    fun startOrStopManualLive(): Boolean {
        if (isSessionActive.value) {
            emergencyStopAll()
            return false
        }
        if (prefs.geminiApiKey.isBlank() && prefs.getApiKeyPool().none { it.enabled }) {
            val err = "कृपया पहले सेटिंग्स टैब में Gemini API Key सेव करें।"
            AgentRuntimeState.setState(LiveConnectionState.ERROR, err, error = err)
            AgentRuntimeState.addFeedItem(FeedItemType.SYSTEM_ALERT, "⚠️ $err")
            return false
        }
        return runCatching {
            AgentForegroundService.startManualLive(getApplication())
            true
        }.getOrElse { e ->
            val err = "सर्विस शुरू नहीं हो सकी: ${e.message ?: "त्रुटि"}"
            AgentRuntimeState.setState(LiveConnectionState.ERROR, err, error = err)
            AgentRuntimeState.addFeedItem(FeedItemType.SYSTEM_ALERT, "⚠️ $err")
            false
        }
    }

    fun sendTextCommand(command: String) {
        val clean = command.trim()
        if (clean.isEmpty()) return
        if (prefs.geminiApiKey.isBlank() && prefs.getApiKeyPool().none { it.enabled }) {
            val err = "कृपया पहले सेटिंग्स टैब में Gemini API Key सेव करें।"
            AgentRuntimeState.setState(LiveConnectionState.ERROR, err, error = err)
            AgentRuntimeState.addFeedItem(FeedItemType.SYSTEM_ALERT, "⚠️ $err")
            return
        }
        runCatching {
            AgentForegroundService.sendTextCommand(getApplication(), clean)
        }.onFailure { e ->
            val err = "कमांड भेजा नहीं जा सका: ${e.message ?: "त्रुटि"}"
            AgentRuntimeState.setState(LiveConnectionState.ERROR, err, error = err)
            AgentRuntimeState.addFeedItem(FeedItemType.SYSTEM_ALERT, "⚠️ $err")
        }
    }

    fun toggleMicMute() {
        runCatching { AgentForegroundService.toggleMute(getApplication()) }
    }

    fun setSilentLibraryMode(enabled: Boolean) {
        prefs.silentLibraryMode = enabled
        AgentRuntimeState.setSilentLibraryMode(enabled)
        if (isSessionActive.value) {
            AgentRuntimeState.addFeedItem(
                FeedItemType.SYSTEM_ALERT,
                if (enabled) "🔇 लाइब्रेरी साइलेंट मोड चालू — लाइव जवाब स्क्रीन पर दिखेंगे।" else "🔊 आवाज़ फिर से चालू।"
            )
        }
    }

    fun setSelectedVoice(voice: String) {
        prefs.selectedVoiceName = voice
        AgentRuntimeState.setSelectedVoiceName(prefs.selectedVoiceName)
    }

    fun setAntiTheftEnabled(enabled: Boolean) {
        prefs.antiTheftEnabled = enabled
        AgentRuntimeState.setAntiTheftEnabled(enabled)
    }

    fun setAntiTheftSensitivity(level: String) {
        prefs.antiTheftSensitivity = level
        _antiTheftSensitivity.value = prefs.antiTheftSensitivity
    }

    fun clearLiveFeed() {
        AgentRuntimeState.clearFeed()
    }

    fun setMode1(enabled: Boolean) {
        prefs.mode1Enabled = enabled
        _mode1Enabled.value = enabled
    }

    fun setAppLanguage(lang: String) {
        val norm = if (lang == "en") "en" else "hi"
        prefs.appLanguage = norm
        _appLanguage.value = norm
        AgentRuntimeState.syncLanguage(norm)
    }

    fun setMode2(enabled: Boolean) {
        prefs.mode2Enabled = enabled
        _mode2Enabled.value = enabled
        AgentRuntimeState.syncMode2(enabled)
    }

    fun setBlackOverlayEnabled(enabled: Boolean) {
        prefs.blackOverlayEnabled = enabled
        _blackOverlayEnabled.value = enabled
    }

    fun emergencyStopAll() {
        runCatching { AgentForegroundService.stopAll(getApplication()) }
        AgentAccessibilityService.instance?.hideAllOverlays()
        AgentRuntimeState.setState(LiveConnectionState.DISCONNECTED, "तैयार है • बोलें या लिखकर काम दें")
    }

    fun addSchedule(
        title: String,
        promptText: String,
        recurrenceType: RecurrenceType,
        hour: Int,
        minute: Int,
        daysOfWeekMask: Int = 0b1111111,
        dayOfMonth: Int = 1,
        maxDurationMinutes: Int = 60
    ) {
        if (promptText.isBlank()) return
        viewModelScope.launch {
            val nextTrigger = RecurrenceCalculator.computeNextTriggerEpochMs(
                recurrenceType = recurrenceType,
                hour = hour,
                minute = minute,
                daysOfWeekMask = daysOfWeekMask,
                dayOfMonth = dayOfMonth
            )
            val entity = ScheduleEntity(
                title = title.ifBlank { "नया AI कार्य" },
                promptText = promptText.trim(),
                recurrenceType = recurrenceType.name,
                daysOfWeekMask = daysOfWeekMask,
                dayOfMonth = dayOfMonth,
                triggerHour = hour,
                triggerMinute = minute,
                maxDurationMinutes = maxDurationMinutes,
                isEnabled = true,
                nextTriggerEpochMs = nextTrigger
            )
            val id = dao.insertSchedule(entity)
            ScheduleAlarmManager.scheduleAlarm(getApplication(), entity.copy(scheduleId = id))
        }
    }

    fun toggleSchedule(schedule: ScheduleEntity) {
        viewModelScope.launch {
            val updated = schedule.copy(isEnabled = !schedule.isEnabled)
            dao.updateSchedule(updated)
            if (updated.isEnabled) {
                ScheduleAlarmManager.scheduleAlarm(getApplication(), updated)
            } else {
                ScheduleAlarmManager.cancelAlarm(getApplication(), updated.scheduleId)
            }
        }
    }

    fun deleteSchedule(schedule: ScheduleEntity) {
        viewModelScope.launch {
            ScheduleAlarmManager.cancelAlarm(getApplication(), schedule.scheduleId)
            dao.deleteSchedule(schedule)
        }
    }

    fun saveApiKeyQuick(apiKey: String) {
        prefs.geminiApiKey = apiKey
        keyPool.resetKeyHealth()
        refreshKeyPoolState()
        _apiTestMessage.value = "API Key सुरक्षित सेव हो गई ✓"
    }

    fun addApiKeyToPool(label: String, apiKey: String) {
        if (apiKey.isBlank()) return
        prefs.addApiKey(label, apiKey)
        keyPool.resetKeyHealth()
        refreshKeyPoolState()
        _apiTestMessage.value = "नई सब्सक्रिप्शन Key पूल में जुड़ गई ✓"
    }

    fun removeApiKeyFromPool(id: String) {
        prefs.removeApiKey(id)
        keyPool.resetKeyHealth(id)
        refreshKeyPoolState()
    }

    fun toggleApiKeyEnabled(id: String, enabled: Boolean) {
        prefs.setApiKeyEnabled(id, enabled)
        if (enabled) keyPool.resetKeyHealth(id)
        refreshKeyPoolState()
    }

    fun testAllApiKeys() {
        viewModelScope.launch {
            val pool = prefs.getApiKeyPool()
            if (pool.isEmpty()) {
                _apiTestMessage.value = "पूल में कोई API Key नहीं है।"
                return@launch
            }
            _apiTestMessage.value = "सभी ${pool.size} Keys जाँची जा रही हैं..."
            var okCount = 0
            for (entry in pool) {
                if (!entry.enabled) continue
                val res = plannerClient.verifyApiKey(entry.apiKey)
                if (res.success) {
                    okCount++
                    keyPool.markKeySuccess(entry.id)
                } else {
                    keyPool.markKeyFailed(entry.id, res.statusCode.takeIf { it > 0 } ?: 401, res.message)
                }
            }
            refreshKeyPoolState()
            _apiTestMessage.value = "जाँच पूर्ण: $okCount/${pool.count { it.enabled }} Keys सक्रिय और तैयार हैं ✓"
        }
    }

    fun saveSettings(
        name: String,
        apiKey: String,
        supabaseUrl: String,
        supabaseAnonKey: String,
        liveModels: String,
        plannerModels: String
    ) {
        prefs.userDisplayName = name
        if (apiKey.isNotBlank()) prefs.geminiApiKey = apiKey
        prefs.supabaseUrl = supabaseUrl
        prefs.supabaseAnonKey = supabaseAnonKey
        prefs.liveModelFailoverCsv = liveModels
        prefs.plannerModelFailoverCsv = plannerModels

        _userDisplayName.value = prefs.userDisplayName
        _supabaseUrl.value = prefs.supabaseUrl
        _supabaseAnonKey.value = prefs.supabaseAnonKey
        _liveModelsCsv.value = prefs.liveModelFailoverCsv
        _plannerModelsCsv.value = prefs.plannerModelFailoverCsv
        keyPool.resetKeyHealth()
        refreshKeyPoolState()
        _apiTestMessage.value = "सेटिंग्स EncryptedStorage में सुरक्षित सेव हो गईं ✓"
    }

    fun testGeminiApiKey(candidateKey: String) {
        viewModelScope.launch {
            _apiTestMessage.value = "कनेक्शन जाँचा जा रहा है..."
            val res = plannerClient.verifyApiKey(candidateKey)
            _apiTestMessage.value = res.message
        }
    }

    fun testSupabaseBridge() {
        viewModelScope.launch {
            _bridgeTestMessage.value = "Supabase ब्रिज जाँचा जा रहा है..."
            val (_, msg) = supabaseBridge.testConnection()
            _bridgeTestMessage.value = msg
        }
    }

    fun clearMemory() {
        viewModelScope.launch {
            app.memoryLogger.clearMemory()
        }
    }
}
