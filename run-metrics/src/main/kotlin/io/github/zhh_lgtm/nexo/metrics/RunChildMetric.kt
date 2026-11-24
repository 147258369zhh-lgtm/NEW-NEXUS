package io.github.zhh_lgtm.nexo.metrics

data class AgentMetricChild(
    val scopeId: String, val parentScopeId: String, val index: Int, val kind: String,
    val parentRound: Int?, val toolCallId: String, val startedAt: Long, val completedAt: Long?,
    val durationMs: Long, val status: String, val revision: Long,
    val providerId: String, val modelId: String, val name: String, val metrics: AgentRunMetrics,
    val price: AgentTokenPrice?, val priceCaptured: Boolean,
)
