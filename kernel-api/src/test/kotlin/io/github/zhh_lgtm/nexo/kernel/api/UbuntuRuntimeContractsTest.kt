package io.github.zhh_lgtm.nexo.kernel.api

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UbuntuRuntimeContractsTest {

    @Test
    fun validRequestAndResultDefaultsHoldInvariants() {
        val req = UbuntuSubprocessRequest(
            command = listOf("python3", "-m", "json.tool"),
            workDir = "/workspace/demo",
            env = mapOf("NEXO_PLUGIN_ID" to "weather", "LC_ALL" to "C.UTF-8"),
            timeoutMs = 15_000L,
            maxOutputBytes = 64 * 1024,
            requireRootless = true,
            extraReadOnlyMounts = mapOf("/data/local/plugin-assets" to "/mnt/plugin"),
        )
        assertEquals("/workspace/demo", req.workDir)
        assertTrue(req.requireRootless)
        assertEquals(1, req.extraReadOnlyMounts.size)

        val okRes = UbuntuSubprocessResult(exitCode = 0, stdout = "{}", durationMs = 42L)
        assertTrue(okRes.ok)

        val timedOutRes = UbuntuSubprocessResult(exitCode = 0, timedOut = true, durationMs = 15_000L)
        assertFalse(timedOutRes.ok)

        val failedRes = UbuntuSubprocessResult(exitCode = 2, stderr = "error", durationMs = 10L)
        assertFalse(failedRes.ok)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsEmptyCommand() {
        UbuntuSubprocessRequest(command = emptyList())
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsRelativeWorkDir() {
        UbuntuSubprocessRequest(command = listOf("ls"), workDir = "workspace/relative")
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsTraversalWorkDir() {
        UbuntuSubprocessRequest(command = listOf("ls"), workDir = "/workspace/../etc")
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsOutOfBoundsTimeout() {
        UbuntuSubprocessRequest(command = listOf("ls"), timeoutMs = 100L)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsInvalidEnvKey() {
        UbuntuSubprocessRequest(command = listOf("ls"), env = mapOf("BAD-KEY" to "1"))
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsInvalidReadOnlyGuestMount() {
        UbuntuSubprocessRequest(
            command = listOf("ls"),
            extraReadOnlyMounts = mapOf("/host/dir" to "/mnt/../escape"),
        )
    }
}
