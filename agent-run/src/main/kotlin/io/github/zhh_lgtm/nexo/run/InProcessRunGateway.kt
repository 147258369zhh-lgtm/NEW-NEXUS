package io.github.zhh_lgtm.nexo.run

import io.github.zhh_lgtm.nexo.kernel.api.PendingApprovalRequest
import io.github.zhh_lgtm.nexo.kernel.api.RunCommand
import io.github.zhh_lgtm.nexo.kernel.api.RunCommandResult
import io.github.zhh_lgtm.nexo.kernel.api.RunEventEnvelope
import io.github.zhh_lgtm.nexo.kernel.api.RunEventType
import io.github.zhh_lgtm.nexo.kernel.api.RunGateway
import io.github.zhh_lgtm.nexo.kernel.api.RunId
import io.github.zhh_lgtm.nexo.kernel.api.RunState
import io.github.zhh_lgtm.nexo.kernel.api.RunStatusSnapshot
import io.github.zhh_lgtm.nexo.kernel.api.RunSubmission
import io.github.zhh_lgtm.nexo.kernel.api.RunSuspendedForApprovalException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch

/**
 * Pure-JVM [RunGateway] implementation supporting non-blocking async [submit], live ordered event
 * streaming via [RunEventBus], Pause/Resume/Supplement/Cancel commands, and 0-thread
 * [RunState.WAITING_FOR_APPROVAL] suspension with checkpoint-backed [RunCommand.Approve]/[RunCommand.Reject] resume.
 */
