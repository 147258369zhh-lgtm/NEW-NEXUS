package io.github.mangi.nexo.agent.model

import io.github.mangi.nexo.data.model.GeminiEndpointMode
import okhttp3.Call
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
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
import java.util.concurrent.CancellationException

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class VertexGenerateContentClientTest {
    @Test
    fun cancellationWhileReceivingHeadersCancelsTheBoundCallAndReleasesItsBinding() {
        lateinit var activeCall: Call
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            activeCall = chain.call()
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).message("OK").code(200)
                .body("data: [DONE]\n\n".toResponseBody("text/event-stream".toMediaType())).build()
        }.build()
        val events = mutableListOf<ProviderEvent>()
        var cancelled = false
        var releases = 0
        lateinit var cancelCall: () -> Unit
        assertThrows(CancellationException::class.java) {
            VertexGenerateContentClient.complete(
                VertexCallConfig(GeminiEndpointMode.VERTEX_EXPRESS, VertexEndpoint.EXPRESS_BASE,
                    "fixture", "gemini-3-flash-preview", false, null, false),
                JSONArray(), JSONArray(), ProviderRequestPurpose.CHAT, null, null, client,
                registerCancellation = { cancel ->
                    cancelCall = cancel
                    AutoCloseable { releases++ }
                },
                checkActive = { if (cancelled) throw CancellationException("cancelled") },
            ) { event ->
                events += event
                if (event is ProviderEvent.ResponseHeaders) {
                    cancelled = true
                    cancelCall()
                }
            }
        }
        assertTrue(activeCall.isCanceled())
        assertEquals(1, releases)
        assertEquals(listOf(ProviderEvent.RequestStarted, ProviderEvent.ResponseHeaders(200)), events)
    }

    @Test
    fun developerMapsToSystemInstructionAndTrailingPrefillEmitsModelRoleContent() {
        val messages = JSONArray()
            .put(JSONObject().put("role", "system").put("content", "System rule"))
            .put(JSONObject().put("role", "developer").put("content", "Developer rule"))
            .put(JSONObject().put("role", "user").put("content", "Question"))
            .put(JSONObject().put("role", "assistant").put("content", "Prefill text").put("_nexo_prompt_injection", true))
        val body = VertexGenerateContentRequest.build(
            config = VertexCallConfig(
                GeminiEndpointMode.VERTEX_EXPRESS,
                VertexEndpoint.EXPRESS_BASE,
                "fixture",
                "gemini-3-flash-preview",
                false,
                null,
                false,
            ),
            messages = messages,
            tools = JSONArray(),
        )
        val systemText = body.getJSONObject("systemInstruction").getJSONArray("parts").getJSONObject(0).getString("text")
        assertTrue(systemText.contains("Developer rule"))
        val contents = body.getJSONArray("contents")
        assertEquals(2, contents.length())
        assertEquals("user", contents.getJSONObject(0).getString("role"))
        val prefill = contents.getJSONObject(1)
        assertEquals("model", prefill.getString("role"))
        assertEquals("Prefill text", prefill.getJSONArray("parts").getJSONObject(0).getString("text"))
        assertFalse(contents.toString().contains("历史对话文本记录"))
    }
}
