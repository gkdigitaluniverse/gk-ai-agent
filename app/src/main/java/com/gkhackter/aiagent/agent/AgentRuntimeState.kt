package com.gkhackter.aiagent.agent

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class LiveConnectionState {
    DISCONNECTED,
    CONNECTING,
    CONNECTED_LISTENING,
    AI_SPEAKING,
    EXECUTING_ACTION,
    PAUSED_NEEDS_HUMAN,
    ERROR
}

enum class JarvisVisualState {
    CONNECTED_LISTENING,  // Blue-Cyan pulse
    THINKING_ACTING,      // Purple-Gold spin
    SPEAKING,             // Emerald Green wave
    PAUSED_MUTED,         // Slate Gray
    TAMPER_ALERT          // Crimson Red pulse
}

enum class FeedItemType {
    USER_VOICE,
    USER_TEXT,
    AI_REPLY,
    ACTION_MILESTONE,
    SYSTEM_ALERT
}

data class AgentFeedItem(
    val id: Long = System.nanoTime(),
    val type: FeedItemType,
    val text: String,
    val timestamp: String = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date())
)

data class MissionStepUi(
    val stepOrder: Int,
    val instruction: String,
    val status: String, // PENDING, IN_PROGRESS, DONE, SKIPPED, BLOCKED
    val resultNote: String = ""
)

/**
 * Single real-time reactive state bus bridging AgentForegroundService, GeminiLiveClient,
 * AgentAccessibilityService, Jarvis Floating Overlay, Chat History, and Jetpack Compose UI.
 */
object AgentRuntimeState {

    private val _connectionState = MutableStateFlow(LiveConnectionState.DISCONNECTED)
    val connectionState: StateFlow<LiveConnectionState> = _connectionState.asStateFlow()

    private val _visualState = MutableStateFlow(JarvisVisualState.PAUSED_MUTED)
    val visualState: StateFlow<JarvisVisualState> = _visualState.asStateFlow()

    private val _statusBanner = MutableStateFlow("तैयार है • बोलें या लिखकर काम दें")
    val statusBanner: StateFlow<String> = _statusBanner.asStateFlow()

    private val _activeModel = MutableStateFlow("")
    val activeModel: StateFlow<String> = _activeModel.asStateFlow()

    private val _activeKeyLabel = MutableStateFlow("")
    val activeKeyLabel: StateFlow<String> = _activeKeyLabel.asStateFlow()

    private val _lastError = MutableStateFlow<String?>(null)
    val lastError: StateFlow<String?> = _lastError.asStateFlow()

    private val _isMicMuted = MutableStateFlow(false)
    val isMicMuted: StateFlow<Boolean> = _isMicMuted.asStateFlow()

    private val _isSilentLibraryMode = MutableStateFlow(false)
    val isSilentLibraryMode: StateFlow<Boolean> = _isSilentLibraryMode.asStateFlow()

    private val _isAntiTheftEnabled = MutableStateFlow(true)
    val isAntiTheftEnabled: StateFlow<Boolean> = _isAntiTheftEnabled.asStateFlow()

    private val _selectedVoiceName = MutableStateFlow("Charon")
    val selectedVoiceName: StateFlow<String> = _selectedVoiceName.asStateFlow()

    private val _isSessionActive = MutableStateFlow(false)
    val isSessionActive: StateFlow<Boolean> = _isSessionActive.asStateFlow()

    // Strict Active-Bubble Gate ("गोल घेरा"): Mode 2 Watchdog & Auto Next Step run ONLY when true
    private val _isFloatingBubbleActive = MutableStateFlow(false)
    val isFloatingBubbleActive: StateFlow<Boolean> = _isFloatingBubbleActive.asStateFlow()

    private val _liveCaption = MutableStateFlow("")
    val liveCaption: StateFlow<String> = _liveCaption.asStateFlow()

    private val _currentStepLabel = MutableStateFlow("")
    val currentStepLabel: StateFlow<String> = _currentStepLabel.asStateFlow()

