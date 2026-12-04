package io.github.mangi.nexo.agent.terminal

import android.app.Activity
import android.app.Instrumentation
import android.os.Build
import android.os.Bundle
import android.util.Log
import java.io.File
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout

class AlpineBaseProbe : Instrumentation() {
    private var arm64Control = false

    override fun onCreate(arguments: Bundle?) {
        super.onCreate(arguments)
        arm64Control = arguments?.getString("control") == "arm64"
        start()
    }

    override fun onStart() {
        val evidence = Bundle()
        val status = try {
            check(Build.HARDWARE in setOf("ranchu", "goldfish")) { "Emulator required" }
            io.github.mangi.nexo.data.datastore.SettingsDataStore.init(targetContext)
            TerminalRuntime.initialize(targetContext)
            val backend = LinuxExecutionBackend.PROOT
            val rootfs = LinuxEnvironmentPaths.rootfsDir(targetContext, LinuxDistribution.ALPINE, backend)
            evidence.putString("abis", Build.SUPPORTED_ABIS.joinToString(","))
            evidence.putString("launcher", ProotCommandBuilder.available().toString())
            val stages = linkedSetOf<String>()
            val result = runBlocking {
                withTimeout(240_000) {
                    if (arm64Control) {
                        val artifact = requireNotNull(AlpineEnvironmentInstaller.artifactForAbis(listOf("arm64-v8a")))
                        evidence.putString("control_artifact", artifact.fileName)
                        val parent = requireNotNull(rootfs.parentFile)
                        check(parent.isDirectory || parent.mkdirs()) { "PRoot fixture parent unavailable" }
                        val dir = java.nio.file.Files.createTempDirectory(parent.toPath(), "control-").toFile()
                        val archive = File(dir, artifact.fileName)
                        try {
                            check(VerifiedArtifactDownloader().download(artifact, archive))
                            evidence.putString("control_download_verified", "true")
                            check(RootlessLinuxInstaller.installBase(artifact, archive, File(dir, "rootfs"), LinuxDistribution.ALPINE))
                            check(LinuxEnvironmentPaths.rootfsReady(File(dir, "rootfs").absolutePath))
                            evidence.putString("control_rootfs_ready", "true")
                            AlpineInstallResult.BaseInstalled(artifact.version)
                        } finally {
                            dir.deleteRecursively()
                        }
                    } else AlpineEnvironmentInstaller(targetContext, backend = backend).installBase {
                        stages += it.stage.name
                        evidence.putString("stages", stages.joinToString(","))
                    }
                }
            }
            evidence.putString("installer_result", result.toString())
            val ready = if (arm64Control) evidence.getString("control_rootfs_ready") == "true"
                else LinuxEnvironmentPaths.rootfsReady(rootfs.absolutePath)
            evidence.putString("rootfs_ready", ready.toString())
            check(ready && (result is AlpineInstallResult.BaseInstalled || result == AlpineInstallResult.AlreadyReady))
            Activity.RESULT_OK
        } catch (error: Throwable) {
            evidence.putString("failure", Log.getStackTraceString(error))
            Activity.RESULT_CANCELED
        }
        finish(status, evidence)
    }
}
