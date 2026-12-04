package io.github.mangi.nexo.agent.model

import com.sun.net.httpserver.HttpServer
import io.github.mangi.nexo.agent.approval.IndependentApprovalReviewer
import io.github.mangi.nexo.agent.runtime.AgentRunController
import java.net.InetSocketAddress
import java.util.concurrent.atomic.AtomicInteger
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class OnDeviceProviderBoundaryTest {
    @Test fun scopedSalaryRequestNeverReachesModelFallbackOrReviewerTransport() {
        val received = AtomicInteger()
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { exchange ->
            exchange.requestBody.use { it.readBytes() }
            received.incrementAndGet()
            val body = ("data: " + """{"choices":[{"delta":{"content":"OK"},"finish_reason":"stop"}]}""" +
                "\n\ndata: [DONE]\n\n").toByteArray()
            exchange.responseHeaders.add("Content-Type", "text/event-stream")
            exchange.sendResponseHeaders(200, body.size.toLong())
            exchange.responseBody.use { it.write(body) }
        }
        server.start()
        try {
            val config = AgentModelClient.ModelConfig(baseUrl = "http://127.0.0.1:${server.address.port}",
                apiKey = "fixture", model = "fixture", systemPrompt = "")
            val provider = BudgetedAgentProvider.wrap(OpenAiChatCompletionsProvider)
            val messages = JSONArray().put(AgentConversationCodec.userTextMessage("虚构工资表，甲 100，乙 200"))
            val request = ProviderRequest(config, messages, JSONArray())
            val parent = AgentRunController()
            val child = AgentRunController(parent)
            assertTrue(parent.steer("只在本机处理"))
            for (purpose in ProviderRequestPurpose.entries) {
                val blocked = assertThrows(AgentModelFailure::class.java) {
                    provider.complete(request.copy(purpose = purpose), child)
                }
                assertEquals("ON_DEVICE_MODEL_REQUIRED", blocked.code)
                assertFalse(blocked.retryable)
            }
            parent.dataBoundary.recordResult("get_clipboard", "fixture private result", sensitive = true)
            assertEquals("ask_user", IndependentApprovalReviewer.review(
                config, JSONObject().put("task", messages), parent,
            ).decision)
            assertEquals(0, received.get())
            for (tool in listOf("get_clipboard", "read_file", "browser_use")) {
                val sensitive = AgentRunController()
                sensitive.dataBoundary.recordResult(tool, "fixture", false, hasImage = tool == "browser_use")
                for (purpose in ProviderRequestPurpose.entries) {
                    val blocked = assertThrows(AgentModelFailure::class.java) {
                        provider.complete(request.copy(purpose = purpose), sensitive)
                    }
                    assertEquals("SENSITIVE_RESULT_REQUIRES_LOCAL_MODEL", blocked.code)
                }
            }
            assertEquals(0, received.get())
            val historyController = AgentRunController()
            val historicalLocation = AgentModelClient.ConversationMessage(
                role = "assistant", content = "fixture summary",
                dataOrigins = setOf(io.github.mangi.nexo.agent.runtime.RunDataBoundary.Origin.SENSITIVE_RESULT.name),
            )
            val historyFailure = assertThrows(AgentModelExecutionException::class.java) {
                AgentModelClient.complete(
                    config = config, prompt = "follow-up", history = listOf(historicalLocation),
                    provider = provider, runController = historyController,
                    toolExecutor = AgentModelClient.ToolExecutor { error("unexpected tool") },
                )
            }
            assertEquals("SENSITIVE_RESULT_REQUIRES_LOCAL_MODEL", (historyFailure.cause as? AgentModelFailure)?.code)
            assertEquals(0, received.get())
            val response = provider.complete(request, AgentRunController())
            assertEquals("OK", response.assistantMessage.getString("content"))
            assertEquals(1, received.get())
        } finally {
            server.stop(0)
        }
    }

    @Test fun untrustedProviderCannotImpersonateEmbeddedEngineToCountTokens() {
        var estimates = 0
        val pretender = object : AgentProviderClient by LlamaCppAgentProvider {
            override fun estimateInputTokens(request: ProviderRequest, runController: AgentRunController): Int {
                estimates++
                return 21
            }
        }
        val config = AgentModelClient.ModelConfig(providerId = "nexo-local-model-runtime-gguf",
            baseUrl = "http://127.0.0.1", apiKey = "", model = "fixture", systemPrompt = "")
        val request = ProviderRequest(config, JSONArray(), JSONArray())
        val guarded = BudgetedAgentProvider.wrap(pretender)
        val parent = AgentRunController()
        val child = AgentRunController(parent)
        assertEquals(21, guarded.estimateInputTokens(request, child))
        parent.dataBoundary.recordResult("fixture", "private fixture", sensitive = true)
        assertNull(guarded.estimateInputTokens(request, child))
        assertEquals(1, estimates)
        parent.requireOnDeviceProcessing()
        assertNull(guarded.estimateInputTokens(request, child))
        assertEquals(1, estimates)
        assertEquals("ON_DEVICE_MODEL_REQUIRED", assertThrows(AgentModelFailure::class.java) {
            guarded.complete(request, child)
        }.code)
    }
}
