package io.github.mangi.nexo.agent.skill

import io.github.mangi.nexo.agent.runtime.AgentEvent

/** A stopped/network-failed task is not evidence that a skill's steps are defective. */
internal object SkillRunQuality {
    private val attributableFailures = setOf("INVALID_ARGUMENT", "NOT_REGULAR_FILE")

    fun outcome(completed: Boolean, interrupted: Boolean, events: List<AgentEvent>): Boolean? {
        if (interrupted) return null
        val finished = events.filterIsInstance<AgentEvent.ToolFinished>()
        if (finished.any { it.effectUnknown || it.success == null }) return null
        if (completed) return true
        // A tool failure is not the same as a Skill regression. Count only a final,
        // deterministic misuse signal, never a denial, network error or missing outcome.
        val last = finished.lastOrNull() ?: return null
        return false.takeIf { last.success == false && last.failureCode in attributableFailures }
    }
}
