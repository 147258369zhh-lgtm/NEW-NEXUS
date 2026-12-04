package io.github.mangi.nexo.agent.capability

import android.content.Context
import io.github.mangi.nexo.agent.approval.linkToolCall
import io.github.mangi.nexo.agent.control.NexoAppControlConfirmation
import io.github.mangi.nexo.agent.control.NexoControlCapabilityInfo
import io.github.mangi.nexo.agent.control.NexoControlDanger
import io.github.mangi.nexo.agent.permission.AgentPermissionPolicy
import io.github.mangi.nexo.agent.runtime.AgentRuntimeWire
import io.github.mangi.nexo.agent.runtime.AgentRunController
import io.github.mangi.nexo.agent.runtime.NexoRunMapper
import io.github.mangi.nexo.agent.runtime.RunDataBoundary
import io.github.mangi.nexo.agent.runtime.RuntimeInvocationScope
import io.github.mangi.nexo.agent.tool.AgentToolCapabilities
import io.github.mangi.nexo.agent.workflow.GoalPlanNotepadStore
import io.github.zhh_lgtm.nexo.application.api.CapabilityAuthorization
import io.github.zhh_lgtm.nexo.kernel.api.EffectClass
import io.github.zhh_lgtm.nexo.kernel.api.HostKind
import io.github.zhh_lgtm.nexo.kernel.api.ToolDescriptor
import io.github.zhh_lgtm.nexo.kernel.api.RunMode
import io.github.zhh_lgtm.nexo.kernel.api.RunSource
import org.json.JSONObject

