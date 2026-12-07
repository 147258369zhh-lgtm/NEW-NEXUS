package io.github.zhh_lgtm.nexo.run

import java.util.concurrent.atomic.AtomicReferenceArray
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.withContext

/** Finish events follow execution time. The transcript receives settled outcomes in request order. */
object ParallelToolBatch {
    suspend fun <Call, Outcome : Any> execute(
        calls: List<Call>,
        onFinished: suspend (Outcome) -> Unit,
        onSettled: suspend (Outcome) -> Unit,
        executeCall: suspend (Call) -> Outcome,
    ): List<Outcome> {
        val completed = AtomicReferenceArray<Outcome?>(calls.size)
        return try {
            withContext(Dispatchers.IO) {
                supervisorScope {
                    calls.mapIndexed { index, call ->
                        async {
                            val outcome = executeCall(call)
                            completed.set(index, outcome)
                            onFinished(outcome)
                            outcome
                        }
                    }.awaitAll()
                }
            }
        } finally {
            // Keep a receipt even when a sibling or the finish-event sink fails.
            withContext(NonCancellable) {
                for (index in calls.indices) completed.get(index)?.let { onSettled(it) }
            }
        }
    }
}
