package io.github.zhh_lgtm.nexo.metrics

import java.io.ByteArrayOutputStream
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RunMetricsDocumentTest {
    @Test fun diagnosticsPreserveKnownZeroUnknownUsageAndFrozenPrice() = runBlocking {
        val usage = AgentRunMetrics(rounds = 1, inputTokens = 10, outputTokens = 0,
            uncachedInputTokens = 10, billableOutputTokens = 0, cacheReadTokens = 0,
            cacheWriteTokens = 0, billingReportedRounds = 1)
        val price = AgentTokenPrice.create("USD", "2", "8", now = 100, revision = "captured")
        val run = MetricRun("record", "run", "owner", "agent_ui", "chat", "chat", "", "", "",
            100, 150, 150, 50, AgentMetricStatus.SUCCEEDED, 2, 0, usage)
        val model = MetricModel("record", 0, "provider", "model", "Model", usage, price, true)
        val trace = MetricTrace("record", 4, 50, "complete", 1, "", true)
        val output = ByteArrayOutputStream()
        RunMetricsDocument.writeDocument(output, listOf(MetricDetail(run, listOf(trace), listOf(model))), 1)

        val document = JSONObject(output.toString(Charsets.UTF_8.name()))
        assertEquals("nexo_run_diagnostics", document.getString("type"))
        assertEquals(3, document.getInt("version"))
        assertEquals(1, document.getInt("missing_runs"))
        val exported = document.getJSONArray("runs").getJSONObject(0)
        assertEquals(0L, exported.getJSONObject("usage").getLong("output_tokens"))
        assertTrue(exported.getJSONObject("usage").isNull("reasoning_tokens"))
        assertEquals("captured", exported.getJSONArray("models").getJSONObject(0)
            .getJSONObject("price").getString("revision"))
        assertEquals("0.00002", exported.getJSONObject("token_cost").getJSONArray("currencies")
            .getJSONObject(0).getString("known_amount"))
    }
}
