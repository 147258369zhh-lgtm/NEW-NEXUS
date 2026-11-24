package io.github.mangi.nexo.data.repository

import io.github.mangi.nexo.data.db.NEXO_DATABASE_VERSION
import io.github.mangi.nexo.fork.learning.LEARNING_DATABASE_VERSION

/** Explicit migration inventory used during backup/restore and Android 16/17 upgrades. */
internal object NexoMigrationPlan {
    data class Entry(val name: String, val currentVersion: Int, val backupSection: String, val databaseName: String)

    val entries = listOf(
        Entry("core", NEXO_DATABASE_VERSION, "core", "nexo.db"),
        Entry("conversation_extensions", 7, "conversation_extensions", "nexo_fork.db"),
        Entry("meeting", 7, "meeting", "nexo_meeting.db"),
        Entry("learning", LEARNING_DATABASE_VERSION, "learning", "nexo_learning.db"),
        Entry("tasks", 5, "tasks", "nexo_task.db"),
        Entry("a2a", 5, "a2a", "nexo_a2a.db"),
        Entry("projects", 2, "projects", "nexo_projects.db"),
        Entry("mcp_skills", NEXO_DATABASE_VERSION, "mcp_skills", "nexo.db"),
        Entry("run_metrics", 4, "runtime", "nexo_run_metrics.db"),
        Entry("execution_ledger", NexoExecutionStore.VERSION, "runtime", NexoExecutionStore.DATABASE_NAME),
        Entry("input_resume_outbox", 1, "runtime", "nexo_run_input_outbox.db"),
    )

    fun sectionForDatabase(name: String): String = entries.firstOrNull { name == it.name || name == it.databaseName }?.backupSection
        ?: "runtime"
}
