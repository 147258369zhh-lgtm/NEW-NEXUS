package io.github.zhh_lgtm.nexo.kernel.api

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class RunGatewayContractTest {
    @Test
    fun runSubmissionRequiresMatchingRunIdAndNonNegativeTimestamp() {
        val runId = RunId("run-1")
        val req = RunRequest(runId, RunSource.CHAT, RunMode.CHAT, HostId("native-android"))
        val submission = RunSubmission(runId = runId, request = req, payloadJson = "{}", createdAtMs = 100L)
        assertEquals(runId, submission.runId)

        assertThrows(IllegalArgumentException::class.java) {
            RunSubmission(runId = RunId("run-2"), request = req, createdAtMs = 100L)
        }
        assertThrows(IllegalArgumentException::class.java) {
            RunSubmission(runId = runId, request = req, createdAtMs = -1L)
        }
    }

    @Test
    fun eventEnvelopeAndStatusEnforceMonotonicInvariantsAndWaitingForApprovalState() {
        val runId = RunId("run-approval")
        val env = RunEventEnvelope(
            runId = runId,
            seq = 0L,
            createdAtMs = 10L,
            type = RunEventType.APPROVAL_SUSPENDED,
            state = RunState.WAITING_FOR_APPROVAL,
            payloadJson = "{\"approval_id\":\"apr-1\"}",
        )
        assertEquals(RunState.WAITING_FOR_APPROVAL, env.state)
        assertEquals(RunEventType.APPROVAL_SUSPENDED, env.type)
        assertThrows(IllegalArgumentException::class.java) {
            env.copy(seq = -1L)
        }

        val waiting = RunStatusSnapshot(
            runId = runId,
            state = RunState.WAITING_FOR_APPROVAL,
            lastSequence = 0L,
            updatedAtMs = 10L,
            pendingApprovalId = "apr-1",
        )
        assertFalse(waiting.isTerminal)
        assertTrue(waiting.copy(state = RunState.SUCCEEDED).isTerminal)
        assertTrue(waiting.copy(state = RunState.CANCELLED).isTerminal)
    }

    @Test
    fun pendingApprovalRequestAndCommandsValidateFields() {
        val runId = RunId("run-pend")
        val req = PendingApprovalRequest(
            approvalId = "apr-100",
            runId = runId,
            toolName = "delete_file",
            origin = "local_user",
            riskClass = "high_risk_irreversible",
            summaryJson = "{\"title\":\"Delete files\"}",
            toolCallId = "call-1",
            argumentsDigest = "abc123",
            createdAtMs = 1_000L,
            expiresAtMs = 86_401_000L,
        )
        val exception = RunSuspendedForApprovalException(req)
        assertEquals("apr-100", exception.request.approvalId)
        assertTrue(exception.message.orEmpty().contains("apr-100"))

        assertThrows(IllegalArgumentException::class.java) {
            req.copy(expiresAtMs = 999L)
        }
        assertThrows(IllegalArgumentException::class.java) {
            req.copy(approvalId = " ")
        }
        assertThrows(IllegalArgumentException::class.java) {
            RunCommand.Supplement("   ")
        }
        assertThrows(IllegalArgumentException::class.java) {
            RunCommand.Approve(approvalId = "", scope = ApprovalGrantScope.ONCE)
        }
        assertThrows(IllegalArgumentException::class.java) {
            RunCommand.Reject(approvalId = " ")
        }

        val approve = RunCommand.Approve("apr-100", ApprovalGrantScope.FOR_THIS_RUN, 2_000L)
        assertEquals(ApprovalGrantScope.FOR_THIS_RUN, approve.scope)
    }
}
