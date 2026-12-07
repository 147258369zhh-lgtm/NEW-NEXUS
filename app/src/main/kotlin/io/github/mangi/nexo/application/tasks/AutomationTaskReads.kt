package io.github.mangi.nexo.application.tasks

import android.content.Context
import io.github.mangi.nexo.agent.runtime.AgentBoundaryStore
import io.github.mangi.nexo.agent.skill.SkillRuntime
import io.github.mangi.nexo.fork.projects.ProjectRepository
import io.github.mangi.nexo.fork.tasks.AutomationTrigger
import io.github.mangi.nexo.fork.tasks.AgentTaskAttentionEntity
import io.github.mangi.nexo.fork.tasks.AgentTaskDatabase
import io.github.mangi.nexo.fork.tasks.AgentTaskDefinitionEntity
import io.github.mangi.nexo.fork.tasks.AgentTaskEventEntity
import io.github.mangi.nexo.fork.tasks.AgentTaskRunEntity
import io.github.mangi.nexo.fork.tasks.AgentTaskScheduleEntity
import io.github.mangi.nexo.fork.tasks.AutomationRepository
import io.github.mangi.nexo.fork.tasks.AutomationTriggerEntity
import io.github.mangi.nexo.fork.tasks.TaskExecutionTrace
import io.github.mangi.nexo.fork.tasks.TaskExecutionTraceReport
import io.github.mangi.nexo.fork.tasks.TaskWakeupLadder
import io.github.mangi.nexo.fork.tasks.TaskWakeupPlan
import kotlinx.coroutines.flow.Flow

/** Read streams for the automation center and run details, kept independent of Compose. */
internal object AutomationTaskReads {
    data class Center(
        val definitions: Flow<List<AgentTaskDefinitionEntity>>,
        val recentRuns: Flow<List<AgentTaskRunEntity>>,
        val latestRuns: Flow<List<AgentTaskRunEntity>>,
        val attentionRuns: Flow<List<AgentTaskRunEntity>>,
        val openAttention: Flow<List<AgentTaskAttentionEntity>>,
        val reviewRuns: Flow<List<AgentTaskRunEntity>>,
        val schedules: Flow<List<AgentTaskScheduleEntity>>,
        val triggers: Flow<List<AutomationTriggerEntity>>,
    )

    data class History(val run: Flow<AgentTaskRunEntity?>, val events: Flow<List<AgentTaskEventEntity>>)

    data class Editor(val definitions: List<AgentTaskDefinitionEntity>, val schedule: AgentTaskScheduleEntity?,
        val events: List<AutomationTriggerEntity>)
    data class SkillOption(val id: String, val name: String)
    data class MemoryOption(val type: String, val id: String, val title: String)

    suspend fun editor(context: Context, sourceId: String?, excludedId: String?): Editor {
        val database = AgentTaskDatabase.get(context)
        val dao = database.agentTaskDao()
        return Editor(
            dao.definitionsNow().filter { it.id != excludedId },
            sourceId?.let { id -> dao.schedulesNow().firstOrNull { it.definitionId == id } },
            sourceId?.let { id -> database.triggerDao().forDefinition(id).filter { it.enabled && it.type != AutomationTrigger.STATE.name } }.orEmpty(),
        )
    }

    suspend fun memoryOptions(context: Context): List<MemoryOption> =
        ProjectRepository.fileSubjectOptions(context).map { MemoryOption(it.type, it.id, it.title) }

    fun enabledSkills(context: Context): List<SkillOption> = SkillRuntime.createIndexService(context).listInstalledSkills()
        .filter { it.enabled }.map { SkillOption(it.id, it.name) }

    val toolGroups: Map<String, List<String>> get() = AgentBoundaryStore.groups

    fun center(context: Context): Center {
        val database = AgentTaskDatabase.get(context)
        val dao = database.agentTaskDao()
        return Center(
            definitions = dao.observeDefinitions(),
            recentRuns = dao.observeRecentRuns(),
            latestRuns = dao.observeLatestRuns(),
            attentionRuns = dao.observeAttentionRuns(),
            openAttention = dao.observeOpenAttention(),
            reviewRuns = dao.observeReviewRuns(),
            schedules = dao.observeSchedules(),
            triggers = database.triggerDao().observe(),
        )
    }

    fun history(context: Context, runId: String): History {
        val dao = AgentTaskDatabase.get(context).agentTaskDao()
        return History(dao.runFlow(runId), dao.observeEvents(runId))
    }

    suspend fun savedOutput(context: Context, runId: String): String? =
        AutomationRepository(AgentTaskDatabase.get(context)).savedOutput(context, runId)

    suspend fun executionTrace(context: Context, runId: String): TaskExecutionTraceReport? =
        TaskExecutionTrace.build(context, runId)

    fun currentWakeupPlan(context: Context): TaskWakeupPlan =
        TaskWakeupLadder.lastPlan() ?: TaskWakeupLadder.resolve(context)

    suspend fun definitionsNow(context: Context): List<AgentTaskDefinitionEntity> =
        AgentTaskDatabase.get(context).agentTaskDao().definitionsNow()
}
