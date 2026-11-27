package io.github.mangi.nexo.data.repository

import android.Manifest
import android.app.Application
import android.content.pm.ProviderInfo
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import android.provider.DocumentsProvider
import io.github.mangi.nexo.agent.terminal.TerminalPrivateStorage
import io.github.mangi.nexo.agent.runtime.AgentRunController
import io.github.mangi.nexo.agent.runtime.NexoExecutionRecorder
import io.github.mangi.nexo.agent.runtime.RuntimeInvocationScope
import io.github.mangi.nexo.agent.tool.AgentLocalTools
import io.github.mangi.nexo.agent.model.AgentModelClient
import io.github.mangi.nexo.core.AndroidAgentLogger
import io.github.zhh_lgtm.nexo.kernel.api.HostId
import io.github.zhh_lgtm.nexo.kernel.api.RunBudget
import io.github.zhh_lgtm.nexo.kernel.api.RunId
import io.github.zhh_lgtm.nexo.kernel.api.RunMode
import io.github.zhh_lgtm.nexo.kernel.api.RunRequest
import io.github.zhh_lgtm.nexo.kernel.api.RunSource
import io.github.zhh_lgtm.nexo.application.api.ArtifactRecord
import io.github.zhh_lgtm.nexo.application.api.ArtifactStatus
import java.io.File
import java.io.FileNotFoundException
import java.io.RandomAccessFile
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowContentResolver
import org.json.JSONObject

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
class GeneratedFilesArchiveTest {
    private val context get() = RuntimeEnvironment.getApplication()
    private lateinit var provider: GeneratedFilesTestDocumentsProvider

    @Before fun setup() {
        provider = GeneratedFilesTestDocumentsProvider()
        provider.attachInfo(context, ProviderInfo().apply {
            authority = AUTHORITY
            exported = true
            grantUriPermissions = true
            readPermission = Manifest.permission.MANAGE_DOCUMENTS
            writePermission = Manifest.permission.MANAGE_DOCUMENTS
        })
        ShadowContentResolver.registerProviderInternal(AUTHORITY, provider)
    }

    @Test fun archiveDirectorySelectionRejectsAFileDocumentUri() {
        val document = DocumentsContract.buildDocumentUri(AUTHORITY, "root")

        val failure = runCatching {
            GeneratedFilesArchiveSettingsStore.selectTree(context, document, "Nexo outputs")
        }.exceptionOrNull()

        assertTrue(failure is IllegalArgumentException)
        assertFalse(context.contentResolver.persistedUriPermissions.any { it.uri == document })
        assertFalse(GeneratedFilesArchiveSettingsStore.read(context).configured)
    }

    @Test fun realPublishUsesOneRootAndCreatesSubjectFoldersWithoutDuplicateNames() {
        val tree = DocumentsContract.buildTreeDocumentUri(AUTHORITY, "root")
        GeneratedFilesArchiveSettingsStore.selectTree(context, tree, "Nexo outputs")
        val first = File(context.cacheDir, "first-result.txt").apply { writeText("第一份") }
        val second = File(context.cacheDir, "second-result.txt").apply { writeText("第二份") }

        val publishedFirst = requireNotNull(GeneratedFilesArchive.publish(
            context = context,
            source = first,
            runId = "run-one",
            subjectType = "conversation",
            subjectId = "chat-one",
            label = "result.txt",
        ))
        val publishedSecond = requireNotNull(GeneratedFilesArchive.publish(
            context = context,
            source = second,
            runId = "run-two",
            subjectType = "conversation",
            subjectId = "chat-one",
            label = "result.txt",
        ))

        assertEquals("绘画会话/chat-one/result.txt", publishedFirst.relativePath)
        assertEquals("绘画会话/chat-one/result-2.txt", publishedSecond.relativePath)
        assertTrue(publishedFirst.uri.startsWith(tree.toString().substringBeforeLast('/')))
        assertArrayEquals("第一份".toByteArray(), provider.read("result.txt"))
        assertArrayEquals("第二份".toByteArray(), provider.read("result-2.txt"))
    }

