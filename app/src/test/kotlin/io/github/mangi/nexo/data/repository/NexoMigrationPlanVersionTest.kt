package io.github.mangi.nexo.data.repository

import android.app.Application
import io.github.mangi.nexo.fork.conversations.ConversationExtensionDatabase
import io.github.mangi.nexo.fork.learning.LearningDatabase
import io.github.mangi.nexo.fork.meeting.MeetingDatabase
import io.github.mangi.nexo.fork.tasks.AgentTaskDatabase
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36, 37], application = Application::class)
class NexoMigrationPlanVersionTest {
    private val context get() = RuntimeEnvironment.getApplication()

    @After fun close() {
        io.github.mangi.nexo.data.db.NexoDatabase.closeForTests()
        ConversationExtensionDatabase.closeForTests()
        MeetingDatabase.closeForTests()
        LearningDatabase.closeForTests()
        AgentTaskDatabase.closeForTests()
        io.github.mangi.nexo.fork.projects.ProjectDatabase.closeForTests()
        io.github.mangi.nexo.fork.a2a.A2ADatabase.closeForTests()
        io.github.mangi.nexo.agent.runtime.AgentMetricsDatabase.closeForTests()
    }

    @Test fun migrationInventoryMatchesActualRoomVersionsThatRecentlyChanged() {
        val core = io.github.mangi.nexo.data.db.NexoDatabase.get(context).openHelper.readableDatabase.version
        assertEquals(core, NexoMigrationPlan.entries.single { it.name == "core" }.currentVersion)
        assertEquals(core, NexoMigrationPlan.entries.single { it.name == "mcp_skills" }.currentVersion)
        assertEquals(
            ConversationExtensionDatabase.get(context).openHelper.readableDatabase.version,
            NexoMigrationPlan.entries.single { it.databaseName == "nexo_fork.db" }.currentVersion,
        )
        assertEquals(
            MeetingDatabase.get(context).openHelper.readableDatabase.version,
            NexoMigrationPlan.entries.single { it.databaseName == "nexo_meeting.db" }.currentVersion,
        )
        assertEquals(
            LearningDatabase.get(context).openHelper.readableDatabase.version,
            NexoMigrationPlan.entries.single { it.databaseName == "nexo_learning.db" }.currentVersion,
        )
        assertEquals(
            AgentTaskDatabase.get(context).openHelper.readableDatabase.version,
            NexoMigrationPlan.entries.single { it.databaseName == "nexo_task.db" }.currentVersion,
        )
        assertEquals(
            io.github.mangi.nexo.fork.projects.ProjectDatabase.get(context).openHelper.readableDatabase.version,
            NexoMigrationPlan.entries.single { it.databaseName == "nexo_projects.db" }.currentVersion,
        )
        assertEquals(
            io.github.mangi.nexo.fork.a2a.A2ADatabase.get(context).openHelper.readableDatabase.version,
            NexoMigrationPlan.entries.single { it.databaseName == "nexo_a2a.db" }.currentVersion,
        )
        assertEquals(
            io.github.mangi.nexo.agent.runtime.AgentMetricsDatabase.get(context).openHelper.readableDatabase.version,
            NexoMigrationPlan.entries.single { it.databaseName == "nexo_run_metrics.db" }.currentVersion,
        )
    }
}
