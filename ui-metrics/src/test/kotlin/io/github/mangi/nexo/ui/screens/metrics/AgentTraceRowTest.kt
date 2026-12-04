package io.github.mangi.nexo.ui.screens.metrics

import io.github.zhh_lgtm.nexo.metrics.MetricTrace
import org.junit.Assert.assertEquals
import org.junit.Test

class AgentTraceRowTest {
    @Test fun summaryPreservesExistingRoundLabelAndStatusOrder() {
        assertEquals("第 2 轮 · get_weather · 成功", metricTraceSummary(MetricTrace("run", 3, 1200, "tool", 2, "get_weather", true)))
    }

    @Test fun summaryOmitsBlankOptionalFields() {
        assertEquals("失败", metricTraceSummary(MetricTrace("run", 4, 3000, "failed", null, "  ", false)))
    }
}
