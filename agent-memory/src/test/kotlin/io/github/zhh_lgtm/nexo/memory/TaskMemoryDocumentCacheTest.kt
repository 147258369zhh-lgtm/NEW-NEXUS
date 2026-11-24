package io.github.zhh_lgtm.nexo.memory

import org.junit.Assert.*
import org.junit.Test

class TaskMemoryDocumentCacheTest {
    @Test fun countsActualSplitsAcrossQueriesScopesAndChanges() {
        val work = mutableListOf<Pair<String, String>>()
        val cache = TaskMemoryDocumentCache { key, md, rev ->
            work += key to rev
            TaskMemorySelector.documentItems(key, md, rev)
        }
        val chat = AgentMemoryScope.conversation("same")
        val room = AgentMemoryScope.meeting("same")
        val markdown = "- alpha\n- beta"
        fun render(scope: AgentMemoryScope, query: String) = TaskMemorySelector.select(
            cache.items(scope, markdown, "v1"), setOf(scope.key), query, 16000).render()
        repeat(8) {
            assertTrue(render(chat, "alpha").let { "alpha" in it && "beta" !in it })
            assertTrue(render(chat, "beta").let { "beta" in it && "alpha" !in it })
        }
        assertTrue(room.key in render(room, "alpha")) // identical bytes/revision, different owner
        assertEquals("- gamma", cache.items(chat, "- gamma", "v2").single().content)
        assertTrue(room.key in render(room, "beta"))
        assertTrue("alpha" in render(chat, "alpha")) // restoring old bytes must not hit a stale revision
        assertEquals(listOf(chat.key to "v1", room.key to "v1", chat.key to "v2", chat.key to "v1"), work)
    }

    @Test fun evictsLeastRecentlyUsedAndDoesNotRetainOversizeOrFragmentedDocuments() {
        var splits = 0
        val cache = TaskMemoryDocumentCache { key, md, rev -> ++splits; TaskMemorySelector.documentItems(key, md, rev) }
        fun load(id: Int, text: String = "- item", revision: String = "1") =
            cache.items(AgentMemoryScope.task("task$id"), text, revision)
        repeat(16) { load(it) }; load(0); load(16); load(0); load(1)
        assertEquals(18, splits)
        for (oversize in listOf("x".repeat(32769), "- x\n".repeat(513))) {
            repeat(2) { load(0, oversize, "big") }; load(0)
        }
        assertEquals(24, splits)
    }
}
