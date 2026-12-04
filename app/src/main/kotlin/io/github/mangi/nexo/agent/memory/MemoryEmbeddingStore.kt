package io.github.mangi.nexo.agent.memory

import android.content.Context
import io.github.mangi.nexo.fork.learning.LearningDatabase
import io.github.zhh_lgtm.nexo.memory.MemorySemanticScorer
import io.github.zhh_lgtm.nexo.memory.MemoryVectorCodec
import kotlinx.coroutines.CancellationException

/** Pluggable text embedding seam (local ONNX/llama.cpp or configured cloud embedding provider). */
internal interface MemoryEmbeddingProvider {
    val modelId: String
    suspend fun embed(text: String): FloatArray?
}

internal object MemoryEmbeddingRegistry {
    @Volatile
    var provider: MemoryEmbeddingProvider? = null
}

/**
 * Pure SQLite Int8 vector index + semantic scorer plugging into [io.github.zhh_lgtm.nexo.memory.MemoryHybridRetriever].
 * Returns an empty/null signal transparently when no provider or matching embeddings exist so callers never invent scores.
 */
internal class SqliteEmbeddingSemanticScorer(
    private val dao: MemoryAutomationDao,
    private val provider: MemoryEmbeddingProvider,
) : MemorySemanticScorer<MemoryEntry> {
    override suspend fun scores(query: String, entries: List<MemoryEntry>): Map<String, Double> {
        if (entries.isEmpty() || query.isBlank()) return emptyMap()
        val queryVec = provider.embed(query.take(1_000)) ?: return emptyMap()
        if (queryVec.isEmpty()) return emptyMap()

        val rowsByEntry = entries.map { it.id }.chunked(400).flatMap { chunk ->
            dao.embeddingsForEntries(chunk)
        }.associateBy { it.entryId }
        if (rowsByEntry.isEmpty()) return emptyMap()

        val out = linkedMapOf<String, Double>()
        for (entry in entries) {
            val row = rowsByEntry[entry.id] ?: continue
            if (row.modelId != provider.modelId) continue
            val cosine = MemoryVectorCodec.cosineSimilarity(queryVec, row.vectorBlob)
            val normalized = ((cosine + 1.0) * 0.5).coerceIn(0.0, 1.0)
            if (normalized > 0.0) out[entry.id] = normalized
        }
        return out
    }

    companion object {
        fun ifAvailable(context: Context): SqliteEmbeddingSemanticScorer? {
            val activeProvider = MemoryEmbeddingRegistry.provider ?: return null
            return SqliteEmbeddingSemanticScorer(LearningDatabase.get(context).memoryDao(), activeProvider)
        }

        suspend fun indexEntryIfAvailable(
            dao: MemoryAutomationDao,
            entry: MemoryEntry,
            provider: MemoryEmbeddingProvider? = MemoryEmbeddingRegistry.provider,
        ): Boolean {
            val active = provider ?: return false
            if (entry.status != "active" || entry.content.isBlank()) return false
            return try {
                val vec = active.embed("${entry.topic}\n${entry.content}".take(1_500)) ?: return false
                if (vec.isEmpty()) return false
                val encoded = MemoryVectorCodec.encode(vec)
                dao.upsertEmbedding(
                    MemoryEmbeddingRow(
                        entryId = entry.id,
                        modelId = active.modelId,
                        dimension = vec.size,
                        vectorBlob = encoded,
                        updatedAt = System.currentTimeMillis(),
                    ),
                )
                true
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                false
            }
        }
    }
}
