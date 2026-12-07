package io.github.zhh_lgtm.nexo.memory

import java.text.Normalizer
import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

enum class MemoryGraphNodeKind {
    MEMORY,
    ENTITY,
    PROJECT,
    CORE,
    SESSION,
}

data class MemoryGraphTriple(
    val source: String,
    val relation: String,
    val target: String,
    val sourceType: String = "concept",
    val targetType: String = "concept",
    val weight: Double = 1.0,
)

data class MemoryGraphNode(
    val id: String,
    val label: String,
    val kind: MemoryGraphNodeKind,
    val tier: MemoryTier? = null,
    val domain: MemoryDomain? = null,
    val scope: String = "",
    val degree: Int = 0,
    val importance: Double = 0.5,
    val entryId: String? = null,
    val summary: String = "",
    val updatedAt: Long = 0L,
    val crossProject: Boolean = false,
)

data class MemoryGraphEdge(
    val id: String,
    val sourceId: String,
    val targetId: String,
    val relation: String,
    val weight: Double = 1.0,
    val entryId: String = "",
    val active: Boolean = true,
    val crossScope: Boolean = false,
    val validFrom: Long = 0L,
    val validTo: Long? = null,
    val observedAt: Long = 0L,
) {
    fun isValidAt(timestampMs: Long): Boolean =
        (validFrom <= 0L || timestampMs >= validFrom) && (validTo == null || timestampMs < validTo)
}

/** Point-in-time temporal queries and graph activation scoring over [MemoryGraphEdge]. */
object MemoryTemporalGraphQuery {
    fun activeEdgesAt(edges: List<MemoryGraphEdge>, timestampMs: Long): List<MemoryGraphEdge> =
        edges.filter { it.isValidAt(timestampMs) }

    fun historicalEdgesAt(edges: List<MemoryGraphEdge>, timestampMs: Long): List<MemoryGraphEdge> =
        edges.filter { it.validTo != null && it.validTo <= timestampMs }

    fun timelineForEntity(edges: List<MemoryGraphEdge>, entityId: String): List<MemoryGraphEdge> =
        edges.filter { it.sourceId == entityId || it.targetId == entityId }
            .sortedWith(compareByDescending<MemoryGraphEdge> { it.validFrom }.thenByDescending { it.observedAt })

    /**
     * Computes bounded [0.0, 1.0] temporal-graph activation boost per `entryId` from active edges
     * touching [seedEntityIds] at [timestampMs]. Closed/expired edges contribute 0 boost.
     */
    fun activationBoostForEntries(
        edges: List<MemoryGraphEdge>,
        seedEntityIds: Set<String>,
        timestampMs: Long,
    ): Map<String, Double> {
        if (seedEntityIds.isEmpty() || edges.isEmpty()) return emptyMap()
        val raw = linkedMapOf<String, Double>()
        for (edge in edges) {
            if (edge.entryId.isBlank() || !edge.isValidAt(timestampMs)) continue
            val hits = (if (edge.sourceId in seedEntityIds) 1 else 0) + (if (edge.targetId in seedEntityIds) 1 else 0)
            if (hits == 0) continue
            val increment = edge.weight.coerceIn(0.2, 2.0) * (if (hits == 2) 0.45 else 0.25)
            raw[edge.entryId] = (raw[edge.entryId] ?: 0.0) + increment
        }
        return raw.mapValues { (_, score) -> score.coerceIn(0.0, 1.0) }
    }
}

data class MemoryGraphSnapshot(
    val nodes: List<MemoryGraphNode>,
    val edges: List<MemoryGraphEdge>,
    val positions: Map<String, Pair<Float, Float>> = emptyMap(),
)

