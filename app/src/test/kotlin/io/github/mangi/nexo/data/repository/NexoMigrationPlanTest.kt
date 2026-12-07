package io.github.mangi.nexo.data.repository

import io.github.mangi.nexo.storage.DatabaseRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NexoMigrationPlanTest {
    @Test
    fun derivesEntriesDirectlyFromDatabaseRegistryFourPlusOneArchitecture() {
        assertEquals(DatabaseRegistry.descriptors.size, NexoMigrationPlan.entries.size)
        assertEquals(5, NexoMigrationPlan.entries.size)

        assertEquals("core", NexoMigrationPlan.sectionForDatabase(DatabaseRegistry.CORE_DB_NAME))
        assertEquals("runtime", NexoMigrationPlan.sectionForDatabase(DatabaseRegistry.RUN_DB_NAME))
        assertEquals("automation", NexoMigrationPlan.sectionForDatabase(DatabaseRegistry.AUTOMATION_DB_NAME))
        assertEquals("metrics", NexoMigrationPlan.sectionForDatabase(DatabaseRegistry.METRICS_DB_NAME))
        assertEquals("a2a", NexoMigrationPlan.sectionForDatabase(DatabaseRegistry.A2A_DB_NAME))
        assertEquals("runtime", NexoMigrationPlan.sectionForDatabase("unknown.db"))

        assertEquals(DatabaseRegistry.CORE_DB_VERSION, NexoMigrationPlan.entries.single { it.name == "core" }.currentVersion)
        assertEquals(DatabaseRegistry.RUN_DB_VERSION, NexoMigrationPlan.entries.single { it.name == "run" }.currentVersion)
        assertEquals(DatabaseRegistry.AUTOMATION_DB_VERSION, NexoMigrationPlan.entries.single { it.name == "automation" }.currentVersion)
        assertEquals(DatabaseRegistry.METRICS_DB_VERSION, NexoMigrationPlan.entries.single { it.name == "metrics" }.currentVersion)
        assertEquals(DatabaseRegistry.A2A_DB_VERSION, NexoMigrationPlan.entries.single { it.name == "a2a" }.currentVersion)

        assertTrue(NexoMigrationPlan.entries.single { it.name == "core" }.backedUp)
        assertTrue(NexoMigrationPlan.entries.single { it.name == "automation" }.backedUp)
        assertTrue(NexoMigrationPlan.entries.single { it.name == "a2a" }.backedUp)
        assertFalse(NexoMigrationPlan.entries.single { it.name == "run" }.backedUp)
        assertFalse(NexoMigrationPlan.entries.single { it.name == "metrics" }.backedUp)
    }
}
