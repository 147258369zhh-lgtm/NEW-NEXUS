package io.github.mangi.nexo

import android.app.Application
import androidx.work.Configuration
import androidx.work.WorkInfo
import androidx.work.WorkManager
import io.github.mangi.nexo.agent.memory.ColorOsBreenoMemorySyncScheduler
import io.github.mangi.nexo.agent.memory.ColorOsBreenoMemorySyncService
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = NexoStartupOrderingTest.WorkTestApp::class)
class NexoStartupOrderingTest {
    class WorkTestApp : Application(), Configuration.Provider {
        override val workManagerConfiguration: Configuration
            get() = Configuration.Builder().build()
    }

    @Test
    fun orderedStartupBarrierRunsSecretsAndRuntimeBeforeAutomationAndTasks() = runBlocking {
        val timeline = mutableListOf<String>()
        val secretsDone = CompletableDeferred<Unit>()
        val runtimeDone = CompletableDeferred<Unit>()

        val secretsJob = launch {
            secretsDone.await()
            timeline += "secrets_restored"
        }
        val runtimeJob = launch {
            runtimeDone.await()
            timeline += "runtime_initialized"
        }
        val automationJob = launch {
            NexoApp.runOrderedStartupBarrier(
                awaitPrerequisites = {
                    secretsJob.join()
                    runtimeJob.join()
                },
                onReady = {
                    timeline += "tasks_scheduled"
                    timeline += "app_start_signaled"
                },
            )
        }

        // Neither automation nor task scheduling may start while prerequisites are pending.
        kotlinx.coroutines.yield()
        assertTrue(timeline.isEmpty())

        secretsDone.complete(Unit)
        kotlinx.coroutines.yield()
        assertEquals(listOf("secrets_restored"), timeline)

        runtimeDone.complete(Unit)
        automationJob.join()
        assertEquals(
            listOf("secrets_restored", "runtime_initialized", "tasks_scheduled", "app_start_signaled"),
            timeline,
        )
    }

    @Test
    fun breenoMemorySyncSchedulerEnqueuesPeriodicWorkOnStartup() {
        val context = RuntimeEnvironment.getApplication()
        val manager = WorkManager.getInstance(context)
        manager.cancelAllWork().result.get(5, TimeUnit.SECONDS)
        ColorOsBreenoMemorySyncService.Store.resetForTests(context)
        try {
            ColorOsBreenoMemorySyncScheduler.sync(context)
            val infos = manager.getWorkInfosForUniqueWork(ColorOsBreenoMemorySyncScheduler.PERIODIC_WORK_NAME)
                .get(5, TimeUnit.SECONDS)
            assertTrue(infos.any { it.state == WorkInfo.State.ENQUEUED || it.state == WorkInfo.State.RUNNING })
        } finally {
            manager.cancelAllWork().result.get(5, TimeUnit.SECONDS)
            ColorOsBreenoMemorySyncService.Store.resetForTests(context)
        }
    }
}
