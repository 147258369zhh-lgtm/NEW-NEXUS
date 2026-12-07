package io.github.zhh_lgtm.nexo.kernel.api

/**
 * Canonical 3-Layer Memory architecture contracts (pure Kotlin, zero platform/UI imports).
 *
 * - Layer 1 ([MemoryArchitectureLayer.PERSONA_RULES]): Auditable `PERSONA.md` persona & long-term rules.
 * - Layer 2 ([MemoryArchitectureLayer.CORE_FACTS_GRAPH]): Core facts + temporal knowledge graph + Conflict Inbox.
 * - Layer 3 ([MemoryArchitectureLayer.EPISODIC_EXPERIENCE]): Episodic & verified experience hybrid recall
 *   with explicit `[YYYY-MM-DD]` timestamps, keyword + Int8 vector + temporal-graph boost.
 */
enum class MemoryArchitectureLayer(
    val wire: String,
    val titleZh: String,
    val storageAuthority: String,
) {
    PERSONA_RULES(
        wire = "persona_rules",
        titleZh = "人格与长期规则",
        storageAuthority = "filesDir/memory/PERSONA.md",
    ),
    CORE_FACTS_GRAPH(
        wire = "core_facts_graph",
        titleZh = "核心事实与时序图谱",
        storageAuthority = "NexoCoreDatabase",
    ),
    EPISODIC_EXPERIENCE(
        wire = "episodic_experience",
        titleZh = "情节与经验混合召回",
        storageAuthority = "NexoCoreDatabase+Int8",
    );

    companion object {
        fun fromWire(value: String): MemoryArchitectureLayer? =
            entries.firstOrNull { it.wire.equals(value.trim(), ignoreCase = true) }
    }
}

/**
 * Temporal knowledge graph edge with explicit validity window (`validFrom`, `validTo`)
 * and observation timestamp (`observedAt`). Edges are closed via [validTo] on supersession
 * or invalidation rather than hard-deleted, preserving point-in-time auditability.
 */
data class TemporalKnowledgeEdge(
    val id: String,
    val sourceEntityId: String,
    val targetEntityId: String,
    val relation: String,
    val entryId: String,
    val scope: String,
    val validFrom: Long,
    val validTo: Long? = null,
    val observedAt: Long = validFrom,
    val weight: Double = 1.0,
) {
    init {
        require(id.isNotBlank()) { "edge id must not be blank" }
        require(sourceEntityId.isNotBlank() && targetEntityId.isNotBlank()) { "edge entity ids must not be blank" }
        require(sourceEntityId != targetEntityId) { "self-loop edge is not allowed" }
        require(relation.isNotBlank()) { "edge relation must not be blank" }
        require(validFrom >= 0L) { "validFrom must be >= 0" }
        require(observedAt >= 0L) { "observedAt must be >= 0" }
        require(validTo == null || validTo >= validFrom) { "validTo ($validTo) must be >= validFrom ($validFrom)" }
        require(weight.isFinite() && weight > 0.0) { "edge weight must be finite and > 0" }
    }

    val isClosed: Boolean get() = validTo != null

    fun isActiveAt(timestampMs: Long): Boolean =
        timestampMs >= validFrom && (validTo == null || timestampMs < validTo)

    fun closeAt(timestampMs: Long): TemporalKnowledgeEdge {
        val closedAt = maxOf(timestampMs, validFrom)
        return copy(validTo = validTo?.let { minOf(it, closedAt) } ?: closedAt)
    }
}

/**
 * Explicit resolution actions supported by the Layer 2 Conflict Inbox.
 */
enum class MemoryConflictResolution(
    val wire: String,
    val labelZh: String,
) {
    KEEP_EXISTING("keep_existing", "保留旧记忆"),
    REPLACE_WITH_NEW("replace_with_new", "用新记忆覆盖"),
    KEEP_BOTH("keep_both", "两条并存"),
    MERGE_EDIT("merge_edit", "合并编辑");

    companion object {
        fun fromWire(value: String): MemoryConflictResolution? =
            entries.firstOrNull { it.wire.equals(value.trim(), ignoreCase = true) }
    }
}

