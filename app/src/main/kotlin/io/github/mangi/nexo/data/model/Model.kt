package io.github.mangi.nexo.data.model

import kotlinx.serialization.Serializable

@Serializable
data class Model(
    val id: String,
    val modelId: String,
    val displayName: String,
    val ownedBy: String? = null,
    val isEnabled: Boolean = true,
    val isBuiltIn: Boolean = false,
    val sortOrder: Int = 0,
    /** Catalog-advertised context window or input-token ceiling, not a runtime estimate. */
    val contextWindow: Int? = null,
    /** Explicitly configured window. Null tracks the automatic catalog value. */
    val contextWindowOverride: Int? = null,
    val inputModalities: List<String> = listOf(TEXT_MODALITY),
    val outputModalities: List<String> = listOf(TEXT_MODALITY),
    val attachment: Boolean? = null,
    val toolCall: Boolean? = null,
    val tryUnknownCapabilities: Boolean = false,
    val reasoning: Boolean? = null,
    val reasoningCapabilities: ModelReasoningCapabilities? = null,
    val reasoningOverride: Boolean? = null,
    val reasoningCapabilitiesOverride: ModelReasoningCapabilities? = null,
    val structuredOutput: Boolean? = null,
    val supportsTemperature: Boolean? = null,
    val customHeaders: List<CustomHeader> = emptyList(),
    val customBody: List<CustomBody> = emptyList(),
    val source: ModelSource = ModelSource.MANUAL,
    val createdAt: Long = System.currentTimeMillis(),
    val supportsImageEditing: Boolean? = null
) {
    val upstreamContextWindow: Int?
        get() = contextWindow?.takeIf { it > 0 }

    /** The known runtime window. Unknown stays null; compaction owns its own fallback budget. */
    val effectiveContextWindow: Int?
        get() {
            val upstream = upstreamContextWindow
            val configured = contextWindowOverride?.takeIf { it > 0 }
            return when {
                configured == null -> upstream
                upstream == null -> configured
                else -> minOf(configured, upstream)
            }
        }

    val effectiveReasoning: Boolean?
        get() = reasoningOverride ?: reasoning

    val effectiveReasoningCapabilities: ModelReasoningCapabilities?
        get() = when (reasoningOverride) {
            false -> null
            true -> reasoningCapabilitiesOverride ?: ModelReasoningCapabilities()
            null -> reasoningCapabilities
        }

    val supportsVision: Boolean
        get() = attachment ?: (inputModalities.any { it.equals(IMAGE_MODALITY, ignoreCase = true) } || tryUnknownCapabilities && isChatModel())

    internal val toolMode: ModelToolMode
        get() = when (toolCall) {
            true -> ModelToolMode.SUPPORTED
            false -> ModelToolMode.DISABLED
            null -> if (tryUnknownCapabilities && catalogAcceptsChat()) ModelToolMode.AUTO_TRY else ModelToolMode.UNKNOWN
        }

    val supportsTools: Boolean
        get() = toolMode == ModelToolMode.SUPPORTED || toolMode == ModelToolMode.AUTO_TRY

    val supportsReasoning: Boolean
        get() = effectiveReasoning == true

    companion object {
        const val TEXT_MODALITY = "text"
        const val IMAGE_MODALITY = "image"
    }
}

internal enum class ModelToolMode { SUPPORTED, AUTO_TRY, DISABLED, UNKNOWN }

@Serializable
enum class ModelSource {
    MANUAL,
    REMOTE,
    CATALOG,
    LOCAL,
}
