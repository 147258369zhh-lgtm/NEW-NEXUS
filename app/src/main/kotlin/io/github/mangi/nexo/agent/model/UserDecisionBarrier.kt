package io.github.mangi.nexo.agent.model

import org.json.JSONObject

/** A question and effects based on its answer may not be executed in the same model turn. */
internal object UserDecisionBarrier {
    data class Decision(
        val question: AgentModelClient.ToolCall,
        val deferred: List<AgentModelClient.ToolCall>,
    )

    fun isolate(calls: List<AgentModelClient.ToolCall>): Decision? {
        val first = calls.indexOfFirst { it.name == "request_user_input" }
        if (first < 0) return null
        return Decision(calls[first], calls.filterIndexed { index, _ -> index != first })
    }

    fun isUnanswered(call: AgentModelClient.ToolCall, result: AgentModelClient.ToolResult): Boolean =
        call.name == "request_user_input" && runCatching { JSONObject(result.content).optString("status") }
            .getOrNull() in setOf("declined", "cancelled", "timed_out")
}
