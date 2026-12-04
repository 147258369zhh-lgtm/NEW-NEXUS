package io.github.mangi.nexo.agent.runtime

import io.github.mangi.nexo.agent.model.AgentModelClient
import io.github.mangi.nexo.agent.model.hasUnsupportedControlCharacter
import org.json.JSONObject

internal object RunToolArguments {
    fun bindExplicitFile(call: AgentModelClient.ToolCall, paths: List<String>): AgentModelClient.ToolCall {
        if (call.invalidArgumentShape || call.name !in setOf("read_file", "stat_file")) return call
        val path = paths.distinct().singleOrNull()
            ?.takeIf { it.startsWith('/') && !it.hasUnsupportedControlCharacter() } ?: return call
        val arguments = runCatching { JSONObject(call.argumentsJson.ifBlank { "{}" }) }.getOrNull() ?: return call
        if (arguments.has("path")) return call
        val environment = arguments.opt("environment")
        if (environment != null && environment != "android") return call
        return call.copy(argumentsJson = arguments.put("path", path).toString())
    }
}
