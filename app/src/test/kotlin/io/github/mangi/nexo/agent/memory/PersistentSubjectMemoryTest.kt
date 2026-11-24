package io.github.mangi.nexo.agent.memory

import android.app.Application
import io.github.mangi.nexo.agent.model.AgentModelClient
import io.github.mangi.nexo.data.datastore.SettingsDataStore
import io.github.mangi.nexo.data.repository.AgentMemoryRepository
import io.github.mangi.nexo.fork.learning.LearningDatabase
import io.github.zhh_lgtm.nexo.memory.SubjectMemory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
class PersistentSubjectMemoryTest {
    @Test fun humanCommandsSurviveReopenWithOwnerAndRevisionHistoryIntact() = runBlocking(Dispatchers.IO) {
        val context = RuntimeEnvironment.getApplication()
        val chat = SubjectMemory.access(conversationId = "same")
        val room = SubjectMemory.access(conversationId = "same", meetingId = "same")
        val others = listOf(SubjectMemory.access(conversationId = "other"), SubjectMemory.access(meetingId = "other"))
        val topic = "delivery-format"
        val old = "表格"
        val latest = "编号列表"
        val chatOnly = "outline with appendices"
        val roomOnly = "use annotated diagrams"
        val docs = listOf(chat to "private chat attachment", room to "private room attachment")
        fun source(owner: SubjectMemory.Access, id: String) = "${owner.owner.key}/message:$id"
        suspend fun send(owner: SubjectMemory.Access, id: String, message: String) = MemoryAutomationCapture.capture(
            context, id, source(owner, id), message, owner.readable)
        fun reopen() {
            LearningDatabase.closeForTests()
            AgentMemoryRepository.resetForTests(context)
        }
        suspend fun prompt(owner: SubjectMemory.Access) = TaskMemoryContextLoader.build(context, owner.readable, "unrelated", 32000).coreContent
        fun find(owner: SubjectMemory.Access): List<JSONObject> {
            val call = AgentModelClient.ToolCall("search", "memory_search", JSONObject().put("query", topic).toString())
            val result = JSONObject(MemorySearchTool(context, owner.readable).execute(call).content)
            assertTrue(result.toString(), result.getBoolean("ok"))
            assertFalse(result.getBoolean("partial"))
            val entries = result.getJSONArray("entries")
            return (0 until entries.length()).map(entries::getJSONObject)
        }
        reopen()
        context.deleteDatabase("nexo_learning.db")
        context.getSharedPreferences("nexo_memory_automation", 0).edit().putBoolean("extract", false).commit()
        SettingsDataStore.init(context)
        SettingsDataStore.updateSettings { it.copy(memoryEnabled = true) }
        try {
            docs.forEach { (owner, text) -> AgentMemoryRepository.replaceAll(owner.owner, "# 核心记忆\n$text") }
            send(chat, "shared", "全局记住（长期）：$topic = $old")
            send(chat, "local-chat", "记住：$topic = $chatOnly")
            send(room, "local-room", "记住：$topic = $roomOnly")
            reopen()
            val original = find(others.first()).single()
            assertEquals("long_term", original.getString("layer"))
            assertEquals(old, original.getString("content"))
            assertTrue(original.isNull("expires_at"))
            assertTrue(old in prompt(others.last()))
            val malformedRoom = SubjectMemory.access(conversationId = "same", meetingId = "../invalid")
            assertEquals(setOf(old), find(malformedRoom).map { it.getString("content") }.toSet())
            assertFalse(chatOnly in prompt(malformedRoom))

            val command = "全局更正记忆：$topic = $latest"
            send(room, "revision", command)
            // A distinct human message revising to the same value has its own provenance.
            send(chat, "restated", command)
            send(chat, "shared", "全局记住（长期）：$topic = $old") // replay of old run cannot revive it
            reopen()
            val current = find(others.last()).single()
            assertEquals(latest, current.getString("content"))
            assertEquals("long_term", current.getString("layer"))
            assertEquals(source(chat, "restated"), current.getString("source"))
            assertEquals(command, current.getString("evidence"))
            val repo = MemoryReviewRepository.open(context)
            val head = requireNotNull(repo.entry(current.getString("id")))
            assertEquals(head.supersedes, current.getJSONArray("supersedes").getString(0))
            val correction = requireNotNull(repo.entry(head.supersedes))
            assertEquals(source(room, "revision"), correction.source)
            assertEquals("superseded", correction.status)
            assertEquals(original.getString("id"), correction.supersedes)
            val first = requireNotNull(repo.entry(correction.supersedes))
            assertEquals("superseded", first.status)
            assertEquals(source(chat, "shared"), first.source)
            assertEquals(old, first.content)
            for (owner in listOf(chat, room) + others) {
                val text = prompt(owner)
                assertTrue(latest in text)
                assertFalse(old in text)
                assertEquals(owner == chat, chatOnly in text)
                assertEquals(owner == room, roomOnly in text)
                docs.forEach { (subject, doc) -> assertEquals(owner == subject, doc in text) }
                val expected = listOfNotNull(latest, chatOnly.takeIf { owner == chat }, roomOnly.takeIf { owner == room })
                assertEquals(expected.toSet(), find(owner).map { it.getString("content") }.toSet())
            }
        } finally {
            LearningDatabase.closeForTests()
        }
    }
}
