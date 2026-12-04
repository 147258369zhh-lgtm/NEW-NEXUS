package io.github.mangi.nexo.ui.components

import io.github.mangi.nexo.ui.app.AgentConversationRevisionReducer
import io.github.mangi.nexo.ui.model.AgentChatMessageUi
import io.github.mangi.nexo.ui.model.AgentMessageUi
import io.github.mangi.nexo.ui.model.ThinkingMessageUi
import io.github.mangi.nexo.ui.model.ToolActivityMessageUi
import io.github.mangi.nexo.ui.model.ToolSummaryMessageUi
import io.github.mangi.nexo.ui.model.UserMessageUi
import io.github.zhh_lgtm.nexo.ui.chat.AgentTimelineEntry
import io.github.zhh_lgtm.nexo.ui.chat.ChatTimelineMessageFields
import io.github.zhh_lgtm.nexo.ui.chat.ChatTimelineMessageKind
import io.github.zhh_lgtm.nexo.ui.chat.projectChatTimeline as projectTimeline
import io.github.zhh_lgtm.nexo.ui.chat.resolveFinalResultMessageIds as resolveFinalResults
import io.github.zhh_lgtm.nexo.ui.chat.toTimelineEntries as groupTimeline

internal typealias ChatTimelineProjection = io.github.zhh_lgtm.nexo.ui.chat.ChatTimelineProjection<AgentChatMessageUi>

internal object AgentChatMessageFields : ChatTimelineMessageFields<AgentChatMessageUi> {
    override fun id(message: AgentChatMessageUi): String = message.id

    override fun kind(message: AgentChatMessageUi): ChatTimelineMessageKind = when (message) {
        is UserMessageUi -> ChatTimelineMessageKind.USER
        is AgentMessageUi -> ChatTimelineMessageKind.ASSISTANT
        is ThinkingMessageUi -> ChatTimelineMessageKind.THINKING
        is ToolActivityMessageUi, is ToolSummaryMessageUi -> ChatTimelineMessageKind.TOOL
        else -> ChatTimelineMessageKind.OTHER
    }

    override fun isStreaming(message: AgentChatMessageUi): Boolean = when (message) {
        is AgentMessageUi -> message.isStreaming
        is ThinkingMessageUi -> message.isStreaming
        else -> false
    }
}

internal fun List<AgentChatMessageUi>.toTimelineEntries(
    previous: List<AgentTimelineEntry<AgentChatMessageUi>> = emptyList(),
    workGroups: Map<String, String?> = emptyMap(),
): List<AgentTimelineEntry<AgentChatMessageUi>> = groupTimeline(AgentChatMessageFields, previous, workGroups)

internal fun visibleChatMessages(messages: List<AgentChatMessageUi>, editTarget: String?): List<AgentChatMessageUi> =
    AgentConversationRevisionReducer.visibleMessagesForEdit(messages, editTarget).filter(AgentChatMessageUi::isVisibleChatMessage)

internal fun AgentChatMessageUi.isVisibleChatMessage(): Boolean = this !is AgentMessageUi || content.isNotBlank()

internal fun projectChatTimeline(
    messages: List<AgentChatMessageUi>,
    workGroups: Map<String, String?>,
    previous: ChatTimelineProjection?,
): ChatTimelineProjection = projectTimeline(messages, workGroups, previous, AgentChatMessageFields)

internal fun resolveFinalResultMessageIds(
    messages: List<AgentChatMessageUi>,
    isStreaming: Boolean = false,
): Set<String> = resolveFinalResults(messages, AgentChatMessageFields, isStreaming)
