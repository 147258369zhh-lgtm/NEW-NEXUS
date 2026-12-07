package io.github.mangi.nexo.agent.runtime

import io.github.mangi.nexo.config.Prefs
import io.github.mangi.nexo.data.repository.AgentRuntimeLimitsStore
import io.github.zhh_lgtm.nexo.kernel.api.RunBudget
import io.github.zhh_lgtm.nexo.kernel.api.RunSource
import io.github.zhh_lgtm.nexo.kernel.api.intersect

/** Owner controls apply only to new runs; tool permissions and provider limits are independent. */
internal object AgentRunResourceSettings {
    private fun limited(key: String): Boolean {
        val default = Prefs.Keys.BOOLEAN_DEFAULTS.getValue(key)
        return Prefs.localAgentPreferences()?.getBoolean(key, default) ?: default
    }

    fun budgetFor(request: AgentRuntimeWire.RunRequest): RunBudget? {
        if (request.operation != AgentRuntimeWire.OP_CHAT) return null
        val limits = AgentRuntimeLimitsStore.current()
        return when (NexoRunMapper.source(request)) {
            RunSource.CHAT -> if (limits.mainLimitEnabled || limited(Prefs.Keys.AGENT_MAIN_RESOURCE_LIMIT)) {
                val hardDurationMs = limits.mainHardMinutes.takeIf { it > 0 }?.let { it.toLong() * 60_000L }
                RunBudget(
                    softRounds = limits.mainSoftRounds.takeIf { it > 0 },
                    hardRounds = limits.mainHardRounds.takeIf { it > 0 },
                    softDurationMs = hardDurationMs?.let { (it * 3L) / 4L },
                    hardDurationMs = hardDurationMs,
                    softToolCalls = limits.mainSoftTools.takeIf { it > 0 },
                    hardToolCalls = limits.mainHardTools.takeIf { it > 0 },
                )
            } else {
                null
            }
            RunSource.AUTOMATION -> if (limited(Prefs.Keys.AGENT_BACKGROUND_RESOURCE_LIMIT)) null else RunBudget()
            else -> null
        }
    }

    fun childBudget(base: RunBudget): RunBudget {
        if (!limited(Prefs.Keys.AGENT_CHILD_RESOURCE_LIMIT)) return base
        val limits = AgentRuntimeLimitsStore.current()
        return base.intersect(
            RunBudget(
                hardRounds = limits.subagentDefaultMaxRounds.takeIf { it > 0 },
                hardToolCalls = limits.subagentDefaultMaxTools.takeIf { it > 0 },
                hardDurationMs = limits.subagentDefaultTimeoutMinutes.toLong() * 60_000L,
            ),
        )
    }

    fun defaultGoalBudget(): RunBudget {
        val limits = AgentRuntimeLimitsStore.current()
        return RunBudget(
            softRounds = (limits.goalDefaultRounds * 3 / 4).coerceAtLeast(1),
            hardRounds = limits.goalDefaultRounds,
            softToolCalls = (limits.goalDefaultTools * 3 / 4).coerceAtLeast(1),
            hardToolCalls = limits.goalDefaultTools,
            hardDurationMs = limits.mainHardMinutes.takeIf { it > 0 }?.let { it.toLong() * 60_000L },
        )
    }
}
