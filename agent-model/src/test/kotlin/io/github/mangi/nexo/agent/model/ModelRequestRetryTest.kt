package io.github.mangi.nexo.agent.model

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ModelRequestRetryTest {
    @Test fun idleRelayRetriesOnceAndReportsTheRetryBeforeDiscardAndNextAttempt() {
        val trace = mutableListOf<String>()
        val answer = response("ok")
        val result = ModelRequestRetry.complete(
            initialRound = 8,
            purpose = ProviderRequestPurpose.CHAT,
            useRelayEmptyCompletionHandling = { true },
            throwIfCancelled = {},
            waitBeforeRetry = { trace += "wait:$it" },
            onRoundStarted = { trace += "round:$it" },
            onRetryScheduled = { trace += "retry:${it.round}:${it.retry}:${it.maxRetries}:${it.code}" },
            onProviderEvent = { round, event ->
                if (event == ProviderEvent.RequestStarted) trace += "sent:$round"
            },
            discardAttemptReasoning = { trace += "discard" },
        ) { options, emit ->
            assertFalse(options.adaptiveThinking)
            emit(ProviderEvent.RequestStarted)
            emit(ProviderEvent.ResponseHeaders(200))
            if (options.emptyCompletionReplay) answer else response()
        }

        assertSame(answer, result.response)
        assertEquals(9, result.round)
        assertEquals(
            listOf("round:8", "sent:8", "retry:8:1:1:MODEL_EMPTY_RESPONSE", "wait:2000", "discard", "round:9", "sent:9"),
            trace,
        )
    }

    @Test fun relayWithAnInnerTransportRetryCannotReplayTheLogicalRequest() {
        var attempts = 0
        val failure = assertThrows(AgentModelFailure::class.java) {
            runRelay { _, emit ->
                attempts++
                emit(ProviderEvent.RequestStarted)
                emit(ProviderEvent.ResponseHeaders(503))
                emit(ProviderEvent.RequestStarted)
                emit(ProviderEvent.ResponseHeaders(200))
                response()
            }
        }
        assertEquals(1, attempts)
        assertEquals("MODEL_EMPTY_RESPONSE", failure.code)
        assertFalse(failure.retryable)
    }

    @Test fun explicitContentFilterOutranksAnOtherwiseRetryableFailure() {
        var attempts = 0
        val failure = assertThrows(AgentModelFailure::class.java) {
            runRelay { _, emit ->
                attempts++
                emit(ProviderEvent.RequestStarted)
                emit(ProviderEvent.ResponseHeaders(200))
                emit(ProviderEvent.Completed("refusal"))
                throw AgentModelFailure.http(503, "")
            }
        }
        assertEquals(1, attempts)
        assertEquals("MODEL_CONTENT_FILTER", failure.code)
        assertFalse(failure.retryable)
    }

    @Test fun relayScopeDoesNotIncludeOfficialHostsOtherPurposesOrEndpoints() {
        fun eligible(
            url: String = "https://relay.example.invalid",
            auth: Boolean = true,
            purpose: ProviderRequestPurpose = ProviderRequestPurpose.CHAT,
            endpoint: EndpointKind = EndpointKind.ANTHROPIC_MESSAGES,
        ) = RelayEmptyCompletion.appliesTo(purpose, auth, "claude-opus-5-5", "custom-relay", url, endpoint)

        assertTrue(eligible())
        assertTrue(eligible(endpoint = EndpointKind.RESPONSES))
        assertFalse(eligible(endpoint = EndpointKind.CHAT_COMPLETIONS))
        assertFalse(eligible(purpose = ProviderRequestPurpose.FALLBACK))
        assertFalse(eligible(auth = false))
        for (host in listOf("api.anthropic.com", "API.OPENAI.COM", "chatgpt.com")) {
            assertFalse(eligible(url = "https://$host/v1/messages"))
        }
    }

    private fun runRelay(attempt: (ModelRequestRetry.AttemptOptions, (ProviderEvent) -> Unit) -> ProviderResponse) =
        ModelRequestRetry.complete(
            initialRound = 1,
            purpose = ProviderRequestPurpose.CHAT,
            useRelayEmptyCompletionHandling = { true },
            throwIfCancelled = {},
            waitBeforeRetry = { error("unexpected retry delay") },
            onRoundStarted = {},
            onRetryScheduled = { error("unexpected retry") },
            onProviderEvent = { _, _ -> },
            discardAttemptReasoning = {},
            completeAttempt = attempt,
        )

    private fun response(text: String = "") =
        ProviderResponse(JSONObject().put("content", text).put("finish_reason", "end_turn"))
}
