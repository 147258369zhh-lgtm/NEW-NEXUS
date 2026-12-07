package io.github.zhh_lgtm.nexo.kernel.api

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class JobKernelContractsTest {

    @Test
    fun stateMatrixEnforcesStrictCasTransitionsAndTerminalFinality() {
        assertTrue(JobState.QUEUED.canTransitionTo(JobState.LEASED))
        assertTrue(JobState.QUEUED.canTransitionTo(JobState.RUNNING))
        assertTrue(JobState.QUEUED.canTransitionTo(JobState.CANCELED))
        assertFalse(JobState.QUEUED.canTransitionTo(JobState.SUCCEEDED))
        assertFalse(JobState.QUEUED.canTransitionTo(JobState.INTERRUPTED))

        assertTrue(JobState.LEASED.canTransitionTo(JobState.RUNNING))
        assertTrue(JobState.LEASED.canTransitionTo(JobState.INTERRUPTED))
        assertTrue(JobState.RUNNING.canTransitionTo(JobState.WAITING))
        assertTrue(JobState.RUNNING.canTransitionTo(JobState.SUCCEEDED))
        assertTrue(JobState.RUNNING.canTransitionTo(JobState.FAILED))
        assertTrue(JobState.RUNNING.canTransitionTo(JobState.CANCELED))
        assertTrue(JobState.RUNNING.canTransitionTo(JobState.INTERRUPTED))
        assertFalse(JobState.RUNNING.canTransitionTo(JobState.QUEUED))

        assertTrue(JobState.WAITING.canTransitionTo(JobState.LEASED))
        assertTrue(JobState.WAITING.canTransitionTo(JobState.RUNNING))
        assertTrue(JobState.WAITING.canTransitionTo(JobState.CANCELED))

        val terminalStates = listOf(
            JobState.SUCCEEDED,
            JobState.FAILED,
            JobState.CANCELED,
            JobState.INTERRUPTED,
        )
        for (terminal in terminalStates) {
            assertTrue(terminal.isTerminal)
            assertFalse(terminal.isActiveExecution)
            for (target in JobState.entries) {
                assertFalse(
                    "Terminal state $terminal must never transition to $target",
                    terminal.canTransitionTo(target),
                )
            }
        }
    }

    @Test
    fun leaseExpiryEvaluatesBoundaryInclusively() {
        val lease = JobLease(
            jobId = "job-1",
            ownerId = "owner-a",
            acquiredAtMs = 1_000L,
            heartbeatAtMs = 1_000L,
            expiresAtMs = 6_000L,
        )
        assertFalse(lease.isExpiredAt(5_999L))
        assertTrue(lease.isExpiredAt(6_000L))
        assertTrue(lease.isExpiredAt(6_001L))
    }

    @Test
    fun inMemoryStoreSupportsLeaseFencingHeartbeatAndStaleRecovery() = runBlocking {
        val store = InMemoryJobKernelStore()
        val taskJob = JobRecord(
            id = "task:run-1",
            domain = JobDomain.SCHEDULED_TASK,
            subjectId = "def-1",
            idempotencyKey = "idem-1",
            createdAtMs = 1_000L,
        )
        assertTrue(store.enqueue(taskJob))
        // Duplicate id and duplicate idempotencyKey are rejected.
        assertFalse(store.enqueue(taskJob))
        assertFalse(store.enqueue(taskJob.copy(id = "task:run-2")))

        val lease = store.acquireLease("task:run-1", ownerId = "worker-1", nowMs = 1_000L, leaseDurationMs = 5_000L)
        assertNotNull(lease)
        assertEquals(JobState.LEASED, store.get("task:run-1")?.state)

        // Competing worker cannot steal an unexpired lease.
        assertNull(store.acquireLease("task:run-1", ownerId = "worker-2", nowMs = 3_000L, leaseDurationMs = 5_000L))

        // CAS transition with wrong owner fails; right owner succeeds.
        assertFalse(
            store.transitionState(
                jobId = "task:run-1",
                expectedState = JobState.LEASED,
                nextState = JobState.RUNNING,
                ownerId = "worker-2",
                nowMs = 2_000L,
            ),
        )
        assertTrue(
            store.transitionState(
                jobId = "task:run-1",
                expectedState = JobState.LEASED,
                nextState = JobState.RUNNING,
                ownerId = "worker-1",
                nowMs = 2_000L,
            ),
        )
        assertEquals(2_000L, store.get("task:run-1")?.startedAtMs)

        // Heartbeat renews lease before expiry.
        assertTrue(store.renewLease("task:run-1", ownerId = "worker-1", nowMs = 4_000L, leaseDurationMs = 5_000L))
        assertEquals(9_000L, store.getLease("task:run-1")?.expiresAtMs)

        // Before expiry, recovery does not interrupt the live job.
        val beforeExpiry = store.recoverStaleLeases(nowMs = 8_999L, domain = JobDomain.SCHEDULED_TASK)
        assertEquals(0, beforeExpiry.recoveredCount)

        // After expiry, recovery marks it INTERRUPTED and clears its lease without auto-replaying.
        val afterExpiry = store.recoverStaleLeases(nowMs = 9_000L, domain = JobDomain.SCHEDULED_TASK)
        assertEquals(listOf("task:run-1"), afterExpiry.recoveredJobIds)
        assertEquals(1, afterExpiry.recoveredByDomain[JobDomain.SCHEDULED_TASK])
        assertEquals(JobState.INTERRUPTED, store.get("task:run-1")?.state)
        assertNull(store.getLease("task:run-1"))
    }

    @Test
    fun inMemoryStoreCascadesCancelAcrossTaskMeetingAndSpecialistTree() = runBlocking {
        val store = InMemoryJobKernelStore()
        store.enqueue(JobRecord(id = "task:1", domain = JobDomain.SCHEDULED_TASK, subjectId = "def-1", createdAtMs = 100L))
        store.enqueue(
            JobRecord(
                id = "meeting:room-1:turn-1",
                domain = JobDomain.MEETING_TURN,
                subjectId = "room-1",
                parentJobId = "task:1",
                createdAtMs = 110L,
            ),
        )
        store.enqueue(
            JobRecord(
                id = "stage:room-1:s1",
                domain = JobDomain.MEETING_WORKFLOW_STAGE,
                subjectId = "room-1",
                parentJobId = "meeting:room-1:turn-1",
                createdAtMs = 120L,
            ),
        )
        store.enqueue(
            JobRecord(
                id = "subagent:spec-1",
                domain = JobDomain.SUBAGENT_TASK,
                subjectId = "meeting:room-1",
                parentJobId = "stage:room-1:s1",
                createdAtMs = 130L,
            ),
        )
        store.enqueue(
            JobRecord(
                id = "subagent:done",
                domain = JobDomain.SUBAGENT_TASK,
                subjectId = "meeting:room-1",
                parentJobId = "meeting:room-1:turn-1",
                state = JobState.SUCCEEDED,
                createdAtMs = 135L,
            ),
        )

        store.acquireLease("task:1", "owner", 150L, 60_000L)
        store.acquireLease("meeting:room-1:turn-1", "owner", 150L, 60_000L)
        store.acquireLease("subagent:spec-1", "owner", 150L, 60_000L)

        val report = store.cancelTree("task:1", reason = "user_canceled", nowMs = 500L)
        assertEquals("task:1", report.rootJobId)
        assertEquals(
            setOf("task:1", "meeting:room-1:turn-1", "stage:room-1:s1", "subagent:spec-1"),
            report.canceledJobIds.toSet(),
        )
        assertEquals(listOf("subagent:done"), report.alreadyTerminalIds)
        assertEquals(JobState.CANCELED, store.get("subagent:spec-1")?.state)
        assertEquals(JobState.SUCCEEDED, store.get("subagent:done")?.state)
        assertNull(store.getLease("subagent:spec-1"))
        assertTrue(store.eventsFor("subagent:spec-1").any { it.eventType == "job_canceled" })
    }
}
