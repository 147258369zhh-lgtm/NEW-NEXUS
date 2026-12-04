package io.github.zhh_lgtm.nexo.run

/** Drives a conversation through complete model rounds, settled tool batches and terminal publication. */
object AgentTurnDriver {
    data class Reply<Body, Call>(val round: Int, val present: Boolean, val body: Body, val calls: List<Call>)

    enum class Failure { WORKFLOW_SETUP_INCOMPLETE, WORKFLOW_INPUT_UNANSWERED, FILE_CHECKS_NO_PROGRESS }

    interface Host<Body, Call, Receipt, Result> {
        fun beforeRound(round: Int)
        fun consumeSteering(): Boolean
        fun consumeSteeringOrSeal(): Boolean
        fun advanceWorkflow(): Boolean
        fun requestModel(round: Int): Reply<Body, Call>
        fun publishAssistant(reply: Reply<Body, Call>)
        fun publishTranscript()
        fun executeTools(reply: Reply<Body, Call>, onReceipt: (Receipt) -> Unit): List<Receipt>
        fun recordReceipt(receipt: Receipt)
        fun attachToolObservations(round: Int, receipts: List<Receipt>)
        fun unanswered(receipt: Receipt): Boolean
        fun fileCheck(receipt: Receipt): RunTurnContinuation.FileCheck?
        fun checkStopped()
        fun guideOnUnchangedFiles()
        fun fail(reason: Failure): Nothing
        fun enforceWorkflowCompletion()
        fun terminalContent(reply: Reply<Body, Call>): String
        fun finish(reply: Reply<Body, Call>, content: String): Result
    }

    fun <Body, Call, Receipt, Result> run(
        initialRound: Int,
        acceptsSteering: Boolean,
        trackFileChecks: Boolean,
        host: Host<Body, Call, Receipt, Result>,
    ): Result {
        val continuation = RunTurnContinuation()
        var round = initialRound
        while (true) {
            host.beforeRound(round)
            continuation.consumeSteering(acceptsSteering, host::consumeSteering)
            val reply = host.requestModel(round)
            round = reply.round

            if (!reply.present && reply.calls.isEmpty()) {
                if (!(acceptsSteering && host.consumeSteering()) && !host.advanceWorkflow()) {
                    host.fail(Failure.WORKFLOW_SETUP_INCOMPLETE)
                }
                round++
                continue
            }

            host.publishAssistant(reply)
            if (reply.calls.isNotEmpty()) {
                // Store the assistant's requested calls before an approval gate or any tool side effect.
                host.publishTranscript()
                val receipts = host.executeTools(reply) { receipt ->
                    host.recordReceipt(receipt)
                    host.publishTranscript()
                }
                host.publishTranscript()
                host.attachToolObservations(round, receipts)
                host.publishTranscript()
                if (receipts.any(host::unanswered)) host.fail(Failure.WORKFLOW_INPUT_UNANSWERED)
                if (trackFileChecks) {
                    when (continuation.afterFileCheckBatch(receipts.map(host::fileCheck), host::checkStopped, host::consumeSteering)) {
                        RunTurnContinuation.ToolBatchProgress.GUIDE -> host.guideOnUnchangedFiles()
                        RunTurnContinuation.ToolBatchProgress.STOP -> host.fail(Failure.FILE_CHECKS_NO_PROGRESS)
                        RunTurnContinuation.ToolBatchProgress.CONTINUE -> Unit
                    }
                }
                round++
                continue
            }

            // Publish a natural assistant reply before checking for any steering or following workflow step.
            host.publishTranscript()
            if (continuation.afterModelReply(
                acceptsSteering, host::consumeSteering, host::advanceWorkflow, host::consumeSteeringOrSeal,
            )) {
                round++
                continue
            }
            host.enforceWorkflowCompletion()
            val content = host.terminalContent(reply)
            host.publishTranscript()
            return host.finish(reply, content)
        }
    }
}
