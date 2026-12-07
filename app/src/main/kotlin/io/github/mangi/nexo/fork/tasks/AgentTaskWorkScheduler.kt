package io.github.mangi.nexo.fork.tasks

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.PowerManager
import androidx.work.BackoffPolicy
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Operation
import androidx.work.OutOfQuotaPolicy
import androidx.work.workDataOf
import io.github.mangi.nexo.core.AndroidAgentLogger
import io.github.mangi.nexo.core.safeLogType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit
import kotlin.math.max

/** Keeps a durable, updateable wake-up loop in WorkManager. */
internal object AgentTaskWorkScheduler {
    private const val PERIODIC_WORK_NAME = "nexo_agent_task_tick"
    private const val CHECK_NOW_WORK_NAME = "nexo_agent_task_check_now"
    private const val NEXT_DEADLINE_WORK_NAME = "nexo_agent_task_next_deadline"
    private const val ALARM_DISPATCH_WORK_NAME = "nexo_agent_task_alarm_dispatch"
    private const val DEADLINE_TAG = "nexo_task_deadline_at:"
    private const val RECHECK_DELAY_MS = 15_000L
    private const val ALARM_WAKELOCK_TIMEOUT_MS = 30_000L
    private val deadlineLock = Mutex()

    fun ensureScheduled(context: Context) {
        val request = PeriodicWorkRequestBuilder<AgentTaskWorker>(15, TimeUnit.MINUTES)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.MINUTES)
            .build()
        WorkManager.getInstance(context.applicationContext).enqueueUniquePeriodicWork(
            PERIODIC_WORK_NAME,
            ExistingPeriodicWorkPolicy.UPDATE,
            request,
        )
    }

    fun checkNow(context: Context): androidx.work.Operation {
        val request = OneTimeWorkRequestBuilder<AgentTaskWorker>()
            .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.MINUTES)
            .build()
        return WorkManager.getInstance(context.applicationContext).enqueueUniqueWork(
            CHECK_NOW_WORK_NAME,
            ExistingWorkPolicy.APPEND_OR_REPLACE,
            request,
        )
    }

    /** A durable nudge with no dependency on an already running check-now chain. The
     * database claim, not WorkManager order, enforces the user-selected concurrency limit. */
    fun dispatchReady(context: Context, key: String): Operation = WorkManager.getInstance(context.applicationContext)
        .enqueueUniqueWork("nexo_agent_task_ready:$key", ExistingWorkPolicy.KEEP,
            OneTimeWorkRequestBuilder<AgentTaskWorker>()
                .setInputData(workDataOf(AgentTaskWorker.READY_DISPATCH to true))
                .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 20, TimeUnit.SECONDS)
                .addTag("nexo_task_ready_dispatch")
                .build())

    /** Arm one OS alarm where granted, with a durable WorkManager fallback. */
    suspend fun refreshNextDeadline(context: Context): Unit = deadlineLock.withLock {
        val db = AgentTaskDatabase.get(context)
        val dao = db.agentTaskDao()
        val now = System.currentTimeMillis()
        val nextMatchCheck = db.triggerDao().latestPendingMatch(now - AutomationTriggers.MATCH_WINDOW, now)?.let { at ->
            minOf((now / 60_000 + 1) * 60_000, at + AutomationTriggers.MATCH_WINDOW + 1)
        }
        val queuedAt = if (dao.executingCount() < AgentTaskSchedulerSettings.maxConcurrentRuns(context)) dao.earliestQueuedAt() else null
        val nextCalendarAt = dao.earliestNextRunAt()
        // A stalled WorkManager query must not prevent the independent OS alarm / wakeup ladder from being armed.
        TaskWakeupLadder.armWakeup(context, nextCalendarAt?.takeIf { it > now })
        // Stable overdue marker: repeated refreshes must not postpone the same repair work.
        val missingLeaseAt = 0L.takeIf { dao.hasUnleasedExecutions() }
        val nextRunAt = listOfNotNull(nextCalendarAt, queuedAt, dao.earliestLeaseExpiry(), nextMatchCheck, missingLeaseAt).minOrNull()
        val manager = WorkManager.getInstance(context.applicationContext)
        val current = withContext(Dispatchers.IO) {
            manager.getWorkInfosForUniqueWork(NEXT_DEADLINE_WORK_NAME).get(5, TimeUnit.SECONDS)
                .filterNot { it.state.isFinished }
        }
        val unchanged = nextRunAt != null && current.any {
            it.state == androidx.work.WorkInfo.State.ENQUEUED && "$DEADLINE_TAG$nextRunAt" in it.tags
        }
        // Don't replace the same pending wake-up every time a periodic/event worker exits. This
        // also avoids tight deadline -> check-now -> deadline loops for overdue combination rows.
        val operation = when {
            nextRunAt == null -> manager.cancelUniqueWork(NEXT_DEADLINE_WORK_NAME)
            unchanged -> null
            else -> {
                val delay = if (nextRunAt <= now) RECHECK_DELAY_MS else max(0L, nextRunAt - System.currentTimeMillis())
                manager.enqueueUniqueWork(
                    NEXT_DEADLINE_WORK_NAME, ExistingWorkPolicy.REPLACE,
                    deadlineRequest(delay, "$DEADLINE_TAG$nextRunAt"),
                )
            }
        }
        if (operation != null) withContext(Dispatchers.IO) { operation.result.get(5, TimeUnit.SECONDS) }
    }

    fun lastWakeupPlan(): TaskWakeupPlan? = TaskWakeupLadder.lastPlan()

    /**
     * Dispatches an expedited [AgentTaskWorker] directly from an OS exact alarm, eliminating
     * the redundant `AgentTaskDeadlineWorker -> AgentTaskWorker` double-hop delay.
     */
    fun dispatchAlarm(context: Context): Operation = WorkManager.getInstance(context.applicationContext)
        .enqueueUniqueWork(
            ALARM_DISPATCH_WORK_NAME,
            ExistingWorkPolicy.KEEP,
            OneTimeWorkRequestBuilder<AgentTaskWorker>()
                .setInputData(workDataOf(AgentTaskWorker.READY_DISPATCH to true))
                .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 20, TimeUnit.SECONDS)
                .addTag("nexo_task_alarm_dispatch")
                .build(),
        )

    private fun deadlineRequest(delay: Long, tag: String) = OneTimeWorkRequestBuilder<AgentTaskDeadlineWorker>()
        .apply {
            if (delay > 0L) {
                setInitialDelay(delay, TimeUnit.MILLISECONDS)
            } else {
                setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
            }
        }
        .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
        .addTag(tag)
        .build()

    internal fun acquireAlarmWakeLock(context: Context): PowerManager.WakeLock? = runCatching {
        val pm = context.applicationContext.getSystemService(PowerManager::class.java) ?: return null
        pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "nexo:automation_alarm_wakeup").apply {
            setReferenceCounted(false)
            acquire(ALARM_WAKELOCK_TIMEOUT_MS)
        }
    }.getOrNull()
}

