package io.github.mangi.nexo.agent.permission

import io.github.mangi.nexo.data.datastore.SettingsDataStore
import io.github.zhh_lgtm.nexo.approval.ApprovalRules
import io.github.zhh_lgtm.nexo.approval.AgentPermissionMode
import io.github.zhh_lgtm.nexo.kernel.api.EffectClass
import kotlinx.coroutines.flow.Flow
import org.json.JSONObject

internal object AgentPermissionPolicy {
    fun modeFlow(): Flow<AgentPermissionMode> = SettingsDataStore.agentPermissionModeFlow()

    suspend fun mode(): AgentPermissionMode =
        runCatching { SettingsDataStore.agentPermissionMode() }.getOrDefault(AgentPermissionMode.SMART_APPROVAL)

    suspend fun setMode(mode: AgentPermissionMode) = SettingsDataStore.setAgentPermissionMode(mode)

    suspend fun effectiveMode(controller: io.github.mangi.nexo.agent.runtime.AgentRunController? =
        io.github.mangi.nexo.agent.runtime.RuntimeInvocationScope.controller): AgentPermissionMode {
        val state = try { SettingsDataStore.agentPermissionState() } catch (failure: Exception) {
            if (failure is kotlinx.coroutines.CancellationException) throw failure
            io.github.zhh_lgtm.nexo.approval.AgentPermissionState(AgentPermissionMode.MANUAL_APPROVAL,
                Long.MAX_VALUE, Long.MAX_VALUE, Long.MAX_VALUE)
        }
        return controller?.approvalPolicy?.effectiveMode(state) ?: state.mode
    }

    fun requiresManualApproval(
        mode: AgentPermissionMode, effect: EffectClass, toolName: String, arguments: JSONObject,
        protectedRootRequest: Boolean = false,
    ): Boolean = ApprovalRules.requiresManualApproval(mode, effect, toolName, arguments, protectedRootRequest)

    fun requiresManualAppControl(
        mode: AgentPermissionMode, isWrite: Boolean, isConfirm: Boolean, capabilityId: String, arguments: JSONObject,
    ): Boolean = ApprovalRules.requiresManualAppControl(mode, isWrite, isConfirm, capabilityId, arguments)

    fun isFinancialRequest(toolName: String, arguments: JSONObject) = ApprovalRules.isFinancialRequest(toolName, arguments)
    fun isRootRequest(toolName: String, arguments: JSONObject) = ApprovalRules.isRootRequest(toolName, arguments)
    fun isSecurityBoundaryRequest(toolName: String) = ApprovalRules.isSecurityBoundaryRequest(toolName)
}
