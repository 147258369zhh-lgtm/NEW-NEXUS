package io.github.mangi.nexo.fork.tasks

import android.app.Activity
import android.app.Instrumentation
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.room.withTransaction
import io.github.mangi.nexo.agent.runtime.AgentRuntimeWire
import kotlinx.coroutines.runBlocking

class TaskRebootProbe : Instrumentation() {
    private var phase: String? = null

    override fun onCreate(arguments: Bundle?) {
        super.onCreate(arguments)
        phase = arguments?.getString("phase")
        start()
    }

    override fun onStart() {
        val receipt = Bundle()
        val status = try {
            check(Build.HARDWARE in setOf("ranchu", "goldfish")) { "Dedicated emulator required" }
            runBlocking { probe(receipt) }
            Activity.RESULT_OK
        } catch (failure: Throwable) {
            receipt.putString("failure", android.util.Log.getStackTraceString(failure))
            Activity.RESULT_CANCELED
        }
        finish(status, receipt)
    }

    private suspend fun probe(receipt: Bundle) {
        val context = targetContext
        val db = AgentTaskDatabase.get(context)
        val dao = db.agentTaskDao()
        val boot = Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT)
        val idle = phase == "seed-idle" || phase == "verify-idle"
        val fixture = context.getSharedPreferences(if (idle) "idle_probe_only" else "reboot_probe_only", 0)
        val results = AgentTaskResultStore(context)
        receipt.putInt("boot", boot)
        if (phase == "seed" || phase == "seed-idle") {
            check(!fixture.contains("run")) { "Previous fixture still present" }
            val now = System.currentTimeMillis()
            val leaseEnd = now + 45_000
            val owner = "probe-before-reboot"
            db.withTransaction {
                val ids = AgentTaskRepository(dao, clock = { now }).create(AgentTaskDraft(
                    title = "Reboot recovery fixture", runKind = AgentTaskRunKind.CHAT, targetId = "default",
                    promptTemplate = "Fixture", schedule = AgentScheduleRule(AgentScheduleKind.ONCE, now),
                    missedRunPolicy = MissedRunPolicy.RUN_ONCE,
                ))
                dao.materializeDueSchedules(now, runIdFactory = { java.util.UUID.randomUUID().toString() },
                    attentionIdFactory = { java.util.UUID.randomUUID().toString() })
                val claim = requireNotNull(dao.claimNextQueued(owner, now, leaseEnd))
                check(claim.definitionId == ids.definitionId)
                val runtime = java.util.UUID.randomUUID().toString()
                check(dao.markRunning(claim.runId, owner, runtime, now, leaseEnd))
                results.save(claim.runId, AgentRuntimeWire.RunResult(runtime, true, "fixture completed"))
                check(fixture.edit().putString("run", claim.runId).putString("runtime", runtime)
                    .putString("definition", ids.definitionId).putInt("boot", boot).commit())
                receipt.putString("run", claim.runId)
                receipt.putString("before", requireNotNull(dao.run(claim.runId)).state.name)
            }
            AgentTaskWorkScheduler.refreshNextDeadline(context)
        } else {
            val seededAtBoot = fixture.getInt("boot", -1)
            check(seededAtBoot >= 0 && ((phase == "verify" && boot > seededAtBoot) ||
                (phase == "verify-idle" && boot == seededAtBoot)))
            val id = requireNotNull(fixture.getString("run", null))
            val runtime = requireNotNull(fixture.getString("runtime", null))
            val run = requireNotNull(dao.run(id))
            val events = dao.events(id)
            receipt.putString("run", id)
            receipt.putString("after", run.state.name)
            receipt.putString("events", events.joinToString(",") { it.eventType })
            check(run.state == AgentTaskState.SUCCEEDED && run.resultRef == runtime)
            check(dao.lease(id) == null && dao.runsForDefinition(run.definitionId).single().id == id)
            check(events.count { it.eventType == "STARTED" } == 1)
            check(events.count { it.eventType == "RECEIPT_RECOVERED_SUCCEEDED" } == 1)
            check(results.read(runtime, id)?.content == "fixture completed")
            receipt.putString("verified", "original result, one start, lease cleared")
            check(fixture.edit().clear().commit())
        }
    }
}
