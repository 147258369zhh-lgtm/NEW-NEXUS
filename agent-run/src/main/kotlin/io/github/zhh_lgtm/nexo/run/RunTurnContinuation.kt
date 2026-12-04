package io.github.zhh_lgtm.nexo.run

/** Decides whether a settled turn keeps running. The host owns the transcript and commits its final outcome. */
class RunTurnContinuation {
    data class FileCheck(val argumentIdentity: String, val path: String, val revision: String)

    enum class ToolBatchProgress { CONTINUE, GUIDE, STOP }

    private var previousChecks = emptyList<FileCheck>()
    private var unchangedCount = 0

    fun consumeSteering(acceptsSteering: Boolean, consume: () -> Boolean): Boolean {
        if (!acceptsSteering || !consume()) return false
        resetProgress()
        return true
    }

    /** User steering precedes a workflow step; only then can the host seal the steering queue. */
    fun afterModelReply(
        acceptsSteering: Boolean,
        consumePending: () -> Boolean,
        advanceWorkflow: () -> Boolean,
        consumeOrSeal: () -> Boolean,
    ): Boolean = consumeSteering(acceptsSteering, consumePending) ||
        advanceWorkflow() || consumeSteering(acceptsSteering, consumeOrSeal)

    /** A missing comparable receipt represents a failed check or another tool, and resets the streak. */
    fun afterFileCheckBatch(
        receipts: List<FileCheck?>,
        beforeStop: () -> Unit,
        consumePending: () -> Boolean,
    ): ToolBatchProgress {
        val checks = receipts.filterNotNull()
        if (checks.isEmpty() || checks.size != receipts.size) {
            resetProgress()
            return ToolBatchProgress.CONTINUE
        }
        unchangedCount = if (checks == previousChecks) unchangedCount + 1 else 1
        previousChecks = checks
        return when (unchangedCount) {
            4 -> ToolBatchProgress.GUIDE
            6 -> {
                beforeStop()
                if (consumeSteering(true, consumePending)) ToolBatchProgress.CONTINUE else ToolBatchProgress.STOP
            }
            else -> ToolBatchProgress.CONTINUE
        }
    }

    private fun resetProgress() {
        previousChecks = emptyList()
        unchangedCount = 0
    }
}
