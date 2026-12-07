package io.github.mangi.nexo.agent.model

import java.util.concurrent.CancellationException
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AnthropicMessagesClientTest {
    @Test
    fun preservesHttpHeadersAppliesTheCapAfterModelPolicyAndEmitsOrderedEvents() {
        lateinit var sent: Request
        var selectedEndpoint: String? = null
        var released = 0
        val events = mutableListOf<ProviderEvent>()
        val client = stub(200, reply(
            """{"type":"message_start","message":{"usage":{"input_tokens":7,"cache_read_input_tokens":2}}}""",
            """{"type":"content_block_start","index":0,"content_block":{"type":"text","text":"Answer"}}""",
            """{"type":"content_block_stop","index":0}""",
            """{"type":"message_delta","delta":{"stop_reason":"end_turn"},"usage":{"output_tokens":3}}""",
            """{"type":"message_stop"}""",
        )) { sent = it.request() }
        val response = call(
            client = client,
            configure = { body -> body.put("max_tokens", 8192) },
            cap = 2048,
            chooseClient = { endpoint -> selectedEndpoint = endpoint; client },
            registerCancellation = { AutoCloseable { released++ } },
            onEvent = events::add,
        )

        val body = JSONObject(Buffer().also { sent.body!!.writeTo(it) }.readUtf8())
        assertEquals("https://relay.example.test/v1/messages", selectedEndpoint)
        assertEquals(listOf("fixture-key"), sent.headers.values("x-api-key"))
        assertEquals("2023-06-01", sent.header("anthropic-version"))
        assertEquals("application/json; charset=utf-8", sent.header("Content-Type"))
        assertEquals("text/event-stream", sent.header("Accept"))
        assertEquals("fixture", sent.header("X-Trace"))
        assertEquals(2048, body.getInt("max_tokens"))
        assertEquals("question", body.getJSONArray("messages").getJSONObject(0).getJSONArray("content").getJSONObject(0).getString("text"))
        assertEquals("Answer", response.assistantMessage.getString("content"))
        assertEquals(AssistantStopReason.END_TURN, response.stopReason)
        val usage = events.filterIsInstance<ProviderEvent.Usage>()
        assertEquals(listOf(9, 9), usage.map { it.contextInputTokens })
        assertEquals(3, usage.last().usage.outputTokens)
        assertEquals(listOf(
            ProviderEvent.RequestStarted, ProviderEvent.ResponseHeaders(200), usage.first(),
            ProviderEvent.BlockStart(AssistantBlockKind.TEXT, 0),
            ProviderEvent.BlockDelta(AssistantBlockKind.TEXT, 0, "Answer"),
            ProviderEvent.BlockEnd(AssistantBlockKind.TEXT, 0, content = "Answer"),
            usage.last(), ProviderEvent.Completed("end_turn"),
        ), events)
        assertEquals(1, released)
    }

    @Test
    fun reportsExplicitAdaptiveRejectionWithoutReplayingThePost() {
        var calls = 0
        val client = stub(400, """{"error":{"type":"invalid_request_error","message":"Requires adaptive thinking; use thinking.type=adaptive and output_config.effort"}}""") { calls++ }
        val events = mutableListOf<ProviderEvent>()
        val failure = assertThrows(AgentModelFailure::class.java) {
            call(client, configure = { body ->
                body.put("thinking", JSONObject().put("type", "enabled").put("budget_tokens", 4096))
            }, onEvent = events::add)
        }
        assertEquals(AnthropicAdaptiveRetry.FAILURE_CODE, failure.code)
        assertTrue(failure.retryable)
        assertEquals(1, calls)
        assertEquals(listOf(ProviderEvent.RequestStarted, ProviderEvent.ResponseHeaders(400)), events)
    }

    @Test
    fun preservesRateLimitMetadataAndReleasesTheCall() {
        var released = 0
        val client = stub(429, """{"error":{"type":"rate_limit_error"}}""", retryAfter = "3")
        val failure = assertThrows(AgentModelFailure::class.java) {
            call(client, registerCancellation = { AutoCloseable { released++ } })
        }
        assertEquals("HTTP_429", failure.code)
        assertTrue(failure.retryable)
        assertEquals(3_000L, failure.retryAfterMs)
        assertEquals(1, released)
    }

    @Test
    fun cancellationAfterHeadersClosesTheBindingWithoutReadingOrCompleting() {
        lateinit var activeCall: Call
        lateinit var cancelCall: () -> Unit
        var cancelled = false
        var released = 0
        val events = mutableListOf<ProviderEvent>()
        val client = stub(200, "invalid stream") { activeCall = it.call() }
        assertThrows(CancellationException::class.java) {
            call(
                client,
                registerCancellation = { callback ->
                    cancelCall = callback
                    AutoCloseable { released++ }
                },
                checkActive = { if (cancelled) throw CancellationException("cancelled") },
                onEvent = { event ->
                    events += event
                    if (event is ProviderEvent.ResponseHeaders) {
                        cancelled = true
                        cancelCall()
                    }
                },
            )
        }
        assertTrue(activeCall.isCanceled())
        assertEquals(1, released)
        assertEquals(listOf(ProviderEvent.RequestStarted, ProviderEvent.ResponseHeaders(200)), events)
        assertFalse(events.any { it is ProviderEvent.Completed })
    }

    @Test
    fun requestBuilderGuaranteesLeadingUserRoleWhenHistoryStartsWithAssistant() {
        val messages = JSONArray()
            .put(JSONObject().put("role", "system").put("content", "System rule"))
            .put(JSONObject().put("role", "assistant").put("content", "Compacted summary"))
            .put(JSONObject().put("role", "user").put("content", "Next question"))
        val body = AnthropicMessagesRequest.build(
            options = AnthropicMessagesRequestOptions("claude-opus-5-5"),
            messages = messages,
            tools = JSONArray(),
        )
        val builtMessages = body.getJSONArray("messages")
        assertTrue(builtMessages.length() >= 3)
        assertEquals("user", builtMessages.getJSONObject(0).getString("role"))
        assertEquals("assistant", builtMessages.getJSONObject(1).getString("role"))
        assertEquals("user", builtMessages.getJSONObject(2).getString("role"))
    }

    @Test
    fun developerMapsToSystemAndTrailingPrefillNeverReceivesCacheControl() {
        val messages = JSONArray()
            .put(JSONObject().put("role", "system").put("content", "System rule"))
            .put(JSONObject().put("role", "developer").put("content", "Developer rule"))
            .put(JSONObject().put("role", "user").put("content", "Question"))
            .put(JSONObject().put("role", "assistant").put("content", "Prefill start").put("_nexo_prompt_injection", true))
        val body = AnthropicMessagesRequest.build(
            options = AnthropicMessagesRequestOptions("claude-opus-5-5"),
            messages = messages,
            tools = JSONArray(),
        )
        val systemText = body.getJSONArray("system").getJSONObject(0).getString("text")
        assertTrue(systemText.contains("System rule"))
        assertTrue(systemText.contains("Developer rule"))
        val builtMessages = body.getJSONArray("messages")
        assertEquals(2, builtMessages.length())
        val userTurn = builtMessages.getJSONObject(0)
        val prefillTurn = builtMessages.getJSONObject(1)
        assertEquals("assistant", prefillTurn.getString("role"))
        assertFalse(prefillTurn.has("_nexo_prefill_message"))
        assertFalse(prefillTurn.getJSONArray("content").getJSONObject(0).has("cache_control"))
        assertTrue(userTurn.getJSONArray("content").getJSONObject(0).has("cache_control"))
    }

    private fun call(
        client: OkHttpClient,
        configure: (JSONObject) -> Unit = {},
        cap: Int? = null,
        chooseClient: (String) -> OkHttpClient = { client },
        registerCancellation: (() -> Unit) -> AutoCloseable = { AutoCloseable {} },
        checkActive: () -> Unit = {},
        onEvent: (ProviderEvent) -> Unit = {},
    ) = AnthropicMessagesClient.complete(
        config = AnthropicMessagesCallConfig(
            "https://relay.example.test/", "fixture-key", "2023-06-01",
            AnthropicMessagesRequestOptions("claude-opus-5-5", configure),
        ),
        messages = JSONArray().put(JSONObject().put("role", "user").put("content", "question")),
        tools = JSONArray(),
        budgetCeiling = cap,
        contextCeiling = null,
        configureHeaders = { it.set("X-Trace", "fixture") },
        clientForEndpoint = chooseClient,
        registerCancellation = registerCancellation,
        checkActive = checkActive,
        onEvent = onEvent,
    )

    private fun reply(vararg frames: String) = frames.joinToString("") { "data: $it\n\n" }

    private fun stub(
        code: Int,
        responseBody: String,
        retryAfter: String? = null,
        observe: (okhttp3.Interceptor.Chain) -> Unit = {},
    ) = OkHttpClient.Builder().addInterceptor { chain ->
        observe(chain)
        Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).message("fixture").code(code)
            .apply { retryAfter?.let { addHeader("Retry-After", it) } }
            .body(responseBody.toResponseBody()).build()
    }.build()
}
