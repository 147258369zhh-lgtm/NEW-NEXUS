package io.github.zhh_lgtm.nexo.ui.capabilities.mcp

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class McpDetailToolsTest {
    private data class Tool(val name: String, val readOnly: Boolean?)
    private val tools = listOf(Tool("write", null), Tool("duplicate", true), Tool("read", true),
        Tool("duplicate", false), Tool("delete", false))

    private fun rows(serverEnabled: Boolean = true, working: Boolean = false) = detailToolRows(
        tools, setOf("write", "duplicate", "read"), serverEnabled, working, Tool::name, Tool::readOnly,
    )

    @Test fun duplicateNamesKeepTheirPositionAndCanBeDisabledButNeverEnabledOrDebugged() {
        val rows = rows()
        assertEquals(listOf("tool:write:0", "tool:duplicate:1", "tool:read:2", "tool:duplicate:3", "tool:delete:4"),
            rows.map { it.key })
        for (row in listOf(rows[1], rows[3])) {
            assertTrue(row.checked)
            assertFalse(row.canDebug)
            assertEquals(McpToolToggle.RejectDuplicate, row.toggle(true))
            assertEquals(McpToolToggle.Apply, row.toggle(false))
        }
    }

    @Test fun enablingNeedsExplicitReadOnlyHintToSkipConfirmation() {
        val rows = rows()
        assertEquals(McpToolToggle.ConfirmEnable, rows[0].toggle(true))
        assertEquals(McpToolToggle.Apply, rows[2].toggle(true))
        assertEquals(McpToolToggle.ConfirmEnable, rows[4].toggle(true))
        assertTrue(rows[0].canDebug)
        assertFalse(rows[4].canDebug)
        assertFalse(rows(serverEnabled = false).any { it.canDebug })
        assertFalse(rows(working = true).any { it.canDebug })
    }
}
