package io.github.mangi.nexo.agent.terminal

import java.io.File
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class TerminalExecutionContextTest {
    @org.junit.Before fun requirePosixHost() = assumePosixTestHost()
    @get:Rule val temporary = TemporaryFolder()

    @Test fun rootChangesDefaultIdentityWithoutMovingTheWorkspace() {
        val context = TerminalExecutionContext(TerminalEnvironment.DEBIAN, null, "/nexo/workspace")
        assertEquals("root", context.identityFor(TerminalEnvironment.ANDROID, true))
        assertEquals("user", context.identityFor(TerminalEnvironment.ANDROID, false))
        assertEquals("/nexo/workspace", context.androidWorkspacePath)
        assertTrue(context.description(true).contains("identity=root"))
        assertTrue(context.description(false).contains("identity=user"))
    }

    @Test fun ordinaryAndroidAndProotShareThePrivateWorkspace() {
        val workspace = File(temporary.root, "terminal-user/workspace").path
        val context = TerminalExecutionContext(
            linuxEnvironment = TerminalEnvironment.DEBIAN,
            linuxRootfsPath = File(temporary.root, "terminal-user/proot/debian/rootfs").path,
            userWorkspacePath = workspace,
        )

        assertEquals(workspace, context.androidWorkspacePath)
        assertEquals(LinuxExecutionBackend.PROOT, context.linuxBackend)
        assertEquals("user", context.linuxIdentity)
        assertEquals("/workspace", context.linuxWorkspacePath)
        assertEquals(workspace, context.linuxHostWorkspacePath)
        assertFalse(context.linuxReady)
    }

    @Test fun chrootAndProotShareTheSameAuthorizedWorkspace() {
        val workspace = File(temporary.root, "terminal-user/workspace").path
        val context = TerminalExecutionContext(
            linuxEnvironment = TerminalEnvironment.DEBIAN,
            linuxRootfsPath = File(temporary.root, "terminal/debian/rootfs").path,
            userWorkspacePath = workspace,
        )

        assertEquals(workspace, context.androidWorkspacePath)
        assertEquals(LinuxExecutionBackend.CHROOT, context.linuxBackend)
        assertEquals("root", context.linuxIdentity)
        assertEquals(workspace, context.linuxHostWorkspacePath)
    }

    @Test fun legacyProotKeepsTheExistingPrivateWorkspace() {
        val workspace = File(temporary.root, "terminal/workspace").path
        val context = TerminalExecutionContext(
            linuxEnvironment = TerminalEnvironment.DEBIAN,
            linuxRootfsPath = File(temporary.root, "terminal/proot/debian/rootfs").path,
            userWorkspacePath = workspace,
        )

        assertEquals(workspace, context.androidWorkspacePath)
        assertEquals("user", context.linuxIdentity)
        assertEquals(workspace, context.linuxHostWorkspacePath)
    }

    @Test fun descriptionReportsSelectedEnvironmentAndEscapesPaths() {
        val rootfs = File(temporary.root, "terminal-user/proot/debian/rootfs").apply { mkdirs() }
        File(rootfs, LinuxEnvironmentPaths.READY_MARKER).writeText("ready")
        val workspace = File(temporary.root, "work\n\"space").path
        val context = TerminalExecutionContext(TerminalEnvironment.DEBIAN, rootfs.path, workspace)

        val description = context.description(rootAvailable = false)
        assertTrue(context.linuxReady)
        assertFalse(context.linuxCommonToolsReady)
        assertTrue(context.linuxInstalledProfiles.isEmpty())
        assertTrue(description.contains("debian，backend=proot，identity=user，ready=true，common_tools=false，profiles=none"))
        assertTrue(description.contains(JSONObject.quote(workspace)))
        assertFalse(description.contains(workspace))
        assertFalse(description.contains(rootfs.path))

        File(rootfs, LinuxEnvironmentPaths.COMMON_TOOLS_MARKER).writeText(
            "toolset=${LinuxEnvironmentPaths.TOOLSET_REVISION}\ndebian_toolset=${LinuxEnvironmentPaths.DEBIAN_TOOLSET_REVISION}\n",
        )
        File(rootfs, LinuxEnvironmentPaths.PYTHON_TOOLS_MARKER).writeText(
            "schema=2\nprofile=${LinuxEnvironmentPaths.PYTHON_TOOLS_REVISION}\nready=true\nversion=3.13\n",
        )
        File(rootfs, LinuxEnvironmentPaths.APK_ANALYSIS_MARKER).writeText("profile=${LinuxEnvironmentPaths.APK_ANALYSIS_REVISION}\n")
        assertTrue(context.linuxCommonToolsReady)
        assertEquals(listOf("python", "apk_analysis"), context.linuxInstalledProfiles)
        assertTrue(
            context.description(rootAvailable = false)
                .contains("ready=true，common_tools=true，profiles=python/apk_analysis"),
        )
    }

    @Test fun descriptionIncludesConfiguredSharedFolderMappings() {
        val context = TerminalExecutionContext(
            linuxEnvironment = TerminalEnvironment.DEBIAN,
            linuxRootfsPath = File(temporary.root, "terminal-user/proot/debian/rootfs").path,
            userWorkspacePath = "/nexo/workspace",
            sharedMounts = listOf(
                SharedFolderMount(name = "Download", sourcePath = "/sdcard/Download"),
                SharedFolderMount(name = "repos", sourcePath = "/sdcard/Projects"),
            ),
        )
        val description = context.description(rootAvailable = false)
        assertTrue(description.contains("\"/workspace/mounts/Download\" <-> \"/sdcard/Download\""))
        assertTrue(description.contains("\"/workspace/mounts/repos\" <-> \"/sdcard/Projects\""))
        assertTrue(description.contains("同一物理文件夹"))
    }

    @Test fun sharedUbuntuRootfsUsesExplicitBackendOverrideAndCompactCliInventory() {
        val rootfs = File(temporary.root, "terminal-user/ubuntu/rootfs").apply { mkdirs() }
        File(rootfs, LinuxEnvironmentPaths.READY_MARKER).writeText("version=24.04.5\n")
        File(rootfs, "usr/local/bin").apply {
            mkdirs()
            File(this, "nexo").writeText("#!/bin/sh\n")
            File(this, "uv").writeText("")
            File(this, "node").writeText("")
        }
        val prootCtx = TerminalExecutionContext(
            linuxEnvironment = TerminalEnvironment.UBUNTU,
            linuxRootfsPath = rootfs.path,
            userWorkspacePath = "/nexo/workspace",
            linuxBackendOverride = LinuxExecutionBackend.PROOT,
        )
        val chrootCtx = prootCtx.copy(linuxBackendOverride = LinuxExecutionBackend.CHROOT)
        assertEquals(LinuxExecutionBackend.PROOT, prootCtx.linuxBackend)
        assertEquals("user", prootCtx.linuxIdentity)
        assertEquals(LinuxExecutionBackend.CHROOT, chrootCtx.linuxBackend)
        assertEquals("root", chrootCtx.linuxIdentity)
        val desc = prootCtx.description(rootAvailable = false)
        assertTrue(desc.contains("ubuntu，backend=proot"))
        assertTrue(desc.contains("已装CLI: nexo,uv,node"))
    }
}