    @Test fun verifiedArtifactLedgerRegistrationPublishesTheSameReadableFile() {
        val tree = DocumentsContract.buildTreeDocumentUri(AUTHORITY, "root")
        GeneratedFilesArchiveSettingsStore.selectTree(context, tree, "Nexo outputs")
        val source = TerminalPrivateStorage.workspace(context.filesDir).resolve("registered/artifact.txt").apply {
            parentFile!!.mkdirs()
            writeText("ledger artifact")
        }
        val artifactId = "artifact-ledger-publish"
        NexoArtifactLedger(context).record(ArtifactRecord(
            id = artifactId,
            runId = "run-ledger",
            path = "registered/artifact.txt",
            label = "artifact.txt",
            kind = "file",
            status = ArtifactStatus.VERIFIED,
            createdAt = 1L,
            verifiedAt = 1L,
            location = "workspace",
        ))

        val published = requireNotNull(GeneratedFilesPublicationStore.read(context, artifactId))
        assertEquals("应用功能/artifact.txt", published.relativePath)
        assertArrayEquals(source.readBytes(), provider.read("artifact.txt"))
    }

    @Test fun verifiedContentArtifactPublishesExactPdfBytesWithoutReplacingTheSource() {
        selectArchiveRoot()
        val data = "%PDF-1.7\nSAF output fixture\n%%EOF".toByteArray()
        val uri = provider.sourceDocument("original.pdf", data)
        val record = contentArtifact("content-pdf", uri, "report.pdf").copy(
            subjectType = "conversation", subjectId = "drawing-pdf", sizeBytes = data.size.toLong(),
        )
        val ledger = NexoArtifactLedger(context)
        assertEquals("application/pdf", ledger.record(record).mediaType)
        ledger.record(record)

        val published = requireNotNull(GeneratedFilesPublicationStore.read(context, record.id))
        assertEquals("绘画会话/drawing-pdf/report.pdf", published.relativePath)
        assertArrayEquals(data, requireNotNull(context.contentResolver.openInputStream(Uri.parse(published.uri))).use { it.readBytes() })
        assertArrayEquals(data, requireNotNull(context.contentResolver.openInputStream(uri)).use { it.readBytes() })
        assertEquals(uri.toString(), ledger.find(record.id)?.path)
        assertEquals(listOf("report.pdf"), provider.fileNames())
    }

    @Test fun disabledArchiveAndImportedOrUnverifiedContentAreNotPublished() {
        selectArchiveRoot()
        val uri = provider.sourceDocument("input.txt", "not generated".toByteArray())
        val base = contentArtifact("content-unused", uri, "input.txt")
        val ledger = NexoArtifactLedger(context)
        GeneratedFilesArchiveSettingsStore.setEnabled(context, false)
        ledger.record(base.copy(id = "disabled"))
        GeneratedFilesArchiveSettingsStore.setEnabled(context, true)
        ledger.record(base.copy(id = "pending", status = ArtifactStatus.PENDING))
        ledger.record(base.copy(id = "failed", status = ArtifactStatus.FAILED))
        ledger.record(base.copy(id = "input", kind = "input"))
        ledger.record(base.copy(id = "manual", runId = "manual-import"))
        ledger.record(base.copy(id = "subject", runId = "subject-import"))
        val workspace = TerminalPrivateStorage.workspace(context.filesDir).apply { mkdirs() }
        workspace.resolve("manual-import.txt").writeText("legacy workspace import")
        ledger.record(base.copy(id = "workspace-import", runId = "manual-import", location = "workspace", path = "manual-import.txt"))

        assertTrue(provider.fileNames().isEmpty())
        assertEquals(7, ledger.list().size)
    }

