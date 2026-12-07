package io.github.mangi.nexo.agent.approval

import android.app.Application
import android.app.NotificationManager
import io.github.mangi.nexo.application.approval.PendingApprovalInboxService
import io.github.mangi.nexo.storage.NexoRunDatabase
import io.github.zhh_lgtm.nexo.kernel.api.ApprovalGrantScope
import io.github.zhh_lgtm.nexo.kernel.api.HardRedLine
import io.github.zhh_lgtm.nexo.kernel.api.PendingApprovalItem
import io.github.zhh_lgtm.nexo.kernel.api.PendingApprovalStatus
import io.github.zhh_lgtm.nexo.kernel.api.PolicyOrigin
import io.github.zhh_lgtm.nexo.kernel.api.PolicyRisk
import io.github.zhh_lgtm.nexo.kernel.api.RunCommand
import io.github.zhh_lgtm.nexo.kernel.api.RunCommandResult
import io.github.zhh_lgtm.nexo.kernel.api.RunEventEnvelope
import io.github.zhh_lgtm.nexo.kernel.api.RunGateway
import io.github.zhh_lgtm.nexo.kernel.api.RunId
import io.github.zhh_lgtm.nexo.kernel.api.RunState
import io.github.zhh_lgtm.nexo.kernel.api.RunStatusSnapshot
import io.github.zhh_lgtm.nexo.kernel.api.RunSubmission
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
class PendingApprovalInboxTest {

    private val context get() = RuntimeEnvironment.getApplication()
    private val dispatchedCommands = mutableListOf<Pair<RunId, RunCommand>>()

    private val fakeGateway = object : RunGateway {
        override suspend fun submit(submission: RunSubmission): RunId = submission.runId
        override fun events(runId: RunId, afterSequence: Long): Flow<RunEventEnvelope> = emptyFlow()
        override suspend fun command(runId: RunId, command: RunCommand): RunCommandResult {
            dispatchedCommands += runId to command
            return RunCommandResult(accepted = true, runId = runId, state = RunState.RUNNING)
        }
        override suspend fun status(runId: RunId): RunStatusSnapshot? = null
        override suspend fun activeRuns(): List<RunStatusSnapshot> = emptyList()
    }

    @Before
    fun setUp() {
        dispatchedCommands.clear()
        RunSessionApprovalGrants.clearAllForTests()
        PendingApprovalNotifier.clearTrackedForTests()
        PendingApprovalInboxService.resetForTests()
        PendingApprovalInboxService.bindRunGatewayProvider { fakeGateway }
    }

    @After
    fun tearDown() {
        PendingApprovalInboxService.resetForTests()
        RunSessionApprovalGrants.clearAllForTests()
        NexoRunDatabase.closeForTests()
    }

    @Test
    fun endToEndSuspendPersistNotifyObserveApproveAndRejectDuplicates() = runBlocking {
        var now = 1_700_000_000_000L
        PendingApprovalInboxService.setClockForTests { now }
        val repo = PendingApprovalInboxRepository(context, clock = { now })

        val item = PendingApprovalItem(
            approvalId = "apr-inbox-1",
            runId = "run-inbox-1",
            toolName = "terminal",
            origin = PolicyOrigin.LOCAL_USER,
            risk = PolicyRisk.HIGH_RISK_IRREVERSIBLE,
            status = PendingApprovalStatus.PENDING,
            title = "高风险终端命令",
            who = "本地对话任务",
            what = "执行终端命令",
            target = "terminal",
            reason = "需要你确认后继续执行",
            redLine = null,
            allowForThisRunOption = true,
            learnable = false,
            argumentsDigest = "digest-1",
            createdAtMs = now,
            expiresAtMs = now + PendingApprovalInboxRepository.DEFAULT_TTL_MS,
        )

        val request = repo.enqueue(item)
        assertEquals("apr-inbox-1", request.approvalId)
        assertEquals(RunId("run-inbox-1"), request.runId)

        // Notification posted on channel nexo_pending_approvals.
        assertTrue(PendingApprovalNotifier.notifyPending(context, item))
        val nm = context.getSystemService(NotificationManager::class.java)
        assertNotNull(nm.getNotificationChannel(PendingApprovalNotifier.CHANNEL_ID))
        assertTrue(PendingApprovalNotifier.isTrackedPosted(item.approvalId))
        assertTrue(Shadows.shadowOf(nm).allNotifications.isNotEmpty())

        // UI-facing service Flow emits the pending item without UI touching DB directly.
        val observed = PendingApprovalInboxService.observePending(context).first()
        assertEquals(1, observed.size)
        assertEquals("apr-inbox-1", observed.single().approvalId)

        // Approve FOR_THIS_RUN dispatches RunCommand.Approve to RunGateway & cancels notification.
        val approved = PendingApprovalInboxService.approve(
            context = context,
            approvalId = "apr-inbox-1",
            scope = ApprovalGrantScope.FOR_THIS_RUN,
        )
        assertTrue(approved.accepted)
        assertEquals(PendingApprovalStatus.APPROVED_RUN, approved.item?.status)
        assertFalse(PendingApprovalNotifier.isTrackedPosted("apr-inbox-1"))
        assertEquals(1, dispatchedCommands.size)
        val (dispatchedRun, dispatchedCmd) = dispatchedCommands.single()
        assertEquals(RunId("run-inbox-1"), dispatchedRun)
        assertTrue(dispatchedCmd is RunCommand.Approve)
        assertEquals(ApprovalGrantScope.FOR_THIS_RUN, (dispatchedCmd as RunCommand.Approve).scope)
        assertTrue(RunSessionApprovalGrants.isGrantedForRun("run-inbox-1", "terminal"))

        // Duplicate resolution is atomically rejected.
        val duplicate = PendingApprovalInboxService.approve(context, "apr-inbox-1", ApprovalGrantScope.ONCE)
        assertFalse(duplicate.accepted)
        assertEquals("APPROVAL_ALREADY_RESOLVED", duplicate.code)
        assertEquals(1, dispatchedCommands.size)
    }

