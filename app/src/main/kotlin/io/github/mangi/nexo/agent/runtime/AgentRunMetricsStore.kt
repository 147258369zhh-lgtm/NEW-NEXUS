package io.github.mangi.nexo.agent.runtime

import io.github.zhh_lgtm.nexo.metrics.AgentCandidateReliability
import io.github.zhh_lgtm.nexo.metrics.AgentCandidateReliabilityKey
import io.github.zhh_lgtm.nexo.metrics.AgentCandidateReliabilityStats
import io.github.zhh_lgtm.nexo.metrics.AgentCandidateRequestSample
import io.github.zhh_lgtm.nexo.metrics.AgentMetricModel
import io.github.zhh_lgtm.nexo.metrics.AgentMetricRequest
import io.github.zhh_lgtm.nexo.metrics.AgentMetricStatus
import io.github.zhh_lgtm.nexo.metrics.AgentMetricsTime
import io.github.zhh_lgtm.nexo.metrics.AgentRequestTimingSummary
import io.github.zhh_lgtm.nexo.metrics.AgentRequestUsage
import io.github.zhh_lgtm.nexo.metrics.AgentRunMetrics
import io.github.zhh_lgtm.nexo.metrics.AgentRunTelemetrySnapshot
import io.github.zhh_lgtm.nexo.metrics.ModelRequestSample
import android.content.Context
import io.github.mangi.nexo.core.AndroidAgentLogger
import io.github.mangi.nexo.core.safeLogType
import java.util.UUID
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import org.json.JSONArray
import kotlinx.coroutines.flow.flow

/** Room transactions serialize writers. The service/UI lifecycle never determines whether a run is counted. */
internal object AgentRunMetricsStore {
    internal const val LEGACY_PREFS = "nexo_run_metrics"
    internal const val LEGACY_KEY = "records_v1"
    private const val IMPORTED = "legacy_imported"
    private const val LEGACY_OWNER = "legacy"
    private const val MAX_COMPLETED = 200
    private const val MAX_RELIABILITY_SAMPLES = 20_000
    private val ownerSession = UUID.randomUUID().toString()
    private data class Pending(val context: Context, var snapshot: AgentRunTelemetrySnapshot?)
    private val pending = mutableMapOf<String, Pending>()
    private val writeFailure = AtomicReference<Exception?>()
    private val hostContext = AtomicReference<Context?>()

    fun init(context: Context) {
        val app = context.applicationContext
        hostContext.set(app)
        AgentMetricsWriters.withRunWriter(app) { writer ->
            writer.execute {
                safely {
                    val db = AgentMetricsDatabase.get(app)
                    migrateLegacy(app, db)
                    recoverInterrupted(db)
                }
            }
        }
    }

    fun enqueue(context: Context, snapshot: AgentRunTelemetrySnapshot) {
        val app = context.applicationContext
        hostContext.compareAndSet(null, app)
        AgentMetricsWriters.withRunWriter(app) { writer ->
            synchronized(pending) {
                val prior = pending[snapshot.recordId]
                if (prior != null) {
                    val old = prior.snapshot
                    if (old == null || snapshot.revision > old.revision) prior.snapshot = snapshot
                    return@synchronized
                }
                pending[snapshot.recordId] = Pending(app, snapshot)
                writer.execute {
                    while (true) {
                        val item = synchronized(pending) {
                            val next = pending[snapshot.recordId] ?: return@execute
                            val latest = next.snapshot
                            if (latest == null) { pending.remove(snapshot.recordId); return@execute }
                            next.snapshot = null
                            next.context to latest
                        }
                        safely { save(item.first, item.second) }
                    }
                }
            }
        }
    }

