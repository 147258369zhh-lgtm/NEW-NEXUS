package io.github.mangi.nexo.agent.model

import java.util.concurrent.CancellationException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class OrderedModelFallbackTest {
    @Test fun configuredCandidatesRunInOrderAndReportPreviousModelRound() {
        val host = Host()
        val result = host.run { config, alternate ->
            when (config) {
                "primary" -> {
                    assertFalse(alternate)
                    host.progress.roundStarted(3)
                    throw failure("HTTP_503", retryable = true)
                }
                "bounded:first" -> {
                    assertTrue(alternate)
                    host.progress.roundStarted(4)
                    throw failure("HTTP_401", retryable = false)
                }
                "bounded:second" -> {
                    assertTrue(alternate)
                    "answer"
                }
                else -> error("Unexpected configuration: $config")
            }
        }
        assertEquals("answer", result)
        assertEquals(listOf("primary", "requirements", "read candidates", "event:1", "bound:first", "bounded:first",
            "event:2", "bound:second", "bounded:second"), host.trace)
        assertEquals(listOf(
            OrderedModelFallback.Attempt(3, 1, 2, ModelFailureKind.SERVER),
            OrderedModelFallback.Attempt(4, 2, 2, ModelFailureKind.AUTHENTICATION),
        ), host.attempts)
    }

    @Test fun unsafePrimaryNeverConsultsFallbackConfiguration() {
        for (blocked in listOf("run", "transcript", "progress", "permission", "content filter")) {
            val host = Host().apply { eligible = blocked != "run" }
            val primary = when (blocked) {
                "transcript" -> failure("HTTP_503", retryable = true, transcript = true)
                "permission" -> failure("HTTP_403", retryable = false)
                "content filter" -> failure("MODEL_CONTENT_FILTER", retryable = false)
                else -> failure("HTTP_503", retryable = true)
            }
            if (blocked == "progress") host.progress.observeContent(1)
            assertSame(primary, assertThrows(TrackedFailure::class.java) { host.run { _, _ -> throw primary } })
            assertEquals(listOf("primary"), host.trace)
        }
    }

    @Test fun anAlternateThatProducesOutputStopsFurtherFallbackEvenIfFailureWasTransient() {
        val host = Host()
        val primary = failure("HTTP_503", retryable = true)
        val alternate = failure("HTTP_429", retryable = true)
        val thrown = assertThrows(TrackedFailure::class.java) {
            host.run { _, fallback ->
                if (!fallback) throw primary
                host.progress.observeContent(1)
                throw alternate
            }
        }
        assertSame(alternate, thrown)
        assertEquals(listOf("primary", "requirements", "read candidates", "event:1", "bound:first", "bounded:first"), host.trace)
    }

    @Test fun routeComputationLookupFailureAndCancellationRetainTheirOwnErrors() {
        val primary = failure("HTTP_503", retryable = true)
        val routeError = IllegalStateException("requirements failed")
        val route = Host().apply { requirements = { throw routeError } }
        assertSame(routeError, assertThrows(IllegalStateException::class.java) { route.run { _, _ -> throw primary } })
        assertEquals(listOf("primary", "requirements"), route.trace)

        val lookupError = IllegalStateException("candidate read failed")
        val lookup = Host().apply { candidates = { throw lookupError } }
        assertSame(primary, assertThrows(TrackedFailure::class.java) { lookup.run { _, _ -> throw primary } })
        assertEquals(listOf(lookupError), lookup.lookupFailures)

        val cancelled = CancellationException("cancelled")
        val cancelling = Host().apply { candidates = { throw cancelled } }
        assertSame(cancelled, assertThrows(CancellationException::class.java) { cancelling.run { _, _ -> throw primary } })
        assertTrue(cancelling.lookupFailures.isEmpty())
    }

    @Test fun theRunnerRechecksEligibilityAfterLookupAndDoesNotWrapUnexpectedFailures() {
        val primary = failure("HTTP_503", retryable = true)
        val host = Host().apply { candidates = { eligible = false; listOf("first") } }
        assertSame(primary, assertThrows(TrackedFailure::class.java) { host.run { _, _ -> throw primary } })
        assertEquals(listOf("primary", "requirements", "read candidates"), host.trace)

        val unexpected = IllegalArgumentException("host failure")
        val untracked = Host()
        assertSame(unexpected, assertThrows(IllegalArgumentException::class.java) {
            untracked.run { _, fallback -> if (fallback) throw unexpected else throw primary }
        })
        assertEquals(listOf("primary", "requirements", "read candidates", "event:1", "bound:first", "bounded:first"), untracked.trace)
    }

    private class TrackedFailure(cause: AgentModelFailure, val hasTranscript: Boolean) : RuntimeException(cause)

    private fun failure(code: String, retryable: Boolean, transcript: Boolean = false) =
        TrackedFailure(AgentModelFailure(code, retryable, "fixture"), transcript)

    private class Host {
        val progress = OrderedModelFallback.Progress()
        val trace = mutableListOf<String>()
        val attempts = mutableListOf<OrderedModelFallback.Attempt>()
        val lookupFailures = mutableListOf<Exception>()
        var eligible = true
        var requirements: () -> String = { "required" }
        var candidates: (String) -> List<String> = { listOf("first", "second") }

        fun run(complete: (String, Boolean) -> String) = OrderedModelFallback.run(
            primary = "primary",
            trackedFailureType = TrackedFailure::class.java,
            progress = progress,
            eligibleRun = { eligible },
            hasTranscript = { it.hasTranscript },
            routeRequirements = { trace += "requirements"; requirements() },
            loadCandidates = { trace += "read candidates"; candidates(it) },
            onLookupFailure = { lookupFailures += it },
            onFallback = { attempts += it; trace += "event:${it.index}" },
            constrainAlternate = { trace += "bound:$it"; "bounded:$it" },
            complete = { config, alternate -> trace += config; complete(config, alternate) },
        )
    }
}
