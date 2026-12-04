package io.github.mangi.nexo.agent.virtualdisplay

import io.github.mangi.nexo.agent.accessibility.AgentAccessibilityBridge
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class VirtualDisplayBatchCTest {
    @Test
    fun parseMoveResultOutputStripsResultPrefixAndDiagnosticLines() {
        val raw = """
            starting privileged helper
            ${VirtualDisplayCommandMain.RESULT_PREFIX}{"ok":true,"task_id":42,"target_display_id":0}
        """.trimIndent()
        val parsed = VirtualDisplayCommandMain.parseMoveResultOutput(raw)
        assertNotNull(parsed)
        assertTrue(parsed!!.optBoolean("ok"))
        assertEquals(42, parsed.optInt("task_id"))
        assertEquals(0, parsed.optInt("target_display_id"))
    }

    @Test
    fun accessibilityBridgeStateUriMatchesManifestProviderAuthority() {
        assertEquals("io.github.zhh_lgtm.nexo.accessibility.bridge", AgentAccessibilityBridge.STATE_URI.authority)
    }
}