    /**
     * Lightweight ingestion for background/utility single-shot model calls (title generation,
     * semantic archive classification, connection probe, local benchmark) so global metrics
     * accurately reflect all token consumption without blocking callers.
     */
    fun recordUtilityModelUsage(
        operation: String,
        providerId: String,
        modelId: String,
        modelName: String,
        usage: AgentTokenUsage?,
        durationMs: Long,
        succeeded: Boolean = true,
        context: Context? = null,
        conversationId: String = "",
    ) {
        val app = (context ?: hostContext.get())?.applicationContext ?: return
        if (providerId.isBlank() || modelId.isBlank() || usage == null || usage.isEmpty) return
        val safeDuration = durationMs.coerceAtLeast(1L)
        val completedAt = System.currentTimeMillis()
        val startedAt = (completedAt - safeDuration).coerceAtLeast(1L)
        val billing = AgentBillingTokens.from(usage)
        val inputTokens = usage.inputTokens?.takeIf { it >= 0 }?.toLong()
        val outputTokens = usage.outputTokens?.takeIf { it >= 0 }?.toLong()
        val reasoningTokens = usage.reasoningTokens?.takeIf { it >= 0 }?.toLong()
        val cachedTokens = usage.cachedTokens?.takeIf { it >= 0 }?.toLong()
        val contextTokens = usage.contextTokens?.takeIf { it >= 0 }
        val runMetrics = AgentRunMetrics(
            rounds = 1,
            inputTokens = inputTokens,
            outputTokens = outputTokens,
            reasoningTokens = reasoningTokens,
            cachedTokens = cachedTokens,
            contextTokens = contextTokens,
            inputReportedRounds = if (inputTokens != null) 1 else 0,
            outputReportedRounds = if (outputTokens != null) 1 else 0,
            requestAttempts = 1,
            uncachedInputTokens = billing.uncachedInput,
            cacheReadTokens = billing.cacheRead,
            cacheWriteTokens = billing.cacheWrite,
            billableOutputTokens = billing.output,
            billingReportedRounds = if (billing.complete) 1 else 0,
        )
        val requestUsage = AgentRequestUsage(
            inputTokens = inputTokens,
            outputTokens = outputTokens,
            reasoningTokens = reasoningTokens,
            cachedTokens = cachedTokens,
            contextTokens = contextTokens,
            uncachedInputTokens = billing.uncachedInput,
            cacheReadTokens = billing.cacheRead,
            cacheWriteTokens = billing.cacheWrite,
            billableOutputTokens = billing.output,
        )
        val resolvedPrice = runCatching { AgentTokenPriceStore.resolve(app, providerId, modelId) }.getOrNull()
        val runId = "util:${operation.take(24)}:${UUID.randomUUID()}"
        val status = if (succeeded) AgentMetricStatus.SUCCEEDED else AgentMetricStatus.FAILED
        val displayName = modelName.ifBlank { modelId }
        val snapshot = AgentRunTelemetrySnapshot(
            runId = runId,
            source = "utility",
            operation = operation.take(48).ifBlank { "utility" },
            conversationId = conversationId,
            roomId = "",
            taskId = "",
            startedAt = startedAt,
            updatedAt = completedAt,
            completedAt = completedAt,
            durationMs = safeDuration,
            status = status,
            revision = 1L,
            metrics = runMetrics,
            models = listOf(
                AgentMetricModel(
                    index = 0,
                    providerId = providerId,
                    modelId = modelId,
                    name = displayName,
                    metrics = runMetrics,
                    price = resolvedPrice,
                    priceCaptured = resolvedPrice != null,
                ),
            ),
            trace = emptyList(),
            omittedTraceSteps = 0L,
            requests = listOf(
                AgentMetricRequest(
                    requestId = "$runId:req0",
                    scopeId = "",
                    order = 0L,
                    providerId = providerId,
                    modelId = modelId,
                    name = displayName,
                    round = 1,
                    attempt = 1,
                    startedAt = startedAt,
                    startedElapsedMs = 0L,
                    completedAt = completedAt,
                    completedElapsedMs = safeDuration,
                    status = status,
                    httpCode = if (succeeded) 200 else null,
                    failureCode = if (succeeded) "" else "utility_failed",
                    responseMs = safeDuration,
                    firstTextMs = usage.localRuntime?.firstTokenMs,
                    totalMs = safeDuration,
                    usage = requestUsage,
                    price = resolvedPrice,
                    priceCaptured = resolvedPrice != null,
                    localRuntime = usage.localRuntime,
                ),
            ),
        )
        enqueue(app, snapshot)
    }

