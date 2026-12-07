package io.github.mangi.nexo.agent.memory

import android.app.Application
import io.github.mangi.nexo.agent.runtime.AgentEvent
import io.github.mangi.nexo.data.datastore.SettingsDataStore
import io.github.mangi.nexo.data.repository.AgentMemoryRepository
import io.github.mangi.nexo.fork.learning.LearningDatabase
import io.github.zhh_lgtm.nexo.memory.AgentMemoryScope
import io.github.zhh_lgtm.nexo.memory.SubjectMemory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
class NexoLayeredMemoryWorkspaceTest {
    @Test fun routesPersistsReplacesAndProjectsFourLayersWithoutCrossingSubjects() = runBlocking(Dispatchers.IO) {
        val context = RuntimeEnvironment.getApplication()
        AgentMemoryRepository.resetForTests(context)
        LearningDatabase.closeForTests()
        io.github.mangi.nexo.storage.DatabaseRegistry.deleteAllForTests(context)
        context.getSharedPreferences("nexo_memory_automation", 0).edit().clear().commit()
        SettingsDataStore.init(context)
        try {
            AgentMemoryRepository.setEnabled(true)
            val chat = AgentMemoryScope.conversation("design-a")
            val peer = AgentMemoryScope.conversation("design-b")
            assertTrue(NexoMemoryWorkspace.assignProject(context, chat, "Nexo").contains("已加入"))
            val project = requireNotNull(NexoMemoryWorkspace.projectBinding(context, chat).projectId)
            val access = SubjectMemory.access(conversationId = "design-a", projectId = project)
            suspend fun capture(key: String, text: String) = MemoryAutomationCapture.capture(
                context, key, "${chat.key}/message:$key", text, access.readable
            )
            assertNotNull(capture("p1", "以后报告优先用 Markdown"))
            assertNotNull(capture("p2", "以后报告优先用表格"))
            assertNotNull(capture("project", "项目记住：验收约定=离线跑小样例"))
            assertNotNull(capture("work", "下一步：等待设计确认"))
            val start = AgentEvent.ToolStarted(1, "read", "read_file", "must-not-be-stored")
            val finish = AgentEvent.ToolFinished(1, "read", "read_file", "private-result", 0, 0,
                success = false, failureCode = "FILE_NOT_FOUND")
            assertTrue(NexoMemoryWorkspace.lessons(listOf(finish)).isEmpty())
            assertTrue(NexoMemoryWorkspace.lessons(listOf(start, finish.copy(effectUnknown = true))).isEmpty())
            repeat(2) {
                NexoMemoryWorkspace.consumeRunFeedback(context, "proof-run", access.project, "读取文件后核对结果",
                    listOf(start, finish), completed = true)
            }
            LearningDatabase.closeForTests()
            val repository = MemoryReviewRepository(LearningDatabase.get(context))
            val entries = repository.active(access.readable)
            assertEquals(setOf("core", "project", "working", "experience"), entries.map { it.layer }.toSet())
            assertEquals(4, entries.size)
            assertFalse(entries.any { "Markdown" in it.content || "private-result" in it.evidence })
            assertTrue(NexoMemoryWorkspace.feedback(context).single().title.contains("1 条"))
            val sameChat = TaskMemoryContextLoader.build(context, access.readable, "继续", 32_000).coreContent
            assertTrue("等待设计确认" in sameChat && "离线跑小样例" in sameChat && "表格" in sameChat)
            val unrelated = TaskMemoryContextLoader.build(context, SubjectMemory.access(conversationId = "design-b").readable,
                "文件未找到", 32_000).coreContent
            assertTrue("表格" in unrelated)
            assertFalse("等待设计确认" in unrelated || "离线跑小样例" in unrelated || "文件定位校验" in unrelated)
            NexoMemoryWorkspace.assignProject(context, peer, "nexo")
            assertEquals(project, NexoMemoryWorkspace.projectBinding(context, peer).projectId)
            val sameProject = TaskMemoryContextLoader.build(context, SubjectMemory.access(conversationId = "design-b", projectId = project).readable,
                "文件未找到", 32_000).coreContent
            assertTrue("文件定位校验" in sameProject && "离线跑小样例" in sameProject)
            assertFalse("等待设计确认" in sameProject)
            assertNotNull(capture("forget", "个人忘记：报告格式"))
            assertFalse("表格" in TaskMemoryContextLoader.build(context, access.readable, "继续", 32_000).coreContent)
            NexoMemoryWorkspace.assignProject(context, peer, "退出")
            assertNull(NexoMemoryWorkspace.projectBinding(context, peer).projectId)
        } finally {
            LearningDatabase.closeForTests()
            AgentMemoryRepository.resetForTests(context)
        }
    }
}

