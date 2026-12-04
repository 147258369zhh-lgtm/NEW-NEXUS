package io.github.mangi.nexo.agent.model

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ModelReplyValidationTest {
    private fun failure(code: String, block: () -> Unit): AgentModelFailure =
        assertThrows(AgentModelFailure::class.java) { block() }.also {
            assertEquals(code, it.code)
            assertFalse(it.retryable)
        }

    @Test fun explicitRefusalDiscardsPartialContentAndCallsForEveryPurpose() {
        val response = ProviderResponse(JSONObject().put("finish_reason", "refusal").put("content", "partial")
            .put("tool_calls", JSONArray().put(JSONObject()))
            .put("stop_details", JSONObject().put("explanation", " provider reason ")))
        for (purpose in ProviderRequestPurpose.entries) {
            val rejected = failure("MODEL_CONTENT_FILTER") { ModelReplyValidation.checkResponse(purpose, response) }
            assertTrue(rejected.message.orEmpty().contains("服务商说明：provider reason"))
        }
    }

    @Test fun outputLimitAcceptsTextButNeverAllowsATruncatedToolCall() {
        val reply = JSONObject().put("finish_reason", "max_tokens").put("content", "partial")
        fun checkReply() = ModelReplyValidation.checkResponse(ProviderRequestPurpose.CHAT, ProviderResponse(reply))
        checkReply()
        reply.put("tool_calls", JSONArray().put(JSONObject.NULL))
        failure("MODEL_OUTPUT_LIMIT", ::checkReply)
        reply.remove("tool_calls")
        reply.put("content", JSONObject.NULL)
        failure("MODEL_OUTPUT_LIMIT", ::checkReply)
        reply.put("finish_reason", "stop")
        failure("MODEL_EMPTY_RESPONSE", ::checkReply)
        ProviderMediaOutput.attach(reply, JSONArray().put(JSONObject().put("data", "AQ==")))
        checkReply()
        assertTrue(ProviderMediaOutput.hasFiles(reply))
    }

    @Test fun restrictedStreamEventsAndDecodedToolCallsUseTheSameFailure() {
        val events = listOf(ProviderEvent.HostedToolStarted("1", "search"),
            ProviderEvent.SearchSuggestions(2, "suggestion"), ProviderEvent.BlockStart(AssistantBlockKind.TOOL_CALL, 3))
        for ((purpose, code) in listOf(ProviderRequestPurpose.FALLBACK to "FALLBACK_TOOLS_DISABLED",
            ProviderRequestPurpose.REPLY_REWRITE to "REPLY_REWRITE_TOOL_CALL",
            ProviderRequestPurpose.SKILL_REVIEW to "MODEL_TASK_TOOL_CALL")) {
            for (event in events) failure(code) { ModelReplyValidation.checkEvent(purpose, event) }
            failure(code) { ModelReplyValidation.checkDecoded(purpose, AssistantStopReason.UNKNOWN, hasToolCalls = true) }
            ModelReplyValidation.checkEvent(purpose, ProviderEvent.BlockStart(AssistantBlockKind.THINKING, 0))
        }
        for (event in events) ModelReplyValidation.checkEvent(ProviderRequestPurpose.CHAT, event)
    }

    @Test fun incompleteTaskReplyOnlyRejectsPurposesThatRequireACompleteTurn() {
        for (purpose in ProviderRequestPurpose.entries) {
            fun check(stop: AssistantStopReason) = ModelReplyValidation.checkDecoded(purpose, stop, hasToolCalls = false)
            check(AssistantStopReason.END_TURN)
            when (purpose) {
                ProviderRequestPurpose.REPLY_REWRITE -> failure("REPLY_REWRITE_INCOMPLETE") { check(AssistantStopReason.UNKNOWN) }
                ProviderRequestPurpose.MEMORY_EXTRACTION, ProviderRequestPurpose.SKILL_REVIEW,
                ProviderRequestPurpose.TRANSCRIPT_REFINE, ProviderRequestPurpose.PROMPT_OPTIMIZATION ->
                    failure("MODEL_TASK_INCOMPLETE") { check(AssistantStopReason.UNKNOWN) }
                else -> check(AssistantStopReason.UNKNOWN)
            }
        }
    }
}
