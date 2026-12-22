package com.gkhackter.aiagent.service

import com.gkhackter.aiagent.core.database.OsScheduledTaskEntity
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicLong

class WatchdogAndQueueContractTest {

    private class InMemoryFifoTaskQueueRepository : FifoTaskQueueRepository {
        private val seqGen = AtomicLong(0L)
        private val tasks = linkedMapOf<Long, OsScheduledTaskEntity>()

        override suspend fun enqueue(task: OsScheduledTaskEntity): Long {
            val seq = seqGen.incrementAndGet()
            tasks[seq] = task.copy(enqueueSeq = seq)
            return seq
        }

        override suspend fun countRunning(): Int {
            return tasks.values.count { it.state == QueueTaskState.RUNNING }
        }

        override suspend fun getRunningTasks(): List<OsScheduledTaskEntity> {
            return tasks.values.filter { it.state == QueueTaskState.RUNNING }
        }

        override suspend fun claimNextFifo(nowMs: Long): OsScheduledTaskEntity? {
            if (countRunning() > 0) return null
            val next = tasks.values
                .filter { it.state == QueueTaskState.QUEUED && it.triggerAtEpochMs <= nowMs }
                .minByOrNull { it.enqueueSeq }
                ?: return null
            val running = next.copy(state = QueueTaskState.RUNNING, updatedAtMs = nowMs)
            tasks[next.enqueueSeq] = running
            return running
        }

        override suspend fun getTaskBySeq(enqueueSeq: Long): OsScheduledTaskEntity? {
            return tasks[enqueueSeq]
        }

        override suspend fun updateState(
            enqueueSeq: Long,
            state: String,
            nowMs: Long,
            retryCount: Int?
        ) {
            val existing = tasks[enqueueSeq] ?: return
            tasks[enqueueSeq] = existing.copy(
                state = state,
                retryCount = retryCount ?: existing.retryCount,
                updatedAtMs = nowMs
            )
        }

        override suspend fun listByState(state: String): List<OsScheduledTaskEntity> {
            return tasks.values
                .filter { it.state == state }
                .sortedBy { it.enqueueSeq }
        }

        override suspend fun hasActiveTaskKey(taskKey: String): Boolean {
            return tasks.values.any {
                it.taskKey == taskKey &&
                    (it.state == QueueTaskState.QUEUED ||
                        it.state == QueueTaskState.RUNNING ||
                        it.state == QueueTaskState.PAUSED_HITL)
            }
        }
    }

    @Test
    fun `strict FIFO orders by enqueueSeq ASC even when later task has earlier triggerAtEpochMs`() = runTest {
        var now = 1_000_000L
        val repo = InMemoryFifoTaskQueueRepository()
        val engine = NonPreemptiveFifoQueueEngine(repo, clock = { now })

        val first = engine.enqueue("task_first", triggerAtEpochMs = now, payloadJson = """{"n":1}""")
        val second = engine.enqueue("task_second", triggerAtEpochMs = now - 500_000L, payloadJson = """{"n":2}""")

        assertTrue(first.accepted)
        assertTrue(second.accepted)
        assertTrue(first.enqueueSeq < second.enqueueSeq)

        val claimed1 = engine.tryClaimNext()
        assertNotNull(claimed1)
        assertEquals("task_first", claimed1!!.taskKey)
        assertEquals(QueueTaskState.RUNNING, claimed1.state)

        // Non-preemptive: second cannot preempt first while RUNNING
        assertNull(engine.tryClaimNext())

        assertTrue(engine.markDone(claimed1.enqueueSeq))
        val claimed2 = engine.tryClaimNext()
        assertNotNull(claimed2)
        assertEquals("task_second", claimed2!!.taskKey)
    }

    @Test
    fun `duplicate active taskKey is rejected until completed`() = runTest {
        val repo = InMemoryFifoTaskQueueRepository()
        val engine = NonPreemptiveFifoQueueEngine(repo, clock = { 5_000L })

        val first = engine.enqueue("daily_sync", triggerAtEpochMs = 5_000L, payloadJson = "{}")
        val duplicate = engine.enqueue("daily_sync", triggerAtEpochMs = 5_000L, payloadJson = "{}")

        assertTrue(first.accepted)
        assertFalse(duplicate.accepted)
        assertEquals("DUPLICATE_ACTIVE_KEY", duplicate.reason)

        val claimed = engine.tryClaimNext()
        assertNotNull(claimed)
        assertTrue(engine.markDone(claimed!!.enqueueSeq))

        val reEnqueued = engine.enqueue("daily_sync", triggerAtEpochMs = 5_000L, payloadJson = "{}")
        assertTrue(reEnqueued.accepted)
    }

    @Test
    fun `concurrent claim attempts allow only a single RUNNING row`() = runTest {
        val repo = InMemoryFifoTaskQueueRepository()
        val engine = NonPreemptiveFifoQueueEngine(repo, clock = { 10_000L })

        repeat(5) { idx ->
            engine.enqueue("job_$idx", triggerAtEpochMs = 10_000L, payloadJson = "{}")
        }

        val results = (1..8).map {
            async { engine.tryClaimNext() }
        }.awaitAll()

        val claimed = results.filterNotNull()
        assertEquals(1, claimed.size)
        assertEquals(1, repo.countRunning())
        assertEquals("job_0", claimed.first().taskKey)
    }

