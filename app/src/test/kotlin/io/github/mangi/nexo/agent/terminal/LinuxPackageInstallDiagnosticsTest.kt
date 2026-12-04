package io.github.mangi.nexo.agent.terminal

import java.io.File
import java.io.IOException
import org.junit.Assert.*
import org.junit.Assume.assumeNoException
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import org.junit.Test

class LinuxPackageInstallDiagnosticsTest {
    @get:Rule val temporaryFolder = TemporaryFolder()

    @Test fun aptReportsRealDownloadAndInstallationPercentagesWithoutInventedBytes() {
        val parser = LinuxPackageProgressParser("tex")
        val download = parser.parse("dlstatus:1:9.46357:Downloading file 1 of 3 (4m39s remaining)")!!
        assertEquals(PackageProfileInstallStage.DOWNLOADING, download.stage)
        assertEquals(9, download.percent)
        assertEquals("tex", download.profileId)
        assertEquals(0L, download.downloadedBytes)
        assertEquals(0L, download.totalBytes)
        val installation = parser.parse("pmstatus:texlive-xetex:80:Configuring texlive-xetex")!!
        assertEquals(PackageProfileInstallStage.INSTALLING, installation.stage)
        assertEquals(80, installation.percent)
        assertEquals("Configuring texlive-xetex", installation.detail)
    }

    @Test fun apkCommitProgressIsNotMisrepresentedAsNetworkByteCounts() {
        val parser = LinuxPackageProgressParser("pdf_fonts")
        assertEquals(PackageProfileInstallStage.DOWNLOADING, parser.parse("NEXO_STAGE=DOWNLOADING")!!.stage)
        val legacy = parser.parse("NEXA_STAGE=DOWNLOADING")!!
        assertEquals(PackageProfileInstallStage.DOWNLOADING, legacy.stage)
        assertTrue(legacy.detail.orEmpty().contains("旧版 Linux 安装输出协议不受支持"))
        val output = "NEXO_VERSION=go: go1.25.1\nNEXA_STAGE=DOWNLOADING"
        assertEquals(legacy.detail, linuxPackageFailureReason(InstallerCommandResult(0, output)))
        val progress = parser.parse("250/1000")!!
        assertEquals(PackageProfileInstallStage.INSTALLING, progress.stage)
        assertEquals(25, progress.percent)
        assertEquals(0L, progress.downloadedBytes)
        assertEquals(0L, progress.totalBytes)
        assertNull(parser.parse("0/0"))
        assertEquals(PackageProfileInstallStage.INSTALLING, parser.parse("(3/4) Installing font-noto-cjk (0_git20220127-r1)")!!.stage)
        assertEquals(PackageProfileInstallStage.VERIFYING, parser.parse("NEXO_STAGE=VERIFYING")!!.stage)
    }

    @Test fun upgradeAndRepairStayInTheObservedMirrorTransaction() {
        val alpine = linuxPackageInstallScript(LinuxDistribution.ALPINE, listOf("qpdf"), true, "#!/bin/sh\nexit 0")
        assertTrue(alpine.contains("NEXO_STAGE=DOWNLOADING"))
        assertTrue(alpine.contains("/usr/local/bin/nexo-apk install --upgrade --progress-fd 2 'qpdf'"))
        assertFalse(alpine.contains("apk add --no-cache --upgrade"))
        assertFalse(alpine.contains("apk fix"))
        val repair = linuxPackageInstallScript(LinuxDistribution.ALPINE, listOf("qpdf"), true, "#!/bin/sh\nexit 0", repair = true)
        assertTrue(repair.indexOf("nexo_before=") < repair.indexOf("install --upgrade"))
        assertTrue(repair.indexOf("nexo_after=") > repair.indexOf("install --upgrade"))
        assertTrue(repair.contains("for nexo_package in 'qpdf'; do"))
        assertTrue(repair.contains("apk fix --reinstall --progress-fd 2 \"${'$'}@\""))
        val repairOnly = linuxPackageInstallScript(LinuxDistribution.DEBIAN, listOf("qpdf"), false, "#!/bin/sh\nexit 0", repair = true)
        assertTrue(repairOnly.contains("/usr/local/bin/nexo-apt install --reinstall"))
        val debian = linuxPackageInstallScript(LinuxDistribution.DEBIAN, listOf("qpdf"), true, "#!/bin/sh\nexit 0")
        assertTrue(debian.contains("/usr/local/bin/nexo-apt install --reinstall -o Dpkg::Use-Pty=0 -o APT::Status-Fd=2 'qpdf'"))
        assertFalse(debian.contains("apt-get install -y --reinstall"))
        assertTrue(debian.contains("policy-rc.d"))
    }

