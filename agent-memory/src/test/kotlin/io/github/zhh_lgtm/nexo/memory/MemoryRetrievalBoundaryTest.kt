package io.github.zhh_lgtm.nexo.memory

import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class MemoryRetrievalBoundaryTest {
    private data class Entry(
        override val id: String, override val scope: String,
        override val status: String = "active", override val expiresAt: Long? = null,
        override val topic: String = "周会", override val content: String = "上线日程",
        override val source: String = "决议", override val evidence: String = "约定下周上线",
        override val updatedAt: Long = 99,
    ) : MemoryRetrievalEntry

    @Test fun retrievesOnlyActiveUnexpiredEntriesInReadableScopesEvenWithASemanticScorer() = runBlocking {
        val meeting = AgentMemoryScope.meeting("weekly")
        val allowed = listOf(Entry("meeting", meeting.key), Entry("global", "global"))
        val excluded = listOf(Entry("other", AgentMemoryScope.conversation("chat").key),
            Entry("expired", meeting.key, expiresAt = 100), Entry("pending", meeting.key, status = "pending"))
        val result = MemoryHybridRetriever.retrieve(allowed + excluded, "上线日程", listOf(AgentMemoryScope.GLOBAL, meeting), 100, 10,
            MemorySemanticScorer { _, candidates ->
                assertEquals(allowed, candidates)
                candidates.associate { it.id to 0.8 }
            })
        assertEquals(MemoryRetrievalMode.HYBRID, result.mode)
        assertEquals(allowed, result.entries.map { it.entry })
        assertSame(allowed.first(), result.entries.first().entry)
    }
}
