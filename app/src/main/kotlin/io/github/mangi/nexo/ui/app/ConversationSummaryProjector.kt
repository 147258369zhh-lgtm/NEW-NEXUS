package io.github.mangi.nexo.ui.app

import android.content.Context
import android.text.format.DateFormat
import io.github.mangi.nexo.R
import io.github.mangi.nexo.application.conversation.ConversationBranchLink
import io.github.mangi.nexo.agent.model.AgentFileReferencePolicy
import io.github.mangi.nexo.agent.model.AgentFileReferencePromptCodec
import io.github.mangi.nexo.agent.runtime.GuiControlStatus
import io.github.mangi.nexo.fork.conversations.ConversationExtensionSnapshot
import io.github.mangi.nexo.fork.conversations.IDLE_ARCHIVE_REASON
import io.github.mangi.nexo.fork.conversations.MEETING_CONVERSATION_KIND
import io.github.mangi.nexo.ui.model.AgentChatHomeUiState
import io.github.mangi.nexo.ui.model.AgentChatMessageUi
import io.github.mangi.nexo.ui.model.AgentMessageUi
import io.github.mangi.nexo.ui.model.ConversationKindUi
import io.github.mangi.nexo.ui.model.ConversationModeUi
import io.github.mangi.nexo.ui.model.ConversationSummaryUi
import io.github.mangi.nexo.ui.model.SystemNoticeCode
import io.github.mangi.nexo.ui.model.SystemNoticeMessageUi
import io.github.mangi.nexo.ui.model.ThinkingMessageUi
import io.github.mangi.nexo.ui.model.ToolActivityMessageUi
import io.github.mangi.nexo.ui.model.UserMessageUi
import java.time.Instant
import java.time.LocalDate
import java.util.Locale
import java.util.TimeZone

/** Main-thread sidebar projection. Search filters reuse its ordered rows instead of rebuilding them. */
internal class ConversationSummaryProjector(private val appContext: Context) {
    private val conversationPreviewCache = mutableMapOf<String, Pair<AgentChatMessageUi?, String>>()
    private var previewLocale: String? = null
    private val order = ConversationSummaryOrder()
    private var timeContext: TimeContext? = null
    private var timeFormatter: ConversationTimeLabels.Formatter? = null
    private val conversationTimeLabels = mutableMapOf<String, Pair<Long, String>>()

    private data class TimeContext(val date: LocalDate, val locale: Locale, val zone: TimeZone, val clock24h: Boolean)

