package io.github.zhh_lgtm.nexo.run

import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ParallelToolBatchTest {
    @Test
    fun laterCallCanFinishFirstWhileSettledReceiptsStayInModelOrder() {
        val laterFinished = CountDownLatch(1)
        val finished = java.util.concurrent.CopyOnWriteArrayList<String>()
        val settled = mutableListOf<String>()
        val calls = listOf("first", "second")
        val returned = ParallelToolBatch.execute(
            calls,
            onFinished = { value ->
                finished += value
                if (value == "second") laterFinished.countDown()
            },
            onSettled = settled::add,
        ) { value ->
            if (value == "first") assertTrue(laterFinished.await(5, TimeUnit.SECONDS))
            value
        }
        assertEquals(calls.reversed(), finished)
        assertEquals(calls, returned)
        assertEquals(calls, settled)
    }

    @Test
    fun aFailedFinishEventRetainsAnAlreadyExecutedCall() {
        val finished = CountDownLatch(1)
        val settled = mutableListOf<String>()
        val failure = assertThrows(IllegalStateException::class.java) {
            ParallelToolBatch.execute(
                listOf("first", "second"),
                onFinished = { value ->
                    if (value == "first") error("event sink failed")
                    finished.countDown()
                },
                onSettled = settled::add,
            ) { value ->
                if (value == "first") assertTrue(finished.await(5, TimeUnit.SECONDS))
                value
            }
        }
        assertTrue(generateSequence<Throwable>(failure) { it.cause }.any { it.message == "event sink failed" })
        assertEquals(listOf("first", "second"), settled)
    }
}
