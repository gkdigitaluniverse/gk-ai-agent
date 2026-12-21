package com.gkhackter.aiagent.modules.memory

import androidx.room.immediateTransaction
import androidx.room.useWriterConnection
import com.gkhackter.aiagent.core.database.AgentOsDatabase
import com.gkhackter.aiagent.core.database.OsChatSessionEntity

data class SessionResetResult(
    val clearedSessionId: String,
    val newSessionId: String,
    val preservedVerifiedMemories: Int,
    val preservedNotepadDocs: Int
)

/**
 * Pure JVM-testable atomic storage boundary for resetting a chat session while preserving
 * long-term `os_memory_items` and isolated `os_notepad_docs`.
 */
interface SessionResetStore {
    suspend fun atomicReset(
        oldSessionId: String,
        newSession: OsChatSessionEntity
    ): SessionResetResult
}

/**
 * Room 2.7 + `BundledSQLiteDriver` implementation using `useWriterConnection` + `immediateTransaction`.
 */
class RoomSessionResetStore(
    private val database: AgentOsDatabase
) : SessionResetStore {
    override suspend fun atomicReset(
        oldSessionId: String,
        newSession: OsChatSessionEntity
    ): SessionResetResult {
        return database.useWriterConnection { transactor ->
            transactor.immediateTransaction {
                val chatDao = database.chatDao()
                chatDao.deleteSession(oldSessionId)
                chatDao.upsertSession(newSession)
                val verifiedMemories = database.memoryDao().getVerifiedMemories(500).size
                val notepadDocs = database.notepadDao().listAll().size
                SessionResetResult(
                    clearedSessionId = oldSessionId,
                    newSessionId = newSession.sessionId,
                    preservedVerifiedMemories = verifiedMemories,
                    preservedNotepadDocs = notepadDocs
                )
            }
        }
    }
}

/**
 * PHASE 2 — STEP 22: Atomic Chat Reset Transaction.
 *
 * Deletes the old chat session (cascading to `os_chat_messages`) and creates a fresh
 * clean untainted session inside a single atomic transaction while strictly preserving
 * all long-term `os_memory_items` and isolated `os_notepad_docs`.
 */
class SessionResetTransaction(
    private val store: SessionResetStore
) {
    constructor(database: AgentOsDatabase) : this(RoomSessionResetStore(database))

    suspend fun resetChatKeepMemory(
        oldSessionId: String,
        newSessionId: String,
        newTitle: String = "New Chat",
        nowMs: Long = System.currentTimeMillis()
    ): SessionResetResult {
        val freshSession = OsChatSessionEntity(
            sessionId = newSessionId,
            title = newTitle,
            status = "ACTIVE",
            activePlanJson = "[]",
            stepCount = 0,
            untrustedInputTainted = false,
            createdAtMs = nowMs,
            updatedAtMs = nowMs
        )
        return store.atomicReset(oldSessionId, freshSession)
    }
}
