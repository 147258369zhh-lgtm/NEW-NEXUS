package io.github.mangi.nexo.ui.screens.plugin2

import org.json.JSONObject

internal fun applyPlugin2DslState(values: MutableMap<String, Any?>, document: JSONObject) {
    val state = document.optJSONObject("state") ?: return
    for (key in state.keys()) values[key] = state.opt(key)
}

private val stateBinding = Regex("""\{\{\s*state\.([A-Za-z0-9_.-]+)\s*\}\}""")

internal fun resolvePlugin2DslText(raw: String, values: Map<String, Any?>): String =
    stateBinding.replace(raw) { values[it.groupValues[1]]?.toString().orEmpty() }
