package com.gkhackter.aiagent.service

/**
 * Phase 5 — Step 45: `SCHEDULE_EXACT_ALARM` Permission Flow & Boot Recovery.
 *
 * Guarantees:
 * 1. API 31+ (`S`) always checks `canScheduleExactAlarms()` before scheduling exact alarms.
 * 2. When exact-alarm permission is denied/revoked, falls back gracefully to an inexact
 *    window alarm (zero `SecurityException` crash) and flags `needsSettingsPrompt = true`.
 * 3. `BOOT_COMPLETED` / `TIME_SET` / `TIMEZONE_CHANGED` re-registers pending alarms ONLY —
 *    never triggers a banned direct Foreground Service start from boot broadcast on Android 14–16.
 */
enum class AlarmScheduleMode {
    EXACT_ALLOW_WHILE_IDLE,
    INEXACT_FALLBACK
}

data class ScheduledAlarmSpec(
    val enqueueSeq: Long,
    val taskKey: String,
    val triggerAtEpochMs: Long
)

data class AlarmScheduleResult(
    val mode: AlarmScheduleMode,
    val scheduled: Boolean,
    val needsSettingsPrompt: Boolean,
    val enqueueSeq: Long
)

data class BootRecoveryReport(
    val triggerAction: String,
    val totalPending: Int,
    val exactRegistered: Int,
    val inexactFallbackRegistered: Int,
    val skippedPastCount: Int,
    val needsExactAlarmPrompt: Boolean,
    val attemptedBannedBootFgsStart: Boolean = false
)

interface ExactAlarmPlatformBridge {
    fun sdkInt(): Int
    fun canScheduleExactAlarms(): Boolean
    fun scheduleExact(spec: ScheduledAlarmSpec): Boolean
    fun scheduleInexactWindow(spec: ScheduledAlarmSpec, windowMs: Long): Boolean
}

interface PendingAlarmSource {
    suspend fun loadPendingAlarms(): List<ScheduledAlarmSpec>
}

class ExactAlarmScheduler(
    private val platform: ExactAlarmPlatformBridge,
    private val inexactWindowMs: Long = DEFAULT_INEXACT_WINDOW_MS
) {

    fun schedule(spec: ScheduledAlarmSpec): AlarmScheduleResult {
        val requiresPermissionCheck = platform.sdkInt() >= ANDROID_S_API
        val canExact = if (requiresPermissionCheck) platform.canScheduleExactAlarms() else true

        return if (canExact) {
            val ok = platform.scheduleExact(spec)
            AlarmScheduleResult(
                mode = AlarmScheduleMode.EXACT_ALLOW_WHILE_IDLE,
                scheduled = ok,
                needsSettingsPrompt = false,
                enqueueSeq = spec.enqueueSeq
            )
        } else {
            val ok = platform.scheduleInexactWindow(spec, inexactWindowMs)
            AlarmScheduleResult(
                mode = AlarmScheduleMode.INEXACT_FALLBACK,
                scheduled = ok,
                needsSettingsPrompt = true,
                enqueueSeq = spec.enqueueSeq
            )
        }
    }

    companion object {
        const val ANDROID_S_API = 31
        const val DEFAULT_INEXACT_WINDOW_MS = 10L * 60L * 1000L
    }
}

class BootRecoveryCoordinator(
    private val scheduler: ExactAlarmScheduler,
    private val alarmSource: PendingAlarmSource,
    private val pastGraceMs: Long = DEFAULT_PAST_GRACE_MS
) {

    suspend fun onRecoveryBroadcast(
        action: String,
        nowMs: Long = System.currentTimeMillis()
    ): BootRecoveryReport {
        val pending = alarmSource.loadPendingAlarms()
        var exactCount = 0
        var inexactCount = 0
        var skippedPast = 0
        var needsPrompt = false

        for (spec in pending) {
            if (spec.triggerAtEpochMs < (nowMs - pastGraceMs)) {
                skippedPast++
                continue
            }
            val res = scheduler.schedule(spec)
            if (res.needsSettingsPrompt) needsPrompt = true
            if (res.scheduled) {
                when (res.mode) {
                    AlarmScheduleMode.EXACT_ALLOW_WHILE_IDLE -> exactCount++
                    AlarmScheduleMode.INEXACT_FALLBACK -> inexactCount++
                }
            }
        }

        return BootRecoveryReport(
            triggerAction = action,
            totalPending = pending.size,
            exactRegistered = exactCount,
            inexactFallbackRegistered = inexactCount,
            skippedPastCount = skippedPast,
            needsExactAlarmPrompt = needsPrompt,
            attemptedBannedBootFgsStart = false
        )
    }

    companion object {
        const val ACTION_BOOT_COMPLETED = "android.intent.action.BOOT_COMPLETED"
        const val ACTION_TIME_SET = "android.intent.action.TIME_SET"
        const val ACTION_TIMEZONE_CHANGED = "android.intent.action.TIMEZONE_CHANGED"
        const val DEFAULT_PAST_GRACE_MS = 60_000L
    }
}
