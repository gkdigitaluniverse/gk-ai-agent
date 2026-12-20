package com.gkhackter.aiagent.data

import androidx.room.Entity
import androidx.room.PrimaryKey

enum class RecurrenceType {
    ONCE, DAILY, WEEKLY, MONTHLY
}

enum class AgentModeType {
    MODE_1_AI_CONTROL,
    MODE_2_OFFLINE_AUTO_PERMISSION,
    HYBRID_SANDBOX_TO_BROWSER
}

enum class TaskQueueStatus {
    QUEUED,
    RUNNING,
    PAUSED_NEEDS_HUMAN,
    NEEDS_HUMAN_REVIEW,
    COMPLETED,
    FAILED
}

@Entity(tableName = "schedules")
data class ScheduleEntity(
    @PrimaryKey(autoGenerate = true)
    val scheduleId: Long = 0,
    val title: String,
    val promptText: String,
    val modeType: String = AgentModeType.MODE_1_AI_CONTROL.name,
    val recurrenceType: String = RecurrenceType.DAILY.name,
    /** Bitmask: Sun=1, Mon=2, Tue=4, Wed=8, Thu=16, Fri=32, Sat=64 */
    val daysOfWeekMask: Int = 0b1111111,
    /** 1..31, automatically clamped to last day of shorter months */
    val dayOfMonth: Int = 1,
    val triggerHour: Int,
    val triggerMinute: Int,
    val maxDurationMinutes: Int = 60,
    val isEnabled: Boolean = true,
    val nextTriggerEpochMs: Long
)

@Entity(tableName = "task_queue")
data class TaskQueueEntity(
    @PrimaryKey(autoGenerate = true)
    val queueId: Long = 0,
    val scheduleId: Long? = null,
    val title: String,
    val promptText: String,
    val modeType: String = AgentModeType.MODE_1_AI_CONTROL.name,
    val enqueuedAtMs: Long = System.currentTimeMillis(),
    val status: String = TaskQueueStatus.QUEUED.name,
    val maxDurationMinutes: Int = 60,
    val startedAtMs: Long? = null,
    val finishedAtMs: Long? = null,
    val resultSummary: String = ""
)

@Entity(tableName = "agent_memory")
data class AgentMemoryEntity(
    @PrimaryKey(autoGenerate = true)
    val memoryId: Long = 0,
    val queueId: Long,
    val mainGoal: String,
    val progressLog: String,
    val lastAction: String,
    val resetCount: Int = 0,
    val updatedAtMs: Long = System.currentTimeMillis()
)
