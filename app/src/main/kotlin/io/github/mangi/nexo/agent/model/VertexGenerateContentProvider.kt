package io.github.mangi.nexo.agent.model

import io.github.mangi.nexo.agent.runtime.AgentRunController
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

internal object VertexGenerateContentProvider : AgentProviderClient {
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    override val id: String = "vertex_generate_content"
    override val capabilities = ProviderCapabilities(
        endpoint = EndpointKind.VERTEX_GENERATE_CONTENT,
        streamingText = true,
        streamingToolCalls = true,
        imageInput = true,
        toolResultImages = false,
        strictTools = false,
        parallelToolCalls = true,
    )

    override fun complete(
        request: ProviderRequest,
        runController: AgentRunController,
        onEvent: (ProviderEvent) -> Unit,
    ): ProviderResponse = completeWithClient(request, runController, onEvent, AgentHttpClient.modelClient(request.purpose))

    internal fun completeWithClient(
        request: ProviderRequest,
        runController: AgentRunController,
        onEvent: (ProviderEvent) -> Unit,
        baseClient: OkHttpClient,
    ): ProviderResponse {
        val config = request.effectiveConfig
        val url = VertexEndpoint.url(config.geminiEndpointMode, config.baseUrl, config.model, stream = true)
        require(config.apiKey.isNotBlank() && config.apiKey.length <= 8192 && config.apiKey.none(Char::isISOControl)) {
            "请填写有效的 Google Cloud API Key"
        }
        val body = VertexGenerateContentRequest.build(config, request.messages, request.effectiveTools, request.purpose)
        ProviderBudgetOutputLimit.apply(body, request, capabilities.endpoint)
        val httpRequest = Request.Builder().url(url)
            .header("x-goog-api-key", config.apiKey)
            .header("Accept", "text/event-stream")
            .post(body.toString().toRequestBody(jsonMediaType)).build()
        val client = baseClient.newBuilder()
            .followRedirects(false).followSslRedirects(false).retryOnConnectionFailure(false).build()
        val call = client.newCall(httpRequest)
        val binding = runController.register(call::cancel)
        try {
            runController.throwIfCancelled()
            onEvent(ProviderEvent.RequestStarted)
            call.execute().use { response ->
                runController.throwIfCancelled()
                onEvent(ProviderEvent.ResponseHeaders(response.code))
                if (!response.isSuccessful) {
                    throw AgentModelFailure.http(response.code, response.peekBody(16_384).string())
                }
                val assistant = VertexGenerateContentStream(onEvent, requireToolSignature = !config.model.removePrefix("models/").startsWith("gemini-2.")).read(response.body.byteStream(), runController)
                onEvent(ProviderEvent.Completed(assistant.optString("finish_reason")))
                return ProviderResponse(assistant)
            }
        } catch (failure: Exception) {
            runController.throwIfCancelled()
            throw failure
        } finally {
            binding.close()
        }
    }
}
