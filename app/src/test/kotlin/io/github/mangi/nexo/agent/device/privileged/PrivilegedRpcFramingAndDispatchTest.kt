package io.github.mangi.nexo.agent.device.privileged

import io.github.zhh_lgtm.nexo.kernel.api.PrivilegedOpResult
import io.github.zhh_lgtm.nexo.kernel.api.PrivilegedRpcOp
import io.github.zhh_lgtm.nexo.kernel.api.PrivilegedRpcRequest
import io.github.zhh_lgtm.nexo.kernel.api.PrivilegedTaskInfo
import io.github.zhh_lgtm.nexo.kernel.api.PrivilegedTier
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PrivilegedRpcFramingAndDispatchTest {

    @Test
    fun lengthPrefixedFramingRoundTripsAndRejectsOversizedFrames() {
        val token = PrivilegedRpcFraming.generateTokenHex()
        assertEquals(64, token.length)
        assertTrue(PrivilegedRpcFraming.constantTimeTokenEquals(token, token))
        assertFalse(PrivilegedRpcFraming.constantTimeTokenEquals(token, token.dropLast(1) + "z"))
        assertFalse(PrivilegedRpcFraming.constantTimeTokenEquals("", ""))

        val req = PrivilegedRpcRequest(
            requestId = "req-1",
            op = PrivilegedRpcOp.INPUT_TAP,
            token = token,
            params = mapOf("display_id" to "0", "x" to "123", "y" to "456"),
        )
        val out = ByteArrayOutputStream()
        PrivilegedRpcFraming.writeFrame(out, PrivilegedRpcFraming.encodeRequest(req))
        val frame = PrivilegedRpcFraming.readFrame(ByteArrayInputStream(out.toByteArray()))!!
        assertEquals(req, PrivilegedRpcFraming.decodeRequest(frame))

        val oversizedHeader = byteArrayOf(0x02, 0x00, 0x00, 0x00) // 32 MiB > 16 MiB cap
        var threw = false
        try {
            PrivilegedRpcFraming.readFrame(ByteArrayInputStream(oversizedHeader))
        } catch (_: IOException) {
            threw = true
        }
        assertTrue(threw)
    }

    @Test
    fun loopbackServerAuthenticatesDispatchesAndExitsOnRevoke() {
        val token = PrivilegedRpcFraming.generateTokenHex()
        val fakeOps = FakeSystemOps(uid = 0, tier = PrivilegedTier.TIER_1_ROOT)
        val config = PrivilegedBootstrapConfig(
            token = token,
            socketName = "",
            expectedClientUid = -1,
            parentPid = -1,
            idleTimeoutMs = 30_000L,
            allowLoopbackFallback = true,
        )
        PrivilegedRpcServerSession(
            config = config,
            ops = fakeOps,
            pid = 4321,
            bindLocalSocket = false,
            maxFrameBytes = 1024 * 1024,
        ).use { session ->
            val ready = session.start()
            assertTrue(ready.tcpPort in 1..65535)
            val parsedBanner = PrivilegedRpcFraming.parseReadyLine(PrivilegedRpcFraming.formatReadyLine(ready))!!
            assertEquals(ready.tcpPort, parsedBanner.tcpPort)
            assertEquals(0, parsedBanner.uid)
            assertFalse(PrivilegedRpcFraming.formatReadyLine(ready).contains(token))

            openDefaultSocketTransport(ready).use { transport ->
                val badAuth = transport.send(PrivilegedRpcRequest("r-bad", PrivilegedRpcOp.PING, "wrong-token"))
                assertFalse(badAuth.ok)
                assertEquals("UNAUTHORIZED", badAuth.code)
                assertEquals(0, fakeOps.tapCount)

                val ping = transport.send(PrivilegedRpcRequest("r-ping", PrivilegedRpcOp.PING, token))
                assertTrue(ping.ok)
                assertEquals(0, ping.uid)
                assertEquals("tier1_root", ping.payload["tier"])

                val hb = transport.send(PrivilegedRpcRequest("r-hb", PrivilegedRpcOp.HEARTBEAT, token))
                assertTrue(hb.ok)
                assertEquals("ALIVE", hb.code)

                val tap = transport.send(
                    PrivilegedRpcRequest(
                        "r-tap", PrivilegedRpcOp.INPUT_TAP, token,
                        mapOf("display_id" to "0", "x" to "100", "y" to "200"),
                    ),
                )
                assertTrue(tap.ok)
                assertEquals(1, fakeOps.tapCount)

                val shot = transport.send(PrivilegedRpcRequest("r-shot", PrivilegedRpcOp.SCREENSHOT, token))
                assertTrue(shot.ok)
                assertArrayEquals(fakeOps.fakePng, PrivilegedRpcFraming.decodeBase64(shot.binaryBase64!!))

                val revoke = transport.send(PrivilegedRpcRequest("r-rev", PrivilegedRpcOp.REVOKE, token))
                assertTrue(revoke.ok)
                assertEquals("REVOKED", revoke.code)
            }
            assertTrue(session.awaitShutdown(2_000L))
            assertFalse(session.isRunning)
        }
    }

    @Test
    fun watchdogTerminatesOnIdleTimeoutAndParentExit() {
        val now = AtomicLong(1_000L)
        val idleSession = PrivilegedRpcServerSession(
            config = PrivilegedBootstrapConfig(
                token = PrivilegedRpcFraming.generateTokenHex(),
                socketName = "",
                expectedClientUid = -1,
                parentPid = -1,
                idleTimeoutMs = 500L,
            ),
            ops = FakeSystemOps(uid = 2000, tier = PrivilegedTier.TIER_2_WIRELESS_ADB),
            clockMs = { now.get() },
            watchdogIntervalMs = 15L,
        )
        idleSession.use { session ->
            session.start()
            now.addAndGet(600L)
            assertTrue(session.awaitShutdown(2_000L))
        }

        val parentAlive = AtomicBoolean(true)
        val parentSession = PrivilegedRpcServerSession(
            config = PrivilegedBootstrapConfig(
                token = PrivilegedRpcFraming.generateTokenHex(),
                socketName = "",
                expectedClientUid = -1,
                parentPid = 99999,
                idleTimeoutMs = 60_000L,
            ),
            ops = FakeSystemOps(uid = 0, tier = PrivilegedTier.TIER_1_ROOT),
            watchdogIntervalMs = 15L,
            isParentAlive = { parentAlive.get() },
        )
        parentSession.use { session ->
            session.start()
            parentAlive.set(false)
            assertTrue(session.awaitShutdown(2_000L))
        }
    }

    @Test
    fun bootFileBootstrapIsImmediatelyUnlinkedAfterRead() {
        val tmp = File.createTempFile("nexo_priv_boot_test", ".json")
        val token = PrivilegedRpcFraming.generateTokenHex()
        tmp.writeText(
            PrivilegedRpcFraming.encodeBootstrapConfig(
                PrivilegedBootstrapConfig(token = token, socketName = "nexo_test", expectedClientUid = 10001, parentPid = 123),
            ),
        )
        assertTrue(tmp.exists())
        val loaded = NexoPrivilegedServerMain.readBootstrapConfig(arrayOf("--boot-file", tmp.absolutePath))
        assertEquals(token, loaded.token)
        assertFalse(tmp.exists())
    }

    internal class FakeSystemOps(
        override val uid: Int,
        override val tier: PrivilegedTier,
    ) : PrivilegedSystemOperations {
        val fakePng = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A)
        var tapCount = 0
        var lastText = ""

        override fun captureScreenshotPng(displayId: Int) = fakePng to ""
        override fun injectTap(displayId: Int, x: Int, y: Int): PrivilegedOpResult {
            tapCount++
            return PrivilegedOpResult(ok = true, executor = "fake_${tier.wireName}")
        }
        override fun injectLongPress(displayId: Int, x: Int, y: Int, durationMs: Int) =
            PrivilegedOpResult(ok = true, executor = "fake_${tier.wireName}")
        override fun injectSwipe(displayId: Int, x1: Int, y1: Int, x2: Int, y2: Int, durationMs: Int) =
            PrivilegedOpResult(ok = true, executor = "fake_${tier.wireName}")
        override fun injectKey(displayId: Int, keyCode: Int, metaState: Int) =
            PrivilegedOpResult(ok = true, executor = "fake_${tier.wireName}")
        override fun injectText(displayId: Int, text: String): PrivilegedOpResult {
            lastText = text
            return PrivilegedOpResult(ok = true, executor = "fake_${tier.wireName}")
        }
        override fun queryTopActivity(displayId: Int) =
            mapOf("package" to "com.example.top", "component" to "com.example.top/.Main", "display_id" to "$displayId")
        override fun queryTasks(displayId: Int?) = listOf(
            PrivilegedTaskInfo(taskId = 11, displayId = displayId ?: 0, packageName = "com.example.top", topActivity = "com.example.top/.Main"),
        )
        override fun moveTaskToDisplay(taskId: Int, targetDisplayId: Int, sourceDisplayId: Int?, packageName: String?) =
            PrivilegedOpResult(ok = true, code = "MOVED", extra = mapOf("task_id" to "$taskId"))
        override fun grantPermission(packageName: String, permission: String, userId: Int) =
            PrivilegedOpResult(ok = true, code = "GRANTED")
        override fun installPackage(apkPath: String, replaceExisting: Boolean, grantPermissions: Boolean) =
            PrivilegedOpResult(ok = true, code = "INSTALLED")
        override fun queryPackages(packageFilter: String?) = listOf("com.example.top")
        override fun execShell(command: String, timeoutMs: Long, maxOutputBytes: Int) =
            PrivilegedOpResult(ok = true, code = "OK", extra = mapOf("exit_code" to "0", "stdout" to "ok:$command"))
    }
}
