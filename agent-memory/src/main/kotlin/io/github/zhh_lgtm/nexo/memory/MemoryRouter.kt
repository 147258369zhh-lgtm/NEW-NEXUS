package io.github.zhh_lgtm.nexo.memory

data class MemoryRouterCandidate<E : MemoryRetrievalEntry>(
    val entry: E,
    val tier: MemoryTier,
    val domain: MemoryDomain,
    val importance: Double,
    val confidence: Double,
    val stability: Double,
    val accessCount: Int,
    val lastAccessedAt: Long,
    val validFrom: Long,
    val validTo: Long?,
    val sourceRef: String = "",
    val crossProject: Boolean = false,
    val bridgeEntities: List<String> = emptyList(),
    val residentHint: Boolean? = null,
)

data class MemoryRoutedEntry<E : MemoryRetrievalEntry>(
    val candidate: MemoryRouterCandidate<E>,
    val routedScore: Double,
    val renderedText: String,
    val resident: Boolean,
)

data class MemoryRouteResult<E : MemoryRetrievalEntry>(
    val selected: List<MemoryRoutedEntry<E>>,
    val omitted: Map<String, String>,
    val headingIndex: String,
    val coreBudgetChars: Int,
    val totalBudgetChars: Int,
    val retrievalMode: MemoryRetrievalMode,
    val semanticStatus: MemorySemanticStatus,
    val semanticReason: String,
    val crossProjectIncludedCount: Int,
)

/**
 * Memory Router V2: enforces dual-dimension tiering, temporal validity, scope isolation,
 * bounded 1-hop cross-project graph bridging, lifecycle weighting, and prompt budget assembly.
 */
object MemoryRouter {
    private const val CROSS_PROJECT_FACTOR = 0.72

