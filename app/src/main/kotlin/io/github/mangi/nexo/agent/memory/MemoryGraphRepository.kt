package io.github.mangi.nexo.agent.memory

import androidx.room.withTransaction
import io.github.mangi.nexo.fork.learning.LearningDatabase
import io.github.mangi.nexo.fork.learning.LearningPolicy
import io.github.zhh_lgtm.nexo.memory.MemoryEntityExtractor
import io.github.zhh_lgtm.nexo.memory.MemoryGraphEdge
import io.github.zhh_lgtm.nexo.memory.MemoryGraphLayoutEngine
import io.github.zhh_lgtm.nexo.memory.MemoryGraphNode
import io.github.zhh_lgtm.nexo.memory.MemoryGraphNodeKind
import io.github.zhh_lgtm.nexo.memory.MemoryGraphSnapshot
import io.github.zhh_lgtm.nexo.memory.MemoryGraphTriple

internal data class CrossProjectNeighbor(
    val entry: MemoryEntry,
    val bridgeEntities: List<String>,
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
        if (entry.status != "active") {
            dao.deleteEdgesForEntry(entry.id)
            return
        }
        val triples = (MemoryEntityExtractor.extract(entry.topic, entry.content, entry.scope, scopeLabel) + extraTriples)
            .distinctBy { "${MemoryEntityExtractor.canonicalize(it.source)}|${it.relation}|${MemoryEntityExtractor.canonicalize(it.target)}" }
        syncEntryInternal(entry, triples)
    }

    internal suspend fun syncEntryInTransaction(
        entry: MemoryEntry,
        triples: List<MemoryGraphTriple>,
    ) {
        syncEntryInternal(entry, triples)
    }

    private suspend fun syncEntryInternal(entry: MemoryEntry, triples: List<MemoryGraphTriple>) {
        dao.deleteEdgesForEntry(entry.id)
        if (entry.status != "active" || triples.isEmpty()) return
        val now = clock()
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

        val matchedIds = matchedEntities.map { it.id }
        val entityById = allEntities.associateBy { it.id }
        val hitEdges = matchedIds.chunked(300).flatMap { dao.edgesByEntityIds(it) }

        val bridgesByEntry = linkedMapOf<String, MutableSet<String>>()
        for (edge in hitEdges) {
            if (edge.scope in primaryScopes) continue
            val targetEntry = activeById[edge.entryId] ?: continue
            if (targetEntry.scope in primaryScopes) continue
            val matchedSet = bridgesByEntry.getOrPut(targetEntry.id) { linkedSetOf() }
            if (edge.sourceEntityId in matchedIds) entityById[edge.sourceEntityId]?.displayName?.let { matchedSet += it }
            if (edge.targetEntityId in matchedIds) entityById[edge.targetEntityId]?.displayName?.let { matchedSet += it }
        }

        return bridgesByEntry.entries
            .mapNotNull { (entryId, bridges) ->
                val entry = activeById[entryId] ?: return@mapNotNull null
                CrossProjectNeighbor(entry = entry, bridgeEntities = bridges.toList().take(3))
            }
            .sortedWith(
                compareByDescending<CrossProjectNeighbor> { it.bridgeEntities.size }
                    .thenByDescending { it.entry.importance }
                    .thenByDescending { it.entry.updatedAt },
            )
            .take(limit)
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
        val rawEdges = dao.allActiveEdges().filter { it.entryId in activeIds }
        val entitiesById = dao.allEntities().associateBy { it.id }

        val nodesById = linkedMapOf<String, MemoryGraphNode>()
        val graphEdges = mutableListOf<MemoryGraphEdge>()
        val degrees = hashMapOf<String, Int>()

        fun bumpDegree(id: String) {
            degrees[id] = (degrees[id] ?: 0) + 1
        }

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

        // Pre-create scope hubs so project entities resolve directly onto their canonical hub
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
                    kind = MemoryGraphNodeKind.PROJECT,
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
                        )
                        bumpDegree(scopeHubId); bumpDegree(memNodeId)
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
                    active = ownerEntry.status == "active",
                    crossScope = crossScope,
                )
                bumpDegree(srcId); bumpDegree(dstId)
            }

            // Connect the owning memory node cleanly to genuine concept/tech entities (avoid redundant self/hub edges)
            if (nodesById.containsKey(ownerMemId) && dstId != ownerMemId && !dstId.startsWith("scope:")) {
                graphEdges += MemoryGraphEdge(
                    id = "me:${ownerEntry.id}:$dstId",
                    sourceId = ownerMemId,
                    targetId = dstId,
                    relation = "涉及",
                    weight = 0.72,
                    entryId = ownerEntry.id,
                    active = ownerEntry.status == "active",
                    crossScope = ownerEntry.scope != dstEnt.scope,
                )
                bumpDegree(ownerMemId); bumpDegree(dstId)
            }
            if (nodesById.containsKey(ownerMemId) && srcId != ownerMemId && !srcId.startsWith("scope:") && srcEnt.kind != "topic") {
                graphEdges += MemoryGraphEdge(
                    id = "me:${ownerEntry.id}:$srcId",
                    sourceId = ownerMemId,
                    targetId = srcId,
                    relation = "涉及",
                    weight = 0.72,
                    entryId = ownerEntry.id,
                    active = ownerEntry.status == "active",
                    crossScope = ownerEntry.scope != srcEnt.scope,
                )
                bumpDegree(ownerMemId); bumpDegree(srcId)
            }
        }

        val finalEdges = graphEdges.distinctBy { "${it.sourceId}|${it.targetId}|${it.relation}" }
        val finalNodes = nodesById.values.map { node -> node.copy(degree = degrees[node.id] ?: 0) }
        val positions = MemoryGraphLayoutEngine.computeLayout(finalNodes, finalEdges)
        return MemoryGraphSnapshot(nodes = finalNodes, edges = finalEdges, positions = positions)
    }
}
