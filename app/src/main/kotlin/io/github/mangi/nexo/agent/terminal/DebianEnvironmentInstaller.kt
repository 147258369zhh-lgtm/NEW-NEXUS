package io.github.mangi.nexo.agent.terminal

import android.content.Context
import java.io.File
import okhttp3.OkHttpClient

internal enum class DebianEnvironmentState {
    NOT_INSTALLED,
    BASE_READY,
    READY,
}

internal data class DebianEnvironmentStatus(
    val state: DebianEnvironmentState,
    val version: String? = null,
)

internal data class DebianAptMirror(
    val id: String,
    val archiveBaseUrl: String,
    val securityBaseUrl: String,
)

internal enum class DebianInstallStage {
    CHECKING,
    DOWNLOADING,
    EXTRACTING,
    INSTALLING_TOOLS,
    COMPLETE,
}

internal data class DebianInstallProgress(
    val stage: DebianInstallStage,
    val downloadedBytes: Long = 0,
    val totalBytes: Long = 0,
)

internal sealed interface DebianInstallResult {
    data object AlreadyReady : DebianInstallResult
    data class BaseInstalled(val version: String) : DebianInstallResult
    data class ToolsInstalled(val version: String) : DebianInstallResult
    data object BaseNotInstalled : DebianInstallResult
    data class UnsupportedAbi(val abi: String) : DebianInstallResult
    data object RootUnavailable : DebianInstallResult
    data object BusyBoxUnavailable : DebianInstallResult
    data object EnvironmentUnavailable : DebianInstallResult
    data class Failed(val stage: DebianInstallStage, val code: String? = null, val message: String? = null) : DebianInstallResult
}

/**
 * 源码兼容门面：委托至主发行版 [UbuntuEnvironmentInstaller]，保证未修改的既有模块
 * （如 SkillReadiness、旧配置读取）零改动持续编译与运行。
 */
@Suppress("DEPRECATION")
internal class DebianEnvironmentInstaller(
    private val context: Context,
    httpClient: OkHttpClient = VerifiedArtifactDownloader.defaultHttpClient(),
    private val backend: LinuxExecutionBackend = LinuxEnvironmentSettingsRepository.backend(context, LinuxDistribution.UBUNTU),
) {
    private val delegate = UbuntuEnvironmentInstaller(context, httpClient, backend)

    fun status(): DebianEnvironmentStatus {
        val ubuntuStatus = delegate.status()
        if (ubuntuStatus.state != DebianEnvironmentState.NOT_INSTALLED) return ubuntuStatus
        val legacyRootfs = LinuxEnvironmentPaths.rootfsDir(context, LinuxDistribution.DEBIAN, backend)
        val version = UbuntuEnvironmentInstaller.readInstalledVersion(legacyRootfs)
        val state = when {
            LinuxEnvironmentPaths.commonToolsReady(legacyRootfs.absolutePath, LinuxDistribution.DEBIAN) ->
                DebianEnvironmentState.READY
            LinuxEnvironmentPaths.rootfsReady(legacyRootfs.absolutePath) ->
                DebianEnvironmentState.BASE_READY
            else -> DebianEnvironmentState.NOT_INSTALLED
        }
        return DebianEnvironmentStatus(state, version)
    }

    suspend fun installBase(
        onProgress: suspend (DebianInstallProgress) -> Unit = {},
    ): DebianInstallResult = delegate.installBase(onProgress)

    suspend fun installTools(
        onProgress: suspend (DebianInstallProgress) -> Unit = {},
    ): DebianInstallResult = delegate.installTools(onProgress)

    suspend fun materializeOffline(
        onProgress: suspend (DebianInstallProgress) -> Unit = {},
    ): DebianInstallResult = delegate.materializeOffline(onProgress)

    suspend fun upgradeBase(
        onProgress: suspend (DebianInstallProgress) -> Unit = {},
    ): DebianInstallResult = delegate.upgradeBase(onProgress)

    companion object {
        internal const val DEBIAN_TOOLSET_REVISION: Int = LinuxEnvironmentPaths.DEBIAN_TOOLSET_REVISION
        internal const val APT_REPAIR_FAILED_EXIT_CODE: Int = UbuntuEnvironmentInstaller.APT_REPAIR_FAILED_EXIT_CODE

        internal fun baseRootfsReady(rootfs: File): Boolean = UbuntuEnvironmentInstaller.baseRootfsReady(rootfs)

        internal val AGENT_PACKAGES: List<String>
            get() = UbuntuEnvironmentInstaller.AGENT_PACKAGES

        internal val APT_MIRRORS: List<DebianAptMirror>
            get() = UbuntuEnvironmentInstaller.defaultAptMirrors()

        internal fun aptMirrorScript(customMirrors: List<DebianAptMirror> = emptyList()): String =
            UbuntuEnvironmentInstaller.aptMirrorScript(customMirrors)

        internal fun artifactForAbis(
            abis: List<String>,
            customRootfsUrls: List<String> = emptyList(),
        ): VerifiedArtifact? = UbuntuEnvironmentInstaller.artifactForAbis(abis, customRootfsUrls)
    }
}