internal object ExactTaskAlarm {
    private const val ACTION = "io.github.zhh_lgtm.nexo.AUTOMATION_DEADLINE"
    private const val REQUEST_CODE = 34641
    private var armedAt: Long? = null

    @Synchronized fun sync(context: Context, epochMillis: Long?) {
        val alarm = context.getSystemService(AlarmManager::class.java) ?: return
        val intent = Intent(context, AutomationDeadlineReceiver::class.java).setAction(ACTION)
        val allowed = epochMillis != null && alarm.canScheduleExactAlarms()
        if (!allowed) {
            PendingIntent.getBroadcast(context, REQUEST_CODE, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_NO_CREATE)?.let {
                alarm.cancel(it)
                it.cancel()
            }
            armedAt = null
            return
        }
        if (armedAt == epochMillis) return
        val pending = PendingIntent.getBroadcast(context, REQUEST_CODE, intent, PendingIntent.FLAG_IMMUTABLE)
        try {
            alarm.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, checkNotNull(epochMillis), pending)
            armedAt = epochMillis
        } catch (denied: SecurityException) {
            armedAt = null
            AndroidAgentLogger.warnThrottled("task_alarm_permission") { "Task exact alarm unavailable; WorkManager retained" }
        }
    }

    @Synchronized fun accept(action: String?): Boolean {
        if (action != ACTION) return false
        armedAt = null
        return true
    }
}

internal open class AutomationDeadlineReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (!ExactTaskAlarm.accept(intent.action)) return
        val pending = goAsync()
        val wakeLock = AgentTaskWorkScheduler.acquireAlarmWakeLock(context)
        fun releaseAll() {
            runCatching { if (wakeLock?.isHeld == true) wakeLock.release() }
            pending.finish()
        }
        try {
            val operation = AgentTaskWorkScheduler.dispatchAlarm(context)
            operation.result.addListener({
                try {
                    operation.result.get()
                    AndroidAgentLogger.info("Task exact alarm delivered; expedited worker queued directly")
                } catch (failure: Exception) {
                    AndroidAgentLogger.warn("Task alarm dispatch failed: type=${failure.safeLogType()}")
                } finally {
                    releaseAll()
                }
            }, java.util.concurrent.Executor { it.run() })
        } catch (failure: Exception) {
            releaseAll()
            AndroidAgentLogger.warn("Task alarm dispatch failed: type=${failure.safeLogType()}")
        }
    }
}
