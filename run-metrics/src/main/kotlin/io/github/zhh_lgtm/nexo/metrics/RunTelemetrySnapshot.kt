package io.github.zhh_lgtm.nexo.metrics

const val MAX_RUN_TRACE_STEPS = 512

object AgentMetricStatus {
    const val RUNNING = "running"
    const val SUCCEEDED = "succeeded"
    const val FAILED = "failed"
    const val CANCELLED = "cancelled"
    const val INTERRUPTED = "interrupted"
    const val LEGACY = "legacy"
}

data class AgentTraceStep(
    val sequence: Long, val elapsedMs: Long, val kind: String, val round: Int? = null,
    val label: String = "", val success: Boolean? = null,
)

data class AgentMetricModel(
    val index: Int, val providerId: String, val modelId: String, val name: String, val metrics: AgentRunMetrics,
    val price: AgentTokenPrice? = null, val priceCaptured: Boolean = false,
)

data class AgentRunTelemetrySnapshot(
    val runId: String, val source: String, val operation: String, val conversationId: String,
    val roomId: String, val taskId: String, val startedAt: Long, val updatedAt: Long,
    val completedAt: Long?, val durationMs: Long, val status: String, val revision: Long,
    val metrics: AgentRunMetrics, val models: List<AgentMetricModel>, val trace: List<AgentTraceStep>,
    val omittedTraceSteps: Long,
    val recordId: String = runId,
    val children: List<AgentMetricChild> = emptyList(),
    val requests: List<AgentMetricRequest> = emptyList(),
    val projectId: String? = null,
)
