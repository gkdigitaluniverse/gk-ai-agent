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

/**
 * Single real-time reactive state bus bridging AgentForegroundService, GeminiLiveClient,
 * AgentAccessibilityService, Floating Pill, and Jetpack Compose UI.
 */
object AgentRuntimeState {

    private val _connectionState = MutableStateFlow(LiveConnectionState.DISCONNECTED)
    val connectionState: StateFlow<LiveConnectionState> = _connectionState.asStateFlow()

    private val _statusBanner = MutableStateFlow("तैयार है • बोलें या लिखकर काम दें")
    val statusBanner: StateFlow<String> = _statusBanner.asStateFlow()

    private val _activeModel = MutableStateFlow("")
    val activeModel: StateFlow<String> = _activeModel.asStateFlow()

    private val _lastError = MutableStateFlow<String?>(null)
    val lastError: StateFlow<String?> = _lastError.asStateFlow()

    private val _isMicMuted = MutableStateFlow(false)
    val isMicMuted: StateFlow<Boolean> = _isMicMuted.asStateFlow()

    private val _isSessionActive = MutableStateFlow(false)
    val isSessionActive: StateFlow<Boolean> = _isSessionActive.asStateFlow()

    private val _feed = MutableStateFlow<List<AgentFeedItem>>(emptyList())
    val feed: StateFlow<List<AgentFeedItem>> = _feed.asStateFlow()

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
    }

    fun setMicMuted(muted: Boolean) {
        _isMicMuted.value = muted
    }

    fun addFeedItem(type: FeedItemType, text: String) {
        val clean = text.trim()
        if (clean.isEmpty()) return
        val current = _feed.value
        // Merge streaming AI transcript chunks cleanly instead of spamming separate bubbles
        if (type == FeedItemType.AI_REPLY && current.isNotEmpty() && current.last().type == FeedItemType.AI_REPLY) {
            val updatedLast = current.last().copy(text = (current.last().text + " " + clean).trim())
            _feed.value = (current.dropLast(1) + updatedLast).takeLast(60)
        } else {
            _feed.value = (current + AgentFeedItem(type = type, text = clean)).takeLast(60)
        }
    }

    fun clearFeed() {
        _feed.value = emptyList()
    }
}
