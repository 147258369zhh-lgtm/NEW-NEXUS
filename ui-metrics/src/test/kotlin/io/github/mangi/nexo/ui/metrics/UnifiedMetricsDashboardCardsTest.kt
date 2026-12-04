package io.github.mangi.nexo.ui.metrics

import io.github.zhh_lgtm.nexo.metrics.AgentCandidateReliabilityKey
import io.github.zhh_lgtm.nexo.metrics.AgentMetricStatus
import io.github.zhh_lgtm.nexo.metrics.AgentRunMetrics
import io.github.zhh_lgtm.nexo.metrics.MetricModel
import io.github.zhh_lgtm.nexo.metrics.MetricRun
import io.github.zhh_lgtm.nexo.metrics.ModelRequestStatistics
import io.github.zhh_lgtm.nexo.metrics.RequestFailureCount
import io.github.zhh_lgtm.nexo.metrics.RequestLatencyPercentiles
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

class UnifiedMetricsDashboardCardsTest {
    @Test
    fun aggregatesKpiFailuresAndModelEfficiency() {
        val runs = listOf(
            MetricRun(
                recordId = "r1", runId = "r1", ownerSession = "", source = "chat", operation = "chat",
                conversationId = "c1", roomId = "", taskId = "", projectId = "",
                startedAt = 100L, updatedAt = 200L, completedAt = 200L, durationMs = 1500L,
                status = AgentMetricStatus.SUCCEEDED, revision = 1L, omittedTraceSteps = 0L,
                metrics = AgentRunMetrics(
                    rounds = 1, toolCalls = 4, succeededTools = 4,
                    uncachedInputTokens = 600, cacheReadTokens = 400, outputTokens = 200,
                ),
            ),
            MetricRun(
                recordId = "r2", runId = "r2", ownerSession = "", source = "chat", operation = "chat",
                conversationId = "c1", roomId = "", taskId = "", projectId = "",
                startedAt = 300L, updatedAt = 500L, completedAt = 500L, durationMs = 2500L,
                status = AgentMetricStatus.FAILED, revision = 1L, omittedTraceSteps = 0L,
                metrics = AgentRunMetrics(
                    rounds = 1, toolCalls = 2, failedTools = 1,
                    inputTokens = 500, outputTokens = 100,
                ),
            ),
        )
        val kpi = buildUnifiedKpiSummary(runs, runs.map { it.metrics })
        assertEquals(2, kpi.totalRuns)
        assertEquals(1, kpi.succeededRuns)
        assertEquals(1, kpi.failedRuns)
        assertEquals(50.0f, kpi.successRatePercent!!, 0.1f)
        assertEquals(1800L, kpi.totalTokens)
        assertEquals(2000L, kpi.avgDurationMs)
        assertNotNull(kpi.cacheHitPercent)

        val reqStats = listOf(
            ModelRequestStatistics(
                key = AgentCandidateReliabilityKey("p1", "m1"),
                name = "Gemini Pro",
                completed = 5,
                failed = 2,
                firstText = RequestLatencyPercentiles(3, 420L, 900L),
                total = RequestLatencyPercentiles(3, 1800L, 3200L),
                failureReasons = listOf(
                    RequestFailureCount("HTTP 429", 2),
                ),
                retry = null,
            ),
        )
        val failures = aggregateFailureAttributions(reqStats)
        assertEquals(1, failures.size)
        assertEquals("HTTP 429", failures.first().reason)
        assertEquals(100f, failures.first().sharePercent, 0.1f)

        val modelRows = aggregateModelEfficiency(
            models = listOf(
                MetricModel("r1", 0, "p1", "m1", "Gemini Pro", runs[0].metrics),
            ),
            requestStats = reqStats,
        )
        assertEquals(1, modelRows.size)
        assertEquals(420L, modelRows.first().avgFirstTextMs)
    }
}
