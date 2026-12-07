package io.github.zhh_lgtm.nexo.kernel.api

/**
 * Closed official registry of built-in LSPosed hook modules.
 *
 * Security red line: Nexo ONLY ships and activates officially verified built-in hook modules.
 * Dynamic or third-party untrusted hook loading is intentionally forbidden.
 */
enum class HookModuleId(
    val wireId: String,
    val targetPackages: Set<String>,
    val minSdk: Int,
    val defaultEnabled: Boolean,
    val isSystemServer: Boolean,
) {
    BREENO_TAKEOVER(
        wireId = "breeno_takeover",
        targetPackages = setOf("com.heytap.speechassist"),
        minSdk = 33,
        defaultEnabled = true,
        isSystemServer = false,
    ),
    XIAOAI_TAKEOVER(
        wireId = "xiaoai_takeover",
        targetPackages = setOf("com.miui.voiceassist"),
        minSdk = 33,
        defaultEnabled = true,
        isSystemServer = false,
    ),
    ACCESSIBILITY_KEEP_ALIVE(
        wireId = "accessibility_keep_alive",
        targetPackages = setOf("android"),
        minSdk = 34,
        defaultEnabled = false,
        isSystemServer = true,
    ),
    VIRTUAL_DISPLAY_UNLOCK(
        wireId = "virtual_display_unlock",
        targetPackages = setOf("android"),
        minSdk = 34,
        defaultEnabled = true,
        isSystemServer = true,
    ),
    COLOROS_BREENO_MEMORY_SYNC(
        wireId = "coloros_breeno_memory_sync",
        targetPackages = setOf("com.oplus.aimemory"),
        minSdk = 33,
        defaultEnabled = true,
        isSystemServer = false,
    ),
    ALLOW_SCREENSHOT_FLAG_SECURE(
        wireId = "allow_screenshot_flag_secure",
        targetPackages = setOf("android"),
        minSdk = 33,
        defaultEnabled = false,
        isSystemServer = true,
    ),
    ;

    val enabledPrefKey: String
        get() = "hook_module_${wireId}_enabled"

    val resetGenerationPrefKey: String
        get() = "hook_module_${wireId}_reset_gen"

    companion object {
        fun fromWireId(wireId: String?): HookModuleId? {
            val normalized = wireId?.trim().orEmpty()
            if (normalized.isEmpty()) return null
            return entries.firstOrNull { it.wireId.equals(normalized, ignoreCase = true) }
        }
    }
}

data class HookModuleDescriptor(
    val id: HookModuleId,
    val titleZh: String,
    val summaryZh: String,
    val scopeHintZh: String,
    val targetPackages: Set<String>,
    val minSdk: Int,
    val defaultEnabled: Boolean,
    val isSystemServer: Boolean,
    val highRisk: Boolean = false,
)

/**
 * Immutable closed catalog of the 6 official built-in Hook modules.
 * Exposes read-only lookup only; no dynamic module registration exists.
 */
object OfficialHookModuleRegistry {
    const val SYSTEM_SCOPE_ANDROID = "android"
    const val SYSTEM_SCOPE_ALIAS = "system"

