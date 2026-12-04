package io.github.mangi.nexo.agent.terminal

import android.app.Application
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
class LinuxOfflinePackageStoreTest {
    private val context get() = RuntimeEnvironment.getApplication()

    @Test
    fun debStoreSealingRejectsTamperedOrUnregisteredArchives() {
        LinuxOfflinePackageStore.prepareStoreLayout(context)
        val debsDir = LinuxOfflinePackageStore.aptDebsDir(context, LinuxDistribution.DEBIAN)
        debsDir.listFiles()?.forEach { it.delete() }
        val validDeb = File(debsDir, "valid_1.0_arm64.deb").apply { writeText("deb-binary-ok") }
        val sealedCount = LinuxOfflinePackageStore.sealDebStore(context, LinuxDistribution.DEBIAN)
        assertEquals(1, sealedCount)

        val pass = LinuxOfflinePackageStore.verifyDebStoreForOfflineInstall(context, LinuxDistribution.DEBIAN)
        assertTrue(pass.usable)
        assertEquals(1, pass.verifiedCount)
        assertEquals(0, pass.rejectedCount)

        validDeb.writeText("tampered-deb")
        val intruder = File(debsDir, "intruder_1.0_arm64.deb").apply { writeText("untrusted") }
        val fail = LinuxOfflinePackageStore.verifyDebStoreForOfflineInstall(context, LinuxDistribution.DEBIAN)
        assertFalse(fail.usable)
        assertEquals(0, fail.verifiedCount)
        assertEquals(2, fail.rejectedCount)
        assertFalse(validDeb.exists())
        assertFalse(intruder.exists())
    }

    @Test
    fun manifestAndSnapshotVerificationRoundTripCleanly() {
        LinuxOfflinePackageStore.prepareStoreLayout(context)
        LinuxOfflinePackageStore.recordBaseInstalled(context, LinuxDistribution.DEBIAN, "13", "debian-trixie-aarch64-pd-v4.29.0.tar.xz")
        LinuxOfflinePackageStore.recordCommonToolsInstalled(context, LinuxDistribution.DEBIAN, 2)
        LinuxOfflinePackageStore.recordProfileInstalled(context, LinuxDistribution.DEBIAN, "python")
        LinuxOfflinePackageStore.recordProfileInstalled(context, LinuxDistribution.DEBIAN, "rust")
        LinuxOfflinePackageStore.recordApkAnalysisInstalled(context, LinuxDistribution.DEBIAN)

        val manifest = LinuxOfflinePackageStore.readManifest(context, LinuxDistribution.DEBIAN)
        assertEquals("13", manifest.baseVersion)
        assertTrue(manifest.commonToolsReady)
        assertEquals(listOf("python", "rust"), manifest.installedProfiles)
        assertTrue(manifest.apkAnalysisInstalled)

        val snapshot = LinuxOfflinePackageStore.snapshotFile(context, "python").apply { writeText("tar-content") }
        LinuxOfflinePackageStore.sealSnapshot(context, "python", snapshot)
        assertTrue(LinuxOfflinePackageStore.verifySnapshot(context, "python", snapshot))
        snapshot.writeText("corrupted")
        assertFalse(LinuxOfflinePackageStore.verifySnapshot(context, "python", snapshot))
    }

    @Test
    fun switchOrderRespectsDependenciesAndKernelConfigEvaluatorReportsMissingDockerFlags() {
        val ordered = LinuxBackendSwitchManager.resolveProfileOrder(
            listOf("java_build", "python_dev", "rust"),
            LinuxPackageProfiles.ALL.associateBy { it.id },
        )
        assertTrue(ordered.indexOf("java") < ordered.indexOf("java_build"))
        assertTrue(ordered.indexOf("python") < ordered.indexOf("python_dev"))
        assertTrue(ordered.contains("rust"))

        val rawConfig = """
            CONFIG_NAMESPACES=y
            CONFIG_NET_NS=y
            # CONFIG_PID_NS is not set
            CONFIG_IPC_NS=y
            CONFIG_UTS_NS=y
            CONFIG_CGROUPS=y
            # CONFIG_CGROUP_DEVICE is not set
            CONFIG_OVERLAY_FS=y
            CONFIG_VETH=y
            CONFIG_BRIDGE=y
            # CONFIG_BRIDGE_NETFILTER is not set
            CONFIG_IP_NF_NAT=y
        """.trimIndent()
        val parsed = LinuxPrivilegedCapabilitiesProbe.parseKernelConfig(rawConfig)
        val missingDocker = LinuxPrivilegedCapabilitiesProbe.evaluateKernelConfigs(
            parsed,
            LinuxPrivilegedCapabilitiesProbe.DOCKER_REQUIRED_CONFIGS,
        )
        assertEquals(listOf("CONFIG_PID_NS", "CONFIG_CGROUP_DEVICE", "CONFIG_BRIDGE_NETFILTER"), missingDocker)
    }

    @Test
    fun nexoAptScriptConfiguresRootSandboxIsolatedOfflineListsAndIpv4Fallback() {
        val script = DebianEnvironmentInstaller.aptMirrorScript()
        assertTrue(script.contains("APT::Sandbox::User=root"))
        assertTrue(script.contains("Dir::State::lists="))
        assertTrue(script.contains("Acquire::ForceIPv4=true"))
        assertFalse(script.contains("trap 'rm -f"))
    }
}
