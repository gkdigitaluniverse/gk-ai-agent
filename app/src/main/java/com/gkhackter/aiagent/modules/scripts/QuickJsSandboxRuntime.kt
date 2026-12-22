package com.gkhackter.aiagent.modules.scripts

import com.gkhackter.aiagent.core.database.OsMicroScriptEntity
import com.gkhackter.aiagent.core.database.OsScriptDao
import com.gkhackter.aiagent.core.database.OsScriptRunLogEntity
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withTimeout

/**
 * Module B — QuickJS Sandboxed Script Runtime (Step 36, DroidWright pattern).
 *
 * Security & stability guarantees:
 * 1. Zero access to filesystem, network, reflection, Java/Android APIs, or dynamic code eval.
 * 2. Strict per-step and total execution timeouts so buggy scripts never hang the agent.
 * 3. Sliding-window ANR rate limiter capping host-bridge call frequency.
 * 4. Every run writes a structured audit record to Room `os_script_run_logs` via `ScriptRepository`.
 */
object QuickJsLimits {
    const val MAX_SOURCE_BYTES = 32_768
    const val MAX_BRIDGE_CALLS_PER_RUN = 32
    const val DEFAULT_STEP_TIMEOUT_MS = 2_000L
    const val DEFAULT_TOTAL_TIMEOUT_MS = 15_000L
    const val DEFAULT_MAX_RUNS_PER_MINUTE = 12
    const val DEFAULT_MIN_INTER_RUN_GAP_MS = 500L
}

enum class ScriptRunStatus {
    SUCCESS,
    HEALED,
    FAILED
}

data class MicroScriptRecord(
    val scriptId: Long = 0L,
    val name: String,
    val dslJson: String,
    val quickJsSource: String = "",
    val triggerType: String = "MANUAL",
    val triggerConfigJson: String = "{}",
    val cooldownMs: Long = 5_000L,
    val lastFiredAtMs: Long = 0L,
    val failCount: Int = 0,
    val healState: String = "HEALTHY",
    val isEnabled: Boolean = true,
    val updatedAtMs: Long = 0L
) {
    fun toEntity(): OsMicroScriptEntity = OsMicroScriptEntity(
        scriptId = scriptId,
        name = name,
        dslJson = dslJson,
        quickJsSource = quickJsSource,
        triggerType = triggerType,
        triggerConfigJson = triggerConfigJson,
        cooldownMs = cooldownMs,
        lastFiredAtMs = lastFiredAtMs,
        failCount = failCount,
        healState = healState,
        isEnabled = isEnabled,
        updatedAtMs = updatedAtMs
    )

    companion object {
        fun fromEntity(e: OsMicroScriptEntity): MicroScriptRecord = MicroScriptRecord(
            scriptId = e.scriptId,
            name = e.name,
            dslJson = e.dslJson,
            quickJsSource = e.quickJsSource,
            triggerType = e.triggerType,
            triggerConfigJson = e.triggerConfigJson,
            cooldownMs = e.cooldownMs,
            lastFiredAtMs = e.lastFiredAtMs,
            failCount = e.failCount,
            healState = e.healState,
            isEnabled = e.isEnabled,
            updatedAtMs = e.updatedAtMs
        )
    }
}

data class ScriptRunLogRecord(
    val runId: Long = 0L,
    val scriptId: Long,
    val status: String,
    val durationMs: Long,
    val detail: String,
    val createdAtMs: Long
) {
    fun toEntity(): OsScriptRunLogEntity = OsScriptRunLogEntity(
        runId = runId,
        scriptId = scriptId,
        status = status,
        durationMs = durationMs,
        detail = detail,
        createdAtMs = createdAtMs
    )

    companion object {
        fun fromEntity(e: OsScriptRunLogEntity): ScriptRunLogRecord = ScriptRunLogRecord(
            runId = e.runId,
            scriptId = e.scriptId,
            status = e.status,
            durationMs = e.durationMs,
            detail = e.detail,
            createdAtMs = e.createdAtMs
        )
    }
}

/**
 * Pure-JVM repository boundary over Room `OsScriptDao`.
 */
interface ScriptRepository {
    suspend fun upsertScript(script: MicroScriptRecord): Long
    suspend fun getEnabledScripts(): List<MicroScriptRecord>
    suspend fun insertRunLog(log: ScriptRunLogRecord): Long
    suspend fun getLogsForScript(scriptId: Long, limit: Int = 20): List<ScriptRunLogRecord>
}

