package io.github.mangi.nexo.agent.plugin2

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

internal data class MiniAppPermissionState(
    val capability: String,
    val label: String,
    val description: String,
    val declared: Boolean,
    val granted: Boolean,
    val requiresExplicitConsent: Boolean,
)

/**
 * Granular per-app permission store backed by SharedPreferences.
 * - Default safe capabilities (`storage`, `files.private`, `notify`) are auto-allowed when declared,
 *   yet can still be revoked at any time with immediate enforcement.
 * - Elevated capabilities (`models.generate`, `tools.invoke`, `files.export`, `files.import`) stay
 *   denied until explicitly granted by the user.
 * - Host privileges (`root`, `shell`, `adb`, `accessibility`, `device_control`) can NEVER be granted.
 */
internal class MiniAppPermissionStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("nexo_miniapp_permissions", Context.MODE_PRIVATE)
    private val _revision = MutableStateFlow(0L)
    private val grantVersions = mutableMapOf<String, Long>()
    val revisionFlow: StateFlow<Long> = _revision.asStateFlow()

    fun isDeclared(record: Plugin2Record, capability: String): Boolean {
        val mini = record.manifest.miniApp
        if (mini != null) return capability in mini.permissions
        return capability in MiniAppPermissions.DEFAULT_GRANTED
    }

    fun isGranted(record: Plugin2Record, capability: String): Boolean {
        if (capability in MiniAppPermissions.FORBIDDEN_HOST_PRIVILEGES) return false
        if (capability !in MiniAppPermissions.ALL) return false
        if (!isDeclared(record, capability)) return false
        val key = prefKey(record.id, capability)
        return if (prefs.contains(key)) {
            prefs.getBoolean(key, false)
        } else {
            capability in MiniAppPermissions.DEFAULT_GRANTED
        }
    }

    @Synchronized
    fun grantVersion(pluginId: String, capability: String): Long =
        grantVersions[prefKey(pluginId, capability)] ?: 0L

    @Synchronized
    fun grantedVersion(record: Plugin2Record, capability: String): Long? =
        if (isGranted(record, capability)) grantVersion(record.id, capability) else null

    @Synchronized
    fun grantVersions(pluginId: String, capabilities: Collection<String>): Map<String, Long> =
        capabilities.associateWith { grantVersion(pluginId, it) }

    @Synchronized
    fun approveMediaRequest(record: Plugin2Record, expected: Map<String, Long>): Map<String, Long>? {
        val media = Plugin2PageMediaCapability.entries.map { it.capability }
        if (expected.isEmpty() || expected.any { (cap, version) ->
                cap !in media || !isDeclared(record, cap) || grantVersion(record.id, cap) != version
            }) return null
        expected.keys.forEach { setGrant(record.id, it, true) }
        return grantVersions(record.id, expected.keys)
    }

    @Synchronized
    fun useCurrentGrants(record: Plugin2Record, expected: Map<String, Long>, use: () -> Unit): Boolean {
        if (expected.isEmpty() || expected.any { (cap, version) -> grantedVersion(record, cap) != version }) return false
        use()
        return true
    }

    @Synchronized
    fun setGrant(pluginId: String, capability: String, granted: Boolean) {
        if (capability in MiniAppPermissions.FORBIDDEN_HOST_PRIVILEGES) return
        require(capability in MiniAppPermissions.ALL) { "未知权限：$capability" }
        val key = prefKey(pluginId, capability)
        val previous = prefs.getBoolean(key, capability in MiniAppPermissions.DEFAULT_GRANTED)
        prefs.edit().putBoolean(key, granted).apply()
        if (previous != granted) grantVersions[key] = (grantVersions[key] ?: 0L) + 1L
        _revision.update { it + 1 }
    }

    fun listStates(record: Plugin2Record): List<MiniAppPermissionState> {
        val declaredPerms = record.manifest.miniApp?.permissions
            ?: listOf(MiniAppPermissions.STORAGE, MiniAppPermissions.FILES_PRIVATE, MiniAppPermissions.NOTIFY)
        return declaredPerms.distinct().mapNotNull { cap ->
            if (cap !in MiniAppPermissions.ALL) return@mapNotNull null
            MiniAppPermissionState(
                capability = cap,
                label = MiniAppPermissions.labelFor(cap),
                description = descriptionFor(cap),
                declared = true,
                granted = isGranted(record, cap),
                requiresExplicitConsent = cap in MiniAppPermissions.EXPLICIT_CONSENT_REQUIRED,
            )
        }
    }

    @Synchronized
    fun clearForApp(pluginId: String) {
        val prefix = "grant:$pluginId:"
        val editor = prefs.edit()
        var removed = false
        prefs.all.keys.forEach { k ->
            if (k.startsWith(prefix)) {
                editor.remove(k)
                grantVersions[k] = (grantVersions[k] ?: 0L) + 1L
                removed = true
            }
        }
        if (removed) {
            editor.apply()
            _revision.update { it + 1 }
        }
    }

    private fun prefKey(pluginId: String, capability: String) = "grant:$pluginId:$capability"

    private fun descriptionFor(capability: String): String = when (capability) {
        MiniAppPermissions.STORAGE -> "在应用独立隔离的 SQLite 与键值存储中保存业务数据"
        MiniAppPermissions.FILES_PRIVATE -> "读写仅当前应用可见的私有数据目录文件"
        MiniAppPermissions.FILES_EXPORT -> "通过系统文件选择器主动导出文档或数据"
        MiniAppPermissions.FILES_IMPORT -> "通过系统文件选择器由用户选取文件导入应用"
        MiniAppPermissions.MODELS_GENERATE -> "请求宿主当前已配置的文本大模型生成分析或内容"
        MiniAppPermissions.TOOLS_INVOKE -> "调用经过授权的安全扩展工具，不包含系统 Root 或底层控制"
        MiniAppPermissions.NOTIFY -> "向用户展示应用内操作状态提示"
        MiniAppPermissions.MICROPHONE -> "允许插件页面通过 WebView 采集麦克风实时音频输入"
        MiniAppPermissions.CAMERA -> "允许插件页面通过 WebView 使用摄像头图像采集"
        else -> ""
    }
}
