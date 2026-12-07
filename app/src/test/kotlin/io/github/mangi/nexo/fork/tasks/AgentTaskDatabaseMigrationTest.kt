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
@Config(sdk = [36], application = Application::class)
class AgentTaskDatabaseMigrationTest {
    private val context get() = RuntimeEnvironment.getApplication()

    @Before
    fun setUp() {
        DatabaseRegistry.deleteAllForTests(context)
    }

    @After
    fun tearDown() {
        DatabaseRegistry.deleteAllForTests(context)
    }

    @Test
    fun automationV1SchemaIncludesA2ARunColumnsWorkflowCheckpointCalendarAndTriggers() = runBlocking(Dispatchers.IO) {
        val db = AgentTaskDatabase.get(context)
        assertEquals(DatabaseRegistry.AUTOMATION_DB_VERSION, db.openHelper.readableDatabase.version)

        val repo = AgentTaskRepository(db.agentTaskDao(), clock = { 1000L })
        val created = repo.create(
            AgentTaskDraft(
                title = "日历检查",
                runKind = AgentTaskRunKind.CHAT,
                targetId = "default",
                promptTemplate = "汇总待办",
                schedule = AgentScheduleRule(AgentScheduleKind.DAILY, 1000L, localHour = 9, localMinute = 0),
                missedRunPolicy = MissedRunPolicy.RUN_ONCE,
            ),
        )
        val runId = requireNotNull(repo.runNow(created.definitionId))
        db.triggerDao().save(
            AutomationTriggerEntity(
                id = "trg-1",
                definitionId = created.definitionId,
                type = "APP_START",
                source = "app",
                extension = "",
                cooldownSeconds = 60,
                enabled = true,
                cursor = "c1",
                lastFiredAt = 0L,
                detail = "",
            ),
        )

        DatabaseRegistry.closeAllForTests(context)
        val reopened = AgentTaskDatabase.get(context)
        val schedule = requireNotNull(reopened.agentTaskDao().schedule(created.scheduleId))
        assertEquals(AgentScheduleCalendar(), AgentScheduleCalendar.fromJson(schedule.calendarJson))
        val run = requireNotNull(reopened.agentTaskDao().run(runId))
        assertEquals("{}", run.workflowCheckpointJson)
        assertNull(run.a2aDeadlineAt)
        assertNull(run.a2aReviewDecision)
        val trigger = reopened.triggerDao().all().single()
        assertEquals("c1", trigger.cursor)
        assertNull(trigger.matchedAt)
        assertTrue(reopened.agentTaskDao().definitionsNow().isNotEmpty())
    }
}