    fun records(context: Context): Flow<List<AgentRunMetricsRecord>> = flow {
        val db = AgentMetricsDatabase.get(context)
        migrateLegacy(context, db)
        emitAll(db.dao().recordsFlow())
    }.flowOn(Dispatchers.IO)

    fun detail(context: Context, id: String): Flow<AgentMetricDetail?> = flow {
        val db = AgentMetricsDatabase.get(context)
        migrateLegacy(context, db)
        val dao = db.dao()
        // Room's aggregate @Relation projection has produced empty request collections on
        // Android 16/17 even when metric_requests contains the matching rows. Keep the normal
        // run/trace/model projection, but merge the request ledger from its own observable query
        // so the detail screen cannot silently fall back to the legacy placeholder.
        emitAll(combine(dao.detailFlow(id), dao.requestsFlow(id)) { detail, requests ->
            detail?.copy(requests = requests)
        })
    }.flowOn(Dispatchers.IO)

    fun models(context: Context): Flow<List<AgentMetricModelEntity>> = flow {
        emitAll(AgentMetricsDatabase.get(context).dao().modelsFlow())
    }.flowOn(Dispatchers.IO)

    /** Read-only 30-day reliability aggregate keyed by exact provider/model. Never writes telemetry. */
    fun candidateReliability(
        context: Context,
        now: Long = System.currentTimeMillis(),
        days: Int = AgentCandidateReliability.WINDOW_DAYS,
    ): Flow<Map<AgentCandidateReliabilityKey, AgentCandidateReliabilityStats>> {
        val since = AgentCandidateReliability.windowStart(now, days)
        return flow {
            val db = AgentMetricsDatabase.get(context)
            migrateLegacy(context, db)
            emitAll(db.dao().terminalRequestsFlow(since, MAX_RELIABILITY_SAMPLES).map { rows ->
                AgentCandidateReliability.aggregate(rows.map { row ->
                    AgentCandidateRequestSample(row.providerId, row.modelId, row.startedAt, row.status,
                        row.totalMs, row.usage, row.price, row.priceCaptured)
                }, since)
            })
        }.flowOn(Dispatchers.IO)
    }

    fun requestTimingSummaries(context: Context): Flow<List<AgentRequestTimingSummary>> = flow {
        init(context)
        emitAll(AgentMetricsDatabase.get(context).dao().requestTimingSummariesFlow())
    }.flowOn(Dispatchers.IO)

    fun modelRequestSamples(context: Context): Flow<List<ModelRequestSample>> = flow {
        emitAll(AgentMetricsDatabase.get(context).dao().modelRequestSamplesFlow())
    }.flowOn(Dispatchers.IO)

    fun overview(context: Context): Flow<List<AgentMetricOverview>> = flow {
        val db = AgentMetricsDatabase.get(context)
        migrateLegacy(context, db)
        emitAll(db.dao().overviewFlow())
    }.flowOn(Dispatchers.IO)

    fun dailyRollups(context: Context): Flow<List<AgentMetricDailyRollupEntity>> = flow {
        val db = AgentMetricsDatabase.get(context)
        migrateLegacy(context, db)
        emitAll(db.dao().rollupsFlow())
    }.flowOn(Dispatchers.IO)

    fun subjectOverview(context: Context, type: String, id: String): Flow<List<AgentMetricOverview>> = flow {
        require(type in setOf("conversation", "meeting") && id.isNotBlank())
        val db = AgentMetricsDatabase.get(context)
        migrateLegacy(context, db)
        emitAll(db.dao().subjectOverviewFlow(type, id))
    }.flowOn(Dispatchers.IO)

    fun subjectRequestTimingSummaries(context: Context, type: String, id: String): Flow<List<AgentRequestTimingSummary>> = flow {
        require(type in setOf("conversation", "meeting") && id.isNotBlank())
        val db = AgentMetricsDatabase.get(context)
        migrateLegacy(context, db)
        emitAll(db.dao().subjectRequestTimingSummariesFlow(type, id))
    }.flowOn(Dispatchers.IO)

