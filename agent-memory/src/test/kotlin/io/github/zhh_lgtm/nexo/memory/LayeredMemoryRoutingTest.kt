package io.github.zhh_lgtm.nexo.memory

import org.junit.Assert.*
import org.junit.Test

class LayeredMemoryRoutingTest {
    private val access = SubjectMemory.access(conversationId = "chat-a", projectId = "nexo")

    @Test fun explicitLongTermPreferenceIsSeparateFromTemporaryAndQuotedSpeech() {
        val result = requireNotNull(LayeredMemoryRouting.preference("以后报告优先用 Markdown", access.readable))
        assertEquals(AgentMemoryScope.GLOBAL, result.scope)
        assertEquals("报告格式", result.topic)
        assertEquals("core", result.layer)
        assertTrue(result.correction)
        val invalid = listOf("这次报告用 Markdown", "以后这个项目报告优先用 Markdown", "以后报告用 Markdown？",
            "他说：以后报告优先用 Markdown", "以后报告优先用 Markdown\nAPI key: secret")
        invalid.forEach { assertNull(it, LayeredMemoryRouting.preference(it, access.readable)) }
        assertNull(LayeredMemoryRouting.preference("以后报告优先用 Markdown", listOfNotNull(access.subject)))
    }

    @Test fun explicitProjectWritesFailClosedAndCorrectionsStayInScope() {
        val write = SubjectMemory.command("项目记住：验证方法=离线跑小样例", access.readable) as SubjectMemory.Command.Write
        assertEquals(access.project, write.scope)
        assertEquals("project", write.layer)
        assertNull(SubjectMemory.command("项目记住：验证方法=离线跑小样例", SubjectMemory.access(conversationId = "chat-b").readable))
        val edit = SubjectMemory.command("项目更正记忆：验证方法=执行专项测试", access.readable) as SubjectMemory.Command.Write
        assertTrue(edit.correction)
        assertEquals(access.project, edit.scope)
        val forget = SubjectMemory.command("个人忘记：报告格式", access.readable) as SubjectMemory.Command.Forget
        assertEquals(AgentMemoryScope.GLOBAL, forget.scope)
    }

    @Test fun activeWorkIsLocalAndExpiresAndExperienceNeverFallsBackToGlobal() {
        val working = requireNotNull(LayeredMemoryRouting.workingNote("下一步：等待审核", access.readable))
        assertEquals(access.subject, working.scope)
        assertEquals("working", working.layer)
        assertEquals(86_400_002L, MemoryAutomationPolicy.layerExpiry(working.layer, working.scope, 30, 2L))
        assertNull(LayeredMemoryRouting.workingNote("下一步：等待审核", listOf(AgentMemoryScope.GLOBAL)))
        assertEquals(access.project, LayeredMemoryRouting.experienceScope(access))
        assertEquals(access.subject, LayeredMemoryRouting.experienceScope(access.copy(project = null)))
        assertNull(LayeredMemoryRouting.experienceScope(SubjectMemory.access()))
    }
}
