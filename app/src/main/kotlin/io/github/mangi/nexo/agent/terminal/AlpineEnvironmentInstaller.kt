package io.github.mangi.nexo.agent.terminal

import android.content.Context
import android.os.Build
import io.github.mangi.nexo.core.AndroidAgentLogger
import java.io.File
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import kotlin.coroutines.coroutineContext

internal enum class AlpineEnvironmentState {
    NOT_INSTALLED,
    BASE_READY,
    READY,
}

internal data class AlpineEnvironmentStatus(
    val state: AlpineEnvironmentState,
    val version: String? = null,
)

internal enum class AlpineInstallStage {
    CHECKING,
    DOWNLOADING,
    EXTRACTING,
    INSTALLING_TOOLS,
    COMPLETE,
}

internal data class AlpineInstallProgress(
    val stage: AlpineInstallStage,
    val downloadedBytes: Long = 0,
    val totalBytes: Long = 0,
)

internal sealed interface AlpineInstallResult {
    data object AlreadyReady : AlpineInstallResult
    data class BaseInstalled(val version: String) : AlpineInstallResult
    data class ToolsInstalled(val version: String) : AlpineInstallResult
    data object BaseNotInstalled : AlpineInstallResult
    data class UnsupportedAbi(val abi: String) : AlpineInstallResult
    data object RootUnavailable : AlpineInstallResult
    data object BusyBoxUnavailable : AlpineInstallResult
    data object EnvironmentUnavailable : AlpineInstallResult
    data class Failed(val stage: AlpineInstallStage, val code: String? = null, val message: String? = null) : AlpineInstallResult
}

/**
 * 下载官方 Alpine minirootfs，并在 Root 授权边界内完成原子解压。
 * 下载内容先校验固定 SHA-256；安装过程不会扩大到 App 私有环境目录之外。
 */
