package io.github.mangi.nexo.ui.model

import androidx.compose.runtime.Immutable
import io.github.mangi.nexo.ui.components.RoleplayChatUi

internal typealias AgentChatUiState = io.github.mangi.nexo.application.conversation.AgentChatUiState
typealias AgentChatMessageUi = io.github.mangi.nexo.application.conversation.AgentChatMessageUi
typealias UserMessageUi = io.github.mangi.nexo.application.conversation.UserMessageUi
typealias AgentMessageUi = io.github.mangi.nexo.application.conversation.AgentMessageUi
typealias SystemNoticeCode = io.github.mangi.nexo.application.conversation.SystemNoticeCode
typealias SystemNoticeMessageUi = io.github.mangi.nexo.application.conversation.SystemNoticeMessageUi
typealias TokenUsageUi = io.github.mangi.nexo.application.conversation.TokenUsageUi
typealias ThinkingMessageUi = io.github.mangi.nexo.application.conversation.ThinkingMessageUi
typealias RunTraceMessageUi = io.github.mangi.nexo.application.conversation.RunTraceMessageUi
typealias CapabilityUi = io.github.mangi.nexo.application.conversation.CapabilityUi
typealias ToolSummaryMessageUi = io.github.mangi.nexo.application.conversation.ToolSummaryMessageUi
typealias ToolActivityMessageUi = io.github.mangi.nexo.application.conversation.ToolActivityMessageUi
typealias ToolActivityStatusUi = io.github.mangi.nexo.application.conversation.ToolActivityStatusUi
typealias SuggestionChipsMessageUi = io.github.mangi.nexo.application.conversation.SuggestionChipsMessageUi
typealias PendingImageUi = io.github.mangi.nexo.application.conversation.PendingImageUi
typealias PendingFileReferenceUi = io.github.mangi.nexo.application.conversation.PendingFileReferenceUi
internal typealias QueuedMessageUi = io.github.mangi.nexo.application.conversation.QueuedMessageUi
typealias MessageEditUiState = io.github.mangi.nexo.application.conversation.MessageEditUiState

@Immutable
internal data class SkillChoiceUi(val id: String, val name: String)

/** 角色对话在界面上的身份投影；普通对话返回 null。 */
internal fun AgentChatHomeUiState.roleplayChatUi(): RoleplayChatUi? = roleplay?.let {
    RoleplayChatUi(characterName = it.characterName, avatarPath = it.avatarPath, userName = it.userName)
}
