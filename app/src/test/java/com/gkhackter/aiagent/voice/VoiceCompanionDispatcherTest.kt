package com.gkhackter.aiagent.voice

import com.gkhackter.aiagent.core.database.OsScheduledTaskEntity
import com.gkhackter.aiagent.service.FifoTaskQueueRepository
import com.gkhackter.aiagent.service.NonPreemptiveFifoQueueEngine
import com.gkhackter.aiagent.service.QueueTaskState
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicLong

class VoiceCompanionDispatcherTest {

    private class InMemoryQueueRepo : FifoTaskQueueRepository {
        private val seqGen = AtomicLong(0L)
        private val tasks = linkedMapOf<Long, OsScheduledTaskEntity>()

        override suspend fun enqueue(task: OsScheduledTaskEntity): Long {
            val seq = seqGen.incrementAndGet()
            tasks[seq] = task.copy(enqueueSeq = seq)
            return seq
        }

        override suspend fun countRunning(): Int = tasks.values.count { it.state == QueueTaskState.RUNNING }
        override suspend fun getRunningTasks(): List<OsScheduledTaskEntity> =
            tasks.values.filter { it.state == QueueTaskState.RUNNING }

        override suspend fun claimNextFifo(nowMs: Long): OsScheduledTaskEntity? {
            if (countRunning() > 0) return null
            val next = tasks.values
                .filter { it.state == QueueTaskState.QUEUED && it.triggerAtEpochMs <= nowMs }
                .minByOrNull { it.enqueueSeq } ?: return null
            return next.copy(state = QueueTaskState.RUNNING, updatedAtMs = nowMs).also { tasks[next.enqueueSeq] = it }
        }

        override suspend fun getTaskBySeq(enqueueSeq: Long): OsScheduledTaskEntity? = tasks[enqueueSeq]
        override suspend fun updateState(enqueueSeq: Long, state: String, nowMs: Long, retryCount: Int?) {
            val cur = tasks[enqueueSeq] ?: return
            tasks[enqueueSeq] = cur.copy(state = state, retryCount = retryCount ?: cur.retryCount, updatedAtMs = nowMs)
        }

        override suspend fun listByState(state: String): List<OsScheduledTaskEntity> =
            tasks.values.filter { it.state == state }.sortedBy { it.enqueueSeq }

        override suspend fun hasActiveTaskKey(taskKey: String): Boolean =
            tasks.values.any {
                it.taskKey == taskKey &&
                    (it.state == QueueTaskState.QUEUED || it.state == QueueTaskState.RUNNING || it.state == QueueTaskState.PAUSED_HITL)
            }
    }

    @Test
    fun `conversational query stays on low-latency voice thread without entering FIFO queue`() = runTest {
        val repo = InMemoryQueueRepo()
        val dispatcher = VoiceCompanionDispatcher(NonPreemptiveFifoQueueEngine(repo, clock = { 1_000L }))

        val outcome = dispatcher.handleUtterance("What time is it right now?")
        assertEquals(VoiceDispatchTier.INSTANT_VOICE_ONLY, outcome.tier)
        assertTrue(outcome.handledOnVoiceThread)
        assertNotNull(outcome.instantReplyText)
        assertTrue(repo.listByState(QueueTaskState.QUEUED).isEmpty())
        assertEquals(VoiceCompanionMode.SPEAKING, dispatcher.mode)
    }

    @Test
    fun `Tier 0, Tier 1, and Tier 2 commands dispatch asynchronously into FIFO queue`() = runTest {
        val repo = InMemoryQueueRepo()
        val dispatcher = VoiceCompanionDispatcher(NonPreemptiveFifoQueueEngine(repo, clock = { 2_000L }))

        val t0 = dispatcher.handleUtterance("run script daily backup")
        val t1 = dispatcher.handleUtterance("open settings and search battery")
        val t2 = dispatcher.handleUtterance("compare prices across apps and export report")

        assertEquals(VoiceDispatchTier.TIER_0_FAST_SCRIPT, t0.tier)
        assertEquals(VoiceDispatchTier.TIER_1_ACCESSIBILITY, t1.tier)
        assertEquals(VoiceDispatchTier.TIER_2_HEAVY_MULTI_APP, t2.tier)

        assertFalse(t0.handledOnVoiceThread)
        assertFalse(t1.handledOnVoiceThread)
        assertFalse(t2.handledOnVoiceThread)

        assertTrue(t0.enqueueOutcome!!.accepted)
        assertTrue(t1.enqueueOutcome!!.accepted)
        assertTrue(t2.enqueueOutcome!!.accepted)

        val snapshot = dispatcher.snapshot(activeProviderLabel = "QNN_NPU")
        assertEquals(3, snapshot.dispatchedTasks.size)
        assertEquals("QNN_NPU", snapshot.activeProviderLabel)
        assertEquals(VoiceCompanionMode.LISTENING, snapshot.mode)
    }

    @Test
    fun `barge-in transitions Voice Companion state immediately to BARGED_IN`() = runTest {
        val dispatcher = VoiceCompanionDispatcher(NonPreemptiveFifoQueueEngine(InMemoryQueueRepo(), clock = { 3_000L }))
        dispatcher.handleUtterance("Tell me a short fact")
        assertEquals(VoiceCompanionMode.SPEAKING, dispatcher.mode)

        dispatcher.onBargeIn()
        assertEquals(VoiceCompanionMode.BARGED_IN, dispatcher.mode)
    }
}
