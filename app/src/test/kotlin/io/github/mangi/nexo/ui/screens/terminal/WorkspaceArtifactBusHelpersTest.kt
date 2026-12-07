package io.github.mangi.nexo.ui.screens.terminal

import io.github.mangi.nexo.agent.terminal.TerminalEnvironment
import io.github.mangi.nexo.ui.app.displayName
import io.github.mangi.nexo.ui.components.NexoStatusTone
import io.github.zhh_lgtm.nexo.kernel.api.ArtifactHandle
import io.github.zhh_lgtm.nexo.kernel.api.ArtifactHandleIds
import io.github.zhh_lgtm.nexo.kernel.api.ArtifactHandleKind
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WorkspaceArtifactBusHelpersTest {

    @Test
    fun artifactKindLabelsTonesAndCopyTargetsAreConsistent() {
        assertEquals("Ubuntu", artifactBusKindLabel(ArtifactHandleKind.WORKSPACE_FILE))
        assertEquals("Android", artifactBusKindLabel(ArtifactHandleKind.ANDROID_ATTACHMENT))
        assertEquals("浏览器", artifactBusKindLabel(ArtifactHandleKind.BROWSER_TAB))
        assertEquals("插件 2.0", artifactBusKindLabel(ArtifactHandleKind.PLUGIN_PAGE))
        assertEquals("本地端口", artifactBusKindLabel(ArtifactHandleKind.LOCAL_PORT))
        assertEquals(NexoStatusTone.Positive, artifactBusKindTone(ArtifactHandleKind.WORKSPACE_FILE))
        assertEquals(NexoStatusTone.Warning, artifactBusKindTone(ArtifactHandleKind.LOCAL_PORT))

        val hostPreferred = ArtifactHandle(
            id = ArtifactHandleIds.format(ArtifactHandleKind.WORKSPACE_FILE, "report-1"),
            kind = ArtifactHandleKind.WORKSPACE_FILE,
            label = "report.pdf",
            uriOrPath = "/workspace/out/report.pdf",
            hostPath = "/data/user/0/io.github.zhh_lgtm.nexo/files/workspace/out/report.pdf",
            guestPath = "/workspace/out/report.pdf",
        )
        assertEquals(
            "/data/user/0/io.github.zhh_lgtm.nexo/files/workspace/out/report.pdf",
            artifactBusCopyableTarget(hostPreferred),
        )

        val portOnly = ArtifactHandle(
            id = ArtifactHandleIds.format(ArtifactHandleKind.LOCAL_PORT, "dev-8080"),
            kind = ArtifactHandleKind.LOCAL_PORT,
            label = "Dev Server",
            uriOrPath = "http://127.0.0.1:8080",
        )
        assertEquals("http://127.0.0.1:8080", artifactBusCopyableTarget(portOnly))
    }

    @Test
    fun resolveWorkspaceRelativePathMatchesHostAndGuestPaths() {
        val tempRoot = File(System.getProperty("java.io.tmpdir"), "nexo-ws-test-${System.nanoTime()}")
        val nested = File(tempRoot, "reports/q4.csv")
        val handleFromHost = ArtifactHandle(
            id = ArtifactHandleIds.format(ArtifactHandleKind.WORKSPACE_FILE, "q4-host"),
            kind = ArtifactHandleKind.WORKSPACE_FILE,
            label = "q4.csv",
            uriOrPath = "/workspace/reports/q4.csv",
            hostPath = nested.absolutePath,
        )
        assertEquals("reports/q4.csv", resolveArtifactWorkspaceRelativePath(handleFromHost, tempRoot.absolutePath))

        val handleFromGuest = ArtifactHandle(
            id = ArtifactHandleIds.format(ArtifactHandleKind.WORKSPACE_FILE, "q4-guest"),
            kind = ArtifactHandleKind.WORKSPACE_FILE,
            label = "q4.csv",
            uriOrPath = "/workspace/docs/notes.md",
            guestPath = "/workspace/docs/notes.md",
        )
        assertEquals("docs/notes.md", resolveArtifactWorkspaceRelativePath(handleFromGuest, tempRoot.absolutePath))

        val externalTab = ArtifactHandle(
            id = ArtifactHandleIds.format(ArtifactHandleKind.BROWSER_TAB, "tab-1"),
            kind = ArtifactHandleKind.BROWSER_TAB,
            label = "Example",
            uriOrPath = "https://example.com",
        )
        assertNull(resolveArtifactWorkspaceRelativePath(externalTab, tempRoot.absolutePath))
    }

    @Suppress("DEPRECATION")
    @Test
    fun terminalEnvironmentDisplayNameNeverExposesStaleDebianLabel() {
        assertEquals("Android", TerminalEnvironment.ANDROID.displayName)
        assertEquals("Ubuntu", TerminalEnvironment.UBUNTU.displayName)
        assertEquals("Ubuntu", TerminalEnvironment.DEBIAN.displayName)
    }
}
