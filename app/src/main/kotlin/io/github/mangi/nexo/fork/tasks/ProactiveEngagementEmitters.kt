package io.github.mangi.nexo.fork.tasks

import android.content.Context
import io.github.mangi.nexo.agent.memory.MemoryAutomationSettingsStore
import io.github.mangi.nexo.storage.NexoAutomationDatabase
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

internal data class CommitmentItem(
    val id: String,
    val title: String,
    val dueAtMs: Long,
    val overdue: Boolean,
)

internal data class StatusAlertItem(
    val runId: String,
    val taskTitle: String,
    val status: String,
    val summary: String,
    val updatedAtMs: Long,
)

internal interface ProactiveEngagementDataSource {
    suspend fun dueOrOverdueCommitments(nowMs: Long): List<CommitmentItem>
    suspend fun recentFailedOrWaitingRuns(nowMs: Long, lookbackMs: Long): List<StatusAlertItem>
    fun lastUserActivityMs(): Long
}

internal class DefaultProactiveEngagementDataSource(context: Context) : ProactiveEngagementDataSource {
    private val appContext = context.applicationContext ?: context

    override suspend fun dueOrOverdueCommitments(nowMs: Long): List<CommitmentItem> = withContext(Dispatchers.IO) {
        runCatching {
            val dao = NexoAutomationDatabase.get(appContext).agentTaskDao()
            val defs = dao.definitionsNow().filter { it.enabled }.associateBy { it.id }
            val schedules = dao.schedulesNow().filter { !it.paused && it.nextRunAt != null }
            val out = mutableListOf<CommitmentItem>()
            for (sched in schedules) {
                val def = defs[sched.definitionId] ?: continue
                if (def.title.startsWith("习惯提醒") || def.runKind == AgentTaskRunKind.MAINTENANCE) continue
                val nextAt = sched.nextRunAt ?: continue
                val isReminderLike = def.title.contains("提醒") || def.title.contains("待办") || def.title.contains("承诺") ||
                    sched.kind == AgentScheduleKind.ONCE
                if (!isReminderLike) continue
                val overdue = nextAt <= nowMs && nowMs - nextAt <= OVERDUE_LOOKBACK_MS
                val upcoming = nextAt > nowMs && nextAt - nowMs <= UPCOMING_WINDOW_MS
                if (overdue || upcoming) {
                    out += CommitmentItem(
                        id = "${def.id}:$nextAt",
                        title = def.title.trim().ifBlank { "待办提醒" },
                        dueAtMs = nextAt,
                        overdue = overdue,
                    )
                }
            }
            out.sortedBy { it.dueAtMs }.take(5)
        }.getOrDefault(emptyList())
    }

    override suspend fun recentFailedOrWaitingRuns(nowMs: Long, lookbackMs: Long): List<StatusAlertItem> =
        withContext(Dispatchers.IO) {
            runCatching {
                val dao = NexoAutomationDatabase.get(appContext).agentTaskDao()
                val defs = dao.definitionsNow().associateBy { it.id }
                val cutoff = nowMs - lookbackMs
                val alerts = mutableListOf<StatusAlertItem>()

                for (def in defs.values) {
                    val recentRuns = dao.runsForDefinition(def.id)
                        .filter { it.updatedAt >= cutoff && it.state.name in ALERT_RUN_STATUSES }
                    for (run in recentRuns.takeLast(2)) {
                        alerts += StatusAlertItem(
                            runId = run.id,
                            taskTitle = def.title.trim().ifBlank { "后台任务" },
                            status = run.state.name,
                            summary = run.errorMessage.orEmpty().trim().ifBlank { run.errorCode.orEmpty().trim() },
                            updatedAtMs = run.updatedAt,
                        )
                    }
                }

                dao.openAttention()
                    .filter { it.createdAt >= cutoff }
                    .forEach { attn ->
                        val title = attn.title.trim().ifBlank { "后台任务" }
                        alerts += StatusAlertItem(
                            runId = attn.runId.ifBlank { "attn:${attn.id}" },
                            taskTitle = title,
                            status = "WAITING_ATTENTION",
                            summary = attn.body.trim(),
                            updatedAtMs = attn.createdAt,
                        )
                    }

                alerts.distinctBy { it.runId }.sortedByDescending { it.updatedAtMs }.take(5)
            }.getOrDefault(emptyList())
        }

    override fun lastUserActivityMs(): Long = runCatching {
        MemoryAutomationSettingsStore.lastActivity(appContext)
    }.getOrDefault(0L)

    companion object {
        const val UPCOMING_WINDOW_MS = 6L * 60L * 60L * 1_000L
        const val OVERDUE_LOOKBACK_MS = 24L * 60L * 60L * 1_000L
        private val ALERT_RUN_STATUSES = setOf("FAILED", "WAITING_APPROVAL", "WAITING_ATTENTION")
    }
}

/**
 * Deterministic proactive engagement emitters:
 * 1. Commitment / reminder follow-up (`commitmentFollowUpEnabled`)
 * 2. Background automation status alerts (`statusAlertEnabled`)
 * 3. Opt-in gentle conversational check-in (`proactiveCheckInEnabled`, default OFF)
 */
