package io.github.mangi.nexo.agent.model

import android.app.Service
import android.content.Intent
import android.os.Process
import android.os.RemoteException
import android.os.SharedMemory
import com.iris.localai.engine.llama.LlamaNative
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.locks.ReentrantReadWriteLock
import kotlin.concurrent.read
import kotlin.concurrent.write
import kotlin.math.roundToInt

class GgufHostService : Service() {
    private val sessions = ConcurrentHashMap.newKeySet<Engine>()
    private val host = object : IGgufHost.Stub() {
        override fun pid() = Process.myPid()
        override fun openSession(): IGgufEngine = Engine().also { sessions.add(it) }
    }

    override fun onBind(intent: Intent) = host.asBinder()

    override fun onDestroy() {
        val remaining = sessions.toList()
        if (remaining.isNotEmpty()) {
            Thread({ remaining.forEach { it.cancel(); it.release() } }, "gguf-release").start()
        }
        super.onDestroy()
    }

    private inner class Engine : IGgufEngine.Stub() {
        private val lifetime = ReentrantReadWriteLock()
        @Volatile private var handle = 0L
        private var closed = false

        @Synchronized
        override fun load(path: String, contextWindow: Int, threads: Int, gpuLayers: Int, events: IGgufEvents): String {
            check(!closed && handle == 0L)
            LlamaNative.unavailableReason?.let { throw IllegalStateException(it) }
            handle = LlamaNative.nativeCreate()
            check(handle != 0L) { "无法创建 GGUF 引擎实例" }
            var lastProgress = -5
            val error = LlamaNative.nativeLoad(
                handle, path.toByteArray(Charsets.UTF_8), contextWindow, threads, 512,
                true, gpuLayers, 1, true,
            ) { raw ->
                val percent = (raw.coerceIn(0f, 1f) * 100f).roundToInt()
                if (percent != 100 && percent < lastProgress + 5) true else {
                    lastProgress = percent
                    try { events.progress(percent) } catch (_: RemoteException) { false }
                }
            }
            check(error.isNullOrBlank()) { error.orEmpty() }
            return LlamaNative.nativeMeta(handle)
        }

        @Synchronized
        override fun generate(prompt: SharedMemory, floats: FloatArray, ints: IntArray, events: IGgufEvents): String {
            val (roles, contents) = prompt.use {
                val mapping = it.mapReadOnly()
                try { GgufPromptParcel.decode(mapping) } finally { SharedMemory.unmap(mapping) }
            }
            check(handle != 0L)
            return LlamaNative.nativeGenerate(handle, roles, contents, floats, ints) { piece ->
                try { events.piece(piece) } catch (_: RemoteException) { false }
            }
        }

        // Cancellation must reach JNI even while the generation Binder thread is blocked.
        override fun cancel() = lifetime.read { if (handle != 0L) LlamaNative.nativeCancel(handle) }
        @Synchronized override fun clearCancel() { check(handle != 0L); LlamaNative.nativeClearCancel(handle) }
        @Synchronized override fun reset() { check(handle != 0L); LlamaNative.nativeReset(handle) }

        @Synchronized override fun release() {
            lifetime.write {
                val current = handle
                closed = true
                handle = 0L
                sessions.remove(this)
                if (current != 0L) {
                    try { LlamaNative.nativeUnload(current) } finally { LlamaNative.nativeDestroy(current) }
                }
            }
        }
    }
}
