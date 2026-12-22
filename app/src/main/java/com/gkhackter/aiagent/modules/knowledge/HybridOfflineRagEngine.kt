package com.gkhackter.aiagent.modules.knowledge

import androidx.room.RoomRawQuery
import com.gkhackter.aiagent.core.database.OsKnowledgeChunkEntity
import com.gkhackter.aiagent.core.database.OsKnowledgeDao
import kotlin.math.sqrt

/**
 * Module F — Hybrid Offline RAG Engine (Step 42).
 *
 * 100% airplane-mode offline retrieval pipeline:
 * 1. [TokenChunker]: 512-token sliding window with 64-token overlap (English + Devanagari).
 * 2. Lexical search via Room FTS5 BM25 (`OsKnowledgeDao.searchFtsRaw`).
 * 3. Semantic vector search via [LocalEmbeddingEngine] (LiteRT-LM / MediaPipe on device)
 *    and [LocalVectorStore] (EdgeVDB / sqlite-vec on device).
 * 4. [ReciprocalRankFusion] (`1 / (60 + rank)`) merging both ranked lists.
 */
object RagConstants {
    const val DEFAULT_CHUNK_TOKENS = 512
    const val DEFAULT_OVERLAP_TOKENS = 64
    const val DEFAULT_RRF_K = 60
    const val DEFAULT_VECTOR_DIM = 128
}

data class KnowledgeChunkRecord(
    val id: Long = 0L,
    val sourceFileUri: String,
    val mimeType: String,
    val pageOrRegion: String = "",
    val ocrText: String,
    val vectorId: Long = 0L,
    val indexedAtMs: Long
) {
    fun toEntity(): OsKnowledgeChunkEntity = OsKnowledgeChunkEntity(
        id = id,
        sourceFileUri = sourceFileUri,
        mimeType = mimeType,
        pageOrRegion = pageOrRegion,
        ocrText = ocrText,
        vectorId = vectorId,
        indexedAtMs = indexedAtMs
    )

    companion object {
        fun fromEntity(e: OsKnowledgeChunkEntity): KnowledgeChunkRecord = KnowledgeChunkRecord(
            id = e.id,
            sourceFileUri = e.sourceFileUri,
            mimeType = e.mimeType,
            pageOrRegion = e.pageOrRegion,
            ocrText = e.ocrText,
            vectorId = e.vectorId,
            indexedAtMs = e.indexedAtMs
        )
    }
}

data class RagChunkHit(
    val chunk: KnowledgeChunkRecord,
    val rrfScore: Double,
    val bm25Rank: Int? = null,
    val vectorRank: Int? = null
)

data class VectorHit(
    val chunkId: Long,
    val score: Double
)

data class IndexedDocReport(
    val sourceFileUri: String,
    val chunksIndexed: Int
)

/**
 * Pure-JVM chunking engine: 512 tokens with 64-token overlap.
 */
object TokenChunker {
    private val whitespaceRegex = Regex("\\s+")

    fun chunk(
        text: String,
        chunkTokens: Int = RagConstants.DEFAULT_CHUNK_TOKENS,
        overlapTokens: Int = RagConstants.DEFAULT_OVERLAP_TOKENS
    ): List<String> {
        val clean = text.trim()
        if (clean.isEmpty()) return emptyList()
        val tokens = clean.split(whitespaceRegex).filter { it.isNotEmpty() }
        if (tokens.isEmpty()) return emptyList()

        val safeChunk = chunkTokens.coerceAtLeast(16)
        val safeOverlap = overlapTokens.coerceIn(0, safeChunk - 1)
        if (tokens.size <= safeChunk) return listOf(tokens.joinToString(" "))

        val step = (safeChunk - safeOverlap).coerceAtLeast(1)
        val chunks = mutableListOf<String>()
        var start = 0
        while (start < tokens.size) {
            val end = (start + safeChunk).coerceAtMost(tokens.size)
            chunks.add(tokens.subList(start, end).joinToString(" "))
            if (end >= tokens.size) break
            start += step
        }
        return chunks
    }
}

/**
 * Pure-JVM repository boundary over Room `OsKnowledgeDao`.
 */
interface KnowledgeChunkRepository {
    suspend fun insertChunk(chunk: KnowledgeChunkRecord): Long
    suspend fun deleteBySource(sourceFileUri: String)
    suspend fun searchFts(queryText: String, limit: Int = 20): List<KnowledgeChunkRecord>
    suspend fun getById(chunkId: Long): KnowledgeChunkRecord?
}

