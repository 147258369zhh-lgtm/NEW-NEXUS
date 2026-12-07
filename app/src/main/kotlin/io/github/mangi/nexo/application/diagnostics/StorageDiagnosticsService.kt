package io.github.mangi.nexo.application.diagnostics

import android.content.Context
import io.github.mangi.nexo.storage.DatabaseRegistry
import io.github.zhh_lgtm.nexo.kernel.api.NexoProcess

/**
 * UI-safe read-only snapshot of a single Nexo 4+1 SQLite database.
 */
internal data class StorageDbHealthSnapshot(
    val fileName: String,
    val ownerLabel: String,
    val backedUp: Boolean,
    val fileBytes: Long,
    val tableCount: Int,
    val totalRows: Long,
) {
    val present: Boolean
        get() = fileBytes > 0L || tableCount > 0
}

/**
 * Read-only application port exposing Nexo's 4+1 database health snapshot to diagnostic UI
 * without violating the `ui -> storage/db` architecture boundary.
 */
internal object StorageDiagnosticsService {
    fun snapshot(context: Context): List<StorageDbHealthSnapshot> {
        val statsByName = runCatching { DatabaseRegistry.snapshotStats(context.applicationContext) }
            .getOrDefault(emptyMap())
        return DatabaseRegistry.descriptors.map { descriptor ->
            val stat = statsByName[descriptor.fileName]
            StorageDbHealthSnapshot(
                fileName = descriptor.fileName,
                ownerLabel = when (descriptor.owner) {
                    NexoProcess.MAIN -> "主进程"
                    NexoProcess.A2A -> ":a2a 进程"
                    else -> descriptor.owner.suffix.ifBlank { "主进程" }
                },
                backedUp = descriptor.backedUp,
                fileBytes = stat?.fileBytes ?: 0L,
                tableCount = stat?.tableRowCounts?.size ?: 0,
                totalRows = stat?.totalRows ?: 0L,
            )
        }
    }

    fun formatCompactSummary(snapshots: List<StorageDbHealthSnapshot>): String {
        if (snapshots.isEmpty()) return "4+1 存储未就绪"
        val ready = snapshots.count { it.present }
        val totalRows = snapshots.sumOf { it.totalRows }
        return "4+1 库 $ready/${snapshots.size} 就绪 · $totalRows 行"
    }
}
