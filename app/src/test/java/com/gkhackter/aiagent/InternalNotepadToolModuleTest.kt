package com.gkhackter.aiagent

import com.gkhackter.aiagent.core.database.OsNotepadDocEntity
import com.gkhackter.aiagent.core.tools.ToolContext
import com.gkhackter.aiagent.modules.notepad.InternalNotepadToolModule
import com.gkhackter.aiagent.modules.notepad.NotepadRepository
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * PHASE 2 — STEP 18: Unit contract test verifying Module D isolated Internal Notepad
 * create/append/read/search_fts/list tools and input validation.
 */
class InternalNotepadToolModuleTest {

    private class FakeNotepadRepository : NotepadRepository {
        private val store = linkedMapOf<String, OsNotepadDocEntity>()
        private var nextId = 1L

        override suspend fun upsert(doc: OsNotepadDocEntity): Long {
            val id = if (doc.id > 0L) doc.id else nextId++
            store[doc.docKey] = doc.copy(id = id)
            return id
        }

        override suspend fun getByKey(docKey: String): OsNotepadDocEntity? = store[docKey]

        override suspend fun listAll(): List<OsNotepadDocEntity> =
            store.values.sortedByDescending { it.updatedAtMs }

        override suspend fun deleteByKey(docKey: String) {
            store.remove(docKey)
        }

        override suspend fun searchFts(query: String, limit: Int): List<OsNotepadDocEntity> =
            store.values.filter {
                it.title.contains(query, ignoreCase = true) ||
                    it.markdownBody.contains(query, ignoreCase = true)
            }.take(limit)
    }

    @Test
    fun notepadModule_supportsFullCrudAndFtsSearch_isolated() = runBlocking {
        val module = InternalNotepadToolModule(FakeNotepadRepository())
        val ctx = ToolContext(sessionId = "s1", timestampMs = 1_000L)

        assertEquals(5, module.specs.size)

        val created = module.run(
            InternalNotepadToolModule.TOOL_CREATE,
            mapOf("docKey" to "Work Log", "title" to "Night Run", "markdownBody" to "- Step 18 started"),
            ctx
        )
        assertTrue(created.success)
        assertEquals("true", created.metadata["isolated"])
        assertEquals("work-log", created.metadata["docKey"])

        val appended = module.run(
            InternalNotepadToolModule.TOOL_APPEND,
            mapOf("docKey" to "work-log", "entry" to "- Verified FTS5"),
            ctx.copy(timestampMs = 2_000L)
        )
        assertTrue(appended.success)

        val read = module.run(InternalNotepadToolModule.TOOL_READ, mapOf("docKey" to "work-log"), ctx)
        assertTrue(read.success)
        assertTrue(read.output.contains("Night Run"))
        assertTrue(read.output.contains("Verified FTS5"))

        val search = module.run(
            InternalNotepadToolModule.TOOL_SEARCH_FTS,
            mapOf("query" to "FTS5"),
            ctx
        )
        assertTrue(search.success)
        assertEquals("1", search.metadata["count"])

        val list = module.run(InternalNotepadToolModule.TOOL_LIST, emptyMap(), ctx)
        assertTrue(list.success)
        assertEquals("1", list.metadata["count"])

        val badKey = module.run(InternalNotepadToolModule.TOOL_READ, mapOf("docKey" to "   "), ctx)
        assertFalse(badKey.success)
        assertEquals("INVALID_DOC_KEY", badKey.errorCode)
    }
}
