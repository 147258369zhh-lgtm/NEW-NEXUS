package io.github.zhh_lgtm.nexo.kernel.api

/**
 * Transport tunnel modes for exposing Nexo's loopback-bound (`127.0.0.1`) A2A endpoint.
 */
enum class A2ATunnelKind(val wireValue: String) {
    NONE("none"),
    SYSTEM_TAILSCALE("system_tailscale"),
    TSNET_USERSPACE("tsnet_userspace"),
    ;

    companion object {
        fun fromWireValue(value: String?): A2ATunnelKind? {
            val normalized = value?.trim()?.lowercase().orEmpty()
            if (normalized.isEmpty()) return null
            return entries.firstOrNull {
                it.wireValue == normalized || it.name.equals(normalized, ignoreCase = true)
            }
        }
    }
}

enum class A2ATunnelState(val wireValue: String) {
    STOPPED("stopped"),
    STARTING("starting"),
    CONNECTED("connected"),
    UNAVAILABLE("unavailable"),
    ERROR("error"),
    ;

    companion object {
        fun fromWireValue(value: String?): A2ATunnelState? {
            val normalized = value?.trim()?.lowercase().orEmpty()
            if (normalized.isEmpty()) return null
            return entries.firstOrNull {
                it.wireValue == normalized || it.name.equals(normalized, ignoreCase = true)
            }
        }
    }
}

/**
 * Configuration for an optional A2A tunnel transport.
 *
 * Security invariant: the local target host MUST always remain loopback (`127.0.0.1`);
 * the HTTP listener itself never binds directly to `0.0.0.0` or external interfaces.
 */
data class A2ATunnelConfig(
    val kind: A2ATunnelKind = A2ATunnelKind.NONE,
    val localTargetHost: String = LOOPBACK_HOST,
    val localTargetPort: Int = DEFAULT_LOCAL_PORT,
    val hostname: String? = null,
    val stateDirectory: String? = null,
) {
    init {
        require(localTargetHost == LOOPBACK_HOST) {
            "A2ATunnelConfig localTargetHost must stay bound to $LOOPBACK_HOST (got: $localTargetHost)"
        }
        require(localTargetPort in MIN_PORT..MAX_PORT) {
            "A2ATunnelConfig localTargetPort must be in $MIN_PORT..$MAX_PORT (got: $localTargetPort)"
        }
        require(hostname == null || (hostname.isNotBlank() && hostname.length <= 63 && HOSTNAME_PATTERN.matches(hostname))) {
            "A2ATunnelConfig hostname is invalid: $hostname"
        }
    }

    companion object {
        const val LOOPBACK_HOST: String = "127.0.0.1"
        const val DEFAULT_LOCAL_PORT: Int = 43121
        const val MIN_PORT: Int = 1024
        const val MAX_PORT: Int = 65535
        private val HOSTNAME_PATTERN: Regex = Regex("^[a-zA-Z0-9]([a-zA-Z0-9-]{0,61}[a-zA-Z0-9])?$")
    }
}

data class A2ATunnelStatus(
    val kind: A2ATunnelKind,
    val state: A2ATunnelState,
    val advertisedEndpoint: String? = null,
    val occupiesAndroidVpnSlot: Boolean = false,
    val detail: String = "",
    val updatedAtMs: Long = 0L,
) {
    init {
        require(updatedAtMs >= 0L) { "A2ATunnelStatus updatedAtMs must be non-negative" }
    }

    val isExternalExposureActive: Boolean
        get() = state == A2ATunnelState.CONNECTED && !advertisedEndpoint.isNullOrBlank()
}

/**
 * Pure-Kotlin seam for optional A2A tunneling (direct loopback, system Tailscale VPN,
 * or future userspace Go `tsnet` daemon without occupying Android's VpnService slot).
 */
interface A2ATunnelTransport {
    val kind: A2ATunnelKind

    fun status(): A2ATunnelStatus

    fun start(config: A2ATunnelConfig): A2ATunnelStatus

    fun stop(): A2ATunnelStatus
}
