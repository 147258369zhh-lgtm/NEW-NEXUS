package io.github.mangi.nexo.agent.runtime
import io.github.zhh_lgtm.nexo.metrics.LocalRuntimeMetrics

internal data class AgentTokenUsage(
    val contextTokens: Int? = null,
    val inputTokens: Int? = null,
    val outputTokens: Int? = null,
    val reasoningTokens: Int? = null,
    val cachedTokens: Int? = null,
    val billingBasis: Int = AgentBillingTokens.UNKNOWN,
    val cacheWriteTokens: Int? = null,
    val toolUseTokens: Int? = null,
    val localRuntime: LocalRuntimeMetrics? = null,
) {
    val isEmpty: Boolean
        get() = contextTokens == null &&
            inputTokens == null &&
            outputTokens == null &&
            reasoningTokens == null &&
            cachedTokens == null && cacheWriteTokens == null && toolUseTokens == null && localRuntime == null
}

/** Merge sparse cumulative receipts before deriving protocol-specific billing counters. */
internal fun AgentTokenUsage.mergeCumulative(later: AgentTokenUsage): AgentTokenUsage {
    fun valid(value: Int?, prior: Int?) = value?.takeIf { it >= 0 } ?: prior
    val invalid = listOf(later.inputTokens, later.outputTokens, later.reasoningTokens,
        later.cachedTokens, later.cacheWriteTokens, later.toolUseTokens).any { it != null && it < 0 }
    return AgentTokenUsage(
        contextTokens = valid(later.contextTokens, contextTokens),
        inputTokens = valid(later.inputTokens, inputTokens),
        outputTokens = valid(later.outputTokens, outputTokens),
        reasoningTokens = valid(later.reasoningTokens, reasoningTokens),
        cachedTokens = valid(later.cachedTokens, cachedTokens),
        billingBasis = if (invalid || billingBasis == AgentBillingTokens.INVALID) AgentBillingTokens.INVALID
            else later.billingBasis.takeIf { it != AgentBillingTokens.UNKNOWN } ?: billingBasis,
        cacheWriteTokens = valid(later.cacheWriteTokens, cacheWriteTokens),
        toolUseTokens = valid(later.toolUseTokens, toolUseTokens),
        localRuntime = later.localRuntime ?: localRuntime,
    )
}
