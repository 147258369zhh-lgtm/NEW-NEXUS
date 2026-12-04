package io.github.mangi.nexo.agent.model

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.DeadObjectException
import android.os.IBinder
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull

internal class GgufRemoteSession private constructor(
    val engine: IGgufEngine,
    val pid: Int,
    private val unbind: () -> Unit,
) : AutoCloseable {
    private val closed = AtomicBoolean()
    val alive get() = !closed.get() && engine.asBinder().isBinderAlive

    fun load(path: String, contextWindow: Int, threads: Int, gpuLayers: Int, progress: (Int) -> Boolean): String {
        val events = Events(onProgress = progress)
        return events.checked { engine.load(path, contextWindow, threads, gpuLayers, events) }
    }

    fun generate(
        roles: Array<ByteArray>, contents: Array<ByteArray>, floats: FloatArray, ints: IntArray,
        piece: (ByteArray) -> Boolean,
    ): String = GgufPromptParcel.encode(roles, contents).use { prompt ->
        val events = Events(onPiece = piece)
        events.checked { engine.generate(prompt, floats, ints, events) }
    }

    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        try {
            if (engine.asBinder().isBinderAlive) engine.release()
        } finally {
            unbind()
        }
    }

    private class Events(
        val onProgress: (Int) -> Boolean = { true },
        val onPiece: (ByteArray) -> Boolean = { true },
    ) : IGgufEvents.Stub() {
        private val failure = AtomicReference<Throwable?>()
        override fun progress(percent: Int) = deliver { onProgress(percent) }
        override fun piece(utf8: ByteArray) = deliver { onPiece(utf8) }
        private inline fun deliver(block: () -> Boolean): Boolean = try {
            failure.get() == null && block()
        } catch (error: Throwable) {
            failure.compareAndSet(null, error)
            false
        }
        fun checked(call: () -> String): String = try {
            call()
        } finally {
            failure.get()?.let { throw it }
        }
    }

    companion object {
        suspend fun bind(context: Context, onDisconnect: () -> Unit): GgufRemoteSession {
            val ready = CompletableDeferred<IGgufHost>()
            val connection = object : ServiceConnection {
                override fun onServiceConnected(name: ComponentName, binder: IBinder) {
                    ready.complete(IGgufHost.Stub.asInterface(binder))
                }
                override fun onServiceDisconnected(name: ComponentName) {
                    ready.completeExceptionally(DeadObjectException())
                    onDisconnect()
                }
                override fun onBindingDied(name: ComponentName) = onServiceDisconnected(name)
                override fun onNullBinding(name: ComponentName) {
                    ready.completeExceptionally(IllegalStateException("GGUF 引擎服务没有返回连接"))
                }
            }
            try {
                check(context.bindService(Intent(context, GgufHostService::class.java), connection, Context.BIND_AUTO_CREATE)) {
                    "无法连接 GGUF 引擎服务"
                }
                val host = withTimeoutOrNull(15_000) { ready.await() } ?: error("连接 GGUF 引擎服务超时")
                val pid = host.pid()
                return GgufRemoteSession(host.openSession(), pid) { context.unbindService(connection) }
            } catch (error: Throwable) {
                runCatching { context.unbindService(connection) }
                throw error
            }
        }
    }
}
