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
        SessionSummaryEntity::class
    ],
    version = 2,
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

        fun getInstance(context: Context): AgentDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    AgentDatabase::class.java,
                    "gk_ai_agent_db"
                ).addMigrations(MIGRATION_1_2)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