    val modules: List<HookModuleDescriptor> = listOf(
        HookModuleDescriptor(
            id = HookModuleId.BREENO_TAKEOVER,
            titleZh = "小布接管",
            summaryZh = "将 ColorOS 小布请求经超薄转发壳交由 Nexo Runtime 处理",
            scopeHintZh = "作用域：com.heytap.speechassist",
            targetPackages = HookModuleId.BREENO_TAKEOVER.targetPackages,
            minSdk = HookModuleId.BREENO_TAKEOVER.minSdk,
            defaultEnabled = HookModuleId.BREENO_TAKEOVER.defaultEnabled,
            isSystemServer = false,
        ),
        HookModuleDescriptor(
            id = HookModuleId.XIAOAI_TAKEOVER,
            titleZh = "小爱接管",
            summaryZh = "将小米小爱请求与流式回复转发至 Nexo Runtime",
            scopeHintZh = "作用域：com.miui.voiceassist",
            targetPackages = HookModuleId.XIAOAI_TAKEOVER.targetPackages,
            minSdk = HookModuleId.XIAOAI_TAKEOVER.minSdk,
            defaultEnabled = HookModuleId.XIAOAI_TAKEOVER.defaultEnabled,
            isSystemServer = false,
        ),
        HookModuleDescriptor(
            id = HookModuleId.ACCESSIBILITY_KEEP_ALIVE,
            titleZh = "无障碍防杀保活",
            summaryZh = "在系统框架中守护 Nexo 无障碍服务不被静默关闭",
            scopeHintZh = "作用域：系统框架 (android)",
            targetPackages = HookModuleId.ACCESSIBILITY_KEEP_ALIVE.targetPackages,
            minSdk = HookModuleId.ACCESSIBILITY_KEEP_ALIVE.minSdk,
            defaultEnabled = HookModuleId.ACCESSIBILITY_KEEP_ALIVE.defaultEnabled,
            isSystemServer = true,
        ),
        HookModuleDescriptor(
            id = HookModuleId.VIRTUAL_DISPLAY_UNLOCK,
            titleZh = "虚拟屏系统解限",
            summaryZh = "解除虚拟副屏后台启动与交互窗口焦点限制",
            scopeHintZh = "作用域：系统框架 (android)",
            targetPackages = HookModuleId.VIRTUAL_DISPLAY_UNLOCK.targetPackages,
            minSdk = HookModuleId.VIRTUAL_DISPLAY_UNLOCK.minSdk,
            defaultEnabled = HookModuleId.VIRTUAL_DISPLAY_UNLOCK.defaultEnabled,
            isSystemServer = true,
        ),
        HookModuleDescriptor(
            id = HookModuleId.COLOROS_BREENO_MEMORY_SYNC,
            titleZh = "ColorOS 小布记忆同步源",
            summaryZh = "桥接 ColorOS AI 记忆库供 Nexo 低频增量同步",
            scopeHintZh = "作用域：com.oplus.aimemory",
            targetPackages = HookModuleId.COLOROS_BREENO_MEMORY_SYNC.targetPackages,
            minSdk = HookModuleId.COLOROS_BREENO_MEMORY_SYNC.minSdk,
            defaultEnabled = HookModuleId.COLOROS_BREENO_MEMORY_SYNC.defaultEnabled,
            isSystemServer = false,
        ),
        HookModuleDescriptor(
            id = HookModuleId.ALLOW_SCREENSHOT_FLAG_SECURE,
            titleZh = "允许应用截图 / 绕过 FLAG_SECURE",
            summaryZh = "按需放行受保护窗口截图与录屏，关闭即刻恢复原策略",
            scopeHintZh = "作用域：系统框架 (android)",
            targetPackages = HookModuleId.ALLOW_SCREENSHOT_FLAG_SECURE.targetPackages,
            minSdk = HookModuleId.ALLOW_SCREENSHOT_FLAG_SECURE.minSdk,
            defaultEnabled = HookModuleId.ALLOW_SCREENSHOT_FLAG_SECURE.defaultEnabled,
            isSystemServer = true,
            highRisk = true,
        ),
    )

    private val byId: Map<HookModuleId, HookModuleDescriptor> = modules.associateBy { it.id }

    private val officialPackages: Set<String> = modules
        .flatMap { it.targetPackages }
        .map(::normalizeScopePackage)
        .toSet()

    fun descriptor(id: HookModuleId): HookModuleDescriptor = byId.getValue(id)

    fun findByWireId(wireId: String?): HookModuleDescriptor? =
        HookModuleId.fromWireId(wireId)?.let(::descriptor)

    fun normalizeScopePackage(packageName: String): String {
        val base = packageName.trim().substringBefore(':')
        return when (base) {
            SYSTEM_SCOPE_ALIAS, "system_server" -> SYSTEM_SCOPE_ANDROID
            else -> base
        }
    }

