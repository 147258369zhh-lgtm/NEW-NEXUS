package io.github.mangi.nexo.agent.model

import java.io.ByteArrayInputStream
import java.util.Base64
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class VertexGenerateContentInlineMediaTest {
    @Test
    fun extractsInlineImageDataFromVertexSseParts() {
        val sampleBytes = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
        val encoded = Base64.getEncoder().encodeToString(sampleBytes)
        val sse = """
            data: {"candidates":[{"content":{"parts":[{"text":"Generated:"},{"inlineData":{"mimeType":"image/png","data":"$encoded"}}]},"finishReason":"STOP"}]}

            data: [DONE]
        """.trimIndent() + "\n"

        val stream = VertexGenerateContentStream(onEvent = {})
        val message = stream.read(ByteArrayInputStream(sse.toByteArray(Charsets.UTF_8))) {}

        assertTrue(ProviderMediaOutput.hasFiles(message))
        val decoded = ProviderMediaOutput.decodeFiles(message)
        assertEquals(1, decoded.size)
        assertEquals("image/png", decoded.single().suppliedMime)
        assertArrayEquals(sampleBytes, decoded.single().bytes)
    }
}
