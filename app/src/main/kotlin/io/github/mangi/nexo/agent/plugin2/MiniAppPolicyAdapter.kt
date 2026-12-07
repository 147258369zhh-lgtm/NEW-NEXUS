package io.github.mangi.nexo.agent.plugin2

import android.content.Context
import io.github.mangi.nexo.agent.approval.ApprovalLearningStore
import io.github.mangi.nexo.agent.control.NexoAppControlConfirmation
import io.github.mangi.nexo.agent.control.NexoControlCapabilityInfo
import io.github.mangi.nexo.agent.control.NexoControlDanger
import io.github.mangi.nexo.agent.permission.AgentPermissionPolicy
import io.github.mangi.nexo.agent.runtime.RuntimeInvocationScope
import io.github.zhh_lgtm.nexo.approval.AgentPermissionMode
import io.github.zhh_lgtm.nexo.approval.PolicyEngine
import io.github.zhh_lgtm.nexo.kernel.api.DataSensitivity
import io.github.zhh_lgtm.nexo.kernel.api.EffectClass
import io.github.zhh_lgtm.nexo.kernel.api.PluginTrustTier
import io.github.zhh_lgtm.nexo.kernel.api.PolicyDecision
import io.github.zhh_lgtm.nexo.kernel.api.PolicyOrigin
import io.github.zhh_lgtm.nexo.kernel.api.PolicyRequest
import io.github.zhh_lgtm.nexo.kernel.api.PolicyRisk
import org.json.JSONObject

/**
 * Unifies [MiniAppCapabilityBroker] capability checks under [PolicyEngine] (`origin = PLUGIN_RUNTIME`):
 * - Preserves forbidden host escape blocking (`root`/`shell`/`adb`/etc.) as [PolicyDecision.Deny].
 * - Preserves per-app [MiniAppPermissionStore] grant enforcement with `settingsRoute = "plugin2/<id>"`.
 * - Enforces all 4 Option B Hard Red Lines even in FULL_ACCESS mode.
 * - Unifies audit logging into `ApprovalAuditJournal`.
 */
internal object MiniAppPolicyAdapter {

    private val FORBIDDEN_HOST_PREFIXES = setOf(
        "root", "shell", "adb", "accessibility", "device", "gui", "hostdb", "system",
    )

    private val READ_METHODS = setOf(
        "storage.get", "storage.keys", "db.query", "db.schemaVersion",
        "fs.read", "fs.exists", "fs.list", "files.readBase64",
        "workspace.list", "workspace.readText", "workspace.readBinary",
        "artifact.list", "artifact.resolve",
        "models.list", "models.embed", "tools.list", "permissions.list", "permissions.check",
        "location.get", "media.pickImage", "clipboard.read", "app.info", "host.info",
    )

    internal val LOCAL_SANDBOX_WRITE_METHODS = setOf(
        "storage.set", "storage.remove", "storage.clear",
        "db.execute", "db.transaction", "db.migrate",
        "fs.write", "fs.delete", "files.writeBase64",
    )

    private val HIGH_SENSITIVITY_CAPTURE_METHODS = setOf(
        "media.readLatestScreenshot",
        "screen.capture",
    )

    /** Methods that enforce their own dedicated single-call approval callbacks in [MiniAppCapabilityBroker]. */
    private val DEDICATED_APPROVAL_METHODS = setOf("network.getResource", "tools.invoke")

    @Volatile
    internal var approvalPromptForTests: (
        suspend (
            pluginId: String,
            method: String,
            params: JSONObject,
            decision: PolicyDecision.AskUser,
        ) -> Boolean
    )? = null

    fun isForbiddenHostMethod(method: String): Boolean =
        method.substringBefore('.').trim().lowercase() in FORBIDDEN_HOST_PREFIXES

