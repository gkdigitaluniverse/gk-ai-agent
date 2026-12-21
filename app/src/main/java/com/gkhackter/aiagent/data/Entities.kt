package com.gkhackter.aiagent.data

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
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
    PAUSED_TAMPER_LOCK,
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

/**
 * Layer 1 Persistent Memory: Durable cross-session user profile, preferences, and project facts.
 * Sent on BOTH New Chat and Old Chat resume.
 */
@Entity(
    tableName = "user_memory_facts",
    indices = [Index(value = ["factKey"], unique = true)]
)
data class UserMemoryFactEntity(
    @PrimaryKey(autoGenerate = true)
    val factId: Long = 0,
    val factKey: String,
    val category: String = "PREFERENCE", // PROFILE, PREFERENCE, PROJECT, WORKFLOW
    val factValue: String,
    val confidence: Float = 1.0f,
    val source: String = "agent",
    val isPinned: Boolean = false,
    val updatedAtMs: Long = System.currentTimeMillis()
)

/**
 * Layer 2 Persistent Memory: Active multi-step mission state surviving resets and restarts.
 */
@Entity(tableName = "mission_missions")
data class MissionChecklistEntity(
    @PrimaryKey(autoGenerate = true)
    val missionId: Long = 0,
    val queueId: Long = 0L,
    val title: String,
    val mainGoal: String,
    val status: String = "ACTIVE", // ACTIVE, PAUSED_HUMAN, PAUSED_TAMPER, COMPLETED, FAILED
    val currentStepIndex: Int = 0,
    val resetCount: Int = 0,
    val lastAction: String = "",
    val createdAtMs: Long = System.currentTimeMillis(),
    val updatedAtMs: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "mission_steps",
    foreignKeys = [
        ForeignKey(
            entity = MissionChecklistEntity::class,
            parentColumns = ["missionId"],
            childColumns = ["missionId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("missionId")]
)
data class MissionStepEntity(
    @PrimaryKey(autoGenerate = true)
    val stepId: Long = 0,
    val missionId: Long,
    val stepOrder: Int,
    val instruction: String,
    val status: String = "PENDING", // PENDING, IN_PROGRESS, DONE, SKIPPED, BLOCKED
    val resultNote: String = "",
    val updatedAtMs: Long = System.currentTimeMillis()
)

/**
 * Layer 3 Persistent Memory: Rolling conversation summary + last 6 verbatim turns persisted across restarts.
 */
@Entity(
    tableName = "session_summaries",
    indices = [Index(value = ["sessionKey"], unique = true)]
)
data class SessionSummaryEntity(
    @PrimaryKey(autoGenerate = true)
    val summaryId: Long = 0,
    val sessionKey: String, // "chat_<chatId>" or "queue_<id>"
    val rollingSummary: String,
    val recentTurnsJson: String,
    val lastResetReason: String = "",
    val turnCount: Int = 0,
    val updatedAtMs: Long = System.currentTimeMillis()
)

/**
 * Phase 2 (GK v4.1): Gemini-style independent Chat Session with its own isolated compressed memory.
 */
@Entity(tableName = "chat_sessions")
data class ChatSessionEntity(
    @PrimaryKey(autoGenerate = true)
    val chatId: Long = 0,
    val title: String = "नई चैट",
    val compressedMemory: String = "",
    val createdAtMs: Long = System.currentTimeMillis(),
    val updatedAtMs: Long = System.currentTimeMillis()
)

/**
 * Phase 2 (GK v4.1): User-visible message transcript belonging to a specific ChatSessionEntity.
 */
@Entity(
    tableName = "chat_messages",
    foreignKeys = [
        ForeignKey(
            entity = ChatSessionEntity::class,
            parentColumns = ["chatId"],
            childColumns = ["chatId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("chatId")]
)
data class ChatMessageEntity(
    @PrimaryKey(autoGenerate = true)
    val messageId: Long = 0,
    val chatId: Long,
    val role: String, // USER_VOICE, USER_TEXT, AI_REPLY, ACTION_MILESTONE, SYSTEM_ALERT
    val text: String,
    val timestampLabel: String,
    val createdAtMs: Long = System.currentTimeMillis()
)


/**
 * GK v5.0 Step 2: 0-API Local Micro-Agent Automation Script with Auto Self-Healing.
 */
enum class ScriptTriggerType {
    ON_TEXT_APPEARS,
    SCHEDULE_DAILY,
    MANUAL_RUN
}

@Entity(tableName = "automation_scripts")
data class AutomationScriptEntity(
    @PrimaryKey(autoGenerate = true)
    val scriptId: Long = 0,
    val name: String,
    val description: String = "",
    val triggerType: String = ScriptTriggerType.MANUAL_RUN.name,
    val triggerValue: String = "",
    val targetPackage: String = "",
    val stepsJson: String = "[]",
    val isEnabled: Boolean = true,
    val runCount: Int = 0,
    val selfHealCount: Int = 0,
    val lastRunEpochMs: Long = 0L,
    val lastResult: String = "",
    val createdAtMs: Long = System.currentTimeMillis()
)

/**
 * GK v5.0 Step 4: 10-Hour Long-Horizon Task State Machine Checkpoint.
 */
enum class CheckpointStatus {
    ACTIVE,
    PAUSED_LOADING,
    VERIFYING,
    COMPLETED,
    FAILED
}

@Entity(tableName = "task_checkpoints")
data class TaskCheckpointEntity(
    @PrimaryKey(autoGenerate = true)
    val checkpointId: Long = 0,
    val taskId: Long = 0,
    val goal: String,
    val completedStepsJson: String = "[]",
    val collectedDataJson: String = "{}",
    val nextStep: String = "",
    val status: String = CheckpointStatus.ACTIVE.name,
    val iterationCount: Int = 0,
    val verifyAttempts: Int = 0,
    val lastVerifyReason: String = "",
    val updatedAtEpochMs: Long = System.currentTimeMillis()
)
