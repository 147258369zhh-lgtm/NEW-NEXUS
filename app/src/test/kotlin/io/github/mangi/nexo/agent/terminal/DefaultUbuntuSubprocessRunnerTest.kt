package io.github.mangi.nexo.agent.terminal

import io.github.zhh_lgtm.nexo.kernel.api.UbuntuSubprocessRequest
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class DefaultUbuntuSubprocessRunnerTest {
    @get:Rule
    val temporary = TemporaryFolder()

    @Test
    fun enforcesRequireRootlessProotAndWhitelistsEnvAndBuildsSafeCommand() = runBlocking {
        val rootfs = temporary.newFolder("ubuntu-rootfs")
        File(rootfs, LinuxEnvironmentPaths.READY_MARKER).writeText("version=24.04.5\n")
        var captured: DefaultUbuntuSubprocessRunner.SubprocessDispatch? = null
        val runner = DefaultUbuntuSubprocessRunner(
            rootfsProvider = { rootfs.absolutePath },
            preferredBackendProvider = { LinuxExecutionBackend.CHROOT },
            rootAvailable = { true },
            prootAvailable = { true },
            shellExecutor = { dispatch ->
                captured = dispatch
                OneShotShellResult(
                    exitCode = 0,
                    output = """{"ok":true}""".toByteArray(),
                    stderr = ByteArray(0),
                )
            },
        )

        assertTrue(runner.isAvailable(requireRootless = true))
        val result = runner.run(
            UbuntuSubprocessRequest(
                command = listOf("python3", "-c", "print('hi')"),
                workDir = "/workspace/plugin-a",
                env = mapOf(
                    "PLUGIN_ID" to "demo",
                    "LD_PRELOAD" to "/evil.so",
                    "PROOT_LOADER" to "/evil-loader",
                    "BASH_ENV" to "/evil.sh",
                ),
                timeoutMs = 5_500L,
                maxOutputBytes = 8192,
                requireRootless = true,
                extraReadOnlyMounts = mapOf("/host/plugin" to "/mnt/plugin"),
            ),
        )

        assertTrue(result.ok)
        assertEquals("""{"ok":true}""", result.stdout)
        val dispatch = requireNotNull(captured)
        assertEquals(LinuxExecutionBackend.PROOT, dispatch.backend)
        assertEquals("user", dispatch.identity)
        assertEquals(6L, dispatch.timeoutSeconds)
        assertEquals(8192, dispatch.maxOutputBytes)
        assertEquals("C.UTF-8", dispatch.env["LANG"])
        assertEquals("C.UTF-8", dispatch.env["LC_ALL"])
        assertEquals("demo", dispatch.env["PLUGIN_ID"])
        assertFalse("LD_PRELOAD" in dispatch.env)
        assertFalse("PROOT_LOADER" in dispatch.env)
        assertFalse("BASH_ENV" in dispatch.env)
        assertEquals("/mnt/plugin", dispatch.readOnlyMounts["/host/plugin"])
        assertTrue(dispatch.shellCommand.startsWith("cd '/workspace/plugin-a' || exit 72\nexec 'python3' '-c' "))
    }

    @Test
    fun reportsTimeoutAndMissingRuntimeCleanly() = runBlocking {
        val rootfs = temporary.newFolder("ubuntu-timeout")
        File(rootfs, LinuxEnvironmentPaths.READY_MARKER).writeText("version=24.04.5\n")
        val timeoutRunner = DefaultUbuntuSubprocessRunner(
            rootfsProvider = { rootfs.absolutePath },
            preferredBackendProvider = { LinuxExecutionBackend.PROOT },
            rootAvailable = { false },
            prootAvailable = { true },
            shellExecutor = {
                OneShotShellResult(
                    exitCode = -2,
                    output = "partial".toByteArray(),
                    stderr = "timeout".toByteArray(),
                    outputTruncated = true,
                )
            },
        )
        val res = timeoutRunner.run(UbuntuSubprocessRequest(command = listOf("sleep", "60"), timeoutMs = 1_000L, requireRootless = true))
        assertFalse(res.ok)
        assertTrue(res.timedOut)
        assertTrue(res.truncated)
        assertEquals("partial", res.stdout)

        val unavailableRunner = DefaultUbuntuSubprocessRunner(
            rootfsProvider = { rootfs.absolutePath },
            preferredBackendProvider = { LinuxExecutionBackend.CHROOT },
            rootAvailable = { true },
            prootAvailable = { false },
        )
        assertFalse(unavailableRunner.isAvailable(requireRootless = true))
        assertTrue(unavailableRunner.isAvailable(requireRootless = false))
        val blocked = unavailableRunner.run(UbuntuSubprocessRequest(command = listOf("node", "-v"), requireRootless = true))
        assertFalse(blocked.ok)
        assertEquals("PROOT_UNAVAILABLE", blocked.stderr)
    }
}