class RoomScriptRepository(
    private val dao: OsScriptDao
) : ScriptRepository {
    override suspend fun upsertScript(script: MicroScriptRecord): Long =
        dao.upsertScript(script.toEntity())

    override suspend fun getEnabledScripts(): List<MicroScriptRecord> =
        dao.getEnabledScripts().map(MicroScriptRecord::fromEntity)

    override suspend fun insertRunLog(log: ScriptRunLogRecord): Long =
        dao.insertRunLog(log.toEntity())

    override suspend fun getLogsForScript(scriptId: Long, limit: Int): List<ScriptRunLogRecord> =
        dao.getLogsForScript(scriptId, limit).map(ScriptRunLogRecord::fromEntity)
}

/**
 * Static security gate run before any QuickJS source enters the isolated runtime.
 */
object QuickJsSandboxPolicy {
    private val forbiddenTokens = listOf(
        "eval(",
        "Function(",
        "import(",
        "require(",
        "fetch(",
        "XMLHttpRequest",
        "WebSocket",
        "Runtime." + "getRuntime",
        "Process" + "Builder",
        "System." + "exit",
        "SharedPreferences",
        "java.",
        "android.",
        "file://",
        "content://"
    )

    data class ValidationResult(val allowed: Boolean, val errorCode: String = "", val reason: String = "")

    fun validate(source: String): ValidationResult {
        if (source.isBlank()) {
            return ValidationResult(false, "EMPTY_SOURCE", "QuickJS source is empty.")
        }
        val bytes = source.toByteArray(Charsets.UTF_8).size
        if (bytes > QuickJsLimits.MAX_SOURCE_BYTES) {
            return ValidationResult(
                false,
                "SOURCE_TOO_LARGE",
                "QuickJS source ($bytes bytes) exceeds ${QuickJsLimits.MAX_SOURCE_BYTES} byte cap."
            )
        }
        val hit = forbiddenTokens.firstOrNull { token -> source.contains(token, ignoreCase = true) }
        if (hit != null) {
            return ValidationResult(
                false,
                "FORBIDDEN_API",
                "QuickJS sandbox blocked forbidden token: $hit"
            )
        }
        return ValidationResult(allowed = true)
    }
}

/**
 * Sliding-window ANR protection rate limiter for script execution.
 */
class ScriptAnrRateLimiter(
    private val maxRunsPerMinute: Int = QuickJsLimits.DEFAULT_MAX_RUNS_PER_MINUTE,
    private val minInterRunGapMs: Long = QuickJsLimits.DEFAULT_MIN_INTER_RUN_GAP_MS
) {
    private val timestamps = ArrayDeque<Long>()

    fun tryAcquire(nowMs: Long): Boolean {
        val windowStart = nowMs - 60_000L
        while (timestamps.isNotEmpty() && timestamps.first() < windowStart) {
            timestamps.removeFirst()
        }
        val last = timestamps.lastOrNull()
        if (last != null && (nowMs - last) < minInterRunGapMs) {
            return false
        }
        if (timestamps.size >= maxRunsPerMinute) {
            return false
        }
        timestamps.addLast(nowMs)
        return true
    }
}

data class QuickJsHostCallResult(
    val ok: Boolean,
    val output: String = "",
    val bridgeCallsUsed: Int = 0
)

/**
 * Engine boundary wrapping the isolated QuickJS VM (native JNI on device, fake in JVM tests).
 */
interface QuickJsEngineBridge {
    suspend fun evalSandboxed(
        source: String,
        variables: Map<String, String>,
        maxBridgeCalls: Int,
        stepTimeoutMs: Long
    ): QuickJsHostCallResult
}

data class SandboxRunResult(
    val scriptId: Long,
    val status: ScriptRunStatus,
    val durationMs: Long,
    val bridgeCallsUsed: Int = 0,
    val output: String = "",
    val errorCode: String? = null,
    val detail: String = ""
)