internal class ProactiveEngagementEmitters(
    private val context: Context,
    private val repository: ProactiveProposalRepository = ProactiveProposalRepository.forContext(context),
    private val dataSource: ProactiveEngagementDataSource = DefaultProactiveEngagementDataSource(context),
    private val clock: () -> Long = System::currentTimeMillis,
    private val zoneId: () -> ZoneId = ZoneId::systemDefault,
) {
    private val appContext = context.applicationContext ?: context
    private val prefs = AttentionGovernancePrefs(appContext)

    suspend fun scanCommitmentFollowUps(nowMs: Long = clock()): List<ProactiveProposalEntity> {
        val settings = repository.governanceEngine().settings()
        if (!settings.enabled || !settings.commitmentFollowUpEnabled) return emptyList()
        val dayIso = Instant.ofEpochMilli(nowMs).atZone(zoneId()).toLocalDate().toString()
        val items = runCatching { dataSource.dueOrOverdueCommitments(nowMs) }.getOrDefault(emptyList())
        val emitted = mutableListOf<ProactiveProposalEntity>()
        for (item in items) {
            val statusLabel = if (item.overdue) "已到期 · 待跟进" else "即将到期 · 可提前处理"
            val payload = JSONObject()
                .put("commitmentId", item.id)
                .put("title", item.title)
                .put("dueAtMs", item.dueAtMs)
                .put("overdue", item.overdue)
                .toString()
            val draft = ProactiveProposalDraft(
                dedupKey = "commitment:${item.id}:$dayIso",
                category = ProactiveProposalCategory.COMMITMENT,
                urgency = if (item.overdue) ProactiveProposalUrgency.HIGH else ProactiveProposalUrgency.NORMAL,
                title = "待办跟进 · ${item.title.take(12)}",
                shortSummary = statusLabel.take(12),
                actionType = ProactiveProposalRepository.ACTION_COMMITMENT_FOLLOW_UP,
                actionPayloadJson = payload,
                ttlMs = 24L * 60L * 60L * 1_000L,
                cooldownMs = 6L * 60L * 60L * 1_000L,
            )
            repository.submit(draft).proposal?.let(emitted::add)
        }
        return emitted
    }

    suspend fun scanStatusAlerts(nowMs: Long = clock()): List<ProactiveProposalEntity> {
        val settings = repository.governanceEngine().settings()
        if (!settings.enabled || !settings.statusAlertEnabled) return emptyList()
        val items = runCatching { dataSource.recentFailedOrWaitingRuns(nowMs, STATUS_ALERT_LOOKBACK_MS) }
            .getOrDefault(emptyList())
        val emitted = mutableListOf<ProactiveProposalEntity>()
        for (item in items) {
            val shortLabel = when {
                item.status.contains("WAIT", ignoreCase = true) -> "等待处理 · 点击查看"
                else -> "执行失败 · 点击重试"
            }
            val payload = JSONObject()
                .put("runId", item.runId)
                .put("taskTitle", item.taskTitle)
                .put("status", item.status)
                .put("summary", item.summary.take(200))
                .toString()
            val draft = ProactiveProposalDraft(
                dedupKey = "status_alert:${item.runId}",
                category = ProactiveProposalCategory.STATUS_ALERT,
                urgency = ProactiveProposalUrgency.HIGH,
                title = "任务异常 · ${item.taskTitle.take(12)}",
                shortSummary = shortLabel.take(12),
                actionType = ProactiveProposalRepository.ACTION_STATUS_ALERT,
                actionPayloadJson = payload,
                ttlMs = 12L * 60L * 60L * 1_000L,
                cooldownMs = 12L * 60L * 60L * 1_000L,
            )
            repository.submit(draft).proposal?.let(emitted::add)
        }
        return emitted
    }

    suspend fun emitCheckInIfEligible(nowMs: Long = clock()): ProactiveProposalEntity? {
        val governance = repository.governanceEngine()
        val settings = governance.settings()
        if (!settings.enabled || !settings.proactiveCheckInEnabled) return null
        if (governance.isQuietHours(nowMs)) return null

        val lastCheckIn = prefs.lastCheckInAt()
        if (lastCheckIn > 0L && nowMs - lastCheckIn in 0L until CHECK_IN_INTERVAL_MS) return null
        val lastChat = runCatching { dataSource.lastUserActivityMs() }.getOrDefault(0L)
        if (lastChat > 0L && nowMs - lastChat in 0L until CHECK_IN_INTERVAL_MS) return null

        val dayIso = Instant.ofEpochMilli(nowMs).atZone(zoneId()).toLocalDate().toString()
        val payload = JSONObject()
            .put("date", dayIso)
            .put("prompt", "帮我一起梳理一下今天的重点安排，或者随便聊聊近况。")
            .toString()
        val draft = ProactiveProposalDraft(
            dedupKey = "checkin:$dayIso",
            category = ProactiveProposalCategory.CHECK_IN,
            urgency = ProactiveProposalUrgency.NORMAL,
            title = "今日轻聊 · 聊聊近况",
            shortSummary = "梳理今日重点或聊聊",
            actionType = ProactiveProposalRepository.ACTION_PROACTIVE_CHECK_IN,
            actionPayloadJson = payload,
            ttlMs = 16L * 60L * 60L * 1_000L,
            cooldownMs = CHECK_IN_INTERVAL_MS,
        )
        val result = repository.submit(draft, allowHeadsUpNotification = false)
        if (result.proposal != null) {
            prefs.markCheckInAt(nowMs)
        }
        return result.proposal
    }

    companion object {
        const val STATUS_ALERT_LOOKBACK_MS = 12L * 60L * 60L * 1_000L
        const val CHECK_IN_INTERVAL_MS = 18L * 60L * 60L * 1_000L
    }
}
