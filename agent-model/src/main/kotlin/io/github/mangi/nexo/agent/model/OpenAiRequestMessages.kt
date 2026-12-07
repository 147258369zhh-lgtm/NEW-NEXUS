package io.github.mangi.nexo.agent.model

import org.json.JSONArray
import org.json.JSONObject

/** 将 Nexo 会话消息投影为 OpenAI-compatible 请求所需的系统指令结构。 */
object OpenAiRequestMessages {
    private const val PROMPT_INJECTION_MARKER = "_nexo_prompt_injection"

    fun forChatCompletions(
        source: JSONArray,
        preserveAssistantPrefill: Boolean = true,
        deepSeekPrefixFlag: Boolean = false,
    ): JSONArray {
        val system = collectInstructions(source, SYSTEM_ROLES)
        val copied = JSONArray().also { messages ->
            for (index in 0 until source.length()) {
                val item = source.opt(index)
                messages.put(if (item is JSONObject) JSONObject(item.toString()) else item)
            }
        }
        // system 合并前保留原始边界，不能把跨消息的工具结果误配为完整批次。
        ChatToolCallHistory.repairCompleteBatches(copied)
        val lastObjectIndex = (copied.length() - 1 downTo 0).firstOrNull { copied.optJSONObject(it) != null } ?: -1
        return JSONArray().also { messages ->
            if (system.isNotBlank()) {
                messages.put(JSONObject().put("role", "system").put("content", system))
            }
            for (index in 0 until copied.length()) {
                val message = copied.optJSONObject(index) ?: continue
                val role = message.optString("role")
                if (role in SYSTEM_ROLES) continue
                val isInjectedAssistant = role == "assistant" && message.optBoolean(PROMPT_INJECTION_MARKER)
                if (isInjectedAssistant) {
                    val isTrailing = index == lastObjectIndex
                    if (!isTrailing || !preserveAssistantPrefill) continue
                    val prefillContent = providerMessageText(message.opt("content"))
                    if (prefillContent.isBlank()) continue
                    val prefill = JSONObject()
                        .put("role", "assistant")
                        .put("content", prefillContent)
                    if (deepSeekPrefixFlag) prefill.put("prefix", true)
                    messages.put(prefill)
                    continue
                }
                messages.put(message.apply {
                    // Local metadata and other providers' continuation state are not Chat fields.
                    keys().asSequence().filter { it.startsWith("_eta_") || it.startsWith("_nexo_") }
                        .toList().forEach(::remove)
                })
            }
        }
    }

    fun responsesInstructions(source: JSONArray): String =
        collectInstructions(source, SYSTEM_ROLES)

    private fun collectInstructions(source: JSONArray, roles: Set<String>): String =
        buildList {
            for (index in 0 until source.length()) {
                val message = source.optJSONObject(index) ?: continue
                if (message.optString("role") !in roles) continue
                providerMessageText(message.opt("content"))
                    .trim()
                    .takeIf(String::isNotEmpty)
                    ?.let(::add)
            }
        }.joinToString("\n\n")

    private val SYSTEM_ROLES = setOf("system")
}
