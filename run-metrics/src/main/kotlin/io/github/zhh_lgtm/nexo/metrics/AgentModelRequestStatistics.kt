package io.github.zhh_lgtm.nexo.metrics

/** Narrow read projection of a persisted request; never derived from run or round totals. */
data class ModelRequestSample(
    val recordId: String,
    val providerId: String,
    val modelId: String,
    val name: String,
    val startedAt: Long,
    val status: String,
    val attempt: Int,
    val firstTextMs: Long?,
    val totalMs: Long?,
    val failureCode: String,
    val httpCode: Int?,
)

data class RequestLatencyPercentiles(val samples: Int, val p50Ms: Long, val p95Ms: Long)

data class RequestFailureCount(val reason: String?, val count: Int)

/** Outcomes of completed attempts marked as retries, credited to the model actually called. */
data class RecordedRetryOutcomes(val succeeded: Int, val failed: Int) {
    val completed: Int get() = succeeded + failed
}

data class ModelRequestStatistics(
    val key: AgentCandidateReliabilityKey,
    val name: String,
    val completed: Int,
    val failed: Int,
    val firstText: RequestLatencyPercentiles?,
    val total: RequestLatencyPercentiles?,
    val failureReasons: List<RequestFailureCount>,
    val retry: RecordedRetryOutcomes?,
)

object AgentModelRequestStatistics {
    /** Uses observed succeeded/failed rows. Latency describes successful requests only. */
    fun aggregate(samples: Sequence<ModelRequestSample>): List<ModelRequestStatistics> {
        val groups = mutableMapOf<AgentCandidateReliabilityKey, Samples>()
        for (sample in samples) {
            if (sample.providerId.isBlank() || sample.modelId.isBlank()) continue
            if (sample.status != AgentMetricStatus.SUCCEEDED && sample.status != AgentMetricStatus.FAILED) continue
            val key = AgentCandidateReliabilityKey(sample.providerId, sample.modelId)
            groups.getOrPut(key, ::Samples).add(sample)
        }
        return groups.map { (key, values) -> values.summarize(key) }
            .sortedWith(compareByDescending<ModelRequestStatistics> { it.completed }
                .thenBy { it.key.providerId }.thenBy { it.key.modelId })
    }

    private class Samples {
        private var succeeded = 0
        private var failed = 0
        private var retrySucceeded = 0
        private var retryFailed = 0
        private var name = ""
        private var namedAt = Long.MIN_VALUE
        private val firstText = mutableListOf<Long>()
        private val total = mutableListOf<Long>()
        private val reasons = mutableMapOf<String?, Int>()

        fun add(sample: ModelRequestSample) {
            if (sample.name.isNotBlank() && (sample.startedAt > namedAt ||
                    sample.startedAt == namedAt && (name.isEmpty() || sample.name < name))) {
                name = sample.name
                namedAt = sample.startedAt
            }
            if (sample.status == AgentMetricStatus.SUCCEEDED) {
                succeeded++
                if (sample.attempt > 1) retrySucceeded++
                val recordedTotal = sample.totalMs?.takeIf { it >= 0 }
                sample.firstTextMs?.takeIf { it >= 0 && (recordedTotal == null || it <= recordedTotal) }
                    ?.let(firstText::add)
                recordedTotal?.let(total::add)
            } else {
                failed++
                if (sample.attempt > 1) retryFailed++
                val reason = sample.failureCode.takeIf { it.isNotBlank() && it != "run_failed" }
                    ?: sample.httpCode?.takeIf { it in 400..599 }?.let { "HTTP $it" }
                reasons[reason] = (reasons[reason] ?: 0) + 1
            }
        }

        fun summarize(key: AgentCandidateReliabilityKey) = ModelRequestStatistics(
            key = key,
            name = name.ifBlank { key.modelId },
            completed = succeeded + failed,
            failed = failed,
            firstText = percentiles(firstText),
            total = percentiles(total),
            failureReasons = reasons.map { (reason, count) -> RequestFailureCount(reason, count) }
                .sortedWith(compareByDescending<RequestFailureCount> { it.count }.thenBy { it.reason }),
            retry = RecordedRetryOutcomes(retrySucceeded, retryFailed).takeIf { it.completed > 0 },
        )
    }

    /** P50 is the median (rounded down to the stored ms unit); P95 uses nearest rank. */
    private fun percentiles(values: MutableList<Long>): RequestLatencyPercentiles? {
        if (values.isEmpty()) return null
        values.sort()
        val middle = values.size / 2
        val p50 = if (values.size % 2 == 1) values[middle]
            else values[middle - 1] + (values[middle] - values[middle - 1]) / 2
        val p95Index = ((95L * values.size + 99) / 100).toInt() - 1
        return RequestLatencyPercentiles(values.size, p50, values[p95Index])
    }
}
