package io.github.mangi.nexo.fork.tasks

import android.app.AlarmManager
import android.app.Application
import android.os.Looper
import androidx.work.Configuration
import androidx.work.WorkInfo
import androidx.work.WorkManager
import java.util.concurrent.TimeUnit
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowAlarmManager
import org.robolectric.annotation.Config
import kotlinx.coroutines.runBlocking

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = TaskTestApplication::class)
class AgentTaskDeadlineWorkerTest {
    @Test fun exactAlarmArmsOnlyWhenPermittedAndReplacesOrCancelsOnePendingWake() {
        val context = RuntimeEnvironment.getApplication()
        val shadow = shadowOf(context.getSystemService(AlarmManager::class.java))
        val whenAt = System.currentTimeMillis() + 90_000
        try {
            ShadowAlarmManager.setCanScheduleExactAlarms(false)
            ExactTaskAlarm.sync(context, whenAt)
            assertTrue(shadow.scheduledAlarms.isEmpty())
            ShadowAlarmManager.setCanScheduleExactAlarms(true)
            ExactTaskAlarm.sync(context, whenAt)
            assertEquals(whenAt, shadow.scheduledAlarms.single().triggerAtMs)
            ExactTaskAlarm.sync(context, whenAt + 60_000)
            assertEquals(whenAt + 60_000, shadow.scheduledAlarms.single().triggerAtMs)
            ExactTaskAlarm.sync(context, null)
            assertTrue(shadow.scheduledAlarms.isEmpty())
        } finally {
            ExactTaskAlarm.sync(context, null)
            ShadowAlarmManager.setCanScheduleExactAlarms(false)
        }
    }

    @Test
    @Config(application = PendingTaskTestApplication::class)
    fun readyDispatchDoesNotWaitOnCheckNowAndDeduplicatesWhilePending() {
        val context = RuntimeEnvironment.getApplication()
        val manager = WorkManager.getInstance(context)
        manager.cancelAllWork().result.get(5, TimeUnit.SECONDS)
        try {
            val slowProbe = androidx.work.OneTimeWorkRequestBuilder<AgentTaskWorker>()
                .setInitialDelay(1, TimeUnit.HOURS).build()
            manager.enqueueUniqueWork("nexo_agent_task_check_now", androidx.work.ExistingWorkPolicy.REPLACE, slowProbe)
                .result.get(5, TimeUnit.SECONDS)
            AgentTaskWorkScheduler.checkNow(context).result.get(5, TimeUnit.SECONDS)
            val chain = manager.getWorkInfosForUniqueWork("nexo_agent_task_check_now").get(5, TimeUnit.SECONDS)
            assertTrue(chain.any { it.state == WorkInfo.State.BLOCKED })

            repeat(2) { AgentTaskWorkScheduler.dispatchReady(context, "manual-fixture").result.get(5, TimeUnit.SECONDS) }
            val ready = manager.getWorkInfosForUniqueWork("nexo_agent_task_ready:manual-fixture").get(5, TimeUnit.SECONDS)
            assertTrue(ready.single().state in setOf(WorkInfo.State.ENQUEUED, WorkInfo.State.RUNNING))
            assertTrue("nexo_task_ready_dispatch" in ready.single().tags)
        } finally {
            manager.cancelAllWork().result.get(5, TimeUnit.SECONDS)
        }
    }

    @Test fun replacingDeadlineNeverCancelsAlreadyQueuedExecution() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val manager = WorkManager.getInstance(context)
        manager.cancelAllWork().result.get(5, TimeUnit.SECONDS)
        AgentTaskDatabase.closeForTests()
        context.deleteDatabase("nexo_task.db")
        val dao = AgentTaskDatabase.get(context).agentTaskDao()
        val definition = "deadline-definition"
        val now = System.currentTimeMillis()
        try {
            dao.insertDefinition(AgentTaskDefinitionEntity(definition, "Deadline", AgentTaskRunKind.CHAT, "default", "任务", createdAt = now, updatedAt = now))
            dao.insertRunIfAbsent(AgentTaskRunEntity("deadline-run", definition, null, now + 86_400_000L, 1,
                "deadline-manual", AgentTaskState.QUEUED, createdAt = now, updatedAt = now))
            AgentTaskWorkScheduler.refreshNextDeadline(context)
            shadowOf(Looper.getMainLooper()).idle()
            val deadline = manager.getWorkInfosForUniqueWork("nexo_agent_task_next_deadline").get(5, TimeUnit.SECONDS).last()
            assertEquals(WorkInfo.State.ENQUEUED, deadline.state)
            assertTrue(deadline.tags.contains(AgentTaskDeadlineWorker::class.java.name))
            AgentTaskWorkScheduler.checkNow(context).result.get(5, TimeUnit.SECONDS)
            val execution = manager.getWorkInfosForUniqueWork("nexo_agent_task_check_now").get(5, TimeUnit.SECONDS).last()
            assertTrue(execution.tags.contains(AgentTaskWorker::class.java.name))
            AgentTaskWorkScheduler.refreshNextDeadline(context)
            shadowOf(Looper.getMainLooper()).idle()
            val unchanged = manager.getWorkInfosForUniqueWork("nexo_agent_task_next_deadline").get(5, TimeUnit.SECONDS).last()
            assertEquals(deadline.id, unchanged.id)
            dao.insertRunIfAbsent(AgentTaskRunEntity("earlier-run", definition, null, now + 43_200_000L, 1,
                "deadline-earlier", AgentTaskState.QUEUED, createdAt = now, updatedAt = now))
            AgentTaskWorkScheduler.refreshNextDeadline(context)
            val replaced = manager.getWorkInfosForUniqueWork("nexo_agent_task_next_deadline").get(5, TimeUnit.SECONDS)
            assertTrue(replaced.any { it.id != deadline.id && it.state == WorkInfo.State.ENQUEUED })
            val old = manager.getWorkInfoById(deadline.id).get(5, TimeUnit.SECONDS)
            assertTrue(old == null || old.state == WorkInfo.State.CANCELLED)
            assertFalse(manager.getWorkInfoById(execution.id).get(5, TimeUnit.SECONDS)?.state == WorkInfo.State.CANCELLED)
        } finally {
            manager.cancelAllWork().result.get(5, TimeUnit.SECONDS)
            AgentTaskDatabase.closeForTests()
        }
    }
}

class TaskTestApplication : Application(), Configuration.Provider {
    override val workManagerConfiguration: Configuration get() = Configuration.Builder().build()
}

/** Keep the ready worker unsettled so the second enqueue tests KEEP, not repeat-after-completion. */
class PendingTaskTestApplication : Application(), Configuration.Provider {
    override val workManagerConfiguration: Configuration get() = Configuration.Builder()
        .setWorkerFactory(object : androidx.work.WorkerFactory() {
            override fun createWorker(context: android.content.Context, workerClassName: String,
                workerParameters: androidx.work.WorkerParameters): androidx.work.ListenableWorker? {
                if (workerClassName != AgentTaskWorker::class.java.name) return null
                return object : androidx.work.CoroutineWorker(context, workerParameters) {
                    override suspend fun doWork(): Result = kotlinx.coroutines.awaitCancellation()
                }
            }
        }).build()
}
