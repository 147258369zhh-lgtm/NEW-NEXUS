package io.github.mangi.nexo.agent.capability

import io.github.mangi.nexo.agent.model.AgentModelClient

/** A bounded capability provider that can be routed by the Agent tool executor. */
internal interface CapabilityToolProvider : AutoCloseable {
    fun contains(toolName: String): Boolean

    suspend fun execute(toolCall: AgentModelClient.ToolCall): AgentModelClient.ToolResult
}
