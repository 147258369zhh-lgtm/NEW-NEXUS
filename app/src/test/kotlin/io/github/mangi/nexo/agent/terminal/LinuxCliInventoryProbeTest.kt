package io.github.mangi.nexo.agent.terminal

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class LinuxCliInventoryProbeTest {
    @get:Rule
    val temporary = TemporaryFolder()

    @Test
    fun probesCuratedBinariesAcrossVenvUsrLocalAndUsrBin() {
        val rootfs = temporary.newFolder("ubuntu-rootfs")
        File(rootfs, "opt/nexo/venv/bin").apply { mkdirs(); File(this, "python3").writeText(""); File(this, "pip").writeText("") }
        File(rootfs, "usr/local/bin").apply { mkdirs(); File(this, "nexo").writeText(""); File(this, "uv").writeText(""); File(this, "node").writeText("") }
        File(rootfs, "usr/bin").apply { mkdirs(); File(this, "git").writeText(""); File(this, "jq").writeText(""); File(this, "random_ignored_tool").writeText("") }

        val installed = LinuxCliInventoryProbe.probeInstalled(rootfs.absolutePath)
        assertEquals(listOf("nexo", "uv", "python3", "pip", "node", "git", "jq"), installed)
        assertFalse("random_ignored_tool" in installed)
    }

    @Test
    fun compactPromptLineStaysStrictlyUnder200CharsEvenWithAllCuratedBinaries() {
        val line = LinuxCliInventoryProbe.formatCompactPromptLine(LinuxCliInventoryProbe.CURATED_BINARIES)
        assertTrue("Expected non-empty line", line.isNotEmpty())
        assertTrue("Expected line length < 200 but was ${line.length}: $line", line.length < 200)
        assertTrue(line.startsWith("已装CLI: "))
        assertTrue(line.contains("nexo,uv,python3"))
        assertTrue("Expected overflow indicator when list truncated: $line", line.contains("(+") || line.contains("nginx"))

        assertEquals("", LinuxCliInventoryProbe.formatCompactPromptLine(emptyList()))
        val small = LinuxCliInventoryProbe.formatCompactPromptLine(listOf("nexo", "uv", "git"))
        assertEquals("已装CLI: nexo,uv,git", small)
    }
}