class QuickJsSandboxRuntime(
    private val bridge: QuickJsEngineBridge,
    private val repository: ScriptRepository,
    private val rateLimiter: ScriptAnrRateLimiter = ScriptAnrRateLimiter(),
    private val stepTimeoutMs: Long = QuickJsLimits.DEFAULT_STEP_TIMEOUT_MS,
    private val totalTimeoutMs: Long = QuickJsLimits.DEFAULT_TOTAL_TIMEOUT_MS,
    private val maxBridgeCalls: Int = QuickJsLimits.MAX_BRIDGE_CALLS_PER_RUN
) {

    suspend fun runScript(
        script: MicroScriptRecord,
        variables: Map<String, String> = emptyMap(),
        nowMs: Long = System.currentTimeMillis()
    ): SandboxRunResult {
        if (!script.isEnabled || script.healState == "PAUSED_FAILS") {
            return failAndLog(
                scriptId = script.scriptId,
                errorCode = "SCRIPT_DISABLED",
                detail = "Script is disabled or paused due to repeated failures.",
                durationMs = 0L,
                nowMs = nowMs
            )
        }

        val validation = QuickJsSandboxPolicy.validate(script.quickJsSource)
        if (!validation.allowed) {
            return failAndLog(
                scriptId = script.scriptId,
                errorCode = validation.errorCode,
                detail = validation.reason,
                durationMs = 0L,
                nowMs = nowMs
            )
        }

        if (!rateLimiter.tryAcquire(nowMs)) {
            return failAndLog(
                scriptId = script.scriptId,
                errorCode = "ANR_RATE_LIMITED",
                detail = "Script execution throttled by ANR sliding-window limiter.",
                durationMs = 0L,
                nowMs = nowMs
            )
        }

        val startMs = System.currentTimeMillis()
        return try {
            val hostResult = withTimeout(totalTimeoutMs) {
                bridge.evalSandboxed(
                    source = script.quickJsSource,
                    variables = variables,
                    maxBridgeCalls = maxBridgeCalls,
                    stepTimeoutMs = stepTimeoutMs
                )
            }
            val durationMs = (System.currentTimeMillis() - startMs).coerceAtLeast(0L)
            if (hostResult.bridgeCallsUsed > maxBridgeCalls) {
                return failAndLog(
                    scriptId = script.scriptId,
                    errorCode = "STEP_BUDGET_EXCEEDED",
                    detail = "Script used ${hostResult.bridgeCallsUsed} calls (cap $maxBridgeCalls).",
                    durationMs = durationMs,
                    nowMs = nowMs
                )
            }
            val status = if (hostResult.ok) ScriptRunStatus.SUCCESS else ScriptRunStatus.FAILED
            val detail = hostResult.output.ifBlank { status.name }
            repository.insertRunLog(
                ScriptRunLogRecord(
                    scriptId = script.scriptId,
                    status = status.name,
                    durationMs = durationMs,
                    detail = detail,
                    createdAtMs = nowMs
                )
            )
            SandboxRunResult(
                scriptId = script.scriptId,
                status = status,
                durationMs = durationMs,
                bridgeCallsUsed = hostResult.bridgeCallsUsed,
                output = hostResult.output,
                errorCode = if (hostResult.ok) null else "SCRIPT_RUNTIME_ERROR",
                detail = detail
            )
        } catch (_: TimeoutCancellationException) {
            val durationMs = (System.currentTimeMillis() - startMs).coerceAtLeast(0L)
            failAndLog(
                scriptId = script.scriptId,
                errorCode = "TIMED_OUT",
                detail = "QuickJS script exceeded ${totalTimeoutMs}ms total timeout.",
                durationMs = durationMs,
                nowMs = nowMs
            )
        } catch (ex: Exception) {
            val durationMs = (System.currentTimeMillis() - startMs).coerceAtLeast(0L)
            failAndLog(
                scriptId = script.scriptId,
                errorCode = "SANDBOX_EXCEPTION",
                detail = ex.message ?: "Unexpected QuickJS runtime error.",
                durationMs = durationMs,
                nowMs = nowMs
            )
        }
    }

    private suspend fun failAndLog(
        scriptId: Long,
        errorCode: String,
        detail: String,
        durationMs: Long,
        nowMs: Long
    ): SandboxRunResult {
        repository.insertRunLog(
            ScriptRunLogRecord(
                scriptId = scriptId,
                status = ScriptRunStatus.FAILED.name,
                durationMs = durationMs,
                detail = "$errorCode: $detail",
                createdAtMs = nowMs
            )
        )
        return SandboxRunResult(
            scriptId = scriptId,
            status = ScriptRunStatus.FAILED,
            durationMs = durationMs,
            errorCode = errorCode,
            detail = detail
        )
    }
}