    fun isOfficialTargetPackage(packageName: String?): Boolean {
        val trimmed = packageName?.trim().orEmpty()
        if (trimmed.isEmpty()) return false
        return normalizeScopePackage(trimmed) in officialPackages
    }
}

enum class HookModuleHealthStatus(val badgeLabelZh: String) {
    ACTIVE_INJECTED("已注入生效"),
    NEEDS_TARGET_RESTART("需重启目标App"),
    FRAMEWORK_NOT_CONNECTED("未接入 LSPosed"),
    SCOPE_NOT_ENABLED("作用域未勾选"),
    SYSTEM_INCOMPATIBLE("当前系统不兼容"),
    CIRCUIT_OPEN("已熔断停用"),
}

enum class HookTargetRunState {
    UP_TO_DATE,
    STALE,
    RELOADING,
    FAILED,
}

data class HookRunningTargetSnapshot(
    val packageName: String,
    val processName: String = packageName,
    val pid: Int = 0,
    val state: HookTargetRunState = HookTargetRunState.UP_TO_DATE,
    val loadedVersionCode: Long = 0L,
)

data class HookModuleTelemetry(
    val moduleId: HookModuleId,
    val installedCount: Int = 0,
    val missingCount: Int = 0,
    val failedCount: Int = 0,
    val skippedCount: Int = 0,
    val circuitOpen: Boolean = false,
    val consecutiveFailures: Int = 0,
    val lastErrorType: String = "",
    val processName: String = "",
    val pid: Int = 0,
    val resetGeneration: Long = 0L,
    val updatedAtMs: Long = 0L,
    val installIncompatible: Boolean = false,
    val incompatibleDetail: String = "",
)

data class HookModuleHealthInput(
    val descriptor: HookModuleDescriptor,
    val sdkInt: Int,
    val targetInstalled: Boolean,
    val frameworkConnected: Boolean,
    val enabledScopes: Set<String> = emptySet(),
    val runningTargets: List<HookRunningTargetSnapshot> = emptyList(),
    val telemetry: HookModuleTelemetry? = null,
    val currentResetGeneration: Long = 0L,
    val currentModuleVersionCode: Long = 0L,
)

data class HookModuleHealthEvaluation(
    val status: HookModuleHealthStatus,
    val detail: String = "",
)

/**
 * Pure deterministic 10-step evaluator computing live module health from
 * device SDK, installed packages, LSPosed scope/running targets, and telemetry.
 */
