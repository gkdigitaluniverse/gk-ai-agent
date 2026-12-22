package com.gkhackter.aiagent.modules.knowledge

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextReplacement
import com.gkhackter.aiagent.core.tools.ToolContext
import com.gkhackter.aiagent.ui.screens.KnowledgeBaseScreen
import com.gkhackter.aiagent.ui.theme.GkAiAgentTheme
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class KnowledgeBaseAndRagUiTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val grantedRoot = "content://com.android.externalstorage.documents/tree/primary%3AGKDocs"

    @Test
    fun airplaneModeRag_kbSearchWorksOfflineAndFindsBestRankedChunk() = runBlocking {
        val repo = FakeKnowledgeRepo()
        val rag = HybridOfflineRagEngine(repo)
        val guard = SafFolderScopeGuard(setOf(grantedRoot))
        val module = KnowledgeBaseToolModule(rag, guard, FakeOrganizer())

        rag.indexDocument(
            "$grantedRoot/notes_ai.pdf",
            "application/pdf",
            "Offline Room FTS5 BM25 search with Reciprocal Rank Fusion जय श्री राम"
        )
        rag.indexDocument(
            "$grantedRoot/recipe.txt",
            "text/plain",
            "Cloud kitchen menu planning and spicy vada pav prep schedule"
        )

        val res = module.run(
            KnowledgeBaseToolModule.TOOL_KB_SEARCH,
            mapOf("query" to "Reciprocal Rank Fusion BM25", "topK" to 2),
            ToolContext(sessionId = "airplane_mode_test")
        )
        assertTrue(res.success)
        assertEquals("true", res.metadata["offline"])
        assertEquals("$grantedRoot/notes_ai.pdf", res.metadata["topSourceUri"])
        assertTrue(res.output.contains("जय श्री राम"))
    }

    @Test
    fun fileOrganizeMove_enforcesSafScopeAndTaintGuard() = runBlocking {
        val repo = FakeKnowledgeRepo()
        val rag = HybridOfflineRagEngine(repo)
        val guard = SafFolderScopeGuard(setOf(grantedRoot))
        val organizer = FakeOrganizer()
        val module = KnowledgeBaseToolModule(rag, guard, organizer)

        val okMove = module.run(
            KnowledgeBaseToolModule.TOOL_FILE_ORGANIZE_MOVE,
            mapOf(
                "sourceUri" to "$grantedRoot/inbox/a.pdf",
                "targetFolderUri" to "$grantedRoot/archive"
            ),
            ToolContext(sessionId = "s1", untrustedInputTainted = false)
        )
        assertTrue(okMove.success)
        assertEquals(1, organizer.moves)

        val outsideBlocked = module.run(
            KnowledgeBaseToolModule.TOOL_FILE_ORGANIZE_MOVE,
            mapOf(
                "sourceUri" to "$grantedRoot/inbox/a.pdf",
                "targetFolderUri" to "file:///sdcard/Download"
            ),
            ToolContext(sessionId = "s1", untrustedInputTainted = false)
        )
        assertFalse(outsideBlocked.success)
        assertEquals("SAF_SCOPE_DENIED", outsideBlocked.errorCode)

        val taintedBlocked = module.run(
            KnowledgeBaseToolModule.TOOL_FILE_ORGANIZE_MOVE,
            mapOf(
                "sourceUri" to "$grantedRoot/inbox/a.pdf",
                "targetFolderUri" to "$grantedRoot/archive"
            ),
            ToolContext(sessionId = "s1", untrustedInputTainted = true)
        )
        assertFalse(taintedBlocked.success)
        assertEquals("TAINTED_SESSION_BLOCKED", taintedBlocked.errorCode)
    }

    @Test
    fun knowledgeBaseScreen_searchesAndDisplaysRrfCards() {
        var grantedClicked = false
        var lastQuery = ""

        val sampleHits = listOf(
            RagChunkHit(
                chunk = KnowledgeChunkRecord(
                    id = 1L,
                    sourceFileUri = "$grantedRoot/guide.pdf",
                    mimeType = "application/pdf",
                    pageOrRegion = "chunk_0",
                    ocrText = "Android offline hybrid RAG guide",
                    indexedAtMs = 1_000L
                ),
                rrfScore = 0.0328,
                bm25Rank = 1,
                vectorRank = 1
            )
        )

        composeTestRule.setContent {
            GkAiAgentTheme {
                KnowledgeBaseScreen(
                    grantedFolderCount = 1,
                    results = sampleHits,
                    onGrantFolder = { grantedClicked = true },
                    onSearch = { lastQuery = it }
                )
            }
        }

        composeTestRule.onNodeWithTag("kb_grant_folder_btn").performClick()
        assertTrue(grantedClicked)

        composeTestRule.onNodeWithTag("kb_search_input").performTextReplacement("offline RAG")
        composeTestRule.onNodeWithTag("kb_search_btn").performClick()
        assertEquals("offline RAG", lastQuery)

        composeTestRule.onNodeWithTag("kb_results_list")
            .performScrollToNode(hasTestTag("kb_hit_0"))
        composeTestRule.onNodeWithTag("kb_hit_0").assertIsDisplayed()
    }

    private class FakeOrganizer : SafFileOrganizerBridge {
        var moves = 0
        override suspend fun moveDocument(sourceUri: String, targetFolderUri: String): Result<String> {
            moves++
            val name = sourceUri.substringAfterLast('/')
            return Result.success("$targetFolderUri/$name")
        }
    }

    private class FakeKnowledgeRepo : KnowledgeChunkRepository {
        private var nextId = 1L
        private val chunks = linkedMapOf<Long, KnowledgeChunkRecord>()

        override suspend fun insertChunk(chunk: KnowledgeChunkRecord): Long {
            val id = if (chunk.id > 0L) chunk.id else nextId++
            chunks[id] = chunk.copy(id = id)
            return id
        }

        override suspend fun deleteBySource(sourceFileUri: String) {
            chunks.entries.removeAll { it.value.sourceFileUri == sourceFileUri }
        }

        override suspend fun searchFts(queryText: String, limit: Int): List<KnowledgeChunkRecord> {
            val terms = queryText.lowercase().split(Regex("\\s+")).filter { it.isNotBlank() }
            if (terms.isEmpty()) return emptyList()
            return chunks.values
                .map { c -> c to terms.count { t -> c.ocrText.lowercase().contains(t) } }
                .filter { it.second > 0 }
                .sortedByDescending { it.second }
                .take(limit)
                .map { it.first }
        }

        override suspend fun getById(chunkId: Long): KnowledgeChunkRecord? = chunks[chunkId]
    }
}
