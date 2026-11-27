package io.github.mangi.nexo.ui.screens.mcp

import io.github.mangi.nexo.agent.connector.EtaMailDirectory
import io.github.mangi.nexo.agent.mcp.McpConnectorAuthorization
import io.github.mangi.nexo.data.model.McpAuthorizationType
import io.github.mangi.nexo.data.model.McpTransportType
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.security.MessageDigest

class EtaConnectorCatalogTest {
    @Test
    fun manifestKeepsAllEtaEntriesCategoriesAndOriginalGlyphsInUtf8() {
        val raw = asset(EtaConnectorCatalog.assetPath)
        assertFalse(raw.contains('\uFFFD'))
        assertFalse(raw.contains("\\uFFFD", ignoreCase = true))
        val entries = EtaConnectorCatalog.parse(raw)
        assertEquals(185, entries.size)
        assertEquals(185, entries.map { it.id }.toSet().size)
        assertEquals(EtaConnectorCategory.entries.toSet(), entries.map { it.category }.toSet())
        val glyphs = entries.sortedBy { it.id }.joinToString("\n") { "${it.id}:${it.mark}:${it.tint}" }
        val fingerprint = MessageDigest.getInstance("SHA-256").digest(glyphs.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it.toInt() and 0xff) }
        assertEquals("28506234dc583f107d28484649a06f487974f4eac6771cdee9bdbfd9b4406ed1", fingerprint)
        assertTrue(entries.any { it.name == "QQ 邮箱" })
    }

    @Test
    fun localPresetsAndConnectionCenterHaveExactlyTheirOwnEntries() {
        val entries = EtaConnectorCatalog.parse(asset(EtaConnectorCatalog.assetPath))
        val native = entries.filter { it.isNonMcp }
        val mail = native.filter { it.auth == EtaConnectorAuth.EMAIL }
        assertEquals(EtaMailDirectory.providers.map { it.id }.toSet(), mail.map { it.id }.toSet())
        assertEquals(20, mail.size)
        assertEquals(setOf("pan115", "pan123"), native.filter { it.auth == EtaConnectorAuth.CLOUD_DRIVE }.map { it.id }.toSet())
        assertTrue(native.all { it.toRemotePreset() == null && it.endpoint == null })
        val local = entries.filter { it.auth == EtaConnectorAuth.COMMAND }
        val localIds = Json.parseToJsonElement(asset("catalog/eta-stdio-v1.json")).jsonObject.keys
        assertEquals(82, local.size)
        assertEquals(localIds, local.map { it.id }.toSet())
        assertTrue(local.all { !it.isNonMcp && it.toRemotePreset() == null && it.endpoint == null })
        assertFalse(entries.single { it.id == "box" }.isNonMcp)
        assertFalse(entries.single { it.id == "baidu_netdisk" }.isNonMcp)
    }

    @Test
    fun playwrightUsesPreparedDebianBrowserWithoutDownloadingAtCallTime() {
        val entry = EtaConnectorCatalog.parse(asset(EtaConnectorCatalog.assetPath)).single { it.id == "playwright" }
        val recipe = EtaStdioPresets.parse(asset(EtaStdioPresets.assetPath)).getValue(entry.id)
        val draft = recipe.draft(entry, "debian", "")
        assertEquals("nexo-playwright-mcp", draft.stdioCommand)
        assertEquals("debian", draft.executionTarget)
        assertEquals("proot", draft.linuxBackend)
        assertTrue(draft.stdioArguments.isEmpty())
        assertFalse(draft.enabled)
        assertThrows(IllegalArgumentException::class.java) { recipe.draft(entry, "alpine", "") }
    }

    @Test
    fun remoteOAuthProvidersCreateDisabledDraftsThatStillRequireBrowserAuthorization() {
        val entries = EtaConnectorCatalog.parse(asset(EtaConnectorCatalog.assetPath))
        val oauth = entries.filter { it.auth == EtaConnectorAuth.OAUTH }
        assertEquals(49, oauth.size)
        assertEquals("https://mcp.notion.com/mcp", oauth.single { it.id == "notion" }.endpoint)
        oauth.filterNot { it.id == "tencent_meeting" }.forEach { entry ->
            val preset = requireNotNull(entry.toRemotePreset())
            assertEquals(McpPresetAuth.BROWSER_OAUTH, preset.auth)
            assertEquals("浏览器授权", preset.auth.label)
            assertTrue(preset.credentialNames.isEmpty())
            val draft = preset.draft()
            assertEquals(entry.endpoint, draft.url)
            assertEquals(McpAuthorizationType.OAUTH, draft.authorizationType)
            assertEquals(McpTransportType.HTTP, draft.transportType)
            assertFalse(draft.enabled)
            assertTrue(draft.tools.isEmpty() && draft.enabledToolNames.isEmpty())
            assertTrue(draft.launchCommand.isEmpty() && draft.stdioCommand.isEmpty() && draft.stdioArguments.isEmpty())
        }
        val tencent = oauth.single { it.id == "tencent_meeting" }
        val reviewed = requireNotNull(tencent.toRemotePreset())
        assertEquals(McpPresetAuth.BEARER, reviewed.auth)
        assertTrue(reviewed.opensAuthorization)
        assertEquals(McpAuthorizationType.BEARER, reviewed.draft().authorizationType)
        assertFalse(reviewed.draft().enabled)
        assertEquals(McpConnectorAuthorization.TENCENT_MEETING_CREDENTIAL_PAGE,
            McpConnectorAuthorization.officialCredentialPage(reviewed.draft()))
        assertNull(tencent.copy(endpoint = null).toRemotePreset())
        val notion = oauth.single { it.id == "notion" }
        assertTrue(requireNotNull(notion.toRemotePreset()).opensAuthorization)
        assertNull(McpConnectorAuthorization.officialCredentialPage(requireNotNull(notion.toRemotePreset()).draft()))
        assertNull(notion.copy(endpoint = null).toRemotePreset())
        assertNull(notion.copy(endpoint = "https://mcp.notion.com/mcp?token=fixture").toRemotePreset())
        assertTrue(EtaMcpWorkshopPresets.all.all { preset -> entries.any { it.id == preset.id } })
    }

    @Test
    fun searchCombinesCaseInsensitiveTermsWithCategoryAndRemoteFilter() {
        val entries = EtaConnectorCatalog.parse(asset(EtaConnectorCatalog.assetPath))
        val remoteDrafts = entries.mapNotNull { entry -> entry.toRemotePreset()?.let { entry.id to it } }.toMap()
        fun ids(query: String, category: EtaConnectorCategory? = null, remoteOnly: Boolean = false) =
            EtaConnectorCatalog.browse(entries, query, category, remoteDrafts, remoteOnly).map { it.id }
        assertEquals(listOf("notion"), ids("  NoTiOn 浏览器授权 ", EtaConnectorCategory.OFFICE, true))
        assertEquals(listOf("qq_mail"), ids("QQ 邮箱", EtaConnectorCategory.EMAIL))
        assertEquals(emptyList<String>(), ids("QQ 邮箱", EtaConnectorCategory.EMAIL, true))
        assertTrue("pan115" in ids("", EtaConnectorCategory.CLOUD))
        assertTrue("pan115" !in ids("", EtaConnectorCategory.CLOUD, true))
        assertTrue("box" in ids("", EtaConnectorCategory.CLOUD, true))
        val domestic = EtaConnectorCatalog.browse(entries, "", null, remoteDrafts, remoteOnly = false, domesticOnly = true)
        assertTrue(domestic.any { it.id == "qq_mail" })
        assertFalse(domestic.any { it.id == "notion" })
        assertEquals("key", remoteDrafts.getValue("tencent_lbs").credentialNames.single())
    }

    @Test
    fun manifestRejectsReplacementCharactersCredentialsAndExecutableFields() {
        fun row(name: String = "Notion", endpoint: String = "https://mcp.notion.com/mcp", extra: String = "") = """
            {"schemaVersion":1,"entries":[{"id":"notion","name":"$name","summary":"文档","category":"OFFICE",
            "auth":"OAUTH","mark":"N","tint":"#111111","endpoint":"$endpoint"$extra}]}
        """.trimIndent()
        listOf("\uFFFD", "\\uFFFD", "\\ufffd").forEach { broken ->
            assertThrows(IllegalArgumentException::class.java) { EtaConnectorCatalog.parse(row(name = broken)) }
        }
        listOf(
            "http://mcp.notion.com/mcp", "https://someone:fixture@mcp.notion.com/mcp", "https://@mcp.notion.com/mcp",
            "https://mcp.notion.com/mcp?key=fixture", "https://mcp.notion.com/mcp#fragment",
            "https://mcp.notion.com:444/mcp", "https://127.0.0.1/mcp", "https://localhost/mcp",
            "https://service.local/mcp", "https://mcp.notion.com/a/../mcp", "https://mcp.notion.com/%6dcp",
        ).forEach { endpoint ->
            assertThrows(IllegalArgumentException::class.java) { EtaConnectorCatalog.parse(row(endpoint = endpoint)) }
        }
        listOf("clientId", "token", "launchCommand", "packageSpec", "environmentNames").forEach { unexpected ->
            assertThrows(IllegalArgumentException::class.java) {
                EtaConnectorCatalog.parse(row(extra = ", \"$unexpected\":\"fixture\""))
            }
        }
    }

    private fun asset(path: String): String = listOf(File("src/main/assets", path), File("app/src/main/assets", path))
        .first(File::isFile).readText(Charsets.UTF_8)
}
