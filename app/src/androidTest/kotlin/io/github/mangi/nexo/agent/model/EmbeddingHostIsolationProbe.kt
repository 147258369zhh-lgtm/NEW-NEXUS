package io.github.mangi.nexo.agent.model

import android.app.Activity
import android.app.Instrumentation
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Bundle
import android.os.IBinder
import android.os.Process
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Confirms the embedding Binder host can die and restart without taking down the target process. */
class EmbeddingHostIsolationProbe : Instrumentation() {
    override fun onCreate(arguments: Bundle?) { super.onCreate(arguments); start() }

    override fun onStart() {
        val report = Bundle()
        val context = targetContext
        val connections = mutableListOf<ServiceConnection>()
        try {
            val appPid = Process.myPid()
            val first = bindHost(context, connections)
            val firstPid = first.host.pid()
            val processName = first.host.processName()
            check(processName == "${context.packageName}:embedding") { "EMBEDDING_HOST_WRONG_PROCESS:$processName" }
            check(firstPid != appPid) { "EMBEDDING_HOST_PID_NOT_ISOLATED:host=$firstPid app=$appPid" }
            val dead = CountDownLatch(1)
            first.binder.linkToDeath({ dead.countDown() }, 0)
            Process.killProcess(firstPid)
            check(dead.await(10, TimeUnit.SECONDS)) { "EMBEDDING_HOST_BINDER_DID_NOT_DIE" }
            check(!first.binder.isBinderAlive) { "EMBEDDING_HOST_BINDER_STILL_ALIVE" }
            check(Process.myPid() == appPid) { "EMBEDDING_APP_PROCESS_DIED_WITH_HOST" }
            val replacement = bindHost(context, connections)
            val replacementPid = replacement.host.pid()
            check(replacement.host.processName() == "${context.packageName}:embedding") {
                "EMBEDDING_REPLACEMENT_WRONG_PROCESS"
            }
            check(replacementPid != firstPid && replacementPid != appPid) {
                "EMBEDDING_HOST_RESTART_FAILED:first=$firstPid replacement=$replacementPid app=$appPid"
            }
            check(Process.myPid() == appPid) { "EMBEDDING_APP_PROCESS_CHANGED_AFTER_RESTART" }
            report.putString("result", "PASS")
            report.putString("process_name", processName)
            report.putInt("app_pid", appPid)
            report.putInt("host_pid", firstPid)
            report.putInt("replacement_host_pid", replacementPid)
            report.putBoolean("binder_death_observed", true)
            report.putBoolean("app_process_survived", true)
            finish(Activity.RESULT_OK, report)
        } catch (failure: Throwable) {
            report.putString("result", "FAIL")
            report.putString("error", failure.message ?: failure.javaClass.simpleName)
            finish(Activity.RESULT_CANCELED, report)
        } finally {
            connections.forEach { connection -> runCatching { context.unbindService(connection) } }
        }
    }

    private fun bindHost(context: Context, connections: MutableList<ServiceConnection>): BoundHost {
        val ready = CountDownLatch(1)
        var connected: IEmbeddingHost? = null
        var binder: IBinder? = null
        val connection = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName, service: IBinder) {
                binder = service
                connected = IEmbeddingHost.Stub.asInterface(service)
                ready.countDown()
            }
            override fun onServiceDisconnected(name: ComponentName) = Unit
        }
        connections += connection
        check(context.bindService(Intent(context, EmbeddingHostService::class.java), connection, Context.BIND_AUTO_CREATE)) {
            "EMBEDDING_HOST_BIND_FAILED"
        }
        check(ready.await(15, TimeUnit.SECONDS)) { "EMBEDDING_HOST_BIND_TIMEOUT" }
        return BoundHost(requireNotNull(connected), requireNotNull(binder))
    }

    private data class BoundHost(val host: IEmbeddingHost, val binder: IBinder)
}
