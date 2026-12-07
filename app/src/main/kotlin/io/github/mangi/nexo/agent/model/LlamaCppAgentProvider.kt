package io.github.mangi.nexo.agent.model

import android.os.SystemClock
import io.github.mangi.nexo.agent.runtime.AgentBillingTokens
import io.github.mangi.nexo.agent.runtime.AgentRunController
import io.github.mangi.nexo.agent.runtime.AgentTokenUsage
import org.json.JSONObject

internal object LlamaCppAgentProvider : SuspendingAgentProviderClient {
    override val id: String = "llama_cpp_gguf_builtin"

    override val capabilities: ProviderCapabilities = ProviderCapabilities(
        endpoint = EndpointKind.CHAT_COMPLETIONS,
        streamingText = true,
        streamingToolCalls = true,
        imageInput = false,
        toolResultImages = false,
        strictTools = false,
        parallelToolCalls = false,
    )

    override fun complete(
        request: ProviderRequest,
        runController: AgentRunController,
        onEvent: (ProviderEvent) -> Unit,
    ): ProviderResponse {
        val config = request.effectiveConfig
        require(config.model.isNotBlank()) { "本地模型记录 ID 为空" }
        onEvent(ProviderEvent.RequestStarted)
        onEvent(ProviderEvent.ResponseHeaders(200))
        val (_, exposedTools) = LocalTextToolProtocol.projectMessages(
            source = request.messages,
            tools = request.effectiveTools,
            contextWindow = config.knownContextWindow,
        )
        LocalTextToolProtocol.bootstrapCall(request.messages, request.effectiveTools)?.let { call ->
            val decoded = LocalTextToolProtocol.Decoded("", listOf(call), exposedTools)
            onEvent(ProviderEvent.BlockStart(AssistantBlockKind.TEXT, 0))
            LocalTextToolProtocol.emitCalls(decoded.calls, decoded.visibleText, onEvent = onEvent)
            val assistant = LocalTextToolProtocol.assistantMessage(decoded, "stop")
            onEvent(ProviderEvent.Completed(assistant.optString("finish_reason")))
            return ProviderResponse(assistant)
        }
        throw UnsupportedOperationException("LlamaCppAgentProvider requires completeSuspend")
    }

    override suspend fun completeSuspend(
        request: ProviderRequest,
        runController: AgentRunController,
        onEvent: (ProviderEvent) -> Unit,
    ): ProviderResponse {
        val config = request.effectiveConfig
        require(config.model.isNotBlank()) { "本地模型记录 ID 为空" }
        onEvent(ProviderEvent.RequestStarted)
        onEvent(ProviderEvent.ResponseHeaders(200))
        val startedElapsedMs = SystemClock.elapsedRealtime()
        val (messages, exposedTools) = LocalTextToolProtocol.projectMessages(
            source = request.messages,
            tools = request.effectiveTools,
            contextWindow = config.knownContextWindow,
        )
        LocalTextToolProtocol.bootstrapCall(request.messages, request.effectiveTools)?.let { call ->
            val decoded = LocalTextToolProtocol.Decoded("", listOf(call), exposedTools)
            onEvent(ProviderEvent.BlockStart(AssistantBlockKind.TEXT, 0))
            LocalTextToolProtocol.emitCalls(decoded.calls, decoded.visibleText, onEvent = onEvent)
            val assistant = LocalTextToolProtocol.assistantMessage(decoded, "stop")
            onEvent(ProviderEvent.Completed(assistant.optString("finish_reason")))
            return ProviderResponse(assistant)
        }
        val bridge = LocalModelEventStreamBridge(exposedTools, onEvent)
        val result = try {
            LlamaCppRuntimeManager.complete(
                recordId = config.model,
                systemPrompt = config.systemPrompt,
                messages = messages,
                runController = runController,
                runId = GgufRequestJournal.runId(request.sessionId, request.requestId),
                outputTokenCeiling = request.localOutputTokenCeiling(),
            ) { delta ->
                bridge.accept(delta)
            }
        } catch (failure: Throwable) {
            bridge.flushPartial()
            LocalRuntimeFailureTelemetry.emit(
                onEvent = onEvent,
                format = "GGUF",
                modelId = config.model,
                failure = failure,
                startedElapsedMs = startedElapsedMs,
                contextWindow = config.knownContextWindow,
            )
            throw failure
        }
        val decoded = LocalTextToolProtocol.decode(result.text, exposedTools)
        if (decoded.visibleText.isBlank() && decoded.calls.isEmpty()) {
            throw AgentModelFailure.stream(
                JSONObject().put("message", "本地模型没有返回文本"),
                "本地模型没有返回文本",
            )
        }
        bridge.finishWithDecoded(decoded)
        val metrics = result.metrics
        AgentTokenUsage(
            contextTokens = result.contextTokenCount,
            inputTokens = metrics?.promptTokens,
            outputTokens = result.tokenCount,
            cachedTokens = metrics?.promptCacheHitTokens,
            billingBasis = AgentBillingTokens.UNKNOWN,
            localRuntime = metrics,
        ).takeUnless(AgentTokenUsage::isEmpty)?.let { onEvent(ProviderEvent.Usage(it)) }
        val assistant = LocalTextToolProtocol.assistantMessage(decoded, result.finishReason)
        onEvent(ProviderEvent.Completed(assistant.optString("finish_reason")))
        return ProviderResponse(assistant)
    }
}
