package io.github.zhh_lgtm.nexo.run

import io.github.zhh_lgtm.nexo.run.RunTurnContinuation.ToolBatchProgress.CONTINUE
import io.github.zhh_lgtm.nexo.run.RunTurnContinuation.ToolBatchProgress.GUIDE
import io.github.zhh_lgtm.nexo.run.RunTurnContinuation.ToolBatchProgress.STOP
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RunTurnContinuationTest {
    private val first = RunTurnContinuation.FileCheck("arguments", "file.csv", "revision-1")
    private val current = listOf(first)

    @Test fun settledReplyChecksQueuedInputBeforeWorkflowAndAtomicSealLast() {
        val continuation = RunTurnContinuation()
        val events = mutableListOf<String>()
        fun settle(steering: Boolean, queued: Boolean, workflow: Boolean, late: Boolean): Boolean =
            continuation.afterModelReply(steering,
                { events += "queued"; queued }, { events += "workflow"; workflow }, { events += "seal"; late })

        assertTrue(settle(steering = true, queued = true, workflow = true, late = true))
        assertEquals(listOf("queued"), events.toList()); events.clear()
        assertTrue(settle(steering = true, queued = false, workflow = true, late = true))
        assertEquals(listOf("queued", "workflow"), events.toList()); events.clear()
        assertTrue(settle(steering = true, queued = false, workflow = false, late = true))
        assertEquals(listOf("queued", "workflow", "seal"), events.toList()); events.clear()
        assertFalse(settle(steering = false, queued = true, workflow = false, late = true))
        assertEquals(listOf("workflow"), events)
    }

    @Test fun onlyACompleteIdenticalBatchGuidesAndStops() {
        val continuation = RunTurnContinuation()
        val events = mutableListOf<String>()
        fun check(receipts: List<RunTurnContinuation.FileCheck?>) = continuation.afterFileCheckBatch(receipts,
            { events += "check cancellation" }, { events += "input"; false })

        repeat(3) { assertEquals(CONTINUE, check(current)) }
        assertEquals(CONTINUE, check(listOf(first, null)))
        repeat(3) { assertEquals(CONTINUE, check(current)) }
        assertEquals(GUIDE, check(current))
        assertEquals(CONTINUE, check(current))
        assertEquals(STOP, check(current))
        assertEquals(listOf("check cancellation", "input"), events)
        val changed = listOf(first.copy(revision = "revision-2"))
        repeat(3) { assertEquals(CONTINUE, check(changed)) }
        assertEquals(GUIDE, check(changed))
    }

    @Test fun userInputAtTheLimitResetsTheStreakAndKeepsTheExistingRun() {
        val continuation = RunTurnContinuation()
        val events = mutableListOf<String>()
        fun check(hasInput: Boolean = false) = continuation.afterFileCheckBatch(current,
            { events += "check cancellation" }, { events += "input"; hasInput })
        for (step in 1..5) assertEquals(if (step == 4) GUIDE else CONTINUE, check())
        assertEquals(CONTINUE, check(hasInput = true))
        assertEquals(listOf("check cancellation", "input"), events)
        repeat(3) { assertEquals(CONTINUE, check()) }
        assertEquals(GUIDE, check())
        assertTrue(continuation.consumeSteering(true) { true })
        assertEquals(CONTINUE, check())
    }
}
