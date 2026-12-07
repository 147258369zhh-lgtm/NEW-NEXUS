package io.github.mangi.nexo.ui.screens.backup

import android.app.Activity
import android.app.ActivityManager
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Process
import io.github.mangi.nexo.core.AndroidAgentLogger
import io.github.mangi.nexo.core.safeLogType
import io.github.mangi.nexo.fork.a2a.A2AInboundService
import io.github.zhh_lgtm.nexo.kernel.api.ProcessOwnership

/**
 * A separate foreground process closes main and killable child processes before startup restoration.
 * Process eligibility is driven directly by [ProcessOwnership.killableSiblingSuffixesForRestore]
 * (includes :plugin2_sandbox; never kills system-bound :accessibility, :voice, or :recognition).
 */
open class BackupRestartActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val myPid = Process.myPid()
        val previous = intent.getIntExtra("previous_pid", -1)
        if (previous <= 0 || previous == myPid) {
            AndroidAgentLogger.warn("Backup restart received an invalid previous process")
            finishAndRemoveTask()
            return
        }
        AndroidAgentLogger.info("Backup restart closing main and killable child processes before applying restore")
        runCatching { stopService(Intent(this, A2AInboundService::class.java)) }
            .onFailure { AndroidAgentLogger.warn("Backup restart could not stop A2AInboundService: ${it.safeLogType()}") }
        stopKillableChildProcesses(myPid = myPid, mainPid = previous)
        val killed = runCatching { Process.killProcess(previous) }
            .onFailure { AndroidAgentLogger.warn("Backup restart could not close main process: ${it.safeLogType()}") }
            .isSuccess
        if (!killed) {
            finishAndRemoveTask()
            return
        }
        Handler(Looper.getMainLooper()).postDelayed({
            val launch = packageManager.getLaunchIntentForPackage(packageName)
                ?: Intent(this, io.github.mangi.nexo.ui.MainActivity::class.java)
            try {
                startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
            } catch (failure: Exception) {
                AndroidAgentLogger.warn("Backup restart could not reopen Nexo: ${failure.safeLogType()}")
            }
            finishAndRemoveTask()
        }, 700)
    }

    private fun stopKillableChildProcesses(myPid: Int, mainPid: Int) {
        val myUid = Process.myUid()
        val killableSuffixes = ProcessOwnership.killableSiblingSuffixesForRestore()
        val killableExactNames = killableSuffixes.mapTo(hashSetOf()) { "$packageName$it" }
        runCatching {
            val activityManager = getSystemService(ActivityManager::class.java) ?: return
            activityManager.runningAppProcesses.orEmpty().forEach { proc ->
                val isKillable = proc.processName in killableExactNames ||
                    ProcessOwnership.isKillableSiblingProcessForRestore(proc.processName, packageName)
                if (proc.uid == myUid &&
                    proc.pid > 0 &&
                    proc.pid != myPid &&
                    proc.pid != mainPid &&
                    isKillable
                ) {
                    runCatching { Process.killProcess(proc.pid) }
                }
            }
        }.onFailure {
            AndroidAgentLogger.warn("Backup restart child process cleanup failed: ${it.safeLogType()}")
        }
    }
}
