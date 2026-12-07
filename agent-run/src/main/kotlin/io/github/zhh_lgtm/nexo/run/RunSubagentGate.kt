package io.github.zhh_lgtm.nexo.run

import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.sync.Semaphore

/** Excess children of one parent suspend without occupying an IO worker. */
class RunSubagentGate(requestedLimit: Int) {
    val limit = requestedLimit.coerceIn(1, 8)
    private val permits = Semaphore(limit)
    private val waiting = AtomicInteger()

    suspend fun <T> withPermit(
        onQueued: (position: Int) -> Unit,
        onAdmitted: (waitedMillis: Long) -> Unit,
        block: suspend () -> T,
    ): T {
        var waitStarted: Long? = null
        if (!permits.tryAcquire()) {
            waitStarted = System.nanoTime()
            val position = waiting.incrementAndGet()
            try {
                onQueued(position)
                permits.acquire()
            } finally {
                waiting.decrementAndGet()
            }
        }
        try {
            if (waitStarted != null) onAdmitted((System.nanoTime() - waitStarted) / 1_000_000)
            return block()
        } finally {
            permits.release()
        }
    }
}
