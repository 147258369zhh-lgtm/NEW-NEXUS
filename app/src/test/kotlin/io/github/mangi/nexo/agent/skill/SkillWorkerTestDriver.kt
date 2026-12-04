package io.github.mangi.nexo.agent.skill

import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.ServiceConnection
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.os.Messenger
import androidx.work.Data
import androidx.work.ForegroundUpdater
import androidx.work.ListenableWorker.Result
import androidx.work.ProgressUpdater
import androidx.work.WorkerFactory
import androidx.work.WorkerParameters
import androidx.work.impl.utils.futures.SettableFuture
import androidx.work.impl.utils.taskexecutor.WorkManagerTaskExecutor
import io.github.mangi.nexo.agent.runtime.AgentRuntimeWire
import java.util.UUID
import java.util.concurrent.Executor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeout
import org.robolectric.Shadows.shadowOf

internal class SkillWorkerTestDriver(private val app: Context) : AutoCloseable {
    private val workId = UUID.randomUUID()
    private var connection: ServiceConnection? = null

    override fun close() {
        connection?.onBindingDied(checkNotNull(AgentRuntimeWire.serviceIntent().component))
        shadowOf(Looper.getMainLooper()).idle()
    }

    fun runtimeHost(
        dispatch: Executor = Executor { it.run() },
        cancel: () -> Unit = {},
        reply: (AgentRuntimeWire.RunRequest) -> AgentRuntimeWire.RunResult,
    ): Context {
        val service = Messenger(object : Handler(Looper.getMainLooper()) {
            override fun handleMessage(message: Message) {
                when (message.what) {
                    AgentRuntimeWire.MSG_START_RUN -> {
                        val request = AgentRuntimeWire.runRequestFromBundle(message.data)
                        val client = message.replyTo
                        dispatch.execute {
                            val result = reply(request)
                            client.send(Message.obtain(null, AgentRuntimeWire.MSG_RESULT).apply {
                                data = AgentRuntimeWire.toBundle(result)
                            })
                        }
                    }
                    AgentRuntimeWire.MSG_CANCEL -> cancel()
                    AgentRuntimeWire.MSG_ACK_RESULT -> Unit
                    else -> error("Unexpected runtime message: ${message.what}")
                }
            }
        })
        return object : ContextWrapper(app) {
            override fun getApplicationContext(): Context = this
            override fun bindService(intent: Intent, conn: ServiceConnection, flags: Int): Boolean {
                if (intent.component != AgentRuntimeWire.serviceIntent().component) return super.bindService(intent, conn, flags)
                connection = conn
                conn.onServiceConnected(checkNotNull(intent.component), service.binder)
                return true
            }
            override fun unbindService(conn: ServiceConnection) {
                if (conn === connection) connection = null else super.unbindService(conn)
            }
        }
    }

    suspend fun runWorker(host: Context, attempt: Int = 0, timeoutMs: Long = 30_000L): Result = withTimeout(timeoutMs) {
        val executor = Executor { it.run() }
        val params = WorkerParameters(workId, Data.EMPTY, emptyList(), WorkerParameters.RuntimeExtras(), attempt, 0,
            executor, WorkManagerTaskExecutor(executor), WorkerFactory.getDefaultWorkerFactory(),
            ProgressUpdater { _, _, _ -> SettableFuture.create<Void>().apply { set(null) } },
            ForegroundUpdater { _, _, _ -> SettableFuture.create<Void>().apply { set(null) } })
        val pass = async(Dispatchers.Default) { SkillEvolutionWorker(host, params).doWork() }
        // Both service binding and the production client's result handler run on the main looper.
        while (!pass.isCompleted) {
            shadowOf(Looper.getMainLooper()).idle()
            delay(2)
        }
        pass.await()
    }
}
