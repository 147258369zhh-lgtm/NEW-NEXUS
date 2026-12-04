package io.github.mangi.nexo.agent.plugin2

import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.ServiceConnection
import android.os.Binder
import android.os.DeadObjectException
import android.os.IBinder
import android.os.Parcel
import android.os.ParcelFileDescriptor
import io.github.mangi.nexo.agent.runtime.AgentRunController
import io.github.mangi.nexo.agent.runtime.RuntimeInvocationScope
import org.json.JSONObject
import java.util.concurrent.Executor
import java.util.concurrent.TimeoutException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
class Plugin2QuickJsClientTest {
    private val context = BindingContext()
    private val client = Plugin2QuickJsClient(context)
    private val component = ComponentName(context, Plugin2SandboxService::class.java)

    @Test fun failedBindsAllowAnotherAttempt() {
        context.bind = { false }
        assertEquals("PLUGIN2_SANDBOX_BIND_FAILED", assertThrows(IllegalStateException::class.java) { client.connect(0) }.message)
        context.bind = { throw SecurityException("bind rejected") }
        assertThrows(SecurityException::class.java) { client.connect(0) }
        connectWith(Binder())
        assertEquals(3, context.connections.size)
    }

    @Test fun processDisconnectReconnectsOnTheSameBinding() {
        connectWith(Binder())
        val connection = context.connections.single()
        connection.onServiceDisconnected(component)
        val replacement = Binder()
        connection.onServiceConnected(component, replacement)
        assertSame(replacement, client.connect(0))
        assertEquals(1, context.connections.size)
        assertEquals(emptyList<ServiceConnection>(), context.unbound)
    }

    @Test fun deadBinderBeforeDisconnectCallbackRequiresFreshBinding() {
        var alive = true
        connectWith(object : IBinder by Binder() {
            override fun isBinderAlive() = alive
        })
        val old = context.connections.single()
        alive = false
        val replacement = Binder()
        connectWith(replacement)
        old.onServiceDisconnected(component)
        old.onServiceConnected(component, Binder())
        old.onBindingDied(component)
        assertSame(replacement, client.connect(0))
        assertEquals(listOf(old), context.unbound)
    }

    @Test fun timeoutAndTerminalCallbacksReleaseTheirOwnBinding() {
        context.bind = { true }
        assertThrows(TimeoutException::class.java) { client.connect(0) }
        connectWith(Binder())
        context.connections.last().onNullBinding(component)
        connectWith(Binder())
        context.connections.last().onBindingDied(component)
        connectWith(Binder())
        assertEquals(4, context.connections.size)
        assertEquals(context.connections.dropLast(1), context.unbound)
    }

    @Test fun tighteningParentCancelsOnlyTheActiveQuickJsCall() {
        val parent = AgentRunController()
        var active: IBinder? = null
        var cancelled: IBinder? = null
        var invocations = 0
        connectWith(object : IBinder by Binder() {
            override fun transact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
                data.setDataPosition(0)
                data.enforceInterface(Plugin2SandboxService.DESCRIPTOR)
                when (code) {
                    Plugin2SandboxService.HELLO -> {
                        requireNotNull(reply).writeNoException()
                        reply.writeInt(android.os.Process.myUid() + 1)
                    }
                    Plugin2SandboxService.INVOKE -> {
                        data.readTypedObject(ParcelFileDescriptor.CREATOR)?.close()
                        active = requireNotNull(data.readStrongBinder())
                        if (++invocations == 1) parent.requireOnDeviceProcessing()
                        requireNotNull(reply).writeNoException()
                        reply.writeString("""{"ok":true}""")
                    }
                    Plugin2SandboxService.CANCEL -> cancelled = data.readStrongBinder()
                    else -> error("Unexpected sandbox operation")
                }
                reply?.setDataPosition(0)
                return true
            }
        })
        fun invoke(owner: AgentRunController) = RuntimeInvocationScope.withController(owner) {
            client.invoke("", "handler", JSONObject(), JSONObject()) { _, _ -> error("Unexpected host call") }
        }
        assertEquals("PLUGIN2_ON_DEVICE_ONLY", assertThrows(IllegalStateException::class.java) {
            invoke(AgentRunController(parent))
        }.message)
        assertSame(active, cancelled)
        assertEquals(true, invoke(AgentRunController()).getBoolean("ok"))
        org.junit.Assert.assertNotSame(active, cancelled)
    }

    @Test fun lostBinderReceiptDoesNotReplayAfterReconnect() {
        var invocations = 0
        fun service(loseReceipt: Boolean) = object : IBinder by Binder() {
            override fun transact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
                data.setDataPosition(0)
                data.enforceInterface(Plugin2SandboxService.DESCRIPTOR)
                val output = requireNotNull(reply)
                when (code) {
                    Plugin2SandboxService.HELLO -> {
                        output.writeNoException()
                        output.writeInt(android.os.Process.myUid() + 1)
                    }
                    Plugin2SandboxService.INVOKE -> {
                        data.readTypedObject(ParcelFileDescriptor.CREATOR)?.close()
                        invocations++
                        if (loseReceipt) throw DeadObjectException()
                        output.writeNoException()
                        output.writeString("""{"ok":true}""")
                    }
                    else -> error("Unexpected sandbox operation")
                }
                output.setDataPosition(0)
                return true
            }
        }
        fun invoke() = client.invoke("", "handler", JSONObject(), JSONObject()) { _, _ -> error("Unexpected host call") }
        connectWith(service(loseReceipt = true))
        assertThrows(Plugin2CallUnconfirmed::class.java) { invoke() }
        assertEquals(1, invocations)
        val connection = context.connections.single()
        connection.onServiceDisconnected(component)
        connection.onServiceConnected(component, service(loseReceipt = false))
        assertEquals(1, invocations)
        assertEquals(true, invoke().getBoolean("ok"))
        assertEquals(2, invocations)
    }

    private fun connectWith(service: IBinder) {
        context.bind = { it.onServiceConnected(component, service); true }
        assertSame(service, client.connect(0))
    }

    private class BindingContext : ContextWrapper(RuntimeEnvironment.getApplication()) {
        val connections = mutableListOf<ServiceConnection>()
        val unbound = mutableListOf<ServiceConnection>()
        lateinit var bind: (ServiceConnection) -> Boolean

        override fun getApplicationContext(): Context = this
        override fun bindIsolatedService(service: Intent, flags: Int, instanceName: String,
            executor: Executor, conn: ServiceConnection): Boolean {
            connections.add(conn)
            return bind(conn)
        }
        override fun unbindService(conn: ServiceConnection) {
            unbound.add(conn)
        }
    }
}
