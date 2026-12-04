package io.github.mangi.nexo.agent.runtime

import io.github.mangi.nexo.agent.model.AgentConversationCodec
import io.github.mangi.nexo.agent.model.AgentModelClient
import io.github.zhh_lgtm.nexo.kernel.api.EffectClass
import io.github.zhh_lgtm.nexo.kernel.api.HostKind
import java.util.concurrent.CopyOnWriteArraySet
import org.json.JSONArray
import org.json.JSONObject

/** Records which data the model has received and applies the same boundary to child runs. */
internal class RunDataBoundary {
    enum class Origin { FILE_CONTENT, WEB_CONTENT, EXTERNAL_TOOL, SENSITIVE_RESULT }
    enum class Reason(val code: String, val explanation: String) {
        UNTRUSTED_INPUT("UNTRUSTED_DATA_ACTION_REQUIRES_APPROVAL", "当前上下文含外部内容，本次高权限操作需要独立授权"),
        SENSITIVE_EGRESS("SENSITIVE_DATA_EGRESS_REQUIRES_APPROVAL", "当前上下文含敏感数据，本次对外操作需要独立授权"),
    }

    private val origins = CopyOnWriteArraySet<Origin>()

    fun snapshot(): Set<Origin> = origins.toSet()
    fun originNames(): Set<String> = origins.mapTo(linkedSetOf()) { it.name }
    fun containsSensitiveData(): Boolean = Origin.SENSITIVE_RESULT in origins
    fun recordHostedResult() { origins.add(Origin.WEB_CONTENT) }

    fun recordResult(toolName: String, result: AgentModelClient.ToolResult) {
        val containsSensitiveData = result.boundarySensitive ?: isSensitiveTool(toolName)
        recordResult(toolName, result.content, containsSensitiveData, hasImage = result.images.isNotEmpty())
    }

    fun recordResult(toolName: String, content: String, sensitive: Boolean, hasImage: Boolean = false) {
        if (content.isBlank() && !sensitive && !hasImage) return
        when {
            toolName in FILE_CONTENT_TOOLS -> origins.add(Origin.FILE_CONTENT)
            toolName in WEB_CONTENT_TOOLS -> origins.add(Origin.WEB_CONTENT)
            isExternalTool(toolName) -> origins.add(Origin.EXTERNAL_TOOL)
        }
        if (sensitive || isSensitiveTool(toolName)) {
            origins.add(Origin.SENSITIVE_RESULT)
        }
    }

    fun recordTranscript(history: List<AgentModelClient.ConversationMessage>) {
        recordHistory(JSONArray(history.map(AgentConversationCodec::toJsonObject)))
    }

    fun recordHistory(messages: JSONArray) {
        val calls = mutableMapOf<String, AgentModelClient.ToolCall>()
        for (index in 0 until messages.length()) {
            val message = messages.optJSONObject(index) ?: continue
            if (message.optString("role") in LABELED_ROLES) {
                val names = readOrigins(message)
                Origin.entries.filterTo(origins) { it.name in names }
            }
            when (message.optString("role")) {
                "assistant" -> AgentConversationCodec.parseToolCalls(message).forEach { calls[it.id] = it }
                "tool" -> calls.remove(message.optString("tool_call_id"))?.let { call ->
                    val explicitBoundary = message.opt(AgentConversationCodec.TOOL_BOUNDARY_SENSITIVE) as? Boolean
                    recordResult(call.name, message.optString("content"),
                        sensitive = explicitBoundary ?: isSensitiveTool(call.name, call.argumentsJson))
                }
            }
        }
    }

    fun requiredAuthorization(
        toolName: String,
        arguments: JSONObject,
        effect: EffectClass,
        host: HostKind,
        rootExecution: Boolean,
    ): Reason? {
        val captured = snapshot()
        if (Origin.SENSITIVE_RESULT in captured && canSendData(toolName, arguments, effect, host)) {
            return Reason.SENSITIVE_EGRESS
        }
        if (captured.any { it != Origin.SENSITIVE_RESULT } &&
            (rootExecution || effect == EffectClass.HIGH_RISK || effect == EffectClass.DESTRUCTIVE)) {
            return Reason.UNTRUSTED_INPUT
        }
        return null
    }

    private fun canSendData(toolName: String, arguments: JSONObject, effect: EffectClass, host: HostKind): Boolean {
        if (toolName == "fetch_url") return arguments.optString("url").isNotBlank()
        return effect == EffectClass.EXTERNAL_SIDE_EFFECT || host in EXTERNAL_HOSTS ||
            toolName in DATA_SENDING_TOOLS || isExternalTool(toolName)
    }

    companion object {
        const val HISTORY_ORIGINS = "_nexo_data_origins"
        private val LABELED_ROLES = setOf("assistant", "tool")
        private val ORIGIN_NAMES = Origin.entries.mapTo(hashSetOf()) { it.name }

        fun readOrigins(message: JSONObject): Set<String> {
            val names = message.optJSONArray(HISTORY_ORIGINS) ?: return emptySet()
            return (0 until minOf(names.length(), ORIGIN_NAMES.size))
                .mapNotNullTo(linkedSetOf()) { index -> names.optString(index).takeIf(ORIGIN_NAMES::contains) }
        }

        fun isSensitiveTool(toolName: String, argumentsJson: String = ""): Boolean =
            toolName in SENSITIVE_RESULT_TOOLS ||
                (toolName == "get_current_context" &&
                    runCatching { JSONObject(argumentsJson).optBoolean("include_location") }.getOrDefault(false))

        private val FILE_CONTENT_TOOLS = setOf("read_file", "read_image", "grep_files", "read_document", "skills_read_resource")
        private val WEB_CONTENT_TOOLS = setOf("web_search", "fetch_url", "browser_use")
        private val SENSITIVE_RESULT_TOOLS = setOf(
            "wifi_credentials",
            "read_sms_code",
            "get_clipboard",
            "search_clipboard_history",
            "search_personal_orders",
            "search_bills",
            "search_contacts",
            "search_messages",
            "search_call_history",
            "recent_notifications",
            "search_notification_history",
            "get_current_location",
            "get_health_summary",
        )
        private val EXTERNAL_HOSTS = setOf(HostKind.MCP, HostKind.DSH, HostKind.A2A, HostKind.CONNECTOR, HostKind.PLUGIN)
        private val DATA_SENDING_TOOLS = setOf(
            "web_search", "browser_use", "open_uri", "input_text", "replace_text", "type_text", "paste_text",
            "connector_call", "terminal", "terminal_job", "terminal_daemon", "project_workspace_publish",
        )

        private fun isExternalTool(toolName: String): Boolean =
            toolName.startsWith("mcp_") || toolName.startsWith("a2a_") || toolName.startsWith("dsh_") ||
                toolName.startsWith("plugin__") || toolName.startsWith("pkg_") || toolName == "connector_call"
    }
}
