package io.github.mangi.nexo.ui.screens.mcp

import io.github.mangi.nexo.agent.connector.EtaMailDirectory
import io.github.mangi.nexo.data.model.McpExecutionTarget
import java.io.File
import org.junit.Assert.*
import org.junit.Test

class EtaStdioPresetsTest {
    private val assets = File("src/main/assets").takeIf(File::isDirectory) ?: File("app/src/main/assets")

    @Test fun catalogEntriesHaveAnIconAndAConfigurationRoute() {
        val entries = EtaConnectorCatalog.parse(File(assets, EtaConnectorCatalog.assetPath).readText())
        val local = EtaStdioPresets.parse(File(assets, EtaStdioPresets.assetPath).readText())
        assertEquals(185, entries.size)
        assertEquals(entries.size, entries.map { it.id }.distinct().size)
        assertTrue(entries.all { it.mark.isNotBlank() && it.tint.startsWith("#") })
        assertEquals(local.keys, entries.filter { it.auth == EtaConnectorAuth.COMMAND }.map { it.id }.toSet())
        assertEquals(EtaMailDirectory.providers.map { it.id }.toSet(), entries.filter { it.auth == EtaConnectorAuth.EMAIL }.map { it.id }.toSet())
        assertEquals(setOf("pan115", "pan123"), entries.filter { it.auth == EtaConnectorAuth.CLOUD_DRIVE }.map { it.id }.toSet())
        assertTrue(entries.filter { it.toRemotePreset() != null }.all { !it.toRemotePreset()!!.draft().enabled })
        assertEquals(setOf("lexiang", "custom"), entries.filter { !it.isNonMcp && it.id !in local && it.toRemotePreset() == null }
            .map { it.id }.toSet())
        for (row in entries.filter { it.id in local }) {
            val recipe = local.getValue(row.id)
            val draft = recipe.draft(row, McpExecutionTarget.DEBIAN, "fixture-project")
            if (row.id == "playwright") assertEquals("nexo-playwright-mcp", draft.stdioCommand)
            else assertTrue(draft.stdioArguments.contains("--offline"))
            assertFalse(draft.enabled)
            assertEquals("proot", draft.linuxBackend)
            assertTrue(draft.launchCommand.isEmpty() && draft.url.isEmpty())
        }
    }
}
