package io.github.zhh_lgtm.nexo.run

import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RunSubagentGateTest {
    @Test(timeout = 10_000)
    fun cancelledWaiterAndFailedAdmissionDoNotConsumeAPermitOrQueuePosition() = runBlocking {
        val gate = RunSubagentGate(1)
        val holderEntered = CompletableDeferred<Unit>()
        val releaseHolder = CountDownLatch(1)
        val holder = launch(Dispatchers.IO) {
            gate.withPermit({ error("holder queued") }, { error("holder waited") }) {
                holderEntered.complete(Unit)
                assertTrue(releaseHolder.await(5, TimeUnit.SECONDS))
            }
        }
        try {
            holderEntered.await()
            val firstQueued = CompletableDeferred<Int>()
            val first = launch {
                gate.withPermit({ firstQueued.complete(it) }, { error("cancelled waiter admitted") }) {
                    error("cancelled waiter ran")
                }
            }
            assertEquals(1, firstQueued.await())
            first.cancelAndJoin()
            val secondQueued = CompletableDeferred<Int>()
            val second = async {
                runCatching {
                    gate.withPermit(
                        onQueued = { secondQueued.complete(it) },
                        onAdmitted = { error("event sink failed") },
                    ) { error("failed admission ran") }
                }.exceptionOrNull()
            }
            assertEquals(1, secondQueued.await())
            releaseHolder.countDown()
            assertEquals("event sink failed", second.await()?.message)
            gate.withPermit({ error("permit was lost") }, { error("unexpected admission") }) { }
        } finally {
            releaseHolder.countDown()
            holder.join()
        }
    }
}
