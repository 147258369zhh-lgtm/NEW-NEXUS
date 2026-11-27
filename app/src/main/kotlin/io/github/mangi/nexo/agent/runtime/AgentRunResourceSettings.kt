package io.github.mangi.nexo.agent.runtime

import io.github.mangi.nexo.config.Prefs
import io.github.zhh_lgtm.nexo.kernel.api.RunBudget
import io.github.zhh_lgtm.nexo.kernel.api.RunSource
import io.github.zhh_lgtm.nexo.kernel.api.intersect
import io.github.zhh_lgtm.nexo.run.AgentRunBudgets

/** Owner controls apply only to new runs; tool permissions and provider limits are independent. */
internal object AgentRunResourceSettings {
    private fun limited(key: String): Boolean {
        val default = Prefs.Keys.BOOLEAN_DEFAULTS.getValue(key)
        return Prefs.localAgentPreferences()?.getBoolean(key, default) ?: default
    }

    fun budgetFor(request: AgentRuntimeWire.RunRequest): RunBudget? {
        if (request.operation != AgentRuntimeWire.OP_CHAT) return null
        return when (NexoRunMapper.source(request)) {
            RunSource.CHAT -> if (limited(Prefs.Keys.AGENT_MAIN_RESOURCE_LIMIT))
                AgentRunBudgets.forInteractiveGoal() else null
            RunSource.AUTOMATION -> if (limited(Prefs.Keys.AGENT_BACKGROUND_RESOURCE_LIMIT)) null else RunBudget()
            else -> null
        }
    }

    fun childBudget(base: RunBudget): RunBudget = if (limited(Prefs.Keys.AGENT_CHILD_RESOURCE_LIMIT))
        base.intersect(RunBudget(hardRounds = 32, hardToolCalls = 64, hardDurationMs = 20L * 60_000)) else base
}
