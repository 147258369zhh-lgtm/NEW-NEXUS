package io.github.mangi.nexo.data.repository

import io.github.mangi.nexo.storage.DatabaseRegistry
import io.github.zhh_lgtm.nexo.kernel.api.DatabaseDescriptor

/** Explicit 4+1 database inventory derived directly from [DatabaseRegistry.descriptors]. */
internal object NexoMigrationPlan {
    data class Entry(
        val name: String,
        val currentVersion: Int,
        val backupSection: String,
        val databaseName: String,
        val backedUp: Boolean = true,
    )

    val entries: List<Entry> = DatabaseRegistry.descriptors.map(::toEntry)

    fun sectionForDatabase(name: String): String =
        entries.firstOrNull { name == it.name || name == it.databaseName }?.backupSection
            ?: "runtime"

    private fun toEntry(descriptor: DatabaseDescriptor): Entry {
        val (logicalName, section) = when (descriptor.fileName) {
            DatabaseRegistry.CORE_DB_NAME -> "core" to "core"
            DatabaseRegistry.RUN_DB_NAME -> "run" to "runtime"
            DatabaseRegistry.AUTOMATION_DB_NAME -> "automation" to "automation"
            DatabaseRegistry.METRICS_DB_NAME -> "metrics" to "metrics"
            DatabaseRegistry.A2A_DB_NAME -> "a2a" to "a2a"
            else -> descriptor.fileName.removeSuffix(".db") to "runtime"
        }
        return Entry(
            name = logicalName,
            currentVersion = descriptor.version,
            backupSection = section,
            databaseName = descriptor.fileName,
            backedUp = descriptor.backedUp,
        )
    }
}
