package io.github.mangi.nexo.fork.a2a

import java.io.ByteArrayInputStream
import java.io.File
import java.nio.file.Files
import java.util.Base64
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class A2AArtifactRelayTest {
    private lateinit var tempRoot: File
    private lateinit var workspaceRoot: File
    private lateinit var relay: A2AArtifactRelay

    @Before
    fun setUp() {
        tempRoot = Files.createTempDirectory("nexo-artifact-relay-test").toFile()
        workspaceRoot = File(tempRoot, "workspace").apply { mkdirs() }
        relay = A2AArtifactRelay(
            maxInlineBytes = 4_096L,
            maxStreamedBytes = 16_384L,
            clockMs = { 1_760_000_000_000L },
        )
    }

    @After
    fun tearDown() {
        tempRoot.deleteRecursively()
    }

    @Test
    fun packUnpackRoundtripWithSha256VerificationAndA2AArtifactConversion() {
        val input = File(workspaceRoot, "reports/q4-summary.md").apply {
            parentFile?.mkdirs()
            writeText("# Q4 Summary\nAll metrics green.", Charsets.UTF_8)
        }
        val packed = relay.packFile(
            workspaceRoot = workspaceRoot,
            sourceFile = input,
            sourceDeviceId = "phone-pixel",
            targetPeerId = "desktop-mac",
            taskId = "task-2026-01",
        )
        assertTrue(packed is ArtifactRelayResult.Success)
        val envelope = (packed as ArtifactRelayResult.Success).value
        assertEquals("reports/q4-summary.md", envelope.fileName)
        assertEquals("text/markdown", envelope.mimeType)
        assertEquals(input.length(), envelope.sizeBytes)
        assertEquals(A2AArtifactRelay.sha256Bytes(input.readBytes()), envelope.sha256)

        // Verify A2AArtifact protocol roundtrip
        val converted = RelayArtifactEnvelope.fromA2AArtifact(envelope.toA2AArtifact())
        assertNotNull(converted)
        assertEquals(envelope, converted)

        // Unpack into target workspace and verify exact content & confinement under /workspace/relay/<taskId>/
        val targetWorkspace = File(tempRoot, "peer_workspace").apply { mkdirs() }
        val unpacked = relay.unpackEnvelope(envelope, targetWorkspace)
        assertTrue(unpacked is ArtifactRelayResult.Success)
        val outFile = (unpacked as ArtifactRelayResult.Success).value
        assertTrue(outFile.canonicalPath.startsWith(File(targetWorkspace, "relay/task-2026-01").canonicalPath))
        assertArrayEquals(input.readBytes(), outFile.readBytes())
    }

    @Test
    fun streamedPackUnpackRoundtripVerifiesSha256() {
        val payload = ByteArray(6_000) { (it % 251).toByte() }
        val largeFile = File(workspaceRoot, "model-output.bin").apply { writeBytes(payload) }

        val packed = relay.packFile(
            workspaceRoot = workspaceRoot,
            sourceFile = largeFile,
            sourceDeviceId = "phone-1",
            targetPeerId = "desktop-1",
            taskId = "task-stream-1",
            chunkedStreamRef = "https://peer.tailnet.ts.net/a2a/streams/chunk-1",
        )
        assertTrue(packed is ArtifactRelayResult.Success)
        val envelope = (packed as ArtifactRelayResult.Success).value
        assertEquals(null, envelope.base64Payload)
        assertEquals("https://peer.tailnet.ts.net/a2a/streams/chunk-1", envelope.chunkedStreamRef)

        val destWorkspace = File(tempRoot, "dest_stream").apply { mkdirs() }
        val unpacked = relay.unpackStreamedEnvelope(envelope, ByteArrayInputStream(payload), destWorkspace)
        assertTrue(unpacked is ArtifactRelayResult.Success)
        assertArrayEquals(payload, (unpacked as ArtifactRelayResult.Success).value.readBytes())
    }

    @Test
    fun corruptedSha256RejectedWithoutMaterializingFile() {
        val payload = "verified payload bytes".toByteArray(Charsets.UTF_8)
        val corruptedEnvelope = RelayArtifactEnvelope(
            relayId = "relay-corrupt",
            sourceDeviceId = "desktop-1",
            targetPeerId = "phone-1",
            taskId = "task-bad-sha",
            fileName = "result.txt",
            mimeType = "text/plain",
            sizeBytes = payload.size.toLong(),
            sha256 = "f".repeat(64),
            base64Payload = Base64.getEncoder().encodeToString(payload),
            createdAt = 1_760_000_000_000L,
        )
        val res = relay.unpackEnvelope(corruptedEnvelope, workspaceRoot)
        assertTrue(res is ArtifactRelayResult.Rejected)
        assertEquals(A2AArtifactRelay.CODE_SHA256_MISMATCH, (res as ArtifactRelayResult.Rejected).code)
        assertFalse(File(workspaceRoot, "relay/task-bad-sha/result.txt").exists())
    }

    @Test
    fun pathTraversalAndAbsolutePathsRejectedOnPackAndUnpack() {
        val payload = "safe".toByteArray(Charsets.UTF_8)
        val base64 = Base64.getEncoder().encodeToString(payload)
        val sha = A2AArtifactRelay.sha256Bytes(payload)

        val traversalNames = listOf("../escape.txt", "sub/../../escape.txt", "/etc/passwd", "C:\\Windows\\win.ini", "dir\\bad.txt")
        for (badName in traversalNames) {
            val env = RelayArtifactEnvelope("r-1", "p1", "p2", "task-1", badName, "text/plain", payload.size.toLong(), sha, base64, null, 1L)
            val res = relay.unpackEnvelope(env, workspaceRoot)
            assertTrue("Expected rejection for $badName", res is ArtifactRelayResult.Rejected)
            assertEquals(A2AArtifactRelay.CODE_PATH_TRAVERSAL, (res as ArtifactRelayResult.Rejected).code)
        }

        // Invalid taskId traversal
        val badTaskEnv = RelayArtifactEnvelope("r-2", "p1", "p2", "../escape", "ok.txt", "text/plain", payload.size.toLong(), sha, base64, null, 1L)
        val badTaskRes = relay.unpackEnvelope(badTaskEnv, workspaceRoot)
        assertTrue(badTaskRes is ArtifactRelayResult.Rejected)
        assertEquals(A2AArtifactRelay.CODE_PATH_TRAVERSAL, (badTaskRes as ArtifactRelayResult.Rejected).code)

        // Pack file outside workspace root is rejected
        val outsideFile = File(tempRoot, "outside-secret.txt").apply { writeText("outside") }
        val outsidePack = relay.packFile(workspaceRoot, outsideFile, "phone", "desktop", "task-1")
        assertTrue(outsidePack is ArtifactRelayResult.Rejected)
        assertEquals(A2AArtifactRelay.CODE_PATH_TRAVERSAL, (outsidePack as ArtifactRelayResult.Rejected).code)
    }

    @Test
    fun oversizeInlineAndStreamedArtifactsRejected() {
        val inlineOver = File(workspaceRoot, "inline-over.bin").apply { writeBytes(ByteArray(5_000)) }
        val inlineRes = relay.packFile(workspaceRoot, inlineOver, "phone", "desktop", "task-big")
        assertTrue(inlineRes is ArtifactRelayResult.Rejected)
        assertEquals(A2AArtifactRelay.CODE_INLINE_TOO_LARGE, (inlineRes as ArtifactRelayResult.Rejected).code)

        val streamOver = File(workspaceRoot, "stream-over.bin").apply { writeBytes(ByteArray(20_000)) }
        val streamRes = relay.packFile(
            workspaceRoot = workspaceRoot,
            sourceFile = streamOver,
            sourceDeviceId = "phone",
            targetPeerId = "desktop",
            taskId = "task-huge",
            chunkedStreamRef = "https://peer.local/chunk",
        )
        assertTrue(streamRes is ArtifactRelayResult.Rejected)
        assertEquals(A2AArtifactRelay.CODE_FILE_TOO_LARGE, (streamRes as ArtifactRelayResult.Rejected).code)
    }

    @Test
    fun rl4SensitiveFilenamesAndCredentialContentBlockedUnlessExplicitlyAuthorized() {
        val sensitiveFiles = listOf(
            ".env" to "APP_MODE=prod",
            "cookies.json" to "{\"session\":\"abc\"}",
            "id_rsa" to "placeholder ssh key",
            "notes.txt" to "-----BEGIN RSA PRIVATE KEY-----\nMIIEowIBAAKCAQEA\n-----END RSA PRIVATE KEY-----",
            "sms.txt" to "登录验证码：839204 请勿泄露",
        )
        for ((name, content) in sensitiveFiles) {
            val file = File(workspaceRoot, name).apply { writeText(content, Charsets.UTF_8) }
            val blocked = relay.packFile(workspaceRoot, file, "phone", "desktop", "task-rl4", explicitlyAuthorizedByOwner = false)
            assertTrue("Expected RL4 block for $name", blocked is ArtifactRelayResult.Rejected)
            assertEquals(A2AArtifactRelay.CODE_RL4_SENSITIVE_BLOCKED, (blocked as ArtifactRelayResult.Rejected).code)

            // Only passes after explicit local owner authorization
            val authorized = relay.packFile(workspaceRoot, file, "phone", "desktop", "task-rl4", explicitlyAuthorizedByOwner = true)
            assertTrue("Expected authorized relay for $name", authorized is ArtifactRelayResult.Success)
        }
    }

    @Test
    fun delegateComputePackagesInputsAndMaterializesVerifiedOutputsUnderRelayTaskDir() = runBlocking {
        val inputCsv = File(workspaceRoot, "data.csv").apply { writeText("month,rev\n1,100\n2,180\n", Charsets.UTF_8) }
        val outputBytes = "Chart Summary: +80% growth".toByteArray(Charsets.UTF_8)
        val outputEnvelope = RelayArtifactEnvelope(
            relayId = "relay-out-1",
            sourceDeviceId = "desktop-gpu",
            targetPeerId = "phone-nexo",
            taskId = "compute-01",
            fileName = "charts/growth.txt",
            mimeType = "text/plain",
            sizeBytes = outputBytes.size.toLong(),
            sha256 = A2AArtifactRelay.sha256Bytes(outputBytes),
            base64Payload = Base64.getEncoder().encodeToString(outputBytes),
            createdAt = 1_760_000_005_000L,
        )

        val result = relay.delegateCompute(
            workspaceRoot = workspaceRoot,
            taskId = "compute-01",
            sourceDeviceId = "phone-nexo",
            targetPeerId = "desktop-gpu",
            prompt = "Analyze revenue growth",
            inputFiles = listOf(inputCsv),
            transport = RelayComputePeerTransport { req ->
                assertEquals(1, req.inputArtifacts.size)
                assertEquals("data.csv", req.inputArtifacts.single().fileName)
                RelayComputeResult(
                    taskId = req.taskId,
                    peerId = req.targetPeerId,
                    ok = true,
                    summary = "分析完成",
                    outputArtifacts = listOf(outputEnvelope),
                )
            },
        )
        assertTrue(result is ArtifactRelayResult.Success)
        val materialized = (result as ArtifactRelayResult.Success).value
        assertTrue(materialized.ok)
        assertEquals(1, materialized.materializedFiles.size)
        val expectedFile = File(workspaceRoot, "relay/compute-01/charts/growth.txt")
        assertTrue(expectedFile.isFile)
        assertArrayEquals(outputBytes, expectedFile.readBytes())
    }
}
