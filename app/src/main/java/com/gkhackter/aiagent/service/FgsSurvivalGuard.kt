package com.gkhackter.aiagent.service

/**
 * Phase 5 — Step 44: Android 15–16 Compliant `specialUse` Orchestrator FGS Guard.
 *
 * Provides deterministic, JVM-testable lifecycle enforcement without modifying
 * the frozen v5.0.3 `AgentForegroundService`:
 * 1. Validates `PROPERTY_SPECIAL_USE_FGS_SUBTYPE` justification.
 * 2. Enforces `<1s` `startForeground()` SLA tracking (`START_FOREGROUND_BUDGET_MS = 1_000L`).
 * 3. Handles Android 15+ `onTimeout(startId, fgsType)` with idempotent safe shutdown
 *    to prevent `ForegroundServiceDidNotStopInTimeException`.
 * 4. Emits structured audit events for every transition.
 */
object FgsConstants {
    const val START_FOREGROUND_BUDGET_MS = 1_000L
    const val FGS_TYPE_SPECIAL_USE = 0x40000000 // ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
    const val PROPERTY_SPECIAL_USE_FGS_SUBTYPE = "android.app.PROPERTY_SPECIAL_USE_FGS_SUBTYPE"
    const val MIN_SUBTYPE_DESCRIPTION_LEN = 15
}

enum class FgsLifecycleState {
    STOPPED,
    STARTING,
    FOREGROUND_ACTIVE,
    TIMED_OUT_SHUTDOWN,
    FAILED_CONFIG
}

data class FgsAuditEvent(
    val eventType: String,
    val detail: String,
    val elapsedMs: Long,
    val timestampMs: Long
)

fun interface FgsAuditSink {
    fun record(event: FgsAuditEvent)
}

data class FgsPromotionResult(
    val ok: Boolean,
    val withinSla: Boolean,
    val elapsedMs: Long,
    val state: FgsLifecycleState,
    val errorCode: String? = null
)

class FgsSurvivalGuard(
    private val auditSink: FgsAuditSink = FgsAuditSink { },
    private val startBudgetMs: Long = FgsConstants.START_FOREGROUND_BUDGET_MS
) {
    var state: FgsLifecycleState = FgsLifecycleState.STOPPED
        private set

    private var createdAtMs: Long = 0L
    private var timeoutHandled: Boolean = false

    fun validateSubtypeJustification(subtypeValue: String?): Boolean {
        val clean = subtypeValue?.trim().orEmpty()
        return clean.length >= FgsConstants.MIN_SUBTYPE_DESCRIPTION_LEN
    }

    fun onServiceCreate(nowMs: Long = System.currentTimeMillis()) {
        createdAtMs = nowMs
        timeoutHandled = false
        state = FgsLifecycleState.STARTING
        auditSink.record(
            FgsAuditEvent(
                eventType = "FGS_CREATED",
                detail = "Orchestrator FGS entered STARTING state.",
                elapsedMs = 0L,
                timestampMs = nowMs
            )
        )
    }

    fun onStartForegroundCalled(
        fgsType: Int,
        nowMs: Long = System.currentTimeMillis()
    ): FgsPromotionResult {
        val elapsed = (nowMs - createdAtMs).coerceAtLeast(0L)
        if ((fgsType and FgsConstants.FGS_TYPE_SPECIAL_USE) == 0) {
            state = FgsLifecycleState.FAILED_CONFIG
            auditSink.record(
                FgsAuditEvent(
                    eventType = "FGS_WRONG_TYPE",
                    detail = "Expected specialUse flag (0x${FgsConstants.FGS_TYPE_SPECIAL_USE.toString(16)}), got $fgsType",
                    elapsedMs = elapsed,
                    timestampMs = nowMs
                )
            )
            return FgsPromotionResult(
                ok = false,
                withinSla = elapsed <= startBudgetMs,
                elapsedMs = elapsed,
                state = state,
                errorCode = "MISSING_SPECIAL_USE_TYPE"
            )
        }

        val withinSla = elapsed <= startBudgetMs
        state = FgsLifecycleState.FOREGROUND_ACTIVE
        auditSink.record(
            FgsAuditEvent(
                eventType = if (withinSla) "FGS_PROMOTED_OK" else "FGS_SLA_BREACH",
                detail = if (withinSla) {
                    "Promoted to specialUse foreground in ${elapsed}ms."
                } else {
                    "startForeground took ${elapsed}ms (budget ${startBudgetMs}ms)."
                },
                elapsedMs = elapsed,
                timestampMs = nowMs
            )
        )
        return FgsPromotionResult(
            ok = true,
            withinSla = withinSla,
            elapsedMs = elapsed,
            state = state,
            errorCode = if (withinSla) null else "START_FOREGROUND_SLOW"
        )
    }

    /**
     * Android 15–16 `Service.onTimeout(startId, fgsType)` idempotent shutdown handler.
     */
    fun onTimeout(
        startId: Int,
        fgsType: Int,
        nowMs: Long = System.currentTimeMillis(),
        onSafeStop: () -> Unit
    ): Boolean {
        if (timeoutHandled) return false
        timeoutHandled = true
        val elapsed = (nowMs - createdAtMs).coerceAtLeast(0L)
        state = FgsLifecycleState.TIMED_OUT_SHUTDOWN
        auditSink.record(
            FgsAuditEvent(
                eventType = "FGS_TIMEOUT_STOP",
                detail = "Android onTimeout fired for startId=$startId fgsType=$fgsType; invoking safe stop.",
                elapsedMs = elapsed,
                timestampMs = nowMs
            )
        )
        onSafeStop()
        return true
    }

    fun onServiceDestroy(nowMs: Long = System.currentTimeMillis()) {
        val elapsed = (nowMs - createdAtMs).coerceAtLeast(0L)
        state = FgsLifecycleState.STOPPED
        auditSink.record(
            FgsAuditEvent(
                eventType = "FGS_STOPPED",
                detail = "Orchestrator FGS destroyed cleanly.",
                elapsedMs = elapsed,
                timestampMs = nowMs
            )
        )
    }
}
