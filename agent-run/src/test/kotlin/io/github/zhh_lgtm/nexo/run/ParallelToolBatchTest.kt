package io.github.zhh_lgtm.nexo.run

import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ParallelToolBatchTest {
    @Test
    fun laterCallCanFinishFirstWhileSettledReceiptsStayInModelOrder() = runBlocking {
        val laterFinished = CompletableDeferred<Unit>()
        val finished = CopyOnWriteArrayList<String>()
        val settled = mutableListOf<String>()
        val calls = listOf("first", "second")
        val returned = ParallelToolBatch.execute(
            calls,
            onFinished = { value ->
                finished += value
                if (value == "second") laterFinished.complete(Unit)
            },
            onSettled = { settled += it },
        ) { value ->
            if (value == "first") withTimeout(5_000L) { laterFinished.await() }
            value
        }
        assertEquals(calls.reversed(), finished)
        assertEquals(calls, returned)
        assertEquals(calls, settled)
    }

    @Test
    fun aFailedFinishEventRetainsAnAlreadyExecutedCall() {
        val finished = CompletableDeferred<Unit>()
        val settled = mutableListOf<String>()
        val failure = assertThrows(IllegalStateException::class.java) {
            runBlocking {
                ParallelToolBatch.execute(
                    listOf("first", "second"),
                    onFinished = { value ->
                        if (value == "first") error("event sink failed")
                        finished.complete(Unit)
                    },
                    onSettled = { settled += it },
                ) { value ->
                    if (value == "first") withTimeout(5_000L) { finished.await() }
                    value
                }
            }
        }
        assertTrue(generateSequence<Throwable>(failure) { it.cause }.any { it.message == "event sink failed" })
        assertEquals(listOf("first", "second"), settled)
    }
}
