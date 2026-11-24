package io.github.zhh_lgtm.nexo.memory

/** Process-local split results only. The caller reads the current file and its content hash on every load. */
class TaskMemoryDocumentCache internal constructor(
    private val split: (String, String, String) -> List<TaskMemoryItem>,
) {
    constructor() : this(TaskMemorySelector::documentItems)

    private data class Parsed(val revision: String, val items: List<TaskMemoryItem>)
    private val parsed = object : LinkedHashMap<String, Parsed>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Parsed>?) = size > 16
    }

    fun items(scope: AgentMemoryScope, markdown: String, revision: String): List<TaskMemoryItem> {
        val key = scope.key
        // Do not retain or serialize expensive parses of large or highly fragmented documents.
        if (markdown.length > 32_768) {
            synchronized(parsed) { parsed.remove(key) }
            return split(key, markdown, revision)
        }
        synchronized(parsed) {
            parsed[key]?.takeIf { it.revision == revision }?.let { return it.items }
            parsed.remove(key)
            val items = split(key, markdown, revision)
            if (items.size <= 512) parsed[key] = Parsed(revision, items)
            return items
        }
    }
}
