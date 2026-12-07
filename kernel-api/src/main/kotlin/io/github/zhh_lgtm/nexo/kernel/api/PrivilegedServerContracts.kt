package io.github.zhh_lgtm.nexo.kernel.api

/**
 * Unified 3-tier device privilege ladder for Nexo:
 * - [TIER_1_ROOT]: Full root (`uid=0`) persistent `app_process` server (100% capabilities).
 * - [TIER_2_WIRELESS_ADB]: Wireless ADB (`uid=2000`) persistent `app_process` server (~80% capabilities).
 * - [TIER_3_ACCESSIBILITY]: Rootless Android Accessibility Service fallback.
 */
enum class PrivilegedTier(
    val uid: Int,
    val wireName: String,
    val privilegeLabel: String,
) {
    TIER_1_ROOT(
        uid = 0,
        wireName = "tier1_root",
        privilegeLabel = "Root (uid=0)",
    ),
    TIER_2_WIRELESS_ADB(
        uid = 2000,
        wireName = "tier2_wireless_adb",
        privilegeLabel = "Wireless ADB (uid=2000)",
    ),
    TIER_3_ACCESSIBILITY(
        uid = -1,
        wireName = "tier3_accessibility",
        privilegeLabel = "Accessibility (rootless)",
    ),
    ;

    val isPrivilegedDaemonCapable: Boolean
        get() = this == TIER_1_ROOT || this == TIER_2_WIRELESS_ADB

    fun capabilities(): Set<PrivilegedCapability> = capabilitiesFor(this)

    companion object {
        fun fromUid(uid: Int): PrivilegedTier? = when (uid) {
            0 -> TIER_1_ROOT
            2000 -> TIER_2_WIRELESS_ADB
            else -> null
        }

        fun fromWireName(wireName: String): PrivilegedTier? =
            entries.firstOrNull { it.wireName.equals(wireName.trim(), ignoreCase = true) }
    }
}

/**
 * Capabilities provided by `NexoPrivilegedServer`.
 *
 * Tier 1 (`uid=0`) enables 100% of capabilities.
 * Tier 2 (`uid=2000`) enables 80% — omitting [CHROOT_LINUX], [SYSTEM_KEEP_ALIVE], and [VIRTUAL_DISPLAY_HOST].
 * Tier 3 (Accessibility only) has no daemon-backed privileged capabilities.
 */
enum class PrivilegedCapability {
    FAST_SCREENSHOT_MEMORY,
    INPUT_INJECTION,
    SECURE_INPUT_BYPASS,
    ACTIVITY_TASK_QUERY,
    TASK_MOVE_DISPLAY,
    VIRTUAL_DISPLAY_HOST,
    PACKAGE_GRANT_PERMISSION,
    PACKAGE_INSTALL_SILENT,
    PACKAGE_QUERY_ALL,
    EXEC_SHELL,
    CHROOT_LINUX,
    SYSTEM_KEEP_ALIVE,
}

private val TIER_1_CAPABILITIES: Set<PrivilegedCapability> = PrivilegedCapability.entries.toSet()

private val TIER_2_EXCLUDED_CAPABILITIES: Set<PrivilegedCapability> = setOf(
    PrivilegedCapability.CHROOT_LINUX,
    PrivilegedCapability.SYSTEM_KEEP_ALIVE,
    PrivilegedCapability.VIRTUAL_DISPLAY_HOST,
)

private val TIER_2_CAPABILITIES: Set<PrivilegedCapability> =
    TIER_1_CAPABILITIES - TIER_2_EXCLUDED_CAPABILITIES

fun capabilitiesFor(tier: PrivilegedTier): Set<PrivilegedCapability> = when (tier) {
    PrivilegedTier.TIER_1_ROOT -> TIER_1_CAPABILITIES
    PrivilegedTier.TIER_2_WIRELESS_ADB -> TIER_2_CAPABILITIES
    PrivilegedTier.TIER_3_ACCESSIBILITY -> emptySet()
}

/**
 * RPC operations served by `NexoPrivilegedServerMain` over length-prefixed JSON framing.
 */
enum class PrivilegedRpcOp(
    val wireName: String,
    val requiredCapability: PrivilegedCapability? = null,
) {
    PING("ping", null),
    HEARTBEAT("heartbeat", null),
    REVOKE("revoke", null),
    SCREENSHOT("screenshot", PrivilegedCapability.FAST_SCREENSHOT_MEMORY),
    INPUT_TAP("input_tap", PrivilegedCapability.INPUT_INJECTION),
    INPUT_LONG_PRESS("input_long_press", PrivilegedCapability.INPUT_INJECTION),
    INPUT_SWIPE("input_swipe", PrivilegedCapability.INPUT_INJECTION),
    INPUT_KEY("input_key", PrivilegedCapability.INPUT_INJECTION),
    INPUT_TEXT("input_text", PrivilegedCapability.SECURE_INPUT_BYPASS),
    QUERY_TOP_ACTIVITY("query_top_activity", PrivilegedCapability.ACTIVITY_TASK_QUERY),
    QUERY_TASKS("query_tasks", PrivilegedCapability.ACTIVITY_TASK_QUERY),
    MOVE_TASK_TO_DISPLAY("move_task_to_display", PrivilegedCapability.TASK_MOVE_DISPLAY),
    PACKAGE_GRANT_PERMISSION("package_grant_permission", PrivilegedCapability.PACKAGE_GRANT_PERMISSION),
    PACKAGE_INSTALL("package_install", PrivilegedCapability.PACKAGE_INSTALL_SILENT),
    PACKAGE_QUERY("package_query", PrivilegedCapability.PACKAGE_QUERY_ALL),
    EXEC_SHELL("exec_shell", PrivilegedCapability.EXEC_SHELL),
    ;

    companion object {
        fun fromWireName(wireName: String): PrivilegedRpcOp? =
            entries.firstOrNull { it.wireName.equals(wireName.trim(), ignoreCase = true) }
    }
}

