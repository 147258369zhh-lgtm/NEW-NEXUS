package io.github.zhh_lgtm.nexo.run

import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.delay

/** Process-wide admission after each parent Run has applied its own parallelism limit. */
class SubagentConcurrencyGate(limit: Int = DEFAULT_GLOBAL_LIMIT) {
    private class ResizableSemaphore(initial: Int) : Semaphore(initial, true) {
        fun shrink(reduction: Int) {
            if (reduction > 0) reducePermits(reduction)
        }
    }

    private val limitLock = Any()
    @Volatile
    private var currentLimit: Int = limit.coerceIn(1, MAX_GLOBAL_LIMIT)
    private val permits = ResizableSemaphore(currentLimit)
    private val waiting = AtomicInteger()

    fun limit(): Int = currentLimit

    fun setLimit(newLimit: Int): Int {
        val normalized = newLimit.coerceIn(1, MAX_GLOBAL_LIMIT)
        synchronized(limitLock) {
            val delta = normalized - currentLimit
            if (delta > 0) {
                permits.release(delta)
            } else if (delta < 0) {
                permits.shrink(-delta)
            }
            currentLimit = normalized
        }
        return normalized
    }

    fun <T> withPermit(
        checkActive: () -> Unit,
        onQueued: (position: Int) -> Unit = {},
        onAdmitted: (waitedMillis: Long) -> Unit = {},
        block: () -> T,
    ): T {
        val waitStarted = System.nanoTime()
        var acquired = permits.tryAcquire()
        try {
            if (!acquired) {
                val position = waiting.incrementAndGet()
                try {
                    onQueued(position)
                    do {
                        checkActive()
                        acquired = permits.tryAcquire(250, TimeUnit.MILLISECONDS)
                    } while (!acquired)
                    checkActive()
                } finally {
                    waiting.decrementAndGet()
                }
                onAdmitted((System.nanoTime() - waitStarted) / 1_000_000)
            } else {
                checkActive()
            }
            return block()
        } finally {
            if (acquired) permits.release()
        }
    }

    suspend fun <T> withPermitSuspend(
        checkActive: () -> Unit,
        onQueued: (position: Int) -> Unit = {},
        onAdmitted: (waitedMillis: Long) -> Unit = {},
        block: suspend () -> T,
    ): T {
        val waitStarted = System.nanoTime()
        var acquired = permits.tryAcquire()
        try {
            if (!acquired) {
                val position = waiting.incrementAndGet()
                try {
                    onQueued(position)
                    while (!acquired) {
                        checkActive()
                        delay(25L)
                        acquired = permits.tryAcquire()
                    }
                    checkActive()
                } finally {
                    waiting.decrementAndGet()
                }
                onAdmitted((System.nanoTime() - waitStarted) / 1_000_000)
            } else {
                checkActive()
            }
            return block()
        } finally {
            if (acquired) permits.release()
        }
    }

    internal fun availablePermits(): Int = permits.availablePermits()
    internal fun waitingCount(): Int = waiting.get()

    companion object {
        const val DEFAULT_GLOBAL_LIMIT = 8
        const val MAX_GLOBAL_LIMIT = 16
        val shared = SubagentConcurrencyGate()
    }
}