    suspend fun clear(context: Context) = withContext(Dispatchers.IO) {
        val clear = AgentMetricsWriters.withRunWriter(context.applicationContext) { writer -> writer.submit {
            val db = AgentMetricsDatabase.get(context)
            migrateLegacy(context, db)
            db.runInTransaction { db.dao().clearCompleted(); db.dao().clearPhases(); db.dao().clearRollups() }
            runCatching { AgentCnyExchangeStore.retain(context, db.dao().records().map { it.recordId }) }
        } }
        checkNotNull(clear) { "Metrics application has terminated" }.get(10, TimeUnit.SECONDS)
        Unit
    }

    /** Backup waits for accepted metrics checkpoints before taking the database snapshot. */
    fun flush() {
        AgentMetricsWriters.flushRuns()
        writeFailure.getAndSet(null)?.let { throw IllegalStateException("运行统计尚未成功保存，请重试备份", it) }
    }

    internal fun save(context: Context, snapshot: AgentRunTelemetrySnapshot, database: AgentMetricsDatabase = AgentMetricsDatabase.get(context)) {
        require(snapshot.runId.isNotBlank() && snapshot.runId.length <= 256)
        require(snapshot.recordId.isNotBlank() && snapshot.recordId.length <= 288)
        migrateLegacy(context, database)
        val id = snapshot.recordId
        val dao = database.dao()
        // Historical records keep their original metadata; no new binding lookup per checkpoint.
        val prior = dao.record(id)
        val project = prior?.projectId ?: snapshot.projectId.orEmpty()
        val localSamples = snapshot.requests.filter { it.localRuntime != null }
        // Optional display conversion is independent from native-currency execution budgets.
        runCatching { AgentCnyExchangeStore.capture(context, id,
            (snapshot.models.mapNotNull { it.price?.currency } + snapshot.children.mapNotNull { it.price?.currency })) }
        database.runInTransaction {
            val current = dao.record(id)
            if (current != null && current.status != AgentMetricStatus.RUNNING && current.status != AgentMetricStatus.LEGACY) return@runInTransaction
            if (current != null && current.ownerSession == ownerSession && current.revision >= snapshot.revision) return@runInTransaction
            val terminal = snapshot.status != AgentMetricStatus.RUNNING && snapshot.status != AgentMetricStatus.LEGACY
            val alreadyRolledUp = current?.rolledUp == true
            val shouldRollup = terminal && !alreadyRolledUp
            dao.putRun(AgentRunMetricsRecord(
                id, snapshot.runId, ownerSession, snapshot.source, snapshot.operation,
                snapshot.conversationId, snapshot.roomId, snapshot.taskId, current?.projectId ?: project,
                snapshot.startedAt, snapshot.updatedAt, snapshot.completedAt, snapshot.durationMs,
                snapshot.status, snapshot.revision, snapshot.omittedTraceSteps, snapshot.metrics,
                snapshot.models.firstOrNull()?.providerId.orEmpty(), snapshot.models.firstOrNull()?.modelId.orEmpty(),
                snapshot.models.firstOrNull()?.name.orEmpty(),
                rolledUp = alreadyRolledUp || shouldRollup,
            ))
            if (shouldRollup) {
                accumulateDailyRollup(dao, snapshot)
            }
            dao.clearTrace(id)
            dao.putTrace(snapshot.trace.takeLast(AgentRunTelemetry.MAX_TRACE_STEPS).map {
                AgentMetricTraceEntity(id, it.sequence, it.elapsedMs, it.kind, it.round, it.label, it.success)
            })
            dao.clearModels(id)
            dao.putModels(snapshot.models.take(8).map {
                AgentMetricModelEntity(id, it.index, it.providerId, it.modelId, it.name, it.metrics, it.price, it.priceCaptured)
            })
            val knownChildren = dao.children(id).associateBy { it.scopeId }
            dao.putChildren(snapshot.children.filter { (knownChildren[it.scopeId]?.revision ?: 0) < it.revision }.map {
                AgentMetricChildEntity(id, it.scopeId, it.parentScopeId, it.index, it.kind, it.parentRound, it.toolCallId,
                    it.startedAt, it.completedAt, it.durationMs, it.status, it.revision,
                    it.providerId, it.modelId, it.name, it.metrics, it.price, it.priceCaptured)
            })
            dao.putRequests(snapshot.requests.take(AgentRequestLedger.MAX_REQUESTS_PER_SCOPE * 8).map { request ->
                AgentMetricRequestEntity(
                    id, request.requestId, request.scopeId, request.order,
                    request.providerId, request.modelId, request.name, request.round, request.attempt,
                    request.startedAt, request.startedElapsedMs, request.completedAt, request.completedElapsedMs,
                    request.status, request.httpCode, request.failureCode, request.responseMs, request.firstTextMs,
                    request.totalMs, request.usage, request.price, request.priceCaptured,
                )
            })
            dao.prune(MAX_COMPLETED)
        }
        if (snapshot.status != AgentMetricStatus.RUNNING) runCatching {
            AgentCnyExchangeStore.retain(context, dao.records().map { it.recordId })
        }
        // Local inference metrics use an independent database so adding hardware/cache counters
        // never changes the run-metrics schema or backup compatibility. Upserts are idempotent
        // across telemetry checkpoints and remain queryable after the run record is pruned.
        localSamples.forEach { request ->
            runCatching { LocalModelMetricsStore.recordSnapshot(context, id, request) }
        }
    }

