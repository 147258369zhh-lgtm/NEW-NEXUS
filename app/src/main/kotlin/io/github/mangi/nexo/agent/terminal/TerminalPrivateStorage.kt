package io.github.mangi.nexo.agent.terminal

import java.io.File

/**
 * 普通模式与 Ubuntu 共享底座目录均位于 App 私有可写空间 `terminal-user/` 下，
 * 避免依赖旧版 Root 创建的只读 `terminal/` 父目录，同时不搬动已有历史数据。
 */
internal object TerminalPrivateStorage {
    fun workspace(filesDir: File): File = directory(filesDir, "workspace")

    /** Ubuntu 24.04 LTS 单一共享 rootfs 根目录（Chroot 与 PRoot 共用同一物理底座）。 */
    fun sharedUbuntuEnvironment(filesDir: File): File = File(filesDir, "terminal-user/ubuntu")

    fun prootEnvironment(filesDir: File, distribution: LinuxDistribution): File =
        if (distribution == LinuxDistribution.UBUNTU) {
            sharedUbuntuEnvironment(filesDir)
        } else {
            directory(filesDir, "proot/${distribution.wireName}")
        }

    private fun directory(filesDir: File, relative: String): File {
        val independent = File(filesDir, "terminal-user/$relative")
        val legacy = File(filesDir, "terminal/$relative")
        // 已有普通环境继续使用原位置；路径选择不读取 Root 授权，也不搬动已有数据。
        return if (!independent.exists() && legacy.exists()) legacy else independent
    }

    fun isProotPath(path: String?): Boolean {
        val normalized = path?.replace('\\', '/') ?: return false
        return "/terminal-user/proot/" in normalized || "/terminal/proot/" in normalized
    }

    fun isSharedUbuntuPath(path: String?): Boolean {
        val normalized = path?.replace('\\', '/') ?: return false
        return "/terminal-user/ubuntu/" in normalized || normalized.endsWith("/terminal-user/ubuntu")
    }
}
