package io.github.mangi.nexo.agent.model

import java.io.ByteArrayInputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class ProviderSseReaderTest {
    @Test
    fun framingHandlesCommentsMultilineDataAndFinalFrameWithoutBlankLine() {
        val source = ": keepalive\r\n\r\nevent: delta\r\ndata: 第一行\r\ndata: 第二行\r\n\r\n" +
            "event: done\ndata: 终态"
        val events = mutableListOf<Pair<String, String>>()
        readProviderSse(source.byteInputStream(), {}) { name, data ->
            events += name to data
            true
        }
        assertEquals(listOf("delta" to "第一行\n第二行", "done" to "终态"), events)
    }

    @Test
    fun terminalEventClosesStreamWithoutReadingAgain() {
        val stream = TrackedStream("data: completed\n\n", rejectEofRead = true)
        readProviderSse(stream, {}) { _, data ->
            assertEquals("completed", data)
            false
        }
        assertTrue(stream.closed)
    }

    @Test
    fun cancellationStopsBufferedEventsAndClosesStream() {
        val stream = TrackedStream("data: first\n\ndata: second\n\n")
        var cancelled = false
        val cancellation = java.util.concurrent.CancellationException()
        val received = mutableListOf<String>()
        val failure = runCatching {
            readProviderSse(stream, { if (cancelled) throw cancellation }) { _, data ->
                received += data
                cancelled = true
                true
            }
        }.exceptionOrNull()
        assertSame(cancellation, failure)
        assertEquals(listOf("first"), received)
        assertTrue(stream.closed)
    }

    @Test
    fun consumerFailurePropagatesAndClosesStream() {
        val stream = TrackedStream("data: invalid\n\n")
        val expected = IllegalArgumentException("Invalid fixture")
        val failure = runCatching {
            readProviderSse(stream, {}) { _, _ -> throw expected }
        }.exceptionOrNull()
        assertSame(expected, failure)
        assertTrue(stream.closed)
    }

    @Test
    fun strictFramingIgnoresAnUnterminatedFinalEvent() {
        val stream = TrackedStream("data: complete\n\ndata: partial")
        val received = mutableListOf<String>()
        readProviderSse(stream, {}, dispatchPartialFrameAtEof = false) { _, data ->
            received += data
            true
        }
        assertEquals(listOf("complete"), received)
        assertTrue(stream.closed)
    }

    @Test
    fun cancellationWhileReadingTheFrameDelimiterPreventsDispatch() {
        var cancelled = false
        val cancellation = java.util.concurrent.CancellationException()
        val stream = object : ByteArrayInputStream("data: ready\n\n".toByteArray()) {
            override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
                val count = super.read(buffer, offset, minOf(1, length))
                if (available() == 0) cancelled = true
                return count
            }
        }
        val failure = runCatching {
            readProviderSse(stream, { if (cancelled) throw cancellation }) { _, _ ->
                error("Cancelled event was dispatched")
            }
        }.exceptionOrNull()
        assertSame(cancellation, failure)
    }

    private class TrackedStream(
        content: String,
        private val rejectEofRead: Boolean = false,
    ) : ByteArrayInputStream(content.toByteArray(Charsets.UTF_8)) {
        var closed = false
            private set

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            check(!rejectEofRead || available() > 0) { "Reader waited beyond terminal event" }
            return super.read(buffer, offset, length)
        }

        override fun close() {
            closed = true
            super.close()
        }
    }
}