/** Mandatory execution-side counterpart to capability activation. */
internal object NexoExecutionGate {
    suspend fun authorize(
        context: Context,
        request: AgentRuntimeWire.RunRequest,
        toolName: String,
        arguments: JSONObject,
        controller: AgentRunController,
        grantExpiresAt: Long,
        approvalTimeoutMillis: Long = 120_000L,
        inputSchema: JSONObject? = null,
        toolDescriptor: ToolDescriptor? = null,
        toolHostId: io.github.zhh_lgtm.nexo.kernel.api.HostId? = null,
        workflowScopeId: String? = null,
        toolCallId: String? = RuntimeInvocationScope.toolInvocation?.callId,
        resolveRecipient: () -> String? = { null },
        onSensitiveEgressApproved: (SensitiveEgressApproval) -> Unit = {},
    ): CapabilityAuthorization {
        controller.throwIfCancelled()
        if (!toolName.matches(Regex("[A-Za-z0-9][A-Za-z0-9_./:-]{0,127}"))) {
            return CapabilityAuthorization.Denied("INVALID_TOOL_ID", "工具标识无效")
        }
        if (System.currentTimeMillis() >= grantExpiresAt) {
            return CapabilityAuthorization.Denied("GRANT_EXPIRED", "本次任务授权已过期")
        }
        if (!request.toolPolicy.isAllowed(toolName) ||
            controller.approvalPolicy?.toolPolicy?.isAllowed(toolName) == false ||
            !io.github.mangi.nexo.agent.runtime.AgentBoundaryStore.load().isAllowed(toolName)) {
            return CapabilityAuthorization.Denied("TOOL_NOT_ALLOWED_BY_RUNTIME_POLICY", "工具不在本次运行权限范围内")
        }
        val nexoControlAction = if (toolName == "nexo_control") arguments.optString("action").lowercase() else ""
        val delegatedNexoControl = nexoControlAction in setOf("execute", "undo")
        val pluginReadOnly = toolName == "plugin" &&
            arguments.optString("action").lowercase() in io.github.mangi.nexo.agent.plugin2.Plugin2AgentTool.READ_ONLY_ACTIONS
        val directory = NexoCapabilityDirectory.get(context)
        val nativeDescriptor = directory.describe(toolName)
        // Plan admission and effect downgrades resolve from the local catalog or classifier only.
        // A host, plugin or remote peer labelling a write as READ must not widen the boundary.
        val localDescriptor = (nativeDescriptor ?: externalDescriptor(toolName)).let { local ->
            if ((toolName == "nexo_control" && nexoControlAction in NEXO_CONTROL_READ_ACTIONS) || pluginReadOnly) {
                local.copy(effectClass = EffectClass.READ)
            } else if (NexoToolEffectClassifier.isProvenReadOnlyCall(toolName, arguments)) {
                local.copy(effectClass = EffectClass.READ)
            } else local
        }
        val descriptor = toolDescriptor ?: localDescriptor
        require(descriptor.id == toolName) { "TOOL_DESCRIPTOR_MISMATCH" }
        val effectiveDescriptor = when {
            (toolName == "nexo_control" && nexoControlAction in NEXO_CONTROL_READ_ACTIONS) || pluginReadOnly ->
                descriptor.copy(effectClass = EffectClass.READ)
            nativeDescriptor != null -> descriptor.copy(effectClass = localDescriptor.effectClass)
            else -> descriptor
        }
        val requestIdentity = NexoRunMapper.fromLegacy(request).request
        val requestMode = requestIdentity.mode
        val executingMode = controller.executionIdentity?.mode
        val goalScopedRun = requestMode == RunMode.GOAL || executingMode == RunMode.GOAL ||
            (controller.executionIdentity?.source ?: requestIdentity.source) == RunSource.GOAL
        // A committed terminal goal stops this run's effectful work before any approval or side
        // effect. The in-process latch is the fast path; the persisted goal remains authoritative.
        val runGoalId = controller.executionIdentity?.goalId
        val pausedGoalId = runGoalId ?: if (goalScopedRun && workflowScopeId != null) {
            runCatching { GoalPlanNotepadStore.get(context).executionSnapshot(workflowScopeId).goal?.goalId }.getOrNull()
        } else null
        val workflowTerminal = controller.isWorkflowTerminal || (workflowScopeId != null && runGoalId != null &&
            runCatching { GoalPlanNotepadStore.get(context).isTerminalGoal(workflowScopeId, runGoalId) }
                .getOrDefault(false))
        if (workflowTerminal && !workflowTerminalAllows(toolName, arguments, localDescriptor, effectiveDescriptor)) {
            return CapabilityAuthorization.Denied(
                "WORKFLOW_TERMINAL_SIDE_EFFECT_DENIED",
                "目标已进入终态，本 Run 不再执行新的写入或副作用；只读操作仍可继续",
            )
        }
        fun pausedDenial(): CapabilityAuthorization.Denied? {
            if (workflowScopeId == null || pausedGoalId == null) return null
            val paused = runCatching {
                GoalPlanNotepadStore.get(context).isPausedGoal(workflowScopeId, pausedGoalId)
            }.getOrDefault(false)
            if (!paused || workflowPausedAllows(toolName, arguments, localDescriptor, effectiveDescriptor)) return null
            return CapabilityAuthorization.Denied(
                "WORKFLOW_PAUSED_SIDE_EFFECT_DENIED",
                "目标已暂停，本 Run 不再执行新的写入或副作用；只读查询、计划修订和本机确认继续仍可使用",
            )
        }
        pausedDenial()?.let { return it }
        val workflowPolicy = controller.workflowPolicy
        val workflowEffect = if (localDescriptor.effectClass == EffectClass.READ) effectiveDescriptor.effectClass
            else localDescriptor.effectClass
        if (workflowPolicy != null && !workflowPolicy.allows(toolName, workflowEffect, arguments,
                child = controller.executionIdentity?.runId?.value?.let { it != workflowPolicy.runId } == true)) {
            return CapabilityAuthorization.Denied("WORKFLOW_STAGE_DENIED", "当前工作流阶段只允许调研、澄清或更新清单；尚不能执行该操作。")
        }
        if (workflowPolicy == null && (!planModeAllows(requestMode, toolName, localDescriptor, arguments) ||
            !planModeAllows(executingMode, toolName, localDescriptor, arguments))
        ) {
            return CapabilityAuthorization.Denied(
                "PLAN_MODE_SIDE_EFFECT_DENIED",
                "计划模式只允许只读调研和计划、目标、记事本草稿；本次工具未执行",
            )
        }
        val highRisk = effectiveDescriptor.effectClass == EffectClass.HIGH_RISK
        if (highRisk && request.handoff?.source == "a2a") {
            return CapabilityAuthorization.Denied("REMOTE_HIGH_RISK_DENIED", "远端 Agent 不能触发本机高风险能力")
        }
        if (request.handoff?.source == "a2a" &&
            !io.github.mangi.nexo.fork.a2a.A2AAccessRuntimeGuard.isAllowed(context, request.runId, toolName)) {
            return CapabilityAuthorization.Denied("A2A_CURRENT_GRANT_DENIED", "当前入站授权已撤销或任务已停止")
        }
        val schema = directory.schema(toolName) ?: inputSchema
            ?: return CapabilityAuthorization.Denied("UNKNOWN_TOOL", "工具未在本次运行中登记")
        try {
            io.github.mangi.nexo.agent.control.NexoControlSchema.validate(schema, arguments)
        } catch (invalid: io.github.mangi.nexo.agent.control.NexoControlException) {
            return CapabilityAuthorization.Denied("INVALID_TOOL_ARGUMENT", invalid.message)
        }
        io.github.mangi.nexo.agent.model.AgentTerminalToolCatalog.missingActionParameter(toolName, arguments)?.let { field ->
            return CapabilityAuthorization.Denied("INVALID_TOOL_ARGUMENT", "当前终端动作需要非空参数 $field。")
        }
        val permissionMode = AgentPermissionPolicy.effectiveMode(controller)
        val fullAccessLocal = permissionMode == io.github.zhh_lgtm.nexo.approval.AgentPermissionMode.FULL_ACCESS &&
            !controller.isRemoteA2AInbound
        val capabilities = AgentToolCapabilities.capture(context)
        val rootAvailable = capabilities.rootAvailable
        val rootIdentityTool = toolName in ROOT_IDENTITY_TOOLS
        val explicitUserIdentity = arguments.optString("identity").equals("user", ignoreCase = true)
        val protectedRoot = rootIdentityTool && !explicitUserIdentity &&
            (rootAvailable || arguments.optString("identity").equals("root", ignoreCase = true))
        val normalApproval = !delegatedNexoControl && AgentPermissionPolicy.requiresManualApproval(
            mode = permissionMode,
            effect = effectiveDescriptor.effectClass,
            toolName = toolName,
            arguments = arguments,
            protectedRootRequest = rootAvailable && rootIdentityTool && !explicitUserIdentity,
        )
        fun dataAuthorization(): RunDataBoundary.Reason? = if (fullAccessLocal) null else controller.dataBoundary.requiredAuthorization(
            toolName, arguments, workflowEffect, effectiveDescriptor.hostKind, protectedRoot,
        )
        fun denyDataAction(reason: RunDataBoundary.Reason): CapabilityAuthorization.Denied {
            try {
                io.github.mangi.nexo.agent.approval.ApprovalAuditJournal.get(context).append(
                    JSONObject().put("type", "data_boundary_denied").put("reason", reason.code)
                        .put("run_id", controller.executionIdentity?.runId?.value ?: request.runId)
                        .linkToolCall(toolCallId)
                        .put("host_id", toolHostId?.value ?: effectiveDescriptor.hostKind.name)
                        .put("origins", org.json.JSONArray(controller.dataBoundary.snapshot().map { it.name }.sorted()))
                        .put("tool", toolName).put("effect", workflowEffect.name)
                        .put("arguments_digest", A2AToolCallIdentity.canonicalArgumentsDigest(arguments))
                        .put("at", System.currentTimeMillis()), legacyAudit = null,
                )
            } catch (_: android.database.sqlite.SQLiteException) {
                io.github.mangi.nexo.core.AndroidAgentLogger.warn("Data boundary denial audit unavailable")
            }
            return CapabilityAuthorization.Denied(reason.code, reason.explanation)
        }
        fun pluginBoundaryDenial(): CapabilityAuthorization.Denied? {
            if (fullAccessLocal) return null
            val sources = controller.sourcePluginIds
            if (sources.isEmpty()) return null
            val effect = if (localDescriptor.effectClass == EffectClass.READ) effectiveDescriptor.effectClass
                else localDescriptor.effectClass
            val protected = effect != EffectClass.READ || rootIdentityTool && !explicitUserIdentity ||
                io.github.mangi.nexo.agent.model.AgentSensitiveToolPolicy.isSensitive(toolName) ||
                toolName in PLUGIN_PROTECTED_READS
            if (!protected) return null
            val code = "PLUGIN_ORIGIN_TOOL_NOT_GRANTED"
            try {
                io.github.mangi.nexo.agent.approval.ApprovalAuditJournal.get(context).append(
                    JSONObject().put("type", "plugin_tool_denied").put("reason", code)
                        .put("run_id", controller.executionIdentity?.runId?.value ?: request.runId)
                        .linkToolCall(toolCallId)
                        .put("host_id", toolHostId?.value ?: effectiveDescriptor.hostKind.name)
                        .put("source_plugin_ids", org.json.JSONArray(sources.sorted()))
                        .put("tool", toolName).put("effect", effect.name)
                        .put("arguments", A2AToolCallIdentity.canonicalArgumentsDigest(arguments))
                        .put("at", System.currentTimeMillis()),
                    legacyAudit = null,
                )
            } catch (failure: android.database.sqlite.SQLiteException) {
                io.github.mangi.nexo.core.AndroidAgentLogger.warn("Plugin-origin tool denied; audit unavailable")
            }
            return CapabilityAuthorization.Denied(code, "插件来源的消息未获得本次工具操作的独立授权")
        }
        pluginBoundaryDenial()?.let { return it }
        val dataReason = dataAuthorization()
        if (dataReason != null && controller.isRemoteA2AInbound) return denyDataAction(dataReason)
        val reviewedOrigins = controller.dataBoundary.snapshot()
        val argumentsDigest = A2AToolCallIdentity.canonicalArgumentsDigest(arguments)
        val externalEgressHost = effectiveDescriptor.hostKind in setOf(
            HostKind.MCP, HostKind.DSH, HostKind.A2A, HostKind.CONNECTOR, HostKind.PLUGIN,
        )
        val recipientDigest = if (dataReason == RunDataBoundary.Reason.SENSITIVE_EGRESS && externalEgressHost) {
            if (argumentsDigest.isEmpty() || toolCallId.isNullOrBlank()) return denyDataAction(dataReason)
            resolveRecipient() ?: return denyDataAction(dataReason)
        } else null
        val actionScope = io.github.mangi.nexo.agent.approval.ActionScope(
            toolName, toolHostId?.value ?: "native-android",
            io.github.mangi.nexo.agent.control.SettingsControlSnapshots.hash(schema), effectiveDescriptor.effectClass,
            controller.executionIdentity?.projectId ?: "conversation:${controller.conversationId ?: workflowScopeId.orEmpty()}",
            argumentsDigest,
            // External connections without a trusted account/version identity never learn reuse.
            dataReason == null && (toolHostId == null || toolHostId.value == "native-android") && verifiedLearningScope(toolName, arguments),
            targetLabel = if (toolName in LEARNABLE_EXACT_FILE_TOOLS) listOf("environment", "identity", "path", "source", "destination")
                .mapNotNull { key -> arguments.optString(key).takeIf(String::isNotBlank)?.let { "$key=$it" } }
                .joinToString(" · ").take(1_000) else "",
            recipientDigest = recipientDigest,
        )
        val requiresConfirmation = normalApproval || (dataReason != null && !fullAccessLocal)
        val approved = if (requiresConfirmation) {
            val details = JSONObject().put("tool", toolName).put("host_id", toolHostId?.value ?: descriptor.hostKind.name)
                .put("effect", descriptor.effectClass.name).put("expires_at", grantExpiresAt)
                .put("approval_mode", permissionMode.wireValue)
                .put("run_id", controller.executionIdentity?.runId?.value ?: request.runId).put("parameters", arguments)
            NexoAppControlConfirmation.awaitApproval(
                info = NexoControlCapabilityInfo(
                    id = "runtime_tool:$toolName",
                    title = if (highRisk) "高风险操作需要你的确认" else "此操作需要你的确认",
                    category = "agent_runtime",
                    summary = descriptor.shortDescription,
                    danger = NexoControlDanger.CONFIRM,
                    parameters = details,
                    canRead = false,
                ),
                parameters = details,
                timeoutMillis = approvalTimeoutMillis,
                effect = effectiveDescriptor.effectClass,
                // Bind the owner approval to the real call arguments. The details envelope also
                // carries run, host and expiry fields that change between pause and resume.
                argumentsDigest = argumentsDigest,
                controller = controller,
                actionScope = actionScope,
                ownerDecisionOnly = dataReason != null,
                toolCallId = toolCallId,
            )
        } else {
            controller.approvalSession?.store?.auditDecision(actionScope,
                controller.executionIdentity?.runId?.value ?: request.runId, "allow",
                if (permissionMode == io.github.zhh_lgtm.nexo.approval.AgentPermissionMode.FULL_ACCESS) "run_full_access" else "within_run_scope",
                callId = toolCallId)
            true
        }
        controller.throwIfCancelled()
        pluginBoundaryDenial()?.let { return it }
        dataAuthorization()?.let { current ->
            if (current != dataReason || controller.dataBoundary.snapshot() != reviewedOrigins) {
                return denyDataAction(current)
            }
        }
        // The goal may have been paused while a local approval or tool preparation was pending.
        pausedDenial()?.let { return it }
        if (workflowPolicy != null && !workflowPolicy.allows(toolName, workflowEffect, arguments,
                child = controller.executionIdentity?.runId?.value?.let { it != workflowPolicy.runId } == true)) {
            return CapabilityAuthorization.Denied("WORKFLOW_STAGE_DENIED", "工作流阶段已改变，本次操作未执行。")
        }
        val latestMode = AgentPermissionPolicy.effectiveMode(controller)
        if (latestMode != permissionMode && AgentPermissionPolicy.requiresManualApproval(
                latestMode, effectiveDescriptor.effectClass, toolName, arguments,
                rootAvailable && rootIdentityTool && !explicitUserIdentity,
            ) && !delegatedNexoControl) {
            return authorize(context, request, toolName, arguments, controller, grantExpiresAt,
                approvalTimeoutMillis, inputSchema, toolDescriptor, toolHostId, workflowScopeId, toolCallId,
                resolveRecipient, onSensitiveEgressApproved)
        }
        if (!request.toolPolicy.isAllowed(toolName) ||
            controller.approvalPolicy?.toolPolicy?.isAllowed(toolName) == false ||
            !io.github.mangi.nexo.agent.runtime.AgentBoundaryStore.load().isAllowed(toolName)) {
            return CapabilityAuthorization.Denied("TOOL_NOT_ALLOWED_BY_RUNTIME_POLICY", "本次运行的工具授权已撤销")
        }
        if (!approved) {
            return CapabilityAuthorization.Denied("LOCAL_CONFIRMATION_DENIED", "用户未批准高风险工具")
        }
        if (recipientDigest != null && resolveRecipient() != recipientDigest) {
            return denyDataAction(RunDataBoundary.Reason.SENSITIVE_EGRESS)
        }
        val now = System.currentTimeMillis()
        return NexoCapabilityPolicyAdapter.authorize(
            descriptor = effectiveDescriptor,
            capabilities = AgentToolCapabilities.capture(context),
            taskId = controller.executionIdentity?.runId?.value ?: NexoRunMapper.canonicalRunId(request.runId).value,
            highRiskApproved = approved || delegatedNexoControl,
            now = now,
            validUntil = grantExpiresAt,
            allowedTools = setOf(toolName),
            allowedEffects = setOf(effectiveDescriptor.effectClass),
            resolvedHostId = toolHostId,
        ).also { decision ->
            if (decision is CapabilityAuthorization.Allowed && recipientDigest != null) {
                onSensitiveEgressApproved(SensitiveEgressApproval(toolName, argumentsDigest, recipientDigest,
                    reviewedOrigins, grantExpiresAt))
            }
        }
    }