object HookModuleHealthEvaluator {
    fun evaluate(input: HookModuleHealthInput): HookModuleHealthEvaluation {
        val descriptor = input.descriptor
        val telemetry = input.telemetry

        // 1. Android SDK lower bound.
        if (input.sdkInt < descriptor.minSdk) {
            return HookModuleHealthEvaluation(
                status = HookModuleHealthStatus.SYSTEM_INCOMPATIBLE,
                detail = "需要 Android API ${descriptor.minSdk}+（当前 API ${input.sdkInt}）",
            )
        }

        // 2. Non-system target package must be installed on this ROM.
        if (!descriptor.isSystemServer && !input.targetInstalled) {
            return HookModuleHealthEvaluation(
                status = HookModuleHealthStatus.SYSTEM_INCOMPATIBLE,
                detail = "当前系统未安装目标应用",
            )
        }

        // 3. Auto circuit breaker takes priority until UI advances resetGeneration.
        if (telemetry != null &&
            telemetry.circuitOpen &&
            telemetry.resetGeneration >= input.currentResetGeneration
        ) {
            val err = telemetry.lastErrorType.ifBlank { "HookError" }
            return HookModuleHealthEvaluation(
                status = HookModuleHealthStatus.CIRCUIT_OPEN,
                detail = "连续异常触发熔断（$err），点击重置可恢复",
            )
        }

        // 4. Target hook points missing / incompatible at install time.
        if (telemetry != null && isInstallIncompatible(telemetry)) {
            val reason = telemetry.incompatibleDetail.ifBlank {
                "Hook 目标签名不匹配（missing=${telemetry.missingCount}, failed=${telemetry.failedCount}）"
            }
            return HookModuleHealthEvaluation(
                status = HookModuleHealthStatus.SYSTEM_INCOMPATIBLE,
                detail = reason,
            )
        }

        // 5. Framework disconnected fallback.
        if (!input.frameworkConnected) {
            if (telemetry != null && telemetry.installedCount > 0) {
                return HookModuleHealthEvaluation(
                    status = HookModuleHealthStatus.ACTIVE_INJECTED,
                    detail = "已收到模块遥测（installed=${telemetry.installedCount}）",
                )
            }
            return HookModuleHealthEvaluation(
                status = HookModuleHealthStatus.FRAMEWORK_NOT_CONNECTED,
                detail = "未检测到 LSPosed 框架，Hook 模块不可用；Root 基础能力不受影响",
            )
        }

        // 6. Verify scope enablement ("system" and "android" treated as equivalent).
        val normalizedTargets = descriptor.targetPackages
            .map(OfficialHookModuleRegistry::normalizeScopePackage)
            .toSet()
        val normalizedScopes = input.enabledScopes
            .map(OfficialHookModuleRegistry::normalizeScopePackage)
            .toSet()
        if (normalizedTargets.none { it in normalizedScopes }) {
            return HookModuleHealthEvaluation(
                status = HookModuleHealthStatus.SCOPE_NOT_ENABLED,
                detail = "尚未在 LSPosed 作用域中勾选目标进程",
            )
        }

        // 7-9. Inspect live running targets from libxposed service.
        val matchingTargets = input.runningTargets.filter { target ->
            OfficialHookModuleRegistry.normalizeScopePackage(target.packageName) in normalizedTargets
        }
        if (matchingTargets.any { it.state == HookTargetRunState.FAILED }) {
            return HookModuleHealthEvaluation(
                status = HookModuleHealthStatus.SYSTEM_INCOMPATIBLE,
                detail = "目标进程注入失败，当前系统 ROM 可能不兼容",
            )
        }
        val hasStaleOrReloading = matchingTargets.any { target ->
            target.state == HookTargetRunState.STALE ||
                target.state == HookTargetRunState.RELOADING ||
                (input.currentModuleVersionCode > 0L &&
                    target.loadedVersionCode > 0L &&
                    target.loadedVersionCode != input.currentModuleVersionCode)
        }
        if (hasStaleOrReloading) {
            return HookModuleHealthEvaluation(
                status = HookModuleHealthStatus.NEEDS_TARGET_RESTART,
                detail = if (descriptor.isSystemServer) {
                    "模块版本已变更，需重启系统生效"
                } else {
                    "模块版本已变更，需重启目标应用生效"
                },
            )
        }
        if (matchingTargets.any { it.state == HookTargetRunState.UP_TO_DATE }) {
            return HookModuleHealthEvaluation(
                status = HookModuleHealthStatus.ACTIVE_INJECTED,
                detail = if (telemetry != null && telemetry.installedCount > 0) {
                    "已注入 ${telemetry.installedCount} 个钩子点"
                } else {
                    "目标进程已加载最新模块"
                },
            )
        }

        // 10. Scope enabled, no live target reported yet: check telemetry or prompt restart.
        if (telemetry != null && telemetry.installedCount > 0) {
            return HookModuleHealthEvaluation(
                status = HookModuleHealthStatus.ACTIVE_INJECTED,
                detail = "已注入 ${telemetry.installedCount} 个钩子点",
            )
        }
        return HookModuleHealthEvaluation(
            status = HookModuleHealthStatus.NEEDS_TARGET_RESTART,
            detail = if (descriptor.isSystemServer) {
                "作用域已勾选，重启系统后自动注入"
            } else {
                "作用域已勾选，重启目标应用后生效"
            },
        )
    }

    private fun isInstallIncompatible(telemetry: HookModuleTelemetry): Boolean {
        if (telemetry.installIncompatible) return true
        return telemetry.installedCount == 0 && (telemetry.missingCount > 0 || telemetry.failedCount > 0)
    }
}