    @Test fun unusableContentNeverPublishesOrLeavesAStagedFile() {
        selectArchiveRoot()
        val empty = provider.sourceDocument("empty.pdf", byteArrayOf())
        val oversized = provider.sourceDocument("oversized.pdf", byteArrayOf())
        // No declared size: the stream bound, not provider metadata, must reject this.
        RandomAccessFile(provider.sourceFile(oversized), "rw").use { it.setLength(32L * 1024 * 1024 + 1) }
        val missing = empty.buildUpon().appendPath("missing").build()
        val short = provider.sourceDocument("short.pdf", "%PDF-1.7".toByteArray())
        val records = listOf(
            contentArtifact("empty", empty, "empty.pdf"),
            contentArtifact("oversized", oversized, "oversized.pdf"),
            contentArtifact("missing", missing, "missing.pdf"),
            contentArtifact("short", short, "short.pdf").copy(sizeBytes = 100),
        )
        val ledger = NexoArtifactLedger(context)
        records.forEach { record ->
            assertEquals(ArtifactStatus.VERIFIED, ledger.record(record).status)
            assertEquals(null, GeneratedFilesPublicationStore.read(context, record.id))
            assertTrue(provider.fileNames().isEmpty())
        }
        assertEquals(records.size, ledger.list().size)
        assertEquals(32L * 1024 * 1024 + 1, provider.sourceFile(oversized).length())
    }

    @Test fun rejectedRenameCleansUpTheReturnedDocumentIdButNotExistingFiles() {
        selectArchiveRoot()
        val data = "%PDF-1.7\nsource".toByteArray()
        val uri = provider.sourceDocument("original.pdf", data)
        val ledger = NexoArtifactLedger(context)
        ledger.record(contentArtifact("first-pdf", uri, "report.pdf"))
        provider.rewriteNextRename = true
        val rejected = contentArtifact("second-pdf", uri, "report.pdf")
        ledger.record(rejected)

        assertEquals(null, GeneratedFilesPublicationStore.read(context, rejected.id))
        assertEquals(listOf("report.pdf"), provider.fileNames())
        assertArrayEquals(data, provider.read("report.pdf"))
        assertEquals(uri.toString(), ledger.find(rejected.id)?.path)
    }

    @Test fun modelAttachmentsPublishDrawingPngAndPdfThroughTheActualCapturePath() {
        selectArchiveRoot()
        val png = byteArrayOf(0x89.toByte(), 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a)
        val pdf = "%PDF-1.7\nattachment fixture\n%%EOF".toByteArray()
        NexoExecutionStore(context).use { store ->
            val request = RunRequest(
                runId = RunId("drawing-attachments"), source = RunSource.CHAT, mode = RunMode.CHAT,
                hostId = HostId("native-android"), budget = RunBudget(hardToolCalls = 1, hardDurationMs = 30_000),
            )
            val controller = AgentRunController()
            NexoExecutionRecorder(store, request).apply { bindController(controller); start() }
            val outputs = RuntimeInvocationScope.withController(controller) {
                RunArtifactCapture.modelResult(context, request.runId.value, 1, listOf(
                    AgentModelClient.ToolFile("drawing.png", "image/png", png),
                    AgentModelClient.ToolFile("drawing.pdf", "application/pdf", pdf),
                ), "conversation", "drawing-attachments")
            }
            assertEquals(2, outputs.size)
            outputs.forEach { output ->
                assertEquals("绘画会话/drawing-attachments/${output.name}",
                    GeneratedFilesPublicationStore.read(context, output.id)?.relativePath)
            }
            assertArrayEquals(png, provider.read("drawing.png"))
            assertArrayEquals(pdf, provider.read("drawing.pdf"))
        }
    }

    private fun selectArchiveRoot() {
        GeneratedFilesArchiveSettingsStore.selectTree(context, DocumentsContract.buildTreeDocumentUri(AUTHORITY, "root"), "Nexo outputs")
    }

    private fun contentArtifact(id: String, uri: Uri, label: String) = ArtifactRecord(
        id = id, runId = "generated-content", path = uri.toString(), label = label, kind = "file",
        status = ArtifactStatus.VERIFIED, createdAt = 1L, verifiedAt = 1L, location = "content",
    )

