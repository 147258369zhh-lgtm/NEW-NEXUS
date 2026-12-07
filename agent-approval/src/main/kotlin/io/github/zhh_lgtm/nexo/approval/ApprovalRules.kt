package io.github.zhh_lgtm.nexo.approval

import io.github.zhh_lgtm.nexo.kernel.api.EffectClass
import io.github.zhh_lgtm.nexo.kernel.api.PolicyDecision
import io.github.zhh_lgtm.nexo.kernel.api.PolicyOrigin
import io.github.zhh_lgtm.nexo.kernel.api.PolicyRequest
import io.github.zhh_lgtm.nexo.kernel.api.PolicyRisk
import org.json.JSONObject

/**
 * Thin delegating facade over [PolicyEngine] and [HardRedLineDetector] (pure Kotlin).
 * Generic parameter substrings (`budget`/`price`/`amount`/`currency`/`credits`) never trigger financial red lines.
 */
object ApprovalRules {
    fun requiresManualApproval(
        mode: AgentPermissionMode,
        effect: EffectClass,
        toolName: String,
        arguments: JSONObject,
        protectedRootRequest: Boolean = false,
        protectedPackages: Set<String> = emptySet(),
        explicitUserIntentText: String = "",
        origin: PolicyOrigin = PolicyOrigin.LOCAL_USER,
    ): Boolean {
        val risk = PolicyRisk.fromEffectClass(effect)
        val request = PolicyRequest(
            origin = origin,
            actionName = toolName.ifBlank { "unknown" },
            risk = risk,
            effectClass = effect,
            target = extractTarget(arguments),
            argumentsSummary = arguments.toString(),
            targetPackage = extractPackage(arguments),
            buttonOrControlLabel = extractButtonLabel(arguments),
            protectedPackages = protectedPackages,
            explicitUserIntentText = explicitUserIntentText,
            isProtectedRoot = protectedRootRequest,
        )
        return PolicyEngine.evaluate(request, mode) is PolicyDecision.AskUser
    }

    fun requiresManualAppControl(
        mode: AgentPermissionMode,
        isWrite: Boolean,
        isConfirm: Boolean,
        capabilityId: String,
        arguments: JSONObject,
        protectedPackages: Set<String> = emptySet(),
        explicitUserIntentText: String = "",
        origin: PolicyOrigin = PolicyOrigin.LOCAL_USER,
    ): Boolean {
        if (!isWrite && !isConfirm) return false
        val risk = if (isConfirm) PolicyRisk.HIGH_RISK_IRREVERSIBLE else PolicyRisk.STANDARD_WRITE
        val effect = if (isConfirm) EffectClass.HIGH_RISK else EffectClass.REVERSIBLE_WRITE
        val request = PolicyRequest(
            origin = origin,
            actionName = capabilityId.ifBlank { "nexo_control" },
            risk = risk,
            effectClass = effect,
            target = extractTarget(arguments),
            argumentsSummary = arguments.toString(),
            targetPackage = extractPackage(arguments),
            buttonOrControlLabel = extractButtonLabel(arguments),
            protectedPackages = protectedPackages,
            explicitUserIntentText = explicitUserIntentText,
        )
        return PolicyEngine.evaluate(request, mode) is PolicyDecision.AskUser
    }

    fun isFinancialRequest(
        toolName: String,
        arguments: JSONObject,
        protectedPackages: Set<String> = emptySet(),
    ): Boolean = HardRedLineDetector.isFinancialAction(toolName, arguments, protectedPackages)

    fun isRootRequest(toolName: String, arguments: JSONObject): Boolean =
        "root" in toolName.lowercase() || arguments.optString("identity").equals("root", ignoreCase = true)

    fun isSecurityBoundaryRequest(toolName: String): Boolean =
        SECURITY_MARKERS.any { it in toolName.lowercase() }

    private fun extractPackage(arguments: JSONObject): String? =
        listOf("package", "packageName", "package_name", "app_package", "target_package")
            .firstNotNullOfOrNull { key -> arguments.optString(key).trim().takeIf { it.isNotEmpty() } }

    private fun extractButtonLabel(arguments: JSONObject): String? =
        listOf("button", "button_label", "label", "control_label", "text", "target_text")
            .firstNotNullOfOrNull { key -> arguments.optString(key).trim().takeIf { it.isNotEmpty() } }

    private fun extractTarget(arguments: JSONObject): String =
        listOf("path", "target", "url", "package", "packageName", "package_name", "command")
            .firstNotNullOfOrNull { key -> arguments.optString(key).trim().takeIf { it.isNotEmpty() } }
            .orEmpty()

    private val SECURITY_MARKERS = listOf("permission", "approval", "credential", "authentication", "security")
}
