package io.github.mangi.nexo.fork.tasks

import android.app.Application
import io.github.mangi.nexo.agent.runtime.AgentRuntimeResultStore
import io.github.mangi.nexo.agent.runtime.AgentRuntimeWire
import io.github.mangi.nexo.data.db.NexoDatabase
import io.github.mangi.nexo.storage.DatabaseRegistry
import java.io.IOException
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
class AgentTaskDispatchRestartTest {
    private val context get() = RuntimeEnvironment.getApplication()
    private val dao get() = AgentTaskDatabase.get(context).agentTaskDao()

    @After fun closeDatabases() {
        DatabaseRegistry.closeAllForTests(context)
    }

    @Test fun acceptedSubmissionWithDelayedReceiptDoesNotRestartAcrossDatabaseReopens() = verifyDelayedReceipt(true)

    @Test fun emptyOutboxAndStillActiveRuntimeWaitForOriginalReceiptAcrossRestarts() = verifyDelayedReceipt(false)

    private fun verifyDelayedReceipt(initialReadThrows: Boolean) = runBlocking {
        var now = 1_000L
        val scheduled = AgentTaskRepository(dao, clock = { now }).create(AgentTaskDraft(
            title = "Scheduled mail", runKind = AgentTaskRunKind.CHAT, targetId = "default",
            promptTemplate = "Send the report", schedule = AgentScheduleRule(AgentScheduleKind.ONCE, now),
            missedRunPolicy = MissedRunPolicy.RUN_ONCE,
        ))
        // The external recipient accepts every call, including duplicates with the same ID.
        val submissions = CopyOnWriteArrayList<String>()
        val reads = mutableListOf<String>()
        val acks = mutableListOf<String>()
        var readerAvailable = false
        var active: Set<String>? = emptySet()
        fun coordinator(owner: String): AgentTaskCoordinator {
            val runner = object : AgentTaskRunner {
                override suspend fun activeRuntimeIds(): Set<String>? = active
                override suspend fun execute(request: AgentTaskExecutionRequest): AgentTaskExecutionResult {
                    submissions += request.runtimeRunId
                    // Abrupt owner loss before it can return an outcome or settle the lease.
                    throw OwnerStoppedAfterSubmit()
                }

                override suspend fun readTerminalResult(runtimeRunId: String, definitionId: String): AgentRuntimeWire.RunResult? {
                    reads += runtimeRunId
                    if (!readerAvailable && initialReadThrows) throw IOException("Receipt channel temporarily unavailable")
                    return AgentRuntimeResultStore.readScheduledResult(context, runtimeRunId, definitionId)
                }

                override suspend fun acknowledge(result: AgentTaskExecutionResult) {
                    val runtimeId = requireNotNull((result as AgentTaskExecutionResult.Succeeded).runtimeResultId)
                    val committed = dao.runsForDefinition(scheduled.definitionId).single()
                    assertEquals(AgentTaskState.SUCCEEDED, committed.state)
                    assertEquals("accepted", AgentTaskResultStore(context).read(runtimeId, committed.id)?.content)
                    acks += runtimeId
                    AgentRuntimeResultStore.remove(context, runtimeId, AgentRuntimeWire.SCHEDULED_TASK_HANDOFF_SOURCE)
                }
            }
            return AgentTaskCoordinator(dao, runner, ownerId = owner, clock = { now }, resultStore = AgentTaskResultStore(context))
        }

        val stopped = runCatching { coordinator("first").tick() }.exceptionOrNull()
        assertTrue(stopped.toString(), stopped is OwnerStoppedAfterSubmit)
        val runtimeId = submissions.single()
        closeDatabases()
        val pending = dao.runsForDefinition(scheduled.definitionId).single()
        assertEquals(AgentTaskState.RUNNING, pending.state)
        assertEquals(runtimeId, pending.localRunId)
        assertNull(AgentRuntimeResultStore.readScheduledResult(context, runtimeId, scheduled.definitionId))
        val expiry = requireNotNull(dao.lease(pending.id)).expiresAt
        val restarted = coordinator("second")
        now = expiry - 1
        assertEquals(0, restarted.tick().executedRuns)
        now = expiry
        assertEquals(0, restarted.tick().executedRuns)
        assertEquals(listOf(runtimeId), reads)
        assertTrue(acks.isEmpty())
        var recheck = requireNotNull(dao.lease(pending.id)).expiresAt
        assertTrue(recheck > now)

        if (!initialReadThrows) {
            for (snapshot in listOf(null, setOf(runtimeId))) {
                closeDatabases()
                active = snapshot
                now = recheck
                val tick = coordinator("observer").tick()
                assertEquals(0, tick.executedRuns)
                assertEquals(0, tick.recovery.failedRunningRuns)
                assertEquals(AgentTaskState.RUNNING, dao.run(pending.id)?.state)
                if (snapshot != null) assertEquals(1, dao.executingCount())
                recheck = requireNotNull(dao.lease(pending.id)).expiresAt
                assertTrue(recheck > now)
            }
            active = emptySet()
        }

        assertTrue(AgentRuntimeResultStore.add(context, AgentRuntimeWire.CompletedRun(
            AgentRuntimeWire.EntryHandoff(runtimeId, AgentRuntimeWire.SCHEDULED_TASK_HANDOFF_SOURCE, scheduled.definitionId),
            AgentRuntimeWire.RunResult(runtimeId, true, "accepted"), now,
        )))
        closeDatabases()
        readerAvailable = true
        now = recheck
        val recovered = coordinator("third").tick()
        assertEquals(0, recovered.executedRuns)
        assertEquals(1, recovered.recovery.recoveredReceiptRuns)
        assertEquals(List(if (initialReadThrows) 2 else 4) { runtimeId }, reads)
        assertEquals(listOf(runtimeId), acks)
        closeDatabases()
        now += 86_400_000
        assertEquals(0, coordinator("fourth").tick().executedRuns)
        val done = dao.runsForDefinition(scheduled.definitionId).single()
        assertEquals(pending.id, done.id)
        assertEquals(runtimeId, done.resultRef)
        assertEquals(AgentTaskState.SUCCEEDED, done.state)
        assertNull(dao.lease(done.id))
        assertNull(AgentRuntimeResultStore.readScheduledResult(context, runtimeId, scheduled.definitionId))
        assertEquals(listOf(runtimeId), submissions)
        assertEquals(listOf(runtimeId), acks)
    }

    private class OwnerStoppedAfterSubmit : Error()
}
