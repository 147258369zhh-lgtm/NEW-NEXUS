package io.github.zhh_lgtm.nexo.run

import org.junit.Assert.assertEquals
import org.junit.Test

class ToolBatchDispatchTest {
    private data class Call(val id: String, val name: String)

    private fun dispatch(
        calls: List<Call>,
        log: MutableList<String>,
        accepts: Boolean = true,
        steering: () -> Boolean = { false },
        available: (String) -> Boolean = { true },
        afterOne: (Call) -> Unit = {},
    ): List<String> = ToolBatchDispatch.execute(
        calls = calls,
        acceptsToolCalls = accepts,
        nameOf = Call::name,
        decisionTool = "decision",
        subagentTool = "delegate",
        steeringPending = steering,
        isAvailable = available,
        slotOf = { name -> if (name.startsWith("read")) ToolBatchSlot(true, name) else ToolBatchSlot.SERIAL },
        rejectInvalidStop = { "reject:${it.id}".also(log::add) },
        deferForDecision = { "decision:${it.id}".also(log::add) },
        deferForSteering = { "steering:${it.id}".also(log::add) },
        executeOne = { call -> "single:${call.id}".also(log::add).also { afterOne(call) } },
        executeSubagents = { batch -> batch.map { "delegate:${it.id}" }.also { log.add(it.joinToString()) } },
        executeReaders = { batch -> batch.map { "read:${it.id}" }.also { log.add(it.joinToString()) } },
    )

    @Test fun invalidModelStopRejectsAllCallsBeforeReadingSteeringOrExecuting() {
        val log = mutableListOf<String>()
        val calls = listOf(Call("1", "decision"), Call("2", "read-file"), Call("3", "delegate"))
        val rejected = listOf("reject:1", "reject:2", "reject:3")
        assertEquals(rejected, dispatch(calls, log, accepts = false, steering = { error("Not consulted") }))
        assertEquals(rejected, log)
    }

    @Test fun decisionSettlesEverySiblingBeforeExecutingTheFirstQuestion() {
        val log = mutableListOf<String>()
        val calls = listOf(Call("before", "write"), Call("ask", "decision"), Call("after", "decision"))
        val expected = listOf("decision:before", "decision:after", "single:ask")
        assertEquals(expected, dispatch(calls, log))
        assertEquals(expected, log)
        log.clear()
        val yielded = listOf("steering:before", "steering:ask", "steering:after")
        assertEquals(yielded, dispatch(calls, log, steering = { true }))
        assertEquals(yielded, log)
    }

    @Test fun dispatchGroupsOnlyEligibleRunsAndYieldsTheTailAfterLiveSteering() {
        val log = mutableListOf<String>()
        var steering = false
        val calls = listOf(
            Call("a1", "delegate"), Call("a2", "delegate"),
            Call("read1", "read-file"), Call("read2", "read-web"), Call("duplicate", "read-file"),
            Call("unavailable", "read-unknown"), Call("write", "write"),
            Call("deferred-read", "read-web"), Call("deferred-write", "write"),
        )
        val actual = dispatch(calls, log, steering = { steering }, available = { it != "read-unknown" }) {
            if (it.id == "write") steering = true
        }
        assertEquals(listOf("delegate:a1", "delegate:a2", "read:read1", "read:read2", "single:duplicate",
            "single:unavailable", "single:write", "steering:deferred-read", "steering:deferred-write"), actual)
        assertEquals(listOf("delegate:a1, delegate:a2", "read:read1, read:read2", "single:duplicate",
            "single:unavailable", "single:write", "steering:deferred-read", "steering:deferred-write"), log)
    }
}
