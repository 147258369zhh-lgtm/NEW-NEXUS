package io.github.mangi.nexo.agent.terminal

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

@Suppress("DEPRECATION")
class DebianEnvironmentInstallerTest {
    @org.junit.Before fun requirePosixHost() = assumePosixTestHost()
    @get:Rule
    val temporaryFolder = TemporaryFolder()

    @Test
    fun artifactSelectionUsesPinnedUbuntu24045IntegrityMetadataViaShim() {
        val artifact = DebianEnvironmentInstaller.artifactForAbis(
            listOf("armeabi-v7a", "arm64-v8a", "x86_64"),
        )

        requireNotNull(artifact)
        assertEquals("24.04.5", artifact.version)
        assertEquals("ubuntu-base-24.04.5-base-arm64.tar.gz", artifact.fileName)
        assertTrue(artifact.url.contains("cdimage.ubuntu.com/ubuntu-base/releases/24.04/release/"))
        assertTrue(artifact.preferredUrls.all { it.contains(artifact.fileName) })
        assertTrue(artifact.preferredUrls.none { "gh-proxy" in it })
        assertEquals(64, artifact.sha256.length)
        assertEquals(29_936_675L, artifact.sizeBytes)
    }

    @Test
    fun unsupportedAbiDoesNotGuessAnArtifact() {
        assertNull(DebianEnvironmentInstaller.artifactForAbis(listOf("armeabi-v7a", "x86")))
    }

    @Test
    fun readinessUsesInstallerMarkerOnly() {
        val rootfs = temporaryFolder.newFolder("rootfs")
        val marker = File(rootfs, LinuxEnvironmentPaths.READY_MARKER)

        assertFalse(LinuxEnvironmentPaths.rootfsReady(rootfs.absolutePath))
        marker.writeText("version=24.04.5\n")
        assertTrue(LinuxEnvironmentPaths.rootfsReady(rootfs.absolutePath))
    }

    @Test
    fun baseToolsetContainsGlibcAndAgentEssentials() {
        val packages = DebianEnvironmentInstaller.AGENT_PACKAGES

        assertTrue(packages.containsAll(listOf("bash", "coreutils", "git", "jq", "ripgrep", "sqlite3", "xz-utils", "libatomic1")))
        assertFalse(packages.contains("nodejs"))
        assertFalse(packages.contains("npm"))
        assertFalse(packages.contains("python3"))
        assertFalse(packages.contains("python3-pip"))
        assertFalse(packages.contains("build-essential"))
        assertEquals(packages.distinct(), packages)
    }

    @Test
    fun aptMirrorsKeepDomesticCandidatesBeforeOfficialFallback() {
        assertEquals(listOf("tuna", "ustc", "aliyun", "bfsu", "official"), DebianEnvironmentInstaller.APT_MIRRORS.map { it.id })
        assertTrue(DebianEnvironmentInstaller.APT_MIRRORS.dropLast(1).all { it.archiveBaseUrl.startsWith("https://mirrors.") })
        assertEquals(
            "https://ports.ubuntu.com/ubuntu-ports",
            DebianEnvironmentInstaller.APT_MIRRORS.last().archiveBaseUrl,
        )
        val script = DebianEnvironmentInstaller.aptMirrorScript()
        assertTrue(script.contains("apt-get -o APT::Sandbox::User=root -o Acquire::Retries=2"))
        assertTrue(script.contains("Acquire::ForceIPv4=true"))
        assertTrue(script.contains("Dir::State::lists="))
        assertTrue(script.contains("Components: main restricted universe multiverse"))
        assertFalse(script.contains("trap 'rm -f"))
    }

    @Test
    fun aptMirrorScriptIsValidPosixShell() {
        val process = ProcessBuilder("sh", "-n").start()
        process.outputStream.use { output ->
            output.write(DebianEnvironmentInstaller.aptMirrorScript().toByteArray())
        }
        assertEquals(0, process.waitFor())
    }

    @Test
    fun readinessTracksCommonToolsAndUbuntuAndLegacyDebianRevisions() {
        val rootfs = temporaryFolder.newFolder("common-tools-rootfs")
        val ready = File(rootfs, LinuxEnvironmentPaths.READY_MARKER)

        assertFalse(LinuxEnvironmentPaths.rootfsReady(rootfs.absolutePath))
        ready.writeText("version=24.04.5\n")
        assertTrue(LinuxEnvironmentPaths.rootfsReady(rootfs.absolutePath))
        assertFalse(LinuxEnvironmentPaths.commonToolsReady(rootfs.absolutePath))

        File(rootfs, LinuxEnvironmentPaths.COMMON_TOOLS_MARKER).writeText("24.04.5\n")
        assertFalse(LinuxEnvironmentPaths.commonToolsReady(rootfs.absolutePath))

        File(rootfs, LinuxEnvironmentPaths.COMMON_TOOLS_MARKER).writeText(
            "toolset=${LinuxEnvironmentPaths.TOOLSET_REVISION}\nprofiles=agent\n",
        )
        assertFalse(LinuxEnvironmentPaths.commonToolsReady(rootfs.absolutePath, LinuxDistribution.UBUNTU))
        assertFalse(LinuxEnvironmentPaths.commonToolsReady(rootfs.absolutePath, LinuxDistribution.DEBIAN))
        File(rootfs, LinuxEnvironmentPaths.COMMON_TOOLS_MARKER).appendText(
            "ubuntu_toolset=${LinuxEnvironmentPaths.UBUNTU_TOOLSET_REVISION}\n",
        )
        assertTrue(LinuxEnvironmentPaths.commonToolsReady(rootfs.absolutePath, LinuxDistribution.UBUNTU))
        assertTrue(LinuxEnvironmentPaths.commonToolsReady(rootfs.absolutePath, LinuxDistribution.DEBIAN))
    }

