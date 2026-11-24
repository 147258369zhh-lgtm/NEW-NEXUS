package io.github.mangi.nexo.ui.voice

import io.github.mangi.nexo.ui.model.*
import org.junit.Assert.*
import org.junit.Test

class ChatAutoReadPolicyTest {
    @Test fun thousandsOfPreviousMessagesAreNotReadToTrackOrCompleteATail() {
        var reads = 0
        val messages = object : AbstractList<AgentChatMessageUi>() {
            override val size = 10_001
            override fun get(index: Int): AgentChatMessageUi {
                reads++; check(index == lastIndex) { "historical row visited" }
                return AgentMessageUi("tail", "reply", isStreaming = true)
            }
        }
        assertEquals("tail", ChatAutoReadPolicy.streamingId(messages)); assertEquals(1, reads)
        val final = object : AbstractList<AgentChatMessageUi>() {
            override val size = 10_001
            override fun get(index: Int): AgentChatMessageUi { check(index == lastIndex); return AgentMessageUi("tail", "done") }
        }
        assertEquals("done", ChatAutoReadPolicy.completed(final, "tail")?.content)
    }
    @Test fun interruptionOrAnotherUsersTurnNeverSpeaksOldOrUnwatchedContent() {
        val watched = AgentMessageUi("watched", "intermediate"); val answer = AgentMessageUi("final", "done")
        val user = UserMessageUi("user", "next")
        assertEquals(answer, ChatAutoReadPolicy.completed(listOf(user, watched, answer), watched.id))
        assertNull(ChatAutoReadPolicy.completed(listOf(watched, user, answer), watched.id))
        for (failure in listOf(SystemNoticeCode.Stopped, SystemNoticeCode.RuntimeFailed, SystemNoticeCode.Interrupted)) {
            assertNull(ChatAutoReadPolicy.completed(listOf(watched, SystemNoticeMessageUi("s", failure)), watched.id))
        }
        assertNull(ChatAutoReadPolicy.completed(listOf(user, answer), "different-conversation"))
        assertNull(ChatAutoReadPolicy.streamingId(listOf(watched.copy(isStreaming = true), user)))
    }
}
