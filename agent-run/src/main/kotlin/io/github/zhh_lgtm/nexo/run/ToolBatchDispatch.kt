package io.github.zhh_lgtm.nexo.run

/** Selects and orders dispatch within one model turn. The host owns tool execution and receipts. */
object ToolBatchDispatch {
    inline fun <Call, Outcome> execute(
        calls: List<Call>,
        acceptsToolCalls: Boolean,
        nameOf: (Call) -> String,
        decisionTool: String,
        subagentTool: String,
        steeringPending: () -> Boolean,
        noinline isAvailable: (String) -> Boolean,
        noinline slotOf: (String) -> ToolBatchSlot,
        rejectInvalidStop: (Call) -> Outcome,
        deferForDecision: (Call) -> Outcome,
        deferForSteering: (Call) -> Outcome,
        executeOne: (Call) -> Outcome,
        executeSubagents: (List<Call>) -> List<Outcome>,
        executeReaders: (List<Call>) -> List<Outcome>,
    ): List<Outcome> {
        if (!acceptsToolCalls) return calls.map(rejectInvalidStop)

        if (!steeringPending()) {
            val decisionIndex = calls.indexOfFirst { nameOf(it) == decisionTool }
            if (decisionIndex >= 0) {
                // Record every skipped sibling before waiting. Its arguments predate the answer.
                val deferred = buildList {
                    calls.forEachIndexed { index, call -> if (index != decisionIndex) add(deferForDecision(call)) }
                }
                return deferred + executeOne(calls[decisionIndex])
            }
        }

        val names = calls.map(nameOf)
        val outcomes = mutableListOf<Outcome>()
        var index = 0
        while (index < calls.size) {
            // Read the live signal at each boundary so a completed step may yield the tail.
            if (steeringPending()) {
                for (remaining in index until calls.size) outcomes += deferForSteering(calls[remaining])
                break
            }
            if (names[index] == subagentTool && isAvailable(names[index])) {
                val start = index
                while (index < calls.size && names[index] == subagentTool && isAvailable(names[index])) index++
                if (index == start + 1) outcomes += executeOne(calls[start])
                else outcomes += executeSubagents(calls.subList(start, index))
            } else {
                val readers = ToolBatchScheduler.parallelReadRun(names, index, isAvailable, slotOf)
                if (readers == null) {
                    outcomes += executeOne(calls[index])
                    index++
                } else {
                    outcomes += executeReaders(calls.subList(readers.first, readers.last + 1))
                    index = readers.last + 1
                }
            }
        }
        return outcomes
    }
}
