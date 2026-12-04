package io.github.mangi.nexo.agent.memory

import android.content.Context
import io.github.mangi.nexo.core.AndroidAgentLogger
import io.github.mangi.nexo.core.safeLogType
import io.github.mangi.nexo.data.repository.AgentMemoryRepository
import io.github.mangi.nexo.fork.learning.LearningDatabase
import io.github.zhh_lgtm.nexo.memory.AgentMemoryScope
import io.github.zhh_lgtm.nexo.memory.AgentMemoryScopeType
import io.github.zhh_lgtm.nexo.memory.MemoryRouter
import io.github.zhh_lgtm.nexo.memory.MemoryRouterCandidate
import io.github.zhh_lgtm.nexo.memory.TaskMemorySelector
import kotlinx.coroutines.CancellationException

/** Main and child runs use the same ownership, retrieval, deduplication, routing, and total budget. */
internal object TaskMemoryContextLoader {

    suspend fun build(
        context: Context,
        scopes: List<AgentMemoryScope>,
        query: String,
        contextWindow: Int?,
        includeCrossProject: Boolean = true,
    ): AgentMemoryContext {
        val memoryEnabled = AgentMemoryRepository.isEnabled()
        val allowed = scopes.distinctBy { it.key }
        val keys = allowed.map { it.key }.toSet()
        if (!memoryEnabled) {
            return AgentMemoryContext(
                enabled = false,
                revision = "",
                byteSize = 0,
                coreContent = "",
                coreTruncated = false,
                headingIndex = "",
                coreBudgetChars = TaskMemorySelector.coreBudget(contextWindow),
                selectedEntries = emptyList(),
                selectedTrace = emptyList(),
            )
        }

        val db = LearningDatabase.get(context)
        val repository = MemoryReviewRepository(db)
        val primaryEntries = readSource("reviewed") {
            repository.forPrompt(allowed, query)
        }.orEmpty()

        val candidates = mutableListOf<MemoryRouterCandidate<MemoryEntry>>()
        primaryEntries.forEach { entry ->
            candidates += entry.toRouterCandidate(crossProject = false, bridgeEntities = emptyList())
        }

        val allowCrossProject = includeCrossProject && allowed.any { it.type == AgentMemoryScopeType.PROJECT }
        if (allowCrossProject) {
            val neighbors = readSource("graph") {
                MemoryGraphRepository(db).findCrossProjectNeighbors(query = query, primaryScopes = keys, limit = 3)
            }.orEmpty().filter { it.entry.scope.startsWith("project:") }
            neighbors.forEach { neighbor ->
                candidates += neighbor.entry.toRouterCandidate(
                    crossProject = true,
                    bridgeEntities = neighbor.bridgeEntities,
                )
            }
        }

        val semanticScorer = readSource("semantic") { SqliteEmbeddingSemanticScorer.ifAvailable(context) }
        val routed = MemoryRouter.route(
            candidates = candidates,
            allowedScopes = keys,
            query = query,
            contextWindow = contextWindow,
            now = System.currentTimeMillis(),
            semanticScorer = semanticScorer,
        )

        val app = context.applicationContext
        val memory = AgentMemoryContext(
            enabled = true,
            revision = "",
            byteSize = 0,
            coreContent = routed.selected.joinToString("\n\n") { it.renderedText },
            coreTruncated = routed.omitted.values.any { it == "budget" },
            headingIndex = routed.headingIndex,
            coreBudgetChars = routed.coreBudgetChars,
            selectedEntries = routed.selected.map { it.renderedText },
            selectedTrace = routed.selected.map { item ->
                val e = item.candidate.entry
                SelectedMemoryTrace(e.id, e.scope, e.layer, "reviewed", e.updatedAt.toString())
            },
        )
        return memory.copy(recordConfirmedUsage = { operationId, request ->
            MemoryPromptUsage.recordConfirmedProviderRequest(app, operationId, request, memory)
        })
    }

    private fun MemoryEntry.toRouterCandidate(
        crossProject: Boolean,
        bridgeEntities: List<String>,
    ): MemoryRouterCandidate<MemoryEntry> = MemoryRouterCandidate(
        entry = this,
        tier = resolvedTier(),
        domain = resolvedDomain(),
        importance = importance,
        confidence = confidence,
        stability = stability,
        accessCount = accessCount,
        lastAccessedAt = lastAccessedAt,
        validFrom = effectiveValidFrom(),
        validTo = validTo,
        sourceRef = effectiveSourceRef(),
        crossProject = crossProject,
        bridgeEntities = bridgeEntities,
        residentHint = if (crossProject) false else (
            layer in setOf("core", "working", "project") ||
                (scope == AgentMemoryScope.GLOBAL.key && layer == "long_term")
            ),
    )

    private suspend fun <T> readSource(name: String, block: suspend () -> T): T? = try {
        block()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (failure: Exception) {
        AndroidAgentLogger.warn("Memory $name source unavailable: type=${failure.safeLogType()}")
        null
    }
}