    internal fun migrateLegacy(context: Context, db: AgentMetricsDatabase) {
        val prefs = context.applicationContext.getSharedPreferences(LEGACY_PREFS, Context.MODE_PRIVATE)
        db.runInTransaction {
            val dao = db.dao()
            if (dao.meta(IMPORTED) == null) {
                val raw = prefs.getString(LEGACY_KEY, null)?.takeIf { it.length <= 1_048_576 }
                val records = raw?.let { runCatching { JSONArray(it) }.getOrNull() }
                for (index in 0 until minOf(records?.length() ?: 0, MAX_COMPLETED)) {
                    val item = records?.optJSONObject(index) ?: continue
                    val id = item.optString("run_id").takeIf { it.isNotBlank() && it.length <= 256 } ?: continue
                    if (dao.record(id) != null) continue
                    // The legacy package only carried one ambiguous completion value. It is kept as
                    // completedAt when it proves to be epoch milliseconds, and it is never copied into
                    // startedAt/updatedAt, which the legacy data never recorded. Duration stays unknown.
                    val completedAt = AgentMetricsTime.fromLegacyJson(item.opt("completed_at"))
                    // Legacy zeros and coverage were ambiguous; do not invent reported-zero usage.
                    val calls = item.optInt("tool_calls").coerceAtLeast(0)
                    val failures = item.optInt("failed_tools").coerceIn(0, calls)
                    val metrics = AgentRunMetrics(
                        rounds = item.optInt("rounds").coerceAtLeast(0),
                        toolCalls = calls,
                        failedTools = failures,
                        unresolvedTools = calls - failures,
                        inputTokens = item.optLong("input_tokens").takeIf { it > 0 },
                        outputTokens = item.optLong("output_tokens").takeIf { it > 0 },
                        contextTokens = item.optInt("context_tokens").takeIf { it > 0 },
                        imageBytes = item.optLong("image_bytes").coerceAtLeast(0L),
                    )
                    dao.putRun(AgentRunMetricsRecord(id, id, LEGACY_OWNER, "legacy", "chat", "", "", "", "",
                        AgentMetricsTime.UNKNOWN, AgentMetricsTime.UNKNOWN, completedAt, 0, AgentMetricStatus.LEGACY, 0, 0, metrics))
                }
                dao.putMeta(AgentMetricMetaEntity(IMPORTED, "1"))
                dao.prune(MAX_COMPLETED)
            }
            // Earlier builds copied that one value into startedAt/updatedAt/completedAt. Repair already
            // imported rows in place: the pass only runs for rows this importer owns, leaves usage
            // untouched and writes nothing once a row is clean, so repeated runs are no-ops.
            repairImportedTimes(dao)
        }
        // Kept as migration evidence; the durable marker prevents reimport after clearing history.
    }

