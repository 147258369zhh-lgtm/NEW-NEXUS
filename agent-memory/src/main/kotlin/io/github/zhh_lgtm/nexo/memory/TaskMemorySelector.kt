package io.github.zhh_lgtm.nexo.memory

data class TaskMemoryItem(
    val id: String,
    val scope: String,
    val content: String,
    val source: String,
    val core: Boolean = false,
    val title: String = "",
    val layer: String? = null,
)

data class TaskMemorySelection(val selected: List<TaskMemoryItem>, val omitted: Map<String, String>) {
    fun render(): String = selected.joinToString("\n\n", transform = TaskMemorySelector::render)
}

/** Deterministic lexical fallback: scope filtering precedes ranking, and entries never get cut. */
object TaskMemorySelector {
    fun budget(contextWindow: Int?): Int = ((contextWindow?.takeIf { it > 0 } ?: 16_000) / 24).coerceAtMost(8000)
    fun coreBudget(contextWindow: Int?): Int = (budget(contextWindow) / 2).coerceAtMost(1200)
    fun render(item: TaskMemoryItem): String {
        val source = when {
            item.source.startsWith("MEMORY.md@") -> "MEMORY.md@" + item.source.removePrefix("MEMORY.md@").take(8)
            "/run:" in item.source -> "run@" + item.source.substringAfterLast("/run:").take(8)
            "/message:" in item.source -> "message@" + item.source.substringAfterLast("/message:").take(8)
            else -> item.source
        }
        // Compact labels are for prompt context only; tools and storage keep full provenance.
        val scope = item.scope.substringAfter(':', "").takeIf { it.length > 12 }
            ?.let { item.scope.substringBefore(':') + ":" + it.take(8) } ?: item.scope
        val body = if (item.title.isBlank() || item.content.startsWith(item.title)) item.content else "${item.title}\n${item.content}"
        return "[$scope · $source] $body"
    }

    fun select(items: List<TaskMemoryItem>, scopes: Set<String>, query: String, contextWindow: Int?): TaskMemorySelection {
        var remaining = budget(contextWindow)
        var coreRemaining = coreBudget(contextWindow)
        val seen = mutableSetOf<String>()
        val omitted = linkedMapOf<String, String>()
        val selected = mutableListOf<TaskMemoryItem>()
        val eligible = items.filter { item ->
            (item.scope in scopes).also { if (!it) omitted[item.id] = "scope" }
        }.filter { it.content.isNotBlank() }
        val queryTerms = terms(query)
        val ranked = eligible.map { it to relevance(queryTerms, it.title + "\n" + it.content) }
            .sortedWith(compareByDescending<Pair<TaskMemoryItem, Int>> { it.first.core }
                .thenByDescending { it.first.core && it.first.scope != "global" }
                .thenByDescending { it.second }
                .thenByDescending { it.first.scope != "global" })
        ranked.forEach { (item, score) ->
            val size = render(item).length + 2
            val resident = item.core && size <= coreRemaining
            val key = MemoryAutomationPolicy.dedupKey(item.content)
            val reason = when {
                !resident && score == 0 -> "unrelated"
                key in seen -> "duplicate"
                size > remaining -> "budget"
                else -> null
            }
            if (reason != null) omitted[item.id] = reason else {
                selected += item
                seen += key
                remaining -= size
                if (resident) coreRemaining -= size
            }
        }
        return TaskMemorySelection(selected, omitted)
    }

    fun relevance(query: String, text: String): Int = relevance(terms(query), text)

    private data class QueryTerms(val normalized: String, val tokens: List<String>)
    private val tokenPattern = Regex("[a-z0-9_./:-]{2,}|[\\u4e00-\\u9fff]{2,}")

    private fun terms(query: String): QueryTerms {
        val normalized = query.take(2000).lowercase().trim()
        val tokens = tokenPattern.findAll(normalized).flatMap { match ->
            if (match.value.first() in '\u4e00'..'\u9fff') match.value.windowed(2).asSequence() else sequenceOf(match.value)
        }.filterNot { it in stopWords }.distinct().take(80).toList()
        return QueryTerms(normalized, tokens)
    }

    private fun relevance(query: QueryTerms, text: String): Int {
        if (query.normalized.isBlank()) return 0
        val haystack = text.lowercase()
        return query.tokens.count { haystack.contains(it) } + if (haystack.contains(query.normalized)) 4 else 0
    }

    private val stopWords = setOf("the", "and", "for", "with", "this", "that", "please", "任务", "进行", "请你", "我们", "当前", "需要")

    private val bullet = Regex("^(?:[-*+] |\\d+\\. ).+")

    /** A bullet (including its indented continuation) or paragraph is the smallest portable unit. */
    fun documentItems(scope: String, markdown: String, revision: String): List<TaskMemoryItem> {
        var heading = "前言"
        var core = false
        val result = mutableListOf<TaskMemoryItem>()
        val body = StringBuilder()
        fun flush() {
            val content = body.toString().trim()
            if (content.isNotEmpty()) result += TaskMemoryItem("$scope:doc:${result.size}", scope, content,
                "MEMORY.md@$revision", core, heading,
                MemoryLayer.entries.firstOrNull { it.heading == heading }?.name?.lowercase())
            body.clear()
        }
        markdown.lineSequence().forEach { line ->
            when {
                line.startsWith("# ") -> { flush(); heading = line.removePrefix("# ").trim(); core = heading == MemoryLayer.CORE.heading }
                line.isBlank() -> flush()
                bullet.matches(line) -> { flush(); body.appendLine(line) }
                else -> body.appendLine(line)
            }
        }
        flush()
        return result
    }
}
