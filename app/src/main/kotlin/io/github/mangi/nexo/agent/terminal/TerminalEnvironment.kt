package io.github.mangi.nexo.agent.terminal

internal const val SELECTED_LINUX_WIRE_NAME = "linux"

/** Nexo 支持的 Linux 用户态发行版。内核仍由 Android 提供，发行版只替换 rootfs。 */
internal enum class LinuxDistribution(val wireName: String) {
    UBUNTU("ubuntu"),
    @Deprecated("Legacy Debian fallback; primary distribution is UBUNTU")
    DEBIAN("debian"),
    ;

    companion object {
        /** UI 下拉与主配置只展示单一主发行版 Ubuntu 24.04 LTS。 */
        val primaryEntries: List<LinuxDistribution> = listOf(UBUNTU)

        fun fromWireName(raw: String?): LinuxDistribution? =
            entries.firstOrNull { it.wireName.equals(raw?.trim(), ignoreCase = true) }
    }
}

internal enum class TerminalEnvironment(
    val wireName: String,
    val linuxDistribution: LinuxDistribution? = null,
) {
    ANDROID("android"),
    UBUNTU("ubuntu", LinuxDistribution.UBUNTU),
    @Deprecated("Legacy Debian fallback; primary environment is UBUNTU")
    DEBIAN("debian", LinuxDistribution.DEBIAN),
}

internal val TerminalEnvironment.isLinux: Boolean
    get() = linuxDistribution != null

@Suppress("DEPRECATION")
internal val LinuxDistribution.terminalEnvironment: TerminalEnvironment
    get() = when (this) {
        LinuxDistribution.UBUNTU -> TerminalEnvironment.UBUNTU
        LinuxDistribution.DEBIAN -> TerminalEnvironment.DEBIAN
    }
