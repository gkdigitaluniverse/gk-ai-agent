package com.gkhackter.aiagent.modules.notepad

import com.gkhackter.aiagent.core.database.OsFtsQueries
import com.gkhackter.aiagent.core.database.OsNotepadDao
import com.gkhackter.aiagent.core.database.OsNotepadDocEntity
import com.gkhackter.aiagent.core.tools.ToolContext
import com.gkhackter.aiagent.core.tools.ToolModule
import com.gkhackter.aiagent.core.tools.ToolParamSpec
import com.gkhackter.aiagent.core.tools.ToolResult
import com.gkhackter.aiagent.core.tools.ToolRiskLevel
import com.gkhackter.aiagent.core.tools.ToolSpec

/**
 * Pure JVM-testable repository abstraction for Module D's 100% isolated internal notepad.
 * Never connects to Google Keep, Notion, Obsidian, or any third-party notes app.
 */
interface NotepadRepository {
    suspend fun upsert(doc: OsNotepadDocEntity): Long
    suspend fun getByKey(docKey: String): OsNotepadDocEntity?
    suspend fun listAll(): List<OsNotepadDocEntity>
    suspend fun deleteByKey(docKey: String)
    suspend fun searchFts(query: String, limit: Int): List<OsNotepadDocEntity>
}

/**
 * Room + BundledSQLiteDriver FTS5-backed implementation of [NotepadRepository].
 */
class RoomNotepadRepository(
    private val dao: OsNotepadDao
) : NotepadRepository {
    override suspend fun upsert(doc: OsNotepadDocEntity): Long = dao.upsertDoc(doc)
    override suspend fun getByKey(docKey: String): OsNotepadDocEntity? = dao.getByKey(docKey)
    override suspend fun listAll(): List<OsNotepadDocEntity> = dao.listAll()
    override suspend fun deleteByKey(docKey: String) = dao.deleteByKey(docKey)
    override suspend fun searchFts(query: String, limit: Int): List<OsNotepadDocEntity> =
        dao.searchFtsRaw(OsFtsQueries.notepadSearch(query, limit))
}

/**
 * PHASE 2 — STEP 18: Module D — Isolated Internal Notepad & Work-Log Tool.
 *
 * Exposes `notepad_create`, `notepad_append`, `notepad_read`, `notepad_search_fts`,
 * and `notepad_list` inside the unified [ToolModule] architecture.
 * Strictly isolated from external note apps (Google Keep, Notion, Obsidian).
 */
