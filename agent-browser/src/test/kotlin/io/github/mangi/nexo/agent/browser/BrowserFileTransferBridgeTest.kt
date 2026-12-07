package io.github.mangi.nexo.agent.browser

import android.app.Application
import android.net.Uri
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.nio.file.Files
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
class BrowserFileTransferBridgeTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun uploadResolutionAllowsWorkspaceFilesAndRejectsTraversalOrOutsideRoots() {
        val workspace = tempFolder.newFolder("workspace")
        val outside = tempFolder.newFolder("outside")
        val allowedFile = File(workspace, "docs/report.pdf").apply {
            parentFile?.mkdirs()
            writeText("pdf-content")
        }
        val secretFile = File(outside, "secret.key").apply { writeText("top-secret") }

        val bridge = BrowserFileTransferBridge()
        // Unconfigured roots must reject.
        assertTrue(bridge.resolveAuthorizedUploadFile(allowedFile.absolutePath).isFailure)

        bridge.setAllowedUploadRoots(listOf(workspace))

        // Relative, guest /workspace/..., and canonical absolute paths inside root succeed.
        assertEquals(allowedFile.canonicalFile, bridge.resolveAuthorizedUploadFile("docs/report.pdf").getOrThrow())
        assertEquals(allowedFile.canonicalFile, bridge.resolveAuthorizedUploadFile("/workspace/docs/report.pdf").getOrThrow())
        assertEquals(allowedFile.canonicalFile, bridge.resolveAuthorizedUploadFile(allowedFile.absolutePath).getOrThrow())

        // Path traversal and outside-root files are strictly rejected with SecurityException.
        val traversal = bridge.resolveAuthorizedUploadFile("../outside/secret.key").exceptionOrNull()
        assertTrue(traversal is SecurityException)

        val outsideErr = bridge.resolveAuthorizedUploadFile(secretFile.absolutePath).exceptionOrNull()
        assertTrue(outsideErr is SecurityException)

        // Empty file rejected.
        File(workspace, "empty.txt").writeBytes(ByteArray(0))
        assertEquals("UPLOAD_FILE_EMPTY", bridge.resolveAuthorizedUploadFile("empty.txt").exceptionOrNull()?.message)

