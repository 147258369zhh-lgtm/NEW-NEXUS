package io.github.mangi.nexo.fork.tasks

import android.app.Application
import io.github.mangi.nexo.storage.DatabaseRegistry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36, 37], application = Application::class)
class AutomationMigrationTest {
    private val context get() = RuntimeEnvironment.getApplication()

    @Before
    fun setup() {
        DatabaseRegistry.deleteAllForTests(context)
    }

    @After
    fun close() {
        DatabaseRegistry.deleteAllForTests(context)
    }

    @Test
    fun taskScheduleAndQueuedRunSurviveAutomationV1Reopen() = runBlocking(Dispatchers.IO) {
        val original = AgentTaskDatabase.get(context)
        val ids = AgentTaskRepository(original.agentTaskDao(), clock = { 1000 }).create(
            AgentTaskDraft(
                "已有计划",
                AgentTaskRunKind.CHAT,
                "default",
                "读取项目资料",
                schedule = AgentScheduleRule(AgentScheduleKind.INTERVAL, 1000, intervalMinutes = 60),
                missedRunPolicy = MissedRunPolicy.RUN_ONCE,
            ),
        )
        val run = AgentTaskRepository(original.agentTaskDao(), clock = { 1000 }).runNow(ids.definitionId)!!

        DatabaseRegistry.closeAllForTests(context)
        val reopened = AgentTaskDatabase.get(context)
        assertEquals(DatabaseRegistry.AUTOMATION_DB_VERSION, reopened.openHelper.readableDatabase.version)
        assertEquals("已有计划", reopened.agentTaskDao().definition(ids.definitionId)!!.title)
        assertEquals(60L, reopened.agentTaskDao().schedule(ids.scheduleId)!!.intervalMinutes)
        val storedRun = reopened.agentTaskDao().run(run)!!
        assertEquals(AgentTaskState.QUEUED, storedRun.state)
        assertNull(storedRun.a2aAgentId)
        assertNull(storedRun.a2aTaskId)
        assertEquals(0, storedRun.a2aMessageSeq)
        assertNull(storedRun.a2aDeadlineAt)
        assertNull(storedRun.a2aReviewDecision)
        assertTrue(reopened.triggerDao().all().isEmpty())
        assertEquals("{}", reopened.agentTaskDao().schedule(ids.scheduleId)!!.calendarJson)
    }
}
