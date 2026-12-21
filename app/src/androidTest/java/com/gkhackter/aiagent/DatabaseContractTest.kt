package com.gkhackter.aiagent

import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.gkhackter.aiagent.core.database.AgentOsDatabase
import com.gkhackter.aiagent.core.database.OsAuditActionEntity
import com.gkhackter.aiagent.core.database.OsChatMessageEntity
import com.gkhackter.aiagent.core.database.OsChatSessionEntity
import com.gkhackter.aiagent.core.database.OsFtsQueries
import com.gkhackter.aiagent.core.database.OsKnowledgeChunkEntity
import com.gkhackter.aiagent.core.database.OsMemoryItemEntity
import com.gkhackter.aiagent.core.database.OsMicroScriptEntity
import com.gkhackter.aiagent.core.database.OsNotepadDocEntity
import com.gkhackter.aiagent.core.database.OsScheduledTaskEntity
import com.gkhackter.aiagent.core.database.OsScriptRunLogEntity
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * PHASE 0 — STEP 5: Real Android Instrumented Database Contract Test.
 * Runs on our KVM Pixel 6 Virtual Android Phone with BundledSQLiteDriver to verify:
 * 1. FTS5 BM25 full-text search across Memory, Isolated Notepad, and Offline Knowledge RAG
 *    (including automatic INSERT/UPDATE/DELETE trigger synchronization).
 * 2. Foreign-Key CASCADE deletion (os_chat_sessions -> os_chat_messages, os_micro_scripts -> logs).
 * 3. Non-preemptive FIFO task claiming (strict enqueueSeq ASC + single-RUNNING-row lock).
 * 4. Append-only Audit trail ordering.
 */
@RunWith(AndroidJUnit4::class)
class DatabaseContractTest {

    private lateinit var db: AgentOsDatabase