        // Symbolic link escaping workspace root is rejected (when OS permits symlink creation).
        val linkPath = File(workspace, "escape-link.txt").toPath()
        val symlinkCreated = runCatching { Files.createSymbolicLink(linkPath, secretFile.toPath()); true }.getOrDefault(false)
        if (symlinkCreated) {
            assertTrue(bridge.resolveAuthorizedUploadFile("escape-link.txt").exceptionOrNull() is SecurityException)
        }
    }

    @Test
    fun armedFileChooserUploadIsSingleUseAndRespectsExpiry() {
        val bridge = BrowserFileTransferBridge()
        val uri = Uri.parse("file:///workspace/sample.png")
        bridge.armFileChooserUpload(arrayOf(uri), ttlMs = 5_000L)

        val consumed = bridge.consumeArmedUpload()
        assertNotNull(consumed)
        assertEquals(1, consumed!!.size)
        assertEquals(uri, consumed[0])
        assertNull(bridge.consumeArmedUpload())

        bridge.armFileChooserUpload(arrayOf(uri), ttlMs = 1_000L)
        assertNull(bridge.consumeArmedUpload(nowMs = System.currentTimeMillis() + 10_000L))
    }

    @Test
    fun sanitizeFileNameStripsTraversalAndInfersExtensionFromMimeType() {
        val bridge = BrowserFileTransferBridge()
        assertEquals("report.pdf", bridge.sanitizeFileName("../../evil/report.pdf", "http://127.0.0.1/dl", "application/pdf"))
        assertEquals("export.csv", bridge.sanitizeFileName(null, "http://127.0.0.1/files/export", "text/csv"))
        assertFalse(bridge.sanitizeFileName("a\\..\\b\u0000c.txt", "http://127.0.0.1/", "text/plain").contains(".."))
    }

    @Test
    fun captureDownloadSavesIntoWorkspaceDirSendsSameOriginCookieAndNotifiesCallback() {
        val downloadsDir = tempFolder.newFolder("downloads")
        val bridge = BrowserFileTransferBridge(maxDownloadBytes = 1024L)
        bridge.setDownloadRootDir(downloadsDir)
        val callbackRecord = AtomicReference<BrowserDownloadRecord?>()
        bridge.setOnDownloadCompletedListener { callbackRecord.set(it) }

        val receivedCookie = AtomicReference<String?>()
        ServerSocket(0, 4, InetAddress.getLoopbackAddress()).use { server ->
            val port = server.localPort
            val serverThread = Thread {
                server.accept().use { socket ->
                    val reader = socket.getInputStream().bufferedReader()
                    while (true) {
                        val line = reader.readLine() ?: break
                        if (line.isEmpty()) break
                        if (line.startsWith("Cookie:", ignoreCase = true)) {
                            receivedCookie.set(line.substringAfter(":").trim())
                        }
                    }
                    val body = "hello-nexo-download".toByteArray(Charsets.UTF_8)
                    val response = buildString {
                        append("HTTP/1.1 200 OK\r\n")
                        append("Content-Type: text/plain\r\n")
                        append("Content-Length: ${body.size}\r\n")
                        append("Connection: close\r\n\r\n")
                    }
                    socket.getOutputStream().write(response.toByteArray(Charsets.US_ASCII))
                    socket.getOutputStream().write(body)
                    socket.getOutputStream().flush()
                }
            }.apply { isDaemon = true; start() }

            val record = bridge.captureDownloadSync(
                url = "http://127.0.0.1:$port/files/notes",
                contentDisposition = """attachment; filename="../nested/report.txt"""",
                mimeType = "text/plain",
                cookieProvider = { "sid=demo123" },
            )
            serverThread.join(2_000L)

            assertEquals("completed", record.status)
            assertEquals("report.txt", record.fileName)
            assertEquals("sid=demo123", receivedCookie.get())
            assertEquals(record, callbackRecord.get())
            val savedFile = File(record.filePath)
            assertTrue(savedFile.canonicalPath.startsWith(downloadsDir.canonicalPath))
            assertEquals("hello-nexo-download", savedFile.readText())
            assertEquals(1, bridge.snapshotDownloads().size)
        }

        // Forbidden plugin host & non-HTTP schemes are rejected cleanly.
        val forbidden = bridge.captureDownloadSync(url = "https://auth.plugin.nexo.local/secret.json")
        assertEquals("failed", forbidden.status)
        assertEquals("FORBIDDEN_HOST", forbidden.error)

        val badScheme = bridge.captureDownloadSync(url = "file:///etc/passwd")
        assertEquals("failed", badScheme.status)
        assertEquals("UNSUPPORTED_SCHEME", badScheme.error)
    }

    @Test
    fun largeFileUploadRequiresFileChooserConsumptionOrSafeChunkedTransferAndNeverLeaksArmedUpload() {
        val workspace = tempFolder.newFolder("large-upload-ws")
        val largeFile = File(workspace, "video.bin").apply {
            writeBytes(ByteArray((BrowserFileTransferBridge.MAX_INLINE_UPLOAD_BYTES + 1024L).toInt()) { (it % 251).toByte() })
        }
        val bridge = BrowserFileTransferBridge()
        bridge.setAllowedUploadRoots(listOf(workspace))
        bridge.setUploadUriProvider { file -> Uri.parse("content://io.github.zhh_lgtm.nexo.files/terminal_workspace/${file.name}") }

        // 1. FileChooser consumes the armed content:// URI -> succeeds with method=file_chooser and leaves nothing armed.
        val consumedUris = AtomicReference<Array<Uri>?>(null)
        val okChooser = bridge.executeUpload(
            args = JSONObject().put("selector", "#upload").put("path", "/workspace/video.bin"),
            evaluate = { JSONObject().put("clicked", true) },
            waitAfterClick = { consumedUris.set(bridge.consumeArmedUpload()) },
        )
        assertEquals("file_chooser", okChooser.getString("method"))
        assertTrue(okChooser.getBoolean("consumed"))
        assertEquals("content", consumedUris.get()?.single()?.scheme)
        assertFalse(bridge.hasArmedUpload())

        // 2. FileChooser NOT consumed -> armed upload is immediately cleared in finally and safe chunked DataTransfer succeeds.
        val chunkCalls = AtomicInteger(0)
        val chunkedRes = bridge.executeUpload(
            args = JSONObject().put("selector", "#upload").put("path", "/workspace/video.bin"),
            evaluate = { script ->
                when {
                    script.contains("window.__nexoUploadChunks") && script.contains("ready: true") -> {
                        assertFalse("Unconsumed armed upload must be cleared before fallback", bridge.hasArmedUpload())
                        JSONObject().put("ready", true)
                    }
                    script.contains("chunks.push(bytes)") -> {
                        chunkCalls.incrementAndGet()
                        JSONObject().put("chunk_count", chunkCalls.get())
                    }
                    script.contains("new File(chunks") ->
                        JSONObject().put("file_name", largeFile.name).put("size_bytes", largeFile.length()).put("file_count", 1)
                    else -> JSONObject().put("clicked", true)
                }
            },
            waitAfterClick = { /* FileChooser blocked by Chromium */ },
        )
        assertEquals("chunked_data_transfer", chunkedRes.getString("method"))
        assertTrue(chunkedRes.getBoolean("consumed"))
        assertTrue("Large file should be split into multiple chunks", chunkCalls.get() >= 5)
        assertFalse(bridge.hasArmedUpload())

        // 3. FileChooser NOT consumed AND target is not an <input type=file> -> fails with UPLOAD_NOT_CONSUMED and clears armedUpload.
        val failure = assertThrows(BrowserSessionFailure::class.java) {
            bridge.executeUpload(
                args = JSONObject().put("selector", "#custom-btn").put("path", "/workspace/video.bin"),
                evaluate = { script ->
                    if (script.contains("window.__nexoUploadChunks") && script.contains("ready: true")) {
                        throw BrowserSessionFailure("SCRIPT_FAILED", "目标元素不是文件上传输入框")
                    }
                    JSONObject().put("clicked", true)
                },
                waitAfterClick = { /* not consumed */ },
            )
        }
        assertEquals("UPLOAD_NOT_CONSUMED", failure.code)
        assertFalse("Armed upload must never leak on failure", bridge.hasArmedUpload())
    }
}
