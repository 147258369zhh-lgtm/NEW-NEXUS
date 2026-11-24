package io.github.mangi.nexo.ui.model

import io.github.mangi.nexo.agent.model.AgentFileReferencePromptCodec

/**
 * 会话内容搜索：对完整消息流做大小写不敏感匹配。
 * 标题与预览的匹配由调用方负责；notice 文案由调用方按当前语言注入。
 */
internal fun AgentChatHomeUiState.contentMatches(
    query: String,
    noticeText: (SystemNoticeCode) -> String,
    checkCancelled: () -> Unit = {},
): Boolean {
    if (query.isBlank()) return true
    return messages.any { message ->
        checkCancelled()
        message.matches(query, noticeText)
    }
}

private fun AgentChatMessageUi.matches(
    query: String,
    noticeText: (SystemNoticeCode) -> String,
): Boolean = when (this) {
    is UserMessageUi -> {
        val prompt = AgentFileReferencePromptCodec.parse(content)
        prompt.request.contains(query, ignoreCase = true) ||
            prompt.references.any { reference ->
                reference.displayName.contains(query, ignoreCase = true) ||
                    reference.absolutePath.contains(query, ignoreCase = true)
            }
    }

    is AgentMessageUi -> content.contains(query, ignoreCase = true)

    is ThinkingMessageUi -> content.contains(query, ignoreCase = true)

    is ToolActivityMessageUi ->
        toolName.contains(query, ignoreCase = true) ||
            command?.contains(query, ignoreCase = true) == true ||
            argumentsSummary.contains(query, ignoreCase = true) ||
            resultSummary?.contains(query, ignoreCase = true) == true

    is ToolSummaryMessageUi -> tools.any { it.contains(query, ignoreCase = true) }

    is SystemNoticeMessageUi ->
        noticeText(code).contains(query, ignoreCase = true) ||
            detail?.contains(query, ignoreCase = true) == true

    else -> false
}