    @Test fun alpineRepairOnlyReinstallsUnchangedPreviouslyInstalledPackages() {
        val directory = temporaryFolder.newFolder()
        val installer = """
            #!/bin/sh
            printf '%s\n' 'upgraded 2-r0' 'remaining 1-r0' 'newly-installed 1-r0' > manifest
        """.trimIndent() + "\n"
        val script = linuxPackageInstallScript(
            LinuxDistribution.ALPINE, listOf("upgraded", "remaining", "newly-installed"),
            force = true, mirrorScript = installer, repair = true,
        ).replace("/usr/local/bin/nexo-apk", "./fixture-installer")
        File(directory, "fixture.sh").writeText("""
            cd "${'$'}NEXO_APK_REPAIR_FIXTURE" || exit 91
            printf '%s\n' 'upgraded 1-r0' 'remaining 1-r0' > manifest
            apk() {
              case "${'$'}1" in
                list) [ "${'$'}2" = '--manifest' ] && cat manifest;;
                fix) printf '%s\n' "${'$'}@" > fixed;;
                *) exit 99;;
              esac
            }
            $script
        """.trimIndent())
        val builder = ProcessBuilder("sh", "fixture.sh").directory(directory).redirectErrorStream(true)
        builder.environment()["NEXO_APK_REPAIR_FIXTURE"] = directory.invariantSeparatorsPath
        val process = try {
            builder.start()
        } catch (error: IOException) {
            assumeNoException("POSIX sh is not available", error)
            throw error
        }
        val output = process.inputStream.bufferedReader().use { it.readText() }
        assertEquals(output, 0, process.waitFor())
        assertEquals(listOf("fix", "--reinstall", "--progress-fd", "2", "remaining"), File(directory, "fixed").readLines())
    }

    @Test fun longOutputRetainsTheRealTailAndSplitsCarriageReturnProgress() {
        val capture = InstallerOutputCapture(128)
        val lines = mutableListOf<String>()
        val prelude = "x".repeat(1000).toCharArray()
        capture.append(prelude, prelude.size, lines::add)
        val ending = "\r25/100\r50/100\nERROR: No space left on device\n中文".toCharArray()
        capture.append(ending, ending.size, lines::add)
        capture.finish(lines::add)
        assertTrue(capture.text().length <= 128)
        assertTrue(capture.text().endsWith("中文"))
        assertTrue(lines.contains("25/100"))
        assertTrue(lines.contains("50/100"))
        val reason = linuxPackageFailureReason(InstallerCommandResult(1, capture.text()))
        assertTrue(reason.contains("No space left on device"))
    }

    @Test fun diagnosticsKeepProbeFailuresButRedactRepositoryCredentials() {
        val raw = "\u001b[31mERROR https://user:secret@example.test/a?access_token=private failed\u001b[0m"
        val clean = linuxPackageDiagnosticText(raw)
        assertFalse(clean.contains("secret"))
        assertFalse(clean.contains("private"))
        assertFalse(clean.contains('\u001b'))
        val reason = linuxPackageFailureReason(InstallerCommandResult(73, "NEXO_VERSION=fc-list: 2.15\nNEXO_ERROR=Probe failed: fc-match\nNoto font missing"))
        assertTrue(reason.contains("Probe failed: fc-match"))
        assertTrue(reason.contains("Noto font missing"))
        assertFalse(reason.contains("NEXO_VERSION"))
    }
}
