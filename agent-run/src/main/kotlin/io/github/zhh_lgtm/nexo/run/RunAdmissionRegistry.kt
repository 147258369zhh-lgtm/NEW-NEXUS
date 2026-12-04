package io.github.zhh_lgtm.nexo.run

import java.util.concurrent.atomic.AtomicBoolean

/** One in-memory admission fence for active runs, per-conversation edits, and ledger repair. */
class RunAdmissionRegistry<Run>(
    private val capacity: Int,
    private val runIdOf: (Run) -> String,
    private val conversationIdOf: (Run) -> String,
) {
    init { require(capacity > 0) }

    enum class Rejection { GOAL_EDIT_IN_PROGRESS, RUN_ID_CONFLICT, CONVERSATION_BUSY, CAPACITY_REACHED }

    sealed interface Admission<out Run> {
        data class Accepted<Run>(val run: Run, val predecessors: List<Run>) : Admission<Run>
        data class Duplicate<Run>(val run: Run) : Admission<Run>
        data class Rejected(val reason: Rejection) : Admission<Nothing>
    }

    class GoalEditReservation<out Run> internal constructor(val run: Run?, private val release: () -> Unit) : AutoCloseable {
        private val closed = AtomicBoolean(false)
        override fun close() { if (closed.compareAndSet(false, true)) release() }
    }

    private val lock = Any()
    private val runs = linkedMapOf<String, Run>()
    private val goalEdits = mutableSetOf<String>()

    /** The host supplies identity and replacement rules; creation and registration are atomic. */
    fun admit(
        runId: String,
        conversationId: () -> String,
        sameCommand: (Run, String) -> Boolean,
        mayReplace: (List<Run>) -> Boolean,
        onAccepted: (Run, List<Run>) -> Unit,
        create: () -> Run,
    ): Admission<Run> = synchronized(lock) {
        val conversation = conversationId()
        if (conversation in goalEdits) return Admission.Rejected(Rejection.GOAL_EDIT_IN_PROGRESS)
        runs[runId]?.let { existing ->
            return if (sameCommand(existing, conversation)) Admission.Duplicate(existing)
            else Admission.Rejected(Rejection.RUN_ID_CONFLICT)
        }
        val previous = runs.values.filter { conversationIdOf(it) == conversation }
        val replaces = mayReplace(previous)
        if (previous.isNotEmpty() && !replaces) return Admission.Rejected(Rejection.CONVERSATION_BUSY)
        if (runs.size >= capacity) return Admission.Rejected(Rejection.CAPACITY_REACHED)
        val run = create()
        check(runIdOf(run) == runId && conversationIdOf(run) == conversation)
        onAccepted(run, previous)
        runs[runId] = run
        Admission.Accepted(run, previous)
    }

    fun reserveGoalEdit(conversationId: String, mayEdit: (Run) -> Boolean): GoalEditReservation<Run> = synchronized(lock) {
        check(conversationId !in goalEdits) { "GOAL_EDIT_STILL_RUNNING" }
        val active = runs.values.filter { conversationIdOf(it) == conversationId }
        check(active.size <= 1 && active.all(mayEdit)) { "GOAL_EDIT_STILL_RUNNING" }
        goalEdits.add(conversationId)
        GoalEditReservation(active.singleOrNull()) { synchronized(lock) { goalEdits.remove(conversationId) } }
    }

    fun get(runId: String): Run? = synchronized(lock) { runs[runId] }
    fun all(): List<Run> = synchronized(lock) { runs.values.toList() }
    fun contains(run: Run): Boolean = synchronized(lock) { runs[runIdOf(run)] === run }

    /** Finish only the owner that was admitted, and signal completion before releasing the fence. */
    fun finish(runId: String, matches: (Run) -> Boolean, onFinished: (Run) -> Unit): Run? = synchronized(lock) {
        runs[runId]?.takeIf(matches)?.also {
            runs.remove(runId)
            onFinished(it)
        }
    }

    fun reconcile(reconcile: (Set<String>) -> Unit) = synchronized(lock) {
        reconcile(runs.keys.toSet())
    }
}
