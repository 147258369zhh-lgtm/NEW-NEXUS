package io.github.mangi.nexo.agent.model

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class GeminiInteractionsStreamTest {
    @Test
    fun onlyInlineMediaYieldsFileBytesAndUsageSurvivesCompletion() {
        val frames = listOf(
            """{"event_type":"step.start","index":0,"step":{"type":"model_output","content":[{"type":"text","text":"result"},{"type":"image","mime_type":"image/png","data":"AQID","filename":"sample.png"},{"type":"image","url":"https://example.invalid/image"},{"type":"image","url":"file:///private/path"}]}}""",
            """{"event_type":"step.stop","index":0}""",
            """{"event_type":"interaction.completed","interaction":{"status":"completed","usage":{"total_input_tokens":10,"total_output_tokens":7,"total_tool_use_tokens":2}}}""",
        )
        val events = mutableListOf<ProviderEvent>()
        val stream = frames.joinToString("") { "data: $it\n\n" }.byteInputStream()
        val assistant = GeminiInteractionsStream(events::add).read(stream) {}
        assertEquals("result\n\nhttps://example.invalid/image", assistant.getString("content"))
        val usage = events.filterIsInstance<ProviderEvent.Usage>().single().usage
        assertEquals(10, usage.inputTokens)
        assertEquals(7, usage.outputTokens)
        assertEquals(2, usage.toolUseTokens)
        assertTrue(ProviderMediaOutput.hasFiles(assistant))
        val file = ProviderMediaOutput.decodeFiles(assistant).single()
        assertEquals("sample.png", file.suppliedName)
        assertEquals("image/png", file.suppliedMime)
        assertArrayEquals(byteArrayOf(1, 2, 3), file.bytes)
        assertFalse(ProviderMediaOutput.hasFiles(assistant))
    }
}
