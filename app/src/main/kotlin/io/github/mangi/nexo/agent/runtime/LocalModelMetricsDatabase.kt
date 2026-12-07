package io.github.mangi.nexo.agent.runtime

import android.content.Context
import androidx.annotation.VisibleForTesting
import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import io.github.mangi.nexo.storage.DatabaseRegistry
import io.github.mangi.nexo.storage.NexoMetricsDatabase
import kotlinx.coroutines.flow.Flow

@Entity(
    tableName = "local_model_metric_samples",
    indices = [
        Index(value = ["modelId", "completedAt"]),
        Index(value = ["runId", "completedAt"]),
        Index(value = ["completedAt"]),
    ],
)
internal data class LocalModelMetricEntity(
    @PrimaryKey val sampleId: String,
    val runId: String,
    val requestId: String,
    val providerId: String,
    val modelId: String,
    val modelFormat: String,
    val backend: String,
    val backendDetail: String?,
    val loadMs: Long?,
    val firstTokenMs: Long?,
    val promptTokens: Int?,
    val generatedTokens: Int?,
    val tokensPerSecond: Double?,
    val promptCacheHitTokens: Int?,
    val promptCacheReusedTokens: Int?,
    val kvCacheUsedTokens: Int?,
    val kvCacheCapacityTokens: Int?,
    val contextWindow: Int?,
    val prefillMs: Long?,
    val decodeMs: Long?,
    val totalMs: Long?,
    val finishReason: String?,
    val failureCode: String?,
    val startedAt: Long,
    val completedAt: Long,
    val observedFirstTokenMs: Long? = null,
    val engineFirstTokenMs: Long? = null,
    val decodeRateSource: String? = null,
)

internal data class LocalModelMetricAggregateRow(
    val sampleCount: Long,
    val averageLoadMs: Double?,
    val averageFirstTokenMs: Double?,
    val averageTokensPerSecond: Double?,
    val totalPromptTokens: Long?,
    val totalGeneratedTokens: Long?,
    val totalCacheHitTokens: Long?,
    val totalKvUsedTokens: Long?,
    val totalKvCapacityTokens: Long?,
)

@Dao
internal interface LocalModelMetricsDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun put(sample: LocalModelMetricEntity)

    @Query("""
        SELECT * FROM local_model_metric_samples
        WHERE (:modelId IS NULL OR modelId = :modelId)
        ORDER BY completedAt DESC LIMIT :limit
    """)
    fun samplesFlow(modelId: String?, limit: Int): Flow<List<LocalModelMetricEntity>>

    @Query("""
        SELECT * FROM local_model_metric_samples
        WHERE runId IN (:runIds)
        ORDER BY completedAt DESC
    """)
    fun samplesForRunsFlow(runIds: List<String>): Flow<List<LocalModelMetricEntity>>

    @Query("""
        SELECT COUNT(*) AS sampleCount,
               AVG(loadMs) AS averageLoadMs,
               AVG(firstTokenMs) AS averageFirstTokenMs,
               AVG(tokensPerSecond) AS averageTokensPerSecond,
               SUM(promptTokens) AS totalPromptTokens,
               SUM(generatedTokens) AS totalGeneratedTokens,
               SUM(promptCacheHitTokens) AS totalCacheHitTokens,
               SUM(kvCacheUsedTokens) AS totalKvUsedTokens,
               SUM(kvCacheCapacityTokens) AS totalKvCapacityTokens
        FROM local_model_metric_samples
        WHERE (:modelId IS NULL OR modelId = :modelId)
    """)
    fun aggregateFlow(modelId: String?): Flow<LocalModelMetricAggregateRow?>

    @Query("""
        DELETE FROM local_model_metric_samples
        WHERE sampleId NOT IN (
            SELECT sampleId FROM local_model_metric_samples
            ORDER BY completedAt DESC LIMIT :keep
        )
    """)
    fun prune(keep: Int)

    @Query("DELETE FROM local_model_metric_samples") fun clear()
}

internal class LocalModelMetricsDatabase private constructor(
    private val backing: NexoMetricsDatabase,
) {
    fun dao(): LocalModelMetricsDao = backing.localModelMetricsDao()

    fun runInTransaction(body: () -> Unit) = backing.runInTransaction(Runnable { body() })

    val openHelper get() = backing.openHelper

    companion object {
        const val NAME: String = DatabaseRegistry.METRICS_DB_NAME

        fun get(context: Context): LocalModelMetricsDatabase =
            LocalModelMetricsDatabase(NexoMetricsDatabase.get(context))

        @VisibleForTesting
        internal fun closeForTests() = NexoMetricsDatabase.closeForTests()
    }
}
