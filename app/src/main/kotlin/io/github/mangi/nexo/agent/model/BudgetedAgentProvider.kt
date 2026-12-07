package io.github.mangi.nexo.agent.model

import io.github.mangi.nexo.agent.runtime.AgentBillingTokens
import io.github.mangi.nexo.agent.runtime.AgentRunController
import io.github.mangi.nexo.agent.runtime.AgentTokenUsage
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext

/** Reserves before transport entry and before each compatibility retry's actual request event. */
internal class BudgetedAgentProvider private constructor(private val delegate: AgentProviderClient) : SuspendingAgentProviderClient {
    override val id get() = delegate.id
    override val capabilities get() = delegate.capabilities

    override fun estimateInputTokens(request: ProviderRequest, runController: AgentRunController): Int? {
        // Token counting can itself be a provider request. The caller has a local estimate.
        if (runController.isOnDeviceOnly && !isEmbeddedProvider(request)) return null
        return delegate.estimateInputTokens(request, runController)
    }

    private fun isEmbeddedProvider(request: ProviderRequest): Boolean =
        ProviderClientFactory.isEmbeddedClient(request.effectiveConfig, delegate)

    override fun complete(
        request: ProviderRequest,
        runController: AgentRunController,
        onEvent: (ProviderEvent) -> Unit,
    ): ProviderResponse {
        if (runController.isOnDeviceOnly && !isEmbeddedProvider(request)) {
            throw AgentModelFailure("ON_DEVICE_MODEL_REQUIRED", false, "本次任务要求仅在本机处理，请选择设备上的内置模型。")
        }
        val localKind = LocalEngineKind.fromProviderId(delegate.id)
        return if (localKind != null) {
            val recordId = request.effectiveConfig.model
            io.github.mangi.nexo.agent.runtime.LocalInferenceScheduling.execute(runController, recordId) {
                runBlocking {
                    NexoLocalEngines.arbiter.acquireForInference(localKind, recordId)
                }
                try {
                    completeAccounted(request, runController, onEvent, local = true)
                } finally {
                    val wasInterrupted = Thread.interrupted()
                    try {
                        runBlocking(NonCancellable) {
                            NexoLocalEngines.arbiter.releaseAfterInference(localKind, recordId)
                        }
                    } finally {
                        if (wasInterrupted) Thread.currentThread().interrupt()
                    }
                }
            }
        } else {
            completeAccounted(request, runController, onEvent, local = false)
        }
    }

    override suspend fun completeSuspend(
        request: ProviderRequest,
        runController: AgentRunController,
        onEvent: (ProviderEvent) -> Unit,
    ): ProviderResponse {
        if (runController.isOnDeviceOnly && !isEmbeddedProvider(request)) {
            throw AgentModelFailure("ON_DEVICE_MODEL_REQUIRED", false, "本次任务要求仅在本机处理，请选择设备上的内置模型。")
        }
        val localKind = LocalEngineKind.fromProviderId(delegate.id)
        return if (localKind != null) {
            val recordId = request.effectiveConfig.model
            io.github.mangi.nexo.agent.runtime.LocalInferenceScheduling.executeSuspend(runController, recordId) {
                NexoLocalEngines.arbiter.acquireForInference(localKind, recordId)
                try {
                    completeAccountedSuspend(request, runController, onEvent, local = true)
                } finally {
                    withContext(NonCancellable) {
                        NexoLocalEngines.arbiter.releaseAfterInference(localKind, recordId)
                    }
                }
            }
        } else {
            completeAccountedSuspend(request, runController, onEvent, local = false)
        }
    }

    private fun completeAccounted(
        request: ProviderRequest,
        runController: AgentRunController,
        onEvent: (ProviderEvent) -> Unit,
        local: Boolean,
    ): ProviderResponse {
        val budget = runController.modelBudget ?: return delegate.complete(request, runController, onEvent)
        var ticket = budget.reserve(request, local)
        var usage: AgentTokenUsage? = null
        var started = false
        var successful = false
        var ticketOpen = true
        try {
            val ceiling = listOfNotNull(request.budgetOutputTokenCeiling, ticket.outputTokenCeiling).minOrNull()
            val response = delegate.complete(request.copy(budgetOutputTokenCeiling = ceiling), runController) { event ->
                if (event == ProviderEvent.RequestStarted) {
                    if (started) {
                        budget.settle(ticket, usage, false)
                        ticketOpen = false
                        ticket = budget.reserve(request, local)
                        ticketOpen = true
                        usage = null
                    }
                    started = true
                }
                if (event is ProviderEvent.Usage) usage = merge(usage, event.usage)
                onEvent(event)
            }
            successful = true
            return response
        } finally {
            if (ticketOpen) {
                budget.settle(
                    ticket,
                    if (started) usage else AgentTokenUsage(inputTokens = 0, outputTokens = 0, billingBasis = AgentBillingTokens.OPENAI),
                    successful,
                )
            }
        }
    }

    private suspend fun completeAccountedSuspend(
        request: ProviderRequest,
        runController: AgentRunController,
        onEvent: (ProviderEvent) -> Unit,
        local: Boolean,
    ): ProviderResponse {
        val budget = runController.modelBudget ?: return delegate.completeSuspend(request, runController, onEvent)
        var ticket = budget.reserve(request, local)
        var usage: AgentTokenUsage? = null
        var started = false
        var successful = false
        var ticketOpen = true
        try {
            val ceiling = listOfNotNull(request.budgetOutputTokenCeiling, ticket.outputTokenCeiling).minOrNull()
            val response = delegate.completeSuspend(request.copy(budgetOutputTokenCeiling = ceiling), runController) { event ->
                if (event == ProviderEvent.RequestStarted) {
                    if (started) {
                        budget.settle(ticket, usage, false)
                        ticketOpen = false
                        ticket = budget.reserve(request, local)
                        ticketOpen = true
                        usage = null
                    }
                    started = true
                }
                if (event is ProviderEvent.Usage) usage = merge(usage, event.usage)
                onEvent(event)
            }
            successful = true
            return response
        } finally {
            if (ticketOpen) {
                budget.settle(
                    ticket,
                    if (started) usage else AgentTokenUsage(inputTokens = 0, outputTokens = 0, billingBasis = AgentBillingTokens.OPENAI),
                    successful,
                )
            }
        }
    }

    private fun merge(previous: AgentTokenUsage?, next: AgentTokenUsage): AgentTokenUsage = if (previous == null) next else AgentTokenUsage(
        contextTokens = next.contextTokens ?: previous.contextTokens,
        inputTokens = next.inputTokens ?: previous.inputTokens,
        outputTokens = next.outputTokens ?: previous.outputTokens,
        reasoningTokens = next.reasoningTokens ?: previous.reasoningTokens,
        cachedTokens = next.cachedTokens ?: previous.cachedTokens,
        billingBasis = next.billingBasis.takeUnless { it == AgentBillingTokens.UNKNOWN } ?: previous.billingBasis,
        cacheWriteTokens = next.cacheWriteTokens ?: previous.cacheWriteTokens,
        toolUseTokens = next.toolUseTokens ?: previous.toolUseTokens,
        localRuntime = next.localRuntime ?: previous.localRuntime,
    )

    companion object {
        fun wrap(provider: AgentProviderClient): AgentProviderClient =
            if (provider is BudgetedAgentProvider) provider else BudgetedAgentProvider(provider)
    }
}
