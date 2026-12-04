package io.github.mangi.nexo.agent.tool

import android.content.Context
import io.github.mangi.nexo.fork.tasks.AgentScheduleKind
import io.github.mangi.nexo.fork.tasks.AgentScheduleRule
import io.github.mangi.nexo.fork.tasks.AgentTaskDatabase
import io.github.mangi.nexo.fork.tasks.AgentTaskDraft
import io.github.mangi.nexo.fork.tasks.AgentTaskRepository
import io.github.mangi.nexo.fork.tasks.AgentTaskRunKind
import io.github.mangi.nexo.fork.tasks.MissedRunPolicy
import io.github.mangi.nexo.fork.tasks.AgentTaskWorkScheduler

/** Binds schedule tools to the existing local task database and worker scheduler. */
internal fun agentScheduleToolHandlers(context: Context, automationWritesAllowed: () -> Boolean):
    ScheduleToolHandlers<AgentScheduleKind, MissedRunPolicy> = ScheduleToolHandlers(
        host = object : ScheduleToolHandlers.Host<AgentScheduleKind, MissedRunPolicy> {
            override fun writesAllowed() = automationWritesAllowed()

            private fun repository() = AgentTaskRepository(AgentTaskDatabase.get(context).agentTaskDao())

            override suspend fun create(draft: ScheduleToolHandlers.NewSchedule<AgentScheduleKind, MissedRunPolicy>): ScheduleToolHandlers.CreatedSchedule {
                val task = AgentTaskDraft(
                    title = draft.title,
                    runKind = AgentTaskRunKind.CHAT,
                    targetId = draft.targetId,
                    promptTemplate = draft.prompt,
                    schedule = AgentScheduleRule(
                        kind = draft.kind,
                        startAt = draft.startAt,
                        intervalMinutes = draft.intervalMinutes,
                        localHour = draft.localHour,
                        localMinute = draft.localMinute,
                        weekdaysMask = draft.weekdaysMask,
                        timeZoneId = draft.timeZoneId,
                    ),
                    missedRunPolicy = draft.missedRunPolicy,
                )
                val ids = repository().create(task)
                return ScheduleToolHandlers.CreatedSchedule(ids.definitionId, ids.scheduleId)
            }

            override suspend fun list(): List<ScheduleToolHandlers.ScheduleRow> {
                val dao = AgentTaskDatabase.get(context).agentTaskDao()
                val schedules = dao.schedulesNow()
                val definitions = dao.definitionsNow().associateBy { it.id }
                return schedules.map { schedule -> ScheduleToolHandlers.ScheduleRow(
                    schedule.id, schedule.definitionId, definitions[schedule.definitionId]?.title.orEmpty(),
                    schedule.kind.name, schedule.paused, schedule.nextRunAt,
                ) }
            }

            override suspend fun pause(scheduleId: String, paused: Boolean) = repository().setPaused(scheduleId, paused)
            override suspend fun delete(definitionId: String) = repository().delete(definitionId)
            override suspend fun refreshNextDeadline() = AgentTaskWorkScheduler.refreshNextDeadline(context)
        },
        parseKind = AgentScheduleKind::valueOf,
        parseMissedPolicy = MissedRunPolicy::valueOf,
        intervalKind = AgentScheduleKind.INTERVAL,
        askUser = MissedRunPolicy.ASK_USER,
        allWeekdays = AgentScheduleRule.WEEKDAY_ALL,
    )
