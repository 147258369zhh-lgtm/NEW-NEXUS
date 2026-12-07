package io.github.mangi.nexo.agent.model

import io.github.mangi.nexo.agent.runtime.AgentRunController
import io.github.mangi.nexo.data.provider.ProviderConnectionProfile
import org.json.JSONArray

internal interface AgentProviderClient {
    val id: String
    val capabilities: ProviderCapabilities
    fun estimateInputTokens(request: ProviderRequest, runController: AgentRunController): Int? = null

    fun complete(
        request: ProviderRequest,
        runController: AgentRunController,
        onEvent: (ProviderEvent) -> Unit = {}
    ): ProviderResponse
}

internal interface SuspendingAgentProviderClient : AgentProviderClient {
    suspend fun completeSuspend(
        request: ProviderRequest,
        runController: AgentRunController,
        onEvent: (ProviderEvent) -> Unit = {},
    ): ProviderResponse
}

internal suspend fun AgentProviderClient.completeSuspend(
    request: ProviderRequest,
    runController: AgentRunController,
    onEvent: (ProviderEvent) -> Unit = {},
): ProviderResponse = if (this is SuspendingAgentProviderClient) {
    completeSuspend(request, runController, onEvent)
} else {
    complete(request, runController, onEvent)
}

internal data class ProviderRequest(
    val config: AgentModelClient.ModelConfig,
    val messages: JSONArray,
    val tools: JSONArray,
    val sessionId: String = java.util.UUID.randomUUID().toString(),
    val purpose: ProviderRequestPurpose = ProviderRequestPurpose.CHAT,
    val budgetOutputTokenCeiling: Int? = null,
    val contextOutputTokenCeiling: Int? = null,
    /** Stable for this provider call and reused by AgentModelRetry; each new model round gets a new ID. */
    val requestId: String = java.util.UUID.randomUUID().toString(),
    val retryWithAnthropicAdaptiveThinking: Boolean = false,
    val isEmptyCompletionReplay: Boolean = false,
) {
    val effectiveConfig: AgentModelClient.ModelConfig get() {
        val connected = ProviderConnectionProfile.forAuthMode(config.authMode)?.let { profile ->
            config.copy(
                baseUrl = profile.baseUrl,
                providerType = profile.providerType,
                providerSourceType = profile.sourceType,
                openAiEndpointMode = profile.endpointMode,
                apiKey = "",
            )
        } ?: config
        return if (!purpose.allowsTools) {
            connected.copy(hostedWebSearchEnabled = false, extraBodyJson = "", customBody = emptyList())
        } else connected
    }
    val effectiveTools: JSONArray
        get() = if (purpose.allowsTools && config.supportsTools) {
            AgentToolSchema.sanitizeFunctionCatalog(tools)
        } else {
            JSONArray()
        }
}
