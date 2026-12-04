package io.github.mangi.nexo.agent.runtime

import android.content.Context
import androidx.annotation.VisibleForTesting
import java.util.WeakHashMap
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

internal object AgentMetricsWriters {
    private var phaseWriter: ExecutorService? = null
    private var runWriter: ExecutorService? = null
    private var terminatedApplications: WeakHashMap<Context, Unit>? = null

    @Synchronized
    fun recordPhase(app: Context, write: Runnable) {
        if (terminatedApplications?.containsKey(app) == true) return
        val writer = phaseWriter ?: ThreadPoolExecutor(1, 1, 30, TimeUnit.SECONDS, ArrayBlockingQueue(128),
            { job -> Thread(job, "nexo-phase-metrics").apply { isDaemon = true } },
            ThreadPoolExecutor.DiscardPolicy()).apply { allowCoreThreadTimeOut(true) }.also { phaseWriter = it }
        writer.execute(write)
    }

    @Synchronized
    fun <T> withRunWriter(app: Context, submit: (ExecutorService) -> T): T? {
        if (terminatedApplications?.containsKey(app) == true) return null
        val writer = runWriter ?: Executors.newSingleThreadExecutor { Thread(it, "nexo-metrics-io") }
            .also { runWriter = it }
        return submit(writer)
    }

    fun flushRuns() {
        val barrier = synchronized(this) { runWriter?.submit {} }
        barrier?.get(10, TimeUnit.SECONDS)
    }

    @VisibleForTesting
    @Synchronized
    fun drainAndClose(terminated: Context?, closeDatabase: () -> Unit) {
        if (terminated != null) {
            val retired = terminatedApplications ?: WeakHashMap<Context, Unit>().also { terminatedApplications = it }
            retired[terminated] = Unit
        }
        val writers = listOfNotNull(phaseWriter, runWriter)
        writers.forEach { it.shutdown() }
        // An enqueued writer needs the database monitor while it finishes its transaction.
        // The caller acquires that monitor only inside closeDatabase, after both queues drain.
        writers.forEach { check(it.awaitTermination(30, TimeUnit.SECONDS)) { "Metrics writer did not drain" } }
        phaseWriter = null
        runWriter = null
        closeDatabase()
    }
}