class RoomKnowledgeChunkRepository(
    private val dao: OsKnowledgeDao
) : KnowledgeChunkRepository {
    override suspend fun insertChunk(chunk: KnowledgeChunkRecord): Long =
        dao.insertChunk(chunk.toEntity())

    override suspend fun deleteBySource(sourceFileUri: String) {
        dao.deleteBySource(sourceFileUri)
    }

    override suspend fun searchFts(queryText: String, limit: Int): List<KnowledgeChunkRecord> {
        val safeQuery = queryText.replace("\"", " ").trim()
        if (safeQuery.isEmpty()) return emptyList()
        val ftsMatch = safeQuery.split(Regex("\\s+"))
            .filter { it.isNotBlank() }
            .joinToString(" OR ") { "\"$it\"" }
        val raw = RoomRawQuery(
            sql = "SELECT c.* FROM os_knowledge_chunks c " +
                "JOIN os_knowledge_chunks_fts f ON c.id = f.rowid " +
                "WHERE os_knowledge_chunks_fts MATCH ? " +
                "ORDER BY bm25(os_knowledge_chunks_fts) LIMIT ?",
            onBindStatement = { stmt ->
                stmt.bindText(1, ftsMatch)
                stmt.bindLong(2, limit.toLong())
            }
        )
        return dao.searchFtsRaw(raw).map(KnowledgeChunkRecord::fromEntity)
    }

    override suspend fun getById(chunkId: Long): KnowledgeChunkRecord? {
        val raw = RoomRawQuery(
            sql = "SELECT * FROM os_knowledge_chunks WHERE id = ? LIMIT 1",
            onBindStatement = { stmt -> stmt.bindLong(1, chunkId) }
        )
        return dao.searchFtsRaw(raw).firstOrNull()?.let(KnowledgeChunkRecord::fromEntity)
    }
}

/**
 * Local on-device embedding boundary (LiteRT-LM / MediaPipe on Android, hashing fallback in JVM).
 */
interface LocalEmbeddingEngine {
    suspend fun embed(text: String): FloatArray
}

/**
 * Deterministic, zero-dependency offline feature-hashing embedder (L2-normalized).
 */
class HashingLocalEmbeddingEngine(
    private val dimensions: Int = RagConstants.DEFAULT_VECTOR_DIM
) : LocalEmbeddingEngine {
    private val tokenSplit = Regex("[^\\p{L}\\p{N}]+")

    override suspend fun embed(text: String): FloatArray {
        val vec = FloatArray(dimensions)
        val tokens = text.lowercase().split(tokenSplit).filter { it.isNotBlank() }
        if (tokens.isEmpty()) return vec

        for (tok in tokens) {
            val h = fnv1aHash(tok)
            val idx = ((h and 0x7FFFFFFF) % dimensions)
            val sign = if ((h and 1) == 0) 1.0f else -1.0f
            vec[idx] += sign
        }
        var normSq = 0.0
        for (v in vec) normSq += (v * v)
        val norm = sqrt(normSq).toFloat()
        if (norm > 0f) {
            for (i in vec.indices) vec[i] /= norm
        }
        return vec
    }

    private fun fnv1aHash(value: String): Int {
        var hash = 0x811c9dc5.toInt()
        for (ch in value) {
            hash = hash xor ch.code
            hash *= 0x01000193
        }
        return hash
    }
}

/**
 * Vector store abstraction (EdgeVDB / sqlite-vec on Android, cosine scan in JVM).
 */
interface LocalVectorStore {
    suspend fun upsert(chunkId: Long, sourceFileUri: String, vector: FloatArray)
    suspend fun deleteBySource(sourceFileUri: String)
    suspend fun searchSimilar(queryVector: FloatArray, topK: Int = 20): List<VectorHit>
}

class InMemoryCosineVectorStore : LocalVectorStore {
    private data class Entry(val chunkId: Long, val sourceFileUri: String, val vector: FloatArray)

    private val entries = linkedMapOf<Long, Entry>()

    override suspend fun upsert(chunkId: Long, sourceFileUri: String, vector: FloatArray) {
        entries[chunkId] = Entry(chunkId, sourceFileUri, vector)
    }

    override suspend fun deleteBySource(sourceFileUri: String) {
        entries.entries.removeAll { it.value.sourceFileUri == sourceFileUri }
    }

    override suspend fun searchSimilar(queryVector: FloatArray, topK: Int): List<VectorHit> {
        if (queryVector.isEmpty() || entries.isEmpty()) return emptyList()
        return entries.values.map { entry ->
            VectorHit(entry.chunkId, cosine(queryVector, entry.vector))
        }
            .filter { it.score > 0.0 }
            .sortedByDescending { it.score }
            .take(topK)
    }

