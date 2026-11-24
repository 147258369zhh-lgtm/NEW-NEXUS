package io.github.mangi.nexo.core

import android.app.Application
import androidx.work.Data
import androidx.work.ForegroundUpdater
import androidx.work.ProgressUpdater
import androidx.work.WorkerParameters
import androidx.work.impl.utils.futures.SettableFuture
import androidx.work.impl.utils.taskexecutor.WorkManagerTaskExecutor
import java.util.UUID
import java.util.concurrent.Executor
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
class NexoWorkerFactoryTest {
    private val factory = androidx.work.WorkerFactory.getDefaultWorkerFactory()
    private val executor = Executor { it.run() }
    private fun parameters() = WorkerParameters(
        UUID.randomUUID(), Data.EMPTY, emptyList(), WorkerParameters.RuntimeExtras(), 0, 0,
        executor, WorkManagerTaskExecutor(executor), factory,
        ProgressUpdater { _, _, _ -> SettableFuture.create<Void>().apply { set(null) } },
        ForegroundUpdater { _, _, _ -> SettableFuture.create<Void>().apply { set(null) } },
    )

    @Test fun currentWorkersResolveInTheIndependentPackage() {
        val app = RuntimeEnvironment.getApplication()
        val suffixes = listOf(
            "agent.memory.MemoryMaintenanceWorker", "agent.packages.PackageDesktopWidgetWorker",
            "agent.packages.PackageEventDrainWorker", "fork.conversations.ConversationArchiveWorker",
            "fork.tasks.AgentTaskWorker", "fork.tasks.AgentTaskDeadlineWorker",
            "data.repository.AutoBackupWorker", "data.repository.LocalModelDownloadWorker",
            "agent.capability.SkillUpdateWorker", "agent.skill.SkillEvolutionWorker",
            "agent.runtime.AgentOfficialPriceRefreshWorker",
        )
        suffixes.forEach { suffix ->
            val params = parameters()
            val worker = factory.createWorkerWithDefaultFallback(app, "io.github.mangi.nexo.$suffix", params)
            assertNotNull(suffix, worker)
            assertEquals("io.github.mangi.nexo.$suffix", worker!!.javaClass.name)
            assertEquals(params.id, worker.id)
            assertSame(app, worker.applicationContext)
        }
    }

    @Test fun unknownWorkersAreLeftToTheDefaultFactory() {
        assertNull(factory.createWorker(RuntimeEnvironment.getApplication(), "external.UnknownWorker", parameters()))
    }
}
