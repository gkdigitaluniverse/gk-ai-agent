package com.gkhackter.aiagent.core.database

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.RawQuery
import androidx.room.RoomRawQuery
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
interface OsChatDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSession(session: OsChatSessionEntity)

    @Query("SELECT * FROM os_chat_sessions WHERE sessionId = :sessionId LIMIT 1")
    suspend fun getSession(sessionId: String): OsChatSessionEntity?

    @Query("SELECT * FROM os_chat_sessions ORDER BY updatedAtMs DESC")
    fun observeSessions(): Flow<List<OsChatSessionEntity>>

    @Query("UPDATE os_chat_sessions SET untrustedInputTainted = :tainted, updatedAtMs = :nowMs WHERE sessionId = :sessionId")
    suspend fun setSessionTainted(sessionId: String, tainted: Boolean, nowMs: Long)

    @Query("DELETE FROM os_chat_sessions WHERE sessionId = :sessionId")
    suspend fun deleteSession(sessionId: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertMessage(message: OsChatMessageEntity): Long

    @Query("SELECT * FROM os_chat_messages WHERE sessionId = :sessionId ORDER BY createdAtMs ASC, messageId ASC")
    suspend fun getMessagesForSession(sessionId: String): List<OsChatMessageEntity>
}

@Dao
interface OsMemoryDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertMemory(item: OsMemoryItemEntity): Long

    @Query("SELECT * FROM os_memory_items WHERE category = :category ORDER BY updatedAtMs DESC LIMIT :limit")
    suspend fun getByCategory(category: String, limit: Int = 20): List<OsMemoryItemEntity>

    @Query("SELECT * FROM os_memory_items WHERE trustLevel = 'USER_VERIFIED' ORDER BY updatedAtMs DESC LIMIT :limit")
    suspend fun getVerifiedMemories(limit: Int = 50): List<OsMemoryItemEntity>

    @Query("DELETE FROM os_memory_items WHERE id = :id")
    suspend fun deleteById(id: Long)

    @RawQuery(observedEntities = [OsMemoryItemEntity::class])
    suspend fun searchFtsRaw(query: RoomRawQuery): List<OsMemoryItemEntity>
}

@Dao
interface OsNotepadDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertDoc(doc: OsNotepadDocEntity): Long

    @Query("SELECT * FROM os_notepad_docs WHERE docKey = :docKey LIMIT 1")
    suspend fun getByKey(docKey: String): OsNotepadDocEntity?

    @Query("SELECT * FROM os_notepad_docs ORDER BY updatedAtMs DESC")
    suspend fun listAll(): List<OsNotepadDocEntity>

    @Query("DELETE FROM os_notepad_docs WHERE docKey = :docKey")
    suspend fun deleteByKey(docKey: String)

    @RawQuery(observedEntities = [OsNotepadDocEntity::class])
    suspend fun searchFtsRaw(query: RoomRawQuery): List<OsNotepadDocEntity>
}

@Dao
interface OsKnowledgeDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertChunk(chunk: OsKnowledgeChunkEntity): Long

    @Query("DELETE FROM os_knowledge_chunks WHERE sourceFileUri = :sourceFileUri")
    suspend fun deleteBySource(sourceFileUri: String)

    @RawQuery(observedEntities = [OsKnowledgeChunkEntity::class])
    suspend fun searchFtsRaw(query: RoomRawQuery): List<OsKnowledgeChunkEntity>
}

@Dao
interface OsScriptDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertScript(script: OsMicroScriptEntity): Long

    @Query("SELECT * FROM os_micro_scripts WHERE isEnabled = 1 ORDER BY scriptId ASC")
    suspend fun getEnabledScripts(): List<OsMicroScriptEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertRunLog(log: OsScriptRunLogEntity): Long

    @Query("SELECT * FROM os_script_run_logs WHERE scriptId = :scriptId ORDER BY createdAtMs DESC LIMIT :limit")
    suspend fun getLogsForScript(scriptId: Long, limit: Int = 20): List<OsScriptRunLogEntity>
}

