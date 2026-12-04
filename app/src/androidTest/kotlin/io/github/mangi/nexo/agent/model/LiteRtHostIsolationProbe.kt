package io.github.mangi.nexo.agent.model

import android.app.Activity
import android.app.Instrumentation
import android.os.Bundle
import android.os.Process
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking

/** Checks Binder process containment and rebind without loading a model or changing user data. */
class LiteRtHostIsolationProbe : Instrumentation() {
    override fun onCreate(arguments: Bundle?) { super.onCreate(arguments); start() }

    override fun onStart() {
        val report = Bundle()
        val result = try {
            runBlocking {
                val appPid = Process.myPid()
                val death = CountDownLatch(1)
                val firstPid = LiteRtBoundHostClient.bind(targetContext) { death.countDown() }.use { host ->
                    check(host.hostProcessName == "${targetContext.packageName}:litert")
                    check(host.hostPid != appPid)
                    Process.killProcess(host.hostPid)
                    check(death.await(10, TimeUnit.SECONDS) && !host.alive) { "LITERT_HOST_DEATH_NOT_OBSERVED" }
                    host.hostPid
                }
                val replacementPid = LiteRtBoundHostClient.bind(targetContext) {}.use { replacement ->
                    check(replacement.alive && replacement.hostPid != firstPid && replacement.hostPid != appPid)
                    replacement.hostPid
                }
                check(Process.myPid() == appPid)
                report.putString("result", "PASS")
                report.putInt("app_pid", appPid)
                report.putInt("host_pid", firstPid)
                report.putInt("replacement_host_pid", replacementPid)
            }
            Activity.RESULT_OK
        } catch (failure: Throwable) {
            report.putString("result", "FAIL")
            report.putString("error", failure.message ?: failure.javaClass.simpleName)
            Activity.RESULT_CANCELED
        }
        finish(result, report)
    }
}