    @Test fun workspaceWriteCreatesParentsAndArchivesForTheDrawingWithoutAProject() {
        val tree = DocumentsContract.buildTreeDocumentUri(AUTHORITY, "root")
        GeneratedFilesArchiveSettingsStore.selectTree(context, tree, "Nexo outputs")
        val target = TerminalPrivateStorage.workspace(context.filesDir).resolve("samples/new-parent/result.txt")
        assertFalse(target.parentFile!!.exists())
        NexoExecutionStore(context).use { store ->
            val request = RunRequest(
                runId = RunId("drawing-write"), source = RunSource.CHAT, mode = RunMode.CHAT,
                hostId = HostId("native-android"), budget = RunBudget(hardToolCalls = 2, hardDurationMs = 30_000),
            )
            val recorder = NexoExecutionRecorder(store, request)
            val controller = AgentRunController()
            recorder.bindController(controller)
            recorder.start()
            RuntimeInvocationScope.withController(controller) {
                AgentLocalTools(context = context, logger = AndroidAgentLogger, terminalToolsEnabled = { true },
                    rootAvailable = { false }, artifactSubjectType = "conversation", artifactSubjectId = "drawing-1").use { tools ->
                    fun write(id: String, path: String) = JSONObject(tools.execute(AgentModelClient.ToolCall(id, "write_file",
                        JSONObject().put("path", path).put("content", "本地样本").put("identity", "user").toString())).content)
                    val rejected = write("uri-as-path", tree.toString())
                    assertFalse(rejected.toString(), rejected.getBoolean("ok"))
                    assertEquals("UNSUPPORTED_FILE_REFERENCE", rejected.getString("code"))
                    val saved = write("workspace-file", target.absolutePath)
                    assertTrue(saved.toString(), saved.getBoolean("ok"))
                    assertEquals("published", saved.getString("publication"))
                    assertEquals("绘画会话/drawing-1/result.txt", saved.getString("visible_path"))
                    assertArrayEquals(target.readBytes(), provider.read("result.txt"))
                    assertEquals("本地样本", target.readText())
                    assertEquals(saved.getString("artifact_id"), NexoArtifactLedger(context).forSubject("conversation", "drawing-1").single().id)
                }
            }
        }
    }

    @Test fun workspaceArtifactCannotArchiveAnEscapedPath() {
        val tree = DocumentsContract.buildTreeDocumentUri(AUTHORITY, "root")
        GeneratedFilesArchiveSettingsStore.selectTree(context, tree, "Nexo outputs")
        val workspace = TerminalPrivateStorage.workspace(context.filesDir).apply { mkdirs() }
        workspace.parentFile!!.resolve("outside.txt").writeText("not a workspace artifact")
        val outside = ArtifactRecord(id = "outside", runId = "run", path = "../outside.txt", label = "outside.txt",
            kind = "file", status = ArtifactStatus.VERIFIED, createdAt = 1L, verifiedAt = 1L, location = "workspace")
        assertEquals(null, GeneratedFilesArchive.publishArtifact(context, outside))
        assertTrue(provider.fileNames().isEmpty())
    }

    @Test fun deliverFileToolRegistersWorkspaceOutputAndReportsVisibleLocation() {
        val tree = DocumentsContract.buildTreeDocumentUri(AUTHORITY, "root")
        GeneratedFilesArchiveSettingsStore.selectTree(context, tree, "Nexo outputs")
        val source = TerminalPrivateStorage.workspace(context.filesDir).resolve("terminal-output/report.md").apply {
            parentFile!!.mkdirs()
            writeText("# Delivered report")
        }
        NexoExecutionStore(context).use { store ->
            val request = RunRequest(
                runId = RunId("deliver-tool-run"),
                source = RunSource.CHAT,
                mode = RunMode.CHAT,
                hostId = HostId("native-android"),
                budget = RunBudget(hardToolCalls = 1, hardDurationMs = 30_000),
            )
            val recorder = NexoExecutionRecorder(store, request)
            val controller = AgentRunController()
            recorder.bindController(controller)
            recorder.start()
            val result = RuntimeInvocationScope.withController(controller) {
                AgentLocalTools(
                    context = context,
                    logger = AndroidAgentLogger,
                    terminalToolsEnabled = { true },
                    rootAvailable = { false },
                ).use { tools ->
                    tools.execute(AgentModelClient.ToolCall(
                        id = "deliver-call",
                        name = "deliver_file",
                        argumentsJson = """{"path":"terminal-output/report.md"}""",
                    )).content
                }
            }
            val payload = JSONObject(result)
            assertTrue(payload.getBoolean("ok"))
        assertEquals("published", payload.getString("publication"))
            assertEquals("应用功能/report.md", payload.getString("visible_path"))
            assertArrayEquals(source.readBytes(), provider.read("report.md"))
        }
    }

