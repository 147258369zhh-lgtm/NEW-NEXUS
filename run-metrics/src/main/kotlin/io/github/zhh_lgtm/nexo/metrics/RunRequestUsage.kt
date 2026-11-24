package io.github.zhh_lgtm.nexo.metrics

/** Per-request token counters. Null means the provider did not report that field. */
data class AgentRequestUsage(
    val inputTokens: Long? = null,
    val outputTokens: Long? = null,
    val reasoningTokens: Long? = null,
    val cachedTokens: Long? = null,
    val contextTokens: Int? = null,
    val uncachedInputTokens: Long? = null,
    val cacheReadTokens: Long? = null,
    val cacheWriteTokens: Long? = null,
    val billableOutputTokens: Long? = null,
) {
    val reported: Boolean
        get() = listOf(inputTokens, outputTokens, reasoningTokens, cachedTokens, contextTokens,
            uncachedInputTokens, cacheReadTokens, cacheWriteTokens, billableOutputTokens)
            .any { it != null }
}

data class AgentMetricRequest(
    val requestId: String,
    val scopeId: String,
    val order: Long,
    val providerId: String,
    val modelId: String,
    val name: String,
    val round: Int?,
    val attempt: Int,
    val startedAt: Long,
    val startedElapsedMs: Long,
    val completedAt: Long?,
    val completedElapsedMs: Long?,
    val status: String,
    val httpCode: Int?,
    val failureCode: String,
    val responseMs: Long?,
    val firstTextMs: Long?,
    val totalMs: Long?,
    val usage: AgentRequestUsage,
    val price: AgentTokenPrice?,
    val priceCaptured: Boolean,
    val localRuntime: LocalRuntimeMetrics? = null,
) {
    val outputTokensPerSecond: Double?
        get() {
            val tokens = usage.billableOutputTokens ?: usage.outputTokens ?: return null
            val finished = totalMs ?: return null
            val streamingMs = (finished - (firstTextMs ?: 0L)).coerceAtLeast(0L)
            val durationMs = if (streamingMs > 0L) streamingMs else finished
            return if (durationMs > 0L) tokens * 1_000.0 / durationMs else null
        }
}
