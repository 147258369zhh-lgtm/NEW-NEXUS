package io.github.zhh_lgtm.nexo.run

import java.util.concurrent.CancellationException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicBoolean
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class SubagentConcurrencyGateTest {
    @Test
    fun failedGlobalAdmissionEventReleasesPermitAndRemovesOneWaiter() {
        val gate = SubagentConcurrencyGate(limit = 1)
        val queued = CountDownLatch(1)
        val executor = Executors.newSingleThreadExecutor()
        try {
            val waiter = gate.withPermit({}) {
                executor.submit {
                    gate.withPermit(
                        checkActive = {},
                        onQueued = { queued.countDown() },
                        onAdmitted = { error("event sink failed") },
                    ) { error("failed admission ran") }
                }.also { assertEquals(true, queued.await(3, TimeUnit.SECONDS)) }
            }
            val failure = assertThrows(java.util.concurrent.ExecutionException::class.java) {
                waiter.get(3, TimeUnit.SECONDS)
            }
            assertEquals("event sink failed", failure.cause?.message)
            assertEquals(0, gate.waitingCount())
            assertEquals(1, gate.availablePermits())
        } finally {
            executor.shutdownNow()
        }
    }

    @Test
    fun globalGateNeverExceedsItsProcessWideLimit() {
        val gate = SubagentConcurrencyGate(limit = 2)
        val active = AtomicInteger()
        val maximum = AtomicInteger()
        val entered = CountDownLatch(2)
        val release = CountDownLatch(1)
        val queued = CountDownLatch(4)
        val admittedAfterWaiting = AtomicInteger()
        val executor = Executors.newFixedThreadPool(6)
        try {
            val tasks = (0 until 6).map {
                executor.submit {
                    gate.withPermit(
                        checkActive = {},
                        onQueued = { queued.countDown() },
                        onAdmitted = { admittedAfterWaiting.incrementAndGet() },
                    ) {
                        maximum.accumulateAndGet(active.incrementAndGet(), ::maxOf)
                        entered.countDown()
                        release.await(5, TimeUnit.SECONDS)
                        active.decrementAndGet()
                    }
                }
            }
            assertEquals(true, entered.await(3, TimeUnit.SECONDS))
            assertEquals(true, queued.await(3, TimeUnit.SECONDS))
            assertEquals(2, maximum.get())
            release.countDown()
            tasks.forEach { it.get(5, TimeUnit.SECONDS) }
            assertEquals(4, admittedAfterWaiting.get())
            assertEquals(2, gate.availablePermits())
        } finally {
            release.countDown()
            executor.shutdownNow()
        }
    }

    @Test
    fun waitingHolderObservesCancellationBeforeAdmission() {
        val gate = SubagentConcurrencyGate(limit = 1)
        val admitted = CountDownLatch(1)
        val release = CountDownLatch(1)
        val executor = Executors.newSingleThreadExecutor()
        try {
            executor.submit {
                gate.withPermit({}) {
                    admitted.countDown()
                    release.await(5, TimeUnit.SECONDS)
                }
            }
            assertEquals(true, admitted.await(3, TimeUnit.SECONDS))
            assertThrows(CancellationException::class.java) {
                gate.withPermit({ throw CancellationException() }) { error("cancelled waiter executed") }
            }
        } finally {
            release.countDown()
            executor.shutdownNow()
        }
    }

    @Test
    fun cancelledWaiterReleasesQueueAccountingWithoutChangingPermits() {
        val gate = SubagentConcurrencyGate(limit = 1)
        val holderEntered = CountDownLatch(1)
        val releaseHolder = CountDownLatch(1)
        val pool = Executors.newFixedThreadPool(2)
        try {
            val holder = pool.submit {
                gate.withPermit({}) {
                    holderEntered.countDown()
                    releaseHolder.await(3, TimeUnit.SECONDS)
                }
            }
            assertEquals(true, holderEntered.await(2, TimeUnit.SECONDS))

            val cancelled = AtomicBoolean()
            val queued = CountDownLatch(1)
            val waiter = pool.submit {
                gate.withPermit(
                    checkActive = { if (cancelled.get()) throw CancellationException() },
                    onQueued = { queued.countDown() },
                ) { error("cancelled waiter must not run") }
            }
            assertEquals(true, queued.await(2, TimeUnit.SECONDS))
            assertEquals(1, gate.waitingCount())
            cancelled.set(true)
            val failure = assertThrows(java.util.concurrent.ExecutionException::class.java) { waiter.get(2, TimeUnit.SECONDS) }
            assertEquals(CancellationException::class.java, failure.cause?.javaClass)
            assertEquals(0, gate.waitingCount())
            assertEquals(0, gate.availablePermits())
            releaseHolder.countDown()
            holder.get(2, TimeUnit.SECONDS)
            assertEquals(1, gate.availablePermits())
        } finally {
            releaseHolder.countDown()
            pool.shutdownNow()
        }
    }
}
