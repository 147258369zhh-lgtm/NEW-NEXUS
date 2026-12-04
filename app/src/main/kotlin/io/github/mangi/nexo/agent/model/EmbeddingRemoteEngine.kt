package io.github.mangi.nexo.agent.model

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.DeadObjectException
import android.os.IBinder
import com.google.ai.edge.litertlm.Backend
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull

internal class EmbeddingRemoteEngine private constructor(
    private val host: IEmbeddingHost,
    val hostPid: Int,
    val hostProcessName: String,
    private val unbind: () -> Unit,
    private val onDisconnect: () -> Unit,
    private val requestLedger: EmbeddingRequestLedger,
    private val modelId: String,
    private val modelSha256: String,
    private val modelPath: String,
    private val cachePath: String,
    private val backendName: String,
    private val cpuThreads: Int,
) : AutoCloseable {
    private val closed = AtomicBoolean()
    val alive get() = !closed.get() && host.asBinder().isBinderAlive
    @Volatile var modelDimension: Int? = null
        private set

    fun initialize() {
        check(!closed.get())
        modelDimension = host.initialize(modelPath, cachePath, backendName, cpuThreads).takeIf { it > 0 }
    }

    fun compute(text: String): FloatArray {
        val request = EmbeddingRequest(
            modelId = modelId, modelSha256 = modelSha256, modelPath = modelPath,
            cachePath = cachePath, backend = backendName, cpuThreads = cpuThreads, inputText = text,
        )
        check(requestLedger.admit(request) == EmbeddingRequestAdmission.NEW) { "EMBEDDING_REQUEST_NO_REPLAY" }
        return try {
            val result = host.compute(request.requestId, request.digest(), request.modelId, request.modelSha256, request.modelPath, request.cachePath, request.backend, request.cpuThreads, text)
            check(result.isNotEmpty() && result.size <= MAX_VECTOR_DIMENSION && result.all(Float::isFinite)) {
                "EMBEDDING_RESULT_INVALID"
            }
            requestLedger.finish(request.requestId, EmbeddingRequestOutcome.SUCCESS)
            result
        } catch (failure: Throwable) {
            requestLedger.finish(request.requestId, if (!alive || failure is DeadObjectException) EmbeddingRequestOutcome.UNKNOWN else EmbeddingRequestOutcome.FAILED)
            if (!alive || failure is DeadObjectException) onDisconnect()
            throw failure
        }
    }

    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        try { if (host.asBinder().isBinderAlive) host.closeEngine() } finally { unbind() }
    }

    companion object {
        private const val MAX_VECTOR_DIMENSION = 65_536

        suspend fun bind(
            context: Context,
            recordId: String,
            sha256: String,
            modelPath: String,
            cachePath: String,
            backend: Backend,
            onDisconnect: () -> Unit,
            ledger: EmbeddingRequestLedger,
        ): EmbeddingRemoteEngine {
            val ready = CompletableDeferred<IEmbeddingHost>()
            val connection = object : ServiceConnection {
                override fun onServiceConnected(name: ComponentName, binder: IBinder) { ready.complete(IEmbeddingHost.Stub.asInterface(binder)) }
                override fun onServiceDisconnected(name: ComponentName) { ready.completeExceptionally(DeadObjectException()); onDisconnect() }
                override fun onBindingDied(name: ComponentName) = onServiceDisconnected(name)
                override fun onNullBinding(name: ComponentName) { ready.completeExceptionally(IllegalStateException("向量引擎服务没有返回连接")) }
            }
            try {
                check(context.bindService(Intent(context, EmbeddingHostService::class.java), connection, Context.BIND_AUTO_CREATE)) {
                    "无法连接向量引擎服务"
                }
                val host = withTimeoutOrNull(15_000) { ready.await() } ?: error("连接向量引擎服务超时")
                val name = when (backend) { is Backend.CPU -> "CPU"; is Backend.GPU -> "GPU"; is Backend.NPU -> "NPU"; else -> error("EMBEDDING_BACKEND_INVALID") }
                val threads = (backend as? Backend.CPU)?.threadCount ?: 1
                return EmbeddingRemoteEngine(
                    host, host.pid(), host.processName(), { context.unbindService(connection) }, onDisconnect, ledger,
                    recordId, sha256, modelPath, cachePath, name, threads,
                )
            } catch (failure: Throwable) {
                runCatching { context.unbindService(connection) }
                throw failure
            }
        }
    }
}
