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

    @Query("UPDATE task_queue SET status = 'QUEUED' WHERE status = 'RUNNING'")
    suspend fun resetOrphanedRunningTasks()

    @Query("UPDATE task_queue SET status = :status, resultSummary = :summary, finishedAtMs = :finishedAt WHERE status = 'RUNNING'")
    suspend fun markRunningTasksStatus(status: String, summary: String, finishedAt: Long)

    @Query("DELETE FROM task_queue WHERE status IN ('COMPLETED', 'FAILED', 'NEEDS_HUMAN_REVIEW')")
    suspend fun clearFinishedTasks()

    // Legacy Agent Memory
    @Query("SELECT * FROM agent_memory WHERE queueId = :queueId ORDER BY updatedAtMs DESC LIMIT 1")
    suspend fun getMemoryForTask(queueId: Long): AgentMemoryEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMemory(memory: AgentMemoryEntity): Long

    @Query("DELETE FROM agent_memory")
    suspend fun clearAllMemory()

    // Layer 1: Persistent User Facts
    @Query("SELECT * FROM user_memory_facts ORDER BY isPinned DESC, updatedAtMs DESC")
    fun observeAllFacts(): Flow<List<UserMemoryFactEntity>>

    @Query("SELECT * FROM user_memory_facts ORDER BY isPinned DESC, updatedAtMs DESC LIMIT :limit")
    suspend fun getTopFacts(limit: Int = 20): List<UserMemoryFactEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertFact(fact: UserMemoryFactEntity): Long

    @Query("DELETE FROM user_memory_facts WHERE factKey = :key")
    suspend fun deleteFactByKey(key: String)

    @Query("DELETE FROM user_memory_facts")
    suspend fun clearAllFacts()

    // Layer 2: Multi-Step Mission Checklists
    @Query("SELECT * FROM mission_missions WHERE queueId = :queueId AND status IN ('ACTIVE', 'PAUSED_HUMAN', 'PAUSED_TAMPER') ORDER BY updatedAtMs DESC LIMIT 1")
    suspend fun getActiveMission(queueId: Long): MissionChecklistEntity?

    @Query("SELECT * FROM mission_missions WHERE queueId = 0 AND status IN ('ACTIVE', 'PAUSED_HUMAN', 'PAUSED_TAMPER') ORDER BY updatedAtMs DESC LIMIT 1")
    suspend fun getLatestActiveManualMission(): MissionChecklistEntity?

    @Query("SELECT * FROM mission_steps WHERE missionId = :missionId ORDER BY stepOrder ASC")
    suspend fun getStepsForMission(missionId: Long): List<MissionStepEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMission(mission: MissionChecklistEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSteps(steps: List<MissionStepEntity>)

    @Query("DELETE FROM mission_steps WHERE missionId = :missionId")
    suspend fun deleteStepsForMission(missionId: Long)

    @Query("UPDATE mission_steps SET status = :status, resultNote = :note, updatedAtMs = :updatedAtMs WHERE missionId = :missionId AND stepOrder = :stepOrder")
    suspend fun updateStepByOrder(missionId: Long, stepOrder: Int, status: String, note: String, updatedAtMs: Long)

    @Query("UPDATE mission_missions SET status = :status, updatedAtMs = :updatedAtMs WHERE missionId = :missionId")
    suspend fun updateMissionStatus(missionId: Long, status: String, updatedAtMs: Long)

    @Query("DELETE FROM mission_missions")
    suspend fun clearAllMissions()

    // Layer 3: Rolling Session Summaries
    @Query("SELECT * FROM session_summaries WHERE sessionKey = :sessionKey LIMIT 1")
    suspend fun getSessionSummary(sessionKey: String): SessionSummaryEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSessionSummary(summary: SessionSummaryEntity): Long

    @Query("DELETE FROM session_summaries")
    suspend fun clearAllSessionSummaries()
}
