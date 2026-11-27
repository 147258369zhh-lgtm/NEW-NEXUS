package io.github.mangi.nexo.agent.memory

import android.content.Context
import androidx.work.WorkManager

internal object MemoryMaintenanceScheduler {
    // Legacy worker names are cancelled; live memory never stages a separate extraction job.
    fun sync(context: Context) {
        val manager = WorkManager.getInstance(context)
        manager.cancelUniqueWork("nexo-memory-maintenance")
        manager.cancelUniqueWork("nexo-memory-maintenance-manual")
        manager.cancelUniqueWork("nexo-memory-manual")
        manager.cancelUniqueWork("nexo-memory-idle")
    }
    fun enqueue(context: Context, manual: Boolean = false) = sync(context)
}