@Dao
interface OsVaultDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertMedia(media: OsVaultMediaEntity): Long

    @Query("SELECT * FROM os_vault_media WHERE expiresAtMs > 0 AND expiresAtMs <= :nowMs")
    suspend fun getExpiredMedia(nowMs: Long): List<OsVaultMediaEntity>

    @Query("DELETE FROM os_vault_media WHERE mediaId = :mediaId")
    suspend fun deleteById(mediaId: Long)
}

@Dao
interface OsSchedulerDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun enqueueTask(task: OsScheduledTaskEntity): Long

    @Query("SELECT COUNT(*) FROM os_scheduled_tasks WHERE state = 'RUNNING'")
    suspend fun countRunningTasks(): Int

    @Query("SELECT * FROM os_scheduled_tasks WHERE state = 'QUEUED' AND triggerAtEpochMs <= :nowMs ORDER BY enqueueSeq ASC LIMIT 1")
    suspend fun peekNextDueTask(nowMs: Long): OsScheduledTaskEntity?

    @Query("UPDATE os_scheduled_tasks SET state = :state, updatedAtMs = :nowMs WHERE enqueueSeq = :enqueueSeq")
    suspend fun updateTaskState(enqueueSeq: Long, state: String, nowMs: Long)

    @Transaction
    suspend fun claimNextFifoTask(nowMs: Long): OsScheduledTaskEntity? {
        if (countRunningTasks() > 0) return null
        val next = peekNextDueTask(nowMs) ?: return null
        updateTaskState(next.enqueueSeq, "RUNNING", nowMs)
        return next.copy(state = "RUNNING", updatedAtMs = nowMs)
    }
}

@Dao
interface OsAuditDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun appendAudit(entry: OsAuditActionEntity): Long

    @Query("SELECT * FROM os_audit_actions WHERE sessionId = :sessionId ORDER BY timestampMs ASC, auditId ASC")
    suspend fun getAuditTrail(sessionId: String): List<OsAuditActionEntity>
}

/**
 * Helper builders for safe FTS5 BM25 queries over BundledSQLiteDriver.
 */
object OsFtsQueries {
    fun sanitizeMatchToken(raw: String): String {
        val tokens = raw.trim()
            .replace(Regex("[^\\p{L}\\p{M}\\p{N}_\\s]+"), " ")
            .split(Regex("\\s+"))
            .filter { it.isNotBlank() }
        return tokens.joinToString(" ") { "\"$it\"*" }
    }

    fun memorySearch(rawQuery: String, limit: Int = 10): RoomRawQuery {
        val matchExpr = sanitizeMatchToken(rawQuery)
        return RoomRawQuery(
            sql = """
                SELECT m.* FROM os_memory_items m
                JOIN os_memory_fts f ON m.id = f.rowid
                WHERE os_memory_fts MATCH ?
                ORDER BY bm25(os_memory_fts), m.updatedAtMs DESC
                LIMIT ?
            """.trimIndent(),
            onBindStatement = { stmt ->
                stmt.bindText(1, matchExpr)
                stmt.bindLong(2, limit.toLong())
            }
        )
    }

    fun notepadSearch(rawQuery: String, limit: Int = 10): RoomRawQuery {
        val matchExpr = sanitizeMatchToken(rawQuery)
        return RoomRawQuery(
            sql = """
                SELECT d.* FROM os_notepad_docs d
                JOIN os_notepad_fts f ON d.id = f.rowid
                WHERE os_notepad_fts MATCH ?
                ORDER BY bm25(os_notepad_fts), d.updatedAtMs DESC
                LIMIT ?
            """.trimIndent(),
            onBindStatement = { stmt ->
                stmt.bindText(1, matchExpr)
                stmt.bindLong(2, limit.toLong())
            }
        )
    }

    fun knowledgeSearch(rawQuery: String, limit: Int = 10): RoomRawQuery {
        val matchExpr = sanitizeMatchToken(rawQuery)
        return RoomRawQuery(
            sql = """
                SELECT k.* FROM os_knowledge_chunks k
                JOIN os_knowledge_fts f ON k.id = f.rowid
                WHERE os_knowledge_fts MATCH ?
                ORDER BY bm25(os_knowledge_fts), k.indexedAtMs DESC
                LIMIT ?
            """.trimIndent(),
            onBindStatement = { stmt ->
                stmt.bindText(1, matchExpr)
                stmt.bindLong(2, limit.toLong())
            }
        )
    }
}
