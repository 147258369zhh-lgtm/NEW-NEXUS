package io.github.mangi.nexo.agent.model

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.DeadObjectException
import android.os.IBinder
import android.os.SharedMemory
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull

internal class MnnRemoteSession private constructor(
    private val host: IMnnHost,
    val pid: Int,
    val processName: String,
    private val unbind: () -> Unit,
) : AutoCloseable {
    private val closed = AtomicBoolean()
    @Volatile private var handle: Long = 0L
    val alive get() = !closed.get() && host.asBinder().isBinderAlive
    val hasHandle get() = handle != 0L

    fun unavailableReason(): String? = host.unavailableReason().takeIf(String::isNotBlank)
    fun create(): Long {
        check(!closed.get() && handle == 0L)
        return host.create().also { check(it != 0L); handle = it }
    }
    fun openClProbe(): String = host.openClProbe()
    fun load(configPath: String, backend: String, threads: Int, contextWindow: Int, tempDir: String,
        useMmap: Boolean, cpus: IntArray, nice: Int, applyPolicy: Boolean): String =
        host.load(requireHandle(), configPath, backend, threads, contextWindow, tempDir, useMmap, cpus, nice, applyPolicy)
    fun generate(runId: String, requestDigest: String, roles: Array<ByteArray>, contents: Array<ByteArray>,
        floats: FloatArray, ints: IntArray, cpus: IntArray, piece: (ByteArray) -> Boolean): String {
        return GgufPromptParcel.encode(roles, contents).use { prompt ->
            val events = Events(piece)
            events.checked { host.generate(requireHandle(), runId, requestDigest, prompt, floats, ints, cpus, events) }
        }
    }
    fun cancel() { if (alive && hasHandle) host.cancel(handle) }
    fun clearCancel() { if (alive && hasHandle) host.clearCancel(handle) }
    fun reset() { if (alive && hasHandle) host.reset(handle) }
    fun unload() { if (alive && hasHandle) host.unload(handle) }
    private fun requireHandle(): Long = checkNotNull(handle.takeIf { it != 0L && !closed.get() }) { "MNN_HOST_HANDLE_INVALID" }
    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        val current = handle
        handle = 0L
        try { if (current != 0L && host.asBinder().isBinderAlive) host.destroy(current) } finally { unbind() }
    }

    private class Events(private val onPiece: (ByteArray) -> Boolean) : IMnnEvents.Stub() {
        private val failure = AtomicReference<Throwable?>()
        override fun piece(utf8: ByteArray): Boolean = try {
            failure.get() == null && onPiece(utf8)
        } catch (error: Throwable) {
            failure.compareAndSet(null, error)
            false
        }
        fun checked(call: () -> String): String = try { call() } finally { failure.get()?.let { throw it } }
    }

    companion object {
        suspend fun bind(context: Context, onDisconnect: () -> Unit): MnnRemoteSession {
            val ready = CompletableDeferred<IMnnHost>()
            val connection = object : ServiceConnection {
                override fun onServiceConnected(name: ComponentName, binder: IBinder) { ready.complete(IMnnHost.Stub.asInterface(binder)) }
                override fun onServiceDisconnected(name: ComponentName) { ready.completeExceptionally(DeadObjectException()); onDisconnect() }
                override fun onBindingDied(name: ComponentName) = onServiceDisconnected(name)
                override fun onNullBinding(name: ComponentName) { ready.completeExceptionally(IllegalStateException("MNN 引擎服务没有返回连接")) }
            }
            try {
                check(context.bindService(Intent(context, MnnHostService::class.java), connection, Context.BIND_AUTO_CREATE)) { "无法连接 MNN 引擎服务" }
                val host = withTimeoutOrNull(15_000) { ready.await() } ?: error("连接 MNN 引擎服务超时")
                return MnnRemoteSession(host, host.pid(), host.processName()) { context.unbindService(connection) }
            } catch (error: Throwable) {
                runCatching { context.unbindService(connection) }
                throw error
            }
        }
    }
}
