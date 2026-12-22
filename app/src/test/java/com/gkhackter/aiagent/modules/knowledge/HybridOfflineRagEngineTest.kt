package com.gkhackter.aiagent.modules.knowledge

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class HybridOfflineRagEngineTest {

    @Test
    fun tokenChunker_splits512TokenWindowsWith64TokenOverlap() {
        val tokens = (1..1000).map { "tok$it" }.joinToString(" ")
        val chunks = TokenChunker.chunk(tokens, chunkTokens = 512, overlapTokens = 64)
        assertTrue(chunks.size >= 2)
        // Overlap check: tail of chunk 0 overlaps head of chunk 1
        val c0 = chunks[0].split(" ")
        val c1 = chunks[1].split(" ")
        assertEquals(512, c0.size)
        assertEquals(c0.takeLast(64), c1.take(64))
    }

    @Test
    fun reciprocalRankFusion_boostsItemsPresentInBothRankedLists() {
        val fused = ReciprocalRankFusion.fuse(
            bm25Ids = listOf(10L, 20L, 30L),
            vectorIds = listOf(20L, 40L, 10L),
            k = 60
        )
        // 20L ranks #2 in BM25 and #1 in Vector -> should beat 30L and 40L
        assertEquals(20L, fused.first().first)
        assertTrue(fused.first().second > fused.last().second)
    }

    @Test
    fun hybridRagEngine_indexesOfflineReplacesStaleChunksAndSearchesWithRrf() = runBlocking {
        val repo = FakeKnowledgeRepo()
        val engine = HybridOfflineRagEngine(repo)

        val uriA = "content://tree/doc_a.txt"
        val uriB = "content://tree/doc_b.txt"

        engine.indexDocument(uriA, "text/plain", "Android AccessibilityService automation blueprint and safe room storage")
        engine.indexDocument(uriB, "text/plain", "Food Masti cloud kitchen Bhuj office lunch delivery plan")

        val hits = engine.search("AccessibilityService blueprint", topK = 3)
        assertTrue(hits.isNotEmpty())
        assertEquals(uriA, hits.first().chunk.sourceFileUri)
        assertTrue(hits.first().rrfScore > 0.0)

        // Re-indexing doc_a replaces old chunk cleanly without ghost duplicates
        engine.indexDocument(uriA, "text/plain", "Updated offline OCR notes जय श्री राम")
        val oldHits = engine.search("AccessibilityService", topK = 3)
        assertTrue(oldHits.isEmpty())

        val newHits = engine.search("offline OCR", topK = 3)
        assertEquals(1, newHits.size)
        assertTrue(newHits.first().chunk.ocrText.contains("जय श्री राम"))
    }

    @Test
    fun hybridRagEngine_emptyQueryReturnsEmptyList() = runBlocking {
        val engine = HybridOfflineRagEngine(FakeKnowledgeRepo())
        assertTrue(engine.search("   ", topK = 5).isEmpty())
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
