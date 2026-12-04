package io.github.mangi.nexo.agent.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class VertexGenerateContentStreamTest {
    private val completed = """{"candidates":[{"content":{"parts":[{"text":"hello"}]},"finishReason":"STOP"}],"usageMetadata":{"promptTokenCount":3,"candidatesTokenCount":2,"thoughtsTokenCount":1}}"""

    @Test
    fun completedFrameProjectsTextAndSparseUsage() {
        val events = mutableListOf<ProviderEvent>()
        val response = VertexGenerateContentStream(events::add).read("data: $completed\n\n".byteInputStream()) {}
        assertEquals("hello", response.getString("content"))
        assertEquals("stop", response.getString("finish_reason"))
        assertEquals("hello", events.filterIsInstance<ProviderEvent.BlockEnd>().single().content)
        val usage = events.filterIsInstance<ProviderEvent.Usage>().single().usage
        assertEquals(3, usage.inputTokens)
        assertEquals(3, usage.outputTokens)
        assertEquals(1, usage.reasoningTokens)
    }

    @Test
    fun truncatedFinalFrameCannotCompleteTheResponse() {
        val events = mutableListOf<ProviderEvent>()
        assertThrows(AgentModelFailure::class.java) {
            VertexGenerateContentStream(events::add).read("data: $completed\n".byteInputStream()) {}
        }
        assertEquals(emptyList<ProviderEvent>(), events)
    }
}
