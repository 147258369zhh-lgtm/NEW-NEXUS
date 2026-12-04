package io.github.mangi.nexo.agent.model

import org.json.JSONObject

// A decoded provider output that makes an empty relay response unsafe to replay.
const val PROVIDER_OTHER_RELAY_OUTPUT = "_nexo_other_relay_output"

data class ProviderCapabilities(
    val endpoint: EndpointKind,
    val streamingText: Boolean,
    val streamingToolCalls: Boolean,
    val imageInput: Boolean,
    val toolResultImages: Boolean,
    val strictTools: Boolean,
    val parallelToolCalls: Boolean
)

enum class EndpointKind {
    CHAT_COMPLETIONS,
    RESPONSES,
    ANTHROPIC_MESSAGES,
    GEMINI_INTERACTIONS,
    VERTEX_GENERATE_CONTENT,
}

enum class ProviderRequestPurpose {
    CHAT, COMPACTION, REPLY_REWRITE, TRANSCRIPT_REFINE, FALLBACK, MEMORY_EXTRACTION, APPROVAL_REVIEW, TITLE_GENERATION,
    PROMPT_OPTIMIZATION, SKILL_REVIEW;

    val allowsTools: Boolean get() = this == CHAT
    val acceptsSteering: Boolean get() = this == CHAT || this == FALLBACK
    val allowsAutomaticRetry: Boolean get() = this != PROMPT_OPTIMIZATION
}

data class ProviderResponse(
    val assistantMessage: JSONObject
) {
    val stopReason: AssistantStopReason
        get() = AssistantStopReason.fromWireValue(assistantMessage.optString("finish_reason"))
}

enum class AssistantStopReason {
    END_TURN,
    TOOL_USE,
    OUTPUT_LIMIT,
    CONTENT_FILTER,
    UNKNOWN;

    companion object {
        fun fromWireValue(value: String?): AssistantStopReason =
            when (value?.trim()?.lowercase()) {
                "stop", "end_turn" -> END_TURN
                "tool_calls", "tool_use" -> TOOL_USE
                "length", "max_tokens" -> OUTPUT_LIMIT
                "content_filter", "refusal" -> CONTENT_FILTER
                else -> UNKNOWN
            }
    }
}
