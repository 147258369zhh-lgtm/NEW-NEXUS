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
)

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

        // Golden-angle spiral initial placement gives deterministic, spread-out convergence
        val golden = (PI * (3.0 - sqrt(5.0)))
        for (i in 0 until n) {
            val radius = 0.42f + 0.68f * sqrt((i + 0.5f) / n.toFloat())
            val angle = i * golden
            x[i] = (radius * cos(angle)).toFloat()
            y[i] = (radius * sin(angle)).toFloat()
        }

        val edgePairs = edges.mapNotNull { e ->
            val u = indexById[e.sourceId] ?: return@mapNotNull null
            val v = indexById[e.targetId] ?: return@mapNotNull null
            if (u == v) null else Triple(u, v, e.weight.toFloat().coerceIn(0.3f, 2.0f))
        }

        val area = 5.4f
        val k = sqrt(area / max(1, n)) * 0.78f
        val dx = FloatArray(n)
        val dy = FloatArray(n)

        for (iter in 0 until iterations.coerceIn(10, 180)) {
            dx.fill(0f)
            dy.fill(0f)
            val temp = 0.20f * (1f - iter.toFloat() / iterations.toFloat()) + 0.008f

            // Pairwise repulsion (exact for mobile-scale graphs <= 600 nodes)
            for (i in 0 until n) {
                val degBoost = 1f + min(10, ordered[i].degree) * 0.08f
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
                    val force = (k * k * degBoost) / dist
                    val fx = (rx / dist) * force
                    val fy = (ry / dist) * force
                    dx[i] += fx; dy[i] += fy
                    dx[j] -= fx; dy[j] -= fy
                }
            }

            // Edge attraction
            for ((u, v, w) in edgePairs) {
                val ax = x[u] - x[v]
                val ay = y[u] - y[v]
                val dist = sqrt(ax * ax + ay * ay).coerceAtLeast(1e-4f)
                val force = ((dist * dist) / k) * (0.55f + 0.30f * w)
                val fx = (ax / dist) * force
                val fy = (ay / dist) * force
                dx[u] -= fx; dy[u] -= fy
                dx[v] += fx; dy[v] += fy
            }

            // Gentle central gravity + clamped displacement
            for (i in 0 until n) {
                dx[i] -= x[i] * 0.055f
                dy[i] -= y[i] * 0.055f
                val disp = sqrt(dx[i] * dx[i] + dy[i] * dy[i]).coerceAtLeast(1e-5f)
                val step = min(disp, temp)
                x[i] += (dx[i] / disp) * step
                y[i] += (dy[i] / disp) * step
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
