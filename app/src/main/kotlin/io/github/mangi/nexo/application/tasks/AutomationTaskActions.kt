package io.github.mangi.nexo.application.tasks

import android.content.Context
import io.github.mangi.nexo.fork.tasks.AgentScheduleRule
import io.github.mangi.nexo.fork.tasks.AgentTaskDatabase
import io.github.mangi.nexo.fork.tasks.AgentTaskDefinitionEntity
import io.github.mangi.nexo.fork.tasks.AgentTaskRepository
import io.github.mangi.nexo.fork.tasks.AgentTaskRunKind
import io.github.mangi.nexo.fork.tasks.AgentTaskWorkScheduler
import io.github.mangi.nexo.fork.tasks.AutomationRepository
import io.github.mangi.nexo.fork.tasks.AutomationSpec
import io.github.mangi.nexo.fork.tasks.AutomationTriggerEntity
import io.github.mangi.nexo.fork.tasks.MissedRunPolicy
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal object AutomationTaskActions {
    suspend fun save(context: Context, existing: AgentTaskDefinitionEntity?, title: String, prompt: String, spec: AutomationSpec,
        trigger: AutomationTriggerEntity?, schedule: AgentScheduleRule?, kind: AgentTaskRunKind, target: String, missed: MissedRunPolicy,
        additionalTriggers: List<AutomationTriggerEntity> = emptyList()) =
        withContext(Dispatchers.IO) {
            val id = repository(context).save(existing, title, prompt, spec, trigger, schedule, kind, target, missed, additionalTriggers = additionalTriggers)
            AgentTaskWorkScheduler.refreshNextDeadline(context)
            AgentTaskWorkScheduler.checkNow(context)
            id
        }

    suspend fun setEnabled(context: Context, id: String, enabled: Boolean) = withContext(Dispatchers.IO) {
        repository(context).setEnabled(id, enabled)
        AgentTaskWorkScheduler.refreshNextDeadline(context)
    }

    suspend fun runNow(context: Context, id: String) = withContext(Dispatchers.IO) {
        val dao = AgentTaskDatabase.get(context).agentTaskDao()
        val runId = checkNotNull(AgentTaskRepository(dao).runNow(id)) { "任务已暂停或已有运行" }
        AgentTaskWorkScheduler.dispatchReady(context, "manual-$runId")
    }

    fun dispatchMissed(context: Context, runId: String) =
        AgentTaskWorkScheduler.dispatchReady(context, "missed-$runId")

    suspend fun delete(context: Context, id: String) = withContext(Dispatchers.IO) {
        repository(context).delete(id)
        AgentTaskWorkScheduler.refreshNextDeadline(context)
    }

    private fun repository(context: Context) = AutomationRepository(AgentTaskDatabase.get(context))
}
