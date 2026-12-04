package io.github.mangi.nexo.ui.screens.metrics

import io.github.zhh_lgtm.nexo.metrics.AgentRequestUsage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MetricPresentationFormattingTest {
    @Test fun durationKeepsExistingNullAndUnitBehavior() {
        assertEquals("—", metricDuration(null))
        assertEquals("999 ms", metricDuration(999))
        assertEquals("1.50s", metricDuration(1_500))
    }

    @Test fun outputSpeedUsesBillableTokensAndStreamingWindow() {
        assertEquals("20", requestOutputSpeed(AgentRequestUsage(outputTokens = 100, billableOutputTokens = 120), 1_000, 7_000))
    }

    @Test fun outputSpeedFallsBackToTotalWindowAndRejectsMissingOrZeroData() {
        assertEquals("10", requestOutputSpeed(AgentRequestUsage(outputTokens = 100), null, 10_000))
        assertNull(requestOutputSpeed(AgentRequestUsage(), null, 1_000))
        assertNull(requestOutputSpeed(AgentRequestUsage(outputTokens = 100), null, 0))
    }
}
