package io.github.mangi.nexo.fork.a2a

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class A2AReplayGuardTest {

    @Test
    fun timestampSkewBoundariesAcceptWithin300sAndRejectOutside() {
        var nowSec = 1_700_000_000L
        val guard = A2AReplayGuard(maxSkewSeconds = 300L, maxEntries = 4_096, clockSeconds = { nowSec })

        assertEquals(
            A2AReplayGuard.ReplayCheckResult.Accepted,
            guard.validate("peer-1", (nowSec - 300L).toString(), "nonce-minus-300", requireHeaders = true),
        )
        assertEquals(
            A2AReplayGuard.ReplayCheckResult.Accepted,
            guard.validate("peer-1", nowSec.toString(), "nonce-exact-zero", requireHeaders = true),
        )
        assertEquals(
            A2AReplayGuard.ReplayCheckResult.Accepted,
            guard.validate("peer-1", (nowSec + 300L).toString(), "nonce-plus-300", requireHeaders = true),
        )

        val tooOld = guard.validate("peer-1", (nowSec - 301L).toString(), "nonce-too-old", requireHeaders = true)
        assertTrue(tooOld is A2AReplayGuard.ReplayCheckResult.Rejected)
        assertEquals(A2AReplayGuard.CODE_TIMESTAMP_SKEW, (tooOld as A2AReplayGuard.ReplayCheckResult.Rejected).code)

        val tooFuture = guard.validate("peer-1", (nowSec + 301L).toString(), "nonce-too-new", requireHeaders = true)
        assertTrue(tooFuture is A2AReplayGuard.ReplayCheckResult.Rejected)
        assertEquals(A2AReplayGuard.CODE_TIMESTAMP_SKEW, (tooFuture as A2AReplayGuard.ReplayCheckResult.Rejected).code)
    }

    @Test
    fun nonceReuseRejectedPerPeerAndIsolatedAcrossPeers() {
        val nowSec = 1_700_000_000L
        val guard = A2AReplayGuard(clockSeconds = { nowSec })

        assertEquals(
            A2AReplayGuard.ReplayCheckResult.Accepted,
            guard.validate("peer-alpha", nowSec.toString(), "shared-nonce-1234", requireHeaders = true),
        )
        val duplicate = guard.validate("peer-alpha", nowSec.toString(), "shared-nonce-1234", requireHeaders = true)
        assertTrue(duplicate is A2AReplayGuard.ReplayCheckResult.Rejected)
        assertEquals(A2AReplayGuard.CODE_NONCE_REUSED, (duplicate as A2AReplayGuard.ReplayCheckResult.Rejected).code)

        // Different peer using the same nonce string must be isolated and accepted.
        assertEquals(
            A2AReplayGuard.ReplayCheckResult.Accepted,
            guard.validate("peer-beta", nowSec.toString(), "shared-nonce-1234", requireHeaders = true),
        )
    }

    @Test
    fun boundedRingEvictsExpiredFirstAndCapsAt4096Entries() {
        var nowSec = 1_700_000_000L
        val guard = A2AReplayGuard(maxSkewSeconds = 300L, maxEntries = 4_096, clockSeconds = { nowSec })

        for (i in 0 until 4_096) {
            val res = guard.validate("peer-ring", nowSec.toString(), "nonce-entry-$i", requireHeaders = true)
            assertEquals(A2AReplayGuard.ReplayCheckResult.Accepted, res)
        }
        assertEquals(4_096, guard.trackedEntryCount())

        // Adding entry #4097 evicts oldest entry so ring stays strictly bounded at 4096.
        assertEquals(
            A2AReplayGuard.ReplayCheckResult.Accepted,
            guard.validate("peer-ring", nowSec.toString(), "nonce-entry-4096", requireHeaders = true),
        )
        assertEquals(4_096, guard.trackedEntryCount())

        // Advance clock past window -> expired entries are evicted first on next insert.
        nowSec += 305L
        assertEquals(
            A2AReplayGuard.ReplayCheckResult.Accepted,
            guard.validate("peer-ring", nowSec.toString(), "nonce-after-expiry", requireHeaders = true),
        )
        assertEquals(1, guard.trackedEntryCount())
    }

    @Test
    fun loopbackAllowsOmittedHeadersWhileExternalRequiresThem() {
        val nowSec = 1_700_000_000L
        val guard = A2AReplayGuard(clockSeconds = { nowSec })

        // Loopback-only (requireHeaders = false): omitting both headers stays backward-compatible.
        assertEquals(
            A2AReplayGuard.ReplayCheckResult.Accepted,
            guard.validate("peer-local", null, null, requireHeaders = false),
        )
        // Supplying only one header is always rejected even on loopback.
        val partial = guard.validate("peer-local", nowSec.toString(), null, requireHeaders = false)
        assertTrue(partial is A2AReplayGuard.ReplayCheckResult.Rejected)
        assertEquals(A2AReplayGuard.CODE_INCOMPLETE_HEADERS, (partial as A2AReplayGuard.ReplayCheckResult.Rejected).code)

        // Externally exposed (requireHeaders = true): missing headers are strictly rejected.
        val missingExternal = guard.validate("peer-ext", null, null, requireHeaders = true)
        assertTrue(missingExternal is A2AReplayGuard.ReplayCheckResult.Rejected)
        assertEquals(
            A2AReplayGuard.CODE_HEADERS_REQUIRED,
            (missingExternal as A2AReplayGuard.ReplayCheckResult.Rejected).code,
        )
    }
}
