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
import org.json.JSONObject
import java.io.File
import java.util.UUID
import java.util.concurrent.CompletableFuture
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/**
 * Binds to [Plugin2SandboxService] (`:plugin2_sandbox`, `isolatedProcess="true"`) so third-party
 * QuickJS plugins never run inside Nexo's UI process.
 */
internal class Plugin2QuickJsClient(context: Context) {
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
        timeoutMs: Long = 25_000L,
        memoryBytes: Long = 48L * 1024L * 1024L,
        hostHandler: (String, JSONObject) -> JSONObject,
    ): JSONObject {
        val owner = io.github.mangi.nexo.agent.runtime.RuntimeInvocationScope.controller
        GATE.acquire()
        try {
            return invokeSandbox(code, handler, args, preferences, timeoutMs, memoryBytes, owner, hostHandler)
        } finally {
            GATE.release()
        }
    }

    private fun invokeSandbox(
        code: String,
        handler: String,
        args: JSONObject,
        preferences: JSONObject,
        timeoutMs: Long,
        memoryBytes: Long,
        owner: io.github.mangi.nexo.agent.runtime.AgentRunController?,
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

            val callback = object : Binder() {
                override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
                    if (code != Plugin2SandboxService.HOST_INVOKE) return super.onTransact(code, data, reply, flags)
                    data.enforceInterface(Plugin2SandboxService.HOST_DESCRIPTOR)
                    require(getCallingUid() == sandboxUid) { "PLUGIN2_HOST_CALLER_INVALID" }
                    val method = requireNotNull(data.readString())
                    val params = JSONObject(requireNotNull(data.readString()))
                    val res = runCatching {
                        check(owner?.isOnDeviceOnly != true) { "PLUGIN2_ON_DEVICE_ONLY" }
                        if (method == Plugin2SandboxService.CHECK_ACCESS) JSONObject().put("ok", true)
                        else hostHandler(method, params)
                    }
                        .getOrElse {
                            JSONObject().put("ok", false).put("error", it.message ?: "HOST_ERROR")
                                .put("code", (it as? Plugin2InvocationDenied)?.code ?: "PLUGIN2_HOST_ERROR")
                        }
                    reply?.writeNoException()
                    reply?.writeString(res.toString())
                    return true
                }
            }

            val input = Parcel.obtain()
            val output = Parcel.obtain()
            val restriction = owner?.onDeviceProcessingRequired {
                val cancel = Parcel.obtain()
                try {
                    cancel.writeInterfaceToken(Plugin2SandboxService.DESCRIPTOR)
                    cancel.writeStrongBinder(callback)
                    service.transact(Plugin2SandboxService.CANCEL, cancel, null, IBinder.FLAG_ONEWAY)
                } finally { cancel.recycle() }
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
                        owner?.throwIfStopped()
                        throw Plugin2CallUnconfirmed(failure)
                    }
                    check(owner?.isOnDeviceOnly != true) { "PLUGIN2_ON_DEVICE_ONLY" }
                    return checkNotNull(receipt) { "PLUGIN2_SANDBOX_TRANSACT_FAILED" }
                }
            } finally {
                restriction?.close()
                input.recycle()
                output.recycle()
            }
        } finally {
            tmpPayload.delete()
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

    private companion object {
        val GATE = Semaphore(2)
    }
}
