package io.github.mangi.nexo.agent.plugin2

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Binder
import android.os.IBinder
import android.os.Parcel
import android.os.ParcelFileDescriptor
import android.os.Process
import io.github.mangi.nexo.agent.runtime.AgentRunCancelledException
import io.github.mangi.nexo.agent.runtime.AgentRunController
import io.github.mangi.nexo.agent.runtime.RuntimeInvocationScope
import io.github.mangi.nexo.data.repository.AgentRuntimeLimitsStore
import io.github.zhh_lgtm.nexo.kernel.api.RunSuspendedForApprovalException
import java.io.File
import java.util.UUID
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ExecutionException
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicReference
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ThreadContextElement
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * Carries QuickJS cross-plugin re-entrancy depth across both coroutine dispatcher hops and
 * synchronous ThreadLocal stacks so nested plugin->plugin calls (up to [MAX_DEPTH]) never
 * deadlock on [Plugin2QuickJsClient]'s top-level concurrency semaphore.
 */
internal class QuickJsReentrancyContext(
    val depth: Int,
) : AbstractCoroutineContextElement(Key), ThreadContextElement<Int> {
    override fun updateThreadContext(context: CoroutineContext): Int {
        val prev = threadDepth.get() ?: 0
        threadDepth.set(depth)
        return prev
    }

    override fun restoreThreadContext(context: CoroutineContext, oldState: Int) {
        if (oldState == 0) threadDepth.remove() else threadDepth.set(oldState)
    }

    companion object Key : CoroutineContext.Key<QuickJsReentrancyContext> {
        const val MAX_DEPTH: Int = 4
        private val threadDepth = ThreadLocal<Int>()

        fun currentThreadDepth(): Int = threadDepth.get() ?: 0

        fun <T> withThreadDepth(nextDepth: Int, block: () -> T): T {
            val prev = currentThreadDepth()
            threadDepth.set(nextDepth)
            return try {
                block()
            } finally {
                if (prev == 0) threadDepth.remove() else threadDepth.set(prev)
            }
        }
    }
}

/**
 * Binds to [Plugin2SandboxService] (`:plugin2_sandbox`, `isolatedProcess="true"`) so third-party
 * QuickJS plugins never run inside Nexo's UI process.
 */
