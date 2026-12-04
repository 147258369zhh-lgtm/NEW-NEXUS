package io.github.mangi.nexo.agent.runtime

import androidx.room.Room
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33, 36])
class LocalModelMetricsDatabaseTest {
    private val database = Room.inMemoryDatabaseBuilder(
        RuntimeEnvironment.getApplication(),
        LocalModelMetricsDatabase::class.java,
    ).allowMainThreadQueries().build()

    @After fun close() = database.close()

    @Test fun upgradePreservesOldTimingWithoutInventingSources() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val name = "local-metrics-v1-upgrade.db"
        context.deleteDatabase(name)
        try {
            context.openOrCreateDatabase(name, 0, null).use { db ->
                db.execSQL("""CREATE TABLE local_model_metric_samples (
                    sampleId TEXT NOT NULL PRIMARY KEY, runId TEXT NOT NULL, requestId TEXT NOT NULL,
                    providerId TEXT NOT NULL, modelId TEXT NOT NULL, modelFormat TEXT NOT NULL, backend TEXT NOT NULL,
                    backendDetail TEXT, loadMs INTEGER, firstTokenMs INTEGER, promptTokens INTEGER,
                    generatedTokens INTEGER, tokensPerSecond REAL, promptCacheHitTokens INTEGER,
                    promptCacheReusedTokens INTEGER, kvCacheUsedTokens INTEGER, kvCacheCapacityTokens INTEGER,
                    contextWindow INTEGER, prefillMs INTEGER, decodeMs INTEGER, totalMs INTEGER, finishReason TEXT,
                    failureCode TEXT, startedAt INTEGER NOT NULL, completedAt INTEGER NOT NULL)""")
                db.execSQL("""INSERT INTO local_model_metric_samples (sampleId,runId,requestId,providerId,modelId,
                    modelFormat,backend,startedAt,completedAt,firstTokenMs,tokensPerSecond)
                    VALUES ('old','r','q','local','m','GGUF','CPU',100,1100,53,17.5)""")
                db.version = 1
            }
            val reopened = Room.databaseBuilder(context, LocalModelMetricsDatabase::class.java, name)
                .addMigrations(LocalModelMetricsDatabase.MIGRATION_1_2).allowMainThreadQueries().build()
            try {
                    val sample = reopened.dao().samplesFlow(null, 1).first().single()
                    assertEquals("old", sample.sampleId)
                    assertEquals(53L, sample.firstTokenMs)
                    assertEquals(17.5, sample.tokensPerSecond)
                    assertEquals(null, sample.observedFirstTokenMs)
                    assertEquals(null, sample.engineFirstTokenMs)
                    assertEquals(null, sample.decodeRateSource)
            } finally { reopened.close() }
        } finally { context.deleteDatabase(name) }
    }

    @Test fun cacheAndKvAggregatesUseOnlyReportedSamples() = runBlocking {
        val dao = database.dao()
        dao.put(entity("first", backend = "GPU", prompt = 1_000, cacheHit = 800, kvUsed = 1_024))
        dao.put(entity("second", backend = "CPU", prompt = 500, cacheHit = null, kvUsed = 2_048))

        val samples = dao.samplesFlow(null, 10).first()
        val aggregate = requireNotNull(dao.aggregateFlow(null).first())

        assertEquals(2, samples.size)
        assertEquals(2L, aggregate.sampleCount)
        assertEquals(800L, aggregate.totalCacheHitTokens)
        assertEquals(1_500L, aggregate.totalPromptTokens)
        assertEquals(3_072L, aggregate.totalKvUsedTokens)
        assertEquals(4_096L, aggregate.totalKvCapacityTokens)
    }

    private fun entity(
        id: String,
        backend: String,
        prompt: Int,
        cacheHit: Int?,
        kvUsed: Int,
    ) = LocalModelMetricEntity(
        sampleId = id,
        runId = "run",
        requestId = id,
        providerId = "local",
        modelId = "model",
        modelFormat = "GGUF",
        backend = backend,
        backendDetail = null,
        loadMs = 100,
        firstTokenMs = 50,
        promptTokens = prompt,
        generatedTokens = 20,
        tokensPerSecond = 10.0,
        promptCacheHitTokens = cacheHit,
        promptCacheReusedTokens = cacheHit,
        kvCacheUsedTokens = kvUsed,
        kvCacheCapacityTokens = 2_048,
        contextWindow = 2_048,
        prefillMs = 40,
        decodeMs = 2_000,
        totalMs = 2_040,
        finishReason = "stop",
        failureCode = null,
        startedAt = 1,
        completedAt = 2,
    )
}
