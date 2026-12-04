package io.github.mangi.nexo.ui.components

import io.github.zhh_lgtm.nexo.ui.chat.AgentTimelineEntry
import io.github.mangi.nexo.ui.model.AgentMessageUi
import io.github.mangi.nexo.ui.model.AgentChatMessageUi
import io.github.mangi.nexo.ui.model.TailOverlayList
import io.github.mangi.nexo.ui.model.ThinkingMessageUi
import io.github.mangi.nexo.ui.model.UserMessageUi
import io.github.mangi.nexo.ui.model.ToolActivityMessageUi
import io.github.mangi.nexo.ui.model.ToolActivityStatusUi
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertEquals
import org.junit.Test

class AgentChatTimelineEntriesTest {
    @Test fun verifiedThinkingTailDoesNotReadHistoricalMessages() {
        val history = List<AgentChatMessageUi>(4096) { UserMessageUi("user-$it", "question") } +
            ToolActivityMessageUi("tool", "read_file", ToolActivityStatusUi.Success, "file")
        var reads = 0
        val prefix = object : AbstractList<AgentChatMessageUi>() {
            override val size get() = history.size
            override fun get(index: Int): AgentChatMessageUi { reads++; return history[index] }
        }
        val thinking = ThinkingMessageUi("thinking", "start", true)
        val first = projectChatTimeline(TailOverlayList(prefix, thinking), emptyMap(), null)
        reads = 0
        var current = first
        repeat(512) {
            val next = thinking.copy(content = "chunk-$it")
            current = projectChatTimeline(TailOverlayList(prefix, next), emptyMap(), current)
            assertSame(first.structure, current.structure)
            assertSame(first.streamingMessageIds, current.streamingMessageIds)
            val group = current.entries.last() as AgentTimelineEntry.WorkProcess<AgentChatMessageUi>
            assertEquals(first.entries.last().key, group.key)
            assertSame(next, group.messages.last())
        }
        assertEquals(0, reads)
        val finished = thinking.copy(isStreaming = false)
        current = projectChatTimeline(TailOverlayList(prefix, finished), emptyMap(), current)
        assertEquals(emptySet<String>(), current.streamingMessageIds)
        assertSame(finished, (current.entries.last() as AgentTimelineEntry.WorkProcess<AgentChatMessageUi>).messages.last())
    }

    @Test fun equalSizedChangeInHistoryCannotReuseOldEntriesAndEditHidesBlankReplies() {
        val past = UserMessageUi("past", "original")
        val edited = past.copy(content = "new text")
        val blank = AgentMessageUi("blank", "  ")
        val reply = AgentMessageUi("reply", "result", true)
        val first = projectChatTimeline(listOf(past, reply), emptyMap(), null)
        val next = projectChatTimeline(listOf(edited, reply.copy(content = "more")), emptyMap(), first)
        assertSame(edited, (next.entries.first() as AgentTimelineEntry.Message<AgentChatMessageUi>).message)
        assertEquals(listOf(past), visibleChatMessages(listOf(past, blank, reply), "blank"))
        assertEquals(listOf(past, reply), visibleChatMessages(listOf(past, blank, reply), null))
    }


    @Test fun adjacentParallelMembersAndDifferentRunsKeepTheirOwnWorkGroups() {
        val messages = listOf("a1", "a2", "b1", "a3").map {
            ToolActivityMessageUi(it, "read_file", ToolActivityStatusUi.Success, "file")
        }
        val groups = mapOf("a1" to "run-a", "a2" to "run-a", "b1" to "run-b", "a3" to "run-a-next")
        val entries = messages.toTimelineEntries(workGroups = groups)
        assertEquals(listOf(listOf("a1", "a2"), listOf("b1"), listOf("a3")),
            entries.map { (it as AgentTimelineEntry.WorkProcess<AgentChatMessageUi>).messages.map { message -> message.id } })
        assertEquals(entries.size, entries.map { it.key }.distinct().size)
        val next = messages.toTimelineEntries(previous = entries, workGroups = groups)
        entries.indices.forEach { assertSame(entries[it], next[it]) }
    }