    fun project(
        conversationsById: Map<String, AgentChatHomeUiState>,
        conversationTitles: Map<String, String>,
        conversationUpdatedAt: Map<String, Long>,
        conversationPinnedIds: Set<String>,
        conversationMessageActivity: Map<String, Long>,
        conversationExtensions: ConversationExtensionSnapshot,
        conversationBranches: Map<String, ConversationBranchLink>,
        runStore: AgentRunStore,
        noticeText: (SystemNoticeCode) -> String,
    ): List<ConversationSummaryUi> {
        val locale = appContext.resources.configuration.locales[0]
        if (previewLocale != locale.toLanguageTag()) {
            previewLocale = locale.toLanguageTag()
            conversationPreviewCache.clear()
        }
        val now = System.currentTimeMillis()
        val zone = TimeZone.getDefault()
        val context = TimeContext(Instant.ofEpochMilli(now).atZone(zone.toZoneId()).toLocalDate(),
            locale, zone, DateFormat.is24HourFormat(appContext))
        if (timeContext != context) {
            timeContext = context
            conversationTimeLabels.clear()
            timeFormatter = ConversationTimeLabels.Formatter(now, locale, zone, context.clock24h,
                appContext.getString(R.string.time_yesterday), appContext.getString(R.string.time_recent))
        }
        fun lastActiveAt(id: String) = conversationExtensions.conversations[id]?.lastActiveAt ?: conversationUpdatedAt[id] ?: 0L
        val orderResult = order.ids(conversationsById.keys, conversationPinnedIds, ::lastActiveAt)
        if (orderResult.membersChanged) {
            conversationPreviewCache.keys.retainAll(conversationsById.keys)
            conversationTimeLabels.keys.retainAll(conversationsById.keys)
        }
        return orderResult.ids.map { id ->
            val state = conversationsById.getValue(id)
            val extension = conversationExtensions.conversations[id]
            val activeMillis = lastActiveAt(id)
            val lastMessage = state.messages.lastOrNull()
            ConversationSummaryUi(
                id = id,
                title = conversationTitles[id].orEmpty().ifBlank {
                    appContext.getString(R.string.conversation_unnamed)
                },
                preview = conversationPreviewCache[id]?.takeIf { it.first === lastMessage }?.second ?: when (lastMessage) {
                    is UserMessageUi -> AgentFileReferencePromptCodec
                        .parse(lastMessage.content)
                        .let { parsed ->
                            AgentFileReferencePolicy.titleSource(
                                request = parsed.request,
                                references = parsed.references,
                            )
                        }
                    is AgentMessageUi -> lastMessage.content.ifBlank {
                        appContext.getString(R.string.conversation_preview_reasoning)
                    }
                    is SystemNoticeMessageUi -> noticeText(lastMessage.code)
                    is ThinkingMessageUi -> appContext.getString(R.string.conversation_preview_reasoning)
                    is ToolActivityMessageUi -> appContext.getString(
                        R.string.conversation_preview_tool_call,
                        lastMessage.toolName,
                    )
                    else -> appContext.getString(R.string.conversation_preview_empty)
                }.take(MAX_PREVIEW_CHARS).also { conversationPreviewCache[id] = lastMessage to it },
                timeLabel = if (state.isStreaming) {
                    appContext.getString(R.string.time_now)
                } else {
                    conversationTimeLabels[id]?.takeIf { it.first == activeMillis }?.second
                        ?: checkNotNull(timeFormatter).label(activeMillis).also {
                            conversationTimeLabels[id] = activeMillis to it
                        }
                },
                updatedAtMillis = activeMillis,
                lastActivityAtMillis = maxOf(conversationMessageActivity[id] ?: 0L,
                    extension?.lastMessageAt ?: conversationUpdatedAt[id] ?: 0L),
                mode = ConversationModeUi.Chat,
                isPinned = id in conversationPinnedIds,
                characterName = state.roleplay?.characterName ?: state.conversationCharacterName,
                characterAvatarPath = state.roleplay?.avatarPath ?: state.conversationCharacterAvatarPath,
                isActiveRun = state.isStreaming || runStore.activeRunId(id) != null,
                runStatus = when (runStore.guiStatus(id)) {
                    GuiControlStatus.Waiting -> appContext.getString(R.string.run_waiting_for_gui)
                    GuiControlStatus.UserPaused -> appContext.getString(R.string.run_gui_user_paused)
                    else -> null
                },
                folderId = extension?.folderId,
                folderSortOrder = extension?.folderSortOrder ?: 0L,
                kind = if (extension?.kind == MEETING_CONVERSATION_KIND) {
                    ConversationKindUi.Meeting
                } else {
                    ConversationKindUi.Chat
                },
                isArchived = extension?.archivedAt != null,
                isAutoArchived = extension?.archiveReason == IDLE_ARCHIVE_REASON,
                autoArchiveExempt = extension?.autoArchiveExempt == true,
                branchParentConversationId = conversationBranches[id]?.parentConversationId,
                branchFamilyId = conversationBranches[id]?.familyId,
            )
        }
    }

    private companion object {
        const val MAX_PREVIEW_CHARS = 48
    }
}

/** Stable order keyed by effective time and pin. Message/body changes need no reorder. */
internal class ConversationSummaryOrder {
    private data class Key(val id: String, val pinned: Boolean, val time: Long)
    data class Result(val ids: List<String>, val membersChanged: Boolean)
    private var keys = emptyList<Key>()
    private var sorted = emptyList<String>()

    fun ids(input: Set<String>, pinned: Set<String>, time: (String) -> Long): Result {
        if (sameOrderKeys(input, pinned, time)) return Result(sorted, false)
        // Sorting is stable: equal pin/time keys keep the snapshot's original order.
        val membersChanged = keys.size != input.size || keys.any { it.id !in input }
        keys = input.map { Key(it, it in pinned, time(it)) }
        sorted = keys.sortedWith(compareByDescending<Key> { it.pinned }.thenByDescending { it.time }).map { it.id }
        return Result(sorted, membersChanged)
    }

    private fun sameOrderKeys(input: Set<String>, pinned: Set<String>, time: (String) -> Long): Boolean {
        if (input.size != keys.size) return false
        input.forEachIndexed { index, id ->
            val previous = keys[index]
            if (previous.id != id || previous.pinned != (id in pinned) || previous.time != time(id)) return false
        }
        return true
    }
}
