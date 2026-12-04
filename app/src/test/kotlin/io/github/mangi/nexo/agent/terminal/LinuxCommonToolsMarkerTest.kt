package io.github.mangi.nexo.agent.terminal

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class LinuxCommonToolsMarkerTest {
    @get:Rule val temporary = TemporaryFolder()

    @Test fun debianUsesBothRevisionsAndAlpineUsesItsOwn() {
        val root = temporary.newFolder("guest")
        root.resolve(AlpineEnvironmentPaths.READY_MARKER).writeText("ready")
        val marker = root.resolve(AlpineEnvironmentPaths.COMMON_TOOLS_MARKER)
        marker.writeText("")
        assertFalse(AlpineEnvironmentPaths.commonToolsReady(root.path, LinuxDistribution.ALPINE))
        marker.writeText("toolset=${AlpineEnvironmentPaths.TOOLSET_REVISION}\n")
        assertTrue(AlpineEnvironmentPaths.commonToolsReady(root.path, LinuxDistribution.ALPINE))
        assertFalse(AlpineEnvironmentPaths.commonToolsReady(root.path, LinuxDistribution.DEBIAN))
        marker.appendText("debian_toolset=${AlpineEnvironmentPaths.DEBIAN_TOOLSET_REVISION}\n")
        assertTrue(AlpineEnvironmentPaths.commonToolsReady(root.path, LinuxDistribution.DEBIAN))
    }
}
