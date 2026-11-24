package io.github.mangi.nexo.ui.components

import io.github.mangi.nexo.ui.app.AgentConversationRevisionReducer
import io.github.mangi.nexo.ui.model.AgentChatMessageUi
import io.github.mangi.nexo.ui.model.AgentMessageUi
import io.github.mangi.nexo.ui.model.TailOverlayList
import io.github.mangi.nexo.ui.model.ThinkingMessageUi
import io.github.mangi.nexo.ui.model.ToolActivityMessageUi
import io.github.mangi.nexo.ui.model.ToolSummaryMessageUi
import io.github.mangi.nexo.ui.model.UserMessageUi

internal sealed interface AgentTimelineEntry {
    val key: String

    data class Message(
        val message: AgentChatMessageUi,
    ) : AgentTimelineEntry {
        override val key: String = message.id
    }

    data class WorkProcess(
        override val key: String,
        val messages: List<AgentChatMessageUi>,
        val group: String? = null,
    ) : AgentTimelineEntry
}

/**
 * 投影层只替换真正变化的消息实例；工作过程分组若成员实例全部未变，就复用上一版条目，
 * 让已结束的分组在正文流式刷新时保持参数同一性并跳过重组。
 */
internal fun List<AgentChatMessageUi>.toTimelineEntries(
    previous: List<AgentTimelineEntry> = emptyList(),
    workGroups: Map<String, String?> = emptyMap(),
): List<AgentTimelineEntry> = buildList {
    val previousWorkByMessageId = previous.asSequence()
        .filterIsInstance<AgentTimelineEntry.WorkProcess>()
        .flatMap { entry -> entry.messages.asSequence().map { it.id to entry } }
        .toMap()
    val workMessages = mutableListOf<AgentChatMessageUi>()

    fun flushWorkProcess() {
        if (workMessages.isEmpty()) return
        // 历史页可能从同一工作过程的中间开始；前插补齐后保留已显示分组的身份和滚动锚点。
        val messageIds = workMessages.mapTo(HashSet()) { it.id }
        val previousEntry = workMessages.firstNotNullOfOrNull { previousWorkByMessageId[it.id] }
            ?.takeIf { entry -> entry.group == workGroups[workMessages.first().id] && entry.messages.all { it.id in messageIds } }
        val key = previousEntry?.key ?: "work-${workMessages.first().id}"
        val reusable = previousEntry?.takeIf { entry ->
            entry.messages.size == workMessages.size &&
                entry.messages.indices.all { index -> entry.messages[index] === workMessages[index] }
        }
        add(reusable ?: AgentTimelineEntry.WorkProcess(key = key, messages = workMessages.toList(), group = workGroups[workMessages.first().id]))
        workMessages.clear()
    }

    this@toTimelineEntries.forEach { message ->
        if (message.isWorkProcessMessage()) {
            if (workMessages.isNotEmpty() && workGroups[workMessages.last().id] != workGroups[message.id]) {
                flushWorkProcess()
            }
            workMessages += message
        } else {
            flushWorkProcess()
            add(AgentTimelineEntry.Message(message))
        }
    }
    flushWorkProcess()
}

internal fun visibleChatMessages(messages: List<AgentChatMessageUi>, editTarget: String?): List<AgentChatMessageUi> =
    AgentConversationRevisionReducer.visibleMessagesForEdit(messages, editTarget).filter(AgentChatMessageUi::isVisibleChatMessage)

internal fun AgentChatMessageUi.isVisibleChatMessage(): Boolean = this !is AgentMessageUi || content.isNotBlank()

private fun AgentChatMessageUi.streamingId(): String? = when (this) {
    is AgentMessageUi -> id.takeIf { isStreaming }
    is ThinkingMessageUi -> id.takeIf { isStreaming }
    else -> null
}

internal class ChatTimelineProjection(
    val messages: List<AgentChatMessageUi>,
    val workGroups: Map<String, String?>,
    val entries: List<AgentTimelineEntry>,
    // A same-ID tail replacement cannot change timeline keys, indexes or user questions.
    val structure: List<AgentTimelineEntry> = entries,
    val streamingMessageIds: Set<String> = messages.mapNotNullTo(mutableSetOf()) { it.streamingId() },
)

/** Update only the last entry (including a reasoning block inside its work group) when the
 * prefix is proven unchanged. All other transitions still run the grouping/anchoring logic. */
internal fun projectChatTimeline(
    messages: List<AgentChatMessageUi>,
    workGroups: Map<String, String?>,
    previous: ChatTimelineProjection?,
): ChatTimelineProjection {
    val tail = messages.lastOrNull()
    val old = previous?.messages?.lastOrNull()
    if (previous != null && tail != null && old != null && tail.id == old.id &&
        ((tail is AgentMessageUi && old is AgentMessageUi) || (tail is ThinkingMessageUi && old is ThinkingMessageUi)) &&
        workGroups == previous.workGroups && messages.hasSameTimelinePrefix(previous.messages)) {
        val last = previous.entries.lastOrNull()
        val updated = when {
            last is AgentTimelineEntry.Message && last.message === old -> AgentTimelineEntry.Message(tail)
            last is AgentTimelineEntry.WorkProcess && last.messages.lastOrNull() === old ->
                last.copy(messages = last.messages.withTimelineTail(tail))
            else -> null
        }
        if (updated != null) return ChatTimelineProjection(
            messages, workGroups, previous.entries.withTimelineTail(updated), previous.structure,
            if (old.streamingId() == tail.streamingId()) previous.streamingMessageIds
            else messages.mapNotNullTo(mutableSetOf()) { it.streamingId() },
        )
    }
    return ChatTimelineProjection(messages, workGroups, messages.toTimelineEntries(previous?.entries.orEmpty(), workGroups))
}

private fun List<AgentChatMessageUi>.hasSameTimelinePrefix(other: List<AgentChatMessageUi>): Boolean =
    size == other.size && ((this is TailOverlayList && other is TailOverlayList && prefix === other.prefix) ||
        (0 until lastIndex).all { this[it] === other[it] })

private fun <T> List<T>.withTimelineTail(tail: T): List<T> =
    TailOverlayList((this as? TailOverlayList)?.prefix ?: subList(0, lastIndex), tail)

internal fun AgentTimelineEntry.contentType(): Any = when (this) {
    is AgentTimelineEntry.WorkProcess -> AgentTimelineEntry.WorkProcess::class
    is AgentTimelineEntry.Message -> message::class
}

private fun AgentChatMessageUi.isWorkProcessMessage(): Boolean =
    this is ThinkingMessageUi || this is ToolActivityMessageUi || this is ToolSummaryMessageUi

/**
 * 一轮对话（两条用户消息之间）里最后一条 Agent 正文视为最终结果，其余为中间步骤。
 * 流式传输期间当前轮次尚未结束，最后一轮不标记，等传输结束后复制按钮才出现；
 * 之前已结束轮次的最终结果不受影响。
 */
internal fun resolveFinalResultMessageIds(
    messages: List<AgentChatMessageUi>,
    isStreaming: Boolean = false,
): Set<String> {
    val ids = LinkedHashSet<String>()
    var lastAgentMessageId: String? = null
    messages.forEach { message ->
        when (message) {
            is UserMessageUi -> {
                lastAgentMessageId?.let(ids::add)
                lastAgentMessageId = null
            }
            is AgentMessageUi -> lastAgentMessageId = message.id
            else -> Unit
        }
    }
    if (!isStreaming) {
        lastAgentMessageId?.let(ids::add)
    }
    return ids
}
