package io.github.mangi.nexo.data.repository

import io.github.zhh_lgtm.nexo.metrics.AgentTokenPrice
import io.github.mangi.nexo.application.conversation.AgentConversationStore
import android.app.Application
import android.content.Context
import org.json.JSONObject
import android.database.sqlite.SQLiteDatabase
import io.github.mangi.nexo.data.datastore.SettingsDataStore
import io.github.mangi.nexo.data.db.NexoDatabase
import io.github.mangi.nexo.data.model.ConversationSubject
import io.github.mangi.nexo.data.model.OpenAiCompatibleProviderSetting
import io.github.mangi.nexo.agent.runtime.AgentMetricsDatabase
import io.github.mangi.nexo.agent.runtime.AgentRunMetricsStore
import io.github.mangi.nexo.agent.runtime.AgentRunTelemetry
import io.github.mangi.nexo.agent.runtime.AgentRuntimeWire
import io.github.mangi.nexo.agent.runtime.AgentEvent
import io.github.mangi.nexo.agent.runtime.AgentTokenUsage
import io.github.mangi.nexo.agent.model.AgentModelClient
import io.github.mangi.nexo.fork.a2a.A2ADatabase
import io.github.mangi.nexo.fork.conversations.ConversationExtensionDatabase
import io.github.mangi.nexo.fork.conversations.ConversationExtensionRepository
import io.github.mangi.nexo.data.db.ConversationEntity
import io.github.mangi.nexo.data.db.ConversationBranchEntity
import io.github.mangi.nexo.data.db.ConversationBranchSetupEntity
import io.github.mangi.nexo.fork.projects.ProjectDatabase
import io.github.mangi.nexo.fork.projects.ProjectRepository
import io.github.mangi.nexo.fork.projects.ProjectDraft
import io.github.mangi.nexo.fork.projects.ProjectSubjectType
import kotlinx.coroutines.Dispatchers
import io.github.mangi.nexo.fork.learning.LearningDatabase
import io.github.mangi.nexo.fork.meeting.MeetingDatabase
import io.github.mangi.nexo.fork.meeting.MeetingParticipantDraft
import io.github.mangi.nexo.fork.meeting.MeetingRepository
import io.github.mangi.nexo.fork.meeting.MeetingRoomStatus
import io.github.mangi.nexo.fork.meeting.MeetingToolActivity
import io.github.mangi.nexo.fork.meeting.MeetingToolPhase
import io.github.mangi.nexo.fork.meeting.MeetingStreamActivity
import io.github.mangi.nexo.fork.meeting.MeetingStreamPhase
import io.github.mangi.nexo.fork.meeting.toUiState
import io.github.mangi.nexo.ui.screens.meeting.conversationTimeline
import io.github.mangi.nexo.ui.model.ToolActivityMessageUi
import io.github.mangi.nexo.ui.model.ToolActivityStatusUi
import kotlinx.coroutines.flow.first
import io.github.mangi.nexo.fork.tasks.AgentTaskDatabase
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import java.util.zip.ZipEntry
import javax.crypto.spec.SecretKeySpec
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.SQLiteMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class NexoFullBackupArchiveTest {
    private val context: Context = RuntimeEnvironment.getApplication()

    @Test fun configurationBackupRestoresNotebookDatabaseVersionsAndAttachments() = runBlocking {
        val database = io.github.mangi.nexo.agent.workflow.NotebookDatabase.get(context)
        val notes = io.github.mangi.nexo.agent.workflow.NotebookRepository(context, database)
        notes.initialize()
        val audio = notes.saveAudio(byteArrayOf(1, 2, 3))
        val first = notes.save(io.github.mangi.nexo.agent.workflow.NotepadEntry("backup-proof", 1234, "original", listOf(audio))).entry
        val saved = notes.save(first.copy(text = "saved note"), true, "AI 修改前").entry
        val folder = notes.createFolder("笔记备份")
        notes.mutate(setOf(saved.id), "move", folder.id)
        val expected = notes.read(saved.id)!!
        val output = ByteArrayOutputStream()
        NexoFullBackupArchive.export(context, output, includeAppFiles = false)
        notes.save(expected.copy(text = "changed note"))
        NexoFullBackupArchive.import(context, ByteArrayInputStream(output.toByteArray()))
        closeDatabases()
        assertTrue(NexoFullBackupArchive.applyPendingRestore(context))
        val restored = io.github.mangi.nexo.agent.workflow.NotebookRepository(context)
        restored.initialize()
        assertEquals(expected, restored.read(expected.id))
        assertEquals(1, restored.versions(expected.id).size)
        assertTrue(restored.attachment(audio).readBytes().contentEquals(byteArrayOf(1, 2, 3)))
        assertEquals(folder.id, restored.read(expected.id)?.folderId)
    }

    @Test fun configurationBackupRestoresSkillFilesRegistryAndMetadata() = runBlocking {
        val root = File(context.filesDir, "skills/backup-proof").apply { mkdirs() }
        val skill = File(root, "SKILL.md").apply { writeText("saved skill") }
        val asset = File(root, "assets/proof.txt").apply { parentFile!!.mkdirs(); writeText("saved asset") }
        val provenance = io.github.mangi.nexo.agent.skill.SkillProvenance("backup-proof", "source", "Source", "git")
        val provenanceStore = io.github.mangi.nexo.agent.skill.SkillProvenanceStore(context)
        provenanceStore.record(provenance)
        val versionStore = io.github.mangi.nexo.agent.skill.SkillVersionStore(context)
        val version = io.github.mangi.nexo.agent.skill.SkillVersionBackup(
            "version-00000000-0000-0000-0000-000000000001", "backup-proof", "Proof", "source", "Source", "git",
            createdAt = 1L, archiveSha256 = "a".repeat(64), sizeBytes = 7L,
        )
        versionStore.record(version)
        versionStore.archiveFile(version).apply { parentFile!!.mkdirs(); writeText("archive") }
        val recipe = io.github.mangi.nexo.agent.skill.SkillRecipe("backup-proof", "global", "Proof", "description", "body", "tool", updatedAt = 1L)
        LearningDatabase.get(context).skillEvolutionDao().save(recipe)
        val dao = io.github.mangi.nexo.data.db.NexoDatabase.get(context).skillDao()
        dao.upsertRegistryEntry(io.github.mangi.nexo.data.db.SkillRegistryEntity("backup-proof", false, "user", "installed"))
        val archive = ByteArrayOutputStream()
        NexoFullBackupArchive.export(context, archive, includeAppFiles = false)
        skill.writeText("changed skill"); asset.writeText("changed asset")
        provenanceStore.remove("backup-proof")
        versionStore.delete(version.id)
        LearningDatabase.get(context).skillEvolutionDao().save(recipe.copy(body = "changed body"))
        dao.upsertRegistryEntry(io.github.mangi.nexo.data.db.SkillRegistryEntity("backup-proof", true, "user", "installed"))
        NexoFullBackupArchive.import(context, ByteArrayInputStream(archive.toByteArray()))
        closeDatabases()
        assertTrue(NexoFullBackupArchive.applyPendingRestore(context))
        assertEquals("saved skill", skill.readText())
        assertEquals("saved asset", asset.readText())
        assertEquals(provenance, provenanceStore.readAll()["backup-proof"])
        assertEquals(version, versionStore.readAll().single { it.id == version.id })
        assertEquals("archive", versionStore.archiveFile(version).readText())
        assertEquals(recipe, LearningDatabase.get(context).skillEvolutionDao().recipe("backup-proof"))
        assertFalse(io.github.mangi.nexo.data.db.NexoDatabase.get(context).skillDao().registryEntries().single { it.skillId == "backup-proof" }.enabled)
    }

    @Test fun legacyConfigurationScopeRemainsAcceptedWithoutNotepad() = runBlocking {
        val noteDir = File(context.filesDir, "independent-notepad")
        noteDir.deleteRecursively()
        val archive = ByteArrayOutputStream()
        NexoFullBackupArchive.export(context, archive, includeAppFiles = false)
        val legacy = changeManifest(archive.toByteArray()) { manifest ->
            manifest.copy(schemaVersion = 5, fileScopes = manifest.fileScopes!!.filterNot { it == "files/independent-notepad" })
        }
        assertNotNull(NexoFullBackupArchive.inspect(context, ByteArrayInputStream(legacy)))
    }

    @Test fun configurationBackupCanExcludeNotepadWithoutOverwritingIt() = runBlocking {
        val note = File(context.filesDir, "independent-notepad/entries.json").apply { parentFile!!.mkdirs(); writeText("before") }
        val archive = ByteArrayOutputStream()
        NexoFullBackupArchive.export(context, archive, includeAppFiles = false, includeNotepad = false)
        note.writeText("current")
        NexoFullBackupArchive.import(context, ByteArrayInputStream(archive.toByteArray()))
        closeDatabases()
        assertTrue(NexoFullBackupArchive.applyPendingRestore(context))
        assertEquals("current", note.readText())
    }

    @Test fun fullBackupExcludingNotepadPreservesCurrentNotesAndRestoresOtherFiles() = runBlocking {
        val note = File(context.filesDir, "independent-notepad/attachments/note.txt").apply { parentFile!!.mkdirs(); writeText("old note") }
        val other = File(context.filesDir, "backup-option-proof.txt").apply { writeText("saved file") }
        val archive = ByteArrayOutputStream()
        NexoFullBackupArchive.export(context, archive, includeAppFiles = true, includeNotepad = false)
        ZipInputStream(ByteArrayInputStream(archive.toByteArray())).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                assertFalse(entry.name.startsWith("data/files/independent-notepad"))
            }
        }
        note.writeText("current note")
        File(context.filesDir, "independent-notepad/empty").mkdirs()
        other.writeText("changed file")
        NexoFullBackupArchive.import(context, ByteArrayInputStream(archive.toByteArray()))
        closeDatabases()
        assertTrue(NexoFullBackupArchive.applyPendingRestore(context))
        assertEquals("current note", note.readText())
        assertTrue(File(context.filesDir, "independent-notepad/empty").isDirectory)
        assertEquals("saved file", other.readText())
    }

    @Test fun preservingNotepadDoesNotFollowItsLinks() = runBlocking {
        val external = File(context.cacheDir, "notepad-external").apply { mkdirs() }
        File(external, "secret").writeText("outside")
        val noteDir = File(context.filesDir, "independent-notepad").apply { mkdirs() }
        val link = File(noteDir, "external-link").toPath()
        try { java.nio.file.Files.createSymbolicLink(link, external.toPath())
        } catch (failure: Exception) { org.junit.Assume.assumeNoException("Host cannot create symlinks", failure) }
        val archive = ByteArrayOutputStream()
        NexoFullBackupArchive.export(context, archive, includeAppFiles = true, includeNotepad = false)
        NexoFullBackupArchive.import(context, ByteArrayInputStream(archive.toByteArray()))
        closeDatabases()
        assertTrue(NexoFullBackupArchive.applyPendingRestore(context))
        assertTrue(java.nio.file.Files.isSymbolicLink(link))
        assertEquals(external.toPath(), java.nio.file.Files.readSymbolicLink(link))
        assertEquals("outside", File(external, "secret").readText())
    }

    @Test fun oldLayoutCannotReplaceCurrentNotepad() = runBlocking {
        File(context.filesDir, "independent-notepad").deleteRecursively()
        val archive = ByteArrayOutputStream()
        NexoFullBackupArchive.export(context, archive, includeLocalModelFiles = true)
        val legacy = changeManifest(archive.toByteArray()) { it.copy(schemaVersion = 7) }
        val note = File(context.filesDir, "independent-notepad/note.txt").apply { parentFile!!.mkdirs(); writeText("current") }
        assertTrue(NexoFullBackupArchive.inspect(context, ByteArrayInputStream(legacy)).inspectionOnly)
        assertTrue(runCatching { NexoFullBackupArchive.import(context, ByteArrayInputStream(legacy)) }.exceptionOrNull() is NexoBackupException)
        assertFalse(NexoFullBackupArchive.hasPendingRestore(context))
        assertEquals("current", note.readText())
    }

    @Test fun interruptedPreserveRestoreRollsBackAndCanBeImportedAgain() = runBlocking {
        val note = File(context.filesDir, "independent-notepad/note.txt").apply { parentFile!!.mkdirs(); writeText("current") }
        val archive = ByteArrayOutputStream()
        NexoFullBackupArchive.export(context, archive, includeAppFiles = true, includeNotepad = false)
        closeDatabases()
        val control = File(context.dataDir, "nexo_restore_control").apply { mkdirs() }
        val rollbackFiles = File(control, "rollback/files")
        rollbackFiles.parentFile!!.mkdirs()
        java.nio.file.Files.move(context.filesDir.toPath(), rollbackFiles.toPath())
        File(context.dataDir, "files").mkdirs()
        File(control, "rollback-roots.json").writeText(JSONObject().put("version", 1)
            .put("selected", org.json.JSONArray(listOf("files")))
            .put("original", org.json.JSONArray(listOf("files"))).toString())
        File(control, "state").writeText("applying")
        assertFalse(NexoFullBackupArchive.applyPendingRestore(context))
        assertEquals("current", note.readText())
        NexoFullBackupArchive.import(context, ByteArrayInputStream(archive.toByteArray()))
        closeDatabases()
        assertTrue(NexoFullBackupArchive.applyPendingRestore(context))
        assertEquals("current", note.readText())
    }

    @Test fun configurationBackupRestoresControlFilesAndKeepsUnselectedModelsAndWorkspaceFiles() = runBlocking {
        val workflow = File(context.filesDir, "workflow-state/configuration-proof.json").apply { parentFile!!.mkdirs(); writeText("saved-control") }
        val note = File(context.filesDir, "independent-notepad/entries.json").apply { parentFile!!.mkdirs(); writeText("saved-note") }
        val attachment = File(context.filesDir, "independent-notepad/attachments/sample.bin").apply { parentFile!!.mkdirs(); writeText("saved-attachment") }
        val index = File(context.filesDir, "local_models/index-v1.json").apply { parentFile!!.mkdirs(); writeText("saved-index") }
        val linuxSources = File(context.filesDir, "linux-environment/sources.json").apply { parentFile!!.mkdirs(); writeText("{\"version\":1,\"sources\":[]}") }
        val model = File(context.filesDir, "local_models/models/do-not-replace.bin").apply { parentFile!!.mkdirs(); writeText("saved-model") }
        val work = File(context.filesDir, "terminal-user/workspace/user-report.md").apply { parentFile!!.mkdirs(); writeText("saved-report") }
        File(context.filesDir, "workspace-artifacts.json").writeText("[]")
        val packages = io.github.mangi.nexo.agent.packages.CapabilityPackageStore(context)
        packages.ensureBuiltinTime()
        val originalPackage = packages.list().single()
        val packageState = io.github.mangi.nexo.agent.packages.PackageStateStore(context)
        packageState.invoke(originalPackage.id, org.json.JSONObject().put("action", "put").put("key", "release-proof")
            .put("value", "saved-plugin-state").put("expectedRevision", 0), writable = true)
        val machineOnly = listOf("events.db", "events.db-wal", "widget-bindings.json").map {
            File(context.filesDir, "capability-packages/$it").apply { writeText("device-private-pending-state") }
        }
        val backup = ByteArrayOutputStream()
        NexoFullBackupArchive.export(context, backup, includeAppFiles = false)
        var manifest: NexoFullBackupManifest? = null
        ZipInputStream(ByteArrayInputStream(backup.toByteArray())).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                assertFalse(entry.name.contains("do-not-replace.bin") || entry.name.contains("user-report.md"))
                assertFalse(machineOnly.any { privateFile -> entry.name == "data/files/capability-packages/${privateFile.name}" })
                if (entry.name == "manifest.json") manifest = NexoBackupJsonStreams.json.decodeFromString(zip.readBytes().toString(Charsets.UTF_8))
            }
        }
        assertTrue(manifest!!.fileScopes!!.contains("files/local_models/index-v1.json"))
        assertTrue(manifest!!.fileScopes!!.contains("files/capability-packages"))
        assertTrue(manifest!!.fileScopes!!.contains("files/linux-environment"))
        assertTrue(manifest!!.fileScopes!!.contains("files/independent-notepad"))
        assertTrue(manifest!!.entries.any { it.path.endsWith("workflow-state/configuration-proof.json") })
        workflow.writeText("changed-control"); index.writeText("changed-index"); linuxSources.writeText("changed-sources")
        note.writeText("changed-note"); attachment.writeText("changed-attachment")
        model.writeText("keep-current-model"); work.writeText("keep-current-report")
        packages.configure(originalPackage.id, enabled = false, memoryMb = 32)
        packageState.clear(originalPackage.id)
        packageState.invoke(originalPackage.id, org.json.JSONObject().put("action", "put").put("key", "release-proof")
            .put("value", "changed-plugin-state").put("expectedRevision", 0), writable = true)
        assertEquals("changed-plugin-state", packageState.invoke(originalPackage.id, org.json.JSONObject().put("key", "release-proof"), writable = false).getString("value"))
        val result = NexoFullBackupArchive.import(context, ByteArrayInputStream(backup.toByteArray()))
        assertTrue(result.restartRequired)
        closeDatabases()
        assertTrue(NexoFullBackupArchive.applyPendingRestore(context))
        assertTrue(machineOnly.none(File::exists))
        assertEquals("saved-control", workflow.readText())
        assertEquals("saved-note", note.readText())
        assertEquals("saved-attachment", attachment.readText())
        assertEquals("saved-index", index.readText())
        assertEquals("{\"version\":1,\"sources\":[]}", linuxSources.readText())
        assertEquals("keep-current-model", model.readText())
        assertEquals("keep-current-report", work.readText())
        assertTrue(packages.list().single().enabled)
        assertEquals(64, packages.list().single().memoryMb)
        assertTrue(packages.scripts(originalPackage).getString("main.js").contains("format_time"))
        assertEquals("saved-plugin-state", packageState.invoke(originalPackage.id, org.json.JSONObject().put("key", "release-proof"), writable = false).getString("value"))
        val outside = changeManifest(backup.toByteArray()) { it.copy(fileScopes = listOf("files/terminal-user")) }
        assertTrue(runCatching { NexoFullBackupArchive.inspect(context, ByteArrayInputStream(outside)) }.isFailure)
    }

    @Test fun fullArchiveWithoutModelsRestoresOtherFilesAndPreservesLiveLibrary() = runBlocking {
        val index = File(context.filesDir, "local_models/index-v1.json").apply { parentFile!!.mkdirs(); writeText("saved-index") }
        val weights = File(context.filesDir, "local_models/models/fixture.bin").apply { parentFile!!.mkdirs(); writeText("saved-weights") }
        val download = File(context.filesDir, "local_models/downloads/fixture.part").apply { parentFile!!.mkdirs(); writeText("saved-download") }
        val notebook = File(context.filesDir, "independent-notepad/entries.json").apply { parentFile!!.mkdirs(); writeText("saved-note") }
        val other = File(context.filesDir, "other-data/return.txt").apply { parentFile!!.mkdirs(); writeText("saved-other") }
        val archive = ByteArrayOutputStream()
        NexoFullBackupArchive.export(context, archive, includeAppFiles = true, includeNotepad = false)
        fun paths(bytes: ByteArray): Set<String> = ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
            generateSequence { zip.nextEntry }.map { it.name }.toSet()
        }
        assertTrue(paths(archive.toByteArray()).none { it.startsWith("data/files/local_models/") })
        assertTrue("data/files/other-data/return.txt" in paths(archive.toByteArray()))

        val withModels = ByteArrayOutputStream()
        NexoFullBackupArchive.export(context, withModels, includeAppFiles = false, includeLocalModelFiles = true)
        assertTrue("data/files/local_models/models/fixture.bin" in paths(withModels.toByteArray()))
        assertTrue("data/files/local_models/downloads/fixture.part" in paths(withModels.toByteArray()))
        assertFalse("data/files/other-data/return.txt" in paths(withModels.toByteArray()))
        NexoFullBackupArchive.inspect(context, ByteArrayInputStream(withModels.toByteArray()))
        val mismatched = changeManifest(withModels.toByteArray()) { it.copy(preserveLocalModels = true) }
        assertTrue(runCatching { NexoFullBackupArchive.inspect(context, ByteArrayInputStream(mismatched)) }.isFailure)

        other.writeText("edited-other"); index.writeText("live-index"); weights.writeText("live-weights")
        download.writeText("live-download"); notebook.writeText("live-note")
        assertTrue(NexoFullBackupArchive.import(context, ByteArrayInputStream(archive.toByteArray())).restartRequired)
        assertTrue(paths(File(context.dataDir, "nexo_restore_control/pre-restore.nexo-backup").readBytes())
            .none { it.startsWith("data/files/local_models/") })
        closeDatabases()
        assertTrue(NexoFullBackupArchive.applyPendingRestore(context))
        assertEquals("saved-other", other.readText())
        assertEquals("live-index", index.readText())
        assertEquals("live-weights", weights.readText())
        assertEquals("live-download", download.readText())
        assertEquals("live-note", notebook.readText())
    }

    @Test fun configurationBackupRoundTripsStructuredGoalCompletion() = runBlocking {
        val scope = "goal-backup-proof"
        val store = io.github.mangi.nexo.agent.workflow.GoalPlanNotepadStore.get(context)
        val created = store.goalManage(scope, org.json.JSONObject().put("action", "create").put("objective", "Publish report"))
        val goalId = created.getJSONObject("goal").getString("goal_id")
        val running = store.executionSnapshot(scope).goal!!.copy(
            state = io.github.zhh_lgtm.nexo.kernel.api.GoalState.VERIFYING,
            completionNote = io.github.zhh_lgtm.nexo.kernel.api.GoalCompletionNote(
                coreCriteriaVerified = true,
                missingNoncriticalItems = listOf("optional appendix"),
                impact = "Core report is usable",
                evidence = listOf("validated report file"),
            ),
        )
        val digest = java.security.MessageDigest.getInstance("SHA-256")
            .digest(scope.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it.toInt() and 0xff) }
        val file = File(context.filesDir, "workflow-state/$digest.json")
        file.parentFile!!.mkdirs()
        file.writeText(org.json.JSONObject().put("version", 1).put("scope_id", scope).put("mode", "GOAL")
            .put("updated_at", running.budget.hashCode()).put("plan", org.json.JSONObject.NULL)
            .put("notepad", org.json.JSONObject.NULL).put("goal", org.json.JSONObject()
                .put("goal_id", goalId).put("session_id", scope).put("objective", running.objective)
                .put("constraints", org.json.JSONArray()).put("completion_criteria", org.json.JSONArray())
                .put("completion", org.json.JSONObject().put("core_criteria_verified", true)
                    .put("missing_noncritical_items", org.json.JSONArray().put("optional appendix"))
                    .put("impact", "Core report is usable").put("evidence", org.json.JSONArray().put("validated report file")))
                .put("plan_id", org.json.JSONObject.NULL).put("state", "VERIFYING").put("budget", org.json.JSONObject()
                    .put("soft_rounds", running.budget.softRounds).put("hard_rounds", running.budget.hardRounds)
                    .put("soft_duration_ms", running.budget.softDurationMs).put("hard_duration_ms", running.budget.hardDurationMs)
                    .put("soft_tool_calls", running.budget.softToolCalls).put("hard_tool_calls", running.budget.hardToolCalls)
                    .put("cost_limit_micros", org.json.JSONObject.NULL).put("cost_currency", "USD")))
            .toString())
        val backup = ByteArrayOutputStream()
        NexoFullBackupArchive.export(context, backup, includeAppFiles = false)
        file.writeText("{}")
        NexoFullBackupArchive.import(context, ByteArrayInputStream(backup.toByteArray()))
        closeDatabases()
        assertTrue(NexoFullBackupArchive.applyPendingRestore(context))
        val restored = store.executionSnapshot(scope).goal
        assertEquals(listOf("optional appendix"), restored?.completionNote?.missingNoncriticalItems)
        assertEquals("Core report is usable", restored?.completionNote?.impact)
    }

    @Test fun interruptedActivationRestoresMovedRootsAndRemovesRootsThatDidNotExistBefore() {
        closeDatabases()
        val control = File(context.dataDir, "nexo_restore_control").apply { mkdirs() }
        val original = File(control, "rollback/databases/original-marker").apply { parentFile!!.mkdirs(); writeText("original") }
        val added = File(context.filesDir, "restored-only-marker").apply { parentFile!!.mkdirs(); writeText("uncommitted") }
        File(control, "rollback-roots.json").writeText(JSONObject().put("version", 1)
            .put("selected", org.json.JSONArray(listOf("databases", "files")))
            .put("original", org.json.JSONArray(listOf("databases"))).toString())
        File(control, "state").writeText("applying")
        assertTrue(NexoFullBackupArchive.hasPendingRestore(context))
        assertFalse(NexoFullBackupArchive.applyPendingRestore(context))
        assertFalse(added.exists())
        assertEquals("original", File(context.getDatabasePath("original-marker").path).readText())
        assertFalse(original.exists())
        assertFalse(NexoFullBackupArchive.hasPendingRestore(context))
        assertTrue(NexoFullBackupArchive.restoreResult(context)!!.contains("回退"))
    }

    @Test fun interruptedSelectiveActivationRestoresSiblingsWithoutTouchingModels() {
        closeDatabases()
        val control = File(context.dataDir, "nexo_restore_control").apply { mkdirs() }
        val model = File(context.filesDir, "local_models/models/current.bin").apply { parentFile!!.mkdirs(); writeText("keep") }
        val rolledBack = File(control, "rollback/files/other/preserved").apply { parentFile!!.mkdirs(); writeText("original") }
        val uncommitted = File(context.filesDir, "imported-only/file").apply { parentFile!!.mkdirs(); writeText("new") }
        File(control, "rollback-roots.json").writeText(JSONObject().put("version", 2)
            .put("selected", org.json.JSONArray(listOf("files/other", "files/imported-only")))
            .put("original", org.json.JSONArray(listOf("files/other"))).toString())
        File(control, "state").writeText("applying")
        assertFalse(NexoFullBackupArchive.applyPendingRestore(context))
        assertEquals("keep", model.readText())
        assertEquals("original", File(context.filesDir, "other/preserved").readText())
        assertFalse(uncommitted.exists())
        assertFalse(rolledBack.exists())
    }

    @Before
    fun setUp() {
        AgentRunMetricsStore.flush()
        closeDatabases()
        context.deleteDatabase(AgentMetricsDatabase.NAME)
        context.deleteDatabase("nexo.db")
        context.deleteDatabase("nexo_meeting.db")
        context.deleteDatabase("nexo_fork.db")
        context.deleteDatabase("nexo_learning.db")
        context.deleteDatabase("nexo_task.db")
        context.deleteDatabase("nexo_a2a.db")
        context.deleteDatabase("nexo_projects.db")
        context.deleteDatabase(NexoExecutionStore.DATABASE_NAME)
        File(context.dataDir, "nexo_restore_control").deleteRecursively()
        resetPortableSecretFixtures()
        SettingsDataStore.init(context)
        runBlocking { SettingsDataStore.setSelection(null, null) }
        ProviderRepository.init(context, testProviderApiKeyCipher())
        AgentMemoryRepository.init(context)
    }

    @After
    fun tearDown() {
        File(context.dataDir, "nexo_restore_control").deleteRecursively()
        resetPortableSecretFixtures()
        closeDatabases()
    }

    @Test
    fun inspectRejectsNewerRawDatabaseBeforeAnyRestoreIsStaged() = runBlocking {
        val database = NexoDatabase.get(context).openHelper.writableDatabase
        val originalVersion = database.version
        database.execSQL("PRAGMA user_version = 99")
        val output = ByteArrayOutputStream()
        NexoFullBackupArchive.export(context, output)
        database.execSQL("PRAGMA user_version = $originalVersion")
        val result = runCatching { NexoFullBackupArchive.inspect(context, ByteArrayInputStream(output.toByteArray())) }
        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull()?.message.orEmpty().contains("版本不兼容"))
        assertFalse(NexoFullBackupArchive.hasPendingRestore(context))
    }

    @Test fun pendingRestoreRejectsMetricsVersionMismatchBeforeReplacingLiveFiles() = runBlocking {
        val output = ByteArrayOutputStream()
        NexoFullBackupArchive.export(context, output)
        NexoFullBackupArchive.import(context, ByteArrayInputStream(output.toByteArray()))
        closeDatabases()
        // Leave the archived DB and its hashes intact: only a real SQLite preflight sees the mismatch.
        val file = File(context.dataDir, "nexo_restore_control/staged/manifest.json")
        val json = NexoBackupJsonStreams.json
        val manifest = json.decodeFromString<NexoFullBackupManifest>(file.readText())
        val name = AgentMetricsDatabase.NAME
        val versions = manifest.databaseVersions + (name to manifest.databaseVersions.getValue(name) - 1)
        file.writeText(json.encodeToString(manifest.copy(databaseVersions = versions)))
        val sentinel = File(context.filesDir, "after-staging").apply { writeText("live") }

        val failure = runCatching { NexoFullBackupArchive.applyPendingRestore(context) }.exceptionOrNull()
        assertTrue(failure is NexoBackupException)
        assertEquals("run_metrics 数据库版本与清单不一致", failure?.message)
        assertEquals("live", sentinel.readText())
        assertFalse(NexoFullBackupArchive.hasPendingRestore(context))
    }

    @Test fun durableExecutionFactsRoundTripAndRejectFutureSchema() = runBlocking {
        val request = io.github.zhh_lgtm.nexo.kernel.api.RunRequest(
            io.github.zhh_lgtm.nexo.kernel.api.RunId("backup-ledger-run"),
            io.github.zhh_lgtm.nexo.kernel.api.RunSource.CHAT, io.github.zhh_lgtm.nexo.kernel.api.RunMode.CHAT,
            io.github.zhh_lgtm.nexo.kernel.api.HostId("native-android"))
        NexoExecutionStore.get(context).create(request, 1)
        val reference = "nexo-workflow://scope/plan/plan-1/1#0123456789"
        NexoExecutionStore.get(context).append(request.runId, io.github.zhh_lgtm.nexo.application.api.ExecutionFact(
            "plan:begin", io.github.zhh_lgtm.nexo.kernel.api.RunEventType.WORKFLOW_UPDATE_STARTED, 2,
            itemId = io.github.zhh_lgtm.nexo.kernel.api.ItemId("backup-plan"), toolName = "plan_manage"))
        NexoExecutionStore.get(context).append(request.runId, io.github.zhh_lgtm.nexo.application.api.ExecutionFact(
            "plan", io.github.zhh_lgtm.nexo.kernel.api.RunEventType.PLAN_UPDATED, 2,
            itemId = io.github.zhh_lgtm.nexo.kernel.api.ItemId("backup-plan"), toolName = "plan_manage", success = true, payloadRef = reference))
        val archive = ByteArrayOutputStream()
        NexoFullBackupArchive.export(context, archive, includeAppFiles = false)
        val summary = NexoFullBackupArchive.import(context, ByteArrayInputStream(archive.toByteArray()))
        assertTrue(summary.restartRequired)
        closeDatabases()
        assertTrue(NexoFullBackupArchive.applyPendingRestore(context))
        val restored = NexoExecutionStore.get(context)
        assertEquals(request, restored.find(request.runId)?.request)
        assertEquals(3, restored.timeline(request.runId).size)
        assertEquals(reference, restored.timeline(request.runId).last().event.payloadRef)
        assertEquals(reference, restored.items(request.runId).single().payloadRef)
        restored.writableDatabase.version = NexoExecutionStore.VERSION + 1
        val future = ByteArrayOutputStream()
        NexoFullBackupArchive.export(context, future)
        restored.writableDatabase.version = NexoExecutionStore.VERSION
        assertTrue(runCatching { NexoFullBackupArchive.inspect(context, ByteArrayInputStream(future.toByteArray())) }.isFailure)
        assertFalse(NexoFullBackupArchive.hasPendingRestore(context))
    }

    @Test fun immutableWorkflowRevisionSurvivesFullBackupAndValidatedRestore() = runBlocking {
        val revisions = io.github.mangi.nexo.agent.workflow.WorkflowRevisionStore(context)
        val reference = revisions.save("backup-scope", "notepad", JSONObject().put("revision", 1).put("content", "original private note"))
        val archive = ByteArrayOutputStream()
        NexoFullBackupArchive.export(context, archive, includeAppFiles = true)
        val uri = java.net.URI(reference)
        val source = File(context.filesDir, "workflow-state/revisions/${uri.host}${uri.path}.json")
        assertTrue(source.isFile)
        source.writeText("corrupted after backup")
        assertTrue(runCatching { revisions.read("backup-scope", "notepad", reference) }.isFailure)
        val summary = NexoFullBackupArchive.import(context, ByteArrayInputStream(archive.toByteArray()))
        assertTrue(summary.restartRequired)
        closeDatabases()
        assertTrue(NexoFullBackupArchive.applyPendingRestore(context))
        val restored = io.github.mangi.nexo.agent.workflow.WorkflowRevisionStore(context).read("backup-scope", "notepad", reference)
        assertEquals("original private note", restored.getString("content"))
        assertEquals(1, restored.getLong("revision"))
    }

    @Test fun dynamicBudgetAndOriginalAdmissionBothSurviveBackupAndRestore() = runBlocking {
        val request = io.github.zhh_lgtm.nexo.kernel.api.RunRequest(
            io.github.zhh_lgtm.nexo.kernel.api.RunId("budget-backup"), io.github.zhh_lgtm.nexo.kernel.api.RunSource.GOAL,
            io.github.zhh_lgtm.nexo.kernel.api.RunMode.GOAL, io.github.zhh_lgtm.nexo.kernel.api.HostId("native-android"),
            budget = io.github.zhh_lgtm.nexo.kernel.api.RunBudget(hardRounds = 10))
        val store = NexoExecutionStore.get(context)
        store.create(request, 1)
        store.append(request.runId, io.github.zhh_lgtm.nexo.application.api.ExecutionFact("budget:child",
            io.github.zhh_lgtm.nexo.kernel.api.RunEventType.BUDGET_RESTRICTED, 2,
            budgetLimit = io.github.zhh_lgtm.nexo.kernel.api.RunBudget(hardRounds = 2),
            goalId = io.github.zhh_lgtm.nexo.kernel.api.GoalId("goal-backup")))
        val archive = ByteArrayOutputStream()
        NexoFullBackupArchive.export(context, archive, includeAppFiles = false)
        NexoFullBackupArchive.import(context, ByteArrayInputStream(archive.toByteArray()))
        closeDatabases()
        assertTrue(NexoFullBackupArchive.applyPendingRestore(context))
        val restored = NexoExecutionStore.get(context)
        assertEquals(request, restored.find(request.runId)?.admittedRequest)
        assertEquals(2, restored.find(request.runId)?.request?.budget?.hardRounds)
        assertEquals(2, restored.timeline(request.runId).last().event.budgetLimit?.hardRounds)
    }

    @Test fun modelRequestReservationsAndChargedUsageSurviveBackupAndRestore() = runBlocking {
        val request = io.github.zhh_lgtm.nexo.kernel.api.RunRequest(
            io.github.zhh_lgtm.nexo.kernel.api.RunId("model-budget-backup"), io.github.zhh_lgtm.nexo.kernel.api.RunSource.GOAL,
            io.github.zhh_lgtm.nexo.kernel.api.RunMode.GOAL, io.github.zhh_lgtm.nexo.kernel.api.HostId("native-android"),
            budget = io.github.zhh_lgtm.nexo.kernel.api.RunBudget(hardRounds = 5, costLimitMicros = 200, costCurrency = "CNY"))
        val store = NexoExecutionStore.get(context)
        val recorder = io.github.mangi.nexo.agent.runtime.NexoExecutionRecorder(store, request)
        recorder.start()
        store.reserveModelRequest(io.github.zhh_lgtm.nexo.application.api.ModelBudgetRequest("backup-request", request.runId,
            "provider", "model", "COMPACTION", "CNY", "price-revision", "1", "2", "0", "0", reservedCostMicros = 100), 5)
        store.settleModelRequest(request.runId, io.github.zhh_lgtm.nexo.application.api.ModelBudgetSettlement(
            "backup-request", 40, true, true, 20, 10, 0, 0), 6)
        val records = store.modelBudgetRequests(request.runId)
        val archive = ByteArrayOutputStream()
        NexoFullBackupArchive.export(context, archive, includeAppFiles = false)
        NexoFullBackupArchive.import(context, ByteArrayInputStream(archive.toByteArray()))
        closeDatabases()
        assertTrue(NexoFullBackupArchive.applyPendingRestore(context))
        val restored = NexoExecutionStore.get(context)
        assertEquals(records, restored.modelBudgetRequests(request.runId))
        assertEquals(40L, restored.modelBudgetTotals(request.runId).knownCostMicros)
        assertEquals("CNY", restored.modelBudgetTotals(request.runId).currency)
        assertEquals(200L, restored.modelBudgetTotals(request.runId).costLimitMicros)
    }

    @Test
    fun workManagerFilesAreNotMigratedAndPreviewClearlyIdentifiesFullArchives() = runBlocking {
        val work = File(context.noBackupFilesDir, "androidx.work.workdb").apply { parentFile!!.mkdirs(); writeText("local scheduler") }
        context.getSharedPreferences("nexo_auto_backup_secret", Context.MODE_PRIVATE).edit()
            .putString("ciphertext", "device-bound-fixture")
            .commit()
        val output = ByteArrayOutputStream()
        NexoFullBackupArchive.export(context, output)
        val names = mutableListOf<String>()
        ZipInputStream(ByteArrayInputStream(output.toByteArray())).use { zip -> while (true) { val entry = zip.nextEntry ?: break; names += entry.name } }
        assertTrue(names.none { it.contains("androidx.work.workdb") })
        assertFalse("data/shared_prefs/nexo_auto_backup_secret.xml" in names)
        val preview = NexoFullBackupArchive.inspect(context, ByteArrayInputStream(output.toByteArray()))
        assertTrue(preview.fullArchive)
        assertFalse(preview.restartRequired)
        assertFalse(NexoFullBackupArchive.hasPendingRestore(context))
        work.delete()
        context.getSharedPreferences("nexo_auto_backup_secret", Context.MODE_PRIVATE).edit().clear().commit()
        Unit
    }

    @Test
    fun fastAppDataArchiveOmitsWorkspaceFilesAndRestoreKeepsExistingWorkspaceFiles() = runBlocking {
        val keep = File(context.filesDir, "workspace/keep-after-restore.txt").apply {
            parentFile?.mkdirs()
            writeText("keep me")
        }
        val archive = ByteArrayOutputStream()
        NexoFullBackupArchive.export(
            context = context,
            output = archive,
            includeAppFiles = false,
            compression = NexoBackupCompression.FAST,
        )

        val names = buildSet {
            ZipInputStream(ByteArrayInputStream(archive.toByteArray())).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    add(entry.name)
                }
            }
        }
        assertFalse("data/files/workspace/keep-after-restore.txt" in names)
        assertFalse(names.any { it.startsWith("data/files/workspace/") })

        val summary = NexoFullBackupArchive.import(context, ByteArrayInputStream(archive.toByteArray()))
        assertTrue(summary.restartRequired)
        closeDatabases()
        assertTrue(NexoFullBackupArchive.applyPendingRestore(context))
        assertEquals("keep me", keep.readText())
    }

    @Test
    fun encryptedContainerRoundTripsFramesAndRejectsWrongPassword() {
        val original = ByteArray(2 * 1024 * 1024 + 17) { index -> (index * 31).toByte() }
        val encrypted = ByteArrayOutputStream()
        NexoBackupEncryptedOutputStream(encrypted, "correct horse battery staple").use { output ->
            output.write(original)
        }

        val restored = NexoBackupEncryptedInputStream(
            ByteArrayInputStream(encrypted.toByteArray()),
            "correct horse battery staple",
        ).use(InputStreamCopy::copy)
        assertTrue(original.contentEquals(restored))

        val failure = runCatching {
            NexoBackupEncryptedInputStream(
                ByteArrayInputStream(encrypted.toByteArray()),
                "wrong password",
            ).use(InputStreamCopy::copy)
        }.exceptionOrNull()
        assertTrue(failure is NexoBackupException)
    }

    @Test
    fun encryptedContainerCoalescesSmallWritesIntoBoundedFrames() {
        val original = ByteArray(4096) { (it % 251).toByte() }
        val encrypted = ByteArrayOutputStream()
        NexoBackupEncryptedOutputStream(encrypted, "password").use { output ->
            original.forEach { output.write(it.toInt() and 0xff) }
        }
        assertTrue("Small ZIP writes must not each allocate an encrypted frame", encrypted.size() < original.size + 1024)
        val restored = NexoBackupEncryptedInputStream(ByteArrayInputStream(encrypted.toByteArray()), "password").use { it.readBytes() }
        assertTrue(original.contentEquals(restored))
    }

    @Test
    fun encryptedContainerRejectsBytesAfterAuthenticatedEndMarker() {
        val encrypted = ByteArrayOutputStream()
        NexoBackupEncryptedOutputStream(encrypted, "password").use { it.write(byteArrayOf(1, 2, 3)) }
        val tampered = encrypted.toByteArray() + byteArrayOf(0x42)

        val failure = runCatching {
            NexoBackupEncryptedInputStream(ByteArrayInputStream(tampered), "password").use { it.readBytes() }
        }.exceptionOrNull()

        assertTrue(failure is NexoBackupException)
    }

    @Test
    fun previousFragmentedEncryptedFramesRemainReadable() {
        val original = ByteArray(257) { it.toByte() }
        val encrypted = ByteArrayOutputStream()
        NexoBackupEncryptedOutputStream(encrypted, "password").use { output ->
            original.forEach { output.write(it.toInt() and 0xff); output.flush() }
            output.finish()
            output.finish()
        }
        val restored = NexoBackupEncryptedInputStream(ByteArrayInputStream(encrypted.toByteArray()), "password").use { it.readBytes() }
        assertTrue(original.contentEquals(restored))
    }

    @Test
    fun guestLinksAndExecutablePermissionsSurviveExportAndStartupRestore() = runBlocking {
        val guest = File(context.filesDir, "terminal-user/proot/debian").apply { mkdirs() }
        val cycle = File(guest, "cycle").toPath()
        val script = File(guest, "run.sh").apply { writeText("#!/bin/sh\necho works\n") }
        try { java.nio.file.Files.createSymbolicLink(cycle, java.nio.file.Path.of("."))
        } catch (failure: Exception) { org.junit.Assume.assumeNoException("Host cannot create symlinks", failure) }
        try {
            val mode = NexoBackupFileTree.mode(script.toPath())?.let { 448 }
            NexoBackupFileTree.setMode(script.toPath(), mode)
            val archive = ByteArrayOutputStream()
            NexoFullBackupArchive.export(context, archive)
            // The cycle is metadata, never a recursively expanded duplicate of the guest tree.
            assertTrue(archive.size() < 1024 * 1024)
            val summary = NexoFullBackupArchive.import(context, ByteArrayInputStream(archive.toByteArray()))
            assertTrue(summary.restartRequired)
            closeDatabases()
            assertTrue(NexoFullBackupArchive.applyPendingRestore(context))
            assertTrue(java.nio.file.Files.isSymbolicLink(cycle))
            assertEquals(".", java.nio.file.Files.readSymbolicLink(cycle).toString())
            assertEquals("#!/bin/sh\necho works\n", script.readText())
            assertEquals(mode, NexoBackupFileTree.mode(script.toPath()))
        } finally { java.nio.file.Files.deleteIfExists(cycle) }
    }

    @Test
    fun fullArchiveContainsExplicitDatabaseSettingAndArtifactSections() = runBlocking {
        // A Room singleton is lazy. Populate a real row before asserting its raw database is exported.
        NexoDatabase.get(context).conversationDao().insertConversations(listOf(
            ConversationEntity("archive-core-proof", "Full archive proof", false, createdAt = 1L, updatedAt = 1L),
        ))
        for ((name, database) in listOf(
            "nexo.db" to NexoDatabase.get(context),
            "nexo_meeting.db" to MeetingDatabase.get(context),
            "nexo_fork.db" to ConversationExtensionDatabase.get(context),
            "nexo_learning.db" to LearningDatabase.get(context),
            "nexo_task.db" to AgentTaskDatabase.get(context),
            "nexo_a2a.db" to A2ADatabase.get(context),
            AgentMetricsDatabase.NAME to AgentMetricsDatabase.get(context),
        )) {
            assertTrue("$name must be open before export", database.openHelper.writableDatabase.isOpen)
            assertTrue("$name must exist in the application's archive root", File(context.dataDir, "databases/$name").isFile)
        }
        val artifact = File(context.filesDir, "meeting-artifacts/proof.txt").apply {
            parentFile?.mkdirs()
            writeText("meeting artifact")
        }
        context.getSharedPreferences("nexo_a2a_inbound", Context.MODE_PRIVATE).edit()
            .putBoolean("fixture", true).commit()

        val output = ByteArrayOutputStream()
        val summary = NexoFullBackupArchive.export(context, output, password = null)
        assertTrue(summary.conversationCount >= 0)
        assertTrue(summary.privateFileCount > 0)

        var manifest: NexoFullBackupManifest? = null
        val entries = buildSet {
            ZipInputStream(ByteArrayInputStream(output.toByteArray())).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    add(entry.name)
                    if (entry.name == "manifest.json") {
                        manifest = NexoBackupJsonStreams.json.decodeFromString<NexoFullBackupManifest>(
                            zip.readBytes().toString(Charsets.UTF_8),
                        )
                    }
                }
            }
        }
        assertTrue("The materialized primary database must be included", "data/databases/nexo.db" in entries)
        assertTrue("data/databases/nexo_meeting.db" in entries)
        assertTrue("data/databases/nexo_fork.db" in entries)
        assertTrue("data/databases/nexo_learning.db" in entries)
        assertTrue("data/databases/nexo_task.db" in entries)
        assertTrue("data/databases/nexo_a2a.db" in entries)
        assertTrue("data/databases/nexo_run_metrics.db" in entries)
        assertTrue("data/shared_prefs/nexo_a2a_inbound.xml" in entries)
        assertTrue("data/files/meeting-artifacts/proof.txt" in entries)
        assertTrue("data/no_backup/nexo-portable-secrets.json" in entries)
        assertFalse("no_backup/nexo-portable-secrets.json" in entries)
        assertTrue("manifest.json" in entries)
        val parsed = requireNotNull(manifest)
        assertEquals(
            setOf(
                "core", "runtime", "meeting", "meeting_artifacts", "conversation_extensions",
                "learning", "tasks", "a2a", "projects", "notifications", "mcp_skills", "settings",
                "secrets", "workspace",
            ),
            parsed.sections.mapTo(mutableSetOf()) { it.name },
        )
        assertTrue(parsed.sections.single { it.name == "core" }.present)
        assertTrue(parsed.sections.single { it.name == "meeting" }.present)
        assertTrue(parsed.sections.single { it.name == "secrets" }.present)
        assertTrue(artifact.isFile)
        assertEquals("io.github.zhh_lgtm.nexo", parsed.sourceApplicationId)
        assertEquals(1, parsed.migrationSchemaVersion)
        assertEquals(io.github.mangi.nexo.data.db.NEXO_DATABASE_VERSION, parsed.databaseVersions["nexo.db"])
        assertTrue(NexoBackupMigration.validate(parsed) != null)
    }

    @Test fun newMigrationMetadataAndFutureVersionsAreValidatedBeforeStaging() = runBlocking {
        val archive = ByteArrayOutputStream()
        NexoFullBackupArchive.export(context, archive, includeLocalModelFiles = true)
        val bytes = archive.toByteArray()
        for (change in listOf<(NexoFullBackupManifest) -> NexoFullBackupManifest>(
            { it.copy(sourceApplicationId = "unrelated.application") },
            { it.copy(migrationSchemaVersion = 99) },
            { it.copy(databaseVersions = it.databaseVersions + ("nexo.db" to 99)) },
            { it.copy(entries = it.entries.mapIndexed { index, entry -> if (index == 0) entry.copy(category = "UNKNOWN") else entry }) },
        )) {
            val failure = runCatching { NexoFullBackupArchive.import(context, ByteArrayInputStream(changeManifest(bytes, change = change))) }.exceptionOrNull()
            assertTrue(failure?.message, failure is NexoBackupException)
            assertFalse(NexoFullBackupArchive.hasPendingRestore(context))
        }
        val legacy = changeManifest(bytes) { it.copy(schemaVersion = 3, sourceApplicationId = null,
            migrationSchemaVersion = null, databaseVersions = emptyMap(), entries = it.entries.map { entry -> entry.copy(category = null) }) }
        val info = NexoFullBackupArchive.inspect(context, ByteArrayInputStream(legacy))
        assertTrue(info.fullArchive && info.inspectionOnly && info.legacySource)
        assertTrue(runCatching { NexoFullBackupArchive.import(context, legacy.inputStream()) }.exceptionOrNull() is NexoBackupException)
        assertFalse(NexoFullBackupArchive.hasPendingRestore(context))
    }

    @Test fun fullArchiveWithCachedApiCredentialsRequiresEncryptionAndKeepsTheLiveConfiguration() = runBlocking {
        val preferences = context.getSharedPreferences("nexo_agent_preferences", Context.MODE_PRIVATE)
        val key = io.github.mangi.nexo.config.Prefs.Keys.AGENT_RUNTIME_CONFIG_JSON
        val previous = preferences.getString(key, null)
        val credential = "PRIVATE_BACKUP_API_CREDENTIAL"
        try {
            preferences.edit().putString(key, JSONObject().put("apiKey", credential).toString()).commit()
            val plain = ByteArrayOutputStream()
            val denied = runCatching { NexoFullBackupArchive.export(context, plain) }.exceptionOrNull()
            assertTrue(denied is NexoBackupException)
            assertTrue(denied!!.message!!.contains("密码"))
            assertEquals(0, plain.size())
            assertTrue(preferences.getString(key, "")!!.contains(credential))
            val encrypted = ByteArrayOutputStream()
            NexoFullBackupArchive.export(context, encrypted, "protected-password")
            assertFalse(String(encrypted.toByteArray(), Charsets.ISO_8859_1).contains(credential))
            val inspected = NexoFullBackupArchive.inspect(context, ByteArrayInputStream(encrypted.toByteArray()), "protected-password")
            assertTrue(inspected.encrypted)
            assertEquals("io.github.zhh_lgtm.nexo", inspected.sourceApplicationId)
        } finally {
            preferences.edit().apply { if (previous == null) remove(key) else putString(key, previous) }.commit()
        }
    }

    @Test fun actualFileArtifactStructuredMessageWorkflowAndRunSurviveEncryptedRestore() = runBlocking(Dispatchers.IO) {
        val runId = io.github.zhh_lgtm.nexo.kernel.api.RunId("migration-run")
        val request = io.github.zhh_lgtm.nexo.kernel.api.RunRequest(runId,
            io.github.zhh_lgtm.nexo.kernel.api.RunSource.CHAT, io.github.zhh_lgtm.nexo.kernel.api.RunMode.CHAT,
            io.github.zhh_lgtm.nexo.kernel.api.HostId("native-android"))
        val executions = NexoExecutionStore.get(context)
        val recorder = io.github.mangi.nexo.agent.runtime.NexoExecutionRecorder(executions, request)
        val controller = io.github.mangi.nexo.agent.runtime.AgentRunController()
        recorder.bindController(controller); recorder.start()
        val workspace = io.github.mangi.nexo.agent.terminal.TerminalPrivateStorage.workspace(context.filesDir).apply { mkdirs() }
        val call = AgentModelClient.ToolCall("write", "write_file", JSONObject().put("path", "report..final.md").put("content", "verified report").toString())
        val raw = io.github.mangi.nexo.agent.terminal.FileToolDispatcher.execute(
            io.github.mangi.nexo.agent.terminal.LocalFileToolBackend(workspace), call.name, JSONObject(call.argumentsJson))
        val receipt = io.github.mangi.nexo.agent.runtime.RuntimeInvocationScope.withController(controller) {
            JSONObject(RunArtifactCapture.fileResult(context, call, raw, "conversation", "migration-chat"))
        }
        val id = receipt.getString("artifact_id")
        recorder.record(AgentEvent.ToolStarted(1, call.id, call.name, "write report"))
        recorder.record(AgentEvent.ToolFinished(1, call.id, call.name, "saved", 0, 0, true, artifactId = id, artifactName = "report..final.md"))
        val note = io.github.mangi.nexo.agent.runtime.RuntimeInvocationScope.withController(controller) {
            io.github.mangi.nexo.agent.workflow.WorkflowToolExecutor.execute(context, "migration-chat", "notepad_manage",
                JSONObject().put("action", "append").put("content", "Keep the original report").put("expected_revision", 0))
        }
        assertTrue(note.toString(), note.getBoolean("ok"))
        recorder.finish(AgentRuntimeWire.RunResult(runId.value, true, "done"), false)
        val parts = listOf(io.github.zhh_lgtm.nexo.kernel.api.FilePart("file", io.github.zhh_lgtm.nexo.kernel.api.ArtifactId(id), "Report"))
        val chat = io.github.mangi.nexo.ui.model.AgentChatHomeUiState(
            messages = listOf(io.github.mangi.nexo.ui.model.AgentMessageUi("artifact-message", "report", contentParts = parts)),
            input = "", isStreaming = false, thinkingEnabled = false)
        AgentConversationStore.save(context, "migration-chat", mapOf("migration-chat" to chat),
            mapOf("migration-chat" to "Migration fixture"), mapOf("migration-chat" to 1L))
        val before = executions.timeline(runId)
        val output = ByteArrayOutputStream()
        NexoFullBackupArchive.export(context, output, "artifact-password")
        File(workspace, "report..final.md").writeText("changed live file")
        val summary = NexoFullBackupArchive.import(context, ByteArrayInputStream(output.toByteArray()), "artifact-password")
        assertEquals(1, summary.migrationSchemaVersion)
        assertEquals("changed live file", File(workspace, "report..final.md").readText())
        closeDatabases()
        assertTrue(NexoFullBackupArchive.applyPendingRestore(context))
        val file = NexoArtifactLedger(context).forSubject("conversation", "migration-chat").single()
        assertEquals(id, file.id)
        assertEquals("verified report", File(workspace, file.path).readText())
        assertTrue(NexoArtifactAccess(context).readableUri(id) != null)
        val restored = AgentConversationStore.loadConversation(context, "migration-chat")!!
        assertEquals(parts, (restored.messages.single() as io.github.mangi.nexo.ui.model.AgentMessageUi).contentParts)
        assertEquals(before, NexoExecutionStore.get(context).timeline(runId))
        assertEquals("Keep the original report", io.github.mangi.nexo.agent.workflow.GoalPlanNotepadStore.get(context)
            .snapshot("migration-chat").notepadRevision!!.content)
    }


    @Test
    fun encryptedArchiveCanBeInspectedWithoutChangingLiveData() = runBlocking {
        val encrypted = ByteArrayOutputStream()
        NexoFullBackupArchive.export(context, encrypted, password = "passphrase")
        val summary = NexoFullBackupArchive.inspect(
            context,
            ByteArrayInputStream(encrypted.toByteArray()),
            password = "passphrase",
        )
        assertTrue(summary.encrypted)
        assertFalse(summary.restartRequired)
        assertTrue(context.cacheDir.listFiles().orEmpty().none { it.name.startsWith("nexo-full-inspect-") })
    }

    @Test
    fun completeBackupFlushesPendingDraftsAndStagesTheirExactPrivateFile() = runBlocking {
        val store = ConversationDraftRepository.get(context)
        val chat = store.open(ConversationSubject.chat("same"))
        val meeting = store.open(ConversationSubject.meeting("same"))
        repeat(25) { store.save(chat, ConversationDraft("draft-$it", 5, 2)) }
        store.save(meeting, ConversationDraft("  会议 👋\n", 4, 1))
        // Deliberately do not await the writes: the public archive entry point must drain them.
        val archive = ByteArrayOutputStream()
        NexoFullBackupArchive.export(context, archive, "draft-password")
        val privateFile = File(context.dataDir, "shared_prefs/${ConversationDraftRepository.PREFERENCES_NAME}.xml")
        val expected = privateFile.readBytes()
        val document = javax.xml.parsers.DocumentBuilderFactory.newInstance().newDocumentBuilder()
            .parse(ByteArrayInputStream(expected))
        val items = document.getElementsByTagName("string")
        val saved = (0 until items.length).associate { index ->
            val element = items.item(index) as org.w3c.dom.Element
            element.getAttribute("name") to org.json.JSONObject(element.textContent)
        }
        assertEquals("draft-24", saved.getValue(chat.subject.key).getString("text"))
        assertEquals(2, saved.getValue(chat.subject.key).getInt("end"))
        assertEquals("  会议 👋\n", saved.getValue(meeting.subject.key).getString("text"))
        store.clearAll().await()
        val summary = NexoFullBackupArchive.import(context, ByteArrayInputStream(archive.toByteArray()), "draft-password")
        assertTrue(summary.restartRequired)
        val staged = File(context.dataDir, "nexo_restore_control/staged/data/shared_prefs/${privateFile.name}")
        assertTrue(expected.contentEquals(staged.readBytes()))
        closeDatabases()
        assertTrue(NexoFullBackupArchive.applyPendingRestore(context))
        assertTrue(expected.contentEquals(privateFile.readBytes()))
    }

    @Test fun encryptedBackupFlushesAttachmentBytesAndRestoresMeetingHistoryAndDrafts() = runBlocking(Dispatchers.IO) {
        val store = ConversationAttachmentDrafts.get(context)
        val room = MeetingRepository.createRoom(context, "Attachment backup", MeetingParticipantDraft("lead", "Lead", "host"), emptyList())
        val data = "data:image/png;base64,AQIDBA=="
        val image = io.github.mangi.nexo.ui.model.PendingImageUi("image", data, data, "image/png")
        val value = store.materialize(ConversationAttachments(images = listOf(image)))
        val subject = ConversationSubject.meeting(room)
        // Leave a pending save; the public export must flush the shared attachment writer.
        store.save(store.open(subject), value)
        MeetingRepository.appendMessage(context, room, io.github.mangi.nexo.fork.meeting.MeetingAuthorType.USER, null, "You", "Inspect", attachments = value)
        val original = MeetingRepository.snapshot(context, room).first()!!
        val output = ByteArrayOutputStream()
        NexoFullBackupArchive.export(context, output, "attachment-password")
        MeetingRepository.deleteRoom(context, room)
        File(android.net.Uri.parse(value.images.single().uri).path!!).delete()
        NexoFullBackupArchive.import(context, ByteArrayInputStream(output.toByteArray()), "attachment-password")
        closeDatabases()
        assertTrue(NexoFullBackupArchive.applyPendingRestore(context))
        val fresh = ConversationAttachmentDrafts(context)
        try {
            assertEquals(value, fresh.load(fresh.open(subject)))
            org.junit.Assert.assertArrayEquals(byteArrayOf(1, 2, 3, 4), File(android.net.Uri.parse(value.images.single().uri).path!!).readBytes())
            val restored = MeetingRepository.snapshot(context, room).first()!!
            assertEquals(original.messages, restored.messages)
            assertEquals(original.messageAttachments, restored.messageAttachments)
            assertEquals(listOf(value.images.single().dataUrl), (restored.toUiState().conversationTimeline(1).messages.single() as io.github.mangi.nexo.ui.model.UserMessageUi).images)
        } finally { fresh.close() }
    }

    @Test fun encryptedFullBackupRestoresTypedMeetingToolHistoryAndItsOriginalPosition() = runBlocking(Dispatchers.IO) {
        val room = MeetingRepository.createRoom(context, "Trace backup", MeetingParticipantDraft("lead", "Lead", "host"), emptyList())
        MeetingRepository.setRoomStatus(context, room, MeetingRoomStatus.RUNNING)
        val tool = MeetingToolActivity("backup-tool-run", 1, "call", false, "run_command", MeetingToolPhase.RUNNING,
            arguments = "execute", command = "echo safe")
        MeetingRepository.recordToolActivity(context, room, "lead", "Lead", true, null, tool)
        MeetingRepository.recordToolActivity(context, room, "lead", "Lead", true, null,
            tool.copy(phase = MeetingToolPhase.SUCCESS, result = "saved result", imageCount = 2))
        MeetingRepository.setRoomStatus(context, room, MeetingRoomStatus.WAITING_FOR_USER)
        val original = MeetingRepository.snapshot(context, room).first()!!
        val archive = ByteArrayOutputStream()
        NexoFullBackupArchive.export(context, archive, "tool-history-password")
        MeetingRepository.deleteRoom(context, room)
        val result = NexoFullBackupArchive.import(context, ByteArrayInputStream(archive.toByteArray()), "tool-history-password")
        assertTrue(result.restartRequired)
        closeDatabases()
        assertTrue(NexoFullBackupArchive.applyPendingRestore(context))
        val restored = MeetingRepository.snapshot(context, room).first()!!
        assertEquals(original.messages, restored.messages)
        assertEquals(original.timelineEvents, restored.timelineEvents)
        assertEquals(2, MeetingDatabase.get(context).meetingDao().toolActivityEvents(room).size)
        val card = restored.toUiState().conversationTimeline(1).messages.single() as ToolActivityMessageUi
        assertEquals(ToolActivityStatusUi.Success, card.status)
        assertEquals("saved result", card.resultSummary)
        assertEquals(2, card.imageCount)
    }

    @Test fun encryptedFullBackupRestoresPartialMeetingStreamsThenRecoversWithoutReplayingThem() = runBlocking(Dispatchers.IO) {
        val room = MeetingRepository.createRoom(context, "Stream backup", MeetingParticipantDraft("lead", "Lead", "host"), emptyList())
        MeetingRepository.setRoomStatus(context, room, MeetingRoomStatus.RUNNING)
        val stream = MeetingStreamActivity("backup-stream", 1, 0, AgentEvent.AssistantBlockKind.TEXT,
            MeetingStreamPhase.STREAMING, "partial text")
        MeetingRepository.recordStreamActivity(context, room, "lead", "Lead", true, null, stream)
        val original = MeetingRepository.snapshot(context, room).first()!!
        val output = ByteArrayOutputStream()
        NexoFullBackupArchive.export(context, output, "stream-password")
        MeetingRepository.deleteRoom(context, room)
        NexoFullBackupArchive.import(context, ByteArrayInputStream(output.toByteArray()), "stream-password")
        closeDatabases()
        assertTrue(NexoFullBackupArchive.applyPendingRestore(context))
        val restored = MeetingRepository.snapshot(context, room).first()!!
        assertEquals(original.messages, restored.messages)
        assertEquals(original.timelineEvents, restored.timelineEvents)
        assertEquals(1, MeetingRepository.recoverInterruptedRuns(context))
        val recovered = MeetingRepository.snapshot(context, room).first()!!
        val reply = recovered.toUiState().conversationTimeline(1, streamInterruptedDetail = "Interrupted").messages.first() as io.github.mangi.nexo.ui.model.AgentMessageUi
        assertFalse(reply.isStreaming)
        assertEquals("partial text\n\nInterrupted", reply.content)
        assertEquals(stream.messageId, recovered.messages.first().id)
        assertEquals(0, MeetingRepository.recoverInterruptedRuns(context))
    }

    @Test fun fullBackupRestoresMetricsWithNullUsageAndFrozenTrace() = runBlocking(kotlinx.coroutines.Dispatchers.IO) {
        val request = AgentRuntimeWire.RunRequest(runId = "backup-metric", prompt = "private prompt", images = emptyList(),
            config = AgentModelClient.ModelConfig(baseUrl = "https://fixture.invalid", apiKey = "fixture", model = "fixture", systemPrompt = "fixture"))
        val price = io.github.zhh_lgtm.nexo.metrics.AgentTokenPrice.create("CNY", "2", "8", "0", now = 100)
        io.github.mangi.nexo.agent.runtime.AgentTokenPriceStore.save(context, "fixture-provider", "fixture", price)
        val recorder = AgentRunTelemetry(request, priceResolver = { _, _ -> price })
        recorder.accept(AgentEvent.RoundStarted(1, 1))
        recorder.accept(AgentEvent.UsageReceived(1, AgentTokenUsage(inputTokens = 0)))
        val child = requireNotNull(recorder.scope.child("compaction", request.config))
        child.accept(AgentEvent.UsageReceived(1, AgentTokenUsage(inputTokens = 25, outputTokens = 3,
            billingBasis = io.github.mangi.nexo.agent.runtime.AgentBillingTokens.OPENAI)))
        child.finish(true)
        AgentRunMetricsStore.enqueue(context, recorder.finish(true))
        val output = ByteArrayOutputStream()
        NexoFullBackupArchive.export(context, output)
        val saved = requireNotNull(AgentMetricsDatabase.get(context).dao().detail("backup-metric"))
        AgentRunMetricsStore.clear(context)
        io.github.mangi.nexo.agent.runtime.AgentTokenPriceStore.remove(context, "fixture-provider", "fixture")
        assertEquals(null, AgentMetricsDatabase.get(context).dao().record("backup-metric"))
        NexoFullBackupArchive.import(context, ByteArrayInputStream(output.toByteArray()))
        closeDatabases()
        assertTrue(NexoFullBackupArchive.applyPendingRestore(context))
        val restored = requireNotNull(AgentMetricsDatabase.get(context).dao().detail("backup-metric"))
        assertEquals(saved.run, restored.run)
        assertEquals(saved.models, restored.models)
        assertEquals(saved.trace.sortedBy { it.sequence }, restored.trace.sortedBy { it.sequence })
        assertEquals(saved.children, restored.children)
        assertEquals(25L, restored.children.single().metrics.inputTokens)
        assertEquals(0L, restored.run.metrics.inputTokens)
        assertEquals(null, restored.run.metrics.outputTokens)
        assertEquals(price, io.github.mangi.nexo.agent.runtime.AgentTokenPriceStore.resolve(context, "fixture-provider", "fixture"))
        assertEquals(price.revision, restored.models.single().price?.revision)
        assertTrue(restored.models.single().priceCaptured)
    }

    @Test
    fun encryptedAndPlainExportsHandleManySmallFilesWithBufferedOutputAndProgress() = runBlocking {
        val directory = File(context.filesDir, "backup-fixtures").apply { mkdirs() }
        repeat(250) { File(directory, "file-$it.txt").writeText("文件 $it") }
        for (password in listOf(null, "password")) {
            val archive = ByteArrayOutputStream()
            var writes = 0
            var closed = false
            val borrowed = object : java.io.OutputStream() {
                override fun write(value: Int) { writes++; archive.write(value) }
                override fun write(buffer: ByteArray, offset: Int, length: Int) { writes++; archive.write(buffer, offset, length) }
                override fun close() { closed = true }
            }
            val progress = mutableListOf<NexoBackupProgress>()
            val summary = NexoFullBackupArchive.export(context, borrowed, password, onProgress = { progress += it })
            assertFalse("The exporter must not close a caller-owned stream", closed)
            assertTrue("ZIP headers must not cause thousands of tiny writes", writes < 30)
            assertTrue(summary.privateFileCount >= 250)
            assertTrue(progress.any { it.phase == "private_data" })
            assertTrue(progress.last().files >= 250)
            val inspected = NexoFullBackupArchive.inspect(context, ByteArrayInputStream(archive.toByteArray()), password)
            assertEquals(summary.privateFileCount, inspected.privateFileCount)
        }
    }

    @Test
    fun preservesEmptyDirectoriesAndAcceptsPreviousManifestVersions() = runBlocking {
        File(context.filesDir, "empty/nested").mkdirs()
        val archive = ByteArrayOutputStream()
        NexoFullBackupArchive.export(context, archive, includeLocalModelFiles = true)
        val bytes = archive.toByteArray()
        val current = NexoFullBackupArchive.inspect(context, ByteArrayInputStream(bytes))
        for (version in listOf(1, 2)) {
            val legacy = changeManifest(bytes) { it.copy(schemaVersion = version, directories = emptyList(), links = emptyList()) }
            assertEquals(current.copy(legacySource = true, inspectionOnly = true), NexoFullBackupArchive.inspect(context, ByteArrayInputStream(legacy)))
        }
        val entries = mutableSetOf<String>()
        ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
            while (true) entries += (zip.nextEntry ?: break).name
        }
        assertTrue("data/files/empty/nested/" in entries)
    }

    @Test
    fun rejectsUnlistedEmptyDirectoriesInCurrentManifestArchives() = runBlocking {
        val original = ByteArrayOutputStream()
        NexoFullBackupArchive.export(context, original)
        val tampered = ByteArrayOutputStream()
        ZipOutputStream(tampered).use { output ->
            ZipInputStream(ByteArrayInputStream(original.toByteArray())).use { input ->
                while (true) {
                    val entry = input.nextEntry ?: break
                    output.putNextEntry(ZipEntry(entry.name))
                    input.copyTo(output)
                    output.closeEntry()
                }
            }
            output.putNextEntry(ZipEntry("data/files/unlisted-empty/"))
            output.closeEntry()
        }

        val failure = runCatching {
            NexoFullBackupArchive.inspect(context, ByteArrayInputStream(tampered.toByteArray()))
        }.exceptionOrNull()

        assertTrue("Archive-only empty directories must match manifest metadata", failure is NexoBackupException)
    }

    @Test
    fun linkDescriptorsAreValidatedWithoutFollowingOrMaterializingThem() = runBlocking {
        File(context.filesDir, "terminal-user/proot/debian/empty").mkdirs()
        val archive = ByteArrayOutputStream()
        val before = NexoFullBackupArchive.export(context, archive)
        val withLink = changeManifest(archive.toByteArray()) {
            it.copy(links = listOf(NexoBackupLinkManifest("data/files/terminal-user/proot/debian/empty/cycle", "..")))
        }
        val summary = NexoFullBackupArchive.inspect(context, ByteArrayInputStream(withLink))
        assertEquals(before.privateFileCount + 1, summary.privateFileCount)
        assertFalse(File(context.filesDir, "terminal-user/proot/debian/empty/cycle").exists())
    }

    @Test
    fun maliciousLinkPathsAncestorsTargetsAndModesAreRejected() = runBlocking {
        val archive = ByteArrayOutputStream()
        NexoFullBackupArchive.export(context, archive)
        val original = archive.toByteArray()
        val fixtures: List<(NexoFullBackupManifest) -> NexoFullBackupManifest> = listOf(
            { it.copy(links = listOf(NexoBackupLinkManifest("data/files/escape", "../../outside"))) },
            { it.copy(links = listOf(NexoBackupLinkManifest("data/no_backup/secret", "/outside"))) },
            { it.copy(links = listOf(NexoBackupLinkManifest("/data/files/absolute", "target"))) },
            { it.copy(links = listOf(NexoBackupLinkManifest("data/files/parent", "target")),
                directories = it.directories + NexoBackupDirectoryManifest("data/files/parent/child")) },
            { it.copy(entries = it.entries.mapIndexed { index, entry -> if (index == 0) entry.copy(mode = 4095) else entry }) },
        )
        for (fixture in fixtures) {
            val result = runCatching {
                NexoFullBackupArchive.inspect(context, ByteArrayInputStream(changeManifest(original, change = fixture)))
            }
            assertTrue("Unsafe metadata must be rejected: ${result.exceptionOrNull()}", result.exceptionOrNull() is NexoBackupException)
        }
    }

    @Test fun unsupportedArchiveFormatIsRejectedBeforeAnyRestoreIsStaged() = runBlocking {
        val stream = ByteArrayOutputStream()
        NexoFullBackupArchive.export(context, stream, includeLocalModelFiles = true)
        val bytes = stream.toByteArray()
        val retired = changeManifest(bytes, renameEntry = "nexo-backup.json" to "retired-backup.json") { manifest ->
            manifest.copy(format = "retired-full-backup", schemaVersion = 9)
        }
        val sentinel = File(context.filesDir, "existing-user-data").apply { writeText("keep") }
        val inspectionFailure = runCatching { NexoFullBackupArchive.inspect(context, retired.inputStream()) }.exceptionOrNull()
        assertTrue(inspectionFailure is NexoBackupException)
        assertTrue(inspectionFailure?.message.orEmpty().contains("不受支持"))
        val importFailure = runCatching { NexoFullBackupArchive.import(context, retired.inputStream()) }.exceptionOrNull()
        assertTrue(importFailure is NexoBackupException)
        assertTrue(importFailure?.message.orEmpty().contains("现有数据"))
        assertFalse(NexoFullBackupArchive.hasPendingRestore(context))
        assertEquals("keep", sentinel.readText())

        // Changing just the source ID does not change any entry/section hash: startup must still reject it.
        NexoFullBackupArchive.import(context, bytes.inputStream())
        val file = File(context.dataDir, "nexo_restore_control/staged/manifest.json")
        val json = NexoBackupJsonStreams.json
        val staged = json.decodeFromString<NexoFullBackupManifest>(file.readText())
        file.writeText(json.encodeToString(staged.copy(sourceApplicationId = "io.github.zhh_lgtm.nexus")))
        assertFalse(NexoFullBackupArchive.applyPendingRestore(context))
        assertFalse(NexoFullBackupArchive.hasPendingRestore(context))
        assertEquals("keep", sentinel.readText())
    }

    @Test fun retiredSourceAndCredentialPathAreRejectedInPreviewAndRestore() = runBlocking {
        val archive = ByteArrayOutputStream().also { NexoFullBackupArchive.export(context, it, includeLocalModelFiles = true) }.toByteArray()
        val sentinel = File(context.filesDir, "restore-source-sentinel").apply { writeText("keep") }
        val retiredSources = listOf("fuck.andes", "io.github.mangi.eta", "io.github.zhh_lgtm.nexus")
        val wrongSources = retiredSources.map { id -> changeManifest(archive) { it.copy(sourceApplicationId = id) } } +
            listOf(changeManifest(archive) { it.copy(schemaVersion = 3, migrationSchemaVersion = null,
                sourceApplicationId = retiredSources.first()) })
        val mixed = changeManifest(archive, renameEntry =
            "data/no_backup/nexo-portable-secrets.json" to "data/no_backup/eta-portable-secrets.json") { it }

        suspend fun assertRejected(bytes: ByteArray, diagnostic: String) {
            val preview = runCatching { NexoFullBackupArchive.inspect(context, bytes.inputStream()) }.exceptionOrNull()
            val restore = runCatching { NexoFullBackupArchive.import(context, bytes.inputStream()) }.exceptionOrNull()
            for (failure in listOf(preview, restore)) {
                assertTrue(failure.toString(), failure is NexoBackupException)
                assertTrue(failure?.message, failure?.message.orEmpty().contains(diagnostic))
            }
            assertFalse(NexoFullBackupArchive.hasPendingRestore(context))
            assertEquals("keep", sentinel.readText())
        }
        wrongSources.forEach { assertRejected(it, "不支持此备份的来源应用") }
        assertRejected(mixed, "不支持旧版备份的凭据条目")
        assertFalse(NexoFullBackupArchive.inspect(context, archive.inputStream()).inspectionOnly)
    }

    @Test fun currentFullSnapshotRoundTripsThroughDocumentStreamsAndDigestCheck() = runBlocking {
        val uri = android.net.Uri.parse("content://backup.test/current-snapshot")
        val resolver = org.robolectric.Shadows.shadowOf(context.contentResolver)
        val bytes = ByteArrayOutputStream()
        resolver.registerOutputStream(uri, bytes)
        val proof = File(context.filesDir, "document-roundtrip.txt").apply { writeText("saved") }
        NexoBackupDocumentExport.export(context, uri, "passphrase") { output, password, progress ->
            NexoFullBackupArchive.export(context, output, password, onProgress = progress)
        }
        proof.writeText("live")
        val archive = bytes.toByteArray()
        resolver.registerInputStream(uri, archive.inputStream())
        var fingerprint: String? = null
        val preview = NexoBackupDocumentImport.read(context, uri, {}, onSnapshot = { fingerprint = it }) {
            NexoFullBackupArchive.inspect(context, it, "passphrase")
        }
        assertTrue(preview.fullArchive && preview.encrypted && !preview.inspectionOnly && !preview.legacySource)
        assertEquals("io.github.zhh_lgtm.nexo", preview.sourceApplicationId)
        resolver.registerInputStream(uri, archive.inputStream())
        NexoBackupDocumentImport.read(context, uri, {}, expectedSha256 = requireNotNull(fingerprint)) {
            NexoFullBackupArchive.import(context, it, "passphrase")
        }
        assertEquals("live", proof.readText())
        closeDatabases()
        assertTrue(NexoFullBackupArchive.applyPendingRestore(context))
        assertEquals("saved", proof.readText())
    }

    @Test fun retiredEncryptedBackupFormatIsRejectedWithoutChangingUserData() = runBlocking {
        val json = """{"format":"nexo-backup","schemaVersion":1,"exportedAt":0}"""
        val bytes = ByteArrayOutputStream().also { output ->
            NexoBackupEncryptedOutputStream(output, "p").use { it.write(json.toByteArray()) }
        }.toByteArray()
        byteArrayOf(0x45, 0x54, 0x41, 0x42, 0x41, 0x4b, 0x31, 0x00).copyInto(bytes)
        val sentinel = File(context.filesDir, "encrypted-backup-sentinel").apply { writeText("keep") }

        val inspectionFailure = runCatching { NexoFullBackupArchive.inspect(context, bytes.inputStream(), "p") }.exceptionOrNull()
        assertTrue(inspectionFailure is NexoBackupException)
        assertTrue(inspectionFailure?.message.orEmpty().contains("不受支持"))
        val importFailure = runCatching { NexoFullBackupArchive.import(context, bytes.inputStream(), "p") }.exceptionOrNull()
        assertTrue(importFailure is NexoBackupException)
        assertTrue(importFailure?.message.orEmpty().contains("现有数据"))
        assertFalse(NexoFullBackupArchive.hasPendingRestore(context))
        assertEquals("keep", sentinel.readText())
    }

    @Test fun encryptedFullArchiveMustAuthenticateTheEndBeforeStaging() = runBlocking {
        val bytes = ByteArrayOutputStream().also { NexoFullBackupArchive.export(context, it, "password") }.toByteArray()
        assertEquals("NEXOBAK1", String(bytes, 0, 8, Charsets.US_ASCII))
        for (broken in listOf(bytes.copyOf(bytes.size - 4), bytes + byteArrayOf(1))) {
            assertTrue(runCatching { NexoFullBackupArchive.import(context, broken.inputStream(), "password") }.isFailure)
            assertFalse(NexoFullBackupArchive.hasPendingRestore(context))
        }
    }

    private fun changeManifest(
        bytes: ByteArray,
        renameEntry: Pair<String, String>? = null,
        change: (NexoFullBackupManifest) -> NexoFullBackupManifest,
    ): ByteArray {
        val result = ByteArrayOutputStream()
        ZipOutputStream(result).use { output ->
            ZipInputStream(ByteArrayInputStream(bytes)).use { input ->
                while (true) {
                    val entry = input.nextEntry ?: break
                    output.putNextEntry(ZipEntry(if (entry.name == renameEntry?.first) renameEntry.second else entry.name))
                    if (entry.name == "manifest.json") {
                        val manifest = NexoBackupJsonStreams.json.decodeFromString<NexoFullBackupManifest>(input.readBytes().toString(Charsets.UTF_8))
                        val rewritten = if (renameEntry == null) manifest else {
                            val entries = manifest.entries.map { if (it.path == renameEntry.first) it.copy(path = renameEntry.second) else it }
                            val sections = manifest.sections.map { section ->
                                val digest = java.security.MessageDigest.getInstance("SHA-256")
                                entries.filter { it.section == section.name }.sortedBy { it.path }.forEach {
                                    digest.update(it.path.toByteArray()); digest.update(0); digest.update(it.sha256.toByteArray()); digest.update(10)
                                }
                                section.copy(sha256 = digest.digest().joinToString("") { "%02x".format(it) })
                            }
                            manifest.copy(entries = entries, sections = sections)
                        }
                        output.write(NexoBackupJsonStreams.json.encodeToString(change(rewritten)).toByteArray(Charsets.UTF_8))
                    } else input.copyTo(output)
                    output.closeEntry()
                }
            }
        }
        return result.toByteArray()
    }

    @Test
    fun importEntryPointAcceptsNexoPortableJsonBackups() = runBlocking {
        val legacy = NexoBackupDocument(format = NexoBackupDocument.FORMAT, schemaVersion = 1, exportedAt = 0)
        val summary = NexoFullBackupArchive.import(
            context,
            ByteArrayInputStream(
                NexoBackupJsonStreams.json.encodeToString(legacy).toByteArray(Charsets.UTF_8),
            ),
        )
        assertFalse(summary.restartRequired)
        assertEquals(0, summary.conversationCount)
    }

    @Test
    fun nestedFoldersSurvivePlainFullBackupAndStartupRestore() = nestedFolderBackupRoundTrip(null)

    @Test
    fun nestedFoldersSurviveEncryptedFullBackupAndStartupRestore() = nestedFolderBackupRoundTrip("folder-password")

    private fun nestedFolderBackupRoundTrip(password: String?) = runBlocking {
        val repository = ConversationExtensionRepository
        val root = repository.createFolder(context, "Root")
        val child = repository.createFolder(context, "Child", parentId = root)
        val leaf = repository.createFolder(context, "Leaf", parentId = child)
        repository.ensureConversations(context, listOf("nested-chat"))
        repository.moveConversation(context, "nested-chat", leaf)
        repository.archiveConversation(context, "nested-chat", now = 123L)
        val archive = ByteArrayOutputStream()
        NexoFullBackupArchive.export(context, archive, password)
        assertEquals(child, ConversationExtensionDatabase.get(context).conversationExtensionDao().folder(leaf)!!.parentId)
        NexoFullBackupArchive.inspect(context, ByteArrayInputStream(archive.toByteArray()), password)
        val dao = ConversationExtensionDatabase.get(context).conversationExtensionDao()
        repository.moveFolder(context, leaf, null)
        val summary = NexoFullBackupArchive.import(context, ByteArrayInputStream(archive.toByteArray()), password)
        assertTrue(summary.restartRequired)
        assertEquals(null, dao.folder(leaf)!!.parentId) // Import only stages the old hierarchy.
        val staged = File(context.dataDir, "nexo_restore_control/staged/data/databases/nexo_fork.db")
        // SQLite can update/remove WAL sidecars even for a read-only connection. Inspect a copy
        // so the integrity-checked staging area remains untouched before startup applies it.
        val inspection = File(context.cacheDir, "folder-backup-inspection").apply { mkdirs() }
        try {
            staged.parentFile!!.listFiles()!!.filter { it.name == staged.name || it.name.startsWith("${staged.name}-") }
                .forEach { it.copyTo(File(inspection, it.name), overwrite = true) }
            SQLiteDatabase.openDatabase(File(inspection, staged.name).absolutePath, null, SQLiteDatabase.OPEN_READONLY).use { db ->
                db.rawQuery("SELECT parent_id FROM conversation_folders WHERE id = ?", arrayOf(leaf)).use { cursor ->
                    assertTrue(cursor.moveToFirst())
                    assertEquals(child, cursor.getString(0))
                }
            }
        } finally { inspection.deleteRecursively() }
        closeDatabases()
        assertTrue(NexoFullBackupArchive.applyPendingRestore(context))
        val restored = ConversationExtensionDatabase.get(context).conversationExtensionDao()
        assertEquals(root, restored.folder(child)!!.parentId)
        assertEquals(child, restored.folder(leaf)!!.parentId)
        assertEquals(leaf, restored.extension("nested-chat")!!.folderId)
        assertEquals(123L, restored.extension("nested-chat")!!.archivedAt)
    }

    @Test
    fun fullArchiveImportStagesCompleteDataWithoutChangingLiveFiles() = runBlocking {
        val artifact = File(context.filesDir, "chat-artifacts/import-proof.txt").apply {
            parentFile?.mkdirs()
            writeText("backup-version")
        }
        val archive = ByteArrayOutputStream()
        NexoFullBackupArchive.export(context, archive, password = "portable-password")
        artifact.writeText("live-version-after-export")
        val control = File(context.dataDir, "nexo_restore_control").apply { mkdirs() }
        File(control, "result").writeText("stale result from an earlier restore")

        val summary = NexoFullBackupArchive.import(
            context,
            ByteArrayInputStream(archive.toByteArray()),
            password = "portable-password",
        )

        assertTrue(summary.restartRequired)
        assertEquals("live-version-after-export", artifact.readText())
        assertEquals("pending", File(control, "state").readText())
        assertFalse(File(control, "result").exists())
        assertEquals(
            "backup-version",
            File(control, "staged/data/files/chat-artifacts/import-proof.txt").readText(),
        )
        assertTrue(File(control, "staged/manifest.json").isFile)
        assertTrue(File(control, "pre-restore.nexo-backup").isFile)
    }

    @Test
    fun fullArchiveStagesOnlyDestinationCiphertextForProviderKeys() = runBlocking {
        val id = "full-backup-provider"
        val key = "portable-provider-credential-fixture"
        val password = "full-archive fixture password"
        val sourceCipher = ProviderApiKeyCipher { SecretKeySpec(ByteArray(32) { 1 }, "AES") }
        val targetCipher = ProviderApiKeyCipher { SecretKeySpec(ByteArray(32) { 2 }, "AES") }
        ProviderRepository.addProvider(OpenAiCompatibleProviderSetting(
            id = id, name = "Full backup provider", baseUrl = "https://example.invalid/v1",
        ))
        val dao = NexoDatabase.get(context).providerDao()
        val sourceCiphertext = sourceCipher.encrypt(id, key)
        assertEquals(1, dao.setApiKeyCiphertext(id, sourceCiphertext))
        assertTrue(NexoFullBackupArchive.requiresEncryption(context))
        assertTrue(runCatching { NexoFullBackupArchive.export(context, ByteArrayOutputStream()) }.exceptionOrNull() is NexoBackupException)
        val archive = ByteArrayOutputStream()
        NexoFullBackupArchive.export(context, archive, password = password, providerKeyCipher = sourceCipher)
        assertFalse(archive.toString(Charsets.ISO_8859_1.name()).contains(key))
        NexoBackupEncryptedInputStream(ByteArrayInputStream(archive.toByteArray()), password).use { decrypted ->
            ZipInputStream(decrypted).use { zip ->
                var logical: String? = null
                var portable: NexoPortableSecrets? = null
                while (true) {
                    when (zip.nextEntry?.name ?: break) {
                        "nexo-backup.json" -> logical = zip.readBytes().toString(Charsets.UTF_8)
                        "data/no_backup/nexo-portable-secrets.json" -> portable = NexoBackupJsonStreams.json
                            .decodeFromString<NexoPortableSecrets>(zip.readBytes().toString(Charsets.UTF_8))
                    }
                    zip.closeEntry()
                }
                assertFalse(requireNotNull(logical).contains(key))
                assertEquals(mapOf(id to key), requireNotNull(portable).providerApiKeys)
            }
        }

        assertEquals(1, dao.setApiKeyCiphertext(id, ""))
        assertTrue(NexoFullBackupArchive.import(
            context, ByteArrayInputStream(archive.toByteArray()), password, providerKeyCipher = targetCipher,
        ).restartRequired)
        val stage = File(context.dataDir, "nexo_restore_control/staged/data/no_backup/nexo-portable-secrets.json")
        val stagedText = stage.readText()
        assertFalse(stagedText.contains(key))
        val staged = NexoBackupJsonStreams.json.decodeFromString<NexoPortableSecrets>(stagedText)
        assertTrue(staged.providerApiKeys.isEmpty())
        assertEquals(key, targetCipher.decrypt(id, requireNotNull(staged.restoredProviderApiKeyCiphertexts[id])))
        assertEquals("", requireNotNull(dao.providerById(id)).provider.apiKeyCiphertext)

        closeDatabases()
        assertTrue(NexoFullBackupArchive.applyPendingRestore(context))
        NexoFullBackupArchive.restorePortableSecretsAfterStartup(context)
        val restored = requireNotNull(NexoDatabase.get(context).providerDao().providerById(id)).provider
        assertEquals(key, targetCipher.decrypt(id, restored.apiKeyCiphertext))
        assertTrue(runCatching { sourceCipher.decrypt(id, restored.apiKeyCiphertext) }.isFailure)
        assertFalse(File(context.noBackupFilesDir, "nexo-portable-secrets.json").exists())
    }

    @Test
    fun interruptedStagePreservesSafetyCopyAndCanBeRetried() = runBlocking {
        val marker = File(context.filesDir, "stage-retry-marker").apply { writeText("archived") }
        val archive = ByteArrayOutputStream().also { NexoFullBackupArchive.export(context, it) }.toByteArray()
        marker.writeText("live")
        val control = File(context.dataDir, "nexo_restore_control").apply { mkdirs() }
        val safety = File(control, "pre-restore.nexo-backup").apply { writeText("previous safety copy") }
        val interruption = kotlinx.coroutines.CancellationException("fixture: before pending")
        val failure = runCatching {
            NexoFullBackupArchive.import(context, archive.inputStream(), onPhase = { phase ->
                if (phase == "stage_restore") {
                    assertFalse(NexoFullBackupArchive.hasPendingRestore(context))
                    assertEquals("archived", File(control, "staged/data/files/stage-retry-marker").readText())
                    throw interruption
                }
            })
        }.exceptionOrNull()
        assertTrue(failure is kotlinx.coroutines.CancellationException)
        assertEquals(interruption.message, failure?.message)
        assertEquals("previous safety copy", safety.readText())
        assertFalse(File(control, "staged").exists())
        assertFalse(File(control, "pre-restore.tmp").exists())
        assertFalse(NexoFullBackupArchive.applyPendingRestore(context))
        assertEquals("live", marker.readText())

        assertTrue(NexoFullBackupArchive.import(context, archive.inputStream()).restartRequired)
        closeDatabases()
        assertTrue(NexoFullBackupArchive.applyPendingRestore(context))
        assertEquals("archived", marker.readText())
    }

    @Test
    fun secondImportPreservesFirstPendingArchiveAndSafetyCopy() = runBlocking {
        val marker = File(context.filesDir, "pending-archive-marker").apply { writeText("first") }
        val first = ByteArrayOutputStream().also { NexoFullBackupArchive.export(context, it) }.toByteArray()
        marker.writeText("second")
        val second = ByteArrayOutputStream().also { NexoFullBackupArchive.export(context, it) }.toByteArray()
        marker.writeText("live")
        assertTrue(NexoFullBackupArchive.import(context, first.inputStream()).restartRequired)
        val safety = File(context.dataDir, "nexo_restore_control/pre-restore.nexo-backup")
        val before = safety.readBytes()
        assertTrue(runCatching { NexoFullBackupArchive.import(context, second.inputStream()) }.exceptionOrNull() is NexoBackupException)
        assertTrue(before.contentEquals(safety.readBytes()))
        assertEquals("live", marker.readText())
        closeDatabases()
        assertTrue(NexoFullBackupArchive.applyPendingRestore(context))
        assertEquals("first", marker.readText())
    }

    @Test
    fun failedJournalRenameKeepsLegacyPendingStateAndCanRetry() = runBlocking {
        val marker = File(context.filesDir, "journal-retry-marker").apply { writeText("archived") }
        val archive = ByteArrayOutputStream().also { NexoFullBackupArchive.export(context, it) }.toByteArray()
        marker.writeText("live")
        assertTrue(NexoFullBackupArchive.import(context, archive.inputStream()).restartRequired)
        closeDatabases()
        val control = File(context.dataDir, "nexo_restore_control")
        val state = File(control, "state")
        val backup = File(control, "state.bak")
        java.nio.file.Files.move(state.toPath(), backup.toPath())
        state.writeText("applying") // Interrupted legacy write: .bak holds the committed state.
        val journal = File(control, "rollback-roots.json").apply { check(mkdir()) }
        val obstruction = File(journal, "occupied").apply { writeText("fixture") }

        val failure = runCatching { NexoFullBackupArchive.applyPendingRestore(context) }.exceptionOrNull()
        assertTrue(failure is java.io.IOException)
        assertEquals("pending", backup.readText())
        assertTrue(File(control, "staged/manifest.json").isFile)
        assertEquals("live", marker.readText())

        check(obstruction.delete() && journal.delete())
        assertTrue(NexoFullBackupArchive.applyPendingRestore(context))
        assertEquals("archived", marker.readText())
        assertFalse(NexoFullBackupArchive.hasPendingRestore(context))
        assertFalse(backup.exists())
    }

    @Test
    fun missingPendingStageClearsMarkerWithoutChangingLiveFiles() {
        val marker = File(context.filesDir, "missing-stage-marker").apply { writeText("live") }
        val control = File(context.dataDir, "nexo_restore_control").apply { mkdirs() }
        File(control, "state").writeText("pending")
        assertTrue(NexoFullBackupArchive.hasPendingRestore(context))
        assertFalse(NexoFullBackupArchive.applyPendingRestore(context))
        assertFalse(NexoFullBackupArchive.hasPendingRestore(context))
        assertEquals("live", marker.readText())
        assertEquals("备份校验未通过，现有数据已保留", NexoFullBackupArchive.restoreResult(context))
    }

    @Test
    fun portableCredentialMigrationFileIsParsedAndRemoved() = runBlocking {
        val migration = File(context.noBackupFilesDir, "nexo-portable-secrets.json")
        migration.writeText(
            NexoBackupJsonStreams.json.encodeToString(NexoPortableSecrets()),
        )

        NexoFullBackupArchive.restorePortableSecretsAfterStartup(context)

        assertFalse(migration.exists())
    }

    @Test
    fun fullRestorePreservesSetupReceiptsAndEditedSettingsBeforePendingRecovery() = runBlocking(Dispatchers.IO) {
        val dao = NexoDatabase.get(context).conversationDao()
        dao.insertConversations(listOf("root", "pending", "complete").map { ConversationEntity(it, it, false, createdAt = 1, updatedAt = 1) })
        dao.insertBranch(ConversationBranchEntity("root", "root", createdAt = 1))
        val folder = ConversationExtensionRepository.createFolder(context, "Branch folder", 1)
        val project = ProjectRepository.create(context, ProjectDraft("Branch project", "app", "branch-root", "Root", "APP_WORKSPACE"), 1)
        val pending = ConversationBranchSetupEntity("pending", "pending-generation", folder, 8192, project, 1)
        val complete = pending.copy(conversationId = "complete", setupId = "complete-generation")
        for (setup in listOf(pending, complete)) {
            dao.insertBranch(ConversationBranchEntity(setup.conversationId, "root", "root", "root", "point", 0, createdAt = 1))
            dao.insertBranchSetup(setup)
        }
        // 模拟两个目标库已提交，但核心完成确认尚未提交的断点。
        ConversationExtensionRepository.initializeBranch(context, pending, false)
        ProjectRepository.initializeBranch(context, pending, false)
        assertTrue(ConversationBranchSetupCoordinator.ensure(context, "complete"))
        for (id in listOf("pending", "complete")) {
            ConversationExtensionRepository.setContextWindowOverride(context, id, 32768)
            ConversationExtensionRepository.moveConversation(context, id, null)
            ProjectRepository.unbindSubject(context, ProjectSubjectType.CONVERSATION, id)
        }
        val output = ByteArrayOutputStream()
        NexoFullBackupArchive.export(context, output)
        ConversationExtensionRepository.setContextWindowOverride(context, "pending", 4096)
        NexoFullBackupArchive.import(context, ByteArrayInputStream(output.toByteArray()))
        closeDatabases()
        assertTrue(NexoFullBackupArchive.applyPendingRestore(context))
        val restored = NexoDatabase.get(context).conversationDao()
        assertEquals(pending, restored.branchSetup("pending"))
        for (setup in listOf(pending, complete)) {
            assertTrue(ConversationExtensionDatabase.get(context).conversationExtensionDao().hasBranchSetupReceipt(setup.setupId))
            assertTrue(ProjectDatabase.get(context).projectDao().hasBranchSetupReceipt(setup.setupId))
        }
        ConversationBranchSetupCoordinator.recoverPending(context)
        assertEquals("inherited", restored.branchSetup("pending")!!.completionMode)
        for (id in listOf("pending", "complete")) {
            assertEquals(32768, ConversationExtensionRepository.contextWindowOverride(context, id))
            assertEquals(null, ConversationExtensionDatabase.get(context).conversationExtensionDao().extension(id)!!.folderId)
            assertEquals(null, ProjectRepository.bindingForSubject(context, ProjectSubjectType.CONVERSATION, id))
        }
    }

    private fun closeDatabases() {
        runCatching { io.github.mangi.nexo.agent.workflow.NotebookDatabase.closeForTests() }
        runCatching { NexoExecutionStore.closeForTests() }
        runCatching { ProjectDatabase.closeForTests() }
        runCatching { AgentMetricsDatabase.closeForTests() }
        runCatching { NexoDatabase.closeForTests() }
        runCatching { A2ADatabase.closeForTests() }
        runCatching { ConversationExtensionDatabase.closeForTests() }
        runCatching { AgentTaskDatabase.closeForTests() }
        runCatching { MeetingDatabase.closeForTests() }
        runCatching { LearningDatabase.closeForTests() }
    }

    private fun resetPortableSecretFixtures() {
        File(context.noBackupFilesDir, "nexo-portable-secrets.json").delete()
        File(context.noBackupFilesDir, "provider_credentials").deleteRecursively()
        listOf("nexo_mcp_secrets", "nexo_a2a_secrets", "nexo_speech_secrets").forEach { name ->
            context.getSharedPreferences(name, Context.MODE_PRIVATE).edit().clear().commit()
        }
    }
}

private object InputStreamCopy {
    fun copy(input: java.io.InputStream): ByteArray = input.readBytes()
}
