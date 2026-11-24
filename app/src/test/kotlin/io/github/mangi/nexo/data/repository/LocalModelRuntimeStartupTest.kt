package io.github.mangi.nexo.data.repository

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class LocalModelRuntimeStartupTest {
    private val starting = LocalModelRuntimeSnapshot("model", LocalModelRuntimeState.STARTING)

    @Test fun preflightErrorAndCancellationSettleAndPropagate() = runBlocking {
        val before = LocalModelRepository.runtime.value
        try {
            val denied = IllegalStateException("memory budget denied")
            val failure = runCatching { LocalModelRepository.trackRuntimeStartup<Unit>(starting) { throw denied } }
            assertSame(denied, failure.exceptionOrNull())
            assertEquals(starting.copy(state = LocalModelRuntimeState.FAILED, message = denied.message.orEmpty()),
                LocalModelRepository.runtime.value)

            val cancelled = CancellationException("cancelled")
            val cancellation = runCatching { LocalModelRepository.trackRuntimeStartup<Unit>(starting) { throw cancelled } }
            assertSame(cancelled, cancellation.exceptionOrNull())
            assertEquals(starting.copy(state = LocalModelRuntimeState.STOPPED), LocalModelRepository.runtime.value)
        } finally {
            LocalModelRepository.publishRuntimeSnapshot(before)
        }
    }

    @Test fun olderAttemptForTheSameModelCannotClearTheNewAttempt() = runBlocking {
        val before = LocalModelRepository.runtime.value
        try {
            val finishOld = CompletableDeferred<Unit>()
            val oldStarted = CompletableDeferred<Unit>()
            val old = async {
                runCatching { LocalModelRepository.trackRuntimeStartup<Unit>(starting) {
                    oldStarted.complete(Unit)
                    finishOld.await()
                    throw CancellationException("older attempt")
                } }
            }
            oldStarted.await()
            LocalModelRepository.trackRuntimeStartup(starting) { current ->
                finishOld.complete(Unit)
                old.await()
                assertEquals(starting, LocalModelRepository.runtime.value)
                current.publish(starting.copy(state = LocalModelRuntimeState.READY))
            }
            assertEquals(starting.copy(state = LocalModelRuntimeState.READY), LocalModelRepository.runtime.value)
        } finally {
            LocalModelRepository.publishRuntimeSnapshot(before)
        }
    }
}
