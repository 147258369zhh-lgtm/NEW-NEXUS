package io.github.mangi.nexo.fork.tasks

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import io.github.mangi.nexo.agent.runtime.AgentRuntimeClient
import io.github.mangi.nexo.core.AndroidAgentLogger
import io.github.mangi.nexo.core.safeLogType
import io.github.mangi.nexo.fork.diagnostics.RuntimeDebugTrace
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext

/** WorkManager entry point for schedule materialization and one serialized task dispatch. */
internal class AgentTaskWorker(
    appContext: Context,
    workerParams: WorkerParameters,
) : CoroutineWorker(appContext, workerParams) {
    companion object { const val READY_DISPATCH = "ready_dispatch" }

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        try {
            val eventPayload = inputData.getString("eventPayload")
                ?.let { raw -> runCatching { org.json.JSONObject(raw) }.getOrNull() }
                ?: org.json.JSONObject()
            val readyDispatch = inputData.getBoolean(READY_DISPATCH, false)
            // Explicit manual/calendar dispatch must not wait on state probes (e.g. location).
            if (!readyDispatch) AutomationTriggers.poll(applicationContext, inputData.getString("eventType"), inputData.getString("eventKey").orEmpty(), eventPayload, inputData.getLong("eventAt", 0).takeIf { it > 0 })
            val runtimeClient = AgentRuntimeClient(applicationContext, AndroidAgentLogger)
            val maxConcurrentRuns = AgentTaskSchedulerSettings.maxConcurrentRuns(applicationContext)
            val coordinator = AgentTaskCoordinator(
                dao = AgentTaskDatabase.get(applicationContext).agentTaskDao(),
                runner = DefaultAgentTaskRunner(applicationContext),
                runtimeCanceller = AgentTaskRuntimeCanceller { runId -> runInterruptible(Dispatchers.IO) { runtimeClient.cancelRun(runId) } },
                remoteCanceller = AgentTaskRemoteCanceller { agentId, remoteTaskId ->
                    cancelRemoteA2ATask(applicationContext, agentId, remoteTaskId)
                },
                maxConcurrentRuns = maxConcurrentRuns,
                resultStore = AgentTaskResultStore(applicationContext),
            )
            val summary = coroutineScope {
                coordinator.tick(maxRuns = maxConcurrentRuns) {
                    // Leases are durable now. Rearm concurrently, before waiting for execution.
                    launch {
                        try {
                            AgentTaskWorkScheduler.refreshNextDeadline(applicationContext)
                        } catch (cancelled: kotlinx.coroutines.CancellationException) {
                            throw cancelled
                        } catch (failure: Exception) {
                            AndroidAgentLogger.warn("Task deadline pre-dispatch refresh failed: type=${failure.safeLogType()}")
                        }
                    }
                }
            }
            // Keep queue draining independent of completion-event probes, too.
            val dao = AgentTaskDatabase.get(applicationContext).agentTaskDao()
            if (summary.executedRuns > 0 && dao.executingCount() < maxConcurrentRuns &&
                dao.nextClaimableRunId(System.currentTimeMillis()) != null) {
                AgentTaskWorkScheduler.dispatchReady(applicationContext, "drain-$id")
            }
            AutomationTriggers.poll(applicationContext)
            AgentTaskWorkScheduler.refreshNextDeadline(applicationContext)
            if (summary.executedRuns > 0 || summary.materialization.queuedRuns > 0) {
                AndroidAgentLogger.info("Scheduled task dispatch: claimed=${summary.executedRuns} queued=${summary.materialization.queuedRuns}")
            }
            Result.success()
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (failure: Throwable) {
            AndroidAgentLogger.warn(
                "Scheduled task worker failed: type=${failure.safeLogType()}",
            )
            RuntimeDebugTrace.taskFailure(failure.safeLogType())
            Result.retry()
        }
    }
}
