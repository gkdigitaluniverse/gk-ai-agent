package com.gkhackter.aiagent

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.gkhackter.aiagent.agent.AgentOrchestrator
import com.gkhackter.aiagent.agent.OrchestratorHardwareBridge
import com.gkhackter.aiagent.data.AgentDatabase
import com.gkhackter.aiagent.data.TaskQueueEntity
import com.gkhackter.aiagent.data.TaskQueueStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class FifoQueueOrchestratorTest {

    private lateinit var db: AgentDatabase

    @Before
    fun setup() {
        db = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(),
            AgentDatabase::class.java
        ).allowMainThreadQueries().build()
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun nonPreemptiveFifoCompletesTask1BeforeTask2ThenSleepsOnce() = runBlocking {
        val events = mutableListOf<String>()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        val orchestrator = AgentOrchestrator(
            dao = db.agentDao(),
            scope = scope,
            hardwareBridge = object : OrchestratorHardwareBridge {
                override fun wakeDeviceAndActivateOverlay(taskTitle: String, queuedCount: Int) {
                    events.add("WAKE:$taskTitle")
                }

                override fun updateNotificationStatus(runningTitle: String, queuedCount: Int) {
                    events.add("NOTIFY:$runningTitle:q=$queuedCount")
                }

                override suspend fun executeTask(task: TaskQueueEntity): Pair<TaskQueueStatus, String> {
                    events.add("START:${task.title}")
                    delay(120)
                    events.add("END:${task.title}")
                    return TaskQueueStatus.COMPLETED to "OK"
                }

                override fun deactivateOverlayAndSleepDevice() {
                    events.add("AUTO_SLEEP")
                }
            }
        )

        orchestrator.enqueueAndProcess(
            TaskQueueEntity(title = "Task1", promptText = "Long job", enqueuedAtMs = 1000L)
        )
        delay(30) // Task 1 is now RUNNING
        orchestrator.enqueueAndProcess(
            TaskQueueEntity(title = "Task2", promptText = "Queued job", enqueuedAtMs = 2000L)
        )

        // Wait for both tasks + Auto-Sleep
        var waited = 0
        while (events.none { it == "AUTO_SLEEP" } && waited < 3000) {
            delay(50)
            waited += 50
        }

        val start1 = events.indexOf("START:Task1")
        val end1 = events.indexOf("END:Task1")
        val start2 = events.indexOf("START:Task2")
        val end2 = events.indexOf("END:Task2")
        val sleepIdx = events.indexOf("AUTO_SLEEP")

        assertEquals(1, events.count { it.startsWith("WAKE:") })
        assertEquals(1, events.count { it == "AUTO_SLEEP" })
        assert(start1 in 0 until end1)
        assert(end1 < start2)
        assert(start2 < end2)
        assert(end2 < sleepIdx)
    }
}
