package io.github.mangi.nexo.ui.app

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.mangi.nexo.R
import io.github.mangi.nexo.agent.accessibility.AgentAccessibilityHealth
import io.github.mangi.nexo.agent.accessibility.RootAccessibilityRecovery
import io.github.mangi.nexo.agent.accessibility.RootAccessibilityRecoveryStatus
import io.github.mangi.nexo.agent.device.DeviceLocationProvider
import io.github.mangi.nexo.agent.device.DeviceRuntimeSnapshot
import io.github.mangi.nexo.agent.device.privileged.NexoPrivilegedServerClient
import io.github.mangi.nexo.agent.device.wirelessadb.WirelessAdbRuntime
import io.github.mangi.nexo.agent.device.RootAccess
import io.github.mangi.nexo.agent.permission.AgentPermissionPolicy
import io.github.mangi.nexo.agent.permission.NexoAndroidPermissionRegistry
import io.github.zhh_lgtm.nexo.approval.AgentPermissionMode
import io.github.zhh_lgtm.nexo.kernel.api.PrivilegedServerHealth
import io.github.zhh_lgtm.nexo.kernel.api.PrivilegedTier
import io.github.mangi.nexo.ui.model.DeviceRuntimeUi
import io.github.mangi.nexo.ui.model.PrivilegedControlUi
import io.github.mangi.nexo.ui.model.RootAccessibilityRecoveryUi
import io.github.mangi.nexo.ui.model.PermissionHealthItemUi
import io.github.mangi.nexo.ui.model.PermissionHealthUiState
import io.github.mangi.nexo.ui.model.PermissionStatusUi
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 权限健康检查；Root 授权状态变化时自动刷新。 */
internal class PermissionHealthStore(
    context: Context,
    private val scope: CoroutineScope,
) {
    private val appContext = context.applicationContext

    var permissionHealthState by mutableStateOf(PermissionHealthUiState(emptyList()))
        private set

    private var permissionRefreshJob: Job? = null
    private var permissionMode = AgentPermissionMode.SMART_APPROVAL
    private var wirelessAdbBusy = false
    private var wirelessAdbMessage = ""

    init {
        scope.launch {
            RootAccess.state.collectLatest { refreshPermissionHealth() }
        }
        scope.launch {
            WirelessAdbRuntime.connectionChanges.collectLatest { refreshPermissionHealth() }
        }
        scope.launch {
            AgentAccessibilityHealth.observeChanges(appContext).collectLatest { refreshPermissionHealth() }
        }
        scope.launch {
            RootAccessibilityRecovery.state.collectLatest { refreshPermissionHealth() }
        }
        scope.launch {
            AgentPermissionPolicy.modeFlow().collectLatest { mode ->
                permissionMode = mode
                refreshPermissionHealth()
            }
        }
        scope.launch {
            NexoPrivilegedServerClient.default().health.collectLatest {
                refreshPermissionHealth()
            }
        }
    }

    fun refreshPermissionHealth() {
        permissionRefreshJob?.cancel()
        permissionRefreshJob = scope.launch(Dispatchers.IO) {
            // Root, recovery, permission mode and accessibility emit together on resume.
            // Coalesce the burst before starting non-cancellable PackageManager/Binder work.
            delay(80)
            val runtime = DeviceRuntimeSnapshot.capture(appContext)
            val refreshed = buildPermissionHealthState(appContext, permissionMode, runtime).copy(
                wirelessAdb = wirelessAdbState(runtime.wirelessAdb),
            )
            withContext(Dispatchers.Main) { permissionHealthState = refreshed }
        }
    }

    fun pairWirelessAdb(code: String) {
        if (wirelessAdbBusy) return
        val normalized = code.filter(Char::isDigit).take(6)
        if (normalized.length != 6) {
            wirelessAdbMessage = "请输入系统配对页显示的 6 位配对码"
            refreshPermissionHealth()
            return
        }
        wirelessAdbBusy = true
        wirelessAdbMessage = "正在发现本机配对服务"
        refreshPermissionHealth()
        scope.launch(Dispatchers.IO) {
            val secret = normalized.toCharArray()
            val result = io.github.mangi.nexo.agent.device.wirelessadb.WirelessAdbRuntime.pair(appContext, secret)
            val message = when (result) {
                io.github.mangi.nexo.agent.device.wirelessadb.WirelessAdbPairClient.PairResult.Paired -> "已配对并启用"
                io.github.mangi.nexo.agent.device.wirelessadb.WirelessAdbPairClient.PairResult.PairingServiceNotFound -> "未发现本机配对服务，请打开系统的无线调试配对码页面后重试"
                io.github.mangi.nexo.agent.device.wirelessadb.WirelessAdbPairClient.PairResult.InvalidCode -> "配对码格式无效"
                io.github.mangi.nexo.agent.device.wirelessadb.WirelessAdbPairClient.PairResult.Timeout -> "配对超时，请刷新系统配对码后重试"
                io.github.mangi.nexo.agent.device.wirelessadb.WirelessAdbPairClient.PairResult.TlsFailure -> "无线调试 TLS 配对失败，请确认系统配对页仍打开"
                io.github.mangi.nexo.agent.device.wirelessadb.WirelessAdbPairClient.PairResult.PairingRejected -> "系统拒绝了配对码，请刷新后重试"
                io.github.mangi.nexo.agent.device.wirelessadb.WirelessAdbPairClient.PairResult.ConnectionFailure -> "无法连接系统配对服务"
                io.github.mangi.nexo.agent.device.wirelessadb.WirelessAdbPairClient.PairResult.InvalidPort -> "系统配对服务端口无效"
                io.github.mangi.nexo.agent.device.wirelessadb.WirelessAdbPairClient.PairResult.UnsupportedIdentity -> "Android Keystore 无法创建无线调试身份"
                io.github.mangi.nexo.agent.device.wirelessadb.WirelessAdbPairClient.PairResult.LocalNetworkPermissionRequired -> "请先在系统权限中允许 Nexo 访问本地网络"
                io.github.mangi.nexo.agent.device.wirelessadb.WirelessAdbPairClient.PairResult.ProtocolFailure -> "无线调试配对协议响应无效"
            }
            withContext(Dispatchers.Main) {
                wirelessAdbBusy = false
                wirelessAdbMessage = message
                refreshPermissionHealth()
            }
        }
    }

    fun setWirelessAdbEnabled(enabled: Boolean) {
        scope.launch(Dispatchers.IO) {
            io.github.mangi.nexo.agent.device.wirelessadb.WirelessAdbRuntime.setEnabled(appContext, enabled)
            withContext(Dispatchers.Main) {
                wirelessAdbMessage = if (enabled) "无线 ADB 控制已启用" else "无线 ADB 控制已停用"
                refreshPermissionHealth()
            }
        }
    }

    fun checkWirelessAdb() {
        if (wirelessAdbBusy) return
        wirelessAdbBusy = true
        refreshPermissionHealth()
        scope.launch(Dispatchers.IO) {
            val result = io.github.mangi.nexo.agent.device.wirelessadb.WirelessAdbRuntime.checkConnection(appContext)
            val message = when (result) {
                io.github.mangi.nexo.agent.device.wirelessadb.WirelessAdbRuntime.ConnectionResult.Connected -> "无线调试连接正常"
                io.github.mangi.nexo.agent.device.wirelessadb.WirelessAdbRuntime.ConnectionResult.Revoked,
                io.github.mangi.nexo.agent.device.wirelessadb.WirelessAdbRuntime.ConnectionResult.Disabled -> "无线 ADB 控制未启用"
                io.github.mangi.nexo.agent.device.wirelessadb.WirelessAdbRuntime.ConnectionResult.NotPaired -> "尚未配对本机"
                io.github.mangi.nexo.agent.device.wirelessadb.WirelessAdbRuntime.ConnectionResult.IdentityUnavailable -> "配对身份不可用，请重新配对"
                io.github.mangi.nexo.agent.device.wirelessadb.WirelessAdbRuntime.ConnectionResult.LocalNetworkPermissionRequired -> "无线调试需要本地网络权限，请先允许 Nexo 访问本地网络"
                io.github.mangi.nexo.agent.device.wirelessadb.WirelessAdbRuntime.ConnectionResult.NotDiscovered -> "未发现无线调试连接服务，请确认系统无线调试已开启"
                io.github.mangi.nexo.agent.device.wirelessadb.WirelessAdbRuntime.ConnectionResult.ConnectionFailed -> "无线调试连接失败，请确认系统授权仍有效"
            }
            withContext(Dispatchers.Main) {
                wirelessAdbBusy = false
                wirelessAdbMessage = message
                refreshPermissionHealth()
            }
        }
    }

    fun forgetWirelessAdb() {
        scope.launch(Dispatchers.IO) {
            val removed = io.github.mangi.nexo.agent.device.wirelessadb.WirelessAdbRuntime.forget(appContext)
            withContext(Dispatchers.Main) {
                wirelessAdbMessage = if (removed) "已移除本机配对身份" else "配对身份清理未完成，请重试"
                refreshPermissionHealth()
            }
        }
    }

    private fun wirelessAdbState(adb: WirelessAdbRuntime.ConnectionSnapshot): io.github.mangi.nexo.ui.model.WirelessAdbUi {
        return io.github.mangi.nexo.ui.model.WirelessAdbUi(
            paired = adb.paired,
            enabled = adb.enabled,
            connected = adb.connected,
            busy = wirelessAdbBusy,
            message = wirelessAdbMessage,
        )
    }

    fun setRootAccessibilityRecovery(enabled: Boolean) {
        scope.launch(Dispatchers.IO) {
            RootAccessibilityRecovery.setEnabled(appContext, enabled)
            withContext(Dispatchers.Main) { refreshPermissionHealth() }
        }
    }

    fun retryRootAccessibilityRecovery(): Boolean {
        return RootAccessibilityRecovery.retry(appContext)
    }

    fun setAgentPermissionMode(mode: AgentPermissionMode) {
        scope.launch(Dispatchers.IO) {
            AgentPermissionPolicy.setMode(mode)
        }
    }
}

