package io.github.mangi.nexo.agent.model

import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class AgentModelFailureCoreTest {
    @Test
    fun retryableStatusesAndPermanentQuotaFailuresKeepTheirClassification() {
        assertTrue(AgentModelFailure.http(503, "{}").retryable)
        assertFalse(AgentModelFailure.http(429, """{"error":{"code":"insufficient_quota"}}""").retryable)
    }

    @Test
    fun retryAfterSupportsHttpDatesWithAPredictableClock() {
        val now = Instant.parse("2026-11-30T12:00:10Z")
        assertEquals(15_000L, AgentModelFailure.parseRetryAfterMillis("Mon, 30 Nov 2026 12:00:25 GMT", now))
        assertEquals(0L, AgentModelFailure.parseRetryAfterMillis("Mon, 30 Nov 2026 12:00:10 GMT", now))
        assertEquals(0L, AgentModelFailure.parseRetryAfterMillis("Mon, 30 Nov 2026 12:00:01 GMT", now))
    }

    @Test
    fun transportFailuresExposeStableCodesWithoutServerPayloads() {
        val failure = AgentModelFailure.http(401, "{\"error\":{\"message\":\"secret key abc123\"}}")
        assertEquals("HTTP_401", failure.code)
        assertFalse(failure.retryable)
        assertFalse(failure.message.orEmpty().contains("abc123"))
    }
}