class InProcessRunGateway(
    private val scope: CoroutineScope,
    val eventBus: RunEventBus = RunEventBus(),
    private val clock: () -> Long = System::currentTimeMillis,
    private val executor: Executor,
) : RunGateway {

    fun interface Executor {
        suspend fun execute(context: ExecutionContext)
    }

    interface ExecutionContext {
        val submission: RunSubmission
        val resumedFromCheckpoint: String?
        val approvedDecision: RunCommand.Approve?
        val rejectedDecision: RunCommand.Reject?
        fun emit(
            type: RunEventType,
            state: RunState? = null,
            payloadJson: String = "",
            isDelta: Boolean = false,
        ): RunEventEnvelope
        fun saveCheckpoint(payload: String)
        suspend fun awaitIfPaused()
        fun pollSupplement(): RunCommand.Supplement?
        fun isCancelled(): Boolean
    }

    private class ManagedRun(
        val submission: RunSubmission,
        @Volatile var state: RunState,
        @Volatile var updatedAtMs: Long,
    ) {
        val lock = Any()
        val supplements = ConcurrentLinkedQueue<RunCommand.Supplement>()
        @Volatile var job: Job? = null
        @Volatile var checkpoint: String? = null
        @Volatile var pendingApproval: PendingApprovalRequest? = null
        @Volatile var errorCode: String? = null
        @Volatile var cancelled: Boolean = false
        @Volatile var pauseGate: CompletableDeferred<Unit>? = null
    }

    private val runs = ConcurrentHashMap<RunId, ManagedRun>()

    override suspend fun submit(submission: RunSubmission): RunId {
        val now = if (submission.createdAtMs > 0L) submission.createdAtMs else clock()
        val managed = ManagedRun(submission, RunState.CREATED, now)
        val existing = runs.putIfAbsent(submission.runId, managed)
        require(existing == null) { "RUN_ALREADY_EXISTS:${submission.runId.value}" }

        publishLifecycle(managed, RunEventType.RUN_CREATED, RunState.CREATED)
        publishLifecycle(managed, RunEventType.RUN_ADMITTED, RunState.ADMITTED)
        launchExecution(managed, approved = null, rejected = null)
        return submission.runId
    }

    override fun events(runId: RunId, afterSequence: Long): Flow<RunEventEnvelope> =
        eventBus.events(runId, afterSequence)

    override suspend fun command(runId: RunId, command: RunCommand): RunCommandResult {
        val managed = runs[runId]
            ?: return RunCommandResult(false, runId, reasonCode = "RUN_NOT_FOUND", message = "Run not found")
        return when (command) {
            RunCommand.Pause -> handlePause(managed)
            RunCommand.Resume -> handleResume(managed)
            is RunCommand.Supplement -> handleSupplement(managed, command)
            is RunCommand.Approve -> handleApprove(managed, command)
            is RunCommand.Reject -> handleReject(managed, command)
            is RunCommand.Cancel -> handleCancel(managed, command)
        }
    }

    override suspend fun status(runId: RunId): RunStatusSnapshot? = runs[runId]?.let(::snapshotOf)

    override suspend fun activeRuns(): List<RunStatusSnapshot> =
        runs.values.map(::snapshotOf).filterNot { it.isTerminal }.sortedBy { it.runId.value }

    fun checkpointOf(runId: RunId): String? = runs[runId]?.checkpoint

    fun pendingApprovalOf(runId: RunId): PendingApprovalRequest? = runs[runId]?.pendingApproval

    fun activeJobCount(): Int = runs.values.count { it.job?.isActive == true }

    private fun handlePause(managed: ManagedRun): RunCommandResult = synchronized(managed.lock) {
        if (managed.state != RunState.RUNNING && managed.state != RunState.ADMITTED) {
            return@synchronized RunCommandResult(false, managed.submission.runId, managed.state, "INVALID_STATE")
        }
        if (managed.pauseGate == null) managed.pauseGate = CompletableDeferred()
        publishLifecycle(managed, RunEventType.RUN_PAUSED, RunState.PAUSED)
        RunCommandResult(true, managed.submission.runId, RunState.PAUSED)
    }

    private fun handleResume(managed: ManagedRun): RunCommandResult {
        val gate = synchronized(managed.lock) {
            if (managed.state != RunState.PAUSED) {
                return RunCommandResult(false, managed.submission.runId, managed.state, "NOT_PAUSED")
            }
            val currentGate = managed.pauseGate
            managed.pauseGate = null
            publishLifecycle(managed, RunEventType.RUN_RESUMED, RunState.RUNNING)
            currentGate
        }
        gate?.complete(Unit)
        return RunCommandResult(true, managed.submission.runId, RunState.RUNNING)
    }

    private fun handleSupplement(managed: ManagedRun, command: RunCommand.Supplement): RunCommandResult =
        synchronized(managed.lock) {
            if (snapshotOf(managed).isTerminal) {
                return@synchronized RunCommandResult(false, managed.submission.runId, managed.state, "RUN_TERMINAL")
            }
            managed.supplements.add(command)
            RunCommandResult(true, managed.submission.runId, managed.state)
        }

    private fun handleApprove(managed: ManagedRun, command: RunCommand.Approve): RunCommandResult {
        val check = synchronized(managed.lock) {
            val pending = managed.pendingApproval
            if (managed.state != RunState.WAITING_FOR_APPROVAL || pending == null) {
                return@synchronized RunCommandResult(false, managed.submission.runId, managed.state, "NOT_WAITING_APPROVAL")
            }
            if (pending.approvalId != command.approvalId) {
                return@synchronized RunCommandResult(false, managed.submission.runId, managed.state, "APPROVAL_ID_MISMATCH")
            }
            val decidedAt = if (command.decidedAtMs > 0L) command.decidedAtMs else clock()
            if (decidedAt >= pending.expiresAtMs) {
                return@synchronized RunCommandResult(false, managed.submission.runId, managed.state, "APPROVAL_EXPIRED")
            }
            managed.pendingApproval = null
            publishLifecycle(
                managed,
                RunEventType.APPROVAL_RESOLVED,
                RunState.RUNNING,
                payloadJson = "{\"approval_id\":\"${command.approvalId}\",\"approved\":true,\"scope\":\"${command.scope.wireValue}\"}",
            )
            null
        }
        if (check != null) return check
        launchExecution(managed, approved = command, rejected = null)
        return RunCommandResult(true, managed.submission.runId, RunState.RUNNING)
    }

    private fun handleReject(managed: ManagedRun, command: RunCommand.Reject): RunCommandResult {
        val check = synchronized(managed.lock) {
            val pending = managed.pendingApproval
            if (managed.state != RunState.WAITING_FOR_APPROVAL || pending == null) {
                return@synchronized RunCommandResult(false, managed.submission.runId, managed.state, "NOT_WAITING_APPROVAL")
            }
            if (pending.approvalId != command.approvalId) {
                return@synchronized RunCommandResult(false, managed.submission.runId, managed.state, "APPROVAL_ID_MISMATCH")
            }
            managed.pendingApproval = null
            publishLifecycle(
                managed,
                RunEventType.APPROVAL_RESOLVED,
                RunState.RUNNING,
                payloadJson = "{\"approval_id\":\"${command.approvalId}\",\"approved\":false}",
            )
            null
        }
        if (check != null) return check
        launchExecution(managed, approved = null, rejected = command)
        return RunCommandResult(true, managed.submission.runId, RunState.RUNNING)
    }

    private fun handleCancel(managed: ManagedRun, command: RunCommand.Cancel): RunCommandResult {
        val jobToCancel = synchronized(managed.lock) {
            if (snapshotOf(managed).isTerminal) {
                return RunCommandResult(false, managed.submission.runId, managed.state, "RUN_TERMINAL")
            }
            managed.cancelled = true
            managed.pendingApproval = null
            managed.pauseGate?.complete(Unit)
            managed.pauseGate = null
            managed.errorCode = command.reason ?: "CANCELLED"
            publishLifecycle(managed, RunEventType.RUN_CANCELLED, RunState.CANCELLED)
            eventBus.close(managed.submission.runId)
            val active = managed.job
            managed.job = null
            active
        }
        jobToCancel?.cancel(CancellationException(command.reason ?: "Cancelled"))
        return RunCommandResult(true, managed.submission.runId, RunState.CANCELLED)
    }

    private fun launchExecution(
        managed: ManagedRun,
        approved: RunCommand.Approve?,
        rejected: RunCommand.Reject?,
    ) {
        val ctx = object : ExecutionContext {
            override val submission: RunSubmission = managed.submission
            override val resumedFromCheckpoint: String? = managed.checkpoint
            override val approvedDecision: RunCommand.Approve? = approved
            override val rejectedDecision: RunCommand.Reject? = rejected

            override fun emit(
                type: RunEventType,
                state: RunState?,
                payloadJson: String,
                isDelta: Boolean,
            ): RunEventEnvelope {
                val now = clock()
                synchronized(managed.lock) {
                    if (state != null) managed.state = state
                    managed.updatedAtMs = now
                }
                return eventBus.publish(
                    runId = managed.submission.runId,
                    type = type,
                    state = state,
                    payloadJson = payloadJson,
                    isDelta = isDelta,
                    createdAtMs = now,
                )
            }

            override fun saveCheckpoint(payload: String) {
                synchronized(managed.lock) {
                    managed.checkpoint = payload
                    managed.updatedAtMs = clock()
                }
            }

            override suspend fun awaitIfPaused() {
                while (true) {
                    val gate = managed.pauseGate ?: return
                    gate.await()
                }
            }

            override fun pollSupplement(): RunCommand.Supplement? = managed.supplements.poll()

            override fun isCancelled(): Boolean = managed.cancelled
        }

        val launched = scope.launch {
            if (approved == null && rejected == null) {
                publishLifecycle(managed, RunEventType.RUN_STARTED, RunState.RUNNING)
            }
            try {
                executor.execute(ctx)
                synchronized(managed.lock) {
                    managed.job = null
                    if (!snapshotOf(managed).isTerminal && managed.state != RunState.WAITING_FOR_APPROVAL) {
                        publishLifecycle(managed, RunEventType.RUN_SUCCEEDED, RunState.SUCCEEDED)
                        eventBus.close(managed.submission.runId)
                    }
                }
            } catch (suspended: RunSuspendedForApprovalException) {
                synchronized(managed.lock) {
                    managed.job = null
                    managed.pendingApproval = suspended.request
                    publishLifecycle(
                        managed,
                        RunEventType.APPROVAL_SUSPENDED,
                        RunState.WAITING_FOR_APPROVAL,
                        payloadJson = suspended.request.summaryJson,
                    )
                }
            } catch (cancelled: CancellationException) {
                synchronized(managed.lock) {
                    managed.job = null
                    if (!snapshotOf(managed).isTerminal) {
                        managed.cancelled = true
                        managed.errorCode = "CANCELLED"
                        publishLifecycle(managed, RunEventType.RUN_CANCELLED, RunState.CANCELLED)
                        eventBus.close(managed.submission.runId)
                    }
                }
            } catch (failure: Throwable) {
                synchronized(managed.lock) {
                    managed.job = null
                    if (!snapshotOf(managed).isTerminal) {
                        managed.errorCode = failure.message ?: failure.javaClass.simpleName
                        publishLifecycle(
                            managed,
                            RunEventType.RUN_FAILED,
                            RunState.FAILED,
                            payloadJson = "{\"error\":\"${managed.errorCode.orEmpty().replace("\"", "\\\"")}\"}",
                        )
                        eventBus.close(managed.submission.runId)
                    }
                }
            }
        }
        synchronized(managed.lock) {
            if (!snapshotOf(managed).isTerminal && managed.state != RunState.WAITING_FOR_APPROVAL) {
                managed.job = launched
            }
        }
    }

    private fun publishLifecycle(
        managed: ManagedRun,
        type: RunEventType,
        state: RunState,
        payloadJson: String = "",
    ) {
        val now = clock()
        managed.state = state
        managed.updatedAtMs = now
        eventBus.publish(
            runId = managed.submission.runId,
            type = type,
            state = state,
            payloadJson = payloadJson,
            isDelta = false,
            createdAtMs = now,
        )
    }

    private fun snapshotOf(managed: ManagedRun): RunStatusSnapshot = RunStatusSnapshot(
        runId = managed.submission.runId,
        state = managed.state,
        lastSequence = eventBus.latestSequence(managed.submission.runId),
        updatedAtMs = managed.updatedAtMs,
        pendingApprovalId = managed.pendingApproval?.approvalId,
        errorCode = managed.errorCode,
    )
}
