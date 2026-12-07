package io.github.mangi.nexo.data.repository

import io.github.zhh_lgtm.nexo.memory.AgentMemoryScope
import io.github.mangi.nexo.agent.memory.MemoryReviewRepository
import io.github.mangi.nexo.agent.memory.MemoryJob
import io.github.zhh_lgtm.nexo.memory.SubjectMemory
import io.github.mangi.nexo.data.datastore.SettingsDataStore
import io.github.mangi.nexo.data.db.ConversationEntity
import io.github.mangi.nexo.data.db.NexoDatabase
import io.github.mangi.nexo.fork.learning.LearningDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class MemoryBackupTest {
    private val context = RuntimeEnvironment.getApplication()
    @Before fun reset() {
        NexoDatabase.closeForTests(); io.github.mangi.nexo.storage.DatabaseRegistry.deleteAllForTests(context)
        LearningDatabase.closeForTests(); io.github.mangi.nexo.storage.DatabaseRegistry.deleteAllForTests(context)
        SettingsDataStore.init(context); ProviderRepository.init(context, testProviderApiKeyCipher()); AgentMemoryRepository.init(context)
        runBlocking { SettingsDataStore.setSelection(null, null); SettingsDataStore.setOfficialModelCatalogRevision(0) }
    }
    @After fun close() { LearningDatabase.closeForTests(); NexoDatabase.closeForTests() }

    @Test fun structuredEntriesRoundTripWithScopeEvidenceExpiryAndReviewState() = runBlocking(Dispatchers.IO) {
        val db = LearningDatabase.get(context)
        val repo = MemoryReviewRepository(db, { 1000 })
        val pending = requireNotNull(repo.propose(AgentMemoryScope.project("sample"), "project", "项目框架",
            "项目使用 Kotlin 和 Compose", "项目使用 Kotlin 和 Compose", "conversation:sample"))
        val active = requireNotNull(repo.propose(AgentMemoryScope.task("sample"), "task", "验收标准",
            "本阶段只验证记忆功能", "本阶段只验证记忆功能", "task:sample", 3000))
        repo.decide(active.id, active.updatedAt, "confirm")
        val expected = db.memoryDao().entries().sortedBy { it.id }
        val output = ByteArrayOutputStream()
        NexoBackupRepository.export(context, output)
        val doc = Json.decodeFromString<NexoBackupDocument>(output.toString("UTF-8"))
        assertEquals(expected, doc.memoryEntries.sortedBy { it.id })
        db.memoryDao().clearEntries()
        db.memoryDao().insertJob(MemoryJob("old-source", "conversation:old", "global", "old private text", 1000))
        NexoBackupRepository.import(context, ByteArrayInputStream(output.toByteArray()))
        assertEquals(expected, db.memoryDao().entries().sortedBy { it.id })
        assertTrue(db.memoryDao().jobs().isEmpty())
        assertEquals("butler_approved", db.memoryDao().entry(pending.id)?.status)
        assertEquals("active", db.memoryDao().entry(active.id)?.status)
    }

    @Test fun forgottenMemoryRestoresOnlyAFingerprintAndCannotBeExtractedAgain() = runBlocking(Dispatchers.IO) {
        val db = LearningDatabase.get(context)
        val repo = MemoryReviewRepository(db) { 1000L }
        val owner = SubjectMemory.access(meetingId = "round-trip")
        val content = "演示地点设在银杏花园"
        val row = requireNotNull(repo.propose(owner.owner, "core", "演示地点", content, content, "fixture", explicitlyRequested = true))
        assertEquals(listOf(row.id), repo.search(owner.readable, "银杏花园").map { it.id })
        assertEquals(1, repo.forget(owner.owner, "演示地点"))
        val output = ByteArrayOutputStream()
        NexoBackupRepository.export(context, output)
        assertFalse(output.toString("UTF-8").contains(content))
        NexoBackupRepository.import(context, ByteArrayInputStream(output.toByteArray()))
        val marker = requireNotNull(db.memoryDao().entry(row.id))
        assertEquals("forgotten", marker.status)
        assertEquals(row.fingerprint, marker.fingerprint)
        assertEquals(listOf("", "", "", ""), listOf(marker.topic, marker.content, marker.evidence, marker.source))
        assertTrue(repo.search(owner.readable, "银杏花园").isEmpty())
        assertNull(repo.propose(owner.owner, "core", "演示地点", content, content, "background"))
    }

    @Test fun shortGlobalPreferenceAndItsPredecessorSurviveBackupRoundTrip() = runBlocking(Dispatchers.IO) {
        val db = LearningDatabase.get(context)
        val repo = MemoryReviewRepository(db) { 1000L }
        val shared = AgentMemoryScope.GLOBAL
        val owner = SubjectMemory.access(conversationId = "backup-source")
        suspend fun write(evidence: String, id: String) = requireNotNull(
            (SubjectMemory.command(evidence, owner.readable) as SubjectMemory.Command.Write).let {
                repo.propose(it.scope, it.layer, it.topic, it.content, evidence, "${owner.owner.key}/message:$id",
                    explicitlyRequested = true, correction = it.correction, exactTopicCorrection = it.correction)
            })
        val before = write("全局记住（长期）：语言 = 中文", "first")
        val after = write("全局更正记忆：语言 = 日语", "second")
        val output = ByteArrayOutputStream()
        NexoBackupRepository.export(context, output)
        db.memoryDao().clearEntries()
        NexoBackupRepository.import(context, ByteArrayInputStream(output.toByteArray()))
        assertEquals(after, repo.active(listOf(shared)).single())
        assertEquals(before.id, after.supersedes)
        assertEquals("superseded", repo.entry(before.id)?.status)
        assertEquals(before.source, repo.entry(before.id)?.source)
    }

    @Test fun invalidMemoryMetadataIsRejectedBeforeReplacingExistingData() = runBlocking(Dispatchers.IO) {
        val db = LearningDatabase.get(context)
        val repo = MemoryReviewRepository(db, { 1000 })
        val original = requireNotNull(repo.propose(AgentMemoryScope.GLOBAL, "core", "回复语言",
            "以后请使用中文回答", "以后请使用中文回答", "conversation:a"))
        val dao = NexoDatabase.get(context).conversationDao()
        dao.insertConversations(listOf(ConversationEntity("keep", "keep", false, createdAt = 1, updatedAt = 1)))
        val invalid = listOf(original.copy(scope = "project:../outside"), original.copy(status = "unreviewed-active"), original.copy(status = "forgotten"),
            original.copy(updatedAt = 0), original.copy(expiresAt = 0), original.copy(topic = " "), original.copy(fingerprint = "bad"))
        for (entry in invalid) {
            val document = NexoBackupDocument(exportedAt = 0, memoryEntries = listOf(entry))
            try {
                NexoBackupRepository.import(context, ByteArrayInputStream(Json.encodeToString(document).toByteArray()))
                fail("Invalid memory accepted: $entry")
            } catch (_: NexoBackupException) { }
            assertEquals(listOf(original), db.memoryDao().entries())
            assertEquals(listOf("keep"), dao.conversationIdentities().map { it.id })
        }
    }
}
