package com.gkhackter.aiagent.service

import com.gkhackter.aiagent.core.database.OsSchedulerDao
import com.gkhackter.aiagent.core.database.OsScheduledTaskEntity
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Valid lifecycle states for tasks managed by [NonPreemptiveFifoQueueEngine].
 */
object QueueTaskState {
    const val QUEUED = "QUEUED"
    const val RUNNING = "RUNNING"
    const val PAUSED_HITL = "PAUSED_HITL"
    const val DONE = "DONE"
    const val FAILED = "FAILED"
}

/**
 * Clock abstraction enabling deterministic 12-hour virtual watchdog tests.
 */
fun interface QueueClock {
    fun nowMs(): Long
}

/**
 * Repository contract decoupled from Android native SQLite so JVM contract tests
 * can verify FIFO ordering, single-RUNNING-row locks, and watchdog recovery cleanly.
 */
interface FifoTaskQueueRepository {
    suspend fun enqueue(task: OsScheduledTaskEntity): Long
    suspend fun countRunning(): Int
    suspend fun getRunningTasks(): List<OsScheduledTaskEntity>
    suspend fun claimNextFifo(nowMs: Long): OsScheduledTaskEntity?
    suspend fun getTaskBySeq(enqueueSeq: Long): OsScheduledTaskEntity?
    suspend fun updateState(enqueueSeq: Long, state: String, nowMs: Long, retryCount: Int? = null)
    suspend fun listByState(state: String): List<OsScheduledTaskEntity>
    suspend fun hasActiveTaskKey(taskKey: String): Boolean
}

/**
 * Production adapter backed directly by Room's @Transaction [OsSchedulerDao.claimNextFifoTask].
 */
class RoomFifoTaskQueueRepository(
    private val dao: OsSchedulerDao
) : FifoTaskQueueRepository {

    private val runningCache = mutableMapOf<Long, OsScheduledTaskEntity>()
    private val stateCache = mutableMapOf<Long, OsScheduledTaskEntity>()

    override suspend fun enqueue(task: OsScheduledTaskEntity): Long {
        val seq = dao.enqueueTask(task)
        val persisted = task.copy(enqueueSeq = seq)
        stateCache[seq] = persisted
        return seq
    }

    override suspend fun countRunning(): Int = dao.countRunningTasks()

    override suspend fun getRunningTasks(): List<OsScheduledTaskEntity> {
        return runningCache.values.filter { it.state == QueueTaskState.RUNNING }
    }

    override suspend fun claimNextFifo(nowMs: Long): OsScheduledTaskEntity? {
        val claimed = dao.claimNextFifoTask(nowMs) ?: return null
        runningCache[claimed.enqueueSeq] = claimed
        stateCache[claimed.enqueueSeq] = claimed
        return claimed
    }

    override suspend fun getTaskBySeq(enqueueSeq: Long): OsScheduledTaskEntity? {
        return stateCache[enqueueSeq]
    }

    override suspend fun updateState(
        enqueueSeq: Long,
        state: String,
        nowMs: Long,
        retryCount: Int?
    ) {
        dao.updateTaskState(enqueueSeq, state, nowMs)
        val existing = stateCache[enqueueSeq]
        if (existing != null) {
            val updated = existing.copy(
                state = state,
                retryCount = retryCount ?: existing.retryCount,
                updatedAtMs = nowMs
            )
            stateCache[enqueueSeq] = updated
            if (state == QueueTaskState.RUNNING) {
                runningCache[enqueueSeq] = updated
            } else {
                runningCache.remove(enqueueSeq)
            }
        }
    }

    override suspend fun listByState(state: String): List<OsScheduledTaskEntity> {
        return stateCache.values
            .filter { it.state == state }
            .sortedBy { it.enqueueSeq }
    }

    override suspend fun hasActiveTaskKey(taskKey: String): Boolean {
        return stateCache.values.any {
            it.taskKey == taskKey &&
                (it.state == QueueTaskState.QUEUED ||
                    it.state == QueueTaskState.RUNNING ||
                    it.state == QueueTaskState.PAUSED_HITL)
        }
    }
}

/**
 * Outcome returned by [NonPreemptiveFifoQueueEngine.enqueue].
 */
data class EnqueueOutcome(
    val accepted: Boolean,
    val enqueueSeq: Long = -1L,
    val reason: String
)

/**
 * Outcome returned by [NonPreemptiveFifoQueueEngine.runWatchdogTick].
 */
data class WatchdogTickResult(
    val checkedAtMs: Long,
    val recoveredSeqs: List<Long>,
    val failedSeqs: List<Long>,
    val claimedTask: OsScheduledTaskEntity?
)

/**
 * Non-Preemptive FIFO Room Queue engine with single-RUNNING-row enforcement,
 * stale-lock watchdog recovery, and HITL pause/resume semantics.
 */
