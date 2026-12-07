package io.github.mangi.nexo.fork.tasks

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import io.github.mangi.nexo.R
import io.github.mangi.nexo.core.AndroidAgentLogger
import io.github.mangi.nexo.core.safeLogType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.UUID
import java.util.concurrent.TimeUnit

/** A short, idempotent wake-up. Deadline replacement never cancels the execution worker. */
internal class AgentTaskDeadlineWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    override suspend fun getForegroundInfo(): ForegroundInfo {
        runCatching {
            applicationContext.getSystemService(NotificationManager::class.java)?.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "定时与自动任务", NotificationManager.IMPORTANCE_LOW),
            )
        }
        val notification = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_monochrome)
            .setContentTitle("正在唤醒定时任务")
            .setContentText("准备调度到期的自动任务")
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .build()
        return ForegroundInfo(
            NOTIFICATION_ID,
            notification,
            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
        )
    }

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        try {
            val dao = AgentTaskDatabase.get(applicationContext).agentTaskDao()
            // Persist the due slot before handing off. A slow probe or a busy executor
            // must not cause an on-time slot to be misclassified as missed.
            val materialized = dao.materializeDueSchedules(System.currentTimeMillis(),
                runIdFactory = { UUID.randomUUID().toString() }, attentionIdFactory = { UUID.randomUUID().toString() })
            if (materialized.queuedRuns > 0) {
                AndroidAgentLogger.info("Task deadline materialized: queued=${materialized.queuedRuns}")
            }
            AgentTaskWorkScheduler.dispatchReady(applicationContext, "deadline-$id").result.get(5, TimeUnit.SECONDS)
            Result.success()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            AndroidAgentLogger.warn("Task deadline dispatch failed: type=${failure.safeLogType()}")
            Result.retry()
        }
    }

    companion object {
        private const val CHANNEL_ID = "nexo-scheduled-tasks"
        private const val NOTIFICATION_ID = 8143
    }
}