    private val _audioAmplitude = MutableStateFlow(0f)
    val audioAmplitude: StateFlow<Float> = _audioAmplitude.asStateFlow()

    private val _totalTokensUsed = MutableStateFlow(0L)
    val totalTokensUsed: StateFlow<Long> = _totalTokensUsed.asStateFlow()

    private val _missionSteps = MutableStateFlow<List<MissionStepUi>>(emptyList())
    val missionSteps: StateFlow<List<MissionStepUi>> = _missionSteps.asStateFlow()

    private val _feed = MutableStateFlow<List<AgentFeedItem>>(emptyList())
    val feed: StateFlow<List<AgentFeedItem>> = _feed.asStateFlow()

    // Phase 2: Active Chat Session state (0L = fresh New Chat, >0L = saved/resumed chat)
    private val _activeChatId = MutableStateFlow(0L)
    val activeChatId: StateFlow<Long> = _activeChatId.asStateFlow()

    private val _activeChatTitle = MutableStateFlow("नई चैट")
    val activeChatTitle: StateFlow<String> = _activeChatTitle.asStateFlow()

    // Live sync for self-app control updates
    private val _mode2Sync = MutableStateFlow(true)
    val mode2Sync: StateFlow<Boolean> = _mode2Sync.asStateFlow()

    private val _mode2NextStepSync = MutableStateFlow(true)
    val mode2NextStepSync: StateFlow<Boolean> = _mode2NextStepSync.asStateFlow()

    private val _languageSync = MutableStateFlow("hi")
    val languageSync: StateFlow<String> = _languageSync.asStateFlow()

    fun setFloatingBubbleActive(active: Boolean) {
        _isFloatingBubbleActive.value = active
    }

    fun setActiveChat(chatId: Long, title: String) {
        _activeChatId.value = chatId
        _activeChatTitle.value = title.ifBlank { "नई चैट" }
    }

    fun replaceFeed(items: List<AgentFeedItem>) {
        _feed.value = items.takeLast(80)
    }

    fun syncMode2(enabled: Boolean) {
        _mode2Sync.value = enabled
    }

    fun syncMode2NextStep(enabled: Boolean) {
        _mode2NextStepSync.value = enabled
    }

    fun syncLanguage(lang: String) {
        _languageSync.value = if (lang == "en") "en" else "hi"
    }

    fun setState(
        state: LiveConnectionState,
        banner: String,
        model: String? = null,
        error: String? = null
    ) {
        _connectionState.value = state
        _statusBanner.value = banner
        if (model != null) _activeModel.value = model
        _lastError.value = error
        _isSessionActive.value = state in setOf(
            LiveConnectionState.CONNECTING,
            LiveConnectionState.CONNECTED_LISTENING,
            LiveConnectionState.AI_SPEAKING,
            LiveConnectionState.EXECUTING_ACTION,
            LiveConnectionState.PAUSED_NEEDS_HUMAN
        )
        _visualState.value = when (state) {
            LiveConnectionState.CONNECTED_LISTENING ->
                if (_isMicMuted.value) JarvisVisualState.PAUSED_MUTED else JarvisVisualState.CONNECTED_LISTENING
            LiveConnectionState.CONNECTING,
            LiveConnectionState.EXECUTING_ACTION -> JarvisVisualState.THINKING_ACTING
            LiveConnectionState.AI_SPEAKING -> JarvisVisualState.SPEAKING
            LiveConnectionState.PAUSED_NEEDS_HUMAN -> JarvisVisualState.TAMPER_ALERT
            LiveConnectionState.ERROR -> JarvisVisualState.TAMPER_ALERT
            LiveConnectionState.DISCONNECTED -> JarvisVisualState.PAUSED_MUTED
        }
    }

    fun setVisualStateOverride(state: JarvisVisualState) {
        _visualState.value = state
    }

    fun setMicMuted(muted: Boolean) {
        _isMicMuted.value = muted
        if (_connectionState.value == LiveConnectionState.CONNECTED_LISTENING) {
            _visualState.value = if (muted) JarvisVisualState.PAUSED_MUTED else JarvisVisualState.CONNECTED_LISTENING
        }
    }

