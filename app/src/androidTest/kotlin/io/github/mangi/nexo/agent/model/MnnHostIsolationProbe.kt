package io.github.mangi.nexo.agent.model

import android.app.Activity
import android.app.ActivityManager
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

/** Device probe for process isolation and Binder-death recovery; it deliberately does not load MNN JNI. */
class MnnHostIsolationProbe : Instrumentation() {
    override fun onCreate(arguments: Bundle?) { super.onCreate(arguments); start() }

    override fun onStart() {
        val report = Bundle()
        val context = targetContext
        val connections = mutableListOf<ServiceConnection>()
        try {
            val mainPid = Process.myPid()
            val first = bindHost(context, connections)
            val firstProcessName = first.host.processName()
            val firstHostPid = first.host.pid()
            check(firstProcessName == "${context.packageName}:mnn") { "MNN_HOST_WRONG_PROCESS:$firstProcessName" }
            check(firstHostPid != mainPid) { "MNN_HOST_PID_NOT_ISOLATED:host=$firstHostPid main=$mainPid" }

            val binderDied = CountDownLatch(1)
            first.binder.linkToDeath({ binderDied.countDown() }, 0)
            Process.killProcess(firstHostPid)
            check(binderDied.await(10, TimeUnit.SECONDS)) { "MNN_HOST_BINDER_DID_NOT_DIE" }
            check(!first.binder.isBinderAlive) { "MNN_HOST_BINDER_STILL_ALIVE" }
            check(Process.myPid() == mainPid) { "MNN_MAIN_PROCESS_DIED_WITH_HOST" }

            val replacement = bindHost(context, connections)
            val replacementPid = replacement.host.pid()
            check(replacement.host.processName() == "${context.packageName}:mnn") { "MNN_REPLACEMENT_WRONG_PROCESS" }
            check(replacementPid != firstHostPid && replacementPid != mainPid) {
                "MNN_HOST_RESTART_FAILED:first=$firstHostPid replacement=$replacementPid main=$mainPid"
            }
            check(Process.myPid() == mainPid) { "MNN_MAIN_PROCESS_CHANGED_AFTER_RESTART" }

            report.putString("result", "PASS")
            report.putString("process_name", firstProcessName)
            report.putInt("main_pid", mainPid)
            report.putInt("host_pid", firstHostPid)
            report.putInt("replacement_host_pid", replacementPid)
            report.putBoolean("binder_death_observed", true)
            report.putBoolean("main_process_survived", true)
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
        var connected: IMnnHost? = null
        var binder: IBinder? = null
        val connection = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName, service: IBinder) {
                binder = service
                connected = IMnnHost.Stub.asInterface(service)
                ready.countDown()
            }
            override fun onServiceDisconnected(name: ComponentName) = Unit
        }
        connections += connection
        check(context.bindService(Intent(context, MnnHostService::class.java), connection, Context.BIND_AUTO_CREATE)) {
            "MNN_HOST_BIND_FAILED"
        }
        check(ready.await(15, TimeUnit.SECONDS)) { "MNN_HOST_BIND_TIMEOUT" }
        return BoundHost(requireNotNull(connected), requireNotNull(binder))
    }

    private data class BoundHost(val host: IMnnHost, val binder: IBinder)
}