    @Test
    fun expiredPendingApprovalCannotBeApprovedAndRedLineClampsToOnce() = runBlocking {
        var now = 1_700_000_000_000L
        PendingApprovalInboxService.setClockForTests { now }
        val repo = PendingApprovalInboxRepository(context, clock = { now })

        val expiring = PendingApprovalItem(
            approvalId = "apr-expire-1",
            runId = "run-expire-1",
            toolName = "web_search",
            origin = PolicyOrigin.LOCAL_USER,
            risk = PolicyRisk.EXTERNAL_EGRESS,
            status = PendingApprovalStatus.PENDING,
            title = "高敏外发确认",
            who = "本地对话任务",
            what = "web_search",
            target = "https://example.invalid",
            reason = "命中红线 4",
            redLine = HardRedLine.SENSITIVE_DATA_EXTERNAL_EGRESS,
            allowForThisRunOption = false,
            learnable = false,
            createdAtMs = now,
            expiresAtMs = now + PendingApprovalInboxRepository.DEFAULT_TTL_MS,
        )
        repo.enqueue(expiring)

        // Advance clock past 24h TTL.
        now += PendingApprovalInboxRepository.DEFAULT_TTL_MS + 1_000L
        val expiredAttempt = PendingApprovalInboxService.approve(context, "apr-expire-1", ApprovalGrantScope.ONCE)
        assertFalse(expiredAttempt.accepted)
        assertEquals("APPROVAL_EXPIRED", expiredAttempt.code)
        assertEquals(0, dispatchedCommands.size)
        assertEquals(PendingApprovalStatus.EXPIRED, repo.latestForRun("run-expire-1")?.status)

        // Red-line item resolved before expiry clamps FOR_THIS_RUN to ONCE and dispatches Reject/Approve cleanly.
        val activeRedLine = expiring.copy(
            approvalId = "apr-redline-1",
            runId = "run-redline-1",
            createdAtMs = now,
            expiresAtMs = now + PendingApprovalInboxRepository.DEFAULT_TTL_MS,
        )
        repo.enqueue(activeRedLine)
        val approvedRedLine = PendingApprovalInboxService.approve(
            context, "apr-redline-1", ApprovalGrantScope.FOR_THIS_RUN,
        )
        assertTrue(approvedRedLine.accepted)
        assertEquals(PendingApprovalStatus.APPROVED_ONCE, approvedRedLine.item?.status)
        assertFalse(RunSessionApprovalGrants.isGrantedForRun("run-redline-1", "web_search"))

        val rejectItem = activeRedLine.copy(approvalId = "apr-reject-1", runId = "run-reject-1")
        repo.enqueue(rejectItem)
        val rejected = PendingApprovalInboxService.reject(context, "apr-reject-1", "用户拒绝")
        assertTrue(rejected.accepted)
        assertEquals(PendingApprovalStatus.REJECTED, rejected.item?.status)
        assertTrue(dispatchedCommands.last().second is RunCommand.Reject)
    }
}
