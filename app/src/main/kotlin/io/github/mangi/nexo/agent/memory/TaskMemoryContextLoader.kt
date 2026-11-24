package io.github.mangi.nexo.agent.memory

import io.github.zhh_lgtm.nexo.memory.TaskMemoryItem
import io.github.zhh_lgtm.nexo.memory.TaskMemorySelector
import android.content.Context
import io.github.mangi.nexo.core.AndroidAgentLogger
import io.github.mangi.nexo.core.safeLogType
import io.github.mangi.nexo.data.repository.AgentMemoryRepository
import io.github.zhh_lgtm.nexo.memory.AgentMemoryScope
import io.github.zhh_lgtm.nexo.memory.TaskMemoryDocumentCache
import io.github.mangi.nexo.fork.learning.LearningDatabase
import kotlinx.coroutines.CancellationException

/** Main and child runs use the same ownership, retrieval, deduplication and total budget. */
internal object TaskMemoryContextLoader {
    private val documents = TaskMemoryDocumentCache()

    suspend fun build(
        context: Context,
        scopes: List<AgentMemoryScope>,
        query: String,
        contextWindow: Int?,
    ): AgentMemoryContext {
        val memoryEnabled = AgentMemoryRepository.isEnabled()
        val allowed = scopes.distinctBy { it.key }
        val keys = allowed.map { it.key }.toSet()
        val snapshots = if (memoryEnabled) allowed.mapNotNull { scope ->
            readSource("document") {
                scope to AgentMemoryRepository.snapshot(scope)
            }
        }.toMap() else emptyMap()
        val items = snapshots.flatMap { (scope, snapshot) ->
            documents.items(scope, snapshot.content, snapshot.revision)
        }.toMutableList()
        if (memoryEnabled) readSource("reviewed") {
            MemoryReviewRepository(LearningDatabase.get(context)).forPrompt(allowed, query)
        }.orEmpty().forEach {
            val resident = it.layer == "core" || it.scope == AgentMemoryScope.GLOBAL.key && it.layer == "long_term"
            items += TaskMemoryItem(it.id, it.scope, it.content, "${it.source}@${it.updatedAt}", resident, it.topic)
        }
        val selection = TaskMemorySelector.select(items, keys, query, contextWindow)
        val global = snapshots[AgentMemoryScope.GLOBAL]
        return AgentMemoryContext(
            enabled = memoryEnabled,
            revision = global?.revision.orEmpty(), byteSize = snapshots.values.sumOf { it.byteSize },
            coreContent = selection.render(), coreTruncated = selection.omitted.values.any { it == "budget" },
            headingIndex = "", coreBudgetChars = TaskMemorySelector.coreBudget(contextWindow),
            selectedEntries = selection.selected.map(TaskMemorySelector::render),
            sourceRevisions = snapshots.entries.associate { it.key.key to it.value.revision },
        ).let { if (memoryEnabled) it else it.copy(coreContent = "") }
    }

    private suspend fun <T> readSource(name: String, block: suspend () -> T): T? = try {
        block()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (failure: Exception) {
        AndroidAgentLogger.warn("Memory $name source unavailable: type=${failure.safeLogType()}")
        null
    }
}
