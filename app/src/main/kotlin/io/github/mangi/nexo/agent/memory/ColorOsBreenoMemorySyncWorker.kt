package io.github.mangi.nexo.agent.memory

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * WorkManager worker for low-frequency (default 3-day) incremental ColorOS Breeno memory sync.
 * Uses zero disk polling and guards concurrent periodic/manual runs with a process-local mutex.
 */
internal class ColorOsBreenoMemorySyncWorker(
    context: Context,
    parameters: WorkerParameters,
) : CoroutineWorker(context, parameters) {

    override suspend fun doWork(): Result = gate.withLock {
        val manual = inputData.getBoolean(KEY_MANUAL, false)
        val service = ColorOsBreenoMemorySyncService(applicationContext)
        val outcome = if (manual) service.syncNow() else service.syncIfDue()
        when (outcome.status) {
            "fetch_failed", "busy" -> if (runAttemptCount < 2) Result.retry() else Result.success()
            else -> Result.success()
        }
    }

    companion object {
        const val KEY_MANUAL: String = "manual"
        private val gate = Mutex()
    }
}