    private fun externalDescriptor(toolName: String): ToolDescriptor {
        val effect = NexoToolEffectClassifier.classify(toolName)
        return ToolDescriptor(
            id = toolName,
            namespace = toolName.substringBefore('_', "external"),
            shortDescription = "外部能力 $toolName",
            modelDescription = "外部能力 $toolName",
            inputSchemaRef = "nexo-tool://$toolName/input",
            effectClass = effect,
            replayPolicy = NexoToolEffectClassifier.replayPolicy(effect),
            timeoutMs = 120_000,
            hostKind = if (toolName.startsWith("mcp_")) HostKind.MCP else HostKind.NATIVE_ANDROID,
        )
    }

    /**
     * Plan mode reads, and the three plan-management drafts, are the only effects it admits.
     * [localDescriptor] must come from the local catalog or classifier; descriptors reported by
     * external hosts are never an input to this decision.
     */
    internal fun planModeAllows(mode: RunMode?, toolName: String, localDescriptor: ToolDescriptor?,
        arguments: JSONObject? = null): Boolean {
        if (mode != RunMode.PLAN || localDescriptor?.effectClass == EffectClass.READ) return true
        if (toolName !in PLAN_MODE_CONTROL_TOOLS) return false
        if (toolName != "goal_manage") return true
        if (arguments == null) return true // compatibility for catalogue-only admission
        return when (arguments.optString("action", "status")) {
            "status", "revision", "create", "revise" -> true
            "transition" -> arguments.optString("transition") in setOf("start_planning", "pause", "pause_for_budget", "wait_for_user", "fail", "cancel")
            else -> false
        }
    }

