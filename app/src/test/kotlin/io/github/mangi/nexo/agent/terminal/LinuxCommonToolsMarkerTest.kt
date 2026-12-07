package io.github.mangi.nexo.agent.terminal

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class LinuxCommonToolsMarkerTest {
    @get:Rule val temporary = TemporaryFolder()

    @Test fun debianUsesBothToolsetRevisions() {
        val root = temporary.newFolder("guest")
        root.resolve(LinuxEnvironmentPaths.READY_MARKER).writeText("ready")
        val marker = root.resolve(LinuxEnvironmentPaths.COMMON_TOOLS_MARKER)
        marker.writeText("")
        assertFalse(LinuxEnvironmentPaths.commonToolsReady(root.path, LinuxDistribution.DEBIAN))
        marker.writeText("toolset=${LinuxEnvironmentPaths.TOOLSET_REVISION}\n")
        assertFalse(LinuxEnvironmentPaths.commonToolsReady(root.path, LinuxDistribution.DEBIAN))
        marker.appendText("debian_toolset=${LinuxEnvironmentPaths.DEBIAN_TOOLSET_REVISION}\n")
        assertTrue(LinuxEnvironmentPaths.commonToolsReady(root.path, LinuxDistribution.DEBIAN))
    }
}