    private fun repairImportedTimes(dao: AgentMetricsDao) {
        dao.runsOwnedBy(LEGACY_OWNER).forEach { run ->
            val repaired = run.copy(
                startedAt = AgentMetricsTime.UNKNOWN,
                updatedAt = AgentMetricsTime.UNKNOWN,
                completedAt = AgentMetricsTime.known(run.completedAt),
            )
            if (repaired != run) dao.putRun(repaired)
        }
    }

    private fun accumulateDailyRollup(dao: AgentMetricsDao, snapshot: AgentRunTelemetrySnapshot) {
        val timestamp = AgentMetricsTime.known(snapshot.startedAt)
            ?: AgentMetricsTime.known(snapshot.completedAt)
            ?: AgentMetricsTime.known(snapshot.updatedAt)
            ?: return
        val dayEpoch = java.time.Instant.ofEpochMilli(timestamp)
            .atZone(java.time.ZoneId.systemDefault())
            .toLocalDate()
            .toEpochDay()
        val succeeded = if (snapshot.status == AgentMetricStatus.SUCCEEDED) 1L else 0L
        val failed = if (snapshot.status == AgentMetricStatus.FAILED) 1L else 0L
        val entries = snapshot.models.take(8)
        if (entries.isEmpty()) {
            upsertDailyRollupRow(
                dao = dao,
                dayEpoch = dayEpoch,
                source = snapshot.source,
                providerId = "",
                modelId = "",
                modelName = "",
                currency = "",
                runDelta = 1L,
                succeededDelta = succeeded,
                failedDelta = failed,
                inputDelta = snapshot.metrics.inputTokens ?: 0L,
                outputDelta = snapshot.metrics.outputTokens ?: 0L,
                reasoningDelta = snapshot.metrics.reasoningTokens ?: 0L,
                cachedDelta = snapshot.metrics.cachedTokens ?: 0L,
                costMicrosDelta = 0L,
                durationDelta = snapshot.durationMs.coerceAtLeast(0L),
                toolCallsDelta = snapshot.metrics.toolCalls.toLong().coerceAtLeast(0L),
                now = snapshot.updatedAt,
            )
            return
        }
        entries.forEachIndexed { idx, model ->
            val cost = io.github.zhh_lgtm.nexo.metrics.AgentTokenCostEstimator.estimate(model.metrics, model.price)
            val currency = cost.currency.orEmpty()
            val costMicros = cost.amount
                ?.multiply(java.math.BigDecimal("1000000"))
                ?.toLong()
                ?.coerceAtLeast(0L) ?: 0L
            upsertDailyRollupRow(
                dao = dao,
                dayEpoch = dayEpoch,
                source = snapshot.source,
                providerId = model.providerId,
                modelId = model.modelId,
                modelName = model.name.ifBlank { model.modelId },
                currency = currency,
                runDelta = if (idx == 0) 1L else 0L,
                succeededDelta = if (idx == 0) succeeded else 0L,
                failedDelta = if (idx == 0) failed else 0L,
                inputDelta = model.metrics.inputTokens ?: 0L,
                outputDelta = model.metrics.outputTokens ?: 0L,
                reasoningDelta = model.metrics.reasoningTokens ?: 0L,
                cachedDelta = model.metrics.cachedTokens ?: 0L,
                costMicrosDelta = costMicros,
                durationDelta = if (idx == 0) snapshot.durationMs.coerceAtLeast(0L) else 0L,
                toolCallsDelta = model.metrics.toolCalls.toLong().coerceAtLeast(0L),
                now = snapshot.updatedAt,
            )
        }
    }

