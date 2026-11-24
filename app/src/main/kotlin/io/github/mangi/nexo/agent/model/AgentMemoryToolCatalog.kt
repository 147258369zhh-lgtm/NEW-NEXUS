package io.github.mangi.nexo.agent.model

import io.github.mangi.nexo.data.repository.AgentMemoryStore
import org.json.JSONArray
import org.json.JSONObject

/** 声明持久记忆的有界读取与原子局部更新工具。 */
internal object AgentMemoryToolCatalog {
    fun appendTo(tools: JSONArray, writable: Boolean = true) {
        tools
            .put(
                AgentToolSchema.function(
                    name = "memory_get",
                    description = "Read persistent memory from the target scope’s MEMORY.md. Core memory and the heading index are already provided at run start, so call this only to inspect details, answer what is remembered, or refresh after a conflict. Use query for just-in-time retrieval instead of reading the whole file.",
                    parameters = JSONObject()
                        .put("type", "object")
                        .put(
                            "properties",
                            JSONObject()
                                .put(
                                    "query",
                                    JSONObject()
                                        .put("type", "string")
                                        .put("maxLength", 500)
                                        .put("description", "Optional case-insensitive text to search for in the full memory file."),
                                )
                                .put(
                                    "start_line",
                                    JSONObject()
                                        .put("type", "integer")
                                        .put("minimum", 1)
                                        .put("description", "1-based first line for paged reading when query is omitted; default 1."),
                                )
                                .put(
                                    "max_chars",
                                    JSONObject()
                                        .put("type", "integer")
                                        .put("minimum", AgentMemoryStore.MIN_READ_CHARS)
                                        .put("maximum", AgentMemoryStore.MAX_READ_CHARS)
                                        .put("description", "Maximum returned characters; default 12000, maximum 32000."),
                                )
                                .put(
                                    "scope",
                                    JSONObject()
                                        .put("type", "string")
                                        .put("enum", JSONArray().put("global").put("project").put("current"))
                                        .put("description", "Defaults to the current scope when attached. Use global for shared cross-conversation memory."),
                                )
                        ),
                ),
            )
        if (!writable) return
        val writeProperties = JSONObject()
            .put("mode", JSONObject().put("type", "string")
                .put("enum", JSONArray().put("replace_range").put("append").put("clear"))
                .put("description", "replace_range edits inclusive 1-based lines; append adds a distinct section; clear removes all memory."))
            .put("revision", JSONObject().put("type", "string").put("minLength", 64).put("maxLength", 64)
                .put("description", "Exact SHA-256 revision returned by memory_get or memory_write for the same target scope. Read that scope first."))
            .put("start_line", JSONObject().put("type", "integer").put("minimum", 1)
                .put("description", "Required for replace_range; inclusive 1-based first line."))
            .put("end_line", JSONObject().put("type", "integer").put("minimum", 1)
                .put("description", "Required for replace_range; inclusive 1-based last line."))
            .put("content", JSONObject().put("type", "string").put("maxLength", AgentMemoryStore.MAX_WRITE_CONTENT_CHARS)
                .put("description", "Replacement or appended Markdown, at most 3500 characters. Empty content deletes a replace_range."))
            .put("layer", JSONObject().put("type", "string")
                .put("enum", JSONArray().put("core").put("project").put("task").put("long_term").put("working").put("other"))
                .put("description", "For append: optional memory layer; defaults to the existing Markdown behavior."))
            .put("scope", JSONObject().put("type", "string")
                .put("enum", JSONArray().put("global").put("project").put("current"))
                .put("description", "Specify the target explicitly and read the same scope first. With an attached subject, an omitted scope never defaults to global. The model can only access scopes attached to the current run."))
        tools.put(
            AgentToolSchema.function(
                name = "memory_write",
                description = "Atomically update persistent MEMORY.md. Store durable facts, preferences and decisions in current for the active conversation, meeting or task; use global only for explicitly shared facts; never store secrets, credentials, verification codes, or transient requests. Use layer=core/project/task/long_term/working to keep memory separated; prefer replacing an existing section over blindly appending duplicates.",
                parameters = JSONObject().put("type", "object").put("properties", writeProperties)
                    .put("required", JSONArray().put("mode").put("revision")),
            ),
        )
    }
}
