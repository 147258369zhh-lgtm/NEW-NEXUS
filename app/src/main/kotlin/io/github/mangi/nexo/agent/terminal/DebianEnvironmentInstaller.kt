package io.github.mangi.nexo.agent.terminal

import android.content.Context
import android.os.Build
import io.github.mangi.nexo.R
import io.github.mangi.nexo.core.AndroidAgentLogger
import java.io.File
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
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

/** 下载固定版本的 Debian glibc rootfs；Android 内核、挂载和会话仍由 Nexo 复用。 */
internal class DebianEnvironmentInstaller(
    private val context: Context,
    httpClient: OkHttpClient = VerifiedArtifactDownloader.defaultHttpClient(),
    private val backend: LinuxExecutionBackend = LinuxEnvironmentSettingsRepository.backend(context, LinuxDistribution.DEBIAN),
) {
    private val artifactDownloader = VerifiedArtifactDownloader(httpClient)
    private val customSources get() = LinuxSourceSettings.entries(context).filter { it.distribution == LinuxDistribution.DEBIAN }

    fun status(): DebianEnvironmentStatus {
        val rootfs = rootfsDir()
        val version = readInstalledVersion(rootfs)
        val state = when {
            commonToolsReady(rootfs) -> DebianEnvironmentState.READY
            baseRootfsReady(rootfs) -> DebianEnvironmentState.BASE_READY
            else -> DebianEnvironmentState.NOT_INSTALLED
        }
        return DebianEnvironmentStatus(state, version)
    }

    suspend fun installBase(
        onProgress: suspend (DebianInstallProgress) -> Unit = {},
    ): DebianInstallResult {
        installMutex.lock()
        return try {
            installBaseLocked(onProgress)
        } finally {
            installMutex.unlock()
        }
    }

    suspend fun installTools(
        onProgress: suspend (DebianInstallProgress) -> Unit = {},
    ): DebianInstallResult {
        installMutex.lock()
        return try {
            installToolsLocked(onProgress)
        } finally {
            installMutex.unlock()
        }
    }

    suspend fun materializeOffline(
        onProgress: suspend (DebianInstallProgress) -> Unit = {},
    ): DebianInstallResult {
        installMutex.lock()
        return try {
            materializeOfflineLocked(onProgress)
        } finally {
            installMutex.unlock()
        }
    }

    suspend fun upgradeBase(onProgress: suspend (DebianInstallProgress) -> Unit = {}): DebianInstallResult {
        installMutex.lock()
        return try { withContext(Dispatchers.IO) {
            val rootfs = rootfsDir()
            if(!LinuxEnvironmentPaths.rootfsReady(rootfs.absolutePath)) return@withContext DebianInstallResult.BaseNotInstalled
            onProgress(DebianInstallProgress(DebianInstallStage.CHECKING))
            preflightFailure()?.let { return@withContext it }
            onProgress(DebianInstallProgress(DebianInstallStage.INSTALLING_TOOLS))
            val command = """
            mkdir -p /usr/local/bin
            printf '%s\n' ${aptMirrorScriptLines(customAptMirrors())} > /usr/local/bin/nexo-apt
            chmod 0755 /usr/local/bin/nexo-apt
            /usr/local/bin/nexo-apt upgrade || exit ${'$'}?
            if command -v fdfind >/dev/null 2>&1; then ln -sf /usr/bin/fdfind /usr/local/bin/fd; fi
            /usr/local/bin/nexo-apt install ${AGENT_PACKAGES.joinToString(" ")} || exit ${'$'}?
            cat > /${COMMON_TOOLS_MARKER} <<'NEXO_TOOLSET_EOF'
            debian=$DEBIAN_VERSION
            toolset=$TOOLSET_REVISION
            debian_toolset=$DEBIAN_TOOLSET_REVISION
            profiles=agent
            NEXO_TOOLSET_EOF
            chmod 0644 /${COMMON_TOOLS_MARKER}
            """.trimIndent()
            val result = InstallerShellRunner.run(command, COMMON_TOOLS_TIMEOUT_SECONDS, TerminalEnvironment.DEBIAN, rootfs.absolutePath)
            if(result.exitCode != 0) return@withContext DebianInstallResult.Failed(DebianInstallStage.INSTALLING_TOOLS, "SYSTEM_UPGRADE_FAILED", "系统升级失败；保留现有数据与软件包，请检查软件源和包管理状态")
            val version = readInstalledVersion(rootfs) ?: return@withContext DebianInstallResult.Failed(DebianInstallStage.CHECKING, "VERSION_UNVERIFIED", "无法读取升级后的实际系统版本")
            LinuxOfflinePackageStore.harvestFromRootfs(context, LinuxDistribution.DEBIAN, rootfs)
            LinuxOfflinePackageStore.restoreStoreOwnership(context)
            LinuxOfflinePackageStore.sealDebStore(context, LinuxDistribution.DEBIAN)
            LinuxOfflinePackageStore.recordBaseInstalled(context, LinuxDistribution.DEBIAN, version, artifactForAbis(Build.SUPPORTED_ABIS.toList())?.fileName.orEmpty())
            LinuxOfflinePackageStore.recordCommonToolsInstalled(context, LinuxDistribution.DEBIAN, DEBIAN_TOOLSET_REVISION)
            onProgress(DebianInstallProgress(DebianInstallStage.COMPLETE))
            DebianInstallResult.BaseInstalled(version)
        } } finally { installMutex.unlock() }
    }

    private suspend fun installBaseLocked(
        onProgress: suspend (DebianInstallProgress) -> Unit,
    ): DebianInstallResult = withContext(Dispatchers.IO) {
        val rootfs = rootfsDir()
        if (baseRootfsReady(rootfs)) {
            return@withContext DebianInstallResult.AlreadyReady
        }
        LinuxEnvironmentSettingsRepository.selectBackend(
            LinuxDistribution.DEBIAN, LinuxEnvironmentPaths.backendOf(rootfs.absolutePath),
        )
        val artifact = artifactForAbis(Build.SUPPORTED_ABIS.toList(), LinuxSourceSettings.sourceUrls(context, LinuxDistribution.DEBIAN, LinuxSourceSettings.ROOTFS))
            ?: return@withContext DebianInstallResult.UnsupportedAbi(
                Build.SUPPORTED_ABIS.firstOrNull().orEmpty().ifBlank { "unknown" },
            )

        onProgress(DebianInstallProgress(DebianInstallStage.CHECKING))
        preflightFailure()?.let { return@withContext it }

        LinuxOfflinePackageStore.prepareStoreLayout(context)
        val archive = LinuxOfflinePackageStore.rootfsFile(context, artifact)
        val archiveParent = archive.parentFile
        if (archiveParent != null && !archiveParent.isDirectory) archiveParent.mkdirs()
        try {
            if (!artifactDownloader.verify(artifact, archive)) {
                onProgress(DebianInstallProgress(DebianInstallStage.DOWNLOADING))
                val downloaded = artifactDownloader.download(artifact, archive) { downloadedBytes, totalBytes ->
                    onProgress(DebianInstallProgress(DebianInstallStage.DOWNLOADING, downloadedBytes, totalBytes))
                }
                if (!downloaded) return@withContext DebianInstallResult.Failed(DebianInstallStage.DOWNLOADING)
            } else {
                onProgress(DebianInstallProgress(DebianInstallStage.DOWNLOADING, artifact.sizeBytes, artifact.sizeBytes))
            }
            coroutineContext.ensureActive()
            onProgress(DebianInstallProgress(DebianInstallStage.EXTRACTING))
            if (!installRootfs(artifact, archive, rootfs)) {
                return@withContext DebianInstallResult.Failed(DebianInstallStage.EXTRACTING)
            }
            LinuxOfflinePackageStore.recordBaseInstalled(context, LinuxDistribution.DEBIAN, artifact.version, artifact.fileName)
            LinuxOfflinePackageStore.restoreStoreOwnership(context)
        } catch (failure: RootlessInstallFailure) {
            return@withContext DebianInstallResult.Failed(DebianInstallStage.EXTRACTING, failure.code, failure.message)
        } catch (_: java.io.IOException) {
            return@withContext DebianInstallResult.Failed(DebianInstallStage.EXTRACTING, "INSTALL_IO_FAILED", "安装文件无法读写，请检查内部存储空间并重试")
        } catch (_: IllegalArgumentException) {
            return@withContext DebianInstallResult.Failed(DebianInstallStage.EXTRACTING, "INVALID_ARCHIVE", "环境归档无效或包含不安全路径，请重新下载后重试")
        }

        onProgress(DebianInstallProgress(DebianInstallStage.COMPLETE))
        DebianInstallResult.BaseInstalled(artifact.version)
    }

    /** 离线切换到新后端时，直接从本地已校验 tarball 和 .deb 仓物化 rootfs 与基础工具。 */
    internal suspend fun materializeOfflineLocked(
        onProgress: suspend (DebianInstallProgress) -> Unit = {},
    ): DebianInstallResult = withContext(Dispatchers.IO) {
        val rootfs = rootfsDir()
        val artifact = artifactForAbis(Build.SUPPORTED_ABIS.toList())
            ?: return@withContext DebianInstallResult.UnsupportedAbi(Build.SUPPORTED_ABIS.firstOrNull().orEmpty().ifBlank { "unknown" })
        val archive = LinuxOfflinePackageStore.rootfsFile(context, artifact)
        if (!artifactDownloader.verify(artifact, archive)) {
            return@withContext DebianInstallResult.Failed(
                DebianInstallStage.CHECKING,
                "OFFLINE_ARCHIVE_MISSING",
                "本地尚未保存已校验的 Debian 13 安装包（${artifact.fileName}），请先在联网状态下完成一次安装",
            )
        }
        onProgress(DebianInstallProgress(DebianInstallStage.CHECKING))
        preflightFailure()?.let { return@withContext it }
        if (!baseRootfsReady(rootfs)) {
            onProgress(DebianInstallProgress(DebianInstallStage.EXTRACTING))
            try {
                if (!installRootfs(artifact, archive, rootfs)) {
                    return@withContext DebianInstallResult.Failed(DebianInstallStage.EXTRACTING)
                }
            } catch (failure: RootlessInstallFailure) {
                return@withContext DebianInstallResult.Failed(DebianInstallStage.EXTRACTING, failure.code, failure.message)
            } catch (_: java.io.IOException) {
                return@withContext DebianInstallResult.Failed(DebianInstallStage.EXTRACTING, "INSTALL_IO_FAILED", "离线准备系统目录失败，请检查内部存储空间")
            }
        }
        if (!commonToolsReady(rootfs)) {
            val debReport = LinuxOfflinePackageStore.verifyDebStoreForOfflineInstall(context, LinuxDistribution.DEBIAN)
            if (debReport.rejectedCount > 0 || debReport.verifiedCount == 0) {
                return@withContext DebianInstallResult.Failed(
                    DebianInstallStage.INSTALLING_TOOLS,
                    "OFFLINE_DEBS_MISSING",
                    if (debReport.rejectedCount > 0) "本地离线包校验未通过，为保护系统安全已中止离线安装" else "本地尚无已校验的离线系统包，请先在当前模式安装或联网一次后重试",
                )
            }
            onProgress(DebianInstallProgress(DebianInstallStage.INSTALLING_TOOLS))
            val result = installCommonTools(rootfs, offlineOnly = true)
            if (result.exitCode != 0) {
                return@withContext DebianInstallResult.Failed(
                    DebianInstallStage.INSTALLING_TOOLS,
                    "OFFLINE_APT_FAILED",
                    "离线安装基础系统工具失败（exit=${result.exitCode}）",
                )
            }
        }
        LinuxOfflinePackageStore.restoreStoreOwnership(context)
        LinuxOfflinePackageStore.recordBaseInstalled(context, LinuxDistribution.DEBIAN, artifact.version, artifact.fileName)
        LinuxOfflinePackageStore.recordCommonToolsInstalled(context, LinuxDistribution.DEBIAN, DEBIAN_TOOLSET_REVISION)
        onProgress(DebianInstallProgress(DebianInstallStage.COMPLETE))
        DebianInstallResult.ToolsInstalled(readInstalledVersion(rootfs) ?: DEBIAN_VERSION)
    }

    private suspend fun installToolsLocked(
        onProgress: suspend (DebianInstallProgress) -> Unit,
    ): DebianInstallResult = withContext(Dispatchers.IO) {
        val rootfs = rootfsDir()
        if (!baseRootfsReady(rootfs)) return@withContext DebianInstallResult.BaseNotInstalled
        if (commonToolsReady(rootfs)) return@withContext DebianInstallResult.AlreadyReady
        onProgress(DebianInstallProgress(DebianInstallStage.CHECKING))
        preflightFailure()?.let { return@withContext it }
        onProgress(DebianInstallProgress(DebianInstallStage.INSTALLING_TOOLS))
        val result = installCommonTools(rootfs, offlineOnly = false)
        if (result.exitCode != 0) {
            val (code, messageRes) = when (result.exitCode) {
                APT_REPAIR_FAILED_EXIT_CODE -> "APT_REPAIR_FAILED" to R.string.linux_debian_repair_failed
                -2 -> "INSTALL_TIMEOUT" to R.string.linux_debian_install_timeout
                else -> "APT_INSTALL_FAILED" to R.string.linux_debian_install_failed
            }
            return@withContext DebianInstallResult.Failed(
                DebianInstallStage.INSTALLING_TOOLS, code, context.getString(messageRes),
            )
        }
        LinuxOfflinePackageStore.restoreStoreOwnership(context)
        LinuxOfflinePackageStore.sealDebStore(context, LinuxDistribution.DEBIAN)
        LinuxOfflinePackageStore.recordCommonToolsInstalled(context, LinuxDistribution.DEBIAN, DEBIAN_TOOLSET_REVISION)
        onProgress(DebianInstallProgress(DebianInstallStage.COMPLETE))
        DebianInstallResult.ToolsInstalled(readInstalledVersion(rootfs) ?: DEBIAN_VERSION)
    }

    private suspend fun preflightFailure(): DebianInstallResult? = when (runPreflight().exitCode) {
        0 -> null
        PREFLIGHT_ROOT_UNAVAILABLE -> DebianInstallResult.RootUnavailable
        PREFLIGHT_BUSYBOX_UNAVAILABLE, PREFLIGHT_BUSYBOX_INCOMPLETE ->
            DebianInstallResult.BusyBoxUnavailable
        PREFLIGHT_ENVIRONMENT_UNAVAILABLE -> DebianInstallResult.EnvironmentUnavailable
        else -> DebianInstallResult.Failed(DebianInstallStage.CHECKING)
    }

    private suspend fun runPreflight(): InstallerCommandResult {
        if (LinuxEnvironmentPaths.backendOf(rootfsDir().absolutePath) == LinuxExecutionBackend.PROOT) {
            return InstallerCommandResult(if (ProotCommandBuilder.available()) 0 else PREFLIGHT_ENVIRONMENT_UNAVAILABLE, "")
        }
        if (!TerminalRuntime.rootAvailable) return InstallerCommandResult(PREFLIGHT_ROOT_UNAVAILABLE, "")
        val requiredApplets = listOf(
            "ash", "chroot", "grep", "gzip", "mount", "sha256sum", "tar", "unshare", "xz",
        ).joinToString(" ")
        val command = """
            if [ "${'$'}(id -u)" != 0 ]; then exit $PREFLIGHT_ROOT_UNAVAILABLE; fi
            ${AndroidBusyBox.discoveryScript()}
            if [ -z "${'$'}nexo_busybox" ]; then exit $PREFLIGHT_BUSYBOX_UNAVAILABLE; fi
            for nexo_applet in $requiredApplets; do
              "${'$'}nexo_busybox" --list | "${'$'}nexo_busybox" grep -qx "${'$'}nexo_applet" || exit $PREFLIGHT_BUSYBOX_INCOMPLETE
            done
            "${'$'}nexo_busybox" unshare -m --propagation private \
              "${'$'}nexo_busybox" chroot / /system/bin/sh -c ':' || exit $PREFLIGHT_ENVIRONMENT_UNAVAILABLE
        """.trimIndent()
        return InstallerShellRunner.run(command, 15, TerminalEnvironment.ANDROID)
    }

    private suspend fun installRootfs(artifact: VerifiedArtifact, archive: File, rootfs: File): Boolean {
        if (LinuxEnvironmentPaths.backendOf(rootfs.absolutePath) == LinuxExecutionBackend.PROOT) {
            return RootlessLinuxInstaller.installBase(artifact, archive, rootfs, LinuxDistribution.DEBIAN)
        }
        val parent = rootfs.parentFile ?: return false
        val temporaryRootfs = File(parent, "rootfs.installing")
        val markerBody = "version=${artifact.version}\\ndistribution=debian\\nsha256=${artifact.sha256}\\n"
        val command = """
            ${AndroidBusyBox.discoveryScript()}
            [ -n "${'$'}nexo_busybox" ] || exit 127
            nexo_archive=${shellQuote(archive.absolutePath)}
            nexo_parent=${shellQuote(parent.absolutePath)}
            nexo_rootfs=${shellQuote(rootfs.absolutePath)}
            nexo_temporary=${shellQuote(temporaryRootfs.absolutePath)}
            nexo_actual_sha=${'$'}("${'$'}nexo_busybox" sha256sum "${'$'}nexo_archive" | "${'$'}nexo_busybox" awk '{print ${'$'}1}')
            [ "${'$'}nexo_actual_sha" = ${shellQuote(artifact.sha256)} ] || exit 65
            "${'$'}nexo_busybox" mkdir -p "${'$'}nexo_parent" || exit 66
            "${'$'}nexo_busybox" rm -rf "${'$'}nexo_temporary"
            "${'$'}nexo_busybox" mkdir -p "${'$'}nexo_temporary" || exit 66
            "${'$'}nexo_busybox" tar -xJf "${'$'}nexo_archive" -C "${'$'}nexo_temporary" --strip-components=1 || exit 67
            "${'$'}nexo_busybox" mkdir -p \
              "${'$'}nexo_temporary/proc" \
              "${'$'}nexo_temporary/sys" \
              "${'$'}nexo_temporary/dev" \
              "${'$'}nexo_temporary/workspace" \
              "${'$'}nexo_temporary/storage/emulated/0" \
              "${'$'}nexo_temporary/data/local/tmp" \
              "${'$'}nexo_temporary/tmp"
            "${'$'}nexo_busybox" chmod 1777 "${'$'}nexo_temporary/tmp"
            "${'$'}nexo_busybox" rm -f "${'$'}nexo_temporary/sdcard"
            "${'$'}nexo_busybox" ln -s /storage/emulated/0 "${'$'}nexo_temporary/sdcard"
            cat > "${'$'}nexo_temporary/etc/resolv.conf" <<'NEXO_RESOLV_EOF'
            nameserver 223.5.5.5
            nameserver 119.29.29.29
            nameserver 1.1.1.1
            NEXO_RESOLV_EOF
            "${'$'}nexo_busybox" mkdir -p "${'$'}nexo_temporary/etc/apt/apt.conf.d" "${'$'}nexo_temporary/usr/local/bin" "${'$'}nexo_temporary/usr/sbin" "${'$'}nexo_temporary${LinuxOfflinePackageStore.GUEST_STORE_PATH}"
            cat > "${'$'}nexo_temporary/usr/sbin/policy-rc.d" <<'NEXO_POLICY_EOF'
            #!/bin/sh
            exit 101
            NEXO_POLICY_EOF
            "${'$'}nexo_busybox" chmod 0755 "${'$'}nexo_temporary/usr/sbin/policy-rc.d"
            cat > "${'$'}nexo_temporary/etc/apt/apt.conf.d/99nexo-network" <<'NEXO_APT_CONFIG_EOF'
            Acquire::Retries "2";
            Acquire::http::Pipeline-Depth "0";
            Acquire::https::Pipeline-Depth "0";
            NEXO_APT_CONFIG_EOF
            printf '%s\n' \
              ${shellQuote("deb ${APT_MIRRORS.first().archiveBaseUrl} trixie main")} \
              ${shellQuote("deb ${APT_MIRRORS.first().archiveBaseUrl} trixie-updates main")} \
              ${shellQuote("deb ${APT_MIRRORS.first().securityBaseUrl} trixie-security main")} > "${'$'}nexo_temporary/etc/apt/sources.list"
            printf '%s\n' ${aptMirrorScriptLines(customAptMirrors())} > "${'$'}nexo_temporary/usr/local/bin/nexo-apt" || exit 67
            "${'$'}nexo_busybox" chmod 0755 "${'$'}nexo_temporary/usr/local/bin/nexo-apt"
            printf ${shellQuote(markerBody)} > "${'$'}nexo_temporary/${LinuxEnvironmentPaths.READY_MARKER}"
            "${'$'}nexo_busybox" chmod 0644 "${'$'}nexo_temporary/${LinuxEnvironmentPaths.READY_MARKER}"
            "${'$'}nexo_busybox" rm -rf "${'$'}nexo_rootfs"
            "${'$'}nexo_busybox" mv "${'$'}nexo_temporary" "${'$'}nexo_rootfs" || exit 69
        """.trimIndent()
        val result = InstallerShellRunner.run(command, 180, TerminalEnvironment.ANDROID)
        AndroidAgentLogger.info(
            "Debian environment action=extract outcome=${if (result.exitCode == 0) "succeeded" else "failed"} " +
                "exitCode=${result.exitCode} outputChars=${result.output.length}",
        )
        return result.exitCode == 0
    }

    private suspend fun installCommonTools(rootfs: File, offlineOnly: Boolean = false): InstallerCommandResult {
        val packages = AGENT_PACKAGES.joinToString(" ")
        val aptFlag = if (offlineOnly) "--offline " else ""
        val command = """
            export DEBIAN_FRONTEND=noninteractive
            mkdir -p /usr/local/bin
            printf '%s\n' ${aptMirrorScriptLines(customAptMirrors())} > /usr/local/bin/nexo-apt || exit 70
            chmod 0755 /usr/local/bin/nexo-apt || exit 70
            /usr/local/bin/nexo-apt install $aptFlag$packages || exit ${'$'}?
            if command -v fdfind >/dev/null 2>&1; then ln -sf /usr/bin/fdfind /usr/local/bin/fd; fi
            cat > /${COMMON_TOOLS_MARKER} <<'NEXO_TOOLSET_EOF'
            debian=$DEBIAN_VERSION
            toolset=$TOOLSET_REVISION
            debian_toolset=$DEBIAN_TOOLSET_REVISION
            profiles=agent
            NEXO_TOOLSET_EOF
            chmod 0644 /${COMMON_TOOLS_MARKER}
        """.trimIndent()
        val result = InstallerShellRunner.run(
            command,
            COMMON_TOOLS_TIMEOUT_SECONDS,
            TerminalEnvironment.DEBIAN,
            rootfs.absolutePath,
        )
        AndroidAgentLogger.info(
            "Debian environment action=install_tools offline=$offlineOnly outcome=${if (result.exitCode == 0) "succeeded" else "failed"} " +
                "exitCode=${result.exitCode} outputChars=${result.output.length}",
        )
        return result
    }

    private fun rootfsDir(): File = LinuxEnvironmentPaths.rootfsDir(context, LinuxDistribution.DEBIAN, backend)
    private fun customAptMirrors(): List<DebianAptMirror> = LinuxSourceSettings.ordered(context, LinuxDistribution.DEBIAN, LinuxSourceSettings.APT).map {
        DebianAptMirror(it.id, it.archiveUrl, it.securityUrl ?: it.archiveUrl)
    }

    private fun commonToolsReady(rootfs: File): Boolean =
        AlpineEnvironmentPaths.commonToolsReady(rootfs.absolutePath, LinuxDistribution.DEBIAN)

    private fun readInstalledVersion(rootfs: File): String? = runCatching {
        File(rootfs, "etc/debian_version").readText().trim().takeIf { it.matches(Regex("[0-9]+(?:\\.[0-9]+){0,2}")) }
    }.getOrNull()

    companion object {
        private const val DEBIAN_VERSION = "13"
        private const val COMMON_TOOLS_MARKER = ".nexo-common-tools-ready"
        private const val TOOLSET_REVISION = 1
        internal const val DEBIAN_TOOLSET_REVISION = AlpineEnvironmentPaths.DEBIAN_TOOLSET_REVISION
        private const val COMMON_TOOLS_TIMEOUT_SECONDS = 900L
        internal const val APT_REPAIR_FAILED_EXIT_CODE = 72
        private const val PREFLIGHT_ROOT_UNAVAILABLE = 40
        private const val PREFLIGHT_BUSYBOX_UNAVAILABLE = 41
        private const val PREFLIGHT_BUSYBOX_INCOMPLETE = 42
        private const val PREFLIGHT_ENVIRONMENT_UNAVAILABLE = 43
        private val installMutex = Mutex()

        internal fun baseRootfsReady(rootfs: File): Boolean =
            LinuxEnvironmentPaths.rootfsReady(rootfs.absolutePath)

        internal val AGENT_PACKAGES = listOf(
            "7zip", "aria2", "bash", "bc", "bind9-dnsutils", "binutils", "ca-certificates",
            "coreutils", "curl", "diffutils", "dos2unix", "fd-find", "file", "findutils",
            "gawk", "git", "gnupg", "grep", "gzip", "iproute2", "jq", "less", "lsof",
            "netcat-openbsd", "openssl", "openssh-client", "patch", "patchelf", "procps",
            "ripgrep", "rsync", "sed", "sqlite3", "tar", "tree", "unzip", "util-linux",
            "wget", "xmlstarlet", "xxd", "xz-utils", "yq", "zip", "zstd",
        )

        /** 真机链路只保留一个国内镜像和官方源，避免慢镜像串行拖长安装。 */
        internal val APT_MIRRORS = listOf(
            DebianAptMirror(
                id = "tuna",
                archiveBaseUrl = "https://mirrors.tuna.tsinghua.edu.cn/debian",
                securityBaseUrl = "https://security.debian.org/debian-security",
            ),
            DebianAptMirror(
                id = "official",
                archiveBaseUrl = "https://deb.debian.org/debian",
                securityBaseUrl = "https://security.debian.org/debian-security",
            ),
        )

        /** 逐个尝试镜像并把成功者写回 sources.list，后续 apt 操作复用它。 */
        internal fun aptMirrorScript(customMirrors: List<DebianAptMirror> = emptyList()): String = "#!/bin/sh\n${aptMirrorScriptBody(customMirrors)}"

        private fun aptMirrorScriptLines(customMirrors: List<DebianAptMirror>): String =
            aptMirrorScript(customMirrors).trimEnd().lineSequence().joinToString(" ", transform = ::shellQuote)

        private fun aptMirrorScriptBody(customMirrors: List<DebianAptMirror>): String {
            val mirrors = (customMirrors + APT_MIRRORS).distinctBy { it.id }
            val mirrorCases = mirrors.joinToString("\n") { mirror ->
                "${mirror.id}) nexo_apt_archive=${shellQuote(mirror.archiveBaseUrl)}; " +
                    "nexo_apt_security=${shellQuote(mirror.securityBaseUrl)} ;;"
            }
            val rebuildIndex = LinuxOfflinePackageStore.rebuildAptPackagesIndexScript()
            val exportDebs = LinuxOfflinePackageStore.exportGuestDebsAndIndexScript()
            val offlineRepo = "${LinuxOfflinePackageStore.GUEST_STORE_PATH}/apt/debian/debs"
            return """
                set -u
                export LC_ALL=C DEBIAN_FRONTEND=noninteractive
                nexo_apt() {
                  apt-get -o APT::Sandbox::User=root -o Acquire::Retries=2 -o Acquire::http::Pipeline-Depth=0 -o APT::Keep-Downloaded-Packages=true "${'$'}@"
                }
                nexo_apt_write_sources() {
                  case "${'$'}1" in
                    $mirrorCases
                    *) return 64 ;;
                  esac
                  printf '%s\n' "deb ${'$'}nexo_apt_archive trixie main" "deb ${'$'}nexo_apt_archive trixie-updates main" "deb ${'$'}nexo_apt_security trixie-security main" > /etc/apt/sources.list
                }
                nexo_apt_healthy() {
                  nexo_audit=${'$'}(dpkg --audit) || return 1
                  if [ -n "${'$'}nexo_audit" ]; then
                    printf '%s\n' "${'$'}nexo_audit" >&2
                    return 1
                  fi
                  nexo_apt check
                }
                nexo_apt_repair() {
                  nexo_apt_healthy && return 0
                  if dpkg --configure -a && nexo_apt_healthy; then return 0; fi
                  nexo_apt --fix-broken --no-remove install -y --no-install-recommends || return 1
                  dpkg --configure -a && nexo_apt_healthy
                }
                nexo_apt_install_offline() {
                  [ -d ${shellQuote(offlineRepo)} ] || return 1
                  $rebuildIndex
                  [ -s ${shellQuote("$offlineRepo/Packages")} ] || return 1
                  nexo_off_list=${'$'}(mktemp /tmp/nexo-offline-apt.XXXXXX.list)
                  nexo_off_lists=${'$'}(mktemp -d /tmp/nexo-offline-lists.XXXXXX)
                  mkdir -p "${'$'}nexo_off_lists/partial"
                  printf 'deb [trusted=yes] file://%s ./\n' ${shellQuote(offlineRepo)} > "${'$'}nexo_off_list"
                  nexo_off_rc=0
                  nexo_apt -o Dir::Etc::sourcelist="${'$'}nexo_off_list" -o Dir::Etc::sourceparts=- -o Dir::State::lists="${'$'}nexo_off_lists" -o Acquire::Check-Valid-Until=false update || nexo_off_rc=1
                  if [ "${'$'}nexo_off_rc" = 0 ]; then
                    nexo_apt -o Dir::Etc::sourcelist="${'$'}nexo_off_list" -o Dir::Etc::sourceparts=- -o Dir::State::lists="${'$'}nexo_off_lists" -o Acquire::Check-Valid-Until=false --no-download --allow-unauthenticated install -y --no-install-recommends "${'$'}@" || nexo_off_rc=1
                  fi
                  rm -rf "${'$'}nexo_off_list" "${'$'}nexo_off_lists"
                  [ "${'$'}nexo_off_rc" = 0 ] || return 1
                  nexo_apt_healthy || return $APT_REPAIR_FAILED_EXIT_CODE
                }
                nexo_offline_only=0
                case "${'$'}{1:-}" in
                  install)
                    nexo_action=install; shift
                    if [ "${'$'}{1:-}" = "--offline" ]; then nexo_offline_only=1; shift; fi
                    [ "${'$'}#" -gt 0 ] || exit 64
                    ;;
                  update) nexo_action=update ;;
                  upgrade) nexo_action=upgrade ;;
                  *) echo 'usage: nexo-apt install [--offline] PACKAGE... | update' >&2; exit 64 ;;
                esac
                if [ "${'$'}nexo_offline_only" = 1 ]; then
                  nexo_apt_install_offline "${'$'}@" && exit 0
                  exit 1
                fi
                for nexo_apt_mirror in ${mirrors.joinToString(" ") { it.id }}; do
                  nexo_apt_write_sources "${'$'}nexo_apt_mirror" || exit 65
                  nexo_apt_ipv4=
                  if ! nexo_apt --error-on=any update; then
                    nexo_apt_ipv4="-o Acquire::ForceIPv4=true"
                    nexo_apt ${'$'}nexo_apt_ipv4 --error-on=any update || continue
                  fi
                  [ "${'$'}nexo_action" != update ] || exit 0
                  nexo_apt_repair || exit $APT_REPAIR_FAILED_EXIT_CODE
                  if [ "${'$'}nexo_action" = upgrade ]; then
                    nexo_apt ${'$'}nexo_apt_ipv4 dist-upgrade --no-remove -y && nexo_apt_healthy || exit $APT_REPAIR_FAILED_EXIT_CODE
                    $exportDebs
                    exit 0
                  fi
                  if nexo_apt ${'$'}nexo_apt_ipv4 install -y --no-install-recommends "${'$'}@"; then
                    nexo_apt_healthy || exit $APT_REPAIR_FAILED_EXIT_CODE
                    $exportDebs
                    exit 0
                  fi
                  nexo_apt_healthy || exit $APT_REPAIR_FAILED_EXIT_CODE
                done
                if [ "${'$'}nexo_action" = install ]; then
                  nexo_apt_install_offline "${'$'}@" && exit 0
                fi
                exit 1
            """.trimIndent()
        }

        internal fun artifactForAbis(abis: List<String>, customRootfsUrls: List<String> = emptyList()): VerifiedArtifact? =
            abis.firstNotNullOfOrNull { abi ->
                when (abi) {
                    "arm64-v8a" -> debianArtifact(
                        id = "debian-trixie-aarch64-pd-v4.29.0",
                        fileName = "debian-trixie-aarch64-pd-v4.29.0.tar.xz",
                        sha256 = "3834a11cbc6496935760bdc20cca7e2c25724d0cd8f5e4926da8fd5ca1857918",
                        sizeBytes = 35_409_704L, customUrls = customRootfsUrls,
                    )
                    "x86_64" -> debianArtifact(
                        id = "debian-trixie-x86_64-pd-v4.29.0",
                        fileName = "debian-trixie-x86_64-pd-v4.29.0.tar.xz",
                        sha256 = "4b8f33b80a10d734ff935e5934588572f860c0c38a68bf91db59af0580370716",
                        sizeBytes = 36_728_936L, customUrls = customRootfsUrls,
                    )
                    else -> null
                }
            }

        private fun debianArtifact(
            id: String,
            fileName: String,
            sha256: String,
            sizeBytes: Long,
            customUrls: List<String> = emptyList(),
        ): VerifiedArtifact {
            val officialUrl = "https://github.com/termux/proot-distro/releases/download/v4.29.0/$fileName"
            return VerifiedArtifact(
                id = id,
                version = DEBIAN_VERSION,
                fileName = fileName,
                url = officialUrl,
                sha256 = sha256,
                sizeBytes = sizeBytes,
                preferredUrls = customUrls.map { LinuxSourceSettings.expand(it, DEBIAN_VERSION, fileName, if(fileName.contains("aarch64")) "aarch64" else "x86_64", officialUrl) } + GITHUB_PROXY_PREFIXES.map { prefix -> prefix + officialUrl },
            )
        }

        private val GITHUB_PROXY_PREFIXES = listOf(
            "https://gh-proxy.com/",
        )
    }
}
