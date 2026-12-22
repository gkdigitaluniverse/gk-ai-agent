package com.gkhackter.aiagent.modules.knowledge

import com.gkhackter.aiagent.core.tools.ToolContext
import com.gkhackter.aiagent.core.tools.ToolModule
import com.gkhackter.aiagent.core.tools.ToolParamSpec
import com.gkhackter.aiagent.core.tools.ToolResult
import com.gkhackter.aiagent.core.tools.ToolRiskLevel
import com.gkhackter.aiagent.core.tools.ToolSpec

/**
 * Module F — `kb_search` & `file_organize_move` ToolModule (Step 43).
 *
 * Exposes offline Hybrid RAG search and SAF-scoped document organization to the
 * orchestrator while enforcing fail-closed SAF scope and taint checks.
 */
interface SafFileOrganizerBridge {
    suspend fun moveDocument(sourceUri: String, targetFolderUri: String): Result<String>
}

class KnowledgeBaseToolModule(
    private val ragEngine: HybridOfflineRagEngine,
    private val scopeGuard: SafFolderScopeGuard,
    private val fileOrganizer: SafFileOrganizerBridge
) : ToolModule {

    override val moduleId: String = MODULE_ID

    override val specs: List<ToolSpec> = listOf(
        ToolSpec(
            name = TOOL_KB_SEARCH,
            moduleId = moduleId,
            description = "Searches the offline hybrid Knowledge Base (FTS5 BM25 + local vector + RRF).",
            params = listOf(
                ToolParamSpec("query", "string", "Search query text."),
                ToolParamSpec("topK", "integer", "Max number of ranked chunks (1–10).", required = false)
            ),
            defaultRisk = ToolRiskLevel.SAFE,
            allowWhenTainted = true
        ),
        ToolSpec(
            name = TOOL_FILE_ORGANIZE_MOVE,
            moduleId = moduleId,
            description = "Moves a document between user-granted SAF folders (ACTION_OPEN_DOCUMENT_TREE).",
            params = listOf(
                ToolParamSpec("sourceUri", "string", "Source document content:// URI inside a granted SAF tree."),
                ToolParamSpec("targetFolderUri", "string", "Target folder content:// URI inside a granted SAF tree.")
            ),
            defaultRisk = ToolRiskLevel.CHANGE,
            allowWhenTainted = false
        )
    )

    override suspend fun run(
        name: String,
        args: Map<String, Any?>,
        context: ToolContext
    ): ToolResult {
        val spec = specs.firstOrNull { it.name == name }
            ?: return ToolResult.error("UNKNOWN_TOOL", "Unknown knowledge tool: $name")

        if (context.untrustedInputTainted && !spec.allowWhenTainted) {
            return ToolResult.error(
                errorCode = "TAINTED_SESSION_BLOCKED",
                message = "Tool $name is blocked while session is tainted by untrusted external data."
            )
        }

        return when (name) {
            TOOL_KB_SEARCH -> handleKbSearch(args)
            TOOL_FILE_ORGANIZE_MOVE -> handleFileMove(args)
            else -> ToolResult.error("UNKNOWN_TOOL", "Unknown knowledge tool: $name")
        }
    }

    private suspend fun handleKbSearch(args: Map<String, Any?>): ToolResult {
        val query = (args["query"] as? String)?.trim().orEmpty()
        if (query.isEmpty()) {
            return ToolResult.error("MISSING_PARAM", "query is required for kb_search.")
        }
        val topK = ((args["topK"] as? Number)?.toInt() ?: 5).coerceIn(1, 10)
        val hits = ragEngine.search(query, topK = topK)
        if (hits.isEmpty()) {
            return ToolResult.ok(
                output = "No offline knowledge matches found for: $query",
                metadata = mapOf("hitCount" to "0", "offline" to "true")
            )
        }

        val summary = hits.mapIndexed { idx, hit ->
            val snippet = hit.chunk.ocrText.take(180).replace("\n", " ")
            "${idx + 1}. [${hit.chunk.pageOrRegion}] score=${"%.4f".format(hit.rrfScore)} src=${hit.chunk.sourceFileUri}\n   $snippet"
        }.joinToString("\n")

        return ToolResult.ok(
            output = summary,
            metadata = mapOf(
                "hitCount" to hits.size.toString(),
                "topSourceUri" to hits.first().chunk.sourceFileUri,
                "topRrfScore" to "%.4f".format(hits.first().rrfScore),
                "offline" to "true"
            )
        )
    }

    private suspend fun handleFileMove(args: Map<String, Any?>): ToolResult {
        val sourceUri = (args["sourceUri"] as? String)?.trim().orEmpty()
        val targetFolderUri = (args["targetFolderUri"] as? String)?.trim().orEmpty()
        if (sourceUri.isEmpty() || targetFolderUri.isEmpty()) {
            return ToolResult.error("MISSING_PARAM", "sourceUri and targetFolderUri are required.")
        }
        if (!scopeGuard.isAllowed(sourceUri) || !scopeGuard.isAllowed(targetFolderUri)) {
            return ToolResult.error(
                errorCode = "SAF_SCOPE_DENIED",
                message = "Both source and destination URIs must stay inside user-granted SAF folders."
            )
        }

        val moveResult = fileOrganizer.moveDocument(sourceUri, targetFolderUri)
        return moveResult.fold(
            onSuccess = { newUri ->
                ToolResult.ok(
                    output = "Moved document to $newUri",
                    metadata = mapOf("newUri" to newUri, "sourceUri" to sourceUri)
                )
            },
            onFailure = { ex ->
                ToolResult.error(
                    errorCode = "MOVE_FAILED",
                    message = ex.message ?: "Failed to move SAF document."
                )
            }
        )
    }

    companion object {
        const val MODULE_ID = "module-f-knowledge"
        const val TOOL_KB_SEARCH = "kb_search"
        const val TOOL_FILE_ORGANIZE_MOVE = "file_organize_move"
    }
}