data class PrivilegedRpcRequest(
    val requestId: String,
    val op: PrivilegedRpcOp,
    val token: String,
    val params: Map<String, String> = emptyMap(),
    val timeoutMs: Long = DEFAULT_TIMEOUT_MS,
) {
    init {
        require(requestId.isNotBlank()) { "requestId must not be blank" }
        require(timeoutMs > 0L) { "timeoutMs must be positive" }
    }

    companion object {
        const val DEFAULT_TIMEOUT_MS: Long = 10_000L
    }
}

data class PrivilegedRpcResponse(
    val requestId: String,
    val ok: Boolean,
    val code: String = "",
    val message: String = "",
    val payload: Map<String, String> = emptyMap(),
    val binaryBase64: String? = null,
    val uid: Int = -1,
    val latencyMs: Long = 0L,
    val outcomeUnknown: Boolean = false,
)

enum class PrivilegedServerState {
    STOPPED,
    STARTING,
    CONNECTED,
    DEGRADED_SHELL_FALLBACK,
    REVOKED,
    FAILED,
}

data class PrivilegedServerHealth(
    val state: PrivilegedServerState = PrivilegedServerState.STOPPED,
    val tier: PrivilegedTier = PrivilegedTier.TIER_3_ACCESSIBILITY,
    val uid: Int = -1,
    val pid: Int = -1,
    val transport: String = "",
    val capabilities: Set<PrivilegedCapability> = emptySet(),
    val connectedSinceMs: Long = 0L,
    val lastHeartbeatMs: Long = 0L,
    val lastError: String = "",
    val launchCount: Int = 0,
    val revokedTiers: Set<PrivilegedTier> = emptySet(),
) {
    val isConnected: Boolean
        get() = state == PrivilegedServerState.CONNECTED

    val isAvailableForRpc: Boolean
        get() = isConnected && tier.isPrivilegedDaemonCapable

    fun isTierRevoked(target: PrivilegedTier): Boolean = target in revokedTiers
}

/**
 * Pluggable transport seam for pure-JVM testing and socket-backed clients.
 */
interface PrivilegedRpcTransport : AutoCloseable {
    val transportName: String
    val isOpen: Boolean
    fun send(request: PrivilegedRpcRequest): PrivilegedRpcResponse
    override fun close()
}

/**
 * Task descriptor returned by [PrivilegedVirtualDisplayOps.queryTasks].
 */
data class PrivilegedTaskInfo(
    val taskId: Int,
    val displayId: Int,
    val packageName: String,
    val topActivity: String = "",
    val visible: Boolean = true,
)

/**
 * Result contract shared between Stage 4A privileged server ops and Stage 4B virtual display host.
 */
data class PrivilegedOpResult(
    val ok: Boolean,
    val code: String = "",
    val message: String = "",
    val outcomeUnknown: Boolean = false,
    val executor: String = "",
    val extra: Map<String, String> = emptyMap(),
)

/**
 * Cross-module seam consumed by VirtualDisplay / Hook subsystems to inject input,
 * capture displays, query tasks, and move tasks across displays without coupling
 * directly to socket or shell transport details.
 */
interface PrivilegedVirtualDisplayOps {
    fun activeTier(): PrivilegedTier
    fun isServerConnected(): Boolean
    fun injectTap(displayId: Int, x: Int, y: Int): PrivilegedOpResult
    fun injectLongPress(displayId: Int, x: Int, y: Int, durationMs: Int): PrivilegedOpResult
    fun injectSwipe(displayId: Int, x1: Int, y1: Int, x2: Int, y2: Int, durationMs: Int): PrivilegedOpResult
    fun injectKey(displayId: Int, keyCode: Int, metaState: Int = 0): PrivilegedOpResult
    fun injectText(displayId: Int, text: String): PrivilegedOpResult
    fun captureDisplayPng(displayId: Int): ByteArray?
    fun queryTopPackageOnDisplay(displayId: Int): String?
    fun queryTasks(displayId: Int? = null): List<PrivilegedTaskInfo>
    fun moveRootTaskToDisplay(taskId: Int, targetDisplayId: Int): PrivilegedOpResult
    fun movePackageTaskToDisplay(sourceDisplayId: Int, packageName: String, targetDisplayId: Int): PrivilegedOpResult
}
