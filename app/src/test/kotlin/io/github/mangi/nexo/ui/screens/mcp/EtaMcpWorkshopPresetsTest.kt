package io.github.mangi.nexo.ui.screens.mcp

import io.github.mangi.nexo.data.model.McpServerSetting
import io.github.mangi.nexo.data.model.McpTransportType
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class EtaMcpWorkshopPresetsTest {
    @Test
    fun allowlistContainsOnlyPlainRemoteEndpointsAndNeverAutoEnablesThem() {
        val presets = EtaMcpWorkshopPresets.all
        assertTrue(presets.map { it.id }.containsAll(setOf(
            "slack", "tencent_meeting", "wps365", "aihot", "bocha", "metaso", "baidu_aisearch",
            "zhipu_search", "zhipu_reader", "github", "zhipu_zread", "tencent_lbs", "juhe",
        )))
        assertEquals(1, presets.count { it.auth == McpPresetAuth.PUBLIC })
        assertEquals(presets.size, presets.map { it.serverId }.toSet().size)
        assertEquals(presets.size, presets.map { it.endpoint.toHttpUrl() }.toSet().size)
        for (preset in presets) {
            val draft = preset.draft()
            val url = draft.url.toHttpUrl()
            assertTrue(url.isHttps)
            assertEquals("", url.username)
            assertEquals("", url.password)
            assertNull(url.query)
            assertNull(url.fragment)
            assertEquals(McpTransportType.HTTP, draft.transportType)
            assertEquals(preset.auth.setting, draft.authorizationType)
            assertFalse(draft.enabled)
            assertTrue(draft.tools.isEmpty())
            assertTrue(draft.enabledToolNames.isEmpty())
            assertTrue(draft.stdioCommand.isEmpty() && draft.stdioArguments.isEmpty())
            assertTrue(draft.launchCommand.isEmpty() && draft.workingDirectory.isEmpty())
        }
    }

    @Test
    fun matchingExistingEndpointsAvoidsDuplicatesButDoesNotMatchLocalLaunchers() {
        val preset = EtaMcpWorkshopPresets.all.first { it.id == "slack" }
        val imported = McpServerSetting(id = "imported", name = "My Slack", url = "https://MCP.SLACK.COM:443/mcp")
        val saved = preset.draft()
        assertSame(imported, preset.installedIn(listOf(imported)))
        assertSame(saved, preset.installedIn(listOf(imported, saved)))
        assertNull(preset.installedIn(listOf(imported.copy(launchCommand = "local-launch"))))
        assertNull(preset.installedIn(listOf(imported.copy(transportType = McpTransportType.STDIO))))
        assertNull(preset.installedIn(listOf(saved.copy(url = "https://example.invalid/mcp"))))
    }

    @Test
    fun searchFindsServiceCategoryAndAuthenticationMethod() {
        assertEquals(listOf("github"), EtaMcpWorkshopPresets.search("  gItHuB  ").map { it.id })
        assertTrue(EtaMcpWorkshopPresets.search("办公").all { it.group == McpPresetGroup.OFFICE })
        assertEquals(setOf("aihot"), EtaMcpWorkshopPresets.search("无需凭证").map { it.id }.toSet())
        assertTrue(EtaMcpWorkshopPresets.search("no such service").isEmpty())
    }

    @Test
    fun catalogModelRejectsUnsafeUrlForms() {
        val seed = EtaMcpWorkshopPresets.all.first()
        for (url in listOf(
            "http://example.invalid/mcp",
            "https://user:secret@example.invalid/mcp",
            "https://example.invalid/mcp?key=secret",
            "https://example.invalid/mcp#fragment",
        )) {
            assertThrows(IllegalArgumentException::class.java) { seed.copy(endpoint = url) }
        }
    }
}
