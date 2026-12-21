package com.gkhackter.aiagent.core.database

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.execSQL

/**
 * PHASE 0 — STEP 4: Unified Room + BundledSQLiteDriver Database Spine.
 *
 * Uses `BundledSQLiteDriver` (androidx.sqlite:sqlite-bundled) so FTS5 virtual tables
 * work identically across every Android 14–17 OEM build without `no such module: FTS5` crashes.
 */
@Database(
    entities = [
        OsChatSessionEntity::class,
        OsChatMessageEntity::class,
        OsMemoryItemEntity::class,
        OsMicroScriptEntity::class,
        OsScriptRunLogEntity::class,
        OsVaultMediaEntity::class,
        OsNotepadDocEntity::class,
        OsKnowledgeChunkEntity::class,
        OsScheduledTaskEntity::class,
        OsRelayRuleEntity::class,
        OsAuditActionEntity::class
    ],
    version = 1,
    exportSchema = true
)
abstract class AgentOsDatabase : RoomDatabase() {
    abstract fun chatDao(): OsChatDao
    abstract fun memoryDao(): OsMemoryDao
    abstract fun notepadDao(): OsNotepadDao
    abstract fun knowledgeDao(): OsKnowledgeDao
    abstract fun scriptDao(): OsScriptDao
    abstract fun vaultDao(): OsVaultDao
    abstract fun schedulerDao(): OsSchedulerDao
    abstract fun auditDao(): OsAuditDao

