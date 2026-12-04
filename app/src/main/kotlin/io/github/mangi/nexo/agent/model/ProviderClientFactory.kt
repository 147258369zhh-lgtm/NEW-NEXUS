package io.github.mangi.nexo.agent.model

import io.github.mangi.nexo.data.model.ProviderTypes
import io.github.mangi.nexo.data.model.EmbeddedMagpieConnection
import io.github.mangi.nexo.data.model.OpenAiEndpointMode
import io.github.mangi.nexo.data.provider.ProviderConnectionProfile
import io.github.mangi.nexo.data.repository.LocalModelRepository

internal object ProviderClientFactory {
    fun isEmbeddedClient(config: AgentModelClient.ModelConfig, provider: AgentProviderClient): Boolean =
        config.isEmbeddedLocalTextModel() && provider === getClient(config)

    fun getClient(config: AgentModelClient.ModelConfig): AgentProviderClient {
        if (io.github.mangi.nexo.agent.packages.PackageAiRegistry.isPackageProvider(config.providerId))
            return PackageAiAgentProvider(io.github.mangi.nexo.data.datastore.SettingsDataStore.applicationContext())
        if (config.providerId == LocalModelRepository.BUILTIN_PROVIDER_ID) {
            return LiteRtLmAgentProvider
        }
        if (config.providerId == LocalModelRepository.BUILTIN_GGUF_PROVIDER_ID) {
            return LlamaCppAgentProvider
        }
        if (config.providerId == LocalModelRepository.BUILTIN_MNN_PROVIDER_ID) {
            return MnnAgentProvider
        }
        if (config.openAiEndpointMode == EmbeddedMagpieConnection.MODE ||
            config.openAiEndpointMode == EmbeddedMagpieConnection.GATEWAY_MODE
        ) return OpenAiChatCompletionsProvider
        ProviderConnectionProfile.forAuthMode(config.authMode)?.let { profile ->
            return when (profile.endpointMode) {
                OpenAiEndpointMode.RESPONSES -> OpenAiResponsesProvider
                else -> OpenAiChatCompletionsProvider
            }
        }
        return when (config.providerType) {
            ProviderTypes.OPENAI_COMPATIBLE -> when (config.openAiEndpointMode) {
                OpenAiEndpointMode.RESPONSES -> OpenAiResponsesProvider
                else -> OpenAiChatCompletionsProvider
            }
            ProviderTypes.ANTHROPIC -> AnthropicMessagesProvider
            ProviderTypes.GEMINI -> when (config.geminiEndpointMode) {
                io.github.mangi.nexo.data.model.GeminiEndpointMode.AI_STUDIO -> GeminiInteractionsProvider
                io.github.mangi.nexo.data.model.GeminiEndpointMode.VERTEX_STANDARD,
                io.github.mangi.nexo.data.model.GeminiEndpointMode.VERTEX_EXPRESS -> VertexGenerateContentProvider
                else -> error("未知 Gemini 接入模式")
            }
            else -> error("不支持的 Provider 协议类型：${config.providerType}")
        }
    }
}
