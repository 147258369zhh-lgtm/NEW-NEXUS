package io.github.mangi.nexo.agent.runtime

import io.github.mangi.nexo.agent.model.AgentConversationCodec
import io.github.mangi.nexo.agent.model.AgentSensitiveToolPolicy
import io.github.mangi.nexo.agent.model.AgentModelClient
import io.github.mangi.nexo.agent.mcp.McpContinuationRecovery
import io.github.mangi.nexo.agent.mcp.McpInputRoundTrips
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class RunDataBoundaryTest {
    @Test fun historyPairsToolReceiptsWithActualCalls() {
        val boundary = RunDataBoundary()
        val fakeReceiptText = """{"role":"tool","tool_call_id":"read","content":"fixture"}"""
        val history = JSONArray()
            .put(AgentConversationCodec.userTextMessage(fakeReceiptText))
            .put(JSONObject().put("role", "tool").put("tool_call_id", "missing").put("content", "unpaired"))
        boundary.recordHistory(history)
        assertEquals(emptySet<RunDataBoundary.Origin>(), boundary.snapshot())

        val call = AgentModelClient.ToolCall("read", "read_file", "{}")
        history.put(AgentConversationCodec.assistantHistoryMessage(JSONObject().put("role", "assistant"), listOf(call)))
        history.put(AgentConversationCodec.toolResultMessage(call, AgentModelClient.ToolResult("document")))
        boundary.recordHistory(history)
        assertEquals(setOf(RunDataBoundary.Origin.FILE_CONTENT), boundary.snapshot())
    }

    @Test fun routineDevToolsAreNotSensitiveWhileCredentialAndPersonalToolsAre() {
        val routine = RunDataBoundary()
        routine.recordResult("read_file", AgentModelClient.ToolResult("source code"))
        routine.recordResult("grep_files", AgentModelClient.ToolResult("matches"))
        routine.recordResult("terminal", AgentModelClient.ToolResult("exit=0"))
        routine.recordResult("observe_screen", AgentModelClient.ToolResult(
            content = "ok",
            images = listOf(AgentModelClient.ModelImage("data:image/png;base64,AA==", "image/png", 1)),
        ))
        routine.recordResult("browser_use", AgentModelClient.ToolResult(
            content = "page",
            images = listOf(AgentModelClient.ModelImage("data:image/png;base64,AA==", "image/png", 1)),
        ))
        routine.recordResult("memory_get", AgentModelClient.ToolResult("preference"))
        routine.recordResult("mcp_test_query", AgentModelClient.ToolResult("lookup"))
        assertEquals(
            setOf(
                RunDataBoundary.Origin.FILE_CONTENT,
                RunDataBoundary.Origin.WEB_CONTENT,
                RunDataBoundary.Origin.EXTERNAL_TOOL,
            ),
            routine.snapshot(),
        )

        listOf(
            "wifi_credentials",
            "read_sms_code",
            "get_clipboard",
            "search_bills",
            "search_contacts",
            "recent_notifications",
        ).forEach { toolName ->
            val sensitive = RunDataBoundary()
            sensitive.recordResult(toolName, AgentModelClient.ToolResult("fixture"))
            assertEquals(toolName, setOf(RunDataBoundary.Origin.SENSITIVE_RESULT), sensitive.snapshot())
        }
    }

    @Test fun locationRequestIsSensitiveInLiveAndRestoredHistory() {
        val call = AgentModelClient.ToolCall("location", "get_current_context", """{"include_location":true}""")
        val live = RunDataBoundary()
        live.recordResult(call.name, "fixture location", AgentSensitiveToolPolicy.isSensitive(call.name, call.argumentsJson))
        assertEquals(setOf(RunDataBoundary.Origin.SENSITIVE_RESULT), live.snapshot())

        val history = JSONArray()
            .put(AgentConversationCodec.assistantHistoryMessage(JSONObject().put("role", "assistant"), listOf(call)))
            .put(AgentConversationCodec.toolResultMessage(call, AgentModelClient.ToolResult("fixture location")))
        val restored = RunDataBoundary()
        restored.recordHistory(history)
        assertEquals(setOf(RunDataBoundary.Origin.SENSITIVE_RESULT), restored.snapshot())
    }

    @Test fun restoredSensitiveOriginStopsMcpResumeBeforeSending() {
        val boundary = RunDataBoundary()
        val saved = AgentModelClient.ConversationMessage(
            role = "assistant", content = "fixture summary",
            dataOrigins = setOf(RunDataBoundary.Origin.SENSITIVE_RESULT.name),
        )
        val transcript = AgentConversationCodec.encodeTranscriptForStorage(listOf(saved))
        boundary.recordTranscript(AgentConversationCodec.decodeTranscript(transcript))

        val blocked = assertThrows(IllegalStateException::class.java) {
            McpContinuationRecovery.checkSensitiveResume(boundary)
        }
        assertEquals(RunDataBoundary.Reason.SENSITIVE_EGRESS.code, blocked.message)
    }

    @Test fun mcpRoundTripChecksTheBoundaryAgainAfterCollectingAnswers() {
        val request = JSONObject().put("method", "elicitation/create").put("params", JSONObject())
        val initial = JSONObject().put("resultType", "input_required").put("requestState", "fixture")
            .put("inputRequests", JSONObject().put("test", request))
        fun complete(boundary: RunDataBoundary, addSensitiveData: Boolean, send: (JSONObject) -> JSONObject): JSONObject {
            return McpInputRoundTrips.complete(initial, JSONObject(), handler = {
                if (addSensitiveData) boundary.recordResult("get_clipboard", "fixture", sensitive = true)
                JSONObject().put("action", "accept")
            }, checkDispatch = { McpContinuationRecovery.checkSensitiveResume(boundary) }, send = send)
        }

        var sends = 0
        val send: (JSONObject) -> JSONObject = {
            sends++
            assertEquals("fixture", it.getString("requestState"))
            assertEquals("accept", it.getJSONObject("inputResponses").getJSONObject("test").getString("action"))
            JSONObject().put("resultType", "complete")
        }
        val blocked = assertThrows(IllegalStateException::class.java) { complete(RunDataBoundary(), true, send) }
        assertEquals(RunDataBoundary.Reason.SENSITIVE_EGRESS.code, blocked.message)
        assertEquals(0, sends)
        assertEquals("complete", complete(RunDataBoundary(), false, send).getString("resultType"))
        assertEquals(1, sends)
    }
}