    @Test fun changingAttributionSplitsAnExistingWorkProcessWithoutDuplicateKeys() {
        val messages = listOf("a", "b").map { ThinkingMessageUi(it, "work", isStreaming = false) }
        val previous = messages.toTimelineEntries()
        val next = messages.toTimelineEntries(previous, workGroups = mapOf("a" to "member-a", "b" to "member-b"))
        assertEquals(2, next.size)
        assertEquals(2, next.map { it.key }.distinct().size)
        assertNotSame(previous[0], next[0])
    }

    @Test
    fun unchangedWorkProcessReusesPreviousEntry() {
        val thinking = ThinkingMessageUi(id = "think-1", content = "分析", isStreaming = false)
        val first = listOf(
            UserMessageUi(id = "user-1", content = "问题"),
            thinking,
            AgentMessageUi(id = "agent-1", content = "答", isStreaming = true),
        )
        val previous = first.toTimelineEntries()
        val next = listOf(
            first[0],
            thinking,
            AgentMessageUi(id = "agent-1", content = "答案", isStreaming = true),
        ).toTimelineEntries(previous)

        assertSame(previous[1], next[1])
    }

    @Test
    fun changedWorkProcessMemberCreatesNewEntry() {
        val first = listOf(ThinkingMessageUi(id = "think-1", content = "分析", isStreaming = true))
        val previous = first.toTimelineEntries()
        val next = listOf(
            ThinkingMessageUi(id = "think-1", content = "分析中", isStreaming = true),
        ).toTimelineEntries(previous)

        assertNotSame(previous[0], next[0])
    }

    @Test
    fun prependingTheStartOfAWorkProcessPreservesItsVisibleKey() {
        val partialThinking = ThinkingMessageUi("think-tail", "后续思考", isStreaming = false)
        val answer = AgentMessageUi("answer", "结果")
        val previous = listOf(partialThinking, answer).toTimelineEntries()
        val next = listOf(
            UserMessageUi("user", "问题"),
            ThinkingMessageUi("think-start", "起始思考", isStreaming = false),
            partialThinking,
            answer,
        ).toTimelineEntries(previous)

        assertEquals(previous[0].key, next[1].key)
        assertEquals(previous[1].key, next[2].key)
        assertEquals(2, (next[1] as AgentTimelineEntry.WorkProcess<AgentChatMessageUi>).messages.size)
    }

    @Test
    fun splittingAPreviouslyPrependedGroupDoesNotReuseItsKeyTwice() {
        val first = ThinkingMessageUi("think-first", "起始思考", isStreaming = false)
        val last = ThinkingMessageUi("think-last", "后续思考", isStreaming = false)
        val previous = listOf(first, last).toTimelineEntries(listOf(last).toTimelineEntries())

        val next = listOf(first, AgentMessageUi("answer", "中间结果"), last).toTimelineEntries(previous)

        assertEquals(next.size, next.map { it.key }.distinct().size)
    }
    @Test fun streamedTailPreservesHistoryButPrependAndRegroupRebuildIt() {
        val user = UserMessageUi("user", "question")
        val work = ThinkingMessageUi("work", "reasoning", isStreaming = false)
        var messages = listOf(user, work, AgentMessageUi("answer", "start", isStreaming = true))
        var projection = projectChatTimeline(messages, emptyMap(), null)
        val group = projection.entries[1]
        repeat(1000) {
            val tail = AgentMessageUi("answer", "chunk-$it", isStreaming = true)
            messages = listOf(user, work, tail)
            projection = projectChatTimeline(messages, emptyMap(), projection)
            assertSame(group, projection.entries[1])
            assertSame(tail, (projection.entries.last() as AgentTimelineEntry.Message<AgentChatMessageUi>).message)
        }
        val older = UserMessageUi("older", "history")
        val prepended = projectChatTimeline(listOf(older) + messages, emptyMap(), projection)
        assertSame(older, (prepended.entries.first() as AgentTimelineEntry.Message<AgentChatMessageUi>).message)
        assertSame(group, prepended.entries[2])
        val regrouped = projectChatTimeline(listOf(older) + messages, mapOf("work" to "new-owner"), prepended)
        assertNotSame(group, regrouped.entries[2])
    }

}
