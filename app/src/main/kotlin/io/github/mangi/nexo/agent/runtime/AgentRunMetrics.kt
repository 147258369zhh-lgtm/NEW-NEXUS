package io.github.mangi.nexo.agent.runtime
import io.github.zhh_lgtm.nexo.metrics.AgentRunMetrics

/** A final/cumulative usage event replaces that round's counters instead of double counting it. */
internal class AgentRunMetricsCollector {
    private val rounds = linkedSetOf<Int>()
    private val usage = linkedMapOf<Int, AgentTokenUsage>()
    private val models = mutableMapOf<Int, Int>()
    private data class Tool(val round: Int, val success: Boolean?)
    private val tools = linkedMapOf<String, Tool>()
    private val imageBytes = mutableMapOf<Int, Long>()
    private val requests = mutableMapOf<Int, Int>()
    private val retries = mutableMapOf<Int, Int>()
    private val compactions = mutableMapOf<Int, MutableSet<String>>()
    private data class Approval(val model: Int, val phase: RunApprovalPhase)
    private val approvals = linkedMapOf<String, Approval>()
    private val initialImages = mutableMapOf<Int, Long>()
    private var currentModel = 0

    fun modelAttempt(index: Int) { currentModel = index }

    private fun ensureRound(value: Int) {
        rounds += value
        models.putIfAbsent(value, currentModel)
    }

    private fun tool(round: Int, id: String, hosted: Boolean, outcome: Boolean? = null) {
        ensureRound(round)
        val key = "${if (hosted) "hosted" else "local"}:$round:$id"
        tools[key] = Tool(round, outcome ?: tools[key]?.success)
    }

    fun accept(event: AgentEvent) {
        when (event) {
            is AgentEvent.RunStarted -> initialImages.putIfAbsent(currentModel, event.initialImageBytes.coerceAtLeast(0).toLong())
            is AgentEvent.RoundStarted -> ensureRound(event.round)
            is AgentEvent.ProviderRequestStarted -> {
                ensureRound(event.round)
                requests[event.round] = (requests[event.round] ?: 0) + 1
            }
            is AgentEvent.ModelRetryScheduled -> retries[currentModel] = (retries[currentModel] ?: 0) + 1
            is AgentEvent.ContextCompaction -> if (event.phase == AgentEvent.ContextCompaction.PHASE_COMPLETED) {
                compactions.getOrPut(currentModel) { mutableSetOf() } += event.operationId
            }
            is AgentEvent.ApprovalChanged -> {
                val existing = approvals[event.approvalId]
                if (existing == null || existing.phase == RunApprovalPhase.REQUESTED) {
                    approvals[event.approvalId] = Approval(existing?.model ?: currentModel, event.phase)
                }
            }
            is AgentEvent.UsageReceived -> {
                ensureRound(event.round)
                usage[event.round] = (usage[event.round] ?: AgentTokenUsage()).mergeCumulative(event.usage)
            }
            is AgentEvent.ToolStarted -> tool(event.round, event.toolCallId, false)
            is AgentEvent.HostedToolStarted -> tool(event.round, event.toolCallId, true)
            is AgentEvent.ToolFinished -> tool(event.round, event.toolCallId, false, event.success)
            is AgentEvent.HostedToolFinished -> tool(event.round, event.toolCallId, true, event.success)
            is AgentEvent.ToolImagesAttached -> {
                ensureRound(event.round)
                imageBytes[event.round] = (imageBytes[event.round] ?: 0L) + event.imageBytes.coerceAtLeast(0)
            }
            else -> Unit
        }
    }

    fun snapshot(modelIndex: Int? = null): AgentRunMetrics {
        val selectedRounds = rounds.filter { modelIndex == null || models[it] == modelIndex }
        val selectedUsage = selectedRounds.mapNotNull(usage::get)
        val billing = selectedUsage.map(AgentBillingTokens::from)
        fun billingSum(field: (AgentBillingTokens) -> Long?): Long? = billing.mapNotNull(field)
            .takeIf { it.isNotEmpty() }?.sum()
        fun sum(field: (AgentTokenUsage) -> Int?): Long? = selectedUsage.mapNotNull(field)
            .takeIf { it.isNotEmpty() }?.sumOf(Int::toLong)
        val outcomes = tools.values.filter { it.round in selectedRounds }.map { it.success }
        val approvalPhases = approvals.values.filter { modelIndex == null || it.model == modelIndex }.map { it.phase }
        return AgentRunMetrics(
            rounds = selectedRounds.size,
            toolCalls = outcomes.size,
            succeededTools = outcomes.count { it == true },
            failedTools = outcomes.count { it == false },
            unresolvedTools = outcomes.count { it == null },
            inputTokens = sum { it.inputTokens }, outputTokens = sum { it.outputTokens },
            reasoningTokens = sum { it.reasoningTokens }, cachedTokens = sum { it.cachedTokens },
            contextTokens = selectedUsage.lastOrNull { it.contextTokens != null }?.contextTokens,
            inputReportedRounds = selectedUsage.count { it.inputTokens != null },
            outputReportedRounds = selectedUsage.count { it.outputTokens != null },
            imageBytes = selectedRounds.sumOf { imageBytes[it] ?: 0L } +
                initialImages.filterKeys { modelIndex == null || it == modelIndex }.values.sum(),
            requestAttempts = selectedRounds.sumOf { requests[it] ?: 0 },
            retries = retries.filterKeys { modelIndex == null || it == modelIndex }.values.sum(),
            completedCompactions = compactions.filterKeys { modelIndex == null || it == modelIndex }.values.sumOf { it.size },
            approvalRequests = approvalPhases.size,
            approvalsApproved = approvalPhases.count { it == RunApprovalPhase.APPROVED },
            approvalsRejected = approvalPhases.count { it == RunApprovalPhase.REJECTED },
            approvalsTimedOut = approvalPhases.count { it == RunApprovalPhase.TIMED_OUT },
            approvalsCancelled = approvalPhases.count { it == RunApprovalPhase.CANCELLED },
            approvalsFailed = approvalPhases.count { it == RunApprovalPhase.FAILED },
            uncachedInputTokens = billingSum { it.uncachedInput }, cacheReadTokens = billingSum { it.cacheRead },
            cacheWriteTokens = billingSum { it.cacheWrite }, billableOutputTokens = billingSum { it.output },
            billingReportedRounds = billing.count { it.complete },
        )
    }
}
