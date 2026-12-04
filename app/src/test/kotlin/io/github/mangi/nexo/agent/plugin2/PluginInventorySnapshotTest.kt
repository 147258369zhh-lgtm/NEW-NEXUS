package io.github.mangi.nexo.agent.plugin2

import android.app.Application
import io.github.mangi.nexo.agent.packages.CapabilityPackage
import io.github.mangi.nexo.agent.packages.CapabilityPackageStore
import io.github.mangi.nexo.ui.screens.capability.InventoryInputs
import io.github.mangi.nexo.ui.screens.capability.InventoryOwner
import io.github.mangi.nexo.ui.screens.capability.InventoryStatus
import io.github.mangi.nexo.ui.screens.capability.inventoryEntries
import java.io.File
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
class PluginInventorySnapshotTest {
    private val app get() = RuntimeEnvironment.getApplication()

    @Test fun missingStoresAreEmptyAndReadsDoNotInitializeThem() {
        assertTrue(Plugin2Store.inventorySnapshot(app).records.isEmpty())
        assertTrue(CapabilityPackageStore.inventorySnapshot(app).isEmpty())
        assertFalse(File(app.filesDir, "plugin2").exists())
        assertFalse(File(app.filesDir, "capability-packages").exists())
    }

    @Test fun malformedRegistryIsUnavailableWhileReadableNeighborKeepsItsData() {
        val registry = File(app.filesDir, "plugin2/registry.json")
        registry.parentFile!!.mkdirs()
        registry.writeText("""{"plugins":[{}]}""")
        val backup = File(app.filesDir, "capability-packages/index.json.bak")
        backup.parentFile!!.mkdirs()
        val legacy = legacyPlugin()
        backup.writeText(JSONArray().put(CapabilityPackageStore.encode(legacy)).toString())
        assertTrue(runCatching { Plugin2Store.inventorySnapshot(app) }.isFailure)
        assertEquals(legacy.id, CapabilityPackageStore.inventorySnapshot(app).single().id)
        assertTrue(backup.isFile)
        assertFalse(File(backup.parentFile, "index.json").exists())
        assertFalse(File(backup.parentFile, ".lock").exists())
        backup.writeText("invalid")
        assertTrue(runCatching { CapabilityPackageStore.inventorySnapshot(app) }.isFailure)
    }

    @Test fun identicalIdsKeepIndependentOwnersAndCircuitBreakerSurvivesAutomaticDisable() = runBlocking {
        val legacy = legacyPlugin()
        val dir = File(app.cacheDir, "fixture-dev")
        Plugin2Scaffold.create(dir, legacy.id, "Fixture", "style-mod")
        val store = Plugin2Store(app)
        store.recordPrivilegedApproval(store.installFromDirectory(dir), granted = true)
        fun entries() = inventoryEntries(InventoryInputs(packages = listOf(legacy),
            plugin2 = Plugin2Store.inventorySnapshot(app)), 1L)
        assertEquals(InventoryStatus.ENABLED, entries().single { it.owner == InventoryOwner.PLUGIN2 }.status)
        store.setSafeMode(true)
        assertEquals(InventoryStatus.BLOCKED, entries().single { it.owner == InventoryOwner.PLUGIN2 }.status)
        store.setSafeMode(false)
        repeat(3) { store.recordFailure(legacy.id, "fixture failure") }
        val rows = entries()
        assertEquals(2, rows.map { it.key }.distinct().size)
        assertEquals(InventoryStatus.ISSUE, rows.single { it.owner == InventoryOwner.PACKAGE }.status)
        assertEquals(InventoryStatus.BLOCKED, rows.single { it.owner == InventoryOwner.PLUGIN2 }.status)
    }

    private fun legacyPlugin() = CapabilityPackage(id = "fixture.shared", title = "Fixture", description = "",
        version = "1.0.0", kind = "plugin", digest = "a".repeat(64), tools = emptyList(), issues = listOf("fixture"))
}