internal class AlpineEnvironmentInstaller(
    private val context: Context,
    httpClient: OkHttpClient = VerifiedArtifactDownloader.defaultHttpClient(),
    private val backend: LinuxExecutionBackend = LinuxEnvironmentSettingsRepository.backend(context, LinuxDistribution.ALPINE),
) {
    private val artifactDownloader = VerifiedArtifactDownloader(httpClient)
    private val customSources get() = LinuxSourceSettings.entries(context).filter { it.distribution == LinuxDistribution.ALPINE }
    fun status(): AlpineEnvironmentStatus {
        val rootfs = rootfsDir()
        val version = readInstalledVersion(rootfs)
        val state = when {
            AlpineEnvironmentPaths.commonToolsReady(rootfs.absolutePath) -> AlpineEnvironmentState.READY
            AlpineEnvironmentPaths.rootfsReady(rootfs.absolutePath) -> AlpineEnvironmentState.BASE_READY
            else -> AlpineEnvironmentState.NOT_INSTALLED
        }
        return AlpineEnvironmentStatus(state = state, version = version)
    }

    suspend fun installBase(
        onProgress: suspend (AlpineInstallProgress) -> Unit = {},
    ): AlpineInstallResult {
        installMutex.lock()
        return try {
            installBaseLocked(onProgress)
        } finally {
            installMutex.unlock()
        }
    }

    suspend fun installTools(
        onProgress: suspend (AlpineInstallProgress) -> Unit = {},
    ): AlpineInstallResult {
        installMutex.lock()
        return try {
            installToolsLocked(onProgress)
        } finally {
            installMutex.unlock()
        }
    }

    suspend fun upgradeBase(onProgress: suspend (AlpineInstallProgress) -> Unit = {}): AlpineInstallResult {
        installMutex.lock()
        return try { withContext(Dispatchers.IO) {
            val rootfs = rootfsDir()
            if(!LinuxEnvironmentPaths.rootfsReady(rootfs.absolutePath)) return@withContext AlpineInstallResult.BaseNotInstalled
            onProgress(AlpineInstallProgress(AlpineInstallStage.CHECKING))
            preflightFailure()?.let { return@withContext it }
            onProgress(AlpineInstallProgress(AlpineInstallStage.INSTALLING_TOOLS))
            val command = """
            mkdir -p /usr/local/bin
            printf '%s\n' '#!/bin/sh' > /usr/local/bin/nexo-apk
            printf %s ${shellQuote(apkMirrorScriptBody(LinuxSourceSettings.sourceUrls(context, LinuxDistribution.ALPINE, LinuxSourceSettings.APK)))} >> /usr/local/bin/nexo-apk
            chmod 0755 /usr/local/bin/nexo-apk
            /usr/local/bin/nexo-apk upgrade
            """.trimIndent()
            val result = InstallerShellRunner.run(command, COMMON_TOOLS_TIMEOUT_SECONDS, TerminalEnvironment.ALPINE, rootfs.absolutePath)
            if(result.exitCode != 0) return@withContext AlpineInstallResult.Failed(AlpineInstallStage.INSTALLING_TOOLS, "SYSTEM_UPGRADE_FAILED", "系统升级失败；保留现有数据与软件包，请检查软件源和包管理状态")
            val version = readInstalledVersion(rootfs) ?: return@withContext AlpineInstallResult.Failed(AlpineInstallStage.CHECKING, "VERSION_UNVERIFIED", "无法读取升级后的实际系统版本")
            onProgress(AlpineInstallProgress(AlpineInstallStage.COMPLETE))
            AlpineInstallResult.BaseInstalled(version)
        } } finally { installMutex.unlock() }
    }

    private suspend fun installBaseLocked(
        onProgress: suspend (AlpineInstallProgress) -> Unit,
    ): AlpineInstallResult = withContext(Dispatchers.IO) {
        val rootfs = rootfsDir()
        if (AlpineEnvironmentPaths.rootfsReady(rootfs.absolutePath)) {
            return@withContext AlpineInstallResult.AlreadyReady
        }
        LinuxEnvironmentSettingsRepository.selectBackend(
            LinuxDistribution.ALPINE, LinuxEnvironmentPaths.backendOf(rootfs.absolutePath),
        )
        val artifact = artifactForAbis(Build.SUPPORTED_ABIS.toList(), LinuxSourceSettings.sourceUrls(context, LinuxDistribution.ALPINE, LinuxSourceSettings.ROOTFS))
            ?: return@withContext AlpineInstallResult.UnsupportedAbi(
                Build.SUPPORTED_ABIS.firstOrNull().orEmpty().ifBlank { "unknown" },
            )

        onProgress(AlpineInstallProgress(AlpineInstallStage.CHECKING))
        preflightFailure()?.let { return@withContext it }

        val archive = File(context.cacheDir, artifact.fileName + ".download")
        try {
            onProgress(AlpineInstallProgress(AlpineInstallStage.DOWNLOADING))
            val downloaded = artifactDownloader.download(artifact, archive) { downloadedBytes, totalBytes ->
                onProgress(
                    AlpineInstallProgress(
                        stage = AlpineInstallStage.DOWNLOADING,
                        downloadedBytes = downloadedBytes,
                        totalBytes = totalBytes,
                    ),
                )
            }
            if (!downloaded) return@withContext AlpineInstallResult.Failed(AlpineInstallStage.DOWNLOADING)
            coroutineContext.ensureActive()
            onProgress(AlpineInstallProgress(AlpineInstallStage.EXTRACTING))
            if (!installRootfs(artifact, archive, rootfs)) {
                return@withContext AlpineInstallResult.Failed(AlpineInstallStage.EXTRACTING)
            }
        } catch (failure: RootlessInstallFailure) {
            return@withContext AlpineInstallResult.Failed(AlpineInstallStage.EXTRACTING, failure.code, failure.message)
        } catch (_: java.io.IOException) {
            return@withContext AlpineInstallResult.Failed(AlpineInstallStage.EXTRACTING, "INSTALL_IO_FAILED", "安装文件无法读写，请检查内部存储空间并重试")
        } catch (_: IllegalArgumentException) {
            return@withContext AlpineInstallResult.Failed(AlpineInstallStage.EXTRACTING, "INVALID_ARCHIVE", "环境归档无效或包含不安全路径，请重新下载后重试")
        } finally {
            archive.delete()
        }

        onProgress(AlpineInstallProgress(AlpineInstallStage.COMPLETE))
        AlpineInstallResult.BaseInstalled(artifact.version)
    }

    private suspend fun installToolsLocked(
        onProgress: suspend (AlpineInstallProgress) -> Unit,
    ): AlpineInstallResult = withContext(Dispatchers.IO) {
        val rootfs = rootfsDir()
        if (!AlpineEnvironmentPaths.rootfsReady(rootfs.absolutePath)) {
            return@withContext AlpineInstallResult.BaseNotInstalled
        }
        if (AlpineEnvironmentPaths.commonToolsReady(rootfs.absolutePath)) {
            return@withContext AlpineInstallResult.AlreadyReady
        }
        onProgress(AlpineInstallProgress(AlpineInstallStage.CHECKING))
        preflightFailure()?.let { return@withContext it }
        onProgress(AlpineInstallProgress(AlpineInstallStage.INSTALLING_TOOLS))
        if (!installCommonTools(rootfs)) {
            return@withContext AlpineInstallResult.Failed(AlpineInstallStage.INSTALLING_TOOLS)
        }
        onProgress(AlpineInstallProgress(AlpineInstallStage.COMPLETE))
        AlpineInstallResult.ToolsInstalled(readInstalledVersion(rootfs) ?: ALPINE_VERSION)
    }

    private suspend fun preflightFailure(): AlpineInstallResult? = when (runPreflight().exitCode) {
        0 -> null
        PREFLIGHT_ROOT_UNAVAILABLE -> AlpineInstallResult.RootUnavailable
        PREFLIGHT_BUSYBOX_UNAVAILABLE, PREFLIGHT_BUSYBOX_INCOMPLETE ->
            AlpineInstallResult.BusyBoxUnavailable
        PREFLIGHT_ENVIRONMENT_UNAVAILABLE -> AlpineInstallResult.EnvironmentUnavailable
        else -> AlpineInstallResult.Failed(AlpineInstallStage.CHECKING)
    }

    private suspend fun runPreflight(): InstallerCommandResult {
        if (LinuxEnvironmentPaths.backendOf(rootfsDir().absolutePath) == LinuxExecutionBackend.PROOT) {
            return InstallerCommandResult(if (ProotCommandBuilder.available()) 0 else PREFLIGHT_ENVIRONMENT_UNAVAILABLE, "")
        }
        if (!TerminalRuntime.rootAvailable) return InstallerCommandResult(PREFLIGHT_ROOT_UNAVAILABLE, "")
        val requiredApplets = listOf(
            "ash",
            "chroot",
            "gzip",
            "mount",
            "sha256sum",
            "tar",
            "unshare",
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
        return InstallerShellRunner.run(
            command = command,
            timeoutSeconds = 15,
            environment = TerminalEnvironment.ANDROID,
        )
    }

    private suspend fun installRootfs(
        artifact: VerifiedArtifact,
        archive: File,
        rootfs: File,
    ): Boolean {
        if (LinuxEnvironmentPaths.backendOf(rootfs.absolutePath) == LinuxExecutionBackend.PROOT) {
            return RootlessLinuxInstaller.installBase(artifact, archive, rootfs, LinuxDistribution.ALPINE)
        }
        val parent = rootfs.parentFile ?: return false
        val temporaryRootfs = File(parent, "rootfs.installing")
        val markerBody = "version=${artifact.version}\\nsha256=${artifact.sha256}\\n"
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
            "${'$'}nexo_busybox" tar -xzf "${'$'}nexo_archive" -C "${'$'}nexo_temporary" || exit 67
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
            printf '%s\n' \
              ${shellQuote("${APK_MIRROR_BASE_URLS.first()}/v3.24/main")} \
              ${shellQuote("${APK_MIRROR_BASE_URLS.first()}/v3.24/community")} > "${'$'}nexo_temporary/etc/apk/repositories"
            "${'$'}nexo_busybox" mkdir -p "${'$'}nexo_temporary/usr/local/bin"
            printf '%s\n' '#!/bin/sh' > "${'$'}nexo_temporary/usr/local/bin/nexo-apk"
            printf %s ${shellQuote(apkMirrorScriptBody(LinuxSourceSettings.sourceUrls(context, LinuxDistribution.ALPINE, LinuxSourceSettings.APK)))} >> "${'$'}nexo_temporary/usr/local/bin/nexo-apk"
            "${'$'}nexo_busybox" chmod 0755 "${'$'}nexo_temporary/usr/local/bin/nexo-apk"
            printf ${shellQuote(markerBody)} > "${'$'}nexo_temporary/${AlpineEnvironmentPaths.READY_MARKER}"
            "${'$'}nexo_busybox" chmod 0644 "${'$'}nexo_temporary/${AlpineEnvironmentPaths.READY_MARKER}"
            "${'$'}nexo_busybox" rm -rf "${'$'}nexo_rootfs"
            "${'$'}nexo_busybox" mv "${'$'}nexo_temporary" "${'$'}nexo_rootfs" || exit 69
        """.trimIndent()
        val result = InstallerShellRunner.run(
            command = command,
            timeoutSeconds = 120,
            environment = TerminalEnvironment.ANDROID,
        )
        AndroidAgentLogger.info(
            "Alpine environment action=extract outcome=${if (result.exitCode == 0) "succeeded" else "failed"} " +
                "exitCode=${result.exitCode} outputChars=${result.output.length}",
        )
        return result.exitCode == 0
    }

    private suspend fun installCommonTools(rootfs: File): Boolean {
        val packages = AGENT_PACKAGES.joinToString(" ")
        val command = """
            mkdir -p /usr/local/bin
            printf '%s\n' '#!/bin/sh' > /usr/local/bin/nexo-apk
            printf %s ${shellQuote(apkMirrorScriptBody(LinuxSourceSettings.sourceUrls(context, LinuxDistribution.ALPINE, LinuxSourceSettings.APK)))} >> /usr/local/bin/nexo-apk
            chmod 0755 /usr/local/bin/nexo-apk
            /usr/local/bin/nexo-apk install $packages || exit 70
            cat > /${AlpineEnvironmentPaths.COMMON_TOOLS_MARKER} <<'NEXO_TOOLSET_EOF'
            alpine=$ALPINE_VERSION
            toolset=${AlpineEnvironmentPaths.TOOLSET_REVISION}
            profiles=agent
            NEXO_TOOLSET_EOF
            chmod 0644 /${AlpineEnvironmentPaths.COMMON_TOOLS_MARKER}
        """.trimIndent()
        val result = InstallerShellRunner.run(
            command = command,
            timeoutSeconds = COMMON_TOOLS_TIMEOUT_SECONDS,
            environment = TerminalEnvironment.ALPINE,
            linuxRootfsPath = rootfs.absolutePath,
        )
        AndroidAgentLogger.info(
            "Alpine environment action=install_tools " +
                "outcome=${if (result.exitCode == 0) "succeeded" else "failed"} " +
                "exitCode=${result.exitCode} outputChars=${result.output.length}",
        )
        return result.exitCode == 0
    }

    private fun rootfsDir(): File = LinuxEnvironmentPaths.rootfsDir(context, LinuxDistribution.ALPINE, backend)

    private fun readInstalledVersion(rootfs: File): String? = runCatching {
        File(rootfs, "etc/alpine-release").readText().trim().takeIf { it.matches(Regex("[0-9]+(?:\\.[0-9]+){1,2}")) }
    }.getOrNull()

    companion object {
        private const val ALPINE_VERSION = "3.24.4"
        private const val COMMON_TOOLS_TIMEOUT_SECONDS = 600L
        private const val PREFLIGHT_ROOT_UNAVAILABLE = 40
        private const val PREFLIGHT_BUSYBOX_UNAVAILABLE = 41
        private const val PREFLIGHT_BUSYBOX_INCOMPLETE = 42
        private const val PREFLIGHT_ENVIRONMENT_UNAVAILABLE = 43

        private val installMutex = Mutex()

        internal val AGENT_PACKAGES = listOf(
            "bash",
            "ca-certificates",
            "coreutils",
            "curl",
            "diffutils",
            "fd",
            "file",
            "findutils",
            "gawk",
            "git",
            "grep",
            "gzip",
            "jq",
            "less",
            "openssl",
            "openssh-client-default",
            "patch",
            "procps-ng",
            "ripgrep",
            "rsync",
            "sed",
            "sqlite",
            "tar",
            "unzip",
            "util-linux",
            "wget",
            "xz",
            "zip",
            "zstd",
        )

        /** 真机链路只保留一个国内镜像，避免可访问但过慢的源阻塞后续尝试。 */
        internal val APK_MIRROR_BASE_URLS = listOf(
            "https://mirrors.aliyun.com/alpine",
            "https://dl-cdn.alpinelinux.org/alpine",
        )

        /** 逐个尝试镜像并把成功者写回 repositories，后续 profile 安装会复用它。 */
        internal fun apkMirrorScript(customMirrors: List<String> = emptyList()): String = "#!/bin/sh\n${apkMirrorScriptBody(customMirrors)}"

        private fun apkMirrorScriptBody(customMirrors: List<String> = emptyList()): String = buildString {
            val mirrors = (customMirrors + APK_MIRROR_BASE_URLS).distinct()
            append("set -u; ")
            append("case \"${'$'}{1:-}\" in ")
            append("install) shift; [ \"${'$'}#\" -gt 0 ] || exit 64; ")
            append("for nexo_apk_mirror in ${mirrors.joinToString(" ", transform = ::shellQuote)}; do ")
            append("printf '%s\\n' \"${'$'}nexo_apk_mirror/v3.24/main\" \"${'$'}nexo_apk_mirror/v3.24/community\" > /etc/apk/repositories || exit 65; ")
            append("if apk update && apk add --no-cache \"${'$'}@\"; then exit 0; fi; ")
            append("done; exit 1;; ")
            append("upgrade) for nexo_apk_mirror in ${mirrors.joinToString(" ", transform = ::shellQuote)}; do ")
            append("printf '%s\\n' \"${'$'}nexo_apk_mirror/v3.24/main\" \"${'$'}nexo_apk_mirror/v3.24/community\" > /etc/apk/repositories || exit 65; ")
            append("apk update && apk upgrade --no-cache && exit 0; done; exit 1;; ")
            append("update) for nexo_apk_mirror in ${mirrors.joinToString(" ", transform = ::shellQuote)}; do ")
            append("printf '%s\\n' \"${'$'}nexo_apk_mirror/v3.24/main\" \"${'$'}nexo_apk_mirror/v3.24/community\" > /etc/apk/repositories || exit 65; ")
            append("apk update && exit 0; done; exit 1;; ")
            append("*) echo \"usage: nexo-apk install PACKAGE... | update\" >&2; exit 64;; esac")
        }

        internal fun artifactForAbis(abis: List<String>, customRootfsUrls: List<String> = emptyList()): VerifiedArtifact? =
            abis.firstNotNullOfOrNull { abi ->
                when (abi) {
                    "arm64-v8a" -> VerifiedArtifact(
                        id = "alpine-minirootfs-aarch64",
                        version = ALPINE_VERSION,
                        fileName = "alpine-minirootfs-$ALPINE_VERSION-aarch64.tar.gz",
                        url = "https://dl-cdn.alpinelinux.org/alpine/v3.24/releases/aarch64/" +
                            "alpine-minirootfs-$ALPINE_VERSION-aarch64.tar.gz",
                        sha256 = "4b14c18f7e90a063b61462ea1462a5732c154bf6adad594974fe6487cd98a8de",
                        sizeBytes = 4_029_843L,
                        preferredUrls = customRootfsUrls.map { customUrl(it, "aarch64", "alpine-minirootfs-$ALPINE_VERSION-aarch64.tar.gz") } + listOf(
                            "https://mirrors.aliyun.com/alpine/v3.24/releases/aarch64/" +
                                "alpine-minirootfs-$ALPINE_VERSION-aarch64.tar.gz",
                        ),
                    )
                    "x86_64" -> VerifiedArtifact(
                        id = "alpine-minirootfs-x86_64",
                        version = ALPINE_VERSION,
                        fileName = "alpine-minirootfs-$ALPINE_VERSION-x86_64.tar.gz",
                        url = "https://dl-cdn.alpinelinux.org/alpine/v3.24/releases/x86_64/" +
                            "alpine-minirootfs-$ALPINE_VERSION-x86_64.tar.gz",
                        sha256 = "cdaa38cb8de3537967ee5b6c9b6cd00cc962da2b018e6eea48696bb274923012",
                        sizeBytes = 3_704_088L,
                        preferredUrls = customRootfsUrls.map { customUrl(it, "x86_64", "alpine-minirootfs-$ALPINE_VERSION-x86_64.tar.gz") } + listOf(
                            "https://mirrors.aliyun.com/alpine/v3.24/releases/x86_64/" +
                                "alpine-minirootfs-$ALPINE_VERSION-x86_64.tar.gz",
                        ),
                    )
                    else -> null
                }
            }

        private fun customUrl(base: String, abi: String, fileName: String): String = if(base.contains('{')) LinuxSourceSettings.expand(base, ALPINE_VERSION, fileName, abi, "https://dl-cdn.alpinelinux.org/alpine/v3.24/releases/$abi/$fileName") else if (base.endsWith("/$fileName")) base else "${base.trimEnd('/')}/v3.24/releases/$abi/$fileName"

    }
}

internal data class InstallerCommandResult(
    val exitCode: Int,
    val output: String,
)

internal object InstallerShellRunner {
    suspend fun run(
        command: String,
        timeoutSeconds: Long,
        environment: TerminalEnvironment,
        linuxRootfsPath: String? = null,
        identity: String? = null,
        onOutput: (suspend (String) -> Unit)? = null,
    ): InstallerCommandResult = coroutineScope {
        val lines = if (onOutput != null) Channel<String>(128, BufferOverflow.DROP_OLDEST) else null
        val consumer = lines?.let { channel -> launch { for (line in channel) onOutput?.invoke(line) } }
        try { runInterruptible(Dispatchers.IO) {
        val supervisor = ShellProcessSupervisor(pkgStorePath = TerminalRuntime.packageStorePath)
        val process = supervisor.startShellProcess(
            identity = identity ?: TerminalRuntime.defaultIdentity(environment, linuxRootfsPath),
            command = command,
            mergeStderr = true,
            environment = environment,
            linuxRootfsPath = linuxRootfsPath,
        ) ?: return@runInterruptible InstallerCommandResult(exitCode = -1, output = "")
        val output = InstallerOutputCapture()
        val reader = thread(name = "nexo-alpine-installer-output", isDaemon = true) {
            runCatching {
                process.inputStream.reader(Charsets.UTF_8).use { input ->
                    val buffer = CharArray(DEFAULT_BUFFER_SIZE)
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        output.append(buffer, count) { lines?.trySend(it) }
                    }
                    output.finish { lines?.trySend(it) }
                }
            }
        }
        runCatching { process.outputStream.close() }
        try {
            val finished = process.waitFor(timeoutSeconds, TimeUnit.SECONDS)
            if (!finished) {
                supervisor.terminateProcessTree(process)
                reader.join(1_000)
                InstallerCommandResult(exitCode = -2, output = output.text())
            } else {
                reader.join(1_000)
                InstallerCommandResult(exitCode = process.exitValue(), output = output.text())
            }
        } finally {
            if (process.isAlive) {
                supervisor.terminateAndReap(process)
            } else {
                supervisor.reapProcess(process)
            }
            supervisor.unregisterProcess(process)
        }
        } } finally { lines?.close(); consumer?.join() }
    }
}