    fun evaluate(
        pluginId: String,
        appName: String,
        method: String,
        capability: String?,
        params: JSONObject,
        permissionGranted: Boolean,
        permissionDeclared: Boolean,
        permissionMode: AgentPermissionMode,
        dataSensitivity: DataSensitivity = DataSensitivity.NORMAL,
        trustTier: PluginTrustTier = PluginTrustTier.THIRD_PARTY_IMPORTED,
        protectedPackages: Set<String> = emptySet(),
        runSessionGranted: Boolean = false,
    ): PolicyDecision {
        val busTarget = if (method == "bus.call") {
            params.optString("target").ifBlank { params.optString("tool") }.trim().takeIf(String::isNotEmpty)
        } else null
        val forbiddenHost = isForbiddenHostMethod(method) || (busTarget != null && isForbiddenHostMethod(busTarget))
        val deniedReason: String? = when {
            forbiddenHost -> "安全策略拦截：Mini App 禁止调用宿主底层能力"
            capability != null && !permissionGranted -> {
                val label = MiniAppPermissions.labelFor(capability)
                "应用尚未获得「$label」权限（$capability），请在应用详情页开启授权"
            }
            else -> null
        }
        val risk = classifyRisk(method)
        val effect = when (risk) {
            PolicyRisk.READ_ONLY -> EffectClass.READ
            PolicyRisk.STANDARD_WRITE -> EffectClass.REVERSIBLE_WRITE
            PolicyRisk.EXTERNAL_EGRESS -> EffectClass.EXTERNAL_SIDE_EFFECT
            PolicyRisk.HIGH_RISK_IRREVERSIBLE -> EffectClass.HIGH_RISK
        }
        val effectiveParams = if (busTarget != null) (params.optJSONObject("args") ?: params) else params
        val url = effectiveParams.optString("url").ifBlank { params.optString("url") }.takeIf(String::isNotBlank)
        val request = PolicyRequest(
            origin = PolicyOrigin.PLUGIN_RUNTIME,
            actionName = busTarget ?: method.ifBlank { "plugin2.unknown" },
            risk = risk,
            effectClass = effect,
            dataSensitivity = dataSensitivity,
            actorLabel = "MiniApp 插件：$appName ($pluginId)",
            target = url ?: busTarget ?: capability ?: method,
            summary = if (busTarget != null) "MiniApp $appName 请求通过总线调用 $busTarget" else "MiniApp $appName 请求调用 $method",
            argumentsSummary = effectiveParams.toString(),
            targetPackage = extractPackage(effectiveParams) ?: extractPackage(params),
            buttonOrControlLabel = extractButtonLabel(effectiveParams) ?: extractButtonLabel(params),
            urlOrRecipient = url,
            protectedPackages = protectedPackages,
            isForbiddenPluginHost = forbiddenHost,
            pluginDeniedReason = deniedReason,
            pluginDeniedSettingsRoute = if (deniedReason != null) "plugin2/$pluginId" else null,
            runSessionGranted = runSessionGranted,
            learnableScope = false,
            extraTags = setOf("trust_tier:${trustTier.wireValue}"),
        )
        val rawDecision = PolicyEngine.evaluate(request, permissionMode)
        if (rawDecision is PolicyDecision.Deny) {
            val code = when {
                forbiddenHost -> "PLUGIN2_HOST_PRIVILEGE_DENIED"
                capability != null && !permissionGranted ->
                    if (permissionDeclared) "PLUGIN2_PERMISSION_NOT_GRANTED" else "PLUGIN2_PERMISSION_UNDECLARED"
                else -> rawDecision.reasonCode
            }
            return rawDecision.copy(reasonCode = code, settingsRoute = "plugin2/$pluginId")
        }
        return rawDecision
    }

