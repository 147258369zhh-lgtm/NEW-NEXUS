package io.github.zhh_lgtm.nexo.metrics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AgentModelRequestStatisticsTest {
    @Test fun percentilesUseIndividualRequestsAndIndependentSampleCounts() {
        val populated = (1L..20L).map { n -> row(firstTextMs = if (n == 4L) null else n, totalMs = n * 10) }
        val stats = aggregate(*populated.reversed().toTypedArray()).single()
        assertEquals(RequestLatencyPercentiles(19, 11, 20), stats.firstText)
        assertEquals(RequestLatencyPercentiles(20, 105, 190), stats.total)
        assertEquals(20, stats.completed)
        assertEquals(0, stats.failed)
        assertNull(stats.retry)
    }

    @Test fun nonterminalAndCancelledRowsDoNotLookLikeSuccessfulRequestsOrFailures() {
        val stats = aggregate(
            row(status = AgentMetricStatus.RUNNING, attempt = 2, firstTextMs = 1, totalMs = 2),
            row(status = AgentMetricStatus.CANCELLED, attempt = 2, totalMs = 600),
            row(status = AgentMetricStatus.INTERRUPTED, attempt = 4, totalMs = 800),
            row(status = AgentMetricStatus.LEGACY, totalMs = 900),
            row(status = AgentMetricStatus.FAILED, firstTextMs = 5, totalMs = 1_000),
            row(firstTextMs = 30, totalMs = 40),
        ).single()
        assertEquals(2, stats.completed)
        assertEquals(1, stats.failed)
        assertEquals(RequestLatencyPercentiles(1, 30, 30), stats.firstText)
        assertEquals(RequestLatencyPercentiles(1, 40, 40), stats.total)
        assertNull(stats.retry)
    }

    @Test fun missingAndInvalidSamplesStayMissingWhileRecordedZeroIsAValue() {
        assertTrue(aggregate().isEmpty())
        assertTrue(aggregate(row(providerId = ""), row(modelId = "")).isEmpty())
        val untimed = aggregate(row(), row(firstTextMs = -1), row(totalMs = -1)).single()
        assertNull(untimed.firstText)
        assertNull(untimed.total)
        val zero = aggregate(row(firstTextMs = 0, totalMs = 0), row(firstTextMs = 21, totalMs = 20)).single()
        assertEquals(RequestLatencyPercentiles(1, 0, 0), zero.firstText)
        assertEquals(RequestLatencyPercentiles(2, 10, 20), zero.total)
    }

    @Test fun retryAttemptsAreAttributedToTheirOwnModelRegardlessOfParentRun() {
        val stats = aggregate(
            row(status = AgentMetricStatus.FAILED, failureCode = "server_5xx"),
            row(status = AgentMetricStatus.FAILED, attempt = 2, failureCode = "server_5xx"),
            row(providerId = "fallback-provider", attempt = 3, name = "Older"),
            row(providerId = "fallback-provider", attempt = 2, name = "Newer", startedAt = 2,
                status = AgentMetricStatus.FAILED, failureCode = "run_failed", httpCode = 503),
            row(providerId = "fallback-provider", status = AgentMetricStatus.FAILED, failureCode = "run_failed", httpCode = 200),
            row(providerId = "fallback-provider", modelId = "second-model", name = "Newer", totalMs = 5),
        ).associateBy { it.key }
        val primary = stats.getValue(AgentCandidateReliabilityKey("provider", "model"))
        val fallback = stats.getValue(AgentCandidateReliabilityKey("fallback-provider", "model"))
        val second = stats.getValue(AgentCandidateReliabilityKey("fallback-provider", "second-model"))
        assertEquals(RecordedRetryOutcomes(0, 1), primary.retry)
        assertEquals(listOf(RequestFailureCount("server_5xx", 2)), primary.failureReasons)
        assertEquals("Newer", fallback.name)
        assertEquals(RecordedRetryOutcomes(1, 1), fallback.retry)
        assertEquals(2, fallback.retry?.completed)
        assertEquals(listOf(RequestFailureCount(null, 1), RequestFailureCount("HTTP 503", 1)), fallback.failureReasons)
        assertEquals(RequestLatencyPercentiles(1, 5, 5), second.total)
        assertNull(second.retry)
    }

    private fun aggregate(vararg rows: ModelRequestSample) = AgentModelRequestStatistics.aggregate(rows.asSequence())

    private fun row(
        providerId: String = "provider", modelId: String = "model", name: String = "Model", startedAt: Long = 1,
        status: String = AgentMetricStatus.SUCCEEDED, attempt: Int = 1, firstTextMs: Long? = null, totalMs: Long? = null,
        failureCode: String = "", httpCode: Int? = null,
    ) = ModelRequestSample("run", providerId, modelId, name, startedAt, status, attempt, firstTextMs, totalMs, failureCode, httpCode)
}
