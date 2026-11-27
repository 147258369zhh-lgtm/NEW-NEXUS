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

/**
 * Binds to [Plugin2SandboxService] (`:plugin2_sandbox`, `isolatedProcess="true"`) so third-party
 * QuickJS plugins never run inside Nexo's UI process.
 */
internal class Plugin2QuickJsClient(context: Context) {
    private val appContext = context.applicationContext
    private val lock = Any()
    private var endpoint: IBinder? = null
    private var connected: CompletableFuture<IBinder>? = null
    private var bound = false

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName, service: IBinder) {
            synchronized(lock) {
                endpoint = service
                connected?.complete(service)
            }
        }

        override fun onServiceDisconnected(name: ComponentName) {
            synchronized(lock) {
                endpoint = null
                connected?.completeExceptionally(IllegalStateException("PLUGIN2_SANDBOX_DISCONNECTED"))
                connected = CompletableFuture()
            }
        }

        override fun onBindingDied(name: ComponentName) = resetBinding()
        override fun onNullBinding(name: ComponentName) = resetBinding()

        private fun resetBinding() {
            synchronized(lock) {
                endpoint = null
                connected?.completeExceptionally(IllegalStateException("PLUGIN2_SANDBOX_DEAD"))
                connected = null
                if (bound) {
                    bound = false
                    runCatching { appContext.unbindService(this) }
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
        GATE.acquire()
        val tmpPayload = File.createTempFile("p2_qjs_", ".json", appContext.cacheDir)
        try {
            val payload = JSONObject()
                .put("code", code)
                .put("handler", handler)
                .put("args", args)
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
                    val res = runCatching { hostHandler(method, params) }
                        .getOrElse { JSONObject().put("ok", false).put("error", it.message ?: "HOST_ERROR") }
                    reply?.writeNoException()
                    reply?.writeString(res.toString())
                    return true
                }
            }

            val input = Parcel.obtain()
            val output = Parcel.obtain()
            try {
                ParcelFileDescriptor.open(tmpPayload, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                    input.writeInterfaceToken(Plugin2SandboxService.DESCRIPTOR)
                    input.writeTypedObject(pfd, 0)
                    input.writeStrongBinder(callback)
                    input.writeLong(timeoutMs)
                    input.writeLong(memoryBytes)
                    check(service.transact(Plugin2SandboxService.INVOKE, input, output, 0)) {
                        "PLUGIN2_SANDBOX_TRANSACT_FAILED"
                    }
                    output.readException()
                    return JSONObject(requireNotNull(output.readString()))
                }
            } finally {
                input.recycle()
                output.recycle()
            }
        } finally {
            tmpPayload.delete()
            GATE.release()
        }
    }

    private fun connect(): IBinder {
        val future = synchronized(lock) {
            endpoint?.takeIf { it.isBinderAlive }?.let { return it }
            connected ?: CompletableFuture<IBinder>().also { f ->
                connected = f
                bound = appContext.bindIsolatedService(
                    Intent(appContext, Plugin2SandboxService::class.java),
                    Context.BIND_AUTO_CREATE,
                    "p2_${UUID.randomUUID().toString().replace('-', '_')}",
                    appContext.mainExecutor,
                    connection,
                )
                if (!bound) f.completeExceptionally(IllegalStateException("PLUGIN2_SANDBOX_BIND_FAILED"))
            }
        }
        return future.get(10, TimeUnit.SECONDS)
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