/** Runtime permissions already represented by dedicated top-level capability items. */
internal val DEDUPED_RUNTIME_PERMISSIONS: Set<String> = setOf(
    Manifest.permission.RECORD_AUDIO,
    Manifest.permission.ACCESS_FINE_LOCATION,
    Manifest.permission.ACCESS_COARSE_LOCATION,
    Manifest.permission.READ_CALENDAR,
    Manifest.permission.WRITE_CALENDAR,
    Manifest.permission.POST_NOTIFICATIONS,
)

private fun PermissionStatusUi.sortPriority(): Int = when (this) {
    PermissionStatusUi.Missing -> 0
    PermissionStatusUi.Warning -> 1
    PermissionStatusUi.Disabled -> 2
    PermissionStatusUi.Available -> 3
}

internal fun List<PermissionHealthItemUi>.sortedByActionPriority(): List<PermissionHealthItemUi> =
    withIndex()
        .sortedWith(compareBy<IndexedValue<PermissionHealthItemUi>>({ it.value.status.sortPriority() }, { it.index }))
        .map { it.value }

private fun buildPermissionHealthState(
    context: Context, permissionMode: AgentPermissionMode, runtime: DeviceRuntimeSnapshot,
): PermissionHealthUiState {
    val backgroundRunningEnabled = isIgnoringBatteryOptimizations(context)
    val overlayEnabled = Settings.canDrawOverlays(context)
    val appListEnabled = hasAppListAccess(context)
    val microphoneEnabled = context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
    val rootEnabled = runtime.root.isGranted
    val notificationsEnabled = context.getSystemService(android.app.NotificationManager::class.java).areNotificationsEnabled()
    val calendarGranted = io.github.mangi.nexo.agent.device.CalendarPermissions.granted(context, true)
    val locationAccess = DeviceLocationProvider.accessState(context)
    val notificationHistoryEnabled = io.github.mangi.nexo.agent.device.AgentNotificationHistoryService.isEnabled(context)
    val usageAccessEnabled = io.github.mangi.nexo.agent.tool.AgentPersonalContextTools.hasUsageAccess(context)
    val exactAlarmGranted = NexoAndroidPermissionRegistry.isExactAlarmGranted(context)
    val writeSettingsGranted = NexoAndroidPermissionRegistry.isWriteSettingsGranted(context)
    val allFilesGranted = NexoAndroidPermissionRegistry.isAllFilesGranted()
    val recovery = RootAccessibilityRecovery.state.value
    val accessibilityItem = accessibilityPermissionHealthItem(context).let { raw ->
        raw.copy(
            summary = when (raw.status) {
                PermissionStatusUi.Warning -> "服务已断开"
                else -> ""
            },
            requiredForCore = true,
        )
    }
    val localNetworkItem = localNetworkPermissionHealthItem(context)?.copy(
        summary = "",
        requiredForCore = true,
    )
    val privilegedClient = NexoPrivilegedServerClient.default()
    val privilegedControl = buildPrivilegedControlUi(
        health = runtime.privilegedServer,
        activeTier = privilegedClient.activeTier(context),
        rootGranted = rootEnabled,
        rootRevoked = privilegedClient.isTierRevoked(PrivilegedTier.TIER_1_ROOT),
        wirelessAdbReady = runtime.wirelessAdb.paired && runtime.wirelessAdb.enabled,
        wirelessAdbRevoked = privilegedClient.isTierRevoked(PrivilegedTier.TIER_2_WIRELESS_ADB),
        accessibilityAvailable = accessibilityItem.status == PermissionStatusUi.Available,
    )

    val coreItems = listOfNotNull(
        PermissionHealthItemUi(
            id = "background",
            title = context.getString(R.string.state_background_running_permission_dde21b),
            summary = "",
            status = if (backgroundRunningEnabled) PermissionStatusUi.Available else PermissionStatusUi.Missing,
            primaryActionLabel = if (backgroundRunningEnabled) null else context.getString(R.string.state_ui_to_open_13ec17),
            requiredForCore = true,
        ),
        PermissionHealthItemUi(
            id = "overlay",
            title = context.getString(R.string.state_floating_window_permissions_076b77),
            summary = "",
            status = if (overlayEnabled) PermissionStatusUi.Available else PermissionStatusUi.Missing,
            primaryActionLabel = if (overlayEnabled) null else context.getString(R.string.state_ui_to_authorize_762ec4),
            requiredForCore = true,
        ),
        PermissionHealthItemUi(
            id = "notifications",
            title = context.getString(R.string.capability_notifications_title),
            summary = "",
            status = if (notificationsEnabled) PermissionStatusUi.Available else PermissionStatusUi.Disabled,
            primaryActionLabel = if (notificationsEnabled) null else context.getString(R.string.state_ui_to_open_13ec17),
            requiredForCore = true,
        ),
        PermissionHealthItemUi(
            id = "exact_alarm",
            title = "精确闹钟",
            summary = "",
            status = if (exactAlarmGranted) PermissionStatusUi.Available else PermissionStatusUi.Missing,
            primaryActionLabel = if (exactAlarmGranted) null else context.getString(R.string.state_ui_to_open_13ec17),
            requiredForCore = true,
        ),
        accessibilityItem,
        localNetworkItem,
    ).sortedByActionPriority()

    val commonCapabilityItems = listOf(
        PermissionHealthItemUi(
            id = "microphone",
            title = context.getString(R.string.compat_microphone_title),
            summary = "",
            status = if (microphoneEnabled) PermissionStatusUi.Available else PermissionStatusUi.Missing,
            primaryActionLabel = if (microphoneEnabled) null else context.getString(R.string.state_ui_to_authorize_762ec4),
            requiredForCore = false,
        ),
        PermissionHealthItemUi(
            id = "location",
            title = context.getString(R.string.state_location_permissions_b53f9c),
            summary = when (locationAccess) {
                DeviceLocationProvider.AccessState.FOREGROUND_ONLY -> "仅前台可用"
                DeviceLocationProvider.AccessState.DISABLED -> "定位服务未开"
                else -> ""
            },
            status = when (locationAccess) {
                DeviceLocationProvider.AccessState.DENIED -> PermissionStatusUi.Missing
                DeviceLocationProvider.AccessState.FOREGROUND_ONLY -> PermissionStatusUi.Warning
                DeviceLocationProvider.AccessState.DISABLED -> PermissionStatusUi.Disabled
                DeviceLocationProvider.AccessState.AVAILABLE -> PermissionStatusUi.Available
            },
            primaryActionLabel = when (locationAccess) {
                DeviceLocationProvider.AccessState.DENIED -> context.getString(R.string.state_ui_to_authorize_762ec4)
                DeviceLocationProvider.AccessState.FOREGROUND_ONLY -> context.getString(R.string.state_ui_go_to_settings_1f2998)
                DeviceLocationProvider.AccessState.DISABLED -> context.getString(R.string.state_ui_to_open_13ec17)
                DeviceLocationProvider.AccessState.AVAILABLE -> null
            },
            requiredForCore = false,
        ),
        PermissionHealthItemUi(
            id = "calendar",
            title = "日历访问",
            summary = "",
            status = if (calendarGranted) PermissionStatusUi.Available else PermissionStatusUi.Missing,
            primaryActionLabel = if (calendarGranted) null else "授权",
            requiredForCore = false,
        ),
        PermissionHealthItemUi(
            id = "all_files",
            title = "所有文件访问",
            summary = "",
            status = if (allFilesGranted) PermissionStatusUi.Available else PermissionStatusUi.Missing,
            primaryActionLabel = if (allFilesGranted) null else "设置",
            requiredForCore = false,
        ),
        PermissionHealthItemUi(
            id = "usage_access",
            title = context.getString(R.string.state_usage_access_20f1f8),
            summary = "",
            status = if (usageAccessEnabled) PermissionStatusUi.Available else PermissionStatusUi.Missing,
            primaryActionLabel = if (usageAccessEnabled) null else context.getString(R.string.state_ui_to_authorize_762ec4),
            requiredForCore = false,
        ),
        PermissionHealthItemUi(
            id = "notification_history",
            title = context.getString(R.string.state_notice_of_use_rights_1ae29a),
            summary = "",
            status = if (notificationHistoryEnabled) PermissionStatusUi.Available else PermissionStatusUi.Missing,
            primaryActionLabel = if (notificationHistoryEnabled) null else context.getString(R.string.state_ui_to_authorize_762ec4),
            requiredForCore = false,
        ),
        PermissionHealthItemUi(
            id = "app_list",
            title = context.getString(R.string.state_application_list_reading_135f16),
            summary = "",
            status = if (appListEnabled) PermissionStatusUi.Available else PermissionStatusUi.Missing,
            primaryActionLabel = if (appListEnabled) null else context.getString(R.string.state_ui_to_open_13ec17),
            requiredForCore = false,
        ),
        notificationPolicyPermissionHealthItem(
            context.getSystemService(android.app.NotificationManager::class.java)
                ?.isNotificationPolicyAccessGranted == true,
        ),
        PermissionHealthItemUi(
            id = "write_settings",
            title = "修改系统设置",
            summary = "",
            status = if (writeSettingsGranted) PermissionStatusUi.Available else PermissionStatusUi.Missing,
            primaryActionLabel = if (writeSettingsGranted) null else "设置",
            requiredForCore = false,
        ),
    ).sortedByActionPriority()

    val advancedRuntimeItems = NexoAndroidPermissionRegistry.individualRuntimeSpecs
        .filterNot { it.permission in DEDUPED_RUNTIME_PERMISSIONS }
        .map { spec ->
            val granted = NexoAndroidPermissionRegistry.isGranted(context, spec.permission)
            PermissionHealthItemUi(
                id = "${NexoAndroidPermissionRegistry.INDIVIDUAL_PERMISSION_PREFIX}${spec.permission}",
                title = spec.title,
                summary = "",
                status = if (granted) PermissionStatusUi.Available else PermissionStatusUi.Missing,
                primaryActionLabel = if (granted) null else "授权",
                requiredForCore = false,
            )
        }
        .sortedByActionPriority()

    return PermissionHealthUiState(
        agentPermissionMode = permissionMode,
        privilegedControl = privilegedControl,
        rootAccessibilityRecovery = RootAccessibilityRecoveryUi(
            enabled = recovery.enabled,
            canToggle = rootEnabled || recovery.enabled,
            canRetry = recovery.enabled && rootEnabled && recovery.status in setOf(
                RootAccessibilityRecoveryStatus.FAILED, RootAccessibilityRecoveryStatus.EXHAUSTED,
                RootAccessibilityRecoveryStatus.WAITING,
            ),
            summary = context.getString(when {
                !rootEnabled -> R.string.recovery_root_required
                else -> when (recovery.status) {
                    RootAccessibilityRecoveryStatus.OFF -> R.string.recovery_summary_off
                    RootAccessibilityRecoveryStatus.READY -> R.string.recovery_summary_ready
                    RootAccessibilityRecoveryStatus.ROOT_REQUIRED -> R.string.recovery_root_required
                    RootAccessibilityRecoveryStatus.NOT_CONFIGURED -> R.string.recovery_not_configured
                    RootAccessibilityRecoveryStatus.MANUAL_REQUIRED -> R.string.recovery_manual_required
                    RootAccessibilityRecoveryStatus.RECOVERING -> R.string.recovery_in_progress
                    RootAccessibilityRecoveryStatus.WAITING -> R.string.recovery_waiting
                    RootAccessibilityRecoveryStatus.EXHAUSTED -> R.string.recovery_exhausted
                    RootAccessibilityRecoveryStatus.UNCONFIRMED -> R.string.recovery_unconfirmed
                    RootAccessibilityRecoveryStatus.SAVE_FAILED -> R.string.recovery_save_failed
                    RootAccessibilityRecoveryStatus.FAILED -> R.string.recovery_failed
                }
            }),
        ),
        runtime = DeviceRuntimeUi(
            androidVersion = context.getString(R.string.compat_os_version, runtime.androidRelease, runtime.sdkInt),
            device = "${runtime.manufacturer} · ${runtime.model}",
            systemBuild = context.getString(R.string.compat_system_build, runtime.systemBuild),
            mode = context.getString(
                if (rootEnabled) R.string.compat_mode_root else R.string.compat_mode_standard,
                runtime.targetSdkInt,
            ),
        ),
        items = coreItems + commonCapabilityItems + advancedRuntimeItems,
    )
}

