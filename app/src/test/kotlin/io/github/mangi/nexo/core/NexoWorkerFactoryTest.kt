package io.github.mangi.nexo.core

import android.app.Application
import androidx.work.Data
import androidx.work.DefaultWorkerFactory
import androidx.work.ForegroundUpdater
import androidx.work.ProgressUpdater
import androidx.work.WorkerFactory
import androidx.work.WorkerParameters
import androidx.work.impl.utils.taskexecutor.TaskExecutor
import androidx.work.impl.utils.taskexecutor.WorkManagerTaskExecutor
import com.google.common.util.concurrent.ListenableFuture
import java.util.UUID
import java.util.concurrent.Executor
import java.util.concurrent.TimeUnit
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
class NexoWorkerFactoryTest {
    private val factory: WorkerFactory = DefaultWorkerFactory
    private val executor = Executor { it.run() }

    private fun completedVoidFuture(): ListenableFuture<Void> = object : ListenableFuture<Void> {
        override fun cancel(mayInterruptIfRunning: Boolean): Boolean = false
        override fun isCancelled(): Boolean = false
        override fun isDone(): Boolean = true
        override fun get(): Void? = null
        override fun get(timeout: Long, unit: TimeUnit): Void? = null
        override fun addListener(listener: Runnable, executor: Executor) = executor.execute(listener)
    }

    private fun parameters(): WorkerParameters {
        val taskExecutor = WorkManagerTaskExecutor(executor)
        val progressUpdater = ProgressUpdater { _, _, _ -> completedVoidFuture() }
        val foregroundUpdater = ForegroundUpdater { _, _, _ -> completedVoidFuture() }
        val ctor = WorkerParameters::class.java.declaredConstructors.first().apply { isAccessible = true }
        val args = ctor.parameterTypes.map { type ->
            when (type) {
                UUID::class.java -> UUID.randomUUID()
                Data::class.java -> Data.EMPTY
                Collection::class.java -> emptyList<String>()
                WorkerParameters.RuntimeExtras::class.java -> WorkerParameters.RuntimeExtras()
                Int::class.javaPrimitiveType, Int::class.java -> 0
                Executor::class.java -> executor
                CoroutineContext::class.java -> Dispatchers.Default
                TaskExecutor::class.java -> taskExecutor
                androidx.work.WorkerFactory::class.java -> factory
                ProgressUpdater::class.java -> progressUpdater
                ForegroundUpdater::class.java -> foregroundUpdater
                else -> error("Unexpected WorkerParameters constructor param: $type")
            }
        }.toTypedArray()
        return ctor.newInstance(*args) as WorkerParameters
    }

    @Test fun currentWorkersResolveInTheIndependentPackage() {
        val app = RuntimeEnvironment.getApplication()
        val suffixes = listOf(
            "agent.memory.MemoryMaintenanceWorker", "fork.conversations.ConversationArchiveWorker",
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