    @Test
    fun packageProfilesCoverExpectedToolchains() {
        val ubuntuPython = LinuxPackageProfiles.PYTHON.spec(LinuxDistribution.UBUNTU)
        assertEquals(ManagedLinuxTool.UV, ubuntuPython.managedTool)
        assertTrue(ubuntuPython.setupScript.orEmpty().contains("UV_PYTHON_BIN_DIR=/usr/local/bin"))
        assertTrue(ubuntuPython.setupScript.orEmpty().contains("/opt/nexo/venv"))
        assertEquals(
            ManagedLinuxTool.NODE,
            LinuxPackageProfiles.NODE.spec(LinuxDistribution.UBUNTU).managedTool,
        )
        assertTrue(
            LinuxPackageProfiles.NODE.spec(LinuxDistribution.UBUNTU).packages.contains("libatomic1"),
        )
        val kimi = LinuxPackageProfiles.KIMI
        assertEquals(LinuxPackageProfiles.NODE, kimi.dependsOn)
        LinuxDistribution.entries.forEach { distribution ->
            val script = kimi.spec(distribution).setupScript.orEmpty()
            assertTrue(script.contains("npm install -g"))
            assertTrue(script.contains("@moonshot-ai/kimi-code@latest"))
            assertTrue(script.contains("--prefix /usr/local"))
            assertTrue(script.contains("registry.npmmirror.com"))
        }
        LinuxDistribution.entries.forEach { distribution ->
            assertTrue(LinuxPackageProfiles.SSH.spec(distribution).packages.isNotEmpty())
        }
        LinuxPackageProfiles.ALL.forEach { profile ->
            assertTrue(profile.markerName.startsWith(".nexo-"))
            profile.specs.values.forEach { spec ->
                assertEquals(spec.packages.distinct(), spec.packages)
            }
        }
        assertEquals(LinuxPackageProfiles.ALL.map { it.id }.distinct(), LinuxPackageProfiles.ALL.map { it.id })
    }

    @Test
    fun packageProfileReadinessUsesItsOwnMarker() {
        val rootfs = temporaryFolder.newFolder("profile-rootfs")
        val profile = LinuxPackageProfiles.PYTHON

        assertFalse(linuxPackageProfileReady(rootfs, profile))
        File(rootfs, profile.markerName).writeText("profile=0\n")
        assertFalse(linuxPackageProfileReady(rootfs, profile))
        File(rootfs, profile.markerName).writeText("schema=2\nprofile=${profile.revision}\nready=true\nversion=3.13\n")
        assertTrue(linuxPackageProfileReady(rootfs, profile))
    }

    @Test
    fun pinnedUvAndNodeArtifactsUseLatestStableReleaseMetadata() {
        val uv = PinnedLinuxToolArtifacts.artifactFor(
            ManagedLinuxTool.UV,
            LinuxDistribution.UBUNTU,
            listOf("arm64-v8a"),
        )
        val node = PinnedLinuxToolArtifacts.artifactFor(
            ManagedLinuxTool.NODE,
            LinuxDistribution.UBUNTU,
            listOf("arm64-v8a"),
        )

        requireNotNull(uv)
        requireNotNull(node)
        assertEquals("0.13.10", uv.version)
        assertTrue(uv.fileName.contains("gnu"))
        assertEquals("26.13.1", node.version)
        assertTrue(node.url.startsWith("https://nodejs.org/"))
        assertTrue(node.preferredUrls.single().startsWith("https://cdn.npmmirror.com/"))
    }

    @Test
    fun apkAnalysisReadinessUsesCurrentMarker() {
        val rootfs = temporaryFolder.newFolder("analysis-rootfs")

        File(rootfs, LinuxEnvironmentPaths.APK_ANALYSIS_MARKER).writeText("profile=0\n")
        assertFalse(linuxApkAnalysisReady(rootfs))

        File(rootfs, LinuxEnvironmentPaths.APK_ANALYSIS_MARKER).writeText(
            "profile=${LinuxEnvironmentPaths.APK_ANALYSIS_REVISION}\n",
        )
        assertTrue(linuxApkAnalysisReady(rootfs))
    }
}
