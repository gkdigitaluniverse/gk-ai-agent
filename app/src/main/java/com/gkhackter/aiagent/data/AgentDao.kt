package com.gkhackter.aiagent.data

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface AgentDao {

    // Schedules
    @Query("SELECT * FROM schedules ORDER BY nextTriggerEpochMs ASC")
    fun observeSchedules(): Flow<List<ScheduleEntity>>

    @Query("SELECT * FROM schedules WHERE isEnabled = 1 ORDER BY nextTriggerEpochMs ASC")
    suspend fun getEnabledSchedules(): List<ScheduleEntity>

    @Query("SELECT * FROM schedules WHERE scheduleId = :id LIMIT 1")
    suspend fun getScheduleById(id: Long): ScheduleEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSchedule(schedule: ScheduleEntity): Long

    @Update
    suspend fun updateSchedule(schedule: ScheduleEntity)

    @Delete
    suspend fun deleteSchedule(schedule: ScheduleEntity)

    // Non-Preemptive FIFO Task Queue
    @Query("SELECT * FROM task_queue ORDER BY enqueuedAtMs ASC")
    fun observeTaskQueue(): Flow<List<TaskQueueEntity>>

    @Query("SELECT * FROM task_queue WHERE status = 'QUEUED' ORDER BY enqueuedAtMs ASC LIMIT 1")
    suspend fun getNextQueuedTask(): TaskQueueEntity?

    @Query("SELECT COUNT(*) FROM task_queue WHERE status = 'QUEUED'")
    suspend fun countQueuedTasks(): Int

    @Query("SELECT * FROM task_queue WHERE status = 'RUNNING' LIMIT 1")
    suspend fun getRunningTask(): TaskQueueEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun enqueueTask(task: TaskQueueEntity): Long

    @Update
    suspend fun updateTask(task: TaskQueueEntity)

    @Query("DELETE FROM task_queue WHERE status IN ('COMPLETED', 'FAILED', 'NEEDS_HUMAN_REVIEW')")
    suspend fun clearFinishedTasks()

    // Agent Memory
    @Query("SELECT * FROM agent_memory WHERE queueId = :queueId ORDER BY updatedAtMs DESC LIMIT 1")
    suspend fun getMemoryForTask(queueId: Long): AgentMemoryEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMemory(memory: AgentMemoryEntity): Long

    @Query("DELETE FROM agent_memory")
    suspend fun clearAllMemory()
}
