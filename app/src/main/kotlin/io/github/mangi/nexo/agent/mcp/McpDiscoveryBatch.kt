package io.github.mangi.nexo.agent.mcp

import io.github.mangi.nexo.agent.runtime.AgentRunCancelledException
import io.github.mangi.nexo.agent.runtime.AgentRunPauseException
import io.github.mangi.nexo.agent.runtime.RuntimeInvocationScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

/** Bound preparation concurrency and isolate a broken host, without swallowing run cancellation. */
internal suspend fun <T, R> discoverMcpBatch(
    values: List<T>,
    onHostFailure: (Exception) -> Unit = {},
    operation: suspend (T) -> R,
): List<R?> {
    val invocation = RuntimeInvocationScope.coroutineContext()
    return coroutineScope {
        val slots = Semaphore(2)
        values.map { value ->
            async(Dispatchers.IO + invocation) {
                slots.withPermit {
                    try {
                        operation(value)
                    } catch (failure: Exception) {
                        if (failure is CancellationException || failure is AgentRunCancelledException ||
                            failure is AgentRunPauseException) throw failure
                        RuntimeInvocationScope.controller?.throwIfStopped()
                        onHostFailure(failure)
                        null
                    }
                }
            }
        }.awaitAll()
    }
}
