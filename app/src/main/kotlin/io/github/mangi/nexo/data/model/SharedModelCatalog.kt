package io.github.mangi.nexo.data.model

/** Advertised/configured capabilities, not the outcome of a connection probe. */
internal enum class CatalogCapability(val label: String) {
    TEXT("文本"), TOOLS("工具调用"), VISION("看图"), IMAGE_GENERATION("生图"),
    ASR("语音识别"), TTS("语音合成"),
}

internal fun catalogCapabilities(
    input: List<String>, output: List<String>, text: Boolean,
    tools: Boolean = false, vision: Boolean = false, imageGeneration: Boolean = false,
): List<CatalogCapability> = buildList {
    if (text) add(CatalogCapability.TEXT)
    if (tools) add(CatalogCapability.TOOLS)
    if (vision || input.any { it.equals("image", true) }) add(CatalogCapability.VISION)
    if (imageGeneration || output.any { it.equals("image", true) }) add(CatalogCapability.IMAGE_GENERATION)
    if (input.any { it.equals("audio", true) } && output.any { it.equals("text", true) }) add(CatalogCapability.ASR)
    if (input.any { it.equals("text", true) } && output.any { it.equals("audio", true) }) add(CatalogCapability.TTS)
}

internal fun Model.catalogCapabilities(): List<CatalogCapability> = catalogCapabilities(
    input = inputModalities,
    output = outputModalities,
    text = catalogAcceptsChat(),
    tools = toolCall == true,
    // Explicitly disabled vision takes precedence over the advertised input modality.
    vision = attachment == true,
    imageGeneration = modelId.isDedicatedOpenAiImageModel(),
).filterNot { it == CatalogCapability.VISION && attachment == false }

internal fun Model.catalogAcceptsChat(): Boolean = isChatModel() &&
    (inputModalities.isEmpty() || inputModalities.any { it.equals(Model.TEXT_MODALITY, true) })

internal fun ProviderSetting.chatSelectionIssue(model: Model): String? = when {
    !isEnabled -> "服务商已停用"
    !model.isEnabled -> "模型已停用"
    authMode != ProviderAuthModes.API_KEY && !ProviderAuthModes.isOAuth(authMode) -> "不支持的连接方式"
    !hasUsableConnection() -> "连接未配置"
    !model.catalogAcceptsChat() -> "此处需要支持文本对话的模型"
    else -> null
}

internal fun ProviderSetting.modelCatalogSource(model: Model): String =
    if (model.source == ModelSource.LOCAL || ProviderEndpoint.isLocalOrPrivate(baseUrl)) "本地 / 局域网" else "在线"
