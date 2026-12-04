package io.github.mangi.nexo.data.repository

import org.junit.Assert.assertEquals
import org.junit.Test

class NexoMigrationPlanTest {
    @Test
    fun keepsNewDatabasesInBackupSections() {
        assertEquals("projects", NexoMigrationPlan.sectionForDatabase("nexo_projects.db"))
        assertEquals("tasks", NexoMigrationPlan.sectionForDatabase("tasks"))
        assertEquals("conversation_extensions", NexoMigrationPlan.sectionForDatabase("nexo_fork.db"))
        assertEquals("core", NexoMigrationPlan.sectionForDatabase("nexo.db"))
        assertEquals("runtime", NexoMigrationPlan.sectionForDatabase("nexo_run_metrics.db"))
        assertEquals(io.github.mangi.nexo.data.db.NEXO_DATABASE_VERSION, NexoMigrationPlan.entries.single { it.name == "core" }.currentVersion)
        assertEquals(7, NexoMigrationPlan.entries.single { it.name == "conversation_extensions" }.currentVersion)
        assertEquals(2, NexoMigrationPlan.entries.single { it.name == "projects" }.currentVersion)
        assertEquals(7, NexoMigrationPlan.entries.single { it.name == "meeting" }.currentVersion)
        assertEquals(io.github.mangi.nexo.fork.learning.LEARNING_DATABASE_VERSION, NexoMigrationPlan.entries.single { it.name == "learning" }.currentVersion)
        assertEquals(6, NexoMigrationPlan.entries.single { it.name == "tasks" }.currentVersion)
        assertEquals(5, NexoMigrationPlan.entries.single { it.name == "a2a" }.currentVersion)
        assertEquals("runtime", NexoMigrationPlan.sectionForDatabase("unknown.db"))
    }
}
