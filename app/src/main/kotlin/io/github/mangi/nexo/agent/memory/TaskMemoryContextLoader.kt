package io.github.mangi.nexo.agent.memory

import io.github.zhh_lgtm.nexo.memory.TaskMemoryItem
import io.github.zhh_lgtm.nexo.memory.TaskMemorySelector
import android.content.Context
import io.github.mangi.nexo.core.AndroidAgentLogger
import io.github.mangi.nexo.core.safeLogType
import io.github.mangi.nexo.data.repository.AgentMemoryRepository
import io.github.zhh_lgtm.nexo.memory.AgentMemoryScope
import io.github.mangi.nexo.fork.learning.LearningDatabase
import kotlinx.coroutines.CancellationException

/** Main and child runs use the same ownership, retrieval, deduplication and total budget. */
internal object TaskMemoryContextLoader {

    suspend fun build(
        context: Context,
        scopes: List<AgentMemoryScope>,
        query: String,
        contextWindow: Int?,
    ): AgentMemoryContext {
        val memoryEnabled = AgentMemoryRepository.isEnabled()
        val allowed = scopes.distinctBy { it.key }
        val keys = allowed.map { it.key }.toSet()
        val items = mutableListOf<TaskMemoryItem>()
        if (memoryEnabled) readSource("reviewed") {
            MemoryReviewRepository(LearningDatabase.get(context)).forPrompt(allowed, query)
        }.orEmpty().forEach {
            val resident = it.layer in setOf("core", "working", "project") ||
                it.scope == AgentMemoryScope.GLOBAL.key && it.layer == "long_term"
            items += TaskMemoryItem(it.id, it.scope, it.content, "${it.source}@${it.updatedAt}", resident, it.topic, it.layer)
        }
        val selection = TaskMemorySelector.select(items, keys, query, contextWindow)
        val omittedHeadings = if (!memoryEnabled) {
            ""
        } else {
            items
                .filter {
                    it.scope in keys &&
                        selection.omitted[it.id] in setOf("budget", "unrelated") &&
                        it.title.isNotBlank()
                }
                .map { "- [${it.layer ?: "memory"}] ${it.title.replace('\n', ' ').trim()}" }
                .distinct()
                .take(16)
                .joinToString("\n")
                .take(600)
        }
        val memory = AgentMemoryContext(
            enabled = memoryEnabled,
            revision = "", byteSize = 0,
            coreContent = selection.render(), coreTruncated = selection.omitted.values.any { it == "budget" },
            headingIndex = omittedHeadings, coreBudgetChars = TaskMemorySelector.coreBudget(contextWindow),
            selectedEntries = selection.selected.map(TaskMemorySelector::render),
            selectedTrace = selection.selected.map {
                SelectedMemoryTrace(it.id, it.scope, it.layer, "reviewed", it.source.substringAfterLast('@').take(64))
            },
        )
        if (!memoryEnabled) return memory.copy(coreContent = "")
        val app = context.applicationContext
        return memory.copy(recordConfirmedUsage = { operationId, request ->
            MemoryPromptUsage.recordConfirmedProviderRequest(app, operationId, request, memory)
        })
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
