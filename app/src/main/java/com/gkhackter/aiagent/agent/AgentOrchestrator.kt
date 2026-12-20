package com.gkhackter.aiagent.agent

import com.gkhackter.aiagent.data.AgentDao
import com.gkhackter.aiagent.data.TaskQueueEntity
import com.gkhackter.aiagent.data.TaskQueueStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

interface OrchestratorHardwareBridge {
    fun wakeDeviceAndActivateOverlay(taskTitle: String, queuedCount: Int)
    fun updateNotificationStatus(runningTitle: String, queuedCount: Int)
    suspend fun executeTask(task: TaskQueueEntity): Pair<TaskQueueStatus, String>
    fun deactivateOverlayAndSleepDevice()
}

/**
 * Non-Preemptive FIFO Task Queue Orchestrator with Single-Worker Mutex:
 * - Never interrupts a RUNNING task when a new scheduled alarm arrives.
 * - Enqueues new triggers in Room task_queue (ORDER BY enqueuedAtMs ASC).
 * - Immediately starts the next QUEUED task on completion without sleeping in between.
 * - Triggers Auto-Sleep (remove overlay + release WakeLock + GLOBAL_ACTION_LOCK_SCREEN) only when queue is empty.
 */
class AgentOrchestrator(
    private val dao: AgentDao,
    private val scope: CoroutineScope,
    private val hardwareBridge: OrchestratorHardwareBridge
) {
    private val mutex = Mutex()
    private var activeWorkerJob: Job? = null

    private val _isBusy = MutableStateFlow(false)
    val isBusy: StateFlow<Boolean> = _isBusy.asStateFlow()

    private val _activeTaskTitle = MutableStateFlow<String?>(null)
    val activeTaskTitle: StateFlow<String?> = _activeTaskTitle.asStateFlow()

    private val _queuedCount = MutableStateFlow(0)
    val queuedCount: StateFlow<Int> = _queuedCount.asStateFlow()

    suspend fun enqueueAndProcess(task: TaskQueueEntity): Long {
        val insertedId = dao.enqueueTask(task.copy(status = TaskQueueStatus.QUEUED.name))
        val pendingCount = dao.countQueuedTasks()
        _queuedCount.value = pendingCount

        mutex.withLock {
            if (_isBusy.value) {
                // Non-preemptive rule: NEVER interrupt active task; just update queued count
                hardwareBridge.updateNotificationStatus(
                    _activeTaskTitle.value ?: "कार्य चल रहा है",
                    pendingCount
                )
                return insertedId
            }
            _isBusy.value = true
        }

        startQueueDrainLoop()
        return insertedId
    }

    fun emergencyStopAll() {
        activeWorkerJob?.cancel()
        activeWorkerJob = null
        _isBusy.value = false
        _activeTaskTitle.value = null
        hardwareBridge.deactivateOverlayAndSleepDevice()
    }

    private fun startQueueDrainLoop() {
        activeWorkerJob = scope.launch {
            var wokeDevice = false
            try {
                while (true) {
                    val nextTask = dao.getNextQueuedTask() ?: break
                    val remainingAfterThis = (dao.countQueuedTasks() - 1).coerceAtLeast(0)
                    _queuedCount.value = remainingAfterThis
                    _activeTaskTitle.value = nextTask.title

                    val running = nextTask.copy(
                        status = TaskQueueStatus.RUNNING.name,
                        startedAtMs = System.currentTimeMillis()
                    )
                    dao.updateTask(running)

                    if (!wokeDevice) {
                        hardwareBridge.wakeDeviceAndActivateOverlay(running.title, remainingAfterThis)
                        wokeDevice = true
                    } else {
                        hardwareBridge.updateNotificationStatus(running.title, remainingAfterThis)
                    }

                    // Watchdog enforces maxDurationMinutes so one stuck task never blocks 12h queue
                    val watchdogMs = running.maxDurationMinutes.coerceAtLeast(1) * 60_000L
                    var finalStatus = TaskQueueStatus.COMPLETED
                    var summary = "कार्य सफलतापूर्वक पूर्ण हुआ।"

                    val execJob = launch {
                        val (st, msg) = hardwareBridge.executeTask(running)
                        finalStatus = st
                        summary = msg
                    }
                    val watchdogJob = launch {
                        delay(watchdogMs)
                        if (execJob.isActive) {
                            execJob.cancel()
                            finalStatus = TaskQueueStatus.FAILED
                            summary = "अधिकतम समय-सीमा (${running.maxDurationMinutes} मिनट) पूर्ण होने पर सुरक्षित समाप्ति।"
                        }
                    }
                    execJob.join()
                    watchdogJob.cancel()

                    dao.updateTask(
                        running.copy(
                            status = finalStatus.name,
                            finishedAtMs = System.currentTimeMillis(),
                            resultSummary = summary
                        )
                    )
                }
            } finally {
                mutex.withLock {
                    _isBusy.value = false
                    _activeTaskTitle.value = null
                    _queuedCount.value = 0
                }
                if (wokeDevice) {
                    // Step 5: Empty queue -> Auto-Sleep
                    hardwareBridge.deactivateOverlayAndSleepDevice()
                }
            }
        }
    }
}