/**
 * Incremental sync watermark for the isolated ColorOS Breeno Memory sync module.
 * Tie-breaks equal `COALESCE(update_time, created_time)` values strictly by `memory_id`.
 */
data class BreenoSyncCursor(
    val lastUpdatedTimeMs: Long = 0L,
    val lastMemoryId: String = "",
    val totalSyncedCount: Long = 0L,
    val lastSyncAtMs: Long = 0L,
) {
    init {
        require(lastUpdatedTimeMs >= 0L) { "lastUpdatedTimeMs must be >= 0" }
        require(totalSyncedCount >= 0L) { "totalSyncedCount must be >= 0" }
        require(lastSyncAtMs >= 0L) { "lastSyncAtMs must be >= 0" }
    }

    val isInitial: Boolean
        get() = lastUpdatedTimeMs == 0L && lastMemoryId.isBlank()

    fun advance(
        updatedTimeMs: Long,
        memoryId: String,
        addedCount: Int,
        syncedAtMs: Long,
    ): BreenoSyncCursor {
        val nextTime = maxOf(lastUpdatedTimeMs, updatedTimeMs.coerceAtLeast(0L))
        val nextId = when {
            updatedTimeMs > lastUpdatedTimeMs -> memoryId.trim()
            updatedTimeMs == lastUpdatedTimeMs && memoryId.trim() > lastMemoryId -> memoryId.trim()
            else -> lastMemoryId
        }
        return copy(
            lastUpdatedTimeMs = nextTime,
            lastMemoryId = nextId,
            totalSyncedCount = totalSyncedCount + addedCount.coerceAtLeast(0).toLong(),
            lastSyncAtMs = maxOf(lastSyncAtMs, syncedAtMs.coerceAtLeast(0L)),
        )
    }
}

/**
 * Periodic schedule and batch bounds for ColorOS Breeno incremental sync.
 * Defaults to a 3-day interval with zero disk polling (WorkManager periodic + one-tap manual sync).
 */
data class BreenoSyncPolicy(
    val enabled: Boolean = true,
    val intervalDays: Int = DEFAULT_INTERVAL_DAYS,
    val batchSize: Int = DEFAULT_BATCH_SIZE,
    val maxPagesPerRun: Int = DEFAULT_MAX_PAGES,
) {
    val intervalMillis: Long
        get() = normalizedIntervalDays(intervalDays).toLong() * ONE_DAY_MILLIS

    fun normalized(): BreenoSyncPolicy = copy(
        intervalDays = normalizedIntervalDays(intervalDays),
        batchSize = batchSize.coerceIn(MIN_BATCH_SIZE, MAX_BATCH_SIZE),
        maxPagesPerRun = maxPagesPerRun.coerceIn(1, MAX_PAGES_PER_RUN),
    )

    fun isDue(lastSyncAtMs: Long, nowMs: Long): Boolean {
        if (!enabled) return false
        if (lastSyncAtMs <= 0L) return true
        return (nowMs - lastSyncAtMs) >= intervalMillis
    }

    companion object {
        const val ONE_DAY_MILLIS: Long = 86_400_000L
        const val DEFAULT_INTERVAL_DAYS: Int = 3
        const val DEFAULT_BATCH_SIZE: Int = 25
        const val MIN_BATCH_SIZE: Int = 5
        const val MAX_BATCH_SIZE: Int = 50
        const val DEFAULT_MAX_PAGES: Int = 8
        const val MAX_PAGES_PER_RUN: Int = 20

        val ALLOWED_INTERVAL_DAYS: List<Int> = listOf(1, 3, 7, 14)

        fun normalizedIntervalDays(days: Int): Int {
            if (days in ALLOWED_INTERVAL_DAYS) return days
            return ALLOWED_INTERVAL_DAYS.minBy { kotlin.math.abs(it - days) }
        }
    }
}
