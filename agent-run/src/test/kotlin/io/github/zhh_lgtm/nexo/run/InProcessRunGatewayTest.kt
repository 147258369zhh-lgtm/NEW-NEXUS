package io.github.zhh_lgtm.nexo.run

import io.github.zhh_lgtm.nexo.kernel.api.ApprovalGrantScope
import io.github.zhh_lgtm.nexo.kernel.api.HostId
import io.github.zhh_lgtm.nexo.kernel.api.PendingApprovalRequest
import io.github.zhh_lgtm.nexo.kernel.api.RunCommand
import io.github.zhh_lgtm.nexo.kernel.api.RunEventType
import io.github.zhh_lgtm.nexo.kernel.api.RunId
import io.github.zhh_lgtm.nexo.kernel.api.RunMode
import io.github.zhh_lgtm.nexo.kernel.api.RunRequest
import io.github.zhh_lgtm.nexo.kernel.api.RunSource
import io.github.zhh_lgtm.nexo.kernel.api.RunState
import io.github.zhh_lgtm.nexo.kernel.api.RunSubmission
import io.github.zhh_lgtm.nexo.kernel.api.RunSuspendedForApprovalException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class InProcessRunGatewayTest {
    private fun submission(id: String): RunSubmission {
        val runId = RunId(id)
        return RunSubmission(
            runId = runId,
            request = RunRequest(runId, RunSource.CHAT, RunMode.CHAT, HostId("jvm-test")),
            payloadJson = "{\"prompt\":\"hello\"}",
            createdAtMs = 1_000L,
        )
    }

    @Test
    fun submitPauseSupplementResumeAndComplete() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val started = CompletableDeferred<Unit>()
            val capturedSupplement = CompletableDeferred<String>()
            val gateway = InProcessRunGateway(scope) { ctx ->
                started.complete(Unit)
                ctx.emit(RunEventType.ASSISTANT_ITEM_STARTED, RunState.RUNNING, payloadJson = "part1", isDelta = true)
                while (ctx.pollSupplement() == null) {
                    ctx.awaitIfPaused()
                    delay(10L)
                }
                // Wait for second check after pause/resume if supplement was already polled:
                capturedSupplement.complete("received")
                ctx.emit(RunEventType.ASSISTANT_ITEM_COMPLETED, RunState.RUNNING, payloadJson = "done")
            }

            val sub = submission("gw-pause-resume")
            val returnedId = gateway.submit(sub)
            assertEquals(sub.runId, returnedId)
            withTimeout(5_000L) { started.await() }

            val pauseRes = gateway.command(sub.runId, RunCommand.Pause)
            assertTrue(pauseRes.accepted)
            assertEquals(RunState.PAUSED, gateway.status(sub.runId)?.state)

            val suppRes = gateway.command(sub.runId, RunCommand.Supplement("add tests"))
            assertTrue(suppRes.accepted)

            val resumeRes = gateway.command(sub.runId, RunCommand.Resume)
            assertTrue(resumeRes.accepted)
            assertEquals(RunState.RUNNING, gateway.status(sub.runId)?.state)

            withTimeout(5_000L) { capturedSupplement.await() }
            val events = withTimeout(5_000L) { gateway.events(sub.runId).toList() }
            assertEquals(RunState.SUCCEEDED, gateway.status(sub.runId)?.state)
            assertTrue(events.any { it.type == RunEventType.RUN_PAUSED })
            assertTrue(events.any { it.type == RunEventType.RUN_RESUMED })
            assertTrue(events.any { it.type == RunEventType.RUN_SUCCEEDED })
            assertTrue(gateway.activeRuns().isEmpty())
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun zeroThreadWaitingForApprovalSuspendAndCheckpointApproveResume() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            var clockMs = 10_000L
            val resumedResult = CompletableDeferred<String>()
            val gateway = InProcessRunGateway(scope, clock = { clockMs }) { ctx ->
                val approval = ctx.approvedDecision
                if (approval == null) {
                    ctx.saveCheckpoint("{\"step\":1,\"tool\":\"transfer\"}")
                    throw RunSuspendedForApprovalException(
                        PendingApprovalRequest(
                            approvalId = "apr-42",
                            runId = ctx.submission.runId,
                            toolName = "payment_confirm",
                            origin = "local_user",
                            riskClass = "high_risk_irreversible",
                            summaryJson = "{\"title\":\"Confirm payment\"}",
                            createdAtMs = 10_000L,
                            expiresAtMs = 20_000L,
                        ),
                    )
                }
                resumedResult.complete("${ctx.resumedFromCheckpoint}|${approval.scope.wireValue}")
                ctx.emit(RunEventType.TOOL_ITEM_COMPLETED, RunState.RUNNING, payloadJson = "{\"ok\":true}")
            }

            val sub = submission("gw-approval-resume")
            gateway.submit(sub)

            withTimeout(5_000L) {
                gateway.events(sub.runId).first { it.type == RunEventType.APPROVAL_SUSPENDED }
            }
            // Wait a tick to ensure coroutine exited completely (0 active jobs/threads!).
            delay(30L)
            val suspendedStatus = gateway.status(sub.runId)
            assertEquals(RunState.WAITING_FOR_APPROVAL, suspendedStatus?.state)
            assertEquals("apr-42", suspendedStatus?.pendingApprovalId)
            assertEquals(0, gateway.activeJobCount())
            assertEquals("{\"step\":1,\"tool\":\"transfer\"}", gateway.checkpointOf(sub.runId))

            // Wrong approvalId is rejected cleanly.
            val wrong = gateway.command(sub.runId, RunCommand.Approve("apr-wrong", ApprovalGrantScope.ONCE, 11_000L))
            assertFalse(wrong.accepted)
            assertEquals("APPROVAL_ID_MISMATCH", wrong.reasonCode)

            // Valid approval resumes from checkpoint cleanly.
            val approved = gateway.command(sub.runId, RunCommand.Approve("apr-42", ApprovalGrantScope.FOR_THIS_RUN, 12_000L))
            assertTrue(approved.accepted)
            assertEquals("{\"step\":1,\"tool\":\"transfer\"}|for_this_run", withTimeout(5_000L) { resumedResult.await() })

            val allEvents = withTimeout(5_000L) { gateway.events(sub.runId).toList() }
            assertEquals(RunState.SUCCEEDED, gateway.status(sub.runId)?.state)
            assertNull(gateway.pendingApprovalOf(sub.runId))
            assertTrue(allEvents.any { it.type == RunEventType.APPROVAL_SUSPENDED })
            assertTrue(allEvents.any { it.type == RunEventType.APPROVAL_RESOLVED })
            assertTrue(allEvents.any { it.type == RunEventType.RUN_SUCCEEDED })
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun rejectCommandResumesExecutorWithRejectionAndCancelTerminatesWaitingRun() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val rejectedObserved = CompletableDeferred<String>()
            val gateway = InProcessRunGateway(scope, clock = { 1_000L }) { ctx ->
                val rejected = ctx.rejectedDecision
                if (rejected == null) {
                    ctx.saveCheckpoint("{\"step\":2}")
                    throw RunSuspendedForApprovalException(
                        PendingApprovalRequest(
                            approvalId = "apr-rej",
                            runId = ctx.submission.runId,
                            toolName = "delete_file",
                            origin = "local_user",
                            riskClass = "high_risk_irreversible",
                            summaryJson = "{}",
                            createdAtMs = 1_000L,
                            expiresAtMs = 5_000L,
                        ),
                    )
                }
                rejectedObserved.complete(rejected.reason.orEmpty())
            }

            val sub1 = submission("gw-reject")
            gateway.submit(sub1)
            withTimeout(5_000L) { gateway.events(sub1.runId).first { it.type == RunEventType.APPROVAL_SUSPENDED } }
            val rejectRes = gateway.command(sub1.runId, RunCommand.Reject("apr-rej", "user_declined"))
            assertTrue(rejectRes.accepted)
            assertEquals("user_declined", withTimeout(5_000L) { rejectedObserved.await() })

            val sub2 = submission("gw-cancel-waiting")
            gateway.submit(sub2)
            withTimeout(5_000L) { gateway.events(sub2.runId).first { it.type == RunEventType.APPROVAL_SUSPENDED } }
            val collector = async { withTimeout(5_000L) { gateway.events(sub2.runId).toList() } }
            val cancelRes = gateway.command(sub2.runId, RunCommand.Cancel("user_cancelled"))
            assertTrue(cancelRes.accepted)
            assertEquals(RunState.CANCELLED, gateway.status(sub2.runId)?.state)
            assertTrue(collector.await().any { it.type == RunEventType.RUN_CANCELLED })
        } finally {
            scope.cancel()
        }
    }
}