/** Deterministic 0-token entity & relation extractor supporting chains, verbs, and tech symbols. */
object MemoryEntityExtractor {
    private val chainSplitter = Regex("""\s*(?:->|→|=>|＞|>)\s*""")
    private val techTermPattern = Regex("""`([^`]{2,40})`|\b([A-Z][A-Za-z0-9_+-]{1,32}|[A-Z]{2,}[0-9]*)\b""")
    private val relationPattern = Regex(
        """([A-Za-z0-9_\u4e00-\u9fff.+/-]{2,24})\s*(使用|采用|基于|依赖|优化|解决|用于|属于|接入|切换到|升级为|偏好)\s*([A-Za-z0-9_\u4e00-\u9fff.+/-]{2,24})""",
    )
    private val stopEntities = setOf(
        "用户", "以后", "建议", "当前", "需要", "可以", "实现", "项目", "问题", "方法", "记住",
        "true", "false", "null", "json", "http", "https", "android", "user", "this", "that",
    )

    fun canonicalize(raw: String): String {
        val nfkc = Normalizer.normalize(raw, Normalizer.Form.NFKC).trim()
        return nfkc.lowercase(Locale.ROOT)
            .replace(Regex("""^[\p{P}\p{Z}]+|[\p{P}\p{Z}]+$"""), "")
            .replace(Regex("""\s+"""), " ")
    }

    fun extract(
        topic: String,
        content: String,
        scope: String,
        scopeLabel: String? = null,
    ): List<MemoryGraphTriple> {
        val triples = linkedMapOf<String, MemoryGraphTriple>()
        fun addTriple(src: String, rel: String, dst: String, srcType: String = "concept", dstType: String = "concept", weight: Double = 1.0) {
            val s = src.trim().take(48)
            val d = dst.trim().take(48)
            val cs = canonicalize(s)
            val cd = canonicalize(d)
            if (cs.length < 2 || cd.length < 2 || cs == cd || cs in stopEntities || cd in stopEntities) return
            val key = "$cs|${rel.trim()}|$cd"
            if (!triples.containsKey(key)) {
                triples[key] = MemoryGraphTriple(s, rel.trim(), d, srcType, dstType, weight)
            }
        }

        val combined = "$topic\n$content"
        // 1. Arrow chains like "Nexus -> 本地模型 -> AMD 推理 -> Strata"
        val segmentSplitter = Regex("""[；;。\n]+""")
        for (segment in segmentSplitter.split(combined)) {
            val trimmed = segment.trim()
            if (!chainSplitter.containsMatchIn(trimmed)) continue
            val parts = chainSplitter.split(trimmed).map { it.trim() }.filter { it.length in 2..40 }
            for (i in 0 until parts.lastIndex) {
                addTriple(parts[i], "关联", parts[i + 1], weight = 1.0)
            }
        }

        // 2. Explicit verb clauses
        relationPattern.findAll(combined).forEach { match ->
            addTriple(match.groupValues[1], match.groupValues[2], match.groupValues[3], weight = 0.95)
        }

        // 3. Technical identifiers linked to the topic node
        val cleanTopic = topic.trim().take(40)
        val entityHits = linkedSetOf<String>()
        techTermPattern.findAll(combined).forEach { m ->
            val raw = (m.groupValues[1].ifBlank { m.groupValues[2] }).trim()
            val c = canonicalize(raw)
            if (c.length >= 2 && c !in stopEntities) entityHits += raw
        }
        entityHits.take(8).forEach { term ->
            if (cleanTopic.length in 2..40) {
                addTriple(cleanTopic, "涉及", term, srcType = "topic", dstType = "tech", weight = 0.85)
            }
        }

        // 4. Scope / Project hub relation when scoped
        val resolvedScopeLabel = scopeLabel?.takeIf { it.isNotBlank() } ?: when {
            scope.startsWith("project:") -> scope.removePrefix("project:").take(32)
            else -> null
        }
        if (!resolvedScopeLabel.isNullOrBlank() && cleanTopic.length in 2..40) {
            addTriple(resolvedScopeLabel, "包含主题", cleanTopic, srcType = "project", dstType = "topic", weight = 0.75)
        }

        return triples.values.take(16).toList()
    }
}

