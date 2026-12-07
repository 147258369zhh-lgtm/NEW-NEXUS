package io.github.mangi.nexo.ui.model

import androidx.compose.runtime.Immutable
import io.github.zhh_lgtm.nexo.approval.AgentPermissionMode
import io.github.zhh_lgtm.nexo.kernel.api.PrivilegedServerState
import io.github.zhh_lgtm.nexo.kernel.api.PrivilegedTier

internal const val LOCAL_NETWORK_PERMISSION_ITEM_ID = "local_network"

@Immutable
data class PermissionHealthUiState(
    val items: List<PermissionHealthItemUi>,
    val runtime: DeviceRuntimeUi? = null,
    val rootAccessibilityRecovery: RootAccessibilityRecoveryUi? = null,
    val agentPermissionMode: AgentPermissionMode = AgentPermissionMode.SMART_APPROVAL,
    val wirelessAdb: WirelessAdbUi = WirelessAdbUi(),
    val privilegedControl: PrivilegedControlUi = PrivilegedControlUi(),
) {
    val issueCount: Int get() = items.count { it.requiredForCore && it.status != PermissionStatusUi.Available }
}

@Immutable
data class PrivilegedControlUi(
    val activeTier: PrivilegedTier = PrivilegedTier.TIER_3_ACCESSIBILITY,
    val serverState: PrivilegedServerState = PrivilegedServerState.STOPPED,
    val serverTier: PrivilegedTier = PrivilegedTier.TIER_3_ACCESSIBILITY,
    val lastError: String = "",
    val rootGranted: Boolean = false,
    val rootRevoked: Boolean = false,
    val wirelessAdbReady: Boolean = false,
    val wirelessAdbRevoked: Boolean = false,
    val accessibilityAvailable: Boolean = false,
    val uid: Int = -1,
    val pid: Int = -1,
    val transport: String = "",
)

@Immutable
data class WirelessAdbUi(
    val paired: Boolean = false,
    val enabled: Boolean = false,
    val connected: Boolean = false,
    val busy: Boolean = false,
    val message: String = "",
)

@Immutable
data class DeviceRuntimeUi(
    val androidVersion: String,
    val device: String,
    val systemBuild: String,
    val mode: String,
)

@Immutable
data class RootAccessibilityRecoveryUi(
    val enabled: Boolean,
    val summary: String,
    val canToggle: Boolean,
    val canRetry: Boolean,
)

@Immutable
data class PermissionHealthItemUi(
    val id: String,
    val title: String,
    val summary: String,
    val status: PermissionStatusUi,
    val primaryActionLabel: String?,
    val requiredForCore: Boolean = true,
)

@Immutable
enum class PermissionStatusUi {
    Available,
    Missing,
    Warning,
    Disabled,
}