    private fun workflowTerminalAllows(
        toolName: String,
        arguments: JSONObject,
        localDescriptor: ToolDescriptor,
        effectiveDescriptor: ToolDescriptor,
    ): Boolean {
        if (localDescriptor.effectClass == EffectClass.READ &&
            effectiveDescriptor.effectClass == EffectClass.READ
        ) return true
        if (toolName !in PLAN_MODE_CONTROL_TOOLS) return false
        val action = arguments.optString("action").trim().lowercase()
        return action.isEmpty() || action in TERMINAL_READ_ACTIONS
    }

    private fun workflowPausedAllows(
        toolName: String,
        arguments: JSONObject,
        localDescriptor: ToolDescriptor,
        effectiveDescriptor: ToolDescriptor,
    ): Boolean {
        if (localDescriptor.effectClass == EffectClass.READ &&
            effectiveDescriptor.effectClass == EffectClass.READ
        ) return true
        if (toolName !in PLAN_MODE_CONTROL_TOOLS) return false
        val action = arguments.optString("action").trim().lowercase()
        return when (toolName) {
            "goal_manage" -> when (action) {
                "status", "revision", "revise", "pause", "cancel", "increase_budget" -> true
                "transition" -> arguments.optString("transition").trim().lowercase() in setOf("resume", "fail", "cancel")
                else -> false
            }
            "plan_manage" -> action in setOf("status", "revision", "replace", "adopt")
            "notepad_manage" -> action in setOf("read", "revision")
            else -> false
        }
    }

