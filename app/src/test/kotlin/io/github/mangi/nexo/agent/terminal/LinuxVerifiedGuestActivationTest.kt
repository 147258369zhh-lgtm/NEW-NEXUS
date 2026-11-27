package io.github.mangi.nexo.agent.terminal

import java.io.File
import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assume.assumeNoException
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class LinuxVerifiedGuestActivationTest {
    @get:Rule val temporaryFolder = TemporaryFolder()

    @Test fun failedVerificationRestoresThePreviousLauncherAndMarker() {
        val directory = temporaryFolder.newFolder()
        File(directory, "launcher").writeText("old launcher")
        File(directory, "marker").writeText("old marker")
        val (code, output) = runActivation(directory, "exit 72")
        assertEquals(output, 72, code)
        assertEquals("old launcher", File(directory, "launcher").readText())
        assertEquals("old marker", File(directory, "marker").readText())
        assertClean(directory)
    }

    @Test fun failedFirstInstallPublishesNeitherLauncherNorMarker() {
        val directory = temporaryFolder.newFolder()
        val (code, output) = runActivation(directory, "exit 72")
        assertEquals(output, 72, code)
        assertFalse(File(directory, "launcher").exists())
        assertFalse(File(directory, "marker").exists())
        assertClean(directory)
    }

    @Test fun probeSeesNewLauncherBeforeTheNewMarkerIsPublished() {
        val directory = temporaryFolder.newFolder()
        File(directory, "launcher").writeText("old launcher")
        File(directory, "marker").writeText("old marker")
        val (code, output) = runActivation(directory, """
            [ "$(cat launcher)" = 'new launcher' ] || exit 72
            [ "$(cat marker)" = 'old marker' ] || exit 73
        """.trimIndent())
        assertEquals(output, 0, code)
        assertEquals("new launcher", File(directory, "launcher").readText())
        assertEquals("new marker", File(directory, "marker").readText())
        assertClean(directory)
    }

    private fun runActivation(directory: File, verify: String): Pair<Int, String> {
        val scratch = File(directory, "staging").apply { mkdir() }
        File(scratch, "launcher").writeText("new launcher")
        File(scratch, "marker").writeText("new marker")
        File(directory, "fixture.sh").writeText("""
            cd "${'$'}NEXO_ACTIVATION_FIXTURE" || exit 91
            ${linuxVerifiedGuestActivation("staging", listOf("staging/launcher" to "launcher"), verify, "staging/marker" to "marker")}
        """.trimIndent())
        val builder = ProcessBuilder("sh", "fixture.sh").directory(directory).redirectErrorStream(true)
        builder.environment()["NEXO_ACTIVATION_FIXTURE"] = directory.invariantSeparatorsPath
        val process = try {
            builder.start()
        } catch (error: IOException) {
            assumeNoException("POSIX sh is not available", error)
            throw error
        }
        val output = process.inputStream.bufferedReader().use { it.readText() }
        return process.waitFor() to output
    }

    private fun assertClean(directory: File) {
        assertFalse(File(directory, "staging").list().orEmpty().any { it.startsWith(".activate.") })
    }
}
