package com.gkhackter.aiagent.controller

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Build
import androidx.core.app.NotificationCompat
import com.gkhackter.aiagent.security.RiskLevel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Execution state for Human-in-the-Loop (HITL) handoffs.
 */
enum class HitlState {
    IDLE,
    PAUSED_HITL,
    RESUMED,
    SKIPPED,
    TIMED_OUT
}

data class HitlRequest(
    val requestId: String,
    val title: String,
    val reason: String,
    val riskLevel: RiskLevel,
    val packageName: String = "",
    val requestedAtMs: Long,
    val timeoutMs: Long = HitlHandoffEngine.DEFAULT_TIMEOUT_MS
)

data class HitlAuditEvent(
    val requestId: String,
    val state: HitlState,
    val detail: String,
    val timestampMs: Long
)

/**
 * PHASE 2 — STEP 17: HITL Handoff State Engine.
 *
 * Manages `PAUSED_HITL` lifecycle cleanly with an injectable clock so 3-minute
 * unattended timeouts, Resume, and Skip transitions are 100% deterministic and audited.
 */
class HitlHandoffEngine(
    private val clockMs: () -> Long = { System.currentTimeMillis() }
) {
    private val _state = MutableStateFlow(HitlState.IDLE)
    val state: StateFlow<HitlState> = _state.asStateFlow()

    private val _activeRequest = MutableStateFlow<HitlRequest?>(null)
    val activeRequest: StateFlow<HitlRequest?> = _activeRequest.asStateFlow()

    private val _auditLog = MutableStateFlow<List<HitlAuditEvent>>(emptyList())
    val auditLog: StateFlow<List<HitlAuditEvent>> = _auditLog.asStateFlow()

    @Synchronized
    fun pauseForHuman(
        requestId: String,
        title: String,
        reason: String,
        riskLevel: RiskLevel,
        packageName: String = "",
        timeoutMs: Long = DEFAULT_TIMEOUT_MS
    ): HitlRequest {
        val now = clockMs()
        val req = HitlRequest(
            requestId = requestId,
            title = title,
            reason = reason,
            riskLevel = riskLevel,
            packageName = packageName,
            requestedAtMs = now,
            timeoutMs = timeoutMs.coerceAtLeast(1_000L)
        )
        _activeRequest.value = req
        _state.value = HitlState.PAUSED_HITL
        appendLog(requestId, HitlState.PAUSED_HITL, "Paused for human: $reason", now)
        return req
    }

    @Synchronized
    fun resume(requestId: String? = null): Boolean {
        val req = _activeRequest.value ?: return false
        if (_state.value != HitlState.PAUSED_HITL) return false
        if (requestId != null && req.requestId != requestId) return false
        val now = clockMs()
        _state.value = HitlState.RESUMED
        _activeRequest.value = null
        appendLog(req.requestId, HitlState.RESUMED, "User resumed task", now)
        return true
    }

    @Synchronized
    fun skip(requestId: String? = null, note: String = "User skipped step"): Boolean {
        val req = _activeRequest.value ?: return false
        if (_state.value != HitlState.PAUSED_HITL) return false
        if (requestId != null && req.requestId != requestId) return false
        val now = clockMs()
        _state.value = HitlState.SKIPPED
        _activeRequest.value = null
        appendLog(req.requestId, HitlState.SKIPPED, note, now)
        return true
    }

    /**
     * Checks whether an active `PAUSED_HITL` request has exceeded its unattended timeout
     * (default: 3 minutes = 180,000 ms). Logs `TIMED_OUT` exactly once.
     */
    @Synchronized
    fun checkTimeout(): Boolean {
        val req = _activeRequest.value ?: return false
        if (_state.value != HitlState.PAUSED_HITL) return false
        val now = clockMs()
        if (now - req.requestedAtMs >= req.timeoutMs) {
            _state.value = HitlState.TIMED_OUT
            _activeRequest.value = null
            appendLog(
                req.requestId,
                HitlState.TIMED_OUT,
                "Unattended HITL timeout after ${req.timeoutMs / 1000}s",
                now
            )
            return true
        }
        return false
    }

    @Synchronized
    fun remainingSeconds(): Long {
        val req = _activeRequest.value ?: return 0L
        if (_state.value != HitlState.PAUSED_HITL) return 0L
        val leftMs = (req.requestedAtMs + req.timeoutMs) - clockMs()
        return (leftMs.coerceAtLeast(0L) + 999L) / 1000L
    }

    private fun appendLog(requestId: String, state: HitlState, detail: String, nowMs: Long) {
        _auditLog.value = (_auditLog.value + HitlAuditEvent(requestId, state, detail, nowMs)).takeLast(100)
    }

    companion object {
        const val DEFAULT_TIMEOUT_MS = 180_000L // 3 minutes
        const val NOTIFICATION_CHANNEL_ID = "gk_hitl_alerts"
        const val NOTIFICATION_ID = 5107
    }
}

/**
 * Android-side alert emitter: audible chime + high-priority notification for HITL pauses.
 */
object HitlAlertNotifier {

    fun playChime() {
        var tone: ToneGenerator? = null
        try {
            tone = ToneGenerator(AudioManager.STREAM_NOTIFICATION, 85)
            tone.startTone(ToneGenerator.TONE_PROP_BEEP2, 220)
        } catch (_: Throwable) {
        } finally {
            try {
                tone?.release()
            } catch (_: Throwable) {
            }
        }
    }

    fun showHighPriorityNotification(context: Context, request: HitlRequest) {
        try {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val channel = NotificationChannel(
                    HitlHandoffEngine.NOTIFICATION_CHANNEL_ID,
                    "GK Human Approval Alerts",
                    NotificationManager.IMPORTANCE_HIGH
                ).apply {
                    description = "Alerts when GK AI Agent pauses for human confirmation or login/OTP."
                    enableVibration(true)
                }
                nm.createNotificationChannel(channel)
            }
            val notif = NotificationCompat.Builder(context, HitlHandoffEngine.NOTIFICATION_CHANNEL_ID)
                .setSmallIcon(android.R.drawable.ic_dialog_alert)
                .setContentTitle(request.title.ifBlank { "GK को आपकी अनुमति चाहिए" })
                .setContentText(request.reason)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setAutoCancel(true)
                .build()
            nm.notify(HitlHandoffEngine.NOTIFICATION_ID, notif)
        } catch (_: Throwable) {
        }
    }

    fun dismissNotification(context: Context) {
        try {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            nm?.cancel(HitlHandoffEngine.NOTIFICATION_ID)
        } catch (_: Throwable) {
        }
    }
}
