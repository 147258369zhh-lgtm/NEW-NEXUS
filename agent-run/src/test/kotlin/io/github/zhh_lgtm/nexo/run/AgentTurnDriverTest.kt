package io.github.zhh_lgtm.nexo.run

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class AgentTurnDriverTest {
    @Test fun toolReceiptsAreCheckpointedBeforeObservationsAndRetryRoundNumbersCarryForward() {
        val host = FakeHost(
            reply(3, "tool reply", calls = listOf("one", "two")),
            reply(4, "final text"),
        )
        assertEquals("final text", run(host))
        assertEquals(listOf(
            "before:1", "steering", "model:1", "assistant:3", "checkpoint",
            "tools:3", "receipt:one", "checkpoint", "receipt:two", "checkpoint", "checkpoint",
            "observations:3:one,two", "checkpoint",
            "before:4", "steering", "model:4", "assistant:4", "checkpoint",
            "steering", "workflow", "seal", "completion check", "content:4", "checkpoint", "finish:4",
        ), host.trace)
    }

    @Test fun hiddenReplyTakesPendingSteeringBeforeWorkflowWithoutPublishingOrSealing() {
        val host = FakeHost(reply(1, "hidden", present = false), reply(2, "visible"))
        host.pending = ArrayDeque(listOf(false, true))
        assertEquals("visible", run(host))
        assertEquals(listOf("before:1", "steering", "model:1", "steering", "before:2"), host.trace.take(5))
        assertEquals(listOf("assistant:2", "seal", "finish:2"), host.trace.filter {
            it.startsWith("assistant") || it == "seal" || it.startsWith("finish")
        })
    }

    @Test fun unansweredToolStopsAfterReceiptAndBeforeAnotherRound() {
        val host = FakeHost(reply(2, "ask", calls = listOf("ask_user"))).apply { declined = "ask_user" }
        val failure = assertThrows(DriverFailure::class.java) { run(host) }
        assertEquals(AgentTurnDriver.Failure.WORKFLOW_INPUT_UNANSWERED, failure.reason)
        assertEquals(listOf("tools:2", "receipt:ask_user", "checkpoint", "checkpoint", "observations:2:ask_user", "checkpoint"),
            host.trace.takeLast(6))
    }

    @Test fun pendingInputAtTerminalSealStartsFreshRoundAfterSettledReply() {
        val host = FakeHost(reply(1, "first reply"), reply(2, "amended reply")).apply {
            sealing = ArrayDeque(listOf(true, false))
        }
        assertEquals("amended reply", run(host))
        assertEquals(listOf("assistant:1", "seal", "assistant:2", "seal", "finish:2"), host.trace.filter {
            it.startsWith("assistant") || it == "seal" || it.startsWith("finish")
        })
    }

    private fun run(host: FakeHost) = AgentTurnDriver.run(1, acceptsSteering = true, trackFileChecks = true, host)

    private class DriverFailure(val reason: AgentTurnDriver.Failure) : IllegalStateException(reason.name)

    private class FakeHost(vararg modelReplies: AgentTurnDriver.Reply<String, String>) :
        AgentTurnDriver.Host<String, String, String, String> {
        private val replies = ArrayDeque(modelReplies.toList())
        val trace = mutableListOf<String>()
        var pending = ArrayDeque<Boolean>()
        var sealing = ArrayDeque<Boolean>()
        var declined: String? = null

        override fun beforeRound(round: Int) { trace += "before:$round" }
        override fun consumeSteering(): Boolean = (pending.removeFirstOrNull() ?: false).also { trace += "steering" }
        override fun consumeSteeringOrSeal(): Boolean = (sealing.removeFirstOrNull() ?: false).also { trace += "seal" }
        override fun advanceWorkflow(): Boolean = false.also { trace += "workflow" }
        override fun requestModel(round: Int) = replies.removeFirst().also { trace += "model:$round" }
        override fun publishAssistant(reply: AgentTurnDriver.Reply<String, String>) { trace += "assistant:${reply.round}" }
        override fun publishTranscript() { trace += "checkpoint" }
        override fun executeTools(reply: AgentTurnDriver.Reply<String, String>, onReceipt: (String) -> Unit) =
            reply.calls.also { receipts -> trace += "tools:${reply.round}"; receipts.forEach(onReceipt) }
        override fun recordReceipt(receipt: String) { trace += "receipt:$receipt" }
        override fun attachToolObservations(round: Int, receipts: List<String>) { trace += "observations:$round:${receipts.joinToString(",")}" }
        override fun unanswered(receipt: String) = declined == receipt
        override fun fileCheck(receipt: String): RunTurnContinuation.FileCheck? = null
        override fun checkStopped() = error("unexpected stop")
        override fun guideOnUnchangedFiles() = error("unexpected unchanged file guide")
        override fun fail(reason: AgentTurnDriver.Failure): Nothing = throw DriverFailure(reason)
        override fun enforceWorkflowCompletion() { trace += "completion check" }
        override fun terminalContent(reply: AgentTurnDriver.Reply<String, String>) = reply.body.also { trace += "content:${reply.round}" }
        override fun finish(reply: AgentTurnDriver.Reply<String, String>, content: String) = content.also { trace += "finish:${reply.round}" }
    }

    private fun reply(round: Int, text: String, present: Boolean = true, calls: List<String> = emptyList()) =
        AgentTurnDriver.Reply(round, present, text, calls)
}