    @Test fun replayingAnArtifactDoesNotPublishAnotherCopy() {
        val tree = DocumentsContract.buildTreeDocumentUri(AUTHORITY, "root")
        GeneratedFilesArchiveSettingsStore.selectTree(context, tree, "Nexo outputs")
        TerminalPrivateStorage.workspace(context.filesDir).resolve("registered/replay.txt").apply {
            parentFile!!.mkdirs()
            writeText("replay")
        }
        val record = ArtifactRecord(
            id = "artifact-replay-once", runId = "run-replay", path = "registered/replay.txt",
            label = "replay.txt", kind = "file", status = ArtifactStatus.VERIFIED,
            createdAt = 1L, verifiedAt = 1L, location = "workspace",
        )
        val ledger = NexoArtifactLedger(context)
        ledger.record(record)
        val first = requireNotNull(GeneratedFilesPublicationStore.read(context, record.id))
        ledger.record(record)

        assertEquals(first, GeneratedFilesPublicationStore.read(context, record.id))
        assertEquals(listOf("replay.txt"), provider.fileNames())
    }

    @Test fun deliverFileRegistersMeetingOutputWithoutExternalArchive() {
        val source = TerminalPrivateStorage.workspace(context.filesDir).resolve("terminal-output/meeting-report.md").apply {
            parentFile!!.mkdirs()
            writeText("# Meeting report")
        }
        NexoExecutionStore(context).use { store ->
            val request = RunRequest(
                runId = RunId("deliver-meeting-run"), source = RunSource.CHAT, mode = RunMode.CHAT,
                hostId = HostId("native-android"), budget = RunBudget(hardToolCalls = 1, hardDurationMs = 30_000),
            )
            val recorder = NexoExecutionRecorder(store, request)
            val controller = AgentRunController()
            recorder.bindController(controller)
            recorder.start()
            val result = RuntimeInvocationScope.withController(controller) {
                AgentLocalTools(context = context, logger = AndroidAgentLogger, terminalToolsEnabled = { true },
                    rootAvailable = { false }, artifactSubjectType = "meeting", artifactSubjectId = "room-1").use { tools ->
                    tools.execute(AgentModelClient.ToolCall("meeting-call", "deliver_file",
                        JSONObject().put("path", "terminal-output/meeting-report.md").toString())).content
                }
            }
            val payload = JSONObject(result)
            assertTrue(payload.getBoolean("ok"))
            assertEquals("not_configured", payload.getString("publication"))
            val records = NexoArtifactLedger(context).forSubject("meeting", "room-1")
            assertEquals(payload.getString("artifact_id"), records.single().id)
            assertEquals(source.readText(), kotlinx.coroutines.runBlocking { NexoArtifactAccess(context).readText(records.single().id) })
            assertTrue(NexoArtifactLedger(context).forSubject("meeting", "room-2").isEmpty())
        }
    }

    private companion object { const val AUTHORITY = "nexo.generated-files.test" }
}

private class GeneratedFilesTestDocumentsProvider : DocumentsProvider() {
    private data class Node(val id: String, val parentId: String?, var name: String, val directory: Boolean, val file: File?)
    private val nodes = linkedMapOf(
        "root" to Node("root", null, "Nexo outputs", true, null),
        "source" to Node("source", null, "Source documents", true, null),
    )
    private var sequence = 0
    var rewriteNextRename = false

    fun read(name: String): ByteArray = nodes.values.single { it.name == name && !it.directory }.file!!.readBytes()
    fun fileNames(): List<String> = nodes.values.filter { !it.directory && isChildDocument("root", it.id) }.map { it.name }