internal fun buildPrivilegedControlUi(
    health: PrivilegedServerHealth,
    activeTier: PrivilegedTier,
    rootGranted: Boolean,
    rootRevoked: Boolean,
    wirelessAdbReady: Boolean,
    wirelessAdbRevoked: Boolean,
    accessibilityAvailable: Boolean,
): PrivilegedControlUi = PrivilegedControlUi(
    activeTier = activeTier,
    serverState = health.state,
    serverTier = health.tier,
    lastError = health.lastError,
    rootGranted = rootGranted,
    rootRevoked = rootRevoked || health.isTierRevoked(PrivilegedTier.TIER_1_ROOT),
    wirelessAdbReady = wirelessAdbReady,
    wirelessAdbRevoked = wirelessAdbRevoked || health.isTierRevoked(PrivilegedTier.TIER_2_WIRELESS_ADB),
    accessibilityAvailable = accessibilityAvailable,
    uid = health.uid,
    pid = health.pid,
    transport = health.transport,
)

internal fun notificationPolicyPermissionHealthItem(granted: Boolean) = PermissionHealthItemUi(
    id = "notification_policy",
    title = "勿扰访问",
    summary = "",
    status = if (granted) PermissionStatusUi.Available else PermissionStatusUi.Missing,
    primaryActionLabel = if (granted) null else "设置",
    requiredForCore = false,
)

private fun isIgnoringBatteryOptimizations(context: Context): Boolean {
    val powerManager = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
    return powerManager?.isIgnoringBatteryOptimizations(context.packageName) ?: false
}

private fun hasAppListAccess(context: Context): Boolean {
    return try {
        val pm = context.packageManager
        val packages = pm.getInstalledPackages(0)
        packages.size > 10
    } catch (e: Exception) {
        false
    }
}
