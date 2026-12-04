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
        assertTrue(exported.has("root_first_observed_text_elapsed_ms") && exported.isNull("root_first_observed_text_elapsed_ms"))
        assertEquals(0L, exported.getJSONObject("usage").getLong("output_tokens"))
        assertTrue(exported.getJSONObject("usage").isNull("reasoning_tokens"))
        assertEquals("captured", exported.getJSONArray("models").getJSONObject(0)
            .getJSONObject("price").getString("revision"))
        assertEquals("0.00002", exported.getJSONObject("token_cost").getJSONArray("currencies")
            .getJSONObject(0).getString("known_amount"))
    }

    @Test fun firstRootTextIncludesPriorAttemptsAndExcludesChildren() = runBlocking {
        val run = MetricRun("record", "run", "owner", "agent_ui", "chat", "chat", "", "", "", 0, 3000, 3000, 3000,
            AgentMetricStatus.SUCCEEDED, 1, 0, AgentRunMetrics())
        val failed = MetricRequest("record", "root:0", "", 0, "p", "m", "model", 1, 1, 10, 200, 20, 500,
            AgentMetricStatus.FAILED, 503, "unavailable", 150, null, 300, AgentRequestUsage(), null, false)
        val retry = failed.copy(requestId = "root:1", requestOrder = 1, round = 2, attempt = 2, status = AgentMetricStatus.SUCCEEDED,
            httpCode = 200, failureCode = "", startedElapsedMs = 1800, completedElapsedMs = 2800, firstTextMs = 400, totalMs = 1000)
        val child = retry.copy(requestId = "child:0", scopeId = "child", startedElapsedMs = 500, firstTextMs = 10)
        val output = ByteArrayOutputStream()
        RunMetricsDocument.writeDocument(output, listOf(MetricDetail(run, emptyList(), emptyList(), requests = listOf(retry, child, failed))))
        val row = JSONObject(output.toString(Charsets.UTF_8.name())).getJSONArray("runs").getJSONObject(0)
        assertEquals(2200L, row.getLong("root_first_observed_text_elapsed_ms"))
        assertEquals(400L, row.getJSONArray("requests").getJSONObject(2).getLong("first_text_ms"))
    }
}
