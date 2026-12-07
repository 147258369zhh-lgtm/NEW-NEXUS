package io.github.mangi.nexo.agent.terminal

import java.io.File
import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ShellProcessSupervisorTest {
    @org.junit.Before fun requirePosixHost() = assumePosixTestHost()
    @Test
    fun missingSetsidFailsClosedWhenTreeFallbackIsDisabled() {
        val supervisor = ShellProcessSupervisor(
            allowTreeFallback = false,
            setsidCommand = "nexo-test-missing-setsid",
        )

        val process = supervisor.startShellProcess(
            identity = "user",
            command = "echo should-not-run",
            mergeStderr = false,
        )

        assertNull(process)
    }

    @Test
    fun rootAndroidPayloadUsesDiscoveredBusyBoxWithoutChangingUserShell() {
        val supervisor = ShellProcessSupervisor()

        val rootPayload = supervisor.buildAndroidPayload("root", "command -v xz")
        val userPayload = supervisor.buildAndroidPayload("user", "id")

        assertTrue(rootPayload.contains("/data/adb/magisk/busybox"))
        assertTrue(rootPayload.contains("ASH_STANDALONE=1"))
        assertEquals("sh -c 'id'", userPayload)
    }

    @Test
    fun linuxPayloadKeepsShellQuotesAndMountsPrivateExchangeDirectory() {
        val supervisor = ShellProcessSupervisor()

        val payload = supervisor.buildLinuxPayload(
            rootfsPath = "/data/user/0/com.example.app/files/terminal/debian/rootfs",
            command = "printf '%s' \"hello\"",
        )

        assertFalse(payload.contains("\\\""))
        assertTrue(payload.contains("unshare -m --propagation private"))
        assertTrue(payload.contains("mount -t proc"))
        assertTrue(payload.contains("nexo_mount_required /data/local/tmp"))
        assertTrue(payload.contains(TerminalRuntime.userWorkspacePath))
        assertTrue(payload.contains("nexo_rootfs/workspace"))
        assertTrue(payload.contains("chroot"))
        assertTrue(payload.contains(LinuxEnvironmentPaths.READY_MARKER))
        assertTrue(payload.contains("/bin/busybox env -i"))
        // Linux 的 /bin/sh 可能是绝对符号链接，Android 侧就绪检查必须放行符号链接。
        assertTrue(payload.contains("[ -h \"\$nexo_rootfs/bin/sh\" ]"))

        val debianPayload = supervisor.buildLinuxPayload(
            rootfsPath = "/data/user/0/com.example.app/files/terminal/debian/rootfs",
            command = "python3 --version",
        )
        assertTrue(debianPayload.contains("/usr/bin/env -i"))
    }

    @Test
    fun ptyLauncherUsesNativePtyForEveryIdentity() {
        val executable = File("/data/app/nexo/lib/arm64/libnexo_pty.so")
        val supervisor = ShellProcessSupervisor(ptyExecutable = { executable })
        listOf("user", "root").forEach { identity ->
            val launcher = supervisor.buildTrackedShellLauncher(
                ownershipFile = File(System.getProperty("java.io.tmpdir"), "nexo-pty-test.owner"),
                ownershipToken = "token123",
                command = null,
                identity = identity,
                environment = TerminalEnvironment.ANDROID,
                linuxRootfsPath = null,
                pty = true,
                ptyCols = 120,
                ptyRows = 40,
            )

            assertTrue(launcher.contains("exec '${executable.absolutePath}' 40 120 -- sh -c"))
            assertTrue(launcher.contains("TERM=xterm-256color"))
            assertTrue(launcher.contains(" group"))
            assertFalse(launcher.contains("script -qfc"))
        }
    }

    @Test(expected = IOException::class)
    fun ptyLauncherRejectsMissingNativePty() {
        ShellProcessSupervisor(ptyExecutable = { null }).buildTrackedShellLauncher(
            ownershipFile = File(System.getProperty("java.io.tmpdir"), "nexo-pty-test.owner"),
            ownershipToken = "token123",
            command = null,
            identity = "user",
            environment = TerminalEnvironment.ANDROID,
            linuxRootfsPath = null,
            pty = true,
        )
    }

    @Test
    fun interactiveRootConsoleAvoidsBusyBoxAshWithSigwinchBug() {
        val supervisor = ShellProcessSupervisor()

        val payload = supervisor.buildAndroidPayload("root", command = null, interactivePty = true)

        assertTrue(payload.contains("*' v1.35.'*|*' v1.36.'*)"))
        assertTrue(payload.contains("--install -s '/data/local/tmp/nexo/.busybox'"))
        assertTrue(payload.contains("export PATH=\"${'$'}PATH:\"'/data/local/tmp/nexo/.busybox'; sh;;"))
        assertTrue(payload.contains("*) export ASH_STANDALONE=1; \"${'$'}nexo_busybox\" ash ;;"))
        val syntax = ProcessBuilder("sh", "-n", "-c", payload).redirectErrorStream(true).start()
        val output = syntax.inputStream.bufferedReader().readText()
        assertEquals(output, 0, syntax.waitFor())
    }

    @Test
    fun nonInteractiveRootCommandsKeepBusyBoxAsh() {
        val payload = ShellProcessSupervisor().buildAndroidPayload("root", "id")

        assertFalse(payload.contains("v1.36."))
        assertTrue(payload.contains("ash -c 'id'"))
    }

    @Test
    fun chrootExtraReadOnlyMountsRemountReadOnlyAndWorkspaceFixupRestoresSelinuxContext() {
        val supervisor = ShellProcessSupervisor()
        val payload = supervisor.buildLinuxPayload(
            rootfsPath = "/data/user/0/io.github.zhh_lgtm.nexo/files/terminal-user/ubuntu/rootfs",
            command = "echo ok",
            linuxBackend = LinuxExecutionBackend.CHROOT,
            extraReadOnlyMounts = mapOf(
                "/data/user/0/io.github.zhh_lgtm.nexo/cache/plugin-code" to "/nexo-plugin/code",
                "/tmp/evil" to "/../escape",
            ),
        )

        assertTrue("Must define read-only mount helper", payload.contains("nexo_mount_ro_optional()"))
        assertTrue("Must remount extra RO mounts as remount,ro,bind", payload.contains("mount -o remount,ro,bind"))
        assertTrue("Must unmount fail-closed if remount,ro,bind fails", payload.contains("umount"))
        assertTrue("Valid RO mount must use nexo_mount_ro_optional", payload.contains("nexo_mount_ro_optional") && payload.contains("/nexo-plugin/code"))
        assertFalse("Traversal RO mount must be filtered out", payload.contains("/../escape"))

        assertTrue("Inline chownFixup must use chown -h", payload.contains("chown -h"))
        assertTrue("Inline chownFixup must capture SELinux context", payload.contains("stat -c %C"))
        assertTrue("Inline chownFixup must relabel with chcon -hR", payload.contains("chcon -hR"))
        assertTrue("Inline chownFixup must include restorecon -RF fallback", payload.contains("restorecon -RF"))

        val standaloneFixup = ShellProcessSupervisor.buildWorkspaceOwnershipFixupScript(
            workspaceHost = "/data/user/0/io.github.zhh_lgtm.nexo/files/terminal-user/workspace",
            contextSourcePath = "/data/user/0/io.github.zhh_lgtm.nexo/files",
        )
        assertTrue(standaloneFixup.contains("chown -h"))
        assertTrue(standaloneFixup.contains("chcon -hR"))
        assertTrue(standaloneFixup.contains("restorecon -RF"))
        val syntax = ProcessBuilder("sh", "-n", "-c", standaloneFixup).redirectErrorStream(true).start()
        val output = syntax.inputStream.bufferedReader().readText()
        assertEquals(output, 0, syntax.waitFor())
    }

    @Test
    fun hostWorkspaceFixupInvokesRunnerOnlyWhenRootIsAvailable() {
        val fixedWorkspaces = mutableListOf<String>()
        val rootSupervisor = ShellProcessSupervisor(
            rootAvailable = { true },
            workspacePath = "/data/user/0/io.github.zhh_lgtm.nexo/files/terminal-user/workspace",
            workspaceFixupRunner = { ws, _ -> fixedWorkspaces += ws },
        )
        rootSupervisor.fixupWorkspaceOwnership(rootLifetime = null)
        assertEquals(listOf("/data/user/0/io.github.zhh_lgtm.nexo/files/terminal-user/workspace"), fixedWorkspaces)

        val nonRootSupervisor = ShellProcessSupervisor(
            rootAvailable = { false },
            workspacePath = "/data/user/0/io.github.zhh_lgtm.nexo/files/terminal-user/workspace",
            workspaceFixupRunner = { ws, _ -> fixedWorkspaces += ws },
        )
        nonRootSupervisor.fixupWorkspaceOwnership(rootLifetime = null)
        assertEquals(1, fixedWorkspaces.size)
    }
}
