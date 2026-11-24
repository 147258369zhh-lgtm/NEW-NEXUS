package io.github.zhh_lgtm.nexo.metrics

/** Reported usage only. Null is unknown; zero is a reported zero. */
data class AgentRunMetrics(
    val rounds: Int = 0,
    val toolCalls: Int = 0,
    val succeededTools: Int = 0,
    val failedTools: Int = 0,
    val unresolvedTools: Int = 0,
    val inputTokens: Long? = null,
    val outputTokens: Long? = null,
    val reasoningTokens: Long? = null,
    val cachedTokens: Long? = null,
    val contextTokens: Int? = null,
    val inputReportedRounds: Int = 0,
    val outputReportedRounds: Int = 0,
    val imageBytes: Long = 0,
    val requestAttempts: Int = 0,
    val retries: Int = 0,
    val completedCompactions: Int = 0,
    @androidx.room.ColumnInfo(defaultValue = "0") val approvalRequests: Int = 0,
    @androidx.room.ColumnInfo(defaultValue = "0") val approvalsApproved: Int = 0,
    @androidx.room.ColumnInfo(defaultValue = "0") val approvalsRejected: Int = 0,
    @androidx.room.ColumnInfo(defaultValue = "0") val approvalsTimedOut: Int = 0,
    @androidx.room.ColumnInfo(defaultValue = "0") val approvalsCancelled: Int = 0,
    @androidx.room.ColumnInfo(defaultValue = "0") val approvalsFailed: Int = 0,
    val uncachedInputTokens: Long? = null,
    val cacheReadTokens: Long? = null,
    val cacheWriteTokens: Long? = null,
    val billableOutputTokens: Long? = null,
    @androidx.room.ColumnInfo(defaultValue = "0") val billingReportedRounds: Int = 0,
) {
    @get:androidx.room.Ignore
    val usageComplete: Boolean get() = rounds > 0 && inputReportedRounds == rounds && outputReportedRounds == rounds
    fun reportedTotalTokens(): Long? {
        val values = if (uncachedInputTokens != null && cacheReadTokens != null) {
            listOfNotNull(uncachedInputTokens, cacheReadTokens, cacheWriteTokens, billableOutputTokens ?: outputTokens)
        } else listOfNotNull(inputTokens, outputTokens)
        return values.takeIf { it.isNotEmpty() }?.sum()
    }
    fun successRate(): Float? = (succeededTools + failedTools).takeIf { it > 0 }
        ?.let { succeededTools.toFloat() / it }
}