internal class Plugin2QuickJsClient(
    context: Context,
    private val gate: Semaphore = GATE,
) {
    private val appContext = context.applicationContext
    private val lock = Any()
    private var binding: Binding? = null

    private inner class Binding : ServiceConnection {
        var ready = CompletableFuture<IBinder>()

        override fun onServiceConnected(name: ComponentName, service: IBinder) {
            synchronized(lock) {
                if (binding === this) ready.complete(service)
            }
        }

        override fun onServiceDisconnected(name: ComponentName) {
            synchronized(lock) {
                if (binding !== this) return
                // Android keeps this binding and can deliver a replacement Binder.
                ready.completeExceptionally(IllegalStateException("PLUGIN2_SANDBOX_DISCONNECTED"))
                ready = CompletableFuture()
            }
        }

        override fun onBindingDied(name: ComponentName) = retire(IllegalStateException("PLUGIN2_SANDBOX_DEAD"))
        override fun onNullBinding(name: ComponentName) = retire(IllegalStateException("PLUGIN2_SANDBOX_DEAD"))

        fun retire(cause: Exception) {
            synchronized(lock) {
                if (binding !== this) return
                binding = null
                ready.completeExceptionally(cause)
                try {
                    appContext.unbindService(this)
                } catch (_: IllegalArgumentException) {
                    // A rejected bind may not have registered the connection.
                }
            }
        }
    }

    fun invoke(
        code: String,
        handler: String,
        args: JSONObject,
        preferences: JSONObject,
        timeoutMs: Long = AgentRuntimeLimitsStore.current().pluginBackendTimeoutSeconds.toLong() * 1_000L,
        memoryBytes: Long = AgentRuntimeLimitsStore.current().quickJsMaxMemoryMb.toLong() * 1024L * 1024L,
        hostHandler: (String, JSONObject) -> JSONObject,
    ): JSONObject {
        val owner = RuntimeInvocationScope.controller
        return runWithReentrancyGateSync(gate) {
            invokeSandbox(code, handler, args, preferences, timeoutMs, memoryBytes, owner, hostHandler)
        }
    }

    suspend fun invokeSuspend(
        code: String,
        handler: String,
        args: JSONObject,
        preferences: JSONObject,
        timeoutMs: Long = AgentRuntimeLimitsStore.current().pluginBackendTimeoutSeconds.toLong() * 1_000L,
        memoryBytes: Long = AgentRuntimeLimitsStore.current().quickJsMaxMemoryMb.toLong() * 1024L * 1024L,
        hostHandler: suspend (String, JSONObject) -> JSONObject,
    ): JSONObject = coroutineScope {
        val owner = RuntimeInvocationScope.controller
        val currentDepth = maxOf(
            coroutineContext[QuickJsReentrancyContext]?.depth ?: 0,
            QuickJsReentrancyContext.currentThreadDepth(),
        )
        if (currentDepth >= QuickJsReentrancyContext.MAX_DEPTH) {
            throw Plugin2InvocationDenied(
                "插件跨调用嵌套层级超过上限（${QuickJsReentrancyContext.MAX_DEPTH}）",
                "PLUGIN2_MAX_REENTRANCY_DEPTH",
            )
        }
        val nextDepth = currentDepth + 1
        val acquirePermit = currentDepth == 0
        val callbackContext = RuntimeInvocationScope.coroutineContext(owner) + QuickJsReentrancyContext(nextDepth)
        val callbackScope = this
        withContext(Dispatchers.IO + QuickJsReentrancyContext(nextDepth)) {
            if (acquirePermit) acquireGateSuspend(gate, owner)
            try {
                invokeSandbox(
                    code = code,
                    handler = handler,
                    args = args,
                    preferences = preferences,
                    timeoutMs = timeoutMs,
                    memoryBytes = memoryBytes,
                    owner = owner,
                ) { method, params ->
                    dispatchHostCallbackSuspend(
                        scope = callbackScope,
                        context = callbackContext,
                        timeoutMs = timeoutMs,
                        owner = owner,
                        hostHandler = hostHandler,
                        method = method,
                        params = params,
                    )
                }
            } finally {
                if (acquirePermit) gate.release()
            }
        }
    }

    private fun dispatchHostCallbackSuspend(
        scope: CoroutineScope,
        context: CoroutineContext,
        timeoutMs: Long,
        owner: AgentRunController?,
        hostHandler: suspend (String, JSONObject) -> JSONObject,
        method: String,
        params: JSONObject,
    ): JSONObject {
        val future = CompletableFuture<JSONObject>()
        val job = scope.launch(context) {
            try {
                future.complete(hostHandler(method, params))
            } catch (t: Throwable) {
                future.completeExceptionally(t)
            }
        }
        val runCancelBinding = owner?.register {
            job.cancel(CancellationException("QuickJS host callback cancelled"))
            future.completeExceptionally(AgentRunCancelledException())
        }
        return try {
            future.get(timeoutMs.coerceIn(1_000L, 120_000L), TimeUnit.MILLISECONDS)
        } catch (exec: ExecutionException) {
            throw (exec.cause ?: exec)
        } catch (interrupted: InterruptedException) {
            job.cancel(CancellationException("QuickJS host callback interrupted"))
            Thread.currentThread().interrupt()
            throw CancellationException("QuickJS host callback interrupted").also { it.initCause(interrupted) }
        } catch (timeout: TimeoutException) {
            job.cancel(CancellationException("QuickJS host callback timed out"))
            throw Plugin2InvocationDenied("插件宿主回调超时", "PLUGIN2_HOST_TIMEOUT")
        } finally {
            runCancelBinding?.close()
        }
    }

    private fun invokeSandbox(
        code: String,
        handler: String,
        args: JSONObject,
        preferences: JSONObject,
        timeoutMs: Long,
        memoryBytes: Long,
        owner: AgentRunController?,
        hostHandler: (String, JSONObject) -> JSONObject,
    ): JSONObject {
        val tmpPayload = File.createTempFile("p2_qjs_", ".json", appContext.cacheDir)
        try {
            val payload = JSONObject()
                .put("code", code)
                .put("handler", handler)
                .put("args", args)
                .put("check_access", owner != null)
                .put("preferences", preferences)
            tmpPayload.writeText(payload.toString(), Charsets.UTF_8)

            val service = connect()
            val sandboxUid = querySandboxUid(service)
            require(sandboxUid != Process.myUid()) { "PLUGIN2_ISOLATION_REQUIRED" }

            val escalatedFailure = AtomicReference<Throwable?>(null)
            val callback = object : Binder() {
                override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
                    if (code != Plugin2SandboxService.HOST_INVOKE) return super.onTransact(code, data, reply, flags)
                    data.enforceInterface(Plugin2SandboxService.HOST_DESCRIPTOR)
                    require(getCallingUid() == sandboxUid) { "PLUGIN2_HOST_CALLER_INVALID" }
                    val method = requireNotNull(data.readString())
                    val params = JSONObject(requireNotNull(data.readString()))
                    val res = try {
                        executeHostCallback(
                            method = method,
                            params = params,
                            owner = owner,
                            escalatedFailure = escalatedFailure,
                            onAbort = { cancelSandboxTransaction(service, this) },
                            hostHandler = hostHandler,
                        )
                    } catch (suspended: RunSuspendedForApprovalException) {
                        JSONObject()
                            .put("ok", false)
                            .put("code", "WAITING_FOR_APPROVAL")
                            .put("error", suspended.message ?: "WAITING_FOR_APPROVAL")
                    } catch (cancelled: CancellationException) {
                        JSONObject()
                            .put("ok", false)
                            .put("code", "PLUGIN2_CANCELLED")
                            .put("error", cancelled.message ?: "PLUGIN2_CANCELLED")
                    } catch (cancelled: AgentRunCancelledException) {
                        JSONObject()
                            .put("ok", false)
                            .put("code", "PLUGIN2_CANCELLED")
                            .put("error", cancelled.message ?: "PLUGIN2_CANCELLED")
                    }
                    reply?.writeNoException()
                    reply?.writeString(res.toString())
                    return true
                }
            }

            val input = Parcel.obtain()
            val output = Parcel.obtain()
            val restriction = owner?.onDeviceProcessingRequired {
                cancelSandboxTransaction(service, callback)
            }
            val runCancellation = owner?.register {
                cancelSandboxTransaction(service, callback)
            }
            try {
                check(owner?.isOnDeviceOnly != true) { "PLUGIN2_ON_DEVICE_ONLY" }
                ParcelFileDescriptor.open(tmpPayload, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                    input.writeInterfaceToken(Plugin2SandboxService.DESCRIPTOR)
                    input.writeTypedObject(pfd, 0)
                    input.writeStrongBinder(callback)
                    input.writeLong(timeoutMs)
                    input.writeLong(memoryBytes)
                    owner?.throwIfStopped()
                    val receipt = try {
                        if (service.transact(Plugin2SandboxService.INVOKE, input, output, 0)) {
                            output.readException()
                            JSONObject(requireNotNull(output.readString()))
                        } else null
                    } catch (failure: Exception) {
                        escalatedFailure.get()?.let { throw it }
                        owner?.throwIfStopped()
                        throw Plugin2CallUnconfirmed(failure)
                    }
                    escalatedFailure.get()?.let { throw it }
                    owner?.throwIfStopped()
                    check(owner?.isOnDeviceOnly != true) { "PLUGIN2_ON_DEVICE_ONLY" }
                    return checkNotNull(receipt) { "PLUGIN2_SANDBOX_TRANSACT_FAILED" }
                }
            } finally {
                runCancellation?.close()
                restriction?.close()
                input.recycle()
                output.recycle()
            }
        } finally {
            tmpPayload.delete()
        }
    }

    private fun cancelSandboxTransaction(service: IBinder, callback: Binder) {
        val cancel = Parcel.obtain()
        try {
            cancel.writeInterfaceToken(Plugin2SandboxService.DESCRIPTOR)
            cancel.writeStrongBinder(callback)
            runCatching { service.transact(Plugin2SandboxService.CANCEL, cancel, null, IBinder.FLAG_ONEWAY) }
        } finally {
            cancel.recycle()
        }
    }

    internal fun connect(timeoutMs: Long = 10_000L): IBinder {
        val (attempt, future) = synchronized(lock) {
            val current = binding
            current?.ready?.getNow(null)?.let { service ->
                if (service.isBinderAlive) return service
                current.retire(IllegalStateException("PLUGIN2_SANDBOX_DISCONNECTED"))
            }
            val attempt = binding ?: startBinding()
            attempt to attempt.ready
        }
        val service = try {
            future.get(timeoutMs, TimeUnit.MILLISECONDS)
        } catch (timeout: TimeoutException) {
            synchronized(lock) {
                if (attempt.ready === future && !future.isDone) attempt.retire(timeout)
            }
            throw timeout
        }
        synchronized(lock) {
            check(binding === attempt && attempt.ready === future && service.isBinderAlive) {
                "PLUGIN2_SANDBOX_DISCONNECTED"
            }
            return service
        }
    }

    private fun startBinding(): Binding {
        val attempt = Binding()
        binding = attempt
        try {
            val accepted = appContext.bindIsolatedService(
                Intent(appContext, Plugin2SandboxService::class.java),
                Context.BIND_AUTO_CREATE,
                "p2_${UUID.randomUUID().toString().replace('-', '_')}",
                appContext.mainExecutor,
                attempt,
            )
            check(accepted) { "PLUGIN2_SANDBOX_BIND_FAILED" }
        } catch (failure: RuntimeException) {
            attempt.retire(failure)
            throw failure
        }
        return attempt
    }

    private fun querySandboxUid(service: IBinder): Int {
        val input = Parcel.obtain()
        val output = Parcel.obtain()
        return try {
            input.writeInterfaceToken(Plugin2SandboxService.DESCRIPTOR)
            check(service.transact(Plugin2SandboxService.HELLO, input, output, 0))
            output.readException()
            output.readInt()
        } finally {
            input.recycle()
            output.recycle()
        }
    }

    internal companion object {
        val GATE = Semaphore(2)

        internal fun acquireGateSync(gate: Semaphore, owner: AgentRunController? = RuntimeInvocationScope.controller) {
            while (true) {
                owner?.throwIfStopped()
                if (gate.tryAcquire(100L, TimeUnit.MILLISECONDS)) return
            }
        }

        internal suspend fun acquireGateSuspend(gate: Semaphore, owner: AgentRunController? = RuntimeInvocationScope.controller) {
            while (true) {
                currentCoroutineContext().ensureActive()
                owner?.throwIfStopped()
                if (gate.tryAcquire(100L, TimeUnit.MILLISECONDS)) return
            }
        }

        internal fun <T> runWithReentrancyGateSync(gate: Semaphore = GATE, block: () -> T): T {
            val currentDepth = QuickJsReentrancyContext.currentThreadDepth()
            if (currentDepth >= QuickJsReentrancyContext.MAX_DEPTH) {
                throw Plugin2InvocationDenied(
                    "插件跨调用嵌套层级超过上限（${QuickJsReentrancyContext.MAX_DEPTH}）",
                    "PLUGIN2_MAX_REENTRANCY_DEPTH",
                )
            }
            val acquirePermit = currentDepth == 0
            if (acquirePermit) acquireGateSync(gate)
            return try {
                QuickJsReentrancyContext.withThreadDepth(currentDepth + 1, block)
            } finally {
                if (acquirePermit) gate.release()
            }
        }

        internal suspend fun <T> runWithReentrancyGateSuspend(
            gate: Semaphore = GATE,
            block: suspend () -> T,
        ): T = coroutineScope {
            val currentDepth = maxOf(
                coroutineContext[QuickJsReentrancyContext]?.depth ?: 0,
                QuickJsReentrancyContext.currentThreadDepth(),
            )
            if (currentDepth >= QuickJsReentrancyContext.MAX_DEPTH) {
                throw Plugin2InvocationDenied(
                    "插件跨调用嵌套层级超过上限（${QuickJsReentrancyContext.MAX_DEPTH}）",
                    "PLUGIN2_MAX_REENTRANCY_DEPTH",
                )
            }
            val nextDepth = currentDepth + 1
            val acquirePermit = currentDepth == 0
            withContext(Dispatchers.IO + QuickJsReentrancyContext(nextDepth)) {
                if (acquirePermit) acquireGateSuspend(gate)
                try {
                    block()
                } finally {
                    if (acquirePermit) gate.release()
                }
            }
        }

        internal fun executeHostCallback(
            method: String,
            params: JSONObject,
            owner: AgentRunController?,
            escalatedFailure: AtomicReference<Throwable?>? = null,
            onAbort: () -> Unit = {},
            hostHandler: (String, JSONObject) -> JSONObject,
        ): JSONObject = try {
            check(owner?.isOnDeviceOnly != true) { "PLUGIN2_ON_DEVICE_ONLY" }
            if (method == Plugin2SandboxService.CHECK_ACCESS) JSONObject().put("ok", true)
            else hostHandler(method, params)
        } catch (suspended: RunSuspendedForApprovalException) {
            escalatedFailure?.compareAndSet(null, suspended)
            onAbort()
            throw suspended
        } catch (cancelled: CancellationException) {
            escalatedFailure?.compareAndSet(null, cancelled)
            onAbort()
            throw cancelled
        } catch (cancelled: AgentRunCancelledException) {
            escalatedFailure?.compareAndSet(null, cancelled)
            onAbort()
            throw cancelled
        } catch (failure: Throwable) {
            JSONObject()
                .put("ok", false)
                .put("error", failure.message ?: "HOST_ERROR")
                .put("code", (failure as? Plugin2InvocationDenied)?.code ?: "PLUGIN2_HOST_ERROR")
        }
    }
}