class InternalNotepadToolModule(
    private val repository: NotepadRepository
) : ToolModule {

    override val moduleId: String = MODULE_ID

    override val specs: List<ToolSpec> = listOf(
        ToolSpec(
            name = TOOL_CREATE,
            moduleId = MODULE_ID,
            description = "Create or replace an internal isolated markdown note or work-log.",
            params = listOf(
                ToolParamSpec("docKey", "string", "Unique key for the note (slug)"),
                ToolParamSpec("title", "string", "Note title"),
                ToolParamSpec("markdownBody", "string", "Markdown content", required = false)
            ),
            defaultRisk = ToolRiskLevel.SAFE,
            allowWhenTainted = true
        ),
        ToolSpec(
            name = TOOL_APPEND,
            moduleId = MODULE_ID,
            description = "Append markdown text to an existing internal note (creates it if absent).",
            params = listOf(
                ToolParamSpec("docKey", "string", "Unique key for the note"),
                ToolParamSpec("entry", "string", "Markdown line or block to append")
            ),
            defaultRisk = ToolRiskLevel.SAFE,
            allowWhenTainted = true
        ),
        ToolSpec(
            name = TOOL_READ,
            moduleId = MODULE_ID,
            description = "Read the full markdown content of an internal note by docKey.",
            params = listOf(ToolParamSpec("docKey", "string", "Unique key for the note")),
            defaultRisk = ToolRiskLevel.SAFE,
            allowWhenTainted = true
        ),
        ToolSpec(
            name = TOOL_SEARCH_FTS,
            moduleId = MODULE_ID,
            description = "Search internal notes using offline FTS5 full-text search.",
            params = listOf(
                ToolParamSpec("query", "string", "Search query"),
                ToolParamSpec("limit", "int", "Max results (default 10)", required = false)
            ),
            defaultRisk = ToolRiskLevel.SAFE,
            allowWhenTainted = true
        ),
        ToolSpec(
            name = TOOL_LIST,
            moduleId = MODULE_ID,
            description = "List all internal isolated notes sorted by most recent update.",
            params = emptyList(),
            defaultRisk = ToolRiskLevel.SAFE,
            allowWhenTainted = true
        )
    )

    override suspend fun run(
        name: String,
        args: Map<String, Any?>,
        context: ToolContext
    ): ToolResult {
        return when (name) {
            TOOL_CREATE -> handleCreate(args, context)
            TOOL_APPEND -> handleAppend(args, context)
            TOOL_READ -> handleRead(args)
            TOOL_SEARCH_FTS -> handleSearch(args)
            TOOL_LIST -> handleList()
            else -> ToolResult.error("UNKNOWN_TOOL", "Module D does not expose tool '$name'.")
        }
    }

    private suspend fun handleCreate(args: Map<String, Any?>, context: ToolContext): ToolResult {
        val docKey = normalizeKey(args["docKey"]?.toString().orEmpty())
            ?: return ToolResult.error("INVALID_DOC_KEY", "docKey must not be blank.")
        val title = args["title"]?.toString()?.trim().orEmpty().ifBlank { docKey }
        val body = args["markdownBody"]?.toString().orEmpty()
        val existing = repository.getByKey(docKey)
        val doc = OsNotepadDocEntity(
            id = existing?.id ?: 0L,
            docKey = docKey,
            sessionId = context.sessionId,
            title = title,
            markdownBody = body,
            sourceModule = MODULE_ID,
            updatedAtMs = context.timestampMs
        )
        repository.upsert(doc)
        return ToolResult.ok(
            output = "Saved internal note '$title' ($docKey).",
            metadata = mapOf("docKey" to docKey, "isolated" to "true")
        )
    }

    private suspend fun handleAppend(args: Map<String, Any?>, context: ToolContext): ToolResult {
        val docKey = normalizeKey(args["docKey"]?.toString().orEmpty())
            ?: return ToolResult.error("INVALID_DOC_KEY", "docKey must not be blank.")
        val entry = args["entry"]?.toString()?.trim().orEmpty()
        if (entry.isEmpty()) {
            return ToolResult.error("EMPTY_ENTRY", "entry must not be blank.")
        }
        val existing = repository.getByKey(docKey)
        val mergedBody = if (existing == null || existing.markdownBody.isBlank()) {
            entry
        } else {
            "${existing.markdownBody.trimEnd()}\n$entry"
        }
        val doc = OsNotepadDocEntity(
            id = existing?.id ?: 0L,
            docKey = docKey,
            sessionId = context.sessionId,
            title = existing?.title?.ifBlank { docKey } ?: docKey,
            markdownBody = mergedBody,
            sourceModule = MODULE_ID,
            updatedAtMs = context.timestampMs
        )
        repository.upsert(doc)
        return ToolResult.ok(
            output = "Appended entry to internal note '$docKey'.",
            metadata = mapOf("docKey" to docKey, "isolated" to "true", "length" to mergedBody.length.toString())
        )
    }

    private suspend fun handleRead(args: Map<String, Any?>): ToolResult {
        val docKey = normalizeKey(args["docKey"]?.toString().orEmpty())
            ?: return ToolResult.error("INVALID_DOC_KEY", "docKey must not be blank.")
        val doc = repository.getByKey(docKey)
            ?: return ToolResult.error("NOT_FOUND", "Internal note '$docKey' not found.")
        return ToolResult.ok(
            output = "# ${doc.title}\n\n${doc.markdownBody}",
            metadata = mapOf("docKey" to doc.docKey, "title" to doc.title, "isolated" to "true")
        )
    }

    private suspend fun handleSearch(args: Map<String, Any?>): ToolResult {
        val query = args["query"]?.toString()?.trim().orEmpty()
        if (query.isEmpty()) {
            return ToolResult.error("EMPTY_QUERY", "query must not be blank.")
        }
        val limit = (args["limit"] as? Number)?.toInt()?.coerceIn(1, 50) ?: 10
        val matches = repository.searchFts(query, limit)
        val summary = if (matches.isEmpty()) {
            "No internal notes matched '$query'."
        } else {
            matches.joinToString("\n") { "- [${it.docKey}] ${it.title}" }
        }
        return ToolResult.ok(
            output = summary,
            metadata = mapOf("count" to matches.size.toString(), "isolated" to "true")
        )
    }

    private suspend fun handleList(): ToolResult {
        val docs = repository.listAll()
        val summary = if (docs.isEmpty()) {
            "Internal notepad is empty."
        } else {
            docs.joinToString("\n") { "- [${it.docKey}] ${it.title}" }
        }
        return ToolResult.ok(
            output = summary,
            metadata = mapOf("count" to docs.size.toString(), "isolated" to "true")
        )
    }

    companion object {
        const val MODULE_ID = "module-d-notepad"
        const val TOOL_CREATE = "notepad_create"
        const val TOOL_APPEND = "notepad_append"
        const val TOOL_READ = "notepad_read"
        const val TOOL_SEARCH_FTS = "notepad_search_fts"
        const val TOOL_LIST = "notepad_list"

        fun normalizeKey(raw: String): String? {
            val cleaned = raw.trim().lowercase().replace(Regex("[^a-z0-9._-]+"), "-").trim('-')
            return cleaned.ifBlank { null }
        }
    }
}
