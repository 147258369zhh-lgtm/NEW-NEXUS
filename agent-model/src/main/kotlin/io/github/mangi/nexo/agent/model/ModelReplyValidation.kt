package io.github.mangi.nexo.agent.model

/** Checks provider output before it can be committed to history or used to execute a tool. */
object ModelReplyValidation {
    fun checkEvent(purpose: ProviderRequestPurpose, event: ProviderEvent) {
        if (!purpose.allowsTools && (event is ProviderEvent.HostedToolStarted ||
                event is ProviderEvent.SearchSuggestions ||
                event is ProviderEvent.BlockStart && event.kind == AssistantBlockKind.TOOL_CALL)) {
            throw unexpectedToolFailure(purpose)
        }
    }

    fun checkResponse(purpose: ProviderRequestPurpose, response: ProviderResponse) {
        val message = response.assistantMessage
        val stop = response.stopReason
        // Filtered prefixes (including signed reasoning and partial tools) must not be adopted.
        if (stop == AssistantStopReason.CONTENT_FILTER) {
            val explanation = message.optJSONObject("stop_details")
                ?.let { details -> details.optString("explanation").takeUnless { details.isNull("explanation") } }
                ?.trim()?.takeIf(String::isNotEmpty)
            throw AgentModelFailure("MODEL_CONTENT_FILTER", false, buildString {
                append("模型服务商拦截了本次回复，未完成的内容已丢弃。")
                explanation?.let { append("服务商说明：").append(it) }
                append("请修改或删除触发拦截的请求后重试，或换用其他模型。")
            })
        }
        if (!purpose.acceptsSteering) return

        // Presence isn't permission: live calls are still strictly decoded by the executor.
        val hasDeclaredCalls = (message.optJSONArray("tool_calls")?.length() ?: 0) > 0
        if (stop == AssistantStopReason.OUTPUT_LIMIT && hasDeclaredCalls) throw outputLimit()
        if (hasDeclaredCalls || ProviderMediaOutput.hasFiles(message)) return
        val content = message.optString("content").trim()
        if (content.isNotBlank() && content != "null") return
        throw if (stop == AssistantStopReason.OUTPUT_LIMIT) outputLimit() else
            AgentModelFailure("MODEL_EMPTY_RESPONSE", false, "模型未返回正文或工具调用，请检查服务商状态。")
    }

    fun checkDecoded(purpose: ProviderRequestPurpose, stop: AssistantStopReason, hasToolCalls: Boolean) {
        if (!purpose.allowsTools && hasToolCalls) throw unexpectedToolFailure(purpose)
        if (stop == AssistantStopReason.END_TURN) return
        when (purpose) {
            ProviderRequestPurpose.REPLY_REWRITE -> throw AgentModelFailure(
                "REPLY_REWRITE_INCOMPLETE", false, "模型未返回完整的改写回复；原回复未改变。")
            ProviderRequestPurpose.MEMORY_EXTRACTION, ProviderRequestPurpose.SKILL_REVIEW,
            ProviderRequestPurpose.TRANSCRIPT_REFINE, ProviderRequestPurpose.PROMPT_OPTIMIZATION ->
                throw AgentModelFailure("MODEL_TASK_INCOMPLETE", false, "整理模型未完整返回，原始内容已保留。")
            else -> Unit
        }
    }

    private fun outputLimit() = AgentModelFailure("MODEL_OUTPUT_LIMIT", false,
        "模型输出额度已耗尽但未生成正文，请检查输出上限或降低思考强度。")

    private fun unexpectedToolFailure(purpose: ProviderRequestPurpose) = when (purpose) {
        ProviderRequestPurpose.FALLBACK -> AgentModelFailure("FALLBACK_TOOLS_DISABLED", false, "备用模型请求了工具，已停止；本次未执行工具。")
        ProviderRequestPurpose.REPLY_REWRITE -> AgentModelFailure("REPLY_REWRITE_TOOL_CALL", false, "改写回复时模型请求了工具，已停止；原回复未改变。")
        else -> AgentModelFailure("MODEL_TASK_TOOL_CALL", false, "整理模型请求了工具，已停止；本次未执行工具。")
    }
}
