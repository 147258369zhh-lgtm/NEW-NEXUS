package io.github.mangi.nexo.agent.memory

import androidx.room.withTransaction
import io.github.mangi.nexo.fork.learning.LearningDatabase
import io.github.mangi.nexo.fork.learning.LearningPolicy
import io.github.zhh_lgtm.nexo.kernel.api.TemporalKnowledgeEdge
import io.github.zhh_lgtm.nexo.memory.MemoryEntityExtractor
import io.github.zhh_lgtm.nexo.memory.MemoryGraphEdge
import io.github.zhh_lgtm.nexo.memory.MemoryGraphLayoutEngine
import io.github.zhh_lgtm.nexo.memory.MemoryGraphNode
import io.github.zhh_lgtm.nexo.memory.MemoryGraphNodeKind
import io.github.zhh_lgtm.nexo.memory.MemoryGraphSnapshot
import io.github.zhh_lgtm.nexo.memory.MemoryGraphTriple
import io.github.zhh_lgtm.nexo.memory.MemoryTemporalGraphQuery

internal data class CrossProjectNeighbor(
    val entry: MemoryEntry,
    val bridgeEntities: List<String>,
    val graphBoost: Double = 0.0,
)

/** SQLite-backed entity graph & 1-hop cross-project associative bridge for Memory V2 & Obsidian Graph UI. */
internal class MemoryGraphRepository(
    private val db: LearningDatabase,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val dao = db.memoryDao()

    suspend fun syncEntry(
        entry: MemoryEntry,
        extraTriples: List<MemoryGraphTriple> = emptyList(),
        scopeLabel: String? = null,
    ) {
        if (entry.status == "forgotten") {
            dao.deleteEdgesForEntry(entry.id)
            return
        }
        if (entry.status != "active") {
            dao.closeEdgesForEntry(entry.id, entry.validTo ?: clock())
            return
        }
        val triples = (MemoryEntityExtractor.extract(entry.topic, entry.content, entry.scope, scopeLabel) + extraTriples)
            .distinctBy { "${MemoryEntityExtractor.canonicalize(it.source)}|${it.relation}|${MemoryEntityExtractor.canonicalize(it.target)}" }
        syncEntryInternal(entry, triples)
    }

    suspend fun closeEdgesForEntry(entryId: String, closedAt: Long = clock()): Int =
        dao.closeEdgesForEntry(entryId, closedAt)

    suspend fun edgesValidAt(atMs: Long = clock()): List<TemporalKnowledgeEdge> =
        dao.edgesValidAt(atMs).map { it.toTemporalContract() }

    suspend fun allTemporalEdges(): List<TemporalKnowledgeEdge> =
        dao.allEdges().map { it.toTemporalContract() }

    /**
     * Computes same-scope temporal-graph activation boost for Layer 3 hybrid recall.
     * Matches query terms to known entity nodes, then scores active edges at [atMs] within [primaryScopes].
     */
    suspend fun temporalGraphBoost(
        query: String,
        primaryScopes: Set<String>,
        atMs: Long = clock(),
    ): Map<String, Double> {
        if (query.isBlank() || primaryScopes.isEmpty()) return emptyMap()
        val queryTokens = buildSet {
            Regex("""[A-Za-z0-9_+.-]{2,}|[\u4e00-\u9fff]{2,}""").findAll(query).forEach { m ->
                val clean = MemoryEntityExtractor.canonicalize(m.value)
                if (clean.length >= 2) add(clean)
            }
            MemoryLexicalIndex.query(query).forEach { token ->
                val clean = MemoryEntityExtractor.canonicalize(token.substringAfter(':'))
                if (clean.length >= 2) add(clean)
            }
        }
        if (queryTokens.isEmpty()) return emptyMap()
        val entities = dao.allEntities()
        if (entities.isEmpty()) return emptyMap()
        val entityById = entities.associateBy { it.id }
        val seedEntityIds = entities.asSequence()
            .filter { ent ->
                ent.kind != "project" && matchesAnyQueryToken(ent.canonicalName, queryTokens)
            }
            .map { it.id }
            .toSet()
        if (seedEntityIds.isEmpty()) return emptyMap()
        val validEdges = dao.edgesValidAt(atMs)
            .asSequence()
            .filter { it.scope in primaryScopes }
            .map { edge ->
                MemoryGraphEdge(
                    id = edge.id,
                    sourceId = edge.sourceEntityId,
                    targetId = edge.targetEntityId,
                    relation = edge.relation,
                    weight = edge.weight,
                    entryId = edge.entryId,
                    active = edge.validTo == null || edge.validTo > atMs,
                    crossScope = false,
                    validFrom = edge.validFrom,
                    validTo = edge.validTo,
                    observedAt = edge.createdAt,
                )
            }
            .toList()
        val directBoosts = MemoryTemporalGraphQuery.activationBoostForEntries(validEdges, seedEntityIds, atMs)
        // Expand 1 hop across non-project bridge entities connected via active edges in primaryScopes so
        // graph-linked memories with zero raw lexical overlap can also surface into Layer 3 recall.
        val neighborEntityIds = buildSet {
            for (edge in validEdges) {
                val srcSeed = edge.sourceId in seedEntityIds
                val dstSeed = edge.targetId in seedEntityIds
                if (srcSeed && !dstSeed && entityById[edge.targetId]?.kind != "project") add(edge.targetId)
                if (dstSeed && !srcSeed && entityById[edge.sourceId]?.kind != "project") add(edge.sourceId)
            }
        }
        if (neighborEntityIds.isEmpty()) return directBoosts
        val neighborBoosts = MemoryTemporalGraphQuery.activationBoostForEntries(validEdges, neighborEntityIds, atMs)
        val combined = linkedMapOf<String, Double>()
        directBoosts.forEach { (id, score) -> combined[id] = score }
        neighborBoosts.forEach { (id, score) ->
            val damped = (score * 0.85).coerceIn(0.0, 1.0)
            combined[id] = maxOf(combined[id] ?: 0.0, damped)
        }
        return combined
    }

    internal suspend fun syncEntryInTransaction(
        entry: MemoryEntry,
        triples: List<MemoryGraphTriple>,
    ) {
        syncEntryInternal(entry, triples)
    }

    private suspend fun syncEntryInternal(entry: MemoryEntry, triples: List<MemoryGraphTriple>) {
        if (entry.status == "forgotten") {
            dao.deleteEdgesForEntry(entry.id)
            return
        }
        val now = clock()
        if (entry.status != "active") {
            dao.closeEdgesForEntry(entry.id, entry.validTo ?: now)
            return
        }
        dao.closeEdgesForEntry(entry.id, now)
        if (triples.isEmpty()) return
        val canonicalNames = triples.flatMap {
            listOf(MemoryEntityExtractor.canonicalize(it.source), MemoryEntityExtractor.canonicalize(it.target))
        }.filter { it.length >= 2 }.distinct()
        if (canonicalNames.isEmpty()) return

        val existing = canonicalNames.chunked(400).flatMap { dao.entitiesByCanonicalNames(it) }
            .associateBy { it.canonicalName }

        val nodesToUpsert = linkedMapOf<String, MemoryEntityNode>()
        fun ensureNode(rawName: String, kind: String): MemoryEntityNode? {
            val canonical = MemoryEntityExtractor.canonicalize(rawName)
            if (canonical.length < 2) return null
            val current = nodesToUpsert[canonical] ?: existing[canonical]
            val node = if (current != null) {
                current.copy(
                    displayName = if (rawName.length >= current.displayName.length) rawName.trim() else current.displayName,
                    mentionCount = current.mentionCount + 1,
                    updatedAt = now,
                )
            } else {
                MemoryEntityNode(
                    id = "ent:" + LearningPolicy.evidenceHash(canonical).take(24),
                    canonicalName = canonical,
                    displayName = rawName.trim().take(48),
                    kind = kind,
                    scope = entry.scope,
                    mentionCount = 1,
                    updatedAt = now,
                )
            }
            nodesToUpsert[canonical] = node
            return node
        }

        val edges = triples.mapNotNull { t ->
            val src = ensureNode(t.source, t.sourceType) ?: return@mapNotNull null
            val dst = ensureNode(t.target, t.targetType) ?: return@mapNotNull null
            if (src.id == dst.id) return@mapNotNull null
            MemoryEntityEdge(
                id = "edge:" + LearningPolicy.evidenceHash("${entry.id}|${src.id}|${t.relation}|${dst.id}").take(28),
                sourceEntityId = src.id,
                targetEntityId = dst.id,
                relation = t.relation.trim().take(32),
                weight = t.weight.coerceIn(0.2, 2.0),
                entryId = entry.id,
                scope = entry.scope,
                validFrom = entry.effectiveValidFrom(),
                validTo = entry.validTo,
                createdAt = now,
            )
        }
        if (nodesToUpsert.isNotEmpty()) dao.upsertEntities(nodesToUpsert.values.toList())
        if (edges.isNotEmpty()) dao.insertEdges(edges)
    }

    suspend fun backfillMissingGraphData(scopeNames: Map<String, String> = emptyMap()): Int {
        val now = clock()
        val missingIds = dao.entryIdsWithoutEdges(limit = 200)
        if (missingIds.isEmpty()) return 0
        var indexed = 0
        db.withTransaction {
            for (id in missingIds) {
                val entry = dao.entry(id) ?: continue
                if (entry.status != "active" || (entry.expiresAt != null && entry.expiresAt <= now)) continue
                val triples = MemoryEntityExtractor.extract(entry.topic, entry.content, entry.scope, scopeNames[entry.scope])
                if (triples.isNotEmpty()) {
                    syncEntryInternal(entry, triples)
                    indexed++
                }
            }
        }
        return indexed
    }

    /**
     * Traverses 1-hop shared entities from query terms or in-scope memories into active entries in
     * other scopes. Strictly bounded and explicitly annotated with bridging entity labels.
     */
    suspend fun findCrossProjectNeighbors(
        query: String,
        primaryScopes: Set<String>,
        allActive: List<MemoryEntry>? = null,
        limit: Int = 4,
    ): List<CrossProjectNeighbor> {
        val queryTokens = buildSet {
            Regex("""[A-Za-z0-9_+.-]{2,}|[\u4e00-\u9fff]{2,}""").findAll(query).forEach { m ->
                val clean = MemoryEntityExtractor.canonicalize(m.value)
                if (clean.length >= 2) add(clean)
            }
            MemoryLexicalIndex.query(query).forEach { token ->
                val clean = MemoryEntityExtractor.canonicalize(token.substringAfter(':'))
                if (clean.length >= 2) add(clean)
            }
        }.toList()
        val now = clock()
        val active = (allActive ?: dao.entries().filter {
            it.status == "active" && (it.expiresAt == null || it.expiresAt > now) && (it.validTo == null || it.validTo > now)
        })
        if (active.isEmpty()) return emptyList()
        val activeById = active.associateBy { it.id }

        val seedCanonical = linkedSetOf<String>()
        active.asSequence()
            .filter { it.scope in primaryScopes }
            .take(32)
            .forEach { entry ->
                MemoryEntityExtractor.extract(entry.topic, entry.content, entry.scope).forEach { triple ->
                    val cs = MemoryEntityExtractor.canonicalize(triple.source)
                    val ct = MemoryEntityExtractor.canonicalize(triple.target)
                    if (triple.sourceType != "project" && cs.length >= 2) seedCanonical += cs
                    if (triple.targetType != "project" && ct.length >= 2) seedCanonical += ct
                }
            }
        if (seedCanonical.isEmpty()) return emptyList()

        val allEntities = dao.allEntities()
        if (allEntities.isEmpty()) return emptyList()
        // True 1-hop bridge: match ONLY entities already grounded in primaryScopes (not standalone topics in unrelated scopes)
        val matchedEntities = allEntities.filter { ent ->
            ent.kind != "project" && ent.canonicalName in seedCanonical
        }
        if (matchedEntities.isEmpty()) return emptyList()

        val matchedIds = matchedEntities.mapTo(hashSetOf()) { it.id }
        val entityById = allEntities.associateBy { it.id }
        val hitEdges = matchedIds.chunked(300).flatMap { dao.edgesByEntityIds(it) }

        val bridgesByEntry = linkedMapOf<String, LinkedHashSet<MemoryEntityNode>>()
        for (edge in hitEdges) {
            if (edge.scope in primaryScopes) continue
            val targetEntry = activeById[edge.entryId] ?: continue
            if (targetEntry.scope in primaryScopes) continue
            val matchedSet = bridgesByEntry.getOrPut(targetEntry.id) { linkedSetOf() }
            if (edge.sourceEntityId in matchedIds) entityById[edge.sourceEntityId]?.let { matchedSet += it }
            if (edge.targetEntityId in matchedIds) entityById[edge.targetEntityId]?.let { matchedSet += it }
        }

        data class ScoredNeighbor(
            val neighbor: CrossProjectNeighbor,
            val queryScore: Int,
            val queryBridgeHits: Int,
        )

        return bridgesByEntry.entries
            .mapNotNull { (entryId, matchedNodes) ->
                val entry = activeById[entryId] ?: return@mapNotNull null
                val queryMatchedNodes = if (queryTokens.isEmpty()) {
                    emptyList()
                } else {
                    matchedNodes.filter { matchesAnyQueryToken(it.canonicalName, queryTokens) }
                }
                val queryBridgeHits = queryMatchedNodes.size
                val entryCanonical = MemoryEntityExtractor.canonicalize("${entry.topic} ${entry.content}")
                val queryEntryHits = if (queryTokens.isEmpty()) {
                    0
                } else {
                    queryTokens.count { token -> entryCanonical.contains(token) }
                }
                val queryScore = queryBridgeHits * 3 + queryEntryHits
                if (queryTokens.isNotEmpty() && queryScore == 0) return@mapNotNull null
                val prioritizedBridges = (queryMatchedNodes + matchedNodes)
                    .distinctBy { it.id }
                    .map { it.displayName }
                    .take(3)
                val boost = if (queryBridgeHits > 0) (0.25 + 0.12 * queryBridgeHits).coerceAtMost(0.75) else 0.0
                ScoredNeighbor(
                    neighbor = CrossProjectNeighbor(
                        entry = entry,
                        bridgeEntities = prioritizedBridges,
                        graphBoost = boost,
                    ),
                    queryScore = queryScore,
                    queryBridgeHits = queryBridgeHits,
                )
            }
            .sortedWith(
                compareByDescending<ScoredNeighbor> { it.queryScore }
                    .thenByDescending { it.queryBridgeHits }
                    .thenByDescending { it.neighbor.bridgeEntities.size }
                    .thenByDescending { it.neighbor.entry.importance }
                    .thenByDescending { it.neighbor.entry.updatedAt },
            )
            .take(limit)
            .map { it.neighbor }
    }

    private fun matchesAnyQueryToken(canonicalName: String, queryTokens: Collection<String>): Boolean =
        queryTokens.any { token ->
            canonicalName == token ||
                (token.length >= 3 && canonicalName.contains(token)) ||
                (canonicalName.length >= 3 && token.contains(canonicalName))
        }

    suspend fun buildGraphSnapshot(
        scopeNames: Map<String, String> = emptyMap(),
        includeArchived: Boolean = false,
        maxNodes: Int = 220,
    ): MemoryGraphSnapshot {
        val now = clock()
        val allEntries = dao.entries().filter { it.status != "forgotten" }
        val visibleEntries = allEntries.filter { entry ->
            when {
                entry.status == "active" -> (entry.expiresAt == null || entry.expiresAt > now) && (entry.validTo == null || entry.validTo > now)
                includeArchived -> entry.status in setOf("superseded", "archived")
                else -> false
            }
        }
        val activeIds = visibleEntries.map { it.id }.toSet()
        val rawEdges = (if (includeArchived) dao.allEdges() else dao.edgesValidAt(now))
            .filter { it.entryId in activeIds }
        val entitiesById = dao.allEntities().associateBy { it.id }

        val nodesById = linkedMapOf<String, MemoryGraphNode>()
        val graphEdges = mutableListOf<MemoryGraphEdge>()

        // Add primary memory nodes
        visibleEntries
            .sortedWith(compareByDescending<MemoryEntry> { it.importance }.thenByDescending { it.accessCount }.thenByDescending { it.updatedAt })
            .take(maxNodes)
            .forEach { entry ->
                val memNodeId = "mem:${entry.id}"
                nodesById[memNodeId] = MemoryGraphNode(
                    id = memNodeId,
                    label = entry.topic.ifBlank { entry.content.take(24) },
                    kind = MemoryGraphNodeKind.MEMORY,
                    tier = entry.resolvedTier(),
                    domain = entry.resolvedDomain(),
                    scope = entry.scope,
                    importance = entry.importance,
                    entryId = entry.id,
                    summary = entry.content,
                    updatedAt = entry.updatedAt,
                )
            }

        val entryById = visibleEntries.associateBy { it.id }

        fun scopeHubLabel(scopeKey: String): String = scopeNames[scopeKey] ?: when {
            scopeKey == "global" -> "核心记忆"
            scopeKey.startsWith("project:") -> scopeKey.removePrefix("project:").take(18)
            scopeKey.startsWith("meeting:") -> "会议:${scopeKey.removePrefix("meeting:").take(10)}"
            scopeKey.startsWith("task:") -> "任务:${scopeKey.removePrefix("task:").take(10)}"
            else -> "会话:${scopeKey.substringAfter(':').take(10)}"
        }

        fun scopeHubKind(scopeKey: String): MemoryGraphNodeKind = when {
            scopeKey == "global" -> MemoryGraphNodeKind.CORE
            scopeKey.startsWith("project:") -> MemoryGraphNodeKind.PROJECT
            else -> MemoryGraphNodeKind.SESSION
        }

        // Pre-create scope hubs so project/global/session entities resolve onto their canonical hub
        val scopeGroups = visibleEntries.groupBy { it.scope }.filter { (s, list) ->
            (s != "global" && list.isNotEmpty()) || (s == "global" && list.size >= 2)
        }
        scopeGroups.forEach { (scopeKey, groupEntries) ->
            val scopeHubId = "scope:$scopeKey"
            val scopeLabel = scopeHubLabel(scopeKey)
            if (!nodesById.containsKey(scopeHubId) && nodesById.size < maxNodes) {
                nodesById[scopeHubId] = MemoryGraphNode(
                    id = scopeHubId,
                    label = scopeLabel,
                    kind = scopeHubKind(scopeKey),
                    scope = scopeKey,
                    importance = 0.88,
                    summary = "$scopeLabel · 共 ${groupEntries.size} 条记忆",
                    updatedAt = groupEntries.maxOfOrNull { it.updatedAt } ?: now,
                )
            }
            if (nodesById.containsKey(scopeHubId)) {
                groupEntries.forEach { entry ->
                    val memNodeId = "mem:${entry.id}"
                    if (nodesById.containsKey(memNodeId)) {
                        graphEdges += MemoryGraphEdge(
                            id = "sc:${entry.id}",
                            sourceId = scopeHubId,
                            targetId = memNodeId,
                            relation = "归属",
                            weight = 0.65,
                            entryId = entry.id,
                            active = entry.status == "active",
                            validFrom = entry.effectiveValidFrom(),
                            validTo = entry.validTo,
                            observedAt = entry.createdAt,
                        )
                    }
                }
            }
        }

        // Map extracted entity relations onto deduplicated concept/entity or canonical memory/scope nodes
        for (edge in rawEdges) {
            val srcEnt = entitiesById[edge.sourceEntityId] ?: continue
            val dstEnt = entitiesById[edge.targetEntityId] ?: continue
            val ownerEntry = entryById[edge.entryId] ?: continue
            val ownerMemId = "mem:${ownerEntry.id}"
            val ownerTopicCanonical = MemoryEntityExtractor.canonicalize(ownerEntry.topic)

            fun resolveNodeId(ent: MemoryEntityNode): String? {
                if (ent.kind == "project") {
                    val hubId = "scope:${ent.scope}"
                    return if (nodesById.containsKey(hubId)) hubId else null
                }
                if (ent.kind == "topic" && ent.canonicalName == ownerTopicCanonical && nodesById.containsKey(ownerMemId)) {
                    return ownerMemId
                }
                if (!nodesById.containsKey(ent.id)) {
                    if (nodesById.size >= maxNodes) return null
                    nodesById[ent.id] = MemoryGraphNode(
                        id = ent.id,
                        label = ent.displayName,
                        kind = MemoryGraphNodeKind.ENTITY,
                        scope = ent.scope,
                        importance = (0.4 + ent.mentionCount * 0.08).coerceAtMost(0.95),
                        summary = "概念实体 · 被引用 ${ent.mentionCount} 次",
                        updatedAt = ent.updatedAt,
                    )
                }
                return ent.id
            }

            val srcId = resolveNodeId(srcEnt) ?: continue
            val dstId = resolveNodeId(dstEnt) ?: continue
            if (srcId == dstId) continue
            if (nodesById.containsKey(srcId) && nodesById.containsKey(dstId)) {
                val crossScope = srcEnt.scope != dstEnt.scope || ownerEntry.scope != srcEnt.scope
                graphEdges += MemoryGraphEdge(
                    id = edge.id,
                    sourceId = srcId,
                    targetId = dstId,
                    relation = edge.relation,
                    weight = edge.weight,
                    entryId = edge.entryId,
                    active = ownerEntry.status == "active" && (edge.validTo == null || edge.validTo > now),
                    crossScope = crossScope,
                    validFrom = edge.validFrom,
                    validTo = edge.validTo,
                    observedAt = edge.createdAt,
                )
            }

            // Connect the owning memory node cleanly to genuine concept/tech entities (avoid redundant self/hub/already-linked edges)
            if (nodesById.containsKey(ownerMemId) && dstId != ownerMemId && srcId != ownerMemId && !dstId.startsWith("scope:")) {
                graphEdges += MemoryGraphEdge(
                    id = "me:${ownerEntry.id}:$dstId",
                    sourceId = ownerMemId,
                    targetId = dstId,
                    relation = "涉及",
                    weight = 0.72,
                    entryId = ownerEntry.id,
                    active = ownerEntry.status == "active" && (edge.validTo == null || edge.validTo > now),
                    crossScope = ownerEntry.scope != dstEnt.scope,
                    validFrom = edge.validFrom,
                    validTo = edge.validTo,
                    observedAt = edge.createdAt,
                )
            }
            if (nodesById.containsKey(ownerMemId) && srcId != ownerMemId && dstId != ownerMemId && !srcId.startsWith("scope:") && srcEnt.kind != "topic") {
                graphEdges += MemoryGraphEdge(
                    id = "me:${ownerEntry.id}:$srcId",
                    sourceId = ownerMemId,
                    targetId = srcId,
                    relation = "涉及",
                    weight = 0.72,
                    entryId = ownerEntry.id,
                    active = ownerEntry.status == "active" && (edge.validTo == null || edge.validTo > now),
                    crossScope = ownerEntry.scope != srcEnt.scope,
                    validFrom = edge.validFrom,
                    validTo = edge.validTo,
                    observedAt = edge.createdAt,
                )
            }
        }

        // Deduplicate edges strictly BEFORE computing node degrees so degree matches visible unique neighbors 1:1
        val finalEdges = graphEdges
            .filter { it.sourceId != it.targetId && nodesById.containsKey(it.sourceId) && nodesById.containsKey(it.targetId) }
            .distinctBy { edge ->
                val a = minOf(edge.sourceId, edge.targetId)
                val b = maxOf(edge.sourceId, edge.targetId)
                "$a|$b|${edge.relation}"
            }
        val neighborSets = hashMapOf<String, HashSet<String>>()
        for (edge in finalEdges) {
            neighborSets.getOrPut(edge.sourceId) { hashSetOf() }.add(edge.targetId)
            neighborSets.getOrPut(edge.targetId) { hashSetOf() }.add(edge.sourceId)
        }
        val finalNodes = nodesById.values.map { node ->
            node.copy(degree = neighborSets[node.id]?.size ?: 0)
        }
        val positions = MemoryGraphLayoutEngine.computeLayout(finalNodes, finalEdges)
        return MemoryGraphSnapshot(nodes = finalNodes, edges = finalEdges, positions = positions)
    }

    private fun MemoryEntityEdge.toTemporalContract(): TemporalKnowledgeEdge = TemporalKnowledgeEdge(
        id = id,
        sourceEntityId = sourceEntityId,
        targetEntityId = targetEntityId,
        relation = relation,
        entryId = entryId,
        scope = scope,
        validFrom = validFrom.coerceAtLeast(0L),
        validTo = validTo?.let { maxOf(it, validFrom.coerceAtLeast(0L)) },
        observedAt = createdAt.coerceAtLeast(0L),
        weight = weight.coerceIn(0.2, 2.0),
    )
}
