package io.github.zhh_lgtm.nexo.memory

import kotlin.math.exp
import kotlin.math.ln

/**
 * Dual-dimension Memory 2.0 taxonomy:
 * - Dimension A ([MemoryTier]): lifecycle & injection hierarchy (L0–L3; L4 raw archive stays via sourceRef).
 * - Dimension B ([MemoryDomain]): semantic ownership category.
 */
enum class MemoryTier(val wire: String, val label: String, val priority: Int) {
    L0_CORE("l0_core", "核心记忆", 0),
    L1_LONG_TERM("l1_long_term", "长期结构", 1),
    L2_SPECIALIZED("l2_specialized", "专项记忆", 2),
    L3_EVENT("l3_event", "事件记忆", 3);

    companion object {
        fun fromWire(value: String): MemoryTier? = entries.firstOrNull { it.wire.equals(value.trim(), ignoreCase = true) }
    }
}

enum class MemoryDomain(val wire: String, val label: String) {
    USER("user", "用户"),
    PROJECT("project", "项目"),
    KNOWLEDGE("knowledge", "知识"),
    EXPERIENCE("experience", "经验"),
    EVENT("event", "事件"),
    TASK("task", "任务");

    companion object {
        fun fromWire(value: String): MemoryDomain? = entries.firstOrNull { it.wire.equals(value.trim(), ignoreCase = true) }
    }
}

object MemoryTaxonomy {
    fun resolveTier(scope: String, layer: String, explicitTier: String = ""): MemoryTier {
        MemoryTier.fromWire(explicitTier)?.let { return it }
        val normalizedLayer = layer.trim().lowercase()
        return when {
            normalizedLayer == "core" -> MemoryTier.L0_CORE
            normalizedLayer == "project" || scope.startsWith("project:") -> MemoryTier.L2_SPECIALIZED
            normalizedLayer == "experience" -> MemoryTier.L2_SPECIALIZED
            normalizedLayer == "working" || normalizedLayer == "task" || normalizedLayer == "other" || normalizedLayer == LayeredMemoryRouting.EPISODIC -> MemoryTier.L3_EVENT
            scope.startsWith("conversation:") || scope.startsWith("meeting:") || scope.startsWith("task:") -> MemoryTier.L3_EVENT
            else -> MemoryTier.L1_LONG_TERM
        }
    }

    fun resolveDomain(
        scope: String,
        layer: String,
        explicitDomain: String = "",
        topic: String = "",
        content: String = "",
    ): MemoryDomain {
        MemoryDomain.fromWire(explicitDomain)?.let { return it }
        val normalizedLayer = layer.trim().lowercase()
        val combined = "$topic $content".lowercase()
        return when {
            normalizedLayer == "experience" -> MemoryDomain.EXPERIENCE
            scope.startsWith("project:") || normalizedLayer == "project" -> MemoryDomain.PROJECT
            scope.startsWith("task:") || normalizedLayer == "task" -> MemoryDomain.TASK
            normalizedLayer == "working" || normalizedLayer == LayeredMemoryRouting.EPISODIC || scope.startsWith("meeting:") -> MemoryDomain.EVENT
            knowledgeCue.containsMatchIn(combined) -> MemoryDomain.KNOWLEDGE
            scope == "global" -> MemoryDomain.USER
            else -> MemoryDomain.EVENT
        }
    }

    fun toLegacyLayer(tier: MemoryTier, domain: MemoryDomain): String = when {
        domain == MemoryDomain.EXPERIENCE -> LayeredMemoryRouting.EXPERIENCE
        tier == MemoryTier.L0_CORE -> "core"
        domain == MemoryDomain.PROJECT || tier == MemoryTier.L2_SPECIALIZED -> "project"
        domain == MemoryDomain.TASK -> "task"
        tier == MemoryTier.L3_EVENT -> "working"
        else -> "long_term"
    }

    private val knowledgeCue = Regex(
        "(?:架构|原理|协议|算法|编译|构建|模型|推理|源码|配置|命令|方案|数据库|api|sdk|sqlite|gradle|proot|chroot|kotlin|rust)",
        RegexOption.IGNORE_CASE,
    )
}

/** Zero-token Hindsight-inspired lifecycle scoring, promotion and archive demotion rules. */
object MemoryLifecycleScorer {
    private const val ONE_DAY_MS = 86_400_000.0

    fun score(
        importance: Double,
        confidence: Double,
        stability: Double,
        accessCount: Int,
        lastAccessedAt: Long,
        updatedAt: Long,
        now: Long,
    ): Double {
        val imp = importance.coerceIn(0.0, 1.0)
        val conf = confidence.coerceIn(0.0, 1.0)
        val stab = stability.coerceIn(0.0, 1.0)
        val frequency = (ln(1.0 + accessCount.coerceAtLeast(0)) / ln(32.0)).coerceIn(0.0, 1.0)
        val recentAnchor = maxOf(lastAccessedAt, updatedAt)
        val ageDays = ((now - recentAnchor).coerceAtLeast(0L) / ONE_DAY_MS)
        val halfLifeDays = 14.0 + stab * 90.0
        val recency = exp(-0.693 * ageDays / halfLifeDays).coerceIn(0.0, 1.0)
        return (0.32 * imp + 0.23 * conf + 0.20 * frequency + 0.15 * recency + 0.10 * stab).coerceIn(0.0, 1.0)
    }

    fun shouldPromote(
        tier: MemoryTier,
        accessCount: Int,
        confidence: Double,
        importance: Double,
    ): MemoryTier? = when {
        tier == MemoryTier.L3_EVENT && accessCount >= 3 && confidence >= 0.75 && importance >= 0.55 -> MemoryTier.L1_LONG_TERM
        tier == MemoryTier.L2_SPECIALIZED && accessCount >= 8 && confidence >= 0.9 && importance >= 0.85 -> MemoryTier.L1_LONG_TERM
        else -> null
    }

    fun shouldDemoteToArchive(
        tier: MemoryTier,
        accessCount: Int,
        lastAccessedAt: Long,
        updatedAt: Long,
        importance: Double,
        now: Long,
        retentionDays: Int,
    ): Boolean {
        if (tier == MemoryTier.L0_CORE) return false
        val anchor = maxOf(lastAccessedAt, updatedAt)
        val ageDays = (now - anchor).coerceAtLeast(0L) / ONE_DAY_MS
        return when (tier) {
            MemoryTier.L3_EVENT -> accessCount == 0 && importance < 0.45 && ageDays > retentionDays.coerceAtLeast(7)
            MemoryTier.L1_LONG_TERM, MemoryTier.L2_SPECIALIZED ->
                accessCount == 0 && importance < 0.35 && ageDays > (retentionDays.coerceAtLeast(14) * 3)
            MemoryTier.L0_CORE -> false
        }
    }
}