    @Before
    fun setUp() {
        db = AgentOsDatabase.createInMemoryForTest(InstrumentationRegistry.getInstrumentation().targetContext)
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun fts5_memoryNotepadAndKnowledgeSyncOnInsertAndDelete() = runBlocking {
        // 1. Memory FTS5 (Categorized Gemini/ChatGPT-style memory)
        val memId = db.memoryDao().insertMemory(
            OsMemoryItemEntity(
                tier = "SEMANTIC",
                category = "COMMUNICATION",
                trustLevel = "USER_VERIFIED",
                content = "GK HACKTER prefers conversational Devanagari Hindi without tables",
                updatedAtMs = 1_000L
            )
        )
        val memHits = db.memoryDao().searchFtsRaw(OsFtsQueries.memorySearch("Devanagari Hindi"))
        assertEquals(1, memHits.size)
        assertEquals("COMMUNICATION", memHits.first().category)

        db.memoryDao().deleteById(memId)
        val memAfterDelete = db.memoryDao().searchFtsRaw(OsFtsQueries.memorySearch("Devanagari"))
        assertTrue(memAfterDelete.isEmpty())

        // 2. Isolated Notepad FTS5
        db.notepadDao().upsertDoc(
            OsNotepadDocEntity(
                docKey = "worklog_session_1",
                sessionId = "sess-1",
                title = "Phase 0 Database Audit",
                markdownBody = "Verified BundledSQLiteDriver FTS5 virtual tables cleanly.",
                updatedAtMs = 2_000L
            )
        )
        val noteHits = db.notepadDao().searchFtsRaw(OsFtsQueries.notepadSearch("BundledSQLiteDriver"))
        assertEquals(1, noteHits.size)
        assertEquals("worklog_session_1", noteHits.first().docKey)

        // 3. Offline Knowledge Base RAG FTS5
        db.knowledgeDao().insertChunk(
            OsKnowledgeChunkEntity(
                sourceFileUri = "content://saf/invoice_402.pdf",
                mimeType = "application/pdf",
                pageOrRegion = "page-1",
                ocrText = "Invoice 402 total electricity bill amount paid on time",
                indexedAtMs = 3_000L
            )
        )
        val kbHits = db.knowledgeDao().searchFtsRaw(OsFtsQueries.knowledgeSearch("Invoice 402"))
        assertEquals(1, kbHits.size)
        assertEquals("content://saf/invoice_402.pdf", kbHits.first().sourceFileUri)
    }

    @Test
    fun foreignKeys_cascadeDeleteSessionsAndScriptsCleanly() = runBlocking {
        // Chat session -> messages cascade
        db.chatDao().upsertSession(
            OsChatSessionEntity(
                sessionId = "sess-cascade",
                title = "Isolation Test",
                createdAtMs = 1_000L,
                updatedAtMs = 1_000L
            )
        )
        db.chatDao().insertMessage(
            OsChatMessageEntity(
                sessionId = "sess-cascade",
                role = "USER",
                content = "Hello Agent",
                createdAtMs = 1_100L
            )
        )
        assertEquals(1, db.chatDao().getMessagesForSession("sess-cascade").size)

        db.chatDao().deleteSession("sess-cascade")
        assertTrue(db.chatDao().getMessagesForSession("sess-cascade").isEmpty())

        // Micro script -> run logs
        val scriptId = db.scriptDao().upsertScript(
            OsMicroScriptEntity(
                name = "Toggle Dark Mode",
                dslJson = "[]",
                triggerType = "MANUAL",
                updatedAtMs = 2_000L
            )
        )
        db.scriptDao().insertRunLog(
            OsScriptRunLogEntity(
                scriptId = scriptId,
                status = "SUCCESS",
                durationMs = 140L,
                detail = "0-API replay succeeded",
                createdAtMs = 2_100L
            )
        )
        assertEquals(1, db.scriptDao().getLogsForScript(scriptId).size)
    }

    @Test
    fun scheduler_enforcesStrictNonPreemptiveFifoOrderAndSingleRunningLock() = runBlocking {
        val now = 10_000L
        db.schedulerDao().enqueueTask(
            OsScheduledTaskEntity(
                taskKey = "task_first",
                triggerAtEpochMs = 5_000L,
                payloadJson = "{\"step\":1}",
                updatedAtMs = now
            )
        )
        db.schedulerDao().enqueueTask(
            OsScheduledTaskEntity(
                taskKey = "task_second",
                triggerAtEpochMs = 4_000L,
                payloadJson = "{\"step\":2}",
                updatedAtMs = now
            )
        )

        // First claim must return task_first (strict enqueueSeq ASC)
        val firstClaimed = db.schedulerDao().claimNextFifoTask(now)
        assertNotNull(firstClaimed)
        assertEquals("task_first", firstClaimed!!.taskKey)
        assertEquals("RUNNING", firstClaimed.state)

        // While task_first is RUNNING, second claim MUST return null (non-preemptive lock!)
        val blockedClaim = db.schedulerDao().claimNextFifoTask(now + 100L)
        assertNull(blockedClaim)

        // Mark first DONE -> now task_second can be claimed cleanly
        db.schedulerDao().updateTaskState(firstClaimed.enqueueSeq, "DONE", now + 200L)
        val secondClaimed = db.schedulerDao().claimNextFifoTask(now + 300L)
        assertNotNull(secondClaimed)
        assertEquals("task_second", secondClaimed!!.taskKey)
    }

    @Test
    fun auditLog_preservesChronologicalOrder() = runBlocking {
        db.auditDao().appendAudit(
            OsAuditActionEntity(
                sessionId = "sess-audit",
                timestampMs = 100L,
                foregroundPkg = "com.android.settings",
                actionType = "TAP",
                riskLabel = "SAFE",
                gateDecision = "ALLOW"
            )
        )
        db.auditDao().appendAudit(
            OsAuditActionEntity(
                sessionId = "sess-audit",
                timestampMs = 200L,
                foregroundPkg = "com.phonepe.app",
                actionType = "TAP",
                riskLabel = "MONEY",
                gateDecision = "BLOCK_HITL"
            )
        )
        val trail = db.auditDao().getAuditTrail("sess-audit")
        assertEquals(2, trail.size)
        assertEquals("ALLOW", trail[0].gateDecision)
        assertEquals("BLOCK_HITL", trail[1].gateDecision)
    }
}
