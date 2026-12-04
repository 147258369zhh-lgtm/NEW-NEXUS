package io.github.mangi.nexo.agent.model

import io.github.mangi.nexo.data.model.GeminiEndpointMode
import okhttp3.Call
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.json.JSONArray
import org.junit.Assert.assertEquals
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
}
