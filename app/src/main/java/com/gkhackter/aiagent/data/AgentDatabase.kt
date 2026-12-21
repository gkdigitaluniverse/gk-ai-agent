package com.gkhackter.aiagent.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        ScheduleEntity::class,
        TaskQueueEntity::class,
        AgentMemoryEntity::class,
        UserMemoryFactEntity::class,
        MissionChecklistEntity::class,
        MissionStepEntity::class,
        SessionSummaryEntity::class,
        ChatSessionEntity::class,
        ChatMessageEntity::class,
        AutomationScriptEntity::class,
        TaskCheckpointEntity::class
    ],
    version = 4,
    exportSchema = false
)
abstract class AgentDatabase : RoomDatabase() {
    abstract fun agentDao(): AgentDao

    companion object {
        @Volatile
        private var INSTANCE: AgentDatabase? = null

        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `user_memory_facts` (
                        `factId` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `factKey` TEXT NOT NULL,
                        `category` TEXT NOT NULL,
                        `factValue` TEXT NOT NULL,
                        `confidence` REAL NOT NULL,
                        `source` TEXT NOT NULL,
                        `isPinned` INTEGER NOT NULL,
                        `updatedAtMs` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_user_memory_facts_factKey` ON `user_memory_facts` (`factKey`)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `mission_missions` (
                        `missionId` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `queueId` INTEGER NOT NULL,
                        `title` TEXT NOT NULL,
                        `mainGoal` TEXT NOT NULL,
                        `status` TEXT NOT NULL,
                        `currentStepIndex` INTEGER NOT NULL,
                        `resetCount` INTEGER NOT NULL,
                        `lastAction` TEXT NOT NULL,
                        `createdAtMs` INTEGER NOT NULL,
                        `updatedAtMs` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `mission_steps` (
                        `stepId` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `missionId` INTEGER NOT NULL,
                        `stepOrder` INTEGER NOT NULL,
                        `instruction` TEXT NOT NULL,
                        `status` TEXT NOT NULL,
                        `resultNote` TEXT NOT NULL,
                        `updatedAtMs` INTEGER NOT NULL,
                        FOREIGN KEY(`missionId`) REFERENCES `mission_missions`(`missionId`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_mission_steps_missionId` ON `mission_steps` (`missionId`)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `session_summaries` (
                        `summaryId` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `sessionKey` TEXT NOT NULL,
                        `rollingSummary` TEXT NOT NULL,
                        `recentTurnsJson` TEXT NOT NULL,
                        `lastResetReason` TEXT NOT NULL,
                        `turnCount` INTEGER NOT NULL,
                        `updatedAtMs` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_session_summaries_sessionKey` ON `session_summaries` (`sessionKey`)")
            }
        }

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `chat_sessions` (
                        `chatId` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `title` TEXT NOT NULL,
                        `compressedMemory` TEXT NOT NULL,
                        `createdAtMs` INTEGER NOT NULL,
                        `updatedAtMs` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `chat_messages` (
                        `messageId` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `chatId` INTEGER NOT NULL,
                        `role` TEXT NOT NULL,
                        `text` TEXT NOT NULL,
                        `timestampLabel` TEXT NOT NULL,
                        `createdAtMs` INTEGER NOT NULL,
                        FOREIGN KEY(`chatId`) REFERENCES `chat_sessions`(`chatId`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_chat_messages_chatId` ON `chat_messages` (`chatId`)")
            }
        }

        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `automation_scripts` (
                        `scriptId` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `name` TEXT NOT NULL,
                        `description` TEXT NOT NULL,
                        `triggerType` TEXT NOT NULL,
                        `triggerValue` TEXT NOT NULL,
                        `targetPackage` TEXT NOT NULL,
                        `stepsJson` TEXT NOT NULL,
                        `isEnabled` INTEGER NOT NULL,
                        `runCount` INTEGER NOT NULL,
                        `selfHealCount` INTEGER NOT NULL,
                        `lastRunEpochMs` INTEGER NOT NULL,
                        `lastResult` TEXT NOT NULL,
                        `createdAtMs` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `task_checkpoints` (
                        `checkpointId` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `taskId` INTEGER NOT NULL,
                        `goal` TEXT NOT NULL,
                        `completedStepsJson` TEXT NOT NULL,
                        `collectedDataJson` TEXT NOT NULL,
                        `nextStep` TEXT NOT NULL,
                        `status` TEXT NOT NULL,
                        `iterationCount` INTEGER NOT NULL,
                        `verifyAttempts` INTEGER NOT NULL,
                        `lastVerifyReason` TEXT NOT NULL,
                        `updatedAtEpochMs` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
            }
        }

        fun getInstance(context: Context): AgentDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    AgentDatabase::class.java,
                    "gk_ai_agent_db"
                ).addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
