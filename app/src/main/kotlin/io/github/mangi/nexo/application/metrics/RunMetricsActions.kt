package io.github.mangi.nexo.application.metrics

import android.content.Context
import android.net.Uri
import io.github.mangi.nexo.agent.runtime.AgentMetricsExport
import io.github.mangi.nexo.agent.runtime.AgentRunMetricsStore
import io.github.mangi.nexo.agent.runtime.AgentTokenPriceStore
import io.github.mangi.nexo.agent.runtime.LocalModelMetricSample
import io.github.mangi.nexo.agent.runtime.LocalModelMetricSummary
import io.github.mangi.nexo.agent.runtime.LocalModelMetricsStore
import io.github.mangi.nexo.agent.runtime.toMetricsView
import io.github.mangi.nexo.data.repository.LocalModelRepository
import io.github.mangi.nexo.data.repository.LocalModelRuntimeSnapshot
import io.github.zhh_lgtm.nexo.metrics.AgentTokenPrice
import io.github.zhh_lgtm.nexo.metrics.MetricPrice
import io.github.zhh_lgtm.nexo.metrics.RunMetricsPrices
import io.github.zhh_lgtm.nexo.metrics.RunMetricsIngest
import io.github.zhh_lgtm.nexo.metrics.RunMetricsQueries
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.emitAll
import io.github.mangi.nexo.agent.runtime.summarizeRuntimePhases
import kotlinx.coroutines.flow.map

/** Android composition boundary for run metrics. Room and SAF remain host adapters. */
internal object RunMetricsActions {
    fun queries(context: Context): RunMetricsQueries = RoomQueries(context.applicationContext)

    fun conversationExistsFlow(context: Context, conversationId: String): kotlinx.coroutines.flow.Flow<Boolean> =
        io.github.mangi.nexo.data.db.NexoDatabase.get(context.applicationContext).conversationDao()
            .conversationExistsFlow(conversationId)
            .catch { emit(false) }
            .flowOn(Dispatchers.IO)

    fun ingest(context: Context): RunMetricsIngest {
        val application = context.applicationContext
        return RunMetricsIngest { AgentRunMetricsStore.enqueue(application, it) }
    }

    suspend fun clear(context: Context) = AgentRunMetricsStore.clear(context.applicationContext)

    suspend fun export(context: Context, destination: Uri, recordIds: List<String>) =
        AgentMetricsExport.export(context.applicationContext, destination, recordIds)

    fun runtimePhases(context: Context, start: Long, end: Long) = kotlinx.coroutines.flow.flow {
        emitAll(io.github.mangi.nexo.agent.runtime.AgentMetricsDatabase.get(context).dao().phasesFlow(start, end)
            .map(::summarizeRuntimePhases))
    }.flowOn(Dispatchers.IO)

    fun dailyRollups(context: Context) = AgentRunMetricsStore.dailyRollups(context.applicationContext)

    fun localModelSamples(context: Context, modelId: String? = null, limit: Int = 200): kotlinx.coroutines.flow.Flow<List<LocalModelMetricSample>> =
        LocalModelMetricsStore.samples(context.applicationContext, modelId = modelId, limit = limit)

    fun localModelSamplesForRuns(context: Context, runIds: List<String>): kotlinx.coroutines.flow.Flow<List<LocalModelMetricSample>> =
        LocalModelMetricsStore.samplesForRuns(context.applicationContext, runIds)

    fun localModelSummary(context: Context, modelId: String? = null): kotlinx.coroutines.flow.Flow<LocalModelMetricSummary?> =
        LocalModelMetricsStore.summary(context.applicationContext, modelId = modelId)

    fun liveLocalRuntime(): kotlinx.coroutines.flow.StateFlow<LocalModelRuntimeSnapshot> =
        LocalModelRepository.runtime

    fun prices(context: Context): RunMetricsPrices = RoomPrices(context.applicationContext)

    private class RoomPrices(private val context: Context) : RunMetricsPrices {
        override fun observe() = AgentTokenPriceStore.prices(context)
            .map { rows -> rows.map { MetricPrice(it.providerId, it.modelId, it.price) } }
            .flowOn(Dispatchers.IO)
        override fun resolve(providerId: String, modelId: String) =
            AgentTokenPriceStore.resolve(context, providerId, modelId)
        override suspend fun save(providerId: String, modelId: String, price: AgentTokenPrice) =
            AgentTokenPriceStore.save(context, providerId, modelId, price)
        override suspend fun remove(providerId: String, modelId: String) {
            AgentTokenPriceStore.remove(context, providerId, modelId)
        }
    }

    private class RoomQueries(private val context: Context) : RunMetricsQueries {
        override fun records() = AgentRunMetricsStore.records(context)
            .map { rows -> rows.map { it.toMetricsView() } }.flowOn(Dispatchers.IO)
        override fun overview() = AgentRunMetricsStore.overview(context)
            .map { rows -> rows.map { it.toMetricsView() } }.flowOn(Dispatchers.IO)
        override fun detail(recordId: String) = AgentRunMetricsStore.detail(context, recordId)
            .map { it?.toMetricsView() }.flowOn(Dispatchers.IO)
        override fun requestTimingSummaries() = AgentRunMetricsStore.requestTimingSummaries(context)
        override fun modelRequestSamples() = AgentRunMetricsStore.modelRequestSamples(context)
        override fun subjectOverview(type: String, id: String) = AgentRunMetricsStore.subjectOverview(context, type, id)
            .map { rows -> rows.map { it.toMetricsView() } }.flowOn(Dispatchers.IO)
        override fun subjectRequestTimingSummaries(type: String, id: String) =
            AgentRunMetricsStore.subjectRequestTimingSummaries(context, type, id)
        override fun candidateReliability() = AgentRunMetricsStore.candidateReliability(context)
    }
}