    fun setActiveKeyLabel(label: String) {
        _activeKeyLabel.value = label
    }

    fun setSilentLibraryMode(enabled: Boolean) {
        _isSilentLibraryMode.value = enabled
    }

    fun setAntiTheftEnabled(enabled: Boolean) {
        _isAntiTheftEnabled.value = enabled
    }

    fun setSelectedVoiceName(voice: String) {
        _selectedVoiceName.value = voice
    }

    fun updateLiveCaption(caption: String, append: Boolean = false) {
        val clean = caption.trim()
        if (clean.isEmpty()) return
        _liveCaption.value = if (append && _liveCaption.value.isNotBlank()) {
            ("${_liveCaption.value} $clean").takeLast(160)
        } else {
            clean.takeLast(160)
        }
    }

    fun clearLiveCaption() {
        _liveCaption.value = ""
    }

    fun setCurrentStepLabel(label: String) {
        _currentStepLabel.value = label.trim().take(80)
    }

    fun setAudioAmplitude(level: Float) {
        _audioAmplitude.value = level.coerceIn(0f, 1f)
    }

    fun addTokensUsed(tokens: Long) {
        if (tokens > 0) _totalTokensUsed.value += tokens
    }

    fun setMissionSteps(steps: List<MissionStepUi>) {
        _missionSteps.value = steps
    }

    fun addFeedItem(type: FeedItemType, text: String) {
        val clean = text.trim()
        if (clean.isEmpty()) return
        val current = _feed.value
        if (type == FeedItemType.AI_REPLY && current.isNotEmpty() && current.last().type == FeedItemType.AI_REPLY) {
            val updatedLast = current.last().copy(text = (current.last().text + " " + clean).trim())
            _feed.value = (current.dropLast(1) + updatedLast).takeLast(60)
            updateLiveCaption(updatedLast.text, append = false)
        } else {
            _feed.value = (current + AgentFeedItem(type = type, text = clean)).takeLast(60)
            if (type == FeedItemType.AI_REPLY) {
                updateLiveCaption(clean, append = false)
            } else if (type == FeedItemType.ACTION_MILESTONE) {
                setCurrentStepLabel(clean)
            }
        }
    }

    fun upsertStreamingFeedItem(type: FeedItemType, fullText: String, itemId: Long) {
        val clean = fullText.trim()
        if (clean.isEmpty()) return
        val current = _feed.value
        val existingIndex = current.indexOfLast { it.id == itemId }
        if (existingIndex >= 0) {
            val mutable = current.toMutableList()
            mutable[existingIndex] = mutable[existingIndex].copy(text = clean)
            _feed.value = mutable
        } else {
            _feed.value = (current + AgentFeedItem(id = itemId, type = type, text = clean)).takeLast(80)
        }
        if (type == FeedItemType.AI_REPLY) {
            updateLiveCaption(clean, append = false)
        }
    }

    fun clearFeed() {
        _feed.value = emptyList()
        _liveCaption.value = ""
        _currentStepLabel.value = ""
        _missionSteps.value = emptyList()
        _activeCheckpointSummary.value = ""
    }

    private val _activeGearLabel = MutableStateFlow("Gear 1 • Fast Clicker")
    val activeGearLabel: StateFlow<String> = _activeGearLabel.asStateFlow()

    private val _liveScreen1FpsActive = MutableStateFlow(false)
    val liveScreen1FpsActive: StateFlow<Boolean> = _liveScreen1FpsActive.asStateFlow()

    private val _activeCheckpointSummary = MutableStateFlow("")
    val activeCheckpointSummary: StateFlow<String> = _activeCheckpointSummary.asStateFlow()

    fun setActiveModelAndGear(modelId: String, gearLabel: String) {
        _activeModel.value = modelId
        _activeGearLabel.value = gearLabel
    }

    fun setLiveScreen1FpsActive(active: Boolean) {
        _liveScreen1FpsActive.value = active
    }

    fun setActiveCheckpointSummary(summary: String) {
        _activeCheckpointSummary.value = summary
    }
}
