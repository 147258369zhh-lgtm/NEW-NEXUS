package io.github.mangi.nexo.agent.terminal

import android.content.Context
import java.io.File

/** Nexo 管理的 Linux 工具环境路径；内部历史包名不参与对外展示。 */
internal object AlpineEnvironmentPaths {
    const val READY_MARKER = LinuxEnvironmentPaths.READY_MARKER
    const val COMMON_TOOLS_MARKER = ".nexo-common-tools-ready"
    const val APK_ANALYSIS_MARKER = ".nexo-apk-analysis-ready"
    const val PYTHON_TOOLS_MARKER = ".nexo-python-tools-ready"
    const val NODE_TOOLS_MARKER = ".nexo-node-tools-ready"
    const val SSH_TOOLS_MARKER = ".nexo-ssh-tools-ready"
    const val KIMI_TOOLS_MARKER = ".nexo-kimi-tools-ready"
    const val TOOLSET_REVISION = 1
    const val DEBIAN_TOOLSET_REVISION = 2
    const val APK_ANALYSIS_REVISION = 5
    const val PYTHON_TOOLS_REVISION = 2
    // revision 3：Debian 补齐 build-essential/python3/g++/make 原生模块构建依赖。
    const val NODE_TOOLS_REVISION = 3
    const val SSH_TOOLS_REVISION = 1
    const val KIMI_TOOLS_REVISION = 1

    fun environmentDir(context: Context): File =
        LinuxEnvironmentPaths.environmentDir(context, LinuxDistribution.ALPINE)

    fun rootfsDir(context: Context): File =
        LinuxEnvironmentPaths.rootfsDir(context, LinuxDistribution.ALPINE)

    fun artifactDir(context: Context): File =
        File(context.cacheDir, "linux-installer/artifacts")

    fun profileStagingDir(context: Context, profile: String): File =
        File(context.cacheDir, "linux-installer/profiles/$profile.installing")

    fun rootfsReady(rootfsPath: String?): Boolean {
        return LinuxEnvironmentPaths.rootfsReady(rootfsPath)
    }

    fun commonToolsReady(rootfsPath: String?, distribution: LinuxDistribution = LinuxDistribution.ALPINE): Boolean {
        if (!rootfsReady(rootfsPath)) return false
        val marker = File(rootfsPath, COMMON_TOOLS_MARKER)
        if (!marker.isFile) return false
        return runCatching {
            val revisions = marker.readLines().map(String::trim)
            "toolset=$TOOLSET_REVISION" in revisions && (distribution != LinuxDistribution.DEBIAN ||
                "debian_toolset=$DEBIAN_TOOLSET_REVISION" in revisions)
        }.getOrDefault(false)
    }

}