    fun sourceDocument(name: String, bytes: ByteArray): Uri {
        val id = createDocument("source", "application/octet-stream", name)
        nodes.getValue(id).file!!.writeBytes(bytes)
        return DocumentsContract.buildDocumentUri("nexo.generated-files.test", id)
    }

    fun sourceFile(uri: Uri): File = nodes.getValue(DocumentsContract.getDocumentId(uri)).file!!

    override fun onCreate() = true

    override fun createDocument(parentDocumentId: String, mimeType: String, displayName: String): String {
        requireNotNull(nodes[parentDocumentId]).also { require(it.directory) }
        val id = "document-${++sequence}"
        val directory = mimeType == DocumentsContract.Document.MIME_TYPE_DIR
        nodes[id] = Node(
            id = id,
            parentId = parentDocumentId,
            name = displayName,
            directory = directory,
            file = if (directory) null else File.createTempFile("generated-", ".bin", requireNotNull(context).cacheDir),
        )
        return id
    }

    override fun renameDocument(documentId: String, displayName: String): String {
        if (rewriteNextRename) {
            rewriteNextRename = false
            val old = requireNotNull(nodes.remove(documentId))
            val newId = "document-${++sequence}"
            nodes[newId] = old.copy(id = newId, name = "renamed-$displayName")
            return newId
        }
        requireNotNull(nodes[documentId]).name = displayName
        return documentId
    }

    override fun deleteDocument(documentId: String) {
        requireNotNull(nodes.remove(documentId)).file?.delete()
    }

    override fun queryRoots(projection: Array<out String>?): Cursor {
        val columns = projection ?: arrayOf(DocumentsContract.Root.COLUMN_ROOT_ID, DocumentsContract.Root.COLUMN_TITLE)
        return MatrixCursor(columns).apply {
            addRow(columns.map { column ->
                when (column) {
                    DocumentsContract.Root.COLUMN_ROOT_ID -> "root"
                    DocumentsContract.Root.COLUMN_TITLE -> "Nexo outputs"
                    else -> null
                }
            })
        }
    }

    override fun queryDocument(documentId: String, projection: Array<out String>?): Cursor =
        rows(listOf(documentId), projection)

    override fun queryChildDocuments(parentDocumentId: String, projection: Array<out String>?, sortOrder: String?): Cursor =
        rows(nodes.values.filter { it.parentId == parentDocumentId }.map { it.id }, projection)

    override fun isChildDocument(parentDocumentId: String, documentId: String): Boolean {
        var current = nodes[documentId]?.parentId
        while (current != null) {
            if (current == parentDocumentId) return true
            current = nodes[current]?.parentId
        }
        return false
    }

    private fun rows(ids: List<String>, projection: Array<out String>?): Cursor {
        val columns = projection ?: arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
        )
        return MatrixCursor(columns).apply {
            ids.forEach { id ->
                val node = nodes[id] ?: return@forEach
                addRow(columns.map { column ->
                    when (column) {
                        DocumentsContract.Document.COLUMN_DOCUMENT_ID -> id
                        DocumentsContract.Document.COLUMN_DISPLAY_NAME -> node.name
                        DocumentsContract.Document.COLUMN_MIME_TYPE -> if (node.directory) {
                            DocumentsContract.Document.MIME_TYPE_DIR
                        } else if (node.parentId == "source") "application/octet-stream" else "text/plain"
                        DocumentsContract.Document.COLUMN_SIZE -> node.file?.length()
                        DocumentsContract.Document.COLUMN_LAST_MODIFIED -> node.file?.lastModified()
                        DocumentsContract.Document.COLUMN_FLAGS -> DocumentsContract.Document.FLAG_SUPPORTS_RENAME
                        else -> null
                    }
                })
            }
        }
    }

    override fun openDocument(documentId: String, mode: String, signal: CancellationSignal?): ParcelFileDescriptor {
        val file = nodes[documentId]?.file ?: throw FileNotFoundException(documentId)
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.parseMode(mode))
    }
}
