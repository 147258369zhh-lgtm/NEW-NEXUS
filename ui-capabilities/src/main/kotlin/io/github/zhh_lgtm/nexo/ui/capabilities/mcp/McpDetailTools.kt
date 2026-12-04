package io.github.zhh_lgtm.nexo.ui.capabilities.mcp

import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.runtime.Composable

enum class McpToolToggle { RejectDuplicate, ConfirmEnable, Apply }

class McpDetailToolRow<T> internal constructor(
    val tool: T,
    val key: String,
    val checked: Boolean,
    val ambiguous: Boolean,
    val canDebug: Boolean,
    private val readOnly: Boolean,
) {
    fun toggle(enabled: Boolean): McpToolToggle = when {
        enabled && ambiguous -> McpToolToggle.RejectDuplicate
        enabled && !readOnly -> McpToolToggle.ConfirmEnable
        else -> McpToolToggle.Apply
    }
}

internal fun <T> detailToolRows(tools: List<T>, enabledNames: Set<String>, serverEnabled: Boolean,
    working: Boolean, nameOf: (T) -> String, readOnlyHint: (T) -> Boolean?): List<McpDetailToolRow<T>> {
    val counts = tools.groupingBy(nameOf).eachCount()
    return tools.mapIndexed { index, tool ->
        val name = nameOf(tool)
        val checked = name in enabledNames
        val ambiguous = counts.getValue(name) > 1
        McpDetailToolRow(tool, "tool:$name:$index", checked, ambiguous,
            serverEnabled && checked && !working && !ambiguous, readOnlyHint(tool) == true)
    }
}

fun <T> LazyListScope.mcpDetailTools(tools: List<T>, enabledNames: Set<String>, serverEnabled: Boolean,
    working: Boolean, nameOf: (T) -> String, readOnlyHint: (T) -> Boolean?,
    heading: @Composable (Int) -> Unit, empty: @Composable () -> Unit, row: @Composable (McpDetailToolRow<T>) -> Unit) {
    item(key = "tools_heading") { heading(tools.size) }
    if (tools.isEmpty()) item(key = "tools_empty") { empty() }
    else detailToolRows(tools, enabledNames, serverEnabled, working, nameOf, readOnlyHint).forEach { model ->
        item(key = model.key) { row(model) }
    }
}
