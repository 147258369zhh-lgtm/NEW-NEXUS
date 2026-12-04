package io.github.mangi.nexo.agent.model

import org.json.JSONArray
import org.json.JSONObject

/** 只在当前 Agent run 的工具回合保留 Anthropic 签名块；稳定会话 DTO 不序列化该字段。 */
object AnthropicEphemeralState {
    private const val CONTENT_BLOCKS_KEY = "_nexo_anthropic_content_blocks"

    fun contentBlocks(message: JSONObject): JSONArray? = message.optJSONArray(CONTENT_BLOCKS_KEY)

    fun attachContentBlocks(message: JSONObject, blocks: JSONArray) {
        message.put(CONTENT_BLOCKS_KEY, JSONArray(blocks.toString()))
    }

    fun copyContentBlocks(source: JSONObject, target: JSONObject) {
        contentBlocks(source)?.let { attachContentBlocks(target, it) }
    }

    fun hasPendingToolResponse(messages: JSONArray): Boolean {
        for (index in messages.length() - 1 downTo 0) {
            val message = messages.optJSONObject(index) ?: continue
            if (message.optString("role") == "assistant") {
                return contentBlocks(message) != null &&
                    (message.optJSONArray("tool_calls")?.length() ?: 0) > 0
            }
        }
        return false
    }

    fun withoutContentBlocks(message: JSONObject): JSONObject =
        if (contentBlocks(message) == null) message else JSONObject(message.toString()).apply {
            remove(CONTENT_BLOCKS_KEY)
        }
}