/** Deterministic Fruchterman-Reingold force-directed layout for smooth Obsidian-style graphs. */
object MemoryGraphLayoutEngine {
    fun computeLayout(
        nodes: List<MemoryGraphNode>,
        edges: List<MemoryGraphEdge>,
        iterations: Int = 115,
    ): Map<String, Pair<Float, Float>> {
        if (nodes.isEmpty()) return emptyMap()
        if (nodes.size == 1) return mapOf(nodes.first().id to (0f to 0f))

        val ordered = nodes.sortedBy { it.id }
        val indexById = ordered.withIndex().associate { (i, n) -> n.id to i }
        val n = ordered.size
        val x = FloatArray(n)
        val y = FloatArray(n)

        val area = max(14f, n * 0.85f)
        val k = sqrt(area / max(1, n)) * 1.15f
        val initScale = sqrt(area) * 0.42f

        // Golden-angle spiral initial placement gives deterministic, spread-out convergence
        val golden = (PI * (3.0 - sqrt(5.0)))
        for (i in 0 until n) {
            val radius = initScale * (0.28f + 0.72f * sqrt((i + 0.5f) / n.toFloat()))
            val angle = i * golden
            x[i] = (radius * cos(angle)).toFloat()
            y[i] = (radius * sin(angle)).toFloat()
        }

        val edgePairs = edges.mapNotNull { e ->
            val u = indexById[e.sourceId] ?: return@mapNotNull null
            val v = indexById[e.targetId] ?: return@mapNotNull null
            if (u == v) null else Triple(u, v, e.weight.toFloat().coerceIn(0.3f, 2.0f))
        }

        val dx = FloatArray(n)
        val dy = FloatArray(n)
        val degWeight = FloatArray(n) { i -> 1f + min(12, ordered[i].degree) * 0.08f }
        val minSep = k * 0.48f
        val totalIters = iterations.coerceIn(10, 180)
        val baseTemp = sqrt(area) * 0.16f

        for (iter in 0 until totalIters) {
            dx.fill(0f)
            dy.fill(0f)
            val temp = baseTemp * (1f - iter.toFloat() / totalIters.toFloat()) + 0.006f

            // Strictly symmetric pairwise repulsion + minimum separation repulsion
            for (i in 0 until n) {
                val wi = degWeight[i]
                for (j in i + 1 until n) {
                    var rx = x[i] - x[j]
                    var ry = y[i] - y[j]
                    var distSq = rx * rx + ry * ry
                    if (distSq < 1e-5f) {
                        rx = 0.01f * ((i % 3) - 1 + 0.5f)
                        ry = 0.01f * ((j % 3) - 1 + 0.5f)
                        distSq = rx * rx + ry * ry
                    }
                    val dist = sqrt(distSq)
                    val symBoost = sqrt(wi * degWeight[j])
                    var force = (k * k * symBoost) / dist
                    if (dist < minSep) {
                        val overlap = (minSep - dist) / minSep
                        force += k * (1.8f + 3.2f * overlap)
                    }
                    val fx = (rx / dist) * force
                    val fy = (ry / dist) * force
                    dx[i] += fx; dy[i] += fy
                    dx[j] -= fx; dy[j] -= fy
                }
            }

            // Edge attraction scaled cleanly to ideal length k
            for ((u, v, w) in edgePairs) {
                val ax = x[u] - x[v]
                val ay = y[u] - y[v]
                val dist = sqrt(ax * ax + ay * ay).coerceAtLeast(1e-4f)
                val force = ((dist * dist) / k) * (0.48f + 0.24f * w)
                val fx = (ax / dist) * force
                val fy = (ay / dist) * force
                dx[u] -= fx; dy[u] -= fy
                dx[v] += fx; dy[v] += fy
            }

            // Gentle central gravity + clamped displacement
            for (i in 0 until n) {
                dx[i] -= x[i] * 0.048f
                dy[i] -= y[i] * 0.048f
                val disp = sqrt(dx[i] * dx[i] + dy[i] * dy[i]).coerceAtLeast(1e-5f)
                val step = min(disp, temp)
                x[i] += (dx[i] / disp) * step
                y[i] += (dy[i] / disp) * step
            }
        }

        // Partition connected components deterministically so outliers/islands never squash main cluster
        val adj = Array(n) { ArrayList<Int>(4) }
        for ((u, v, _) in edgePairs) {
            adj[u].add(v)
            adj[v].add(u)
        }
        val visited = BooleanArray(n)
        val components = ArrayList<List<Int>>()
        val queue = IntArray(n)
        for (i in 0 until n) {
            if (visited[i]) continue
            var head = 0
            var tail = 0
            queue[tail++] = i
            visited[i] = true
            val comp = ArrayList<Int>()
            while (head < tail) {
                val cur = queue[head++]
                comp.add(cur)
                for (nb in adj[cur]) {
                    if (!visited[nb]) {
                        visited[nb] = true
                        queue[tail++] = nb
                    }
                }
            }
            components.add(comp)
        }

        val multiComponents = components.filter { it.size >= 2 }.sortedByDescending { it.size }
        val isolated = components.filter { it.size == 1 }.map { it[0] }.sorted()

        if (multiComponents.isNotEmpty()) {
            // Re-center connected nodes around origin & softly compress extreme radial outliers
            val connectedIndices = multiComponents.flatten()
            var sumX = 0f
            var sumY = 0f
            for (idx in connectedIndices) {
                sumX += x[idx]; sumY += y[idx]
            }
            val ccx = sumX / connectedIndices.size
            val ccy = sumY / connectedIndices.size
            val radii = FloatArray(connectedIndices.size) { p ->
                val idx = connectedIndices[p]
                x[idx] -= ccx
                y[idx] -= ccy
                sqrt(x[idx] * x[idx] + y[idx] * y[idx])
            }
            radii.sort()
            val p85 = radii[((radii.size - 1) * 0.85f).toInt().coerceIn(0, radii.lastIndex)]
            val clampLimit = max(p85 * 2.15f, k * 2.0f)
            var connectedMaxR = k * 0.9f
            for (idx in connectedIndices) {
                val r = sqrt(x[idx] * x[idx] + y[idx] * y[idx])
                if (r > clampLimit && r > 1e-4f) {
                    val compressed = clampLimit + (r - clampLimit) * 0.22f
                    val ratio = compressed / r
                    x[idx] *= ratio
                    y[idx] *= ratio
                    if (compressed > connectedMaxR) connectedMaxR = compressed
                } else if (r > connectedMaxR) {
                    connectedMaxR = r
                }
            }

            // Place isolated nodes neatly on an outer ring without distorting main cluster scale
            if (isolated.isNotEmpty()) {
                val ringBase = connectedMaxR * 1.14f + k * 0.35f
                val stepAngle = (2.0 * PI) / isolated.size.toDouble()
                for (idxPos in isolated.indices) {
                    val nodeIdx = isolated[idxPos]
                    val stagger = if (isolated.size > 10 && idxPos % 2 == 1) k * 0.24f else 0f
                    val angle = idxPos * stepAngle - PI * 0.5
                    x[nodeIdx] = ((ringBase + stagger) * cos(angle)).toFloat()
                    y[nodeIdx] = ((ringBase + stagger) * sin(angle)).toFloat()
                }
            }
        }

        // Normalize coordinates symmetrically into [-0.92, 0.92]
        var minX = Float.POSITIVE_INFINITY
        var maxX = Float.NEGATIVE_INFINITY
        var minY = Float.POSITIVE_INFINITY
        var maxY = Float.NEGATIVE_INFINITY
        for (i in 0 until n) {
            minX = min(minX, x[i]); maxX = max(maxX, x[i])
            minY = min(minY, y[i]); maxY = max(maxY, y[i])
        }
        val cx = (minX + maxX) * 0.5f
        val cy = (minY + maxY) * 0.5f
        val span = max(maxX - minX, maxY - minY).coerceAtLeast(0.1f)
        val scale = 1.84f / span

        return buildMap(n) {
            for (i in 0 until n) {
                put(ordered[i].id, ((x[i] - cx) * scale) to ((y[i] - cy) * scale))
            }
        }
    }
}
