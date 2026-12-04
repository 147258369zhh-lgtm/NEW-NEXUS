package io.github.zhh_lgtm.nexo.run

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class RunSessionTest {
    private data class Result(val runId: String, val ok: Boolean)

    @Test
    fun attachmentDuringCommitReplaysHistoryThenReceivesThePersistedOutcome() {
        val deliveries = mutableListOf<String>()
        val failed = Result("run", false)
        val session = newSession(
            recordTerminal = { throw IllegalStateException("test ledger failure") },
            beforeTerminalPublish = { deliveries += "released" },
        )
        session.emit("first")
        session.emit("live only")

        assertTrue(session.complete(
            Result("run", true),
            persistResult = { committed ->
                assertEquals(failed, committed)
                assertTrue(session.isCommitting)
                assertFalse(session.emit("late event"))
                assertFalse(session.cancel({ _, _ -> error("Commit already owns the run") }, {}, {}))
                assertTrue(session.attach(
                    { deliveries += it },
                    { deliveries += "result:${it.ok}" },
                    { deliveries += "replay complete" },
                ))
                deliveries += "persisted"
            },
            finish = { deliveries += "finished" },
            stopObserving = { deliveries += "stopped observing" },
        ))

        assertEquals(failed, session.terminalResult)
        assertEquals(
            listOf("first", "replay complete", "persisted", "finished", "stopped observing", "released", "result:false"),
            deliveries,
        )
        assertFalse(session.attach({}, {}, {}))
    }

    @Test
    fun wrongRunCannotConsumeTerminalClaimAndCancellationUsesLastCommittedCheckpoint() {
        val writes = mutableListOf<Pair<List<String>, String?>>()
        val session = newSession(recordCheckpoint = { transcript, context -> writes += transcript to context })
        session.updateTranscript(listOf("user input"))
        session.updateContext("context")

        assertThrows(IllegalArgumentException::class.java) {
            session.complete(Result("another-run", true), {}, {}, {})
        }
        assertFalse(session.isCommitting)
        assertTrue(session.cancel(
            createResult = { transcript, context ->
                assertEquals(listOf("user input"), transcript)
                assertEquals("context", context)
                Result("run", false)
            },
            stop = {},
            finish = {},
        ))
        session.updateTranscript(listOf("late input"))
        assertEquals(listOf(listOf("user input") to null, listOf("user input") to "context"), writes)
        assertEquals(Result("run", false), session.terminalResult)
    }

    private fun newSession(
        recordCheckpoint: (List<String>, String?) -> Unit = { _, _ -> },
        recordTerminal: (Result) -> Unit = {},
        beforeTerminalPublish: (Result) -> Unit = {},
    ): RunSession<String, Result, List<String>, String> = RunSession(
        runId = "run",
        initialTranscript = emptyList(),
        resultRunId = Result::runId,
        projectForReplay = { it },
        replacePreviousWithSameKey = { null },
        mergeAdjacent = { _, _ -> null },
        isLiveOnly = { it == "live only" },
        admitEvent = { true },
        observeEvent = {},
        recordEvent = {},
        recordCheckpoint = recordCheckpoint,
        recordTerminal = recordTerminal,
        terminalRecordFailure = { result, _ -> result.copy(ok = false) },
        beforeTerminalPublish = beforeTerminalPublish,
        afterTerminalPublish = {},
    )
}