    suspend fun checkAndEnforce(
        context: Context,
        pluginId: String,
        appName: String,
        method: String,
        capability: String?,
        params: JSONObject,
        permissionGranted: Boolean,
        permissionDeclared: Boolean,
        permissionMode: AgentPermissionMode? = null,
        trustTier: PluginTrustTier = PluginTrustTier.THIRD_PARTY_IMPORTED,
        runSessionGranted: Boolean = false,
        dataSensitivityOverride: DataSensitivity? = null,
    ): PolicyDecision {
        val controller = RuntimeInvocationScope.controller
        val mode = permissionMode ?: AgentPermissionPolicy.effectiveMode(controller)
        val baseSensitivity = controller?.dataBoundary?.sensitivity() ?: DataSensitivity.NORMAL
        val sensitivity = if (dataSensitivityOverride == DataSensitivity.PRIVATE_READ_ONLY ||
            baseSensitivity == DataSensitivity.PRIVATE_READ_ONLY
        ) {
            DataSensitivity.PRIVATE_READ_ONLY
        } else {
            DataSensitivity.NORMAL
        }
        val protectedPackages = AgentPermissionPolicy.protectedPackages()
        val decision = evaluate(
            pluginId = pluginId,
            appName = appName,
            method = method,
            capability = capability,
            params = params,
            permissionGranted = permissionGranted,
            permissionDeclared = permissionDeclared,
            permissionMode = mode,
            dataSensitivity = sensitivity,
            trustTier = trustTier,
            protectedPackages = protectedPackages,
            runSessionGranted = runSessionGranted,
        )
        val runId = controller?.executionIdentity?.runId?.value
        runCatching {
            val (kind, code, redLine) = when (decision) {
                is PolicyDecision.Allow -> Triple("allow", decision.reasonCode, null)
                is PolicyDecision.AskUser -> Triple("ask_user", decision.reasonCode, decision.redLine)
                is PolicyDecision.Deny -> Triple("deny", decision.reasonCode, null)
            }
            ApprovalLearningStore(context).auditUnifiedPolicy(
                origin = PolicyOrigin.PLUGIN_RUNTIME.wireValue,
                action = "plugin2:$pluginId:$method",
                decision = kind,
                reasonCode = code,
                runId = runId,
                actor = "plugin2:$pluginId",
                target = capability ?: method,
                redLine = redLine,
            )
        }
        // Enforce PolicyDecision.AskUser in BOTH SMART_APPROVAL and MANUAL_APPROVAL
        // (including non-red-line network.fetch / fs.write / fs.delete / storage.clear / workspace.writeText).
        // Dedicated single-call approval methods (network.getResource / tools.invoke) still prompt here
        // whenever a Hard Red Line triggers.
        if (decision is PolicyDecision.AskUser &&
            (decision.redLine != null || method !in DEDICATED_APPROVAL_METHODS)
        ) {
            val risk = classifyRisk(method)
            val effect = when (risk) {
                PolicyRisk.READ_ONLY -> EffectClass.READ
                PolicyRisk.STANDARD_WRITE -> EffectClass.REVERSIBLE_WRITE
                PolicyRisk.EXTERNAL_EGRESS -> EffectClass.EXTERNAL_SIDE_EFFECT
                PolicyRisk.HIGH_RISK_IRREVERSIBLE -> EffectClass.HIGH_RISK
            }
            val testPrompt = approvalPromptForTests
            val approved = if (testPrompt != null) {
                testPrompt(pluginId, method, params, decision)
            } else {
                NexoAppControlConfirmation.awaitApproval(
                    info = NexoControlCapabilityInfo(
                        id = "plugin2:$pluginId:$method",
                        title = decision.title,
                        category = "plugin2",
                        summary = decision.reason,
                        danger = NexoControlDanger.CONFIRM,
                        parameters = params,
                        canRead = false,
                    ),
                    parameters = params,
                    effect = effect,
                    controller = controller,
                    policyDecision = decision,
                    redLine = decision.redLine,
                    origin = PolicyOrigin.PLUGIN_RUNTIME,
                    risk = risk,
                    approvalContext = context,
                )
            }
            if (!approved) {
                if (decision.redLine != null) {
                    throw Plugin2InvocationDenied("用户拒绝了插件红线操作（${decision.redLine?.displayLabel}）", "PLUGIN2_RED_LINE_DENIED")
                }
                throw Plugin2InvocationDenied("用户拒绝了插件操作（$method）", "PLUGIN2_APPROVAL_DENIED")
            }
        }
        return decision
    }

    private fun extractPackage(params: JSONObject): String? =
        listOf("package", "packageName", "package_name", "app_package", "target_package")
            .firstNotNullOfOrNull { key -> params.optString(key).trim().takeIf(String::isNotEmpty) }

    private fun extractButtonLabel(params: JSONObject): String? =
        listOf("button", "button_label", "label", "control_label")
            .firstNotNullOfOrNull { key -> params.optString(key).trim().takeIf(String::isNotEmpty) }

    private fun classifyRisk(method: String): PolicyRisk = when {
        method in READ_METHODS -> PolicyRisk.READ_ONLY
        method == "network.getResource" || method == "network.fetch" || method == "tools.invoke" || method == "bus.call" || method == "share.send" ->
            PolicyRisk.EXTERNAL_EGRESS
        method in HIGH_SENSITIVITY_CAPTURE_METHODS -> PolicyRisk.HIGH_RISK_IRREVERSIBLE
        method in LOCAL_SANDBOX_WRITE_METHODS -> PolicyRisk.STANDARD_WRITE
        else -> PolicyRisk.STANDARD_WRITE
    }
}
