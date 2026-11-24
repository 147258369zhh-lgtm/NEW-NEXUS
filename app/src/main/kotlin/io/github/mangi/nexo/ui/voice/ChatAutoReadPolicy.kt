package io.github.mangi.nexo.ui.voice

import io.github.mangi.nexo.ui.model.AgentChatMessageUi
import io.github.mangi.nexo.ui.model.AgentMessageUi
import io.github.mangi.nexo.ui.model.SystemNoticeCode
import io.github.mangi.nexo.ui.model.SystemNoticeMessageUi
import io.github.mangi.nexo.ui.model.UserMessageUi

/** Only inspect the current turn. An old, truncated, interrupted or replaced turn must never be read aloud. */
internal object ChatAutoReadPolicy {
    fun streamingId(messages: List<AgentChatMessageUi>): String? {
        for (i in messages.indices.reversed()) when (val row = messages[i]) {
            is AgentMessageUi -> if (row.isStreaming) return row.id
            is UserMessageUi -> return null
            else -> Unit
        }
        return null
    }

    fun completed(messages: List<AgentChatMessageUi>, watched: String): AgentMessageUi? {
        var answer: AgentMessageUi? = null
        for (i in messages.indices.reversed()) when (val row = messages[i]) {
            is UserMessageUi -> return null
            is SystemNoticeMessageUi -> if (row.code == SystemNoticeCode.Stopped ||
                row.code == SystemNoticeCode.RuntimeFailed || row.code == SystemNoticeCode.Interrupted) return null
            is AgentMessageUi -> {
                if (answer == null) answer = row
                if (row.id == watched) return answer.takeIf { !it.isStreaming && it.content.isNotBlank() }
            }
            else -> Unit
        }
        return null
    }
}
