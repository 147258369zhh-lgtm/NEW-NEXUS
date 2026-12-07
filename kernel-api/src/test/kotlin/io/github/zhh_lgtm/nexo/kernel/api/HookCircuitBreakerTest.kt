package io.github.zhh_lgtm.nexo.kernel.api

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HookCircuitBreakerTest {

    @Test
    fun `first failure stays closed and success resets consecutive failure streak`() {
        val breaker = HookCircuitBreaker(clockMs = { 1000L })
        val module = HookModuleId.ALLOW_SCREENSHOT_FLAG_SECURE

        assertFalse(breaker.isBypassed(module, currentResetGeneration = 0L))
        assertEquals(
            HookFailureDecision.RECORDED,
            breaker.recordFailure(module, "NullPointerException", currentResetGeneration = 0L),
        )
        assertFalse(breaker.isBypassed(module, currentResetGeneration = 0L))
        assertEquals(1, breaker.snapshot(module).consecutiveFailures)

        breaker.recordSuccess(module, currentResetGeneration = 0L)
        assertEquals(0, breaker.snapshot(module).consecutiveFailures)

        // Another single failure after a success still stays closed.
        assertEquals(
            HookFailureDecision.RECORDED,
            breaker.recordFailure(module, "IllegalStateException", currentResetGeneration = 0L),
        )
        assertFalse(breaker.isBypassed(module, currentResetGeneration = 0L))
    }

    @Test
    fun `second consecutive failure trips circuit open and bypasses subsequent calls`() {
        var now = 5000L
        val breaker = HookCircuitBreaker(clockMs = { now })
        val module = HookModuleId.VIRTUAL_DISPLAY_UNLOCK

        assertEquals(HookFailureDecision.RECORDED, breaker.recordFailure(module, "NoSuchMethodError"))
        now = 5500L
        assertEquals(HookFailureDecision.TRIPPED_NOW, breaker.recordFailure(module, "SecurityException: denied"))

        assertTrue(breaker.isBypassed(module, currentResetGeneration = 0L))
        assertEquals(HookFailureDecision.ALREADY_OPEN, breaker.recordFailure(module, "AnotherError"))

        val snap = breaker.snapshot(module)
        assertTrue(snap.isOpen)
        assertEquals(2, snap.consecutiveFailures)
        assertEquals(5500L, snap.trippedAtMs)
        assertEquals("SecurityException__denied", snap.lastErrorType)
    }

    @Test
    fun `advancing resetGeneration automatically closes circuit and resets streak`() {
        val breaker = HookCircuitBreaker()
        val module = HookModuleId.BREENO_TAKEOVER

        breaker.recordFailure(module, "RuntimeException", currentResetGeneration = 1L)
        breaker.recordFailure(module, "RuntimeException", currentResetGeneration = 1L)
        assertTrue(breaker.isBypassed(module, currentResetGeneration = 1L))

        // UI increments resetGeneration to 2 -> circuit auto-closes immediately.
        assertFalse(breaker.isBypassed(module, currentResetGeneration = 2L))
        val reopened = breaker.snapshot(module, currentResetGeneration = 2L)
        assertFalse(reopened.isOpen)
        assertEquals(0, reopened.consecutiveFailures)
        assertEquals(2L, reopened.resetGeneration)

        // First failure under generation 2 stays closed.
        assertEquals(HookFailureDecision.RECORDED, breaker.recordFailure(module, "IOException", currentResetGeneration = 2L))
        assertFalse(breaker.isBypassed(module, currentResetGeneration = 2L))
    }
}