class NonPreemptiveFifoQueueEngine(
    private val repository: FifoTaskQueueRepository,
    private val clock: QueueClock = QueueClock { System.currentTimeMillis() },
    val staleRunningTimeoutMs: Long = DEFAULT_STALE_RUNNING_TIMEOUT_MS,
    val maxRetries: Int = DEFAULT_MAX_RETRIES
) {
    private val mutex = Mutex()

    suspend fun enqueue(
        taskKey: String,
        triggerAtEpochMs: Long,
        payloadJson: String,
        deduplicateActiveKey: Boolean = true
    ): EnqueueOutcome = mutex.withLock {
        if (taskKey.isBlank()) {
            return EnqueueOutcome(accepted = false, reason = "EMPTY_TASK_KEY")
        }
        if (deduplicateActiveKey && repository.hasActiveTaskKey(taskKey)) {
            return EnqueueOutcome(accepted = false, reason = "DUPLICATE_ACTIVE_KEY")
        }
        val now = clock.nowMs()
        val seq = repository.enqueue(
            OsScheduledTaskEntity(
                enqueueSeq = 0L,
                taskKey = taskKey.trim(),
                triggerAtEpochMs = triggerAtEpochMs,
                state = QueueTaskState.QUEUED,
                retryCount = 0,
                payloadJson = payloadJson,
                updatedAtMs = now
            )
        )
        EnqueueOutcome(accepted = true, enqueueSeq = seq, reason = "QUEUED")
    }

    /**
     * Atomically claims the next due QUEUED task ordered by enqueueSeq ASC
     * strictly if zero tasks are currently RUNNING.
     */
    suspend fun tryClaimNext(): OsScheduledTaskEntity? = mutex.withLock {
        if (repository.countRunning() > 0) {
            return null
        }
        return repository.claimNextFifo(clock.nowMs())
    }

    suspend fun markDone(enqueueSeq: Long): Boolean = mutex.withLock {
        val task = repository.getTaskBySeq(enqueueSeq) ?: return false
        if (task.state != QueueTaskState.RUNNING && task.state != QueueTaskState.PAUSED_HITL) {
            return false
        }
        repository.updateState(enqueueSeq, QueueTaskState.DONE, clock.nowMs())
        true
    }

    suspend fun markFailed(enqueueSeq: Long): Boolean = mutex.withLock {
        val task = repository.getTaskBySeq(enqueueSeq) ?: return false
        if (task.state == QueueTaskState.DONE || task.state == QueueTaskState.FAILED) {
            return false
        }
        repository.updateState(enqueueSeq, QueueTaskState.FAILED, clock.nowMs())
        true
    }

    suspend fun pauseForHitl(enqueueSeq: Long): Boolean = mutex.withLock {
        val task = repository.getTaskBySeq(enqueueSeq) ?: return false
        if (task.state != QueueTaskState.RUNNING) return false
        repository.updateState(enqueueSeq, QueueTaskState.PAUSED_HITL, clock.nowMs())
        true
    }

    suspend fun resumeFromHitl(enqueueSeq: Long): Boolean = mutex.withLock {
        val task = repository.getTaskBySeq(enqueueSeq) ?: return false
        if (task.state != QueueTaskState.PAUSED_HITL) return false
        val targetState = if (repository.countRunning() == 0) {
            QueueTaskState.RUNNING
        } else {
            QueueTaskState.QUEUED
        }
        repository.updateState(enqueueSeq, targetState, clock.nowMs())
        true
    }

    /**
     * Runs one deterministic watchdog cycle:
     * 1. Recovers any RUNNING task whose heartbeat exceeded [staleRunningTimeoutMs].
     * 2. Re-queues up to [maxRetries], otherwise marks FAILED.
     * 3. Claims the next due FIFO task if the single-RUNNING slot is now free.
     */
    suspend fun runWatchdogTick(): WatchdogTickResult = mutex.withLock {
        val now = clock.nowMs()
        val recovered = mutableListOf<Long>()
        val failed = mutableListOf<Long>()

        val runningTasks = repository.getRunningTasks()
        for (task in runningTasks) {
            val elapsedMs = now - task.updatedAtMs
            if (elapsedMs >= staleRunningTimeoutMs) {
                val nextRetry = task.retryCount + 1
                if (nextRetry > maxRetries) {
                    repository.updateState(
                        enqueueSeq = task.enqueueSeq,
                        state = QueueTaskState.FAILED,
                        nowMs = now,
                        retryCount = nextRetry
                    )
                    failed.add(task.enqueueSeq)
                } else {
                    repository.updateState(
                        enqueueSeq = task.enqueueSeq,
                        state = QueueTaskState.QUEUED,
                        nowMs = now,
                        retryCount = nextRetry
                    )
                    recovered.add(task.enqueueSeq)
                }
            }
        }

        val claimed = if (repository.countRunning() == 0) {
            repository.claimNextFifo(now)
        } else {
            null
        }

        WatchdogTickResult(
            checkedAtMs = now,
            recoveredSeqs = recovered,
            failedSeqs = failed,
            claimedTask = claimed
        )
    }

    companion object {
        const val DEFAULT_STALE_RUNNING_TIMEOUT_MS: Long = 15L * 60L * 1000L // 15 minutes
        const val DEFAULT_MAX_RETRIES: Int = 3
    }
}
