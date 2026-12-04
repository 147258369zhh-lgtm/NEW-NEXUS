package io.github.mangi.nexo.ui.screens.plugin2

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test

class Plugin2DslStateTest {
    @Test fun handlerStateMergesOnlyReturnedKeysAndPreservesTypes() {
        val values = mutableMapOf<String, Any?>("draft" to "local", "count" to 1)
        applyPlugin2DslState(values, JSONObject("""{"state":{"count":2,"enabled":true,"label":"ok"}}"""))
        assertEquals(mapOf("draft" to "local", "count" to 2, "enabled" to true, "label" to "ok"), values)
        applyPlugin2DslState(values, JSONObject("""{"root":{"type":"divider"}}"""))
        assertEquals(4, values.size)
    }

    @Test fun textUsesLiteralKeysAndSinglePassSubstitution() {
        val values = mapOf("row-1.count" to 2, "reply" to "{{ state.missing }}", "ready" to false)
        assertEquals("2 / {{ state.missing }} / false /  / {{ data }}",
            resolvePlugin2DslText("{{state.row-1.count}} / {{ state.reply }} / {{state.ready}} / {{state.missing}} / {{ data }}", values))
    }
}