    private fun cosine(a: FloatArray, b: FloatArray): Double {
        val len = minOf(a.size, b.size)
        var dot = 0.0
        var normA = 0.0
        var normB = 0.0
        for (i in 0 until len) {
            dot += a[i] * b[i]
            normA += a[i] * a[i]
            normB += b[i] * b[i]
        }
        val denom = sqrt(normA) * sqrt(normB)
        return if (denom <= 0.0) 0.0 else dot / denom
    }
}

/**
 * Reciprocal Rank Fusion (RRF): `score(d) = sum(1 / (k + rank_i(d)))`.
 */
object ReciprocalRankFusion {
    fun fuse(
        bm25Ids: List<Long>,
        vectorIds: List<Long>,
        k: Int = RagConstants.DEFAULT_RRF_K
    ): List<Triple<Long, Double, Pair<Int?, Int?>>> {
        val bm25RankMap = bm25Ids.mapIndexed { idx, id -> id to (idx + 1) }.toMap()
        val vectorRankMap = vectorIds.mapIndexed { idx, id -> id to (idx + 1) }.toMap()
        val allIds = (bm25Ids + vectorIds).distinct()

        return allIds.map { id ->
            val rBm25 = bm25RankMap[id]
            val rVec = vectorRankMap[id]
            val score = (if (rBm25 != null) 1.0 / (k + rBm25) else 0.0) +
                (if (rVec != null) 1.0 / (k + rVec) else 0.0)
            Triple(id, score, rBm25 to rVec)
        }.sortedByDescending { it.second }
    }
}

class HybridOfflineRagEngine(
    private val chunkRepository: KnowledgeChunkRepository,
    private val embedder: LocalEmbeddingEngine = HashingLocalEmbeddingEngine(),
    private val vectorStore: LocalVectorStore = InMemoryCosineVectorStore(),
    private val chunkTokens: Int = RagConstants.DEFAULT_CHUNK_TOKENS,
    private val overlapTokens: Int = RagConstants.DEFAULT_OVERLAP_TOKENS,
    private val rrfK: Int = RagConstants.DEFAULT_RRF_K
) {

    suspend fun indexDocument(
        sourceFileUri: String,
        mimeType: String,
        fullText: String,
        nowMs: Long = System.currentTimeMillis()
    ): IndexedDocReport {
        chunkRepository.deleteBySource(sourceFileUri)
        vectorStore.deleteBySource(sourceFileUri)

        val chunks = TokenChunker.chunk(fullText, chunkTokens, overlapTokens)
        for ((index, chunkText) in chunks.withIndex()) {
            val chunkId = chunkRepository.insertChunk(
                KnowledgeChunkRecord(
                    sourceFileUri = sourceFileUri,
                    mimeType = mimeType,
                    pageOrRegion = "chunk_$index",
                    ocrText = chunkText,
                    indexedAtMs = nowMs
                )
            )
            val vector = embedder.embed(chunkText)
            vectorStore.upsert(chunkId, sourceFileUri, vector)
        }
        return IndexedDocReport(sourceFileUri = sourceFileUri, chunksIndexed = chunks.size)
    }

    suspend fun search(query: String, topK: Int = 5): List<RagChunkHit> {
        val cleanQuery = query.trim()
        if (cleanQuery.isEmpty() || topK <= 0) return emptyList()

        val fetchLimit = (topK * 4).coerceAtLeast(10)
        val bm25Hits = chunkRepository.searchFts(cleanQuery, limit = fetchLimit)
        val queryVec = embedder.embed(cleanQuery)
        val vectorHits = vectorStore.searchSimilar(queryVec, topK = fetchLimit)

        val fused = ReciprocalRankFusion.fuse(
            bm25Ids = bm25Hits.map { it.id },
            vectorIds = vectorHits.map { it.chunkId },
            k = rrfK
        )

        val bm25ById = bm25Hits.associateBy { it.id }
        val results = mutableListOf<RagChunkHit>()
        for ((id, score, ranks) in fused) {
            val record = bm25ById[id] ?: chunkRepository.getById(id) ?: continue
            results.add(
                RagChunkHit(
                    chunk = record,
                    rrfScore = score,
                    bm25Rank = ranks.first,
                    vectorRank = ranks.second
                )
            )
            if (results.size >= topK) break
        }
        return results
    }
}
