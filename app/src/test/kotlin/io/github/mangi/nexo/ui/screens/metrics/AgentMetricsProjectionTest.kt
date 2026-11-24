package io.github.mangi.nexo.ui.screens.metrics

import io.github.zhh_lgtm.nexo.metrics.AgentMetricStatus
import io.github.zhh_lgtm.nexo.metrics.AgentRunMetrics
import io.github.zhh_lgtm.nexo.metrics.MetricModel
import io.github.zhh_lgtm.nexo.metrics.MetricOverview
import io.github.zhh_lgtm.nexo.metrics.MetricRun
import io.github.mangi.nexo.agent.runtime.*
import io.github.mangi.nexo.data.model.CustomProviderSetting
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class AgentMetricsProjectionTest {
    @Test fun allConfiguredStationsAreSelectableWithoutAnyRunHistory() {
        val stations = (1..6).map {
            CustomProviderSetting("station-$it", "Station", "https://station-$it.example/v1", apiKey = "test-only",
                sortOrder = it, isEnabled = it != 1)
        }
        val configured = configuredRelayStations(stations + stations.first().copy(id = "missing-key", apiKey = ""))
        assertEquals(listOf("station-2", "station-3", "station-4", "station-5", "station-6", "station-1"), configured.map { it.id })
    }

    @Test fun providerProjectionUsesItsLedgerWithoutLeakingAnotherProvidersUsage() {
        val today = LocalDate.of(2026, 11, 21)
        val now = today.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val record = MetricRun("run", "run", "", "legacy", "", "", "", "", "",
            now, now, now, 0, AgentMetricStatus.SUCCEEDED, 0, 0, AgentRunMetrics(inputTokens = 30))
        val a = MetricModel("run", 0, "station-a", "shared-model", "Shared", AgentRunMetrics(inputTokens = 10))
        val b = a.copy(index = 1, providerId = "station-b", metrics = AgentRunMetrics(inputTokens = 20))
        val ledger = listOf(MetricOverview(record, listOf(a, b), emptyList()))
        val filters = MetricScreenFilters(null, null, "station-b", null, 0, today)
        val result = projectMetricScreen(ledger, filters)
        assertEquals(listOf("station-a", "station-b"), result.providers)
        assertEquals(listOf(record), result.filtered)
        assertEquals(listOf(b), result.modelsByRun.getValue("run"))
        assertEquals(listOf(b.metrics), result.usages)
        assertNull(result.approvalUsages)
        assertTrue(projectMetricScreen(ledger, filters.copy(provider = "station-c")).filtered.isEmpty())
        assertTrue(projectMetricScreen(ledger, filters.copy(today = today.plusDays(1))).filtered.isEmpty())
    }
}