    private val PLAN_MODE_CONTROL_TOOLS = setOf("goal_manage", "plan_manage", "notepad_manage")
    private val TERMINAL_READ_ACTIONS = setOf("status", "read", "revision")
    private val ROOT_IDENTITY_TOOLS = setOf(
        "terminal", "terminal_job", "terminal_daemon",
        "read_file", "file_sha256", "write_file", "edit_file", "copy_file", "move_file", "delete_file",
        "make_directory", "list_directory", "stat_file", "glob_files", "grep_files",
    )
    private val PLUGIN_PROTECTED_READS = setOf(
        "get_clipboard", "observe_screen", "conversation_history",
        "read_file", "read_document", "grep_files", "search_files", "read_image",
    )
    private val NEXO_CONTROL_READ_ACTIONS = setOf("list", "search", "get", "audit")
    private val LEARNABLE_EXACT_FILE_TOOLS = setOf("delete_file", "write_file", "edit_file", "copy_file", "move_file", "make_directory")
    private fun verifiedLearningScope(tool: String, arguments: JSONObject): Boolean {
        if (tool !in LEARNABLE_EXACT_FILE_TOOLS || arguments.optString("environment") != "android" ||
            arguments.optString("identity") !in setOf("user", "root")) return false
        val paths = if (tool in setOf("copy_file", "move_file")) listOf("source", "destination") else listOf("path")
        return paths.all { key ->
            val path = arguments.optString(key)
            path.startsWith("/") && path != "/" && path.split('/').none { it == ".." }
        }
    }

}
