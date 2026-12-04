package io.github.mangi.nexo.agent.model

import org.json.JSONException
import org.json.JSONObject

/** Changes only the legacy thinking fields, after an explicit rejection of that request shape. */
object AnthropicAdaptiveRetry {
    const val FAILURE_CODE = "ANTHROPIC_ADAPTIVE_THINKING_REQUIRED"
    private const val MODEL = "claude-opus-5-5"
    private val supportedEfforts = setOf("low", "medium", "high", "xhigh", "max")

    private fun legacyThinking(payload: JSONObject): JSONObject? {
        if (payload.optString("model") != MODEL) return null
        return payload.optJSONObject("thinking")?.takeIf {
            it.optString("type") == "enabled" && (it.opt("budget_tokens") as? Number)?.toLong()?.let { n -> n > 0 } == true
        }
    }

    fun matches(payload: JSONObject, errorBody: String): Boolean {
        if (legacyThinking(payload) == null) return false
        val error = try {
            JSONObject(errorBody).optJSONObject("error")
        } catch (_: JSONException) {
            null
        } ?: return false
        if (error.optString("type") != "invalid_request_error") return false
        val message = error.optString("message").lowercase()
        return "requires adaptive thinking" in message && "thinking.type" in message && "output_config.effort" in message
    }

    fun rewrite(payload: JSONObject) {
        val thinking = legacyThinking(payload) ?: return
        thinking.put("type", "adaptive")
        thinking.remove("budget_tokens")
        val outputConfig = payload.optJSONObject("output_config") ?: JSONObject()
        if (outputConfig.optString("effort") !in supportedEfforts) outputConfig.put("effort", "low")
        payload.put("output_config", outputConfig)
    }
}
