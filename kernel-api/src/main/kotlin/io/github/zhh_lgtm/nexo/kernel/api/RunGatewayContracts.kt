package io.github.zhh_lgtm.nexo.kernel.api

import kotlinx.coroutines.flow.Flow

data class RunSubmission(
    val runId: RunId,
    val request: RunRequest,
    val payloadJson: String = "",
    val createdAtMs: Long = 0L,
    val metadata: Map<String, String> = emptyMap(),
) {
    init {
        require(request.runId == runId) { "RunSubmission runId must match request.runId" }
        require(createdAtMs >= 0L) { "createdAtMs must be non-negative" }
    }
}

data class RunEventEnvelope(
    val runId: RunId,
    val seq: Long,
    val createdAtMs: Long,
    val type: RunEventType,
    val state: RunState? = null,
    val payloadJson: String = "",
    val isDelta: Boolean = false,
) {
    init {
        require(seq >= 0L) { "seq must be non-negative" }
        require(createdAtMs >= 0L) { "createdAtMs must be non-negative" }
    }
}

sealed interface RunCommand {
    data object Pause : RunCommand

    data object Resume : RunCommand

    data class Supplement(
        val text: String,
        val queueId: String = "",
        val sourcePluginIds: List<String> = emptyList(),
        val sourcePluginRequestIds: List<String> = emptyList(),
    ) : RunCommand {
        init {
            require(text.isNotBlank()) { "Supplement text must not be blank" }
        }
    }

    data class Approve(
        val approvalId: String,
        val scope: ApprovalGrantScope = ApprovalGrantScope.ONCE,
        val decidedAtMs: Long = 0L,
    ) : RunCommand {
        init {
            require(approvalId.isNotBlank()) { "approvalId must not be blank" }
            require(decidedAtMs >= 0L) { "decidedAtMs must be non-negative" }
        }
    }

    data class Reject(
        val approvalId: String,
        val reason: String? = null,
        val decidedAtMs: Long = 0L,
    ) : RunCommand {
        init {
            require(approvalId.isNotBlank()) { "approvalId must not be blank" }
            require(decidedAtMs >= 0L) { "decidedAtMs must be non-negative" }
        }
    }

    data class Cancel(
        val reason: String? = null,
    ) : RunCommand
}

data class RunCommandResult(
    val accepted: Boolean,
    val runId: RunId,
    val state: RunState? = null,
    val reasonCode: String? = null,
    val message: String? = null,
)

data class RunStatusSnapshot(
    val runId: RunId,
    val state: RunState,
    val lastSequence: Long,
    val updatedAtMs: Long,
    val pendingApprovalId: String? = null,
    val errorCode: String? = null,
) {
    init {
        require(lastSequence >= -1L) { "lastSequence must be >= -1" }
        require(updatedAtMs >= 0L) { "updatedAtMs must be non-negative" }
    }

    val isTerminal: Boolean
        get() = state == RunState.SUCCEEDED ||
            state == RunState.FAILED ||
            state == RunState.CANCELLED ||
            state == RunState.INTERRUPTED
}

data class PendingApprovalRequest(
    val approvalId: String,
    val runId: RunId,
    val toolName: String,
    val origin: String,
    val riskClass: String,
    val summaryJson: String,
    val toolCallId: String? = null,
    val argumentsDigest: String = "",
    val createdAtMs: Long,
    val expiresAtMs: Long,
) {
    init {
        require(approvalId.isNotBlank()) { "approvalId must not be blank" }
        require(toolName.isNotBlank()) { "toolName must not be blank" }
        require(origin.isNotBlank()) { "origin must not be blank" }
        require(riskClass.isNotBlank()) { "riskClass must not be blank" }
        require(createdAtMs >= 0L) { "createdAtMs must be non-negative" }
        require(expiresAtMs >= createdAtMs) { "expiresAtMs must be >= createdAtMs" }
    }
}

data class ApprovalSuspensionReceipt(
    val approvalId: String,
    val runId: RunId,
    val suspendedAtMs: Long,
    val checkpointSequence: Long? = null,
) {
    init {
        require(approvalId.isNotBlank()) { "approvalId must not be blank" }
        require(suspendedAtMs >= 0L) { "suspendedAtMs must be non-negative" }
    }
}

fun interface ApprovalSuspensionCallback {
    suspend fun onSuspendForApproval(request: PendingApprovalRequest): ApprovalSuspensionReceipt
}

/**
 * Canonical non-error suspension signal raised when a run defers an approval to the durable
 * Pending Approval Inbox so the executor can commit a checkpoint + WAITING_FOR_APPROVAL state
 * and release all threads/wake-locks cleanly.
 */
class RunSuspendedForApprovalException(
    val request: PendingApprovalRequest,
    message: String = "Run ${request.runId.value} suspended waiting for approval ${request.approvalId}",
) : RuntimeException(message)

interface RunGateway {
    suspend fun submit(submission: RunSubmission): RunId

    fun events(runId: RunId, afterSequence: Long = -1L): Flow<RunEventEnvelope>

    suspend fun command(runId: RunId, command: RunCommand): RunCommandResult

    suspend fun status(runId: RunId): RunStatusSnapshot?

    suspend fun activeRuns(): List<RunStatusSnapshot>
}
