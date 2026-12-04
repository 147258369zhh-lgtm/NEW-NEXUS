package io.github.mangi.nexo.agent.runtime

import android.app.Application
import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
class RuntimePhaseMetricsTest {
    @Test fun applicationTeardownDrainsAcceptedWritesAndRejectsLateCallbacks() = runBlocking(Dispatchers.IO) {
        val app = RuntimeEnvironment.getApplication()
        AgentMetricsDatabase.closeForTests()
        app.deleteDatabase(AgentMetricsDatabase.NAME)
        try {
            AgentRunMetricsStore.init(app)
            RuntimePhaseMetrics.record(app, RuntimePhase.TASK_QUEUE, 17, RuntimePhaseOutcome.SUCCESS, "before")
            app.onTerminate()
            RuntimePhaseMetrics.record(app, RuntimePhase.TASK_QUEUE, 18, RuntimePhaseOutcome.SUCCESS, "after")
            AgentMetricsDatabase.closeForTests()
            val stored = AgentMetricsDatabase.get(app).dao().phasesFlow(0, Long.MAX_VALUE).first()
            assertEquals(listOf("before"), stored.map { it.runId })
            assertEquals(17L, stored.single().elapsedMs)
        } finally {
            AgentMetricsDatabase.closeForTests()
            app.deleteDatabase(AgentMetricsDatabase.NAME)
        }
        Unit
    }

    private fun row(elapsed: Long, outcome: RuntimePhaseOutcome = RuntimePhaseOutcome.SUCCESS, at: Long = 100) =
        RuntimePhaseSample(phase = RuntimePhase.AUTH_RESOURCE.name, completedAt = at, elapsedMs = elapsed, outcome = outcome.name)

    @Test fun medianUsesSuccessfulSamplesAndMissingIsNotZero() {
        val rows = listOf(row(10), row(30), row(900, RuntimePhaseOutcome.TIMED_OUT), row(10, RuntimePhaseOutcome.CANCELLED),
            row(7, RuntimePhaseOutcome.FAILURE).copy(phase = RuntimePhase.APPROVAL_WAIT.name))
        val summaries = summarizeRuntimePhases(rows).associateBy { it.phase }
        assertEquals(RuntimePhaseSummary(RuntimePhase.AUTH_RESOURCE, 4, 1, 20), summaries[RuntimePhase.AUTH_RESOURCE])
        assertEquals(RuntimePhaseSummary(RuntimePhase.APPROVAL_WAIT, 1, 1, null), summaries[RuntimePhase.APPROVAL_WAIT])
    }

    @Test fun phaseTableMigratesAndRespectsDateWindowAndRetention() = runBlocking(Dispatchers.IO) {
        val context: Context = RuntimeEnvironment.getApplication()
        AgentMetricsDatabase.closeForTests()
        context.deleteDatabase(AgentMetricsDatabase.NAME)
        try {
            val db = AgentMetricsDatabase.get(context)
            val sqlite = db.openHelper.writableDatabase
            sqlite.execSQL("DROP TABLE metric_runtime_phases")
            sqlite.version = 4
            AgentMetricsDatabase.closeForTests()
            val migrated = AgentMetricsDatabase.get(context)
            assertEquals(6, migrated.openHelper.readableDatabase.version)
            with(migrated.dao()) {
                insertPhase(row(8, at = 3))
                insertPhase(row(10, at = 10))
                insertPhase(row(12, at = 15))
                assertEquals(listOf(12L, 10L), phasesFlow(10, 20).first().map { it.elapsedMs })
                prunePhases(1)
                assertEquals(listOf(12L), phasesFlow(0, 20).first().map { it.elapsedMs })
                clearPhases()
                assertTrue(phasesFlow(0, 20).first().isEmpty())
            }
        } finally { AgentMetricsDatabase.closeForTests(); context.deleteDatabase(AgentMetricsDatabase.NAME) }
        Unit
    }

    @Test fun versionFiveRowsRemainUnassignedAndNewSamplesBelongOnlyToTheirRuntimeRecord() = runBlocking(Dispatchers.IO) {
        val context: Context = RuntimeEnvironment.getApplication()
        AgentMetricsDatabase.closeForTests()
        context.deleteDatabase(AgentMetricsDatabase.NAME)
        try {
            val sqlite = AgentMetricsDatabase.get(context).openHelper.writableDatabase
            sqlite.execSQL("DROP TABLE metric_runtime_phases")
            AgentMetricsDatabase.MIGRATION_4_5.migrate(sqlite)
            sqlite.execSQL("INSERT INTO metric_runtime_phases(phase,completedAt,elapsedMs,outcome) VALUES ('TASK_QUEUE',10,4,'SUCCESS')")
            sqlite.version = 5
            AgentMetricsDatabase.closeForTests()
            val dao = AgentMetricsDatabase.get(context).dao()
            assertNull(dao.phasesFlow(0, 20).first().single().runId)
            val run = AgentRunMetricsRecord("r1", "r1", "", "scheduled_task", "chat", "", "", "", "",
                1, 20, 20, 19, "succeeded", 1, 0, io.github.zhh_lgtm.nexo.metrics.AgentRunMetrics())
            dao.putRun(run)
            dao.putRun(run.copy(recordId = "r1:local-reply"))
            dao.insertPhase(row(7).copy(runId = "r1"))
            dao.insertPhase(row(11).copy(runId = "r2"))
            val main = requireNotNull(dao.detail("r1")).toMetricsView()
            assertEquals(listOf(7L), main.phases.map { it.elapsedMs })
            assertTrue(requireNotNull(dao.detail("r1:local-reply")).phases.isEmpty())
            val output = java.io.ByteArrayOutputStream()
            io.github.zhh_lgtm.nexo.metrics.RunMetricsDocument.writeDocument(output, listOf(main))
            val exported = org.json.JSONObject(output.toString("UTF-8")).getJSONArray("runs")
                .getJSONObject(0).getJSONArray("phases")
            assertEquals(1, exported.length())
            assertEquals(7L, exported.getJSONObject(0).getLong("elapsed_ms"))
        } finally { AgentMetricsDatabase.closeForTests(); context.deleteDatabase(AgentMetricsDatabase.NAME) }
    }
}
