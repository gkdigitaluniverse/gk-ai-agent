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
 * PHASE 2 — STEP 22: Atomic Chat Reset Transaction.
 *
 * Deletes the old chat session (cascading to `os_chat_messages`) and creates a fresh
 * clean untainted session inside a single Room SQLite transaction (using Room 2.7
 * `useWriterConnection` + `immediateTransaction` for full `BundledSQLiteDriver` support),
 * while strictly preserving all long-term `os_memory_items` and isolated `os_notepad_docs`.
 */
class SessionResetTransaction(
    private val database: AgentOsDatabase
) {

    suspend fun resetChatKeepMemory(
        oldSessionId: String,
        newSessionId: String,
        newTitle: String = "New Chat",
        nowMs: Long = System.currentTimeMillis()
    ): SessionResetResult {
        return database.useWriterConnection { transactor ->
            transactor.immediateTransaction {
                val chatDao = database.chatDao()
                chatDao.deleteSession(oldSessionId)
                chatDao.upsertSession(
                    OsChatSessionEntity(
                        sessionId = newSessionId,
                        title = newTitle,
                        status = "ACTIVE",
                        activePlanJson = "[]",
                        stepCount = 0,
                        untrustedInputTainted = false,
                        createdAtMs = nowMs,
                        updatedAtMs = nowMs
                    )
                )
                val verifiedMemories = database.memoryDao().getVerifiedMemories(500).size
                val notepadDocs = database.notepadDao().listAll().size
                SessionResetResult(
                    clearedSessionId = oldSessionId,
                    newSessionId = newSessionId,
                    preservedVerifiedMemories = verifiedMemories,
                    preservedNotepadDocs = notepadDocs
                )
            }
        }
    }
}
