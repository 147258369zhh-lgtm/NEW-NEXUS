package io.github.zhh_lgtm.nexo.run

import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/** Serializes a single run's checkpoint, live event delivery, reconnect replay, and terminal claim. */
class RunSession<Event : Any, Result : Any, Transcript : Any, ContextSnapshot : Any>(
    private val runId: String,
    initialTranscript: Transcript,
    private val resultRunId: (Result) -> String,
    private val projectForReplay: (Event) -> Event?,
    private val replacePreviousWithSameKey: (Event) -> Pair<Int, String>?,
    private val mergeAdjacent: (previous: Event, next: Event) -> Event?,
    private val isLiveOnly: (Event) -> Boolean,
    private val admitEvent: (Event) -> Boolean,
    private val observeEvent: (Event) -> Unit,
    private val recordEvent: (Event) -> Unit,
    private val recordCheckpoint: (Transcript, ContextSnapshot?) -> Unit,
    private val recordTerminal: (Result) -> Unit,
    private val terminalRecordFailure: (Result, Throwable) -> Result,
    private val beforeTerminalPublish: (Result) -> Unit,
    private val afterTerminalPublish: () -> Unit,
    initialEventSink: ((Event) -> Unit)? = null,
    initialResultSink: ((Result) -> Unit)? = null,
) {
    private enum class State { RUNNING, COMMITTING, TERMINAL }

    private data class Subscriber<Event, Result>(
        val eventSink: (Event) -> Unit,
        val resultSink: (Result) -> Unit,
    )

    private val lock = ReentrantLock()
    private var state = State.RUNNING
    @Volatile private var stateSnapshot = State.RUNNING
    private var latestTranscript = initialTranscript
    private var latestContext: ContextSnapshot? = null
    private val replayEvents = mutableListOf<Event>()
    private val subscribers = mutableListOf<Subscriber<Event, Result>>()

    init {
        if (initialEventSink != null || initialResultSink != null) {
            subscribers += Subscriber(initialEventSink ?: {}, initialResultSink ?: {})
        }
    }

    @Volatile var terminalResult: Result? = null
        private set

    @Volatile var isTerminalFlag: Boolean = false
        private set

    val transcript: Transcript get() = lock.withLock { latestTranscript }
    val contextSnapshot: ContextSnapshot? get() = lock.withLock { latestContext }
    val isTerminal: Boolean get() = isTerminalFlag
    val isCommitting: Boolean get() = stateSnapshot == State.COMMITTING

    private fun setStateLocked(next: State) {
        state = next
        stateSnapshot = next
        if (next == State.TERMINAL) isTerminalFlag = true
    }

    fun updateTranscript(transcript: Transcript) = lock.withLock {
        if (state == State.RUNNING) {
            recordCheckpoint(transcript, latestContext)
            latestTranscript = transcript
        }
    }

    fun updateContext(snapshot: ContextSnapshot) = lock.withLock {
        if (state == State.RUNNING) {
            recordCheckpoint(latestTranscript, snapshot)
            latestContext = snapshot
        }
    }

    fun beforeExecution(recordStart: () -> Unit) = lock.withLock {
        check(state == State.RUNNING) { "RUN_NOT_EXECUTABLE" }
        recordStart()
    }

    fun prepareInput(recordInput: () -> Unit) = lock.withLock {
        check(state == State.RUNNING)
        recordInput()
    }

    fun emit(event: Event): Boolean = lock.withLock {
        if (state != State.RUNNING) return false
        if (isLiveOnly(event)) {
            subscribers.forEach { it.eventSink(event) }
        } else {
            if (!admitEvent(event)) return false
            deliver(event)
        }
        true
    }

    /** Replay, acknowledgement, and registration share the live delivery lock. */
    fun attach(eventSink: (Event) -> Unit, resultSink: (Result) -> Unit, onReplayComplete: () -> Unit): Boolean = lock.withLock {
        if (state == State.TERMINAL) return false
        replayEvents.forEach(eventSink)
        onReplayComplete()
        subscribers += Subscriber(eventSink, resultSink)
        true
    }

    fun steer(admit: () -> Boolean): Boolean = lock.withLock { state == State.RUNNING && admit() }

    fun <T : Event> steer(existing: () -> T?, admit: () -> Boolean, createEvent: () -> T): T? = lock.withLock {
        existing()?.let { return it }
        if (state != State.RUNNING || !admit()) return null
        createEvent().also(::deliver)
    }

    private fun deliver(event: Event) {
        observeEvent(event)
        projectForReplay(event)?.let(::appendReplay)
        recordEvent(event)
        subscribers.forEach { it.eventSink(event) }
    }

    private fun appendReplay(event: Event) {
        val key = replacePreviousWithSameKey(event)
        if (key != null) {
            val previousIndex = replayEvents.indexOfLast { replacePreviousWithSameKey(it) == key }
            if (previousIndex < 0) replayEvents += event else replayEvents[previousIndex] = event
            return
        }
        val merged = replayEvents.lastOrNull()?.let { mergeAdjacent(it, event) }
        if (merged == null) replayEvents += event else replayEvents[replayEvents.lastIndex] = merged
    }

    /** Claim completion before the ledger and outbox writes so cancellation cannot publish a competing outcome. */
    fun complete(
        result: Result,
        persistResult: (Result) -> Unit,
        finish: (Result) -> Unit,
        stopObserving: () -> Unit,
    ): Boolean {
        lock.withLock {
            if (state != State.RUNNING) return false
            require(resultRunId(result) == runId) { "Result runId does not match the active session" }
            setStateLocked(State.COMMITTING)
        }
        val ledgerFailure = runCatching { recordTerminal(result) }.exceptionOrNull()
        val published = if (ledgerFailure == null) result else terminalRecordFailure(result, ledgerFailure)
        val persistFailure = runCatching { persistResult(published) }.exceptionOrNull()
        lock.withLock {
            setStateLocked(State.TERMINAL)
            terminalResult = published
            finish(published)
        }
        stopObserving()
        publishTerminal(published)
        persistFailure?.let { throw it }
        return true
    }

    /** Coroutine-native completion supporting suspend outbox/checkpoint persistence outside the lock. */
    suspend fun completeSuspend(
        result: Result,
        persistResult: suspend (Result) -> Unit,
        finish: (Result) -> Unit,
        stopObserving: () -> Unit,
    ): Boolean {
        lock.withLock {
            if (state != State.RUNNING) return false
            require(resultRunId(result) == runId) { "Result runId does not match the active session" }
            setStateLocked(State.COMMITTING)
        }
        val ledgerFailure = runCatching { recordTerminal(result) }.exceptionOrNull()
        val published = if (ledgerFailure == null) result else terminalRecordFailure(result, ledgerFailure)
        val persistFailure = runCatching { persistResult(published) }.exceptionOrNull()
        lock.withLock {
            setStateLocked(State.TERMINAL)
            terminalResult = published
            finish(published)
        }
        stopObserving()
        publishTerminal(published)
        persistFailure?.let { throw it }
        return true
    }

    /**
     * Suspends the active in-memory session cleanly for durable `WAITING_FOR_APPROVAL` without
     * recording a terminal failure in the ledger. Subscribers receive the suspended result and
     * the execution coroutine exits with zero threads held.
     */
    suspend fun suspendForApproval(
        suspendedResult: Result,
        recordSuspension: (Transcript, ContextSnapshot?) -> Unit,
        beforePublish: suspend (Result) -> Unit,
        stopObserving: () -> Unit,
    ): Boolean {
        val snapshot = lock.withLock {
            if (state != State.RUNNING) return false
            setStateLocked(State.COMMITTING)
            latestTranscript to latestContext
        }
        recordSuspension(snapshot.first, snapshot.second)
        runCatching { beforePublish(suspendedResult) }
        lock.withLock {
            setStateLocked(State.TERMINAL)
            terminalResult = suspendedResult
        }
        stopObserving()
        publishTerminal(suspendedResult)
        return true
    }

    fun cancel(
        createResult: (Transcript, ContextSnapshot?) -> Result,
        stop: () -> Unit,
        finish: () -> Unit,
    ): Boolean {
        val result = lock.withLock {
            if (state != State.RUNNING) return false
            setStateLocked(State.TERMINAL)
            createResult(latestTranscript, latestContext)
        }
        stop()
        terminalResult = result
        finish()
        runCatching { recordTerminal(result) }
        publishTerminal(result)
        return true
    }

    private fun publishTerminal(result: Result) {
        beforeTerminalPublish(result)
        lock.withLock {
            subscribers.forEach { it.resultSink(result) }
            subscribers.clear()
            replayEvents.clear()
            afterTerminalPublish()
        }
    }
}