    companion object {
        private const val DB_NAME = "gk_agent_os_v2.db"

        @Volatile
        private var INSTANCE: AgentOsDatabase? = null

        private val fts5BootstrapCallback = object : Callback() {
            override fun onCreate(connection: SQLiteConnection) {
                super.onCreate(connection)
                ensureFts5TablesAndTriggers(connection)
            }

            override fun onOpen(connection: SQLiteConnection) {
                super.onOpen(connection)
                connection.execSQL("PRAGMA foreign_keys = ON;")
                ensureFts5TablesAndTriggers(connection)
            }
        }

        private fun ensureFts5TablesAndTriggers(connection: SQLiteConnection) {
            // 1. Memory FTS5 + sync triggers
            connection.execSQL(
                """
                CREATE VIRTUAL TABLE IF NOT EXISTS os_memory_fts USING fts5(
                    category,
                    content,
                    appPackage,
                    content='os_memory_items',
                    content_rowid='id',
                    tokenize='unicode61'
                );
                """.trimIndent()
            )
            connection.execSQL(
                """
                CREATE TRIGGER IF NOT EXISTS os_memory_ai AFTER INSERT ON os_memory_items BEGIN
                    INSERT INTO os_memory_fts(rowid, category, content, appPackage)
                    VALUES (new.id, new.category, new.content, new.appPackage);
                END;
                """.trimIndent()
            )
            connection.execSQL(
                """
                CREATE TRIGGER IF NOT EXISTS os_memory_ad AFTER DELETE ON os_memory_items BEGIN
                    INSERT INTO os_memory_fts(os_memory_fts, rowid, category, content, appPackage)
                    VALUES ('delete', old.id, old.category, old.content, old.appPackage);
                END;
                """.trimIndent()
            )
            connection.execSQL(
                """
                CREATE TRIGGER IF NOT EXISTS os_memory_au AFTER UPDATE ON os_memory_items BEGIN
                    INSERT INTO os_memory_fts(os_memory_fts, rowid, category, content, appPackage)
                    VALUES ('delete', old.id, old.category, old.content, old.appPackage);
                    INSERT INTO os_memory_fts(rowid, category, content, appPackage)
                    VALUES (new.id, new.category, new.content, new.appPackage);
                END;
                """.trimIndent()
            )

            // 2. Isolated Notepad FTS5 + sync triggers
            connection.execSQL(
                """
                CREATE VIRTUAL TABLE IF NOT EXISTS os_notepad_fts USING fts5(
                    title,
                    markdownBody,
                    content='os_notepad_docs',
                    content_rowid='id',
                    tokenize='unicode61'
                );
                """.trimIndent()
            )
            connection.execSQL(
                """
                CREATE TRIGGER IF NOT EXISTS os_notepad_ai AFTER INSERT ON os_notepad_docs BEGIN
                    INSERT INTO os_notepad_fts(rowid, title, markdownBody)
                    VALUES (new.id, new.title, new.markdownBody);
                END;
                """.trimIndent()
            )
            connection.execSQL(
                """
                CREATE TRIGGER IF NOT EXISTS os_notepad_ad AFTER DELETE ON os_notepad_docs BEGIN
                    INSERT INTO os_notepad_fts(os_notepad_fts, rowid, title, markdownBody)
                    VALUES ('delete', old.id, old.title, old.markdownBody);
                END;
                """.trimIndent()
            )
            connection.execSQL(
                """
                CREATE TRIGGER IF NOT EXISTS os_notepad_au AFTER UPDATE ON os_notepad_docs BEGIN
                    INSERT INTO os_notepad_fts(os_notepad_fts, rowid, title, markdownBody)
                    VALUES ('delete', old.id, old.title, old.markdownBody);
                    INSERT INTO os_notepad_fts(rowid, title, markdownBody)
                    VALUES (new.id, new.title, new.markdownBody);
                END;
                """.trimIndent()
            )

            // 3. Offline Knowledge Base RAG FTS5 + sync triggers
            connection.execSQL(
                """
                CREATE VIRTUAL TABLE IF NOT EXISTS os_knowledge_fts USING fts5(
                    sourceFileUri,
                    ocrText,
                    content='os_knowledge_chunks',
                    content_rowid='id',
                    tokenize='unicode61'
                );
                """.trimIndent()
            )
            connection.execSQL(
                """
                CREATE TRIGGER IF NOT EXISTS os_knowledge_ai AFTER INSERT ON os_knowledge_chunks BEGIN
                    INSERT INTO os_knowledge_fts(rowid, sourceFileUri, ocrText)
                    VALUES (new.id, new.sourceFileUri, new.ocrText);
                END;
                """.trimIndent()
            )
            connection.execSQL(
                """
                CREATE TRIGGER IF NOT EXISTS os_knowledge_ad AFTER DELETE ON os_knowledge_chunks BEGIN
                    INSERT INTO os_knowledge_fts(os_knowledge_fts, rowid, sourceFileUri, ocrText)
                    VALUES ('delete', old.id, old.sourceFileUri, old.ocrText);
                END;
                """.trimIndent()
            )
            connection.execSQL(
                """
                CREATE TRIGGER IF NOT EXISTS os_knowledge_au AFTER UPDATE ON os_knowledge_chunks BEGIN
                    INSERT INTO os_knowledge_fts(os_knowledge_fts, rowid, sourceFileUri, ocrText)
                    VALUES ('delete', old.id, old.sourceFileUri, old.ocrText);
                    INSERT INTO os_knowledge_fts(rowid, sourceFileUri, ocrText)
                    VALUES (new.id, new.sourceFileUri, new.ocrText);
                END;
                """.trimIndent()
            )
        }

        fun getInstance(context: Context): AgentOsDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    AgentOsDatabase::class.java,
                    DB_NAME
                )
                    .setDriver(BundledSQLiteDriver())
                    .addCallback(fts5BootstrapCallback)
                    .build()
                    .also { INSTANCE = it }
            }
        }

        fun createInMemoryForTest(context: Context): AgentOsDatabase {
            return Room.inMemoryDatabaseBuilder(
                context.applicationContext,
                AgentOsDatabase::class.java
            )
                .setDriver(BundledSQLiteDriver())
                .addCallback(fts5BootstrapCallback)
                .allowMainThreadQueries()
                .build()
        }
    }
}
