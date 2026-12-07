package io.github.mangi.nexo.agent.model

import java.util.concurrent.CancellationException
import okhttp3.Call
import okhttp3.Headers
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
class GeminiInteractionsClientTest {
    @Test
    fun capsThePreparedRequestAndUsesNativeAuthenticationAndPrivacyFields() {
        lateinit var request: Request
        val client = stub { chain -> request = chain.request() }
        var releases = 0
        val events = mutableListOf<ProviderEvent>()
        val result = GeminiInteractionsClient.complete(
            baseUrl = "https://gemini.example.test/v1beta/",
            apiKey = "fixture-key",
            additionalHeaders = Headers.Builder()
                .add("x-goog-api-key", "custom-key")
                .add("Authorization", "Bearer custom")
                .add("Accept", "application/json")
                .add("Content-Type", "text/plain")
                .add("X-Trace", "fixture")
                .build(),
            options = GeminiInteractionsRequestOptions(
                model = "models/gemini-fixture",
                extraBodyJson = """{"store":true,"background":true,"generation_config":{"max_output_tokens":500}}""",
            ),
            messages = JSONArray().put(JSONObject().put("role", "user").put("content", "Question")),
            tools = JSONArray(),
            budgetCeiling = 256,
            contextCeiling = 128,
            clientForEndpoint = { endpoint ->
                assertEquals("https://gemini.example.test/v1beta/interactions", endpoint)
                client
            },
            registerCancellation = { AutoCloseable { releases++ } },
            checkActive = {},
            onEvent = events::add,
        )
        val body = JSONObject(Buffer().apply { checkNotNull(request.body).writeTo(this) }.readUtf8())
        assertEquals("gemini-fixture", body.getString("model"))
        assertEquals(128, body.getJSONObject("generation_config").getInt("max_output_tokens"))
        assertTrue(body.getBoolean("stream"))
        assertFalse(body.getBoolean("store"))
        assertFalse(body.has("background"))
        assertEquals(listOf("fixture-key"), request.headers.values("x-goog-api-key"))
        assertEquals(null, request.header("Authorization"))
        assertEquals("text/event-stream", request.header("Accept"))
        assertEquals("application/json; charset=utf-8", request.header("Content-Type"))
        assertEquals("fixture", request.header("X-Trace"))
        assertEquals("Answer", result.assistantMessage.getString("content"))
        assertEquals(ProviderEvent.Completed("stop"), events.last())
        assertEquals(1, releases)
    }

    @Test
    fun cancellingAfterHeadersCancelsTheCallAndReleasesItsBindingOnce() {
        lateinit var call: Call
        val client = stub { chain -> call = chain.call() }
        var cancelled = false
        var releases = 0
        lateinit var cancelCall: () -> Unit
        val events = mutableListOf<ProviderEvent>()
        assertThrows(CancellationException::class.java) {
            GeminiInteractionsClient.complete(
                baseUrl = "https://gemini.example.test/v1beta",
                apiKey = "fixture-key",
                additionalHeaders = Headers.Builder().build(),
                options = GeminiInteractionsRequestOptions(model = "gemini-fixture"),
                messages = JSONArray(),
                tools = JSONArray(),
                budgetCeiling = null,
                contextCeiling = null,
                clientForEndpoint = { client },
                registerCancellation = { cancel ->
                    cancelCall = cancel
                    AutoCloseable { releases++ }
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
        assertTrue(call.isCanceled())
        assertEquals(1, releases)
        assertEquals(listOf(ProviderEvent.RequestStarted, ProviderEvent.ResponseHeaders(200)), events)
    }

    @Test
    fun developerMapsToSystemInstructionAndTrailingPrefillEmitsModelOutputStep() {
        val messages = JSONArray()
            .put(JSONObject().put("role", "system").put("content", "System rule"))
            .put(JSONObject().put("role", "developer").put("content", "Developer rule"))
            .put(JSONObject().put("role", "user").put("content", "Question"))
            .put(JSONObject().put("role", "assistant").put("content", "Prefill text").put("_nexo_prompt_injection", true))
        val body = GeminiInteractionsRequest.build(
            options = GeminiInteractionsRequestOptions(model = "gemini-fixture"),
            messages = messages,
            tools = JSONArray(),
        )
        assertTrue(body.getString("system_instruction").contains("Developer rule"))
        val input = body.getJSONArray("input")
        assertEquals(2, input.length())
        assertEquals("user_input", input.getJSONObject(0).getString("type"))
        val prefill = input.getJSONObject(1)
        assertEquals("model_output", prefill.getString("type"))
        assertEquals("model", prefill.getString("role"))
        assertEquals("Prefill text", prefill.getJSONArray("content").getJSONObject(0).getString("text"))
        assertFalse(input.toString().contains("历史对话文本记录"))
    }

    private fun stub(observe: (okhttp3.Interceptor.Chain) -> Unit): OkHttpClient = OkHttpClient.Builder()
        .addInterceptor { chain ->
            observe(chain)
            val frames = listOf(
                """{"event_type":"step.start","index":0,"step":{"type":"model_output","content":[{"type":"text","text":"Answer"}]}}""",
                """{"event_type":"step.stop","index":0}""",
                """{"event_type":"interaction.completed","interaction":{"status":"completed"}}""",
            )
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).message("OK").code(200)
                .body(frames.joinToString("") { "data: $it\n\n" }.toResponseBody()).build()
        }.build()
}