    suspend fun <E : MemoryRetrievalEntry> route(
        candidates: List<MemoryRouterCandidate<E>>,
        allowedScopes: Set<String>,
        query: String,
        contextWindow: Int?,
        now: Long,
        semanticScorer: MemorySemanticScorer<E>? = null,
    ): MemoryRouteResult<E> {
        val totalBudget = TaskMemorySelector.budget(contextWindow)
        val coreBudget = TaskMemorySelector.coreBudget(contextWindow)
        val omitted = linkedMapOf<String, String>()

        val eligible = candidates.filter { c ->
            val e = c.entry
            val inScope = (!c.crossProject && e.scope in allowedScopes) ||
                (c.crossProject && c.bridgeEntities.isNotEmpty() && e.scope !in allowedScopes)
            val temporalValid = e.status == "active" &&
                (e.expiresAt == null || e.expiresAt!! > now) &&
                (c.validTo == null || c.validTo > now) &&
                (c.validFrom == 0L || c.validFrom <= now)
            when {
                !inScope -> {
                    omitted[e.id] = "scope"
                    false
                }
                !temporalValid || e.content.isBlank() -> {
                    omitted[e.id] = "expired_or_inactive"
                    false
                }
                else -> true
            }
        }

        val entryLookup = eligible.associateBy { it.entry.id }
        val retrievalScopes = eligible.map { it.entry.scope }.distinct()
            .mapNotNull { key ->
                runCatching { MemoryAutomationPolicy.parseScope(key) }.getOrNull()
            }
        val retrieval = MemoryHybridRetriever.retrieve(
            entries = eligible.map { it.entry },
            query = query,
            scopes = retrievalScopes,
            now = now,
            limit = eligible.size.coerceAtLeast(1),
            semanticScorer = semanticScorer,
        )
        val retrievalScores = retrieval.entries.associate { it.entry.id to it.explanation.score }

        val ranked = eligible.map { candidate ->
            val e = candidate.entry
            val relevance = retrievalScores[e.id] ?: run {
                val kw = TaskMemorySelector.relevance(query, "${e.topic}\n${e.content}")
                (kw / 6.0).coerceAtMost(0.8)
            }
            val lifecycle = MemoryLifecycleScorer.score(
                importance = candidate.importance,
                confidence = candidate.confidence,
                stability = candidate.stability,
                accessCount = candidate.accessCount,
                lastAccessedAt = candidate.lastAccessedAt,
                updatedAt = e.updatedAt,
                now = now,
            )
            val tierBonus = when (candidate.tier) {
                MemoryTier.L0_CORE -> 0.28
                MemoryTier.L1_LONG_TERM -> 0.14
                MemoryTier.L2_SPECIALIZED -> 0.12
                MemoryTier.L3_EVENT -> 0.04
            }
            val baseScore = 0.55 * relevance + 0.30 * lifecycle + tierBonus
            val finalScore = if (candidate.crossProject) baseScore * CROSS_PROJECT_FACTOR else baseScore
            val resident = !candidate.crossProject && (
                candidate.residentHint ?: (
                    candidate.tier == MemoryTier.L0_CORE ||
                        (e.scope == AgentMemoryScope.GLOBAL.key && candidate.tier == MemoryTier.L1_LONG_TERM) ||
                        (e.scope in allowedScopes && !e.scope.startsWith("conversation:") && candidate.tier == MemoryTier.L2_SPECIALIZED)
                    )
                )
            Triple(candidate, finalScore, resident)
        }.sortedWith(
            compareByDescending<Triple<MemoryRouterCandidate<E>, Double, Boolean>> { it.third && it.first.tier == MemoryTier.L0_CORE }
                .thenByDescending { it.third }
                .thenByDescending { !it.first.crossProject }
                .thenByDescending { it.second }
                .thenByDescending { it.first.entry.updatedAt },
        )

        var remaining = totalBudget
        var coreRemaining = coreBudget
        var crossIncluded = 0
        val seenContent = hashSetOf<String>()
        val selected = mutableListOf<MemoryRoutedEntry<E>>()

        for ((candidate, score, resident) in ranked) {
            val e = candidate.entry
            val dedup = MemoryAutomationPolicy.dedupKey(e.content)
            val hasSignal = (retrievalScores[e.id] ?: 0.0) > 0.0 ||
                TaskMemorySelector.relevance(query, "${e.topic}\n${e.content}") > 0 ||
                query.isBlank()
            val rendered = renderEntry(candidate)
            val size = rendered.length + 2
            val isResidentHere = resident && size <= coreRemaining
            val omitReason = when {
                candidate.crossProject && (!hasSignal || crossIncluded >= 2) -> "unrelated"
                !isResidentHere && !hasSignal -> "unrelated"
                !seenContent.add(dedup) -> "duplicate"
                size > remaining -> "budget"
                else -> null
            }
            if (omitReason != null) {
                omitted[e.id] = omitReason
                continue
            }
            selected += MemoryRoutedEntry(candidate, score, rendered, isResidentHere)
            remaining -= size
            if (isResidentHere) coreRemaining -= size
            if (candidate.crossProject) crossIncluded++
        }

        val headingIndex = eligible
            .asSequence()
            .filter { omitted[it.entry.id] in setOf("budget", "unrelated") && it.entry.topic.isNotBlank() }
            .map { "- [${it.tier.label}·${it.domain.label}] ${it.entry.topic.replace('\n', ' ').trim()}" }
            .distinct()
            .take(16)
            .joinToString("\n")
            .take(600)

        return MemoryRouteResult(
            selected = selected,
            omitted = omitted,
            headingIndex = headingIndex,
            coreBudgetChars = coreBudget,
            totalBudgetChars = totalBudget,
            retrievalMode = if (entryLookup.isEmpty()) MemoryRetrievalMode.KEYWORD_ONLY else retrieval.mode,
            semanticStatus = retrieval.semanticStatus,
            semanticReason = retrieval.semanticReason,
            crossProjectIncludedCount = crossIncluded,
        )
    }

    fun <E : MemoryRetrievalEntry> renderEntry(candidate: MemoryRouterCandidate<E>): String {
        val e = candidate.entry
        val taskRendered = TaskMemorySelector.render(
            TaskMemoryItem(
                id = e.id,
                scope = e.scope,
                content = e.content,
                source = "${e.source}@${e.updatedAt}",
                core = candidate.tier == MemoryTier.L0_CORE,
                title = e.topic,
                layer = MemoryTaxonomy.toLegacyLayer(candidate.tier, candidate.domain),
            ),
        )
        return if (candidate.crossProject && candidate.bridgeEntities.isNotEmpty()) {
            "[跨项目关联·桥接:${candidate.bridgeEntities.joinToString("→")}] $taskRendered"
        } else {
            taskRendered
        }
    }
}
