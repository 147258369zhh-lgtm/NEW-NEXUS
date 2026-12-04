package io.github.mangi.nexo.agent.tool

import org.json.JSONArray
import org.json.JSONObject

/** Tool argument/result protocol and the order of effects for the four self-schedule operations. */
class ScheduleToolHandlers<Kind : Enum<Kind>, Missed : Enum<Missed>>(
    private val host: Host<Kind, Missed>,
    private val parseKind: (String) -> Kind,
    private val parseMissedPolicy: (String) -> Missed,
    private val intervalKind: Kind,
    private val askUser: Missed,
    private val allWeekdays: Int,
) {
    interface Host<Kind, Missed> {
        fun writesAllowed(): Boolean
        suspend fun create(draft: NewSchedule<Kind, Missed>): CreatedSchedule
        suspend fun list(): List<ScheduleRow>
        suspend fun pause(scheduleId: String, paused: Boolean): Boolean
        suspend fun delete(definitionId: String)
        suspend fun refreshNextDeadline()
    }

    data class NewSchedule<Kind, Missed>(
        val title: String,
        val prompt: String,
        val kind: Kind,
        val startAt: Long,
        val intervalMinutes: Long?,
        val localHour: Int,
        val localMinute: Int,
        val weekdaysMask: Int,
        val timeZoneId: String,
        val targetId: String,
        val missedRunPolicy: Missed,
    )

    data class CreatedSchedule(val definitionId: String, val scheduleId: String)

    data class ScheduleRow(
        val scheduleId: String,
        val definitionId: String,
        val title: String,
        val kind: String,
        val paused: Boolean,
        val nextRunAt: Long?,
    )

    class InvalidKind : IllegalArgumentException("kind 无效")

    /** Scope is checked synchronously, before App enters the tool coroutine. */
    fun prepareCreate(args: JSONObject): suspend () -> String {
        require(host.writesAllowed()) { "后台任务不能创建新计划" }
        return { create(args) }
    }

    private suspend fun create(args: JSONObject): String {
        val title = args.optString("title").trim()
        val prompt = args.optString("prompt").trim()
        require(args.optBoolean("confirmed", false)) { "创建定时任务前需要用户明确确认" }
        require(title.isNotBlank() && title.length <= MAX_TITLE_CHARS) { "任务标题无效" }
        require(prompt.isNotBlank() && prompt.length <= MAX_PROMPT_CHARS) { "任务提示词无效" }
        val kind = runCatching { parseKind(args.optString("kind")) }.getOrElse { throw InvalidKind() }
        val startAt = args.optLong("start_at", Long.MIN_VALUE)
        require(startAt > 0L) { "start_at 必须是正的 epoch milliseconds" }
        val zone = args.optString("time_zone_id", "UTC").ifBlank { "UTC" }
        val interval = args.optLong("interval_minutes", 0L).takeIf { it > 0 }
        if (kind == intervalKind) require(interval != null && interval >= 15) { "间隔至少 15 分钟" }
        val ids = host.create(NewSchedule(
            title = title,
            prompt = prompt,
            kind = kind,
            startAt = startAt,
            intervalMinutes = interval,
            localHour = args.optInt("local_hour", 0),
            localMinute = args.optInt("local_minute", 0),
            weekdaysMask = args.optInt("weekdays_mask", allWeekdays),
            timeZoneId = zone,
            targetId = args.optString("target_id", "current").ifBlank { "current" },
            missedRunPolicy = runCatching { parseMissedPolicy(args.optString("missed_run_policy", askUser.name)) }
                .getOrDefault(askUser),
        ))
        host.refreshNextDeadline()
        return JSONObject().put("ok", true).put("definition_id", ids.definitionId).put("schedule_id", ids.scheduleId).toString()
    }

    suspend fun list(): String {
        val schedules = host.list()
        return JSONObject().put("ok", true).put("schedules", JSONArray().also { array -> schedules.forEach { schedule ->
            array.put(JSONObject().put("schedule_id", schedule.scheduleId).put("definition_id", schedule.definitionId)
                .put("title", schedule.title).put("kind", schedule.kind).put("paused", schedule.paused)
                .put("next_run_at", schedule.nextRunAt ?: JSONObject.NULL))
        } }).toString()
    }

    suspend fun pause(args: JSONObject): String {
        require(host.writesAllowed()) { "后台任务不能修改其他任务" }
        val id = args.optString("schedule_id").trim()
        require(id.isNotBlank()) { "schedule_id 不能为空" }
        val changed = host.pause(id, args.optBoolean("paused"))
        host.refreshNextDeadline()
        return JSONObject().put("ok", changed).put("schedule_id", id).toString()
    }

    suspend fun delete(args: JSONObject): String {
        require(host.writesAllowed()) { "后台任务不能删除其他任务" }
        require(args.optBoolean("confirmed", false)) { "删除定时任务前需要用户明确确认" }
        val id = args.optString("definition_id").trim()
        require(id.isNotBlank()) { "definition_id 不能为空" }
        host.delete(id)
        host.refreshNextDeadline()
        return JSONObject().put("ok", true).put("definition_id", id).toString()
    }

    private companion object {
        const val MAX_PROMPT_CHARS = 8_000
        const val MAX_TITLE_CHARS = 80
    }
}
