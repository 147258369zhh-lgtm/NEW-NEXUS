package io.github.mangi.nexo.agent.tool

import io.github.mangi.nexo.agent.browser.BrowserImage
import io.github.mangi.nexo.agent.browser.BrowserToolResult
import io.github.mangi.nexo.agent.runtime.AgentRunCancelledException
import java.util.concurrent.atomic.AtomicBoolean
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AgentBrowserToolHandlerTest {
    @Test
    fun mapsBrowserImagesAndForwardsCallIdentity() {
        val image = BrowserImage("data:image/png;base64,AA==", "image/png", 2, 1, 2)
        val context = RuntimeEnvironment.getApplication()
        val args = JSONObject().put("action", "get_page_info")
        var received: List<Any?> = emptyList()
        val handler = AgentBrowserToolHandler(
            context = context,
            enabled = { true },
            executeBrowser = { actualContext, actualArgs, runId, callId, _ ->
                received = listOf(actualContext, actualArgs, runId, callId)
                BrowserToolResult("{\"ok\":true}", listOf(image))
            },
            runId = "run-7",
            checkCancellation = {},
        )

        val result = handler.execute(args, "call-9")

        assertEquals(listOf(context, args, "run-7", "call-9"), received)
        assertEquals("{\"ok\":true}", result.content)
        val mapped = result.images.single()
        assertEquals(image.dataUrl, mapped.reference)
        assertEquals(image.mimeType, mapped.mimeType)
        assertEquals(image.bytes, mapped.bytes)
        assertEquals(image.width, mapped.width)
        assertEquals(image.height, mapped.height)
        assertEquals("agent_browser", mapped.source)
        assertTrue(mapped.preserveOriginal)
    }

    @Test
    fun disabledBrowserDoesNotInvokeSession() {
        val invoked = AtomicBoolean(false)
        val handler = AgentBrowserToolHandler(
            context = RuntimeEnvironment.getApplication(),
            enabled = { false },
            executeBrowser = { _, _, _, _, _ ->
                invoked.set(true)
                BrowserToolResult("unexpected")
            },
            runId = "run",
            checkCancellation = {},
        )

        val result = handler.execute(JSONObject(), "call")

        assertEquals("BROWSER_TOOLS_DISABLED", JSONObject(result.content).getString("code"))
        assertFalse(invoked.get())
    }

    @Test
    fun cancellationCallbackIsPassedThroughAndCancellationPropagates() {
        val cancellation = AgentRunCancelledException()
        val handler = AgentBrowserToolHandler(
            context = RuntimeEnvironment.getApplication(),
            enabled = { true },
            executeBrowser = { _, _, _, _, check ->
                check()
                BrowserToolResult("unexpected")
            },
            runId = "run",
            checkCancellation = { throw cancellation },
        )

        val thrown = assertThrows(AgentRunCancelledException::class.java) {
            handler.execute(JSONObject(), "call")
        }

        assertSame(cancellation, thrown)
    }
}