    @Test
    fun `HITL pause and resume transitions preserve queue safety`() = runTest {
        var now = 20_000L
        val repo = InMemoryFifoTaskQueueRepository()
        val engine = NonPreemptiveFifoQueueEngine(repo, clock = { now })

        val t1 = engine.enqueue("hitl_task", triggerAtEpochMs = now, payloadJson = "{}")
        val t2 = engine.enqueue("other_task", triggerAtEpochMs = now, payloadJson = "{}")
        assertTrue(t1.accepted && t2.accepted)

        val claimed1 = engine.tryClaimNext()!!
        assertTrue(engine.pauseForHitl(claimed1.enqueueSeq))
        assertEquals(0, repo.countRunning())
        assertEquals(QueueTaskState.PAUSED_HITL, repo.getTaskBySeq(claimed1.enqueueSeq)!!.state)

        // Resuming when idle restores RUNNING immediately
        assertTrue(engine.resumeFromHitl(claimed1.enqueueSeq))
        assertEquals(QueueTaskState.RUNNING, repo.getTaskBySeq(claimed1.enqueueSeq)!!.state)
        assertTrue(engine.markDone(claimed1.enqueueSeq))

        val claimed2 = engine.tryClaimNext()!!
        assertEquals("other_task", claimed2.taskKey)
    }

    @Test
    fun `stale RUNNING watchdog recovers task up to maxRetries then marks FAILED`() = runTest {
        var now = 0L
        val timeoutMs = 15L * 60L * 1000L
        val repo = InMemoryFifoTaskQueueRepository()
        val engine = NonPreemptiveFifoQueueEngine(
            repository = repo,
            clock = { now },
            staleRunningTimeoutMs = timeoutMs,
            maxRetries = 2
        )

        val outcome = engine.enqueue("flaky_job", triggerAtEpochMs = 0L, payloadJson = "{}")
        val claimed = engine.tryClaimNext()!!
        assertEquals(outcome.enqueueSeq, claimed.enqueueSeq)

        // Advance past timeout -> retry 1 (recovered + re-claimed)
        now += timeoutMs
        val tick1 = engine.runWatchdogTick()
        assertEquals(listOf(outcome.enqueueSeq), tick1.recoveredSeqs)
        assertEquals(outcome.enqueueSeq, tick1.claimedTask?.enqueueSeq)
        assertEquals(1, repo.getTaskBySeq(outcome.enqueueSeq)!!.retryCount)

        // Advance past timeout -> retry 2 (recovered + re-claimed)
        now += timeoutMs
        val tick2 = engine.runWatchdogTick()
        assertEquals(listOf(outcome.enqueueSeq), tick2.recoveredSeqs)
        assertEquals(outcome.enqueueSeq, tick2.claimedTask?.enqueueSeq)
        assertEquals(2, repo.getTaskBySeq(outcome.enqueueSeq)!!.retryCount)

        // Advance past timeout -> exceeds maxRetries=2 -> terminal FAILED
        now += timeoutMs
        val tick3 = engine.runWatchdogTick()
        assertTrue(tick3.recoveredSeqs.isEmpty())
        assertEquals(listOf(outcome.enqueueSeq), tick3.failedSeqs)
        assertNull(tick3.claimedTask)
        assertEquals(QueueTaskState.FAILED, repo.getTaskBySeq(outcome.enqueueSeq)!!.state)
        assertEquals(0, repo.countRunning())
    }

    @Test
    fun `virtual 12-hour clock watchdog simulation processes hourly tasks with zero starvation`() = runTest {
        val startMs = 1_700_000_000_000L
        var now = startMs
        val repo = InMemoryFifoTaskQueueRepository()
        val engine = NonPreemptiveFifoQueueEngine(
            repository = repo,
            clock = { now },
            staleRunningTimeoutMs = 20L * 60L * 1000L,
            maxRetries = 3
        )

        // Schedule 12 hourly tasks across a 12-hour window
        val totalHours = 12
        for (hour in 0 until totalHours) {
            val trigger = startMs + hour * 60L * 60L * 1000L
            val res = engine.enqueue("hourly_$hour", triggerAtEpochMs = trigger, payloadJson = """{"hour":$hour}""")
            assertTrue(res.accepted)
        }

        val completedOrder = mutableListOf<String>()
        val stepMs = 5L * 60L * 1000L // 5-minute watchdog cadence
        val totalTicks = (totalHours * 60) / 5 // 144 ticks over 12 hours

        for (tick in 0 until totalTicks) {
            val result = engine.runWatchdogTick()
            assertTrue("More than one RUNNING task detected at tick $tick", repo.countRunning() <= 1)

            val active = result.claimedTask ?: repo.getRunningTasks().firstOrNull()
            if (active != null) {
                completedOrder.add(active.taskKey)
                assertTrue(engine.markDone(active.enqueueSeq))
            }
            now += stepMs
        }

        assertEquals(totalHours, completedOrder.size)
        assertEquals((0 until totalHours).map { "hourly_$it" }, completedOrder)
        assertEquals(0, repo.countRunning())
        assertEquals(totalHours, repo.listByState(QueueTaskState.DONE).size)
    }
}
