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
            assertEquals(5, migrated.openHelper.readableDatabase.version)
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
}
