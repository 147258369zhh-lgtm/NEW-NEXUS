package io.github.mangi.nexo.agent.runtime

import android.content.Context
import android.os.SystemClock
import androidx.room.Entity
import androidx.room.PrimaryKey
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException

internal enum class RuntimePhase {
    APPROVAL_WAIT, TASK_QUEUE, AUTH_DISCOVERY, AUTH_BROWSER, AUTH_EXCHANGE, AUTH_RESOURCE,
    VOICE_CAPTURE_AND_ASR, VOICE_REFINEMENT, VOICE_AGENT, VOICE_FIRST_AUDIO, VOICE_PLAYBACK,
}

internal enum class RuntimePhaseOutcome { SUCCESS, REJECTED, TIMED_OUT, CANCELLED, FAILURE }

@Entity(tableName = "metric_runtime_phases")
internal data class RuntimePhaseSample(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val phase: String,
    val completedAt: Long,
    val elapsedMs: Long,
    val outcome: String,
)

internal object RuntimePhaseMetrics {
    internal const val LIMIT = 4_096
    private const val MAX_DURATION = 7L * 24 * 60 * 60 * 1_000
    private val writer = ThreadPoolExecutor(1, 1, 30, TimeUnit.SECONDS, ArrayBlockingQueue(128),
        { job -> Thread(job, "nexo-phase-metrics").apply { isDaemon = true } },
        ThreadPoolExecutor.DiscardPolicy()).apply { allowCoreThreadTimeOut(true) }

    fun record(context: Context?, phase: RuntimePhase, elapsedMs: Long, outcome: RuntimePhaseOutcome) {
        val app = context?.applicationContext ?: return
        if (elapsedMs !in 0..MAX_DURATION) return
        val sample = RuntimePhaseSample(phase = phase.name, completedAt = System.currentTimeMillis(),
            elapsedMs = elapsedMs, outcome = outcome.name)
        writer.execute {
            runCatching {
                val db = AgentMetricsDatabase.get(app)
                db.runInTransaction {
                    db.dao().insertPhase(sample)
                    db.dao().prunePhases(LIMIT)
                }
            }
        }
    }

    class Timer(private val context: Context?, private val phase: RuntimePhase) {
        private val started = context?.let { SystemClock.elapsedRealtime() }
        private val ended = AtomicBoolean()
        fun finish(outcome: RuntimePhaseOutcome) {
            val start = started ?: return
            if (ended.compareAndSet(false, true)) record(context, phase, SystemClock.elapsedRealtime() - start, outcome)
        }
    }

    fun outcome(error: Throwable): RuntimePhaseOutcome = when (error) {
        is TimeoutCancellationException -> RuntimePhaseOutcome.TIMED_OUT
        is CancellationException, is AgentRunCancelledException -> RuntimePhaseOutcome.CANCELLED
        else -> RuntimePhaseOutcome.FAILURE
    }

    suspend fun <T> measure(context: Context?, phase: RuntimePhase, block: suspend () -> T): T {
        val timer = Timer(context, phase)
        try {
            return block().also { timer.finish(RuntimePhaseOutcome.SUCCESS) }
        } catch (error: Exception) {
            timer.finish(outcome(error))
            throw error
        }
    }
}

internal data class RuntimePhaseSummary(val phase: RuntimePhase, val count: Int, val failures: Int, val p50Ms: Long?)

internal fun summarizeRuntimePhases(samples: List<RuntimePhaseSample>): List<RuntimePhaseSummary> =
    samples.groupBy { it.phase }.mapNotNull { (phase, values) ->
        val kind = RuntimePhase.entries.firstOrNull { it.name == phase } ?: return@mapNotNull null
        val success = values.filter { it.outcome == RuntimePhaseOutcome.SUCCESS.name }.map { it.elapsedMs }.sorted()
        val middle = success.size / 2
        val median = if (success.isEmpty()) null else if (success.size % 2 == 1) success[middle]
            else success[middle - 1] + (success[middle] - success[middle - 1]) / 2
        RuntimePhaseSummary(kind, values.size, values.count {
            it.outcome == RuntimePhaseOutcome.FAILURE.name || it.outcome == RuntimePhaseOutcome.TIMED_OUT.name
        }, median)
    }.sortedBy { it.phase.ordinal }