    private fun upsertDailyRollupRow(
        dao: AgentMetricsDao,
        dayEpoch: Long,
        source: String,
        providerId: String,
        modelId: String,
        modelName: String,
        currency: String,
        runDelta: Long,
        succeededDelta: Long,
        failedDelta: Long,
        inputDelta: Long,
        outputDelta: Long,
        reasoningDelta: Long,
        cachedDelta: Long,
        costMicrosDelta: Long,
        durationDelta: Long,
        toolCallsDelta: Long,
        now: Long,
    ) {
        val existing = dao.rollup(dayEpoch, source, providerId, modelId, currency)
        val merged = if (existing == null) {
            AgentMetricDailyRollupEntity(
                dayEpoch = dayEpoch,
                source = source,
                providerId = providerId,
                modelId = modelId,
                modelName = modelName,
                currency = currency,
                runCount = runDelta,
                succeededCount = succeededDelta,
                failedCount = failedDelta,
                inputTokens = inputDelta,
                outputTokens = outputDelta,
                reasoningTokens = reasoningDelta,
                cachedTokens = cachedDelta,
                estimatedCostMicros = costMicrosDelta,
                durationMs = durationDelta,
                toolCalls = toolCallsDelta,
                updatedAt = now,
            )
        } else {
            existing.copy(
                modelName = existing.modelName.ifBlank { modelName },
                runCount = existing.runCount + runDelta,
                succeededCount = existing.succeededCount + succeededDelta,
                failedCount = existing.failedCount + failedDelta,
                inputTokens = existing.inputTokens + inputDelta,
                outputTokens = existing.outputTokens + outputDelta,
                reasoningTokens = existing.reasoningTokens + reasoningDelta,
                cachedTokens = existing.cachedTokens + cachedDelta,
                estimatedCostMicros = existing.estimatedCostMicros + costMicrosDelta,
                durationMs = existing.durationMs + durationDelta,
                toolCalls = existing.toolCalls + toolCallsDelta,
                updatedAt = maxOf(existing.updatedAt, now),
            )
        }
        dao.putRollup(merged)
    }

    private inline fun safely(block: () -> Unit) {
        try { block() } catch (failure: Exception) {
            writeFailure.set(failure)
            AndroidAgentLogger.warn("Metrics persistence failed: type=${failure.safeLogType()}")
        }
    }

    internal fun recoverInterrupted(db: AgentMetricsDatabase) = db.runInTransaction {
        val dao = db.dao()
        dao.abandonedRuns(ownerSession).forEach { record ->
            val detail = dao.detail(record.recordId) ?: return@forEach
            val steps = detail.trace.sortedBy { it.sequence }
            val interrupted = AgentMetricTraceEntity(record.recordId, (steps.lastOrNull()?.sequence ?: -1) + 1,
                record.durationMs, AgentMetricStatus.INTERRUPTED, null, "", null)
            val retained = (steps + interrupted).takeLast(AgentRunTelemetry.MAX_TRACE_STEPS)
            dao.putRun(record.copy(status = AgentMetricStatus.INTERRUPTED, completedAt = record.updatedAt,
                omittedTraceSteps = record.omittedTraceSteps + steps.size + 1 - retained.size))
            dao.clearTrace(record.recordId)
            dao.putTrace(retained)
            dao.putChildren(detail.children.filter { it.status == AgentMetricStatus.RUNNING }.map {
                it.copy(status = AgentMetricStatus.INTERRUPTED, completedAt = record.updatedAt.coerceAtLeast(it.startedAt), revision = it.revision + 1)
            })
            dao.putRequests(dao.requests(record.recordId).filter { it.status == AgentMetricStatus.RUNNING }.map {
                it.copy(
                    status = AgentMetricStatus.INTERRUPTED,
                    completedAt = record.updatedAt.coerceAtLeast(it.startedAt),
                    completedElapsedMs = record.durationMs,
                    totalMs = (record.durationMs - it.startedElapsedMs).coerceAtLeast(0L),
                    failureCode = "process_interrupted",
                )
            })
        }
        dao.prune(MAX_COMPLETED)
    }
}
