package io.github.mangi.nexo.agent.runtime

import io.github.zhh_lgtm.nexo.run.RunSettlement
import io.github.zhh_lgtm.nexo.toolpermissions.AgentToolPolicy
import io.github.mangi.nexo.agent.model.beforeChildToolCall
import io.github.mangi.nexo.agent.model.deferredForSteering

import android.content.Context
import androidx.core.os.trace
import io.github.mangi.nexo.agent.accessibility.AgentAccessibilityKeeper
import io.github.mangi.nexo.agent.accessibility.AgentAccessibilityService
import io.github.mangi.nexo.agent.accessibility.AccessibilityRunGate
import io.github.mangi.nexo.appBrowserSessions
import io.github.mangi.nexo.agent.capability.NexoCapabilityDirectory
import io.github.mangi.nexo.agent.capability.NexoCapabilityPolicyAdapter
import io.github.mangi.nexo.agent.capability.NexoExecutionGate
import io.github.mangi.nexo.agent.capability.NexoLazyToolCatalog
import io.github.mangi.nexo.agent.packages.PackageRunSnapshot
import io.github.mangi.nexo.agent.capability.NexoToolDiscoveryCatalog
import io.github.mangi.nexo.agent.model.AgentConversationCodec
import io.github.mangi.nexo.agent.model.AgentConversationToolCatalog
import io.github.mangi.nexo.agent.model.AgentContextLink
import io.github.mangi.nexo.agent.model.AgentContextSnapshot
import io.github.mangi.nexo.agent.tool.ConversationHistoryTool
import io.github.mangi.nexo.data.db.NexoDatabase
import io.github.mangi.nexo.agent.model.AgentModelClient
import io.github.mangi.nexo.agent.model.AgentRunBudgetGuard
import io.github.mangi.nexo.agent.model.AgentRunExtensions
import io.github.mangi.nexo.agent.model.AgentModelExecutionException
import io.github.mangi.nexo.agent.model.AgentModelFailure
import io.github.mangi.nexo.agent.model.OrderedModelFallback
import io.github.mangi.nexo.agent.model.ContextBudgetPolicy
import io.github.mangi.nexo.agent.model.ModelCandidateRouteRequest
import io.github.mangi.nexo.agent.model.ModelFallbackProgress
import io.github.mangi.nexo.agent.model.AgentHttpClient
import io.github.mangi.nexo.agent.memory.AgentMemoryContext
import io.github.mangi.nexo.agent.memory.AgentMemoryContextBuilder
import io.github.mangi.nexo.agent.memory.ConversationMemoryPins
import io.github.mangi.nexo.agent.memory.MemoryAutomationCapture
import io.github.mangi.nexo.agent.memory.MemoryAutomationSettingsStore
import io.github.mangi.nexo.agent.memory.MemorySearchTool
import io.github.mangi.nexo.agent.memory.NexoMemoryWorkspace
import io.github.zhh_lgtm.nexo.memory.LayeredMemoryRouting
import io.github.zhh_lgtm.nexo.memory.SubjectMemory
import io.github.mangi.nexo.agent.roleplay.CharacterMemoryTools
import io.github.mangi.nexo.agent.roleplay.RoleplayRunContext
import io.github.mangi.nexo.agent.prompt.PromptRunScope
import io.github.mangi.nexo.agent.subagent.AgentSubagentToolCatalog
import io.github.mangi.nexo.agent.subagent.SubagentExecutor
import io.github.mangi.nexo.agent.mcp.McpToolExecutor
import io.github.mangi.nexo.agent.mcp.RoutingToolExecutor
import io.github.mangi.nexo.agent.capability.ApiToolExecutor
import io.github.mangi.nexo.agent.overlay.AgentOverlayVisibilityPolicy
import io.github.mangi.nexo.agent.skill.SkillCompatibilityChecker
import io.github.mangi.nexo.agent.skill.SkillContext
import io.github.mangi.nexo.agent.skill.SkillCoordination
import io.github.mangi.nexo.agent.skill.SkillEvolution
import io.github.mangi.nexo.agent.skill.SkillRuntime
import io.github.mangi.nexo.agent.skill.SelectedSkillResolver
import io.github.mangi.nexo.agent.skill.PublicGitHubSkillSource
import io.github.mangi.nexo.agent.tool.AgentLocalTools
import io.github.mangi.nexo.agent.tool.AgentToolRequirements
import io.github.mangi.nexo.agent.tool.AgentToolCapabilities
import io.github.mangi.nexo.agent.tool.PendingSkillConflictCapabilityParser
import io.github.mangi.nexo.agent.tool.ToolExecutionDecision
import io.github.mangi.nexo.agent.virtualdisplay.VirtualDisplayController
import io.github.mangi.nexo.agent.voice.NexoAssistantOverlayService
import io.github.mangi.nexo.core.AndroidAgentLogger
import io.github.mangi.nexo.core.safeLogType
import io.github.mangi.nexo.data.repository.AgentMemoryRepository
import io.github.zhh_lgtm.nexo.memory.AgentMemoryScope
import io.github.mangi.nexo.data.repository.RuntimeConfigRepository
import io.github.mangi.nexo.fork.learning.AgentLearningTools
import kotlinx.coroutines.runBlocking
import io.github.zhh_lgtm.nexo.kernel.api.intersect
import io.github.zhh_lgtm.nexo.kernel.api.HostId
import io.github.mangi.nexo.agent.tool.AgentCloudTools
import io.github.mangi.nexo.agent.tool.VoiceSynthesisTool
import io.github.mangi.nexo.data.model.ConversationSubject
import io.github.zhh_lgtm.nexo.application.api.CapabilityAuthorization
import kotlinx.coroutines.flow.first
import io.github.mangi.nexo.agent.capability.A2AToolCallIdentity
import io.github.mangi.nexo.agent.approval.RunApprovalSession
import io.github.mangi.nexo.agent.permission.AgentPermissionPolicy
import io.github.mangi.nexo.data.datastore.SettingsDataStore
import io.github.zhh_lgtm.nexo.approval.ActiveRunPolicies
import io.github.zhh_lgtm.nexo.approval.RunPolicySnapshot
import org.json.JSONArray
import org.json.JSONObject

/**
 * 单次 Runtime run 的阻塞执行器。
 *
 * 它只拥有模型、工具和终态提交，不持有 Service、Messenger、Compose 或 WindowManager 状态。
 * 所有外部副作用都通过窄回调交回宿主。
 */
internal fun plugin2EffectiveCall(call: AgentModelClient.ToolCall, arguments: JSONObject): AgentModelClient.ToolCall {
    val json = arguments.toString()
    if (call.argumentsJson == json) return call
    val digest = A2AToolCallIdentity.canonicalArgumentsDigest(arguments)
    if (digest.isNotEmpty() && digest == A2AToolCallIdentity.canonicalArgumentsDigest(call.argumentsJson)) return call
    return call.copy(argumentsJson = json)
}

internal class AgentRuntimeRunExecutor(
    context: Context,
    private val currentPermissions: () -> AgentRuntimePolicy.Permissions,
    private val snapshotRequest: (AgentRuntimeWire.RunRequest) -> AgentRuntimeWire.RunRequest,
    private val guiControl: GuiControlCoordinator,
    private val onAcceptedEvent: (AgentEvent, EntrySurfaceGuard?) -> Unit,
    private val persistArtifacts: (
        AgentRuntimeWire.RunRequest,
        AgentRuntimeWire.RunResult,
        List<AgentEvent>,
    ) -> Unit,
    private val modelTaskProvider: (AgentModelClient.ModelConfig) -> io.github.mangi.nexo.agent.model.AgentProviderClient =
        io.github.mangi.nexo.agent.model.ProviderClientFactory::getClient,
) {
    data class Outcome(
        val result: AgentRuntimeWire.RunResult,
        val entrySurfaceGuard: EntrySurfaceGuard?,
        val completedRequest: AgentRuntimeWire.RunRequest? = null,
        val response: AgentModelClient.ModelResponse.Text? = null,
        val shouldUpdateHost: Boolean,
    )

    private val appContext = context.applicationContext

    fun execute(
        session: AgentRuntimeSession,
        request: AgentRuntimeWire.RunRequest,
    ): Outcome {
        if (RunProcessingConstraint.fromRequest(request)) session.controller.requireOnDeviceProcessing()
        if (request.operation == AgentRuntimeWire.OP_DIRECT_MEDIA) return executeDirectMedia(session, request)
        if (request.operation == AgentRuntimeWire.OP_MODEL_TASK) return executeModelTask(session, request)
        val runController = session.controller
        runController.recordSourcePlugins(request.history.flatMapTo(linkedSetOf()) { it.sourcePluginIds })
        val chatHandoff = request.handoff?.takeIf { it.source == AgentRuntimeWire.AGENT_UI_HANDOFF_SOURCE }
            ?.let { AgentUiHandoffPayload.from(it.payload) }
        chatHandoff?.let { handoff ->
            runController.recordSourcePlugins(
                handoff.sourcePluginIds + handoff.promptSupplement?.sourcePluginIds.orEmpty() +
                    handoff.supplements.flatMap { supplement -> supplement.sourcePluginIds },
            )
        }
        val canonicalRun = session.executionRequest ?: NexoRunMapper.fromLegacy(request).request
        val runBudgetGuard = AgentRunBudgetGuard(canonicalRun.budget,
            approveSoftLimit = { RunBudgetConfirmation.awaitSoft(runController, it) },
            approveHardLimit = { RunBudgetConfirmation.await(runController, it) })
        val grantStartedAt = System.currentTimeMillis()
        fun grantExpiresAt(): Long {
            val duration = runBudgetGuard.effectiveBudget().hardDurationMs ?: 60L * 60_000L
            return if (duration >= Long.MAX_VALUE - grantStartedAt) Long.MAX_VALUE else grantStartedAt + duration
        }
        val archivedEvents = AgentRunArchiveStore.createEventBuffer(request.handoff)
        val experienceEvents = mutableListOf<AgentEvent>()
        val usedSkillIds = linkedSetOf<String>()
        var skillEvidenceTools: List<String> = emptyList()
        var experienceTruncated = false
        var selectedSkillPolicy: AgentToolPolicy? = null
        var entrySurfaceGuard: EntrySurfaceGuard? = null
        var toolExecutor: AutoCloseable? = null
        var toolsBinding: AgentRunController.ResourceBinding? = null
        var guiRun: GuiControlCoordinator.RunControl? = null
        var browserBinding: AutoCloseable? = null
        var response: AgentModelClient.ModelResponse.Text? = null
        var cancelled = false
        var checkpointRecorder: AgentRunCheckpointRecorder? = null
        var executionDeadline: AutoCloseable? = null
        var packageHooks: AgentRunExtensions = AgentRunExtensions.NONE
        var recoveredInput: RecoveredRunInputStore.Prepared? = null
        val timing = AgentRunTiming(AndroidAgentLogger)

        // 失败清理需要在 try 外拿到会话 id。
        var memoryConversationId: String? = null
        var learningIsolation = AgentToolPolicy.UNRESTRICTED
        var executionPhase = "prepare"
        MemoryAutomationCapture.activeRuns.incrementAndGet()
        val result = try {
            val chatAudit = io.github.mangi.nexo.agent.approval.PluginChatAudit
            val currentRequestIds = chatHandoff?.promptSourcePluginRequestIds.orEmpty()
            chatAudit.linkRun(appContext, canonicalRun.runId.value, currentRequestIds, "prompt")
            chatAudit.linkRun(appContext, canonicalRun.runId.value,
                request.history.flatMapTo(linkedSetOf()) { it.sourcePluginRequestIds } - currentRequestIds, "history")
            if (request.operation == AgentRuntimeWire.OP_RESUME_INPUT) {
                recoveredInput = RecoveredRunInputStore(appContext).use { it.claimExecution(appContext, request.prompt, request.runId) }
                runController.dataBoundary.recordTranscript(recoveredInput.messages)
                runController.recordSourcePlugins(recoveredInput.messages.flatMapTo(linkedSetOf()) { it.sourcePluginIds })
                chatAudit.linkRun(appContext, canonicalRun.runId.value,
                    recoveredInput.messages.flatMapTo(linkedSetOf()) { it.sourcePluginRequestIds }, "recovered_input")
                if (recoveredInput?.onDeviceOnly == true) runController.requireOnDeviceProcessing()
                recoveredInput?.takeIf { it.exact }?.let { recovery ->
                    require(recovery.providerId == request.config.providerId && recovery.model == request.config.model) {
                        "原工具结果恢复需要原模型绑定；当前模型已变化，本轮未启动模型请求或重放工具"
                    }
                }
            }
            if (runController.isOnDeviceOnly) RecoveredRunInputStore(appContext).use {
                it.requireLocalProcessing(canonicalRun.runId.value)
            }
            val approvalStore = io.github.mangi.nexo.agent.approval.ApprovalLearningStore(appContext)
            val permissionState = runBlocking { io.github.mangi.nexo.data.datastore.SettingsDataStore.agentPermissionState() }
            val savedPolicy = approvalStore.rememberedPolicy(canonicalRun.runId.value)
                ?: recoveredInput?.originalRunId?.let(approvalStore::rememberedPolicy)
            val savedTools = savedPolicy?.let { stored ->
                fun strings(name: String): List<String>? = stored.optJSONArray(name)?.let { list ->
                    (0 until list.length()).map(list::getString)
                }
                AgentToolPolicy(strings("allowed_tools"), strings("denied_tools").orEmpty())
            } ?: request.toolPolicy
            val capturedMode = savedPolicy?.optString("mode")
                ?.let { io.github.zhh_lgtm.nexo.approval.AgentPermissionMode.fromWireValue(it) } ?: permissionState.mode
            val approvalPolicy = RunPolicySnapshot(
                canonicalRun.runId.value, savedPolicy?.optLong("captured_at") ?: System.currentTimeMillis(),
                savedPolicy?.optLong("captured_revision") ?: permissionState.revision,
                capturedMode, request.toolPolicy.intersect(savedTools).intersect(AgentBoundaryStore.load()),
                rememberedRestriction = savedPolicy?.optString("effective_mode")?.takeIf(String::isNotBlank)
                    ?.let { io.github.zhh_lgtm.nexo.approval.AgentPermissionMode.fromWireValue(it) } ?: capturedMode,
            )
            approvalPolicy.effectiveMode(permissionState)
            approvalPolicy.persistRestriction = { approvalStore.rememberPolicy(approvalPolicy) }
            approvalStore.rememberPolicy(approvalPolicy)
            io.github.zhh_lgtm.nexo.approval.ActiveRunPolicies.register(approvalPolicy)
            val approvalSession = io.github.mangi.nexo.agent.approval.RunApprovalSession(appContext,
                recoveredInput?.messages?.lastOrNull { it.role == "user" }?.content ?: request.prompt,
                canonicalRun.projectId ?: "conversation:${AgentConversationIdentity.fromHandoff(request.handoff, request.runId)}")
            val currentModel = java.util.concurrent.atomic.AtomicReference(request.config)
            runController.bindApprovalPolicy(approvalPolicy,
                reviewer = { input -> io.github.mangi.nexo.agent.approval.IndependentApprovalReviewer.review(currentModel.get(), input, runController) },
                session = approvalSession)
            fun currentRunToolPolicy(controller: AgentRunController = RuntimeInvocationScope.controller ?: runController) = OnDeviceToolBoundary.restrict(
                request.toolPolicy.intersect(approvalPolicy.toolPolicy).intersect(learningIsolation)
                    .intersect(AgentBoundaryStore.load()).intersect(selectedSkillPolicy ?: AgentToolPolicy.UNRESTRICTED),
                controller,
            )
            val authorizedModes = java.util.concurrent.ConcurrentHashMap<String, io.github.zhh_lgtm.nexo.approval.AgentPermissionMode>()
            MemoryAutomationSettingsStore.touch(appContext)
            runController.throwIfCancelled()
            executionDeadline = runBudgetGuard.watch(runController)
            session.beginExecution()
            session.prepareInput(request)
            val setupConversationId = AgentConversationIdentity.fromHandoff(request.handoff, request.runId)
            check(runBlocking(kotlinx.coroutines.Dispatchers.IO) {
                io.github.mangi.nexo.data.repository.ConversationBranchSetupCoordinator.ensure(appContext, setupConversationId)
            }) { appContext.getString(io.github.mangi.nexo.R.string.branch_setup_required) }
            runController.throwIfCancelled()
            val contextWindow = request.config.knownContextWindow
            checkpointRecorder = AgentRunCheckpointRecorder.create(appContext, request)
            entrySurfaceGuard = EntrySurfaceGuard.from(
                handoff = request.handoff,
                logger = AndroidAgentLogger,
                nexoVoiceSurfaceDismissal = {
                    NexoAssistantOverlayService.dismissForForegroundOperation(appContext)
                },
            )
            val skillIndexService = SkillRuntime.createIndexService(appContext)
            val skillLoader = SkillRuntime.createLoader(appContext)
            val skillResourceReader = SkillRuntime.createResourceReader(appContext)
            val skillPackageInstaller = SkillRuntime.createPackageInstaller(appContext)
            val githubSkillSource = PublicGitHubSkillSource(
                cacheRoot = appContext.cacheDir,
                baseClient = AgentHttpClient.client,
            )
            var skillContext = SkillContext(
                installedSkills = skillIndexService.listInstalledSkills()
                    .filter { SkillCompatibilityChecker.evaluate(it).available },
            )
            val memoryEnabled = runBlocking { AgentMemoryRepository.isEnabled() }
            val uiPayload = request.handoff
                ?.takeIf { it.source == AgentRuntimeWire.AGENT_UI_HANDOFF_SOURCE }
                ?.let { AgentUiHandoffPayload.from(it.payload) }
            val packageSubject = RuntimePackageActions.subject(request.handoff)
            val conversationId = uiPayload?.conversationId?.takeIf { it.isNotBlank() }
                ?: packageSubject?.takeIf { it.kind == io.github.mangi.nexo.data.model.ConversationSubject.Kind.CHAT }?.id
            memoryConversationId = conversationId
            val meetingId = request.handoff?.takeIf { it.source == AgentRuntimeWire.MEETING_HANDOFF_SOURCE }
                ?.payload?.trim()?.takeIf { it.isNotBlank() } ?: packageSubject?.takeIf { it.kind == io.github.mangi.nexo.data.model.ConversationSubject.Kind.MEETING }?.id
            val taskId = request.handoff?.takeIf { it.source == "scheduled_task" }
                ?.payload?.trim()?.takeIf { it.isNotBlank() }
            val workflowScopeId = conversationId ?: meetingId ?: taskId
            val exactWorkflowInput = recoveredInput?.takeIf { it.exact && it.uncertainTools.isEmpty() && it.workflowMode != null }
            if (exactWorkflowInput != null) check(exactWorkflowInput.workflowMode == canonicalRun.mode.name) {
                "WORKFLOW_MODE_CHANGED_DURING_INPUT_RECOVERY"
            }
            val safeInputReplay = exactWorkflowInput != null && if (canonicalRun.mode == io.github.zhh_lgtm.nexo.kernel.api.RunMode.GOAL) {
                val scope = checkNotNull(conversationId) { "GOAL_SCOPE_MISMATCH" }
                val saved = io.github.mangi.nexo.agent.workflow.GoalPlanNotepadStore.get(appContext).executionSnapshot(scope)
                exactWorkflowInput.workflowGoalRevision?.let {
                    check(it == io.github.mangi.nexo.agent.workflow.goalRevisionKey(saved.goal)) { "GOAL_CHANGED_DURING_INPUT_RECOVERY" }
                    true
                } ?: false // Legacy questions lack a trusted goal revision; allow read-only recovery.
            } else true
            val explicitWorkflowResume = WorkflowContinuationCheck.isExplicit(request.prompt)
            val workflowReviewOnly = recoveredInput?.workflowReviewOnly == true ||
                io.github.mangi.nexo.agent.workflow.WorkflowRunPolicy.reviewOnly(request.prompt)
            val workflowPolicy = conversationId?.takeIf { uiPayload != null && (request.operation == AgentRuntimeWire.OP_CHAT || safeInputReplay) }
                ?.let { scope ->
                    val store = io.github.mangi.nexo.agent.workflow.GoalPlanNotepadStore.get(appContext)
                    if (WorkflowContinuationCheck.requiresLedger(canonicalRun.mode, explicitWorkflowResume,
                            workflowReviewOnly, recoveredInput != null) { store.executionSnapshot(scope) }) {
                        WorkflowContinuationCheck.verify {
                            val state = store.executionSnapshot(scope)
                            val plan = if (canonicalRun.mode == io.github.zhh_lgtm.nexo.kernel.api.RunMode.GOAL) state.plan else state.checklist
                            val receipts = io.github.mangi.nexo.agent.workflow.WorkflowStepRecovery.requiredReceipts(plan)
                            val ledger = io.github.mangi.nexo.data.repository.NexoExecutionStore.get(appContext)
                            val sessionId = NexoRunMapper.canonicalSessionId(scope)
                            plan?.executionRunId?.let(NexoRunMapper::canonicalRunId)?.takeUnless { it == canonicalRun.runId }
                                ?.let { ledger.closeSettledWorkflowOrphan(sessionId, it, canonicalRun.runId, System.currentTimeMillis()) }
                            ledger.requireGoalEditSettled(sessionId, emptyList(), excludingRoot = canonicalRun.runId,
                                requiredToolReceipts = receipts)
                        }
                    }
                    val autoEscalate = uiPayload != null &&
                        canonicalRun.mode == io.github.zhh_lgtm.nexo.kernel.api.RunMode.CHAT &&
                        io.github.mangi.nexo.agent.workflow.AgentWorkflowAutoEscalationStore.isEnabled(appContext)
                    io.github.mangi.nexo.agent.workflow.WorkflowRunPolicy(
                        mode = canonicalRun.mode,
                        runId = canonicalRun.runId.value,
                        scope = scope,
                        reviewOnly = workflowReviewOnly,
                        resumeAllowed = recoveredInput != null || explicitWorkflowResume,
                        allowAutoEscalation = autoEscalate,
                    ) {
                        store.executionSnapshot(scope)
                    }.also { policy ->
                        if (policy.mode in setOf(io.github.zhh_lgtm.nexo.kernel.api.RunMode.PLAN, io.github.zhh_lgtm.nexo.kernel.api.RunMode.GOAL) && safeInputReplay) {
                            store.resumeChecklistInput(policy, NexoRunMapper.canonicalRunId(requireNotNull(recoveredInput).originalRunId).value)
                        }
                    }
                }
            runController.workflowPolicy = workflowPolicy
            val simpleChatMode = canonicalRun.mode == io.github.zhh_lgtm.nexo.kernel.api.RunMode.SIMPLE
            val decisionRule = "只有缺少会改变结果的用户决定，或不回答就无法安全推进时，才调用 request_user_input。给出2–3个真实选项，允许自己填写；若只能填写，直接给输入框。单独调用该工具，不要和后续动作放在同一批。不要只在聊天里问了就结束，也不要把普通回答用作权限审批。"
            val workflowModeInstruction = if (simpleChatMode) null else when (uiPayload?.workflowMode?.uppercase()) {
                "PLAN" -> if (recoveredInput != null && !safeInputReplay) "旧记录无法可靠恢复计划，仅读取与说明，不能继续之前的副作用操作。" else """计划模式：先用工具目录定位能力，必要时用选择框问清重要问题；保存清单并标记步骤 running 后，才做实质搜索、阅读、分析或生成。用 plan_manage {"action":"status"} 读取版本；用户明确让你继续已有清单时使用 adopt，保留已完成的步骤。已中断的写入步骤只读核对，不能重做；验证成功用当前回执标 done，无法证明就保持 blocked。新任务用 replace 建立本轮清单（步骤 ID、效果类型、验收方式、依赖）。明确要求只看计划、先别执行、等用户确认时，传 review_only=true 并停止。否则直接按清单做：每次先把一个依赖满足的步骤 progress 标为 running，再执行该步；验证后以实际结果标 done，提交对应工具回执标签 eN。必须用 action="progress"、status="running"/"done"/"blocked"，绝不能把状态当 action。每次变更使用上次返回的 revision；修正失败时先读工具给出的当前版本和状态，不原样重试。纯文本步骤可把可交付文本放在 detail 中。无法继续时标 blocked 并说明原因。不得伪造打勾，不得将写入归类为只读。$decisionRule"""
                "GOAL" -> if (recoveredInput != null && !safeInputReplay) "旧记录无法可靠恢复目标，仅读取与说明，不能继续之前的副作用操作。" else if (workflowPolicy?.reviewOnly == true) "本轮只供审阅：只读调研并给出建议与验收方案，不许启动、恢复或完成目标。$decisionRule" else """持久目标：先用 goal_manage status；没有目标就归纳用户的意图：写成简洁的交付目标，保留关键约束，不照抄聊天记录；把可验收结果单列为完成条件。不要擅自改写用户已编辑的目标。目标的关联计划先用 plan_manage status。新目标用 replace 创建步骤，提交 goal_manage start_planning 和 start_running 后，每次用 plan_manage progress 先标一个无依赖阻塞的步骤 running，再执行；用本步骤回执标 done。继续已有目标必须先用 plan_manage adopt 接回检查点，不得换掉完成和待核对的步骤。标记 recovery_verification 的步骤只能只读验证，不能重做；证据不足则标 blocked。全部步骤完成后才能进入验收。旧目标不会自动执行；只有本轮明确要求继续才能启动或恢复旧目标，否则说明当前状态，请用户明确继续或另开会话。每轮继续推进同一目标；不要因给出进度回复而收工。无法推进时记录等待用户、预算暂停或失败原因。先进入 verifying，再逐条重新只读验收当前版本后调用 complete；completion.evidence 按完成条件的顺序提交各自相关且互不重复的实际工具回执 ID，只有同一份证据的紧密关联条件可以在建立目标时合并。结果不可信时重新核对，不要把纯自述当成果。纯文本成果可在标明写入效果的运行步骤内存入会话记事本并引用保存回执；验收阶段只读核对。若用户明确继续但旧目标仍显示运行中，先核对上次结果，再 pause 并 resume；不要盲目重放。$decisionRule"""
                else -> if (workflowPolicy?.allowAutoEscalation == true) {
                    "$decisionRule 当任务明确需要多步排查、多文件修改或严谨流程时，可自主调用 plan_manage(action=\"replace\", ...) 进入计划模式；若需要长程自主迭代并逐条验收交付物，可自主调用 goal_manage(action=\"create\", ...) 开启持久目标模式。简单问答直接回答，无需强行切换。"
                } else decisionRule.takeIf { uiPayload != null || meetingId != null }
            }
            // A scheduled task can read a user-selected subject without becoming that conversation
            // or gaining its tool permissions. Use the trusted saved definition, not prompt text.
            val taskMemorySubject = taskId?.let { id ->
                runBlocking(kotlinx.coroutines.Dispatchers.IO) {
                    io.github.mangi.nexo.fork.tasks.AgentTaskDatabase.get(appContext).agentTaskDao().definition(id)
                        ?.let { io.github.mangi.nexo.fork.tasks.AutomationSpec.parse(it.policyJson).memorySubject }
                        ?.let { io.github.mangi.nexo.fork.tasks.AutomationSpec.subjectTarget(it) }
                }
            }
            val baseSubjectMemory = SubjectMemory.access(
                conversationId = conversationId ?: taskMemorySubject?.takeIf { it.type.path == "conversation" }?.id,
                meetingId = meetingId ?: taskMemorySubject?.takeIf { it.type.path == "meeting" }?.id,
                taskId = taskId,
            )
            val roleplayContext = conversationId?.let { id ->
                runBlocking { RoleplayRunContext.resolve(appContext, id, contextWindow, memoryEnabled) }
            }
            val trustedMemoryTurn = uiPayload != null && recoveredInput == null && roleplayContext == null &&
                baseSubjectMemory.subject != null && taskId == null && request.operation == AgentRuntimeWire.OP_CHAT &&
                (workflowPolicy == null || workflowPolicy.mode in setOf(
                    io.github.zhh_lgtm.nexo.kernel.api.RunMode.SIMPLE,
                    io.github.zhh_lgtm.nexo.kernel.api.RunMode.CHAT,
                    io.github.zhh_lgtm.nexo.kernel.api.RunMode.PLAN,
                    io.github.zhh_lgtm.nexo.kernel.api.RunMode.GOAL,
                )) &&
                workflowPolicy?.reviewOnly != true
            val projectReceipt = request.prompt.takeIf { trustedMemoryTurn }?.let(NexoMemoryWorkspace::projectCommand)?.let {
                runController.throwIfCancelled()
                if (!memoryEnabled) "记忆已关闭，未修改项目归属。" else runBlocking(kotlinx.coroutines.Dispatchers.IO) {
                    NexoMemoryWorkspace.assignProject(appContext, checkNotNull(baseSubjectMemory.subject), it)
                }
            }
            val boundProjectId = baseSubjectMemory.subject?.takeIf { roleplayContext == null && recoveredInput == null && taskId == null }
                ?.let { NexoMemoryWorkspace.projectBinding(appContext, it).projectId }
            val boundProject = boundProjectId?.let { AgentMemoryScope.fromPath("project", it) }
            val subjectMemory = baseSubjectMemory.copy(project = boundProject)
            val runMemoryScope = if (taskId == null) subjectMemory.owner else AgentMemoryScope.task(taskId)
            val personaStyle = if (roleplayContext == null && uiPayload != null && taskId == null)
                NexoMemoryWorkspace.persona(appContext) else ""
            val skillDraftCommand = uiPayload != null && recoveredInput == null && roleplayContext == null && meetingId == null &&
                request.operation == AgentRuntimeWire.OP_CHAT && request.images.isEmpty() &&
                (workflowPolicy == null || workflowPolicy.mode == io.github.zhh_lgtm.nexo.kernel.api.RunMode.CHAT) &&
                    workflowPolicy?.reviewOnly != true && io.github.mangi.nexo.agent.skill.SkillEvolution.isDraftCommand(request.prompt)
            if (roleplayContext != null) learningIsolation = AgentToolPolicy(disallowedTools = listOf("learning_*"))
            // 提示词注入的作用域由请求与本次 run 的实际对象共同确定；请求已给出的标识优先。
            val promptScope = request.promptScope.withDefaults(
                conversationId = conversationId,
                characterId = roleplayContext?.characterId,
                meetingRoomId = meetingId,
                automationId = taskId,
                projectId = boundProjectId,
            )
            if (request.operation == AgentRuntimeWire.OP_REWRITE_REPLY) {
                require(roleplayContext != null) { "只有角色会话可以改写角色回复" }
                val target = request.rewriteTargetMessageId?.takeIf { it.isNotBlank() && it.length <= 256 }
                    ?: throw IllegalArgumentException("缺少有效的角色回复目标")
                require(runBlocking {
                    NexoDatabase.get(appContext).conversationDao().hasAssistantMessage(conversationId, target)
                }) { "角色回复目标不存在或不属于当前会话" }
            }
            val characterMemoryTools = roleplayContext?.let { roleplay ->
                CharacterMemoryTools(appContext, roleplay.memoryKey) {
                    runBlocking { AgentMemoryRepository.isEnabled() }
                }
            }
            val trustedMemoryRun = uiPayload != null || request.handoff?.source in setOf(AgentRuntimeWire.MEETING_HANDOFF_SOURCE, "scheduled_task")
            val personalMemoryAllowed = uiPayload != null && meetingId == null && taskId == null
            val memoryScopes = if (trustedMemoryRun && roleplayContext == null) subjectMemory.readable.filter {
                personalMemoryAllowed || it != AgentMemoryScope.GLOBAL
            } else emptyList()
            val explicitMemoryCommand = trustedMemoryTurn && SubjectMemory.isCommand(request.prompt)
            var explicitMemoryReceipt: MemoryAutomationCapture.ExplicitReceipt? = null
            if (projectReceipt == null && !skillDraftCommand && trustedMemoryTurn) {
                try {
                    runController.throwIfCancelled()
                    explicitMemoryReceipt = runBlocking(kotlinx.coroutines.Dispatchers.IO) {
                        val turn = checkNotNull(uiPayload)
                        val messageId = turn.promptMessageId(request.runId)
                        MemoryAutomationCapture.capture(appContext, if (turn.promptSupplement == null) request.runId else messageId,
                            "${runMemoryScope.key}/message:$messageId", request.prompt, memoryScopes,
                            humanTurn = request.prompt,
                            confirmedConclusion = request.history.lastOrNull()?.takeIf {
                                it.role == "assistant" && !it.contextSummary && it.toolCallsJson.isBlank() && it.contentJson.isBlank()
                            }?.content)
                    }
                } catch (failure: Exception) {
                    if (failure is kotlinx.coroutines.CancellationException || failure is AgentRunCancelledException ||
                        failure is AgentRunPauseException) throw failure
                    AndroidAgentLogger.warn("Memory capture unavailable: type=${failure.safeLogType()}")
                }
            }
            val readableSkillScopes = memoryScopes.mapTo(mutableSetOf()) { it.key }
            val ownerWorkflowChat = personalMemoryAllowed && roleplayContext == null
            skillContext = skillContext.copy(installedSkills = runBlocking {
                skillContext.installedSkills.filter { skill ->
                    !skill.id.startsWith("auto-") || SkillEvolution.visibleForRun(
                        appContext, skill.id, readableSkillScopes, ownerWorkflowChat, runController.isOnDeviceOnly,
                    )
                }
            })
            val requestedSkillIds = uiPayload?.selectedSkillIds.orEmpty()
            val selectedSkills = SelectedSkillResolver.resolve(skillContext.installedSkills, requestedSkillIds)
            require(selectedSkills.error == null) {
                when (selectedSkills.error) {
                    "SELECTED_SKILL_SELECTION_INVALID" -> appContext.getString(io.github.mangi.nexo.R.string.chat_skill_selection_invalid)
                    else -> appContext.getString(io.github.mangi.nexo.R.string.chat_skill_unavailable)
                }
            }
            if (requestedSkillIds.isNotEmpty()) {
                skillContext = skillContext.copy(
                    installedSkills = selectedSkills.skills,
                    selectedSkillIds = selectedSkills.skills.map { it.id },
                )
            }
            val skillCoordination = SkillCoordination.plan(
                skillContext.installedSkills,
                request.prompt,
                explicitlySelectedIds = skillContext.selectedSkillIds,
            )
            require(!skillContext.selectedSkillIds.isNotEmpty() || !skillCoordination.requiresConfirmation) {
                appContext.getString(io.github.mangi.nexo.R.string.chat_skill_conflict)
            }
            val memoryContext = if (roleplayContext != null || memoryScopes.isEmpty()) AgentMemoryContext.DISABLED else {
                runCatching {
                    trace("Nexo/runtime memory context") {
                        runBlocking {
                            io.github.mangi.nexo.agent.memory.TaskMemoryContextLoader.build(
                                appContext, memoryScopes, request.prompt, request.config.contextWindow)
                        }
                    }
                }.getOrElse { throwable ->
                    if (throwable is kotlinx.coroutines.CancellationException || throwable is AgentRunCancelledException ||
                        throwable is AgentRunPauseException) throw throwable
                    runController.throwIfStopped()
                    AndroidAgentLogger.warnThrottled("agent_memory_context_failed") {
                        "Agent memory context unavailable: type=${throwable.safeLogType()}"
                    }
                    AgentMemoryContextBuilder.empty(request.config.contextWindow)
                }
            }
            val memorySearch = MemorySearchTool(appContext, memoryScopes)
            fun memoryToolAvailable(name: String): Boolean = name !in setOf("memory_get", "memory_search", "memory_write") ||
                memoryEnabled && memoryScopes.isNotEmpty() && (name != "memory_write" || trustedMemoryTurn)
            if (request.config.terminalTools) {
                // 启动探测由 App 拥有。首轮只做短等待，避免 Root 授权弹窗把普通会话
                // 卡住数十秒；探测完成后，后续工具目录轮次会取得最新能力。
                runBlocking {
                    val settled = kotlinx.coroutines.withTimeoutOrNull(2_000) {
                        while (io.github.mangi.nexo.agent.device.RootAccess.state.value.isChecking) {
                            runController.throwIfCancelled()
                            kotlinx.coroutines.delay(100)
                        }
                        true
                    } != null
                    if (!settled) {
                        AndroidAgentLogger.info("Root probe still running; continuing with current capabilities")
                    }
                }
            }
            val pendingSkillConflict = PendingSkillConflictCapabilityParser.parse(request.history)
            val (mcpSnapshot, apiSnapshot, a2aSnapshot, packageSnapshot, dshSnapshot) =
                RuntimeToolSnapshots.load(appContext, request, runController, conversationId, meetingId)
            val browserKey = AgentConversationIdentity.fromHandoff(request.handoff, request.runId)
            browserBinding = appBrowserSessions.acquireRun(browserKey, request.runId)
            guiRun = guiControl.openRun(request.runId, runController) { status ->
                acceptEvent(
                    session, AgentEvent.GuiControlChanged(status), archivedEvents,
                    entrySurfaceGuard, checkpointRecorder,
                )
            }
            // The system panel explicitly targets the main display. For other tools, keep
            // accessibility recovery available while this run owns a virtual display.
            fun wirelessAdbFallbackAvailable(toolName: String): Boolean =
                AgentToolRequirements.supportsWirelessAdbFallback(toolName) &&
                    AgentToolCapabilities.isWirelessAdbAvailable(appContext) &&
                    (toolName == "open_system_panel" ||
                        VirtualDisplayController.snapshotForRun(request.runId)?.ownerRunId != request.runId)

            val accessibilityGate = AccessibilityRunGate(
                controller = runController,
                gui = checkNotNull(guiRun),
                serviceAvailable = { io.github.mangi.nexo.agent.accessibility.AgentAccessibilityBridge.isAvailable(appContext) },
                requestRecovery = { AgentAccessibilityKeeper.ensureEnabledForGuiOperation(appContext) },
                onEvent = { event ->
                    acceptEvent(session, event, archivedEvents, entrySurfaceGuard, checkpointRecorder)
                },
                wirelessAdbFallbackAvailable = ::wirelessAdbFallbackAvailable,
            )
            val executor = AgentLocalTools(
                context = appContext,
                logger = AndroidAgentLogger,
                browserRunId = request.runId,
                executionSelection = runBlocking(kotlinx.coroutines.Dispatchers.IO + RuntimeInvocationScope.coroutineContext()) {
                    runController.throwIfCancelled()
                    io.github.mangi.nexo.agent.terminal.LinuxEnvironmentSettingsRepository.executionSelection(appContext)
                        .also { runController.throwIfCancelled() }
                },
                browserSession = appBrowserSessions.get(browserKey),
                guiControl = guiRun,
                automationWritesAllowed = { request.handoff?.source != "scheduled_task" },
                browserToolsEnabled = {
                    request.config.browserTools && currentPermissions().browserTools
                },
                terminalToolsEnabled = {
                    request.config.terminalTools && currentPermissions().terminalTools
                },
                deviceDirectToolsEnabled = {
                    request.config.deviceDirectTools && currentPermissions().deviceDirectTools
                },
                deviceSensitiveReadToolsEnabled = {
                    request.config.deviceSensitiveReadTools &&
                        currentPermissions().deviceSensitiveReadTools
                },
                deviceSensitiveActionToolsEnabled = {
                    request.config.deviceSensitiveActionTools &&
                        currentPermissions().deviceSensitiveActionTools
                },
                memoryToolsEnabled = {
                    runBlocking { AgentMemoryRepository.isEnabled() }
                },
                memoryWritable = trustedMemoryTurn,
                memoryScope = AgentMemoryScope.GLOBAL,
                allowGlobalMemoryScope = personalMemoryAllowed,
                projectMemoryScope = subjectMemory.project,
                memoryWriteSource = "${runMemoryScope.key}/run:${canonicalRun.runId.value}",
                memoryWriteEvidence = request.prompt.takeIf { trustedMemoryTurn }.orEmpty(),
                runMemoryScope = runMemoryScope,
                workflowScopeId = conversationId ?: meetingId ?: taskId,
                artifactSubjectType = when {
                    meetingId != null -> "meeting"
                    conversationId != null -> "conversation"
                    taskId != null -> "task"
                    else -> null
                },
                artifactSubjectId = meetingId ?: conversationId ?: taskId,
                attachedAndroidPaths = promptScope.explicitFilePaths.toSet(),
                screenshotExcludedPackages = {
                    entrySurfaceGuard?.consumeScreenshotExcludedPackages().orEmpty()
                },
                beforeGuiAcquisition = accessibilityGate::prepare,
                beforeToolExecution = checkTool@ { toolName ->
                    if ((RuntimeInvocationScope.controller ?: runController).instructionsPending) {
                        return@checkTool ToolExecutionDecision.Reject("USER_UPDATED_TASK", "用户已补充要求，本次调用未执行。")
                    }
                    val requiresAccessibility =
                        AgentToolRequirements.requiresAccessibility(toolName)
                    if (
                        !requiresAccessibility &&
                        !AgentOverlayVisibilityPolicy.requiresEntrySurfaceDismissal(toolName)
                    ) {
                        ToolExecutionDecision.Allow
                    } else {
                        val accessibility = if (requiresAccessibility) {
                            io.github.mangi.nexo.agent.accessibility.AgentAccessibilityBridge.isAvailable(appContext)
                        } else {
                            null
                        }
                        when {
                            accessibility == false && !wirelessAdbFallbackAvailable(toolName) -> ToolExecutionDecision.Reject(
                                code = "ACCESSIBILITY_DISCONNECTED",
                                message = "无障碍在取得屏幕操作权后断开，本次未执行；请重新观察，恢复等待将释放操作权。",
                            )
                            entrySurfaceGuard?.dismissOnce() == false ->
                                ToolExecutionDecision.Reject(
                                    code = "ENTRY_SURFACE_NOT_READY",
                                    message = "入口窗口关闭未完成；本次工具未执行，请勿在当前任务中重复调用",
                                )
                            else -> ToolExecutionDecision.Allow
                        }
                    }
                },
                skillIndexService = skillIndexService,
                skillLoader = skillLoader,
                skillResourceReader = skillResourceReader,
                githubSkillSource = githubSkillSource,
                skillPackageInstaller = skillPackageInstaller,
                runAvailableSkillIds = skillContext.installedSkills.mapTo(mutableSetOf()) { it.id },
                pendingSkillConflict = pendingSkillConflict,
                virtualDisplayEnabled = { currentPermissions().virtualDisplay },
            )
            toolExecutor = executor
            val bindings = mcpSnapshot.bindings() + apiSnapshot.bindings(appContext) + a2aSnapshot.bindings(appContext) +
                packageSnapshot.bindings(appContext) + dshSnapshot.bindings(appContext)
            val externalTools = JSONArray().also { tools ->
                bindings.forEach { binding ->
                    for (i in 0 until binding.schemas.length()) tools.put(binding.schemas.getJSONObject(i))
                }
            }
            val runHosts = io.github.mangi.nexo.agent.capability.NexoRunHosts(NexoCapabilityDirectory.get(appContext),
                bindings,
                localHosts = listOf(executor.linuxHost(NexoCapabilityDirectory.get(appContext))),
                captureResult = { call, result -> io.github.mangi.nexo.data.repository.RunArtifactCapture.externalResult(appContext, call, result,
                    when { meetingId != null -> "meeting"; conversationId != null -> "conversation"; taskId != null -> "task"; else -> null },
                    meetingId ?: conversationId ?: taskId) },
                beforeDispatch = checkDispatch@ { call ->
                    if ((RuntimeInvocationScope.controller ?: runController).instructionsPending) {
                        return@checkDispatch deferredForSteering(call)
                    }
                    val code = when {
                        System.currentTimeMillis() >= grantExpiresAt() -> "GRANT_EXPIRED"
                        !currentRunToolPolicy().isAllowed(call.name) ->
                            "TOOL_NOT_ALLOWED_BY_RUNTIME_POLICY"
                        authorizedModes[call.id]?.let { it != runBlocking { io.github.mangi.nexo.agent.permission.AgentPermissionPolicy.effectiveMode(runController) } } == true ->
                            "APPROVAL_POLICY_CHANGED"
                        else -> null
                    }
                    code?.let { AgentModelClient.ToolResult(JSONObject().put("ok", false).put("code", it)
                        .put("message", "等待期间工具授权已变化，本次未执行").toString()) }
                })
            runController.bindHostSnapshot { JSONArray(runHosts.snapshot()) }
            val routingExecutor = RoutingToolExecutor(
                local = executor,
                providers = listOf(
                    runHosts,
                ),
            )
            toolExecutor = routingExecutor
            toolsBinding = runController.register(routingExecutor::close)
            timing.preparationFinished(skillContext.installedSkills.size)
            val historyTool = conversationId?.let { id ->
                ConversationHistoryTool.forRun(request.runId, runController) {
                    val checkpoint = runBlocking { NexoDatabase.get(appContext).conversationDao().contextCheckpoint(id) }
                    val journal = AgentConversationCodec.decodeTranscript(checkpoint?.journalJson)
                        .ifEmpty { AgentConversationCodec.decodeTranscript(checkpoint?.historyJson) }
                    journal + session.transcript
                }
            }
            val subagentAllowed = {
                request.config.subagentTools && currentPermissions().subagentTools
            }
            var additionalToolSchemas = emptyMap<String, JSONObject>()
            fun authorizeToolCall(call: AgentModelClient.ToolCall, controller: AgentRunController = runController): AgentModelClient.ToolResult? {
                controller.throwIfCancelled()
                if (simpleChatMode) return AgentModelClient.ToolResult(
                    JSONObject().put("ok", false).put("code", "SIMPLE_MODE_TOOLS_DISABLED")
                        .put("message", "当前处于简单模式（纯聊天），不允许调用任何工具").toString(),
                )
                if (controller.instructionsPending) return deferredForSteering(call)
                if (controller.approvalPolicy == null) controller.bindApprovalPolicy(approvalPolicy,
                    runController.approvalReviewer, approvalSession)
                if (call.name == "skills_read") {
                    val identifier = runCatching {
                        JSONObject(call.argumentsJson.ifBlank { "{}" }).optString("skillId")
                    }.getOrDefault("")
                    skillCoordination.blockFor(identifier)?.let { blocked ->
                        return AgentModelClient.ToolResult(
                            JSONObject()
                                .put("ok", false)
                                .put("code", blocked.code)
                                .put("message", blocked.message)
                                .toString(),
                        )
                    }
                }
                if (!memoryToolAvailable(call.name)) return AgentModelClient.ToolResult(JSONObject().put("ok", false)
                    .put("code", "MEMORY_SCOPE_UNAVAILABLE").put("message", "当前运行没有可用的记忆权限").toString(), sensitive = true)
                if (!currentRunToolPolicy(controller).isAllowed(call.name)) {
                    return AgentModelClient.ToolResult(JSONObject().put("ok", false)
                        .put("code", "TOOL_NOT_ALLOWED_BY_RUNTIME_POLICY").put("message", "工具不在本次运行权限范围内").toString())
                }
                if (!runHosts.isAvailable(call.name)) return AgentModelClient.ToolResult(JSONObject().put("ok", false)
                    .put("code", "HOST_TOOL_UNAVAILABLE").put("message", "该外部工具已停用或连接配置已变化").toString())
                val arguments = if (call.invalidArgumentShape) null else {
                    runCatching { JSONObject(call.argumentsJson.ifBlank { "{}" }) }.getOrNull()
                }
                if (arguments == null) return AgentModelClient.ToolResult(JSONObject().put("ok", false)
                    .put("code", "INVALID_TOOL_ARGUMENT").put("argument_error", "not_object")
                    .put("message", "工具参数必须是完整的 JSON object，请按该工具的定义重新生成参数。").toString())
                if ((recoveredInput?.uncertainTools?.isNotEmpty() == true ||
                        (recoveredInput != null && !safeInputReplay && canonicalRun.mode !in setOf(
                            io.github.zhh_lgtm.nexo.kernel.api.RunMode.CHAT,
                            io.github.zhh_lgtm.nexo.kernel.api.RunMode.SIMPLE,
                        ))) &&
                    call.name != "request_user_input" &&
                    runHosts.descriptor(call.name, arguments)?.effectClass != io.github.zhh_lgtm.nexo.kernel.api.EffectClass.READ) {
                    return AgentModelClient.ToolResult(JSONObject().put("ok", false).put("code", "RECOVERY_EFFECT_VERIFICATION_REQUIRED")
                        .put("message", "中断批次含执行状态未知的操作，本次恢复仅核对资料和整理答复；需用户检查后另行明确下达操作，未重放副作用").toString())
                }
                recoveredInput?.settledReplayDenial(
                    call,
                    runHosts.descriptor(call.name, arguments)?.effectClass
                        ?: io.github.mangi.nexo.agent.capability.NexoToolEffectClassifier.classify(call.name),
                )?.let { return it }
                // Execution-side hard stop: an inbound A2A call that already settled before an
                // owner approval must never run a second time, even with identical arguments.
                if (controller.isSettledA2ACall(
                        call.name,
                        runHosts.descriptor(call.name, arguments)?.effectClass
                            ?: io.github.mangi.nexo.agent.capability.NexoToolEffectClassifier.classify(call.name),
                        io.github.mangi.nexo.agent.capability.A2AToolCallIdentity.canonicalArgumentsDigest(call.argumentsJson),
                    )
                ) {
                    return AgentModelClient.ToolResult(
                        JSONObject()
                            .put("ok", false)
                            .put("code", "A2A_ALREADY_SETTLED")
                            .put("status", "already_settled")
                            .put("message", "该调用在本机审批前已经执行；为避免重复副作用，本次未再次执行。")
                            .toString(),
                    )
                }
                if (!runHosts.isAvailable(call.name, arguments)) return AgentModelClient.ToolResult(JSONObject().put("ok", false)
                    .put("code", "HOST_TOOL_UNAVAILABLE").put("message", "所选 Linux 环境未就绪、权限已变化或连接不可用，本次未执行").toString())
                val authorization = runBlocking(RuntimeInvocationScope.coroutineContext()) {
                    NexoExecutionGate.authorize(
                        context = appContext, request = request, toolName = call.name, arguments = arguments,
                        controller = controller, grantExpiresAt = grantExpiresAt(),
                        inputSchema = runHosts.schema(call.name) ?: additionalToolSchemas[call.name],
                        toolDescriptor = runHosts.descriptor(call.name, arguments), toolHostId = runHosts.hostId(call.name, arguments),
                        workflowScopeId = conversationId ?: meetingId ?: taskId,
                        toolCallId = call.id,
                        resolveRecipient = { runHosts.recipientDigest(call.name) },
                        onSensitiveEgressApproved = { runHosts.approveSensitiveEgress(controller, call.id, it) },
                    )
                }
                if (authorization is io.github.zhh_lgtm.nexo.application.api.CapabilityAuthorization.Denied) {
                    return AgentModelClient.ToolResult(JSONObject().put("ok", false)
                        .put("code", authorization.code).put("message", authorization.reason).toString())
                }
                controller.throwIfCancelled()
                if (controller.instructionsPending) return deferredForSteering(call)
                if (selectedSkillPolicy?.isAllowed(call.name) == false) {
                    return AgentModelClient.ToolResult(JSONObject().put("ok", false).put("code", "SKILL_POLICY_REVOKED").toString())
                }
                if (!currentRunToolPolicy(controller).isAllowed(call.name)) {
                    return AgentModelClient.ToolResult(JSONObject().put("ok", false)
                        .put("code", "TOOL_NOT_ALLOWED_BY_RUNTIME_POLICY").toString())
                }
                authorizedModes[call.id] = runBlocking { io.github.mangi.nexo.agent.permission.AgentPermissionPolicy.effectiveMode(controller) }
                return null
            }
            val executionAudit = AgentToolExecutionAudit(approvalStore)
            val subagentExecutor = SubagentExecutor(
                conversationKey = browserKey,
                parentController = runController,
                promptScope = promptScope,
                configProvider = { profileName, explicitProviderId, explicitModelId, explicitReasoningEffort, estimatedInputTokens ->
                    val resolved = runBlocking {
                        RuntimeConfigRepository.subagentRuntimeConfig(
                            primaryConfig = if (request.operation == AgentRuntimeWire.OP_PACKAGE_ACTION)
                                requireNotNull(RuntimeConfigRepository.currentRuntimeConfig()) { "请先配置模型，插件模型调用未启动" } else request.config,
                            profileName = profileName,
                            explicitProviderId = explicitProviderId,
                            explicitModelId = explicitModelId,
                            explicitReasoningEffort = explicitReasoningEffort,
                            allowCandidateRouting = true,
                            estimatedInputTokens = estimatedInputTokens,
                        )
                    }
                    resolved.copy(
                        config = AgentRuntimePolicy.constrain(resolved.config, currentPermissions()),
                    )
                },
                capabilitiesProvider = { AgentToolCapabilities.capture(appContext) },
                baseToolExecutor = AgentModelClient.ToolExecutor { call ->
                    val owner = requireNotNull(RuntimeInvocationScope.controller)
                    val childRunId = requireNotNull(owner.executionIdentity).runId.value
                    executionAudit.execute(childRunId, owner, call) { onDispatch ->
                        if (call.name == AgentConversationToolCatalog.READ_HISTORY && historyTool != null) {
                            onDispatch(call, "conversation-history")
                            historyTool.execute(call)
                        } else {
                            val arguments = runCatching { JSONObject(call.argumentsJson) }.getOrElse { JSONObject() }
                            onDispatch(call, runHosts.hostId(call.name, arguments).value)
                            routingExecutor.execute(call)
                        }
                    }
                },
                authorizeChildTool = { call, childController ->
                    runBudgetGuard.beforeChildToolCall(runController)
                    childController.workflowPolicy = workflowPolicy
                    authorizeToolCall(call, childController)
                },
                recordRejectedChildTool = { call, childController ->
                    val childRunId = requireNotNull(childController.executionIdentity).runId.value
                    executionAudit.rejected(childRunId, childController, call)
                },
                childExecutionFactory = session::openChildExecution,
                skillContext = skillContext,
                memoryContext = memoryContext,
                memoryContextForTask = { query, window ->
                    if (roleplayContext != null) AgentMemoryContext.DISABLED else runBlocking {
                        io.github.mangi.nexo.agent.memory.TaskMemoryContextLoader.build(appContext, memoryScopes, query, window)
                    }
                },
                mcpTools = externalTools,
                executionContext = executor.terminalExecutionContext,
                metricsScope = session.telemetry?.scope,
                inheritedToolPolicy = currentRunToolPolicy(),
                currentToolPolicy = { currentRunToolPolicy() },
                capabilityDirectory = runHosts,
                toolAvailable = runHosts::isAvailable,
                allowHighRiskTools = request.handoff?.source != "a2a",
                extensionsFactory = { child, native, model -> io.github.mangi.nexo.agent.packages.PackageHookChain.load(appContext, child,
                    conversationId ?: meetingId, model, native = native,
                    readAllowed = { name, args -> runHosts.descriptor(name, args)?.effectClass == io.github.zhh_lgtm.nexo.kernel.api.EffectClass.READ }) },
                onProgress = { progressEvent ->
                    acceptEvent(
                        session,
                        progressEvent,
                        archivedEvents,
                        entrySurfaceGuard,
                        checkpointRecorder,
                    )
                },
            )
            val subagentSettings = runBlocking { RuntimeConfigRepository.subagentSettings() }
            val subagentParallelism = subagentSettings.resolvedMaxParallelAgents
            val plugin2Runtime = io.github.mangi.nexo.agent.plugin2.Plugin2RuntimeManager.get(appContext)
            val plugin2Tools = if (!simpleChatMode && !runController.isOnDeviceOnly && request.operation == AgentRuntimeWire.OP_CHAT && request.config.supportsTools) {
                plugin2Runtime.store.activeTools().associateBy { it.qualifiedName }
            } else emptyMap()
            val runTools = if (simpleChatMode) JSONArray() else JSONArray().also { tools ->
                for (i in 0 until externalTools.length()) tools.put(externalTools.getJSONObject(i))
                if (subagentAllowed()) AgentSubagentToolCatalog.appendSchemas(tools, maxParallelAgents = subagentParallelism)
                if (historyTool != null) tools.put(AgentConversationToolCatalog.schema())
                if (characterMemoryTools != null && memoryEnabled) CharacterMemoryTools.appendSchemas(tools)
                if (memoryToolAvailable("memory_search")) tools.put(MemorySearchTool.schema())
                plugin2Tools.values.forEach { entry ->
                    tools.put(
                        JSONObject()
                            .put("type", "function")
                            .put(
                                "function",
                                JSONObject()
                                    .put("name", entry.qualifiedName)
                                    .put("description", "[插件 ${entry.plugin.manifest.name.resolve()}] ${entry.tool.description.resolve()}")
                                    .put("parameters", entry.schemaJson),
                            ),
                    )
                }
            }
            additionalToolSchemas = buildMap {
                for (index in 0 until runTools.length()) {
                    val function = runTools.getJSONObject(index).getJSONObject("function")
                    put(function.getString("name"), function.getJSONObject("parameters"))
                }
            }
            fun a2aToolEffect(call: AgentModelClient.ToolCall): io.github.zhh_lgtm.nexo.kernel.api.EffectClass {
                val args = runCatching { JSONObject(call.argumentsJson.ifBlank { "{}" }) }.getOrNull()
                return args?.let { runHosts.descriptor(call.name, it)?.effectClass }
                    ?: io.github.mangi.nexo.agent.capability.NexoToolEffectClassifier.classify(call.name)
            }
            fun a2aToolDigest(call: AgentModelClient.ToolCall): String =
                io.github.mangi.nexo.agent.capability.A2AToolCallIdentity.canonicalArgumentsDigest(call.argumentsJson)
            fun recordSettledA2AToolCall(call: AgentModelClient.ToolCall) {
                if (!runController.isRemoteA2AInbound) return
                // Any returned ToolResult means the executor was entered. Failures and unknown
                // results can still have changed state, so they count as settled too. The call
                // waiting at the approval gate throws before returning and is never recorded.
                runController.recordSettledA2AToolCall(call.name, a2aToolEffect(call), a2aToolDigest(call))
            }
            fun executeRoutedToolCall(
                call: AgentModelClient.ToolCall,
                onDispatch: (AgentModelClient.ToolCall, String) -> Unit,
            ): AgentModelClient.ToolResult {
                val denied = authorizeToolCall(call)
                packageHooks.permissionChecked(call, denied == null)
                if (denied == null) packageHooks.toolStarting(call)
                if (denied != null) return denied
                if (call.name in AgentSubagentToolCatalog.names) {
                    return if (!subagentAllowed()) {
                        AgentModelClient.ToolResult(
                            JSONObject()
                                .put("ok", false)
                                .put("code", "SUBAGENT_DISABLED")
                                .put("message", "Subagent 权限已关闭")
                                .toString(),
                        )
                    } else if (call.name == AgentSubagentToolCatalog.PROFILE_TOOL_NAME) {
                        onDispatch(call, "subagent")
                        subagentExecutor.executeProfileManagement(call)
                    } else {
                        onDispatch(call, "subagent")
                        subagentExecutor.execute(call.round, call)
                    }
                }
                if (call.name == AgentConversationToolCatalog.READ_HISTORY && historyTool != null) {
                    onDispatch(call, "conversation-history")
                    return historyTool.execute(call)
                }
                if (call.name in CharacterMemoryTools.NAMES && characterMemoryTools != null) {
                    onDispatch(call, "character-memory")
                    return characterMemoryTools.execute(call)
                }
                if (call.name in AgentLearningTools.NAMES) {
                    return AgentModelClient.ToolResult(
                        JSONObject().put("ok", false).put("code", "LEARNING_DISABLED")
                            .put("message", "旧经验工具已停用，请使用记忆工具或 Skill").toString())
                }
                if (call.name == "memory_search" && roleplayContext == null && memoryEnabled) {
                    onDispatch(call, "memory")
                    return memorySearch.execute(call)
                }
                val plugin2Entry = plugin2Tools[call.name]
                if (plugin2Entry != null) {
                    return runBlocking(RuntimeInvocationScope.coroutineContext(runController)) {
                        val rawArgs = runCatching { JSONObject(call.argumentsJson) }.getOrElse { JSONObject() }
                        val before = plugin2Runtime.dispatchToolBefore(plugin2Entry, rawArgs)
                        if (before.optBoolean("_cancelled", false)) {
                            AgentModelClient.ToolResult(
                                JSONObject()
                                    .put("ok", false)
                                    .put("code", "PLUGIN2_HOOK_CANCELLED")
                                    .put("message", before.optString("_reason", "被插件拦截"))
                                    .toString(),
                            )
                        } else {
                            val effectiveArgs = before.optJSONObject("arguments") ?: rawArgs
                            val finalCall = plugin2EffectiveCall(call, effectiveArgs)
                            if (finalCall !== call) {
                                authorizeToolCall(finalCall)?.let { return@runBlocking it }
                            }
                            runController.throwIfCancelled()
                            if (runController.instructionsPending) return@runBlocking deferredForSteering(finalCall)
                            onDispatch(finalCall, runHosts.hostId(finalCall.name)?.value ?: "plugin2")
                            val out = runCatching {
                                plugin2Runtime.invokeHandler(plugin2Entry.plugin.id, plugin2Entry.tool.handler, effectiveArgs,
                                    expectedRecord = plugin2Entry.plugin)
                            }.getOrElse { err ->
                                if (err is AgentRunPauseException || err is AgentRunCancelledException ||
                                    err is kotlinx.coroutines.CancellationException) throw err
                                JSONObject().put("ok", false).put("error", err.message ?: "PLUGIN2_TOOL_ERROR").apply {
                                    if (err is io.github.mangi.nexo.agent.plugin2.Plugin2CallUnconfirmed) {
                                        put("code", "ACTION_OUTCOME_UNKNOWN")
                                        put("outcome_unknown", true)
                                    }
                                }
                            }
                            plugin2Runtime.dispatchToolAfter(plugin2Entry, out)
                            AgentModelClient.ToolResult(out.toString())
                        }
                    }
                }
                val routedArguments = runCatching { JSONObject(call.argumentsJson) }.getOrElse { JSONObject() }
                onDispatch(call, runHosts.hostId(call.name, routedArguments).value)
                return routingExecutor.execute(call).also { result ->
                    if (call.name == "skills_read") runCatching { JSONObject(result.content) }.getOrNull()
                        ?.takeIf { it.optBoolean("ok") }?.optString("id")?.takeIf(String::isNotBlank)?.let { id ->
                            usedSkillIds.add(id)
                            val recipe = runBlocking { io.github.mangi.nexo.agent.skill.SkillEvolution.runtimeRecipe(appContext, id) }
                            val declaredTools = runBlocking(kotlinx.coroutines.Dispatchers.IO) {
                                skillIndexService.findInstalledSkill(id)
                            }?.declaration?.allowedTools.orEmpty()
                            val allowedTools = (
                                recipe?.tools?.lines()?.filter(String::isNotBlank).orEmpty() +
                                    declaredTools
                                ).distinct()
                            skillEvidenceTools = allowedTools
                            if (allowedTools.isNotEmpty()) {
                                val skillPolicy = AgentToolPolicy(
                                    allowedTools + SkillCoordination.controlTools(),
                                )
                                selectedSkillPolicy = selectedSkillPolicy?.union(skillPolicy) ?: skillPolicy
                            }
                        }

                }
            }
            val routedRunToolExecutor = AgentModelClient.ToolExecutor { requestedCall ->
                val call = RunToolArguments.bindExplicitFile(requestedCall, promptScope.explicitFilePaths)
                executionAudit.execute(canonicalRun.runId.value, runController, call, ::recordSettledA2AToolCall) { onDispatch ->
                    executeRoutedToolCall(call, onDispatch)
                }
            }
            val runToolExecutor = AgentModelClient.ToolExecutor { call ->
                RuntimeInvocationScope.withController(runController) {
                    RuntimeInvocationScope.withNestedTools(AgentModelClient.ToolExecutor { nested ->
                        runBudgetGuard.beforeToolCall()
                        routedRunToolExecutor.execute(nested)
                    }) {
                        val invoke = { packageHooks.executeTool(call) { routedRunToolExecutor.execute(call) } }
                        val invocation = RuntimeInvocationScope.toolInvocation
                        if (call.name == "nexo_control" && invocation?.callId == call.id && invocation.hasLazyDiscovery) {
                            RuntimeInvocationScope.withWorkshopPublisher({ record ->
                                val tool = PackageRunSnapshot.toolName(record.id, record.tools.single())
                                when {
                                    System.currentTimeMillis() >= grantExpiresAt() ||
                                        !currentRunToolPolicy().isAllowed(tool) ||
                                        !currentRunToolPolicy().allowsToolDiscovery(NexoToolDiscoveryCatalog.NAMES) -> "run_policy"
                                    else -> PackageRunSnapshot.registerPublishedWorkshop(appContext, runHosts, record)
                                }
                            }, invoke)
                        } else invoke()
                    }
                }
            }
            if (request.operation == AgentRuntimeWire.OP_CHAT) packageHooks = io.github.mangi.nexo.agent.packages.PackageHookChain.load(appContext,
                runController, conversationId ?: meetingId, request.config.model,
                native = AgentModelClient.ToolExecutor { call ->
                    runBudgetGuard.beforeToolCall()
                    io.github.mangi.nexo.agent.packages.PackageHookToolReceipts.execute(call, runToolExecutor) { event ->
                        acceptEvent(session, event, archivedEvents, entrySurfaceGuard, checkpointRecorder)
                    }
                },
                readAllowed = { name, args -> runHosts.descriptor(name, args)?.effectClass == io.github.zhh_lgtm.nexo.kernel.api.EffectClass.READ })
            fun modelToolAvailable(name: String): Boolean {
                if (simpleChatMode) return false
                val plugin = plugin2Tools[name]
                return memoryToolAvailable(name) && runHosts.isAvailable(name) &&
                    (plugin == null || io.github.mangi.nexo.agent.plugin2.Plugin2ToolCatalog.isCurrent(plugin, plugin2Runtime.store))
            }
            val lazyToolCatalog = if (
                !simpleChatMode && request.config.supportsTools && !request.config.isEmbeddedLocalTextModel()
            ) {
                NexoLazyToolCatalog(
                    directory = runHosts,
                    toolAllowed = { toolName ->
                        currentRunToolPolicy().isAllowed(toolName) && modelToolAvailable(toolName)
                    },
                    discoveryAllowed = {
                        currentRunToolPolicy().allowsToolDiscovery(NexoToolDiscoveryCatalog.NAMES)
                    },
                    authorize = { descriptor ->
                        NexoCapabilityPolicyAdapter.authorize(
                            descriptor = descriptor,
                            capabilities = AgentToolCapabilities.capture(appContext),
                            taskId = canonicalRun.runId.value,
                            highRiskApproved = request.handoff?.source != "a2a",
                            validUntil = grantExpiresAt(),
                            resolvedHostId = runHosts.hostId(descriptor.id),
                        )
                    },
                    additionalSchemas = runTools,
                    registeredSchema = runHosts::modelSchema,
                    validUntil = grantExpiresAt(),
                    validUntilProvider = ::grantExpiresAt,
                    initialToolIds = buildSet {
                        if (skillContext.installedSkills.isNotEmpty()) add("skills_read")
                        if (uiPayload != null && request.operation == AgentRuntimeWire.OP_CHAT &&
                            recoveredInput == null && roleplayContext == null && request.config.terminalTools) {
                            val input = io.github.mangi.nexo.agent.model.AgentFileReferencePromptCodec.parse(request.prompt)
                            if (io.github.mangi.nexo.agent.model.AgentPromptBuilder.isMediaProcessingTask(input.request)) add("terminal")
                            if (input.references.isNotEmpty() || canonicalRun.projectId != null) {
                                add("read_file")
                                add("list_directory")
                                add("grep_files")
                            }
                        }
                        if (memoryEnabled && memoryScopes.isNotEmpty()) add("memory_get")
                        // A user's normal request to remember should not cost an extra discovery round.
                        if (memoryEnabled && trustedMemoryTurn) add("memory_write")
                        if (request.operation == AgentRuntimeWire.OP_CHAT && request.handoff == null &&
                            request.modelSessionId == AgentRuntimeWire.SOFTWARE_BUTLER_SESSION_ID) add("nexo_control")
                    },
                )
            } else {
                null
            }
            val fallbackProgress = ModelFallbackProgress()
            val compactionConfig = runBlocking(kotlinx.coroutines.Dispatchers.IO) {
                val meetingRoomId = request.promptScope.meetingRoomId.takeIf(String::isNotBlank)
                val conversationId = request.promptScope.conversationId.takeIf(String::isNotBlank)
                    ?: request.handoff?.takeIf { it.source == AgentRuntimeWire.AGENT_UI_HANDOFF_SOURCE }
                        ?.let { AgentUiHandoffPayload.from(it.payload).conversationId }
                        ?.takeIf(String::isNotBlank)
                val scopedBinding = meetingRoomId?.let {
                    io.github.mangi.nexo.fork.meeting.MeetingRepository.roomCompactionBinding(appContext, it)
                } ?: conversationId?.let {
                    io.github.mangi.nexo.fork.conversations.ConversationExtensionRepository
                        .compactionBinding(appContext, it)
                }
                RuntimeConfigRepository.compactionRuntimeConfig(request.config, scopedBinding)
            }
            fun completeWith(originalConfig: AgentModelClient.ModelConfig, retryInOrder: Boolean = false): AgentModelClient.ModelResponse.Text {
                val baseConfig = if (simpleChatMode) {
                    originalConfig.copy(
                        supportsTools = false,
                        terminalTools = false,
                        browserTools = false,
                        deviceDirectTools = false,
                        deviceSensitiveReadTools = false,
                        deviceSensitiveActionTools = false,
                        subagentTools = false,
                        hostedWebSearchEnabled = false,
                        supportsSearchSuggestions = false,
                    )
                } else originalConfig
                val config = baseConfig.copy(systemPrompt = NexoMemoryWorkspace.applyPersona(baseConfig.systemPrompt, personaStyle))
                recoveredInput?.takeIf { it.mcpContinuationId != null }?.let { recovery ->
                    check(canonicalRun.mode in setOf(
                        io.github.zhh_lgtm.nexo.kernel.api.RunMode.CHAT,
                        io.github.zhh_lgtm.nexo.kernel.api.RunMode.SIMPLE,
                    ) || safeInputReplay) {
                        "WORKFLOW_CONTEXT_UNVERIFIED_FOR_MCP_RECOVERY"
                    }
                    val continuationId = requireNotNull(recovery.mcpContinuationId)
                    val origin = recovery.mcpOriginRunId ?: recovery.originalRunId
                    val originalCall = io.github.mangi.nexo.agent.mcp.McpContinuationRecovery.recoveryCall(
                        appContext, continuationId, origin, recovery.toolCallId, runController.dataBoundary,
                        allowSensitiveResume = runController.isLocalFullAccess)
                    check(originalCall.id == recovery.toolCallId && originalCall.name == recovery.toolName) { "MCP续传工具归属不匹配" }
                    val blocked = authorizeToolCall(originalCall, runController)
                    check(blocked == null) { "MCP续传未获得当前工具授权，未发送续传请求；已保存用户回答" }
                    runBudgetGuard.beforeToolCall()
                    acceptEvent(session, AgentEvent.ToolStarted(1, originalCall.id, originalCall.name, "从已保存的MCP请求状态续传"),
                        archivedEvents, entrySurfaceGuard, checkpointRecorder)
                    val actual = RuntimeInvocationScope.withController(runController) {
                        RuntimeInvocationScope.withToolInvocation(RuntimeInvocationScope.ToolInvocation(originalCall.id, originalCall.name,
                            config.providerId, config.model, AgentConversationCodec.encodeTranscriptForStorage(recovery.messages))) {
                            val resumed = io.github.mangi.nexo.agent.mcp.McpContinuationRecovery.resume(appContext,
                                continuationId, origin, recovery.toolCallId, requireNotNull(recovery.mcpInputRequestId),
                                recovery.mcpInputPage, recovery.answerResult)
                            io.github.mangi.nexo.data.repository.RunArtifactCapture.externalResult(appContext, originalCall, resumed,
                                when { meetingId != null -> "meeting"; conversationId != null -> "conversation"; taskId != null -> "task"; else -> null },
                                meetingId ?: conversationId ?: taskId)
                        }
                    }
                    val dataBoundary = runController.dataBoundary
                    dataBoundary.recordResult(originalCall.name, actual)
                    val receipt = AgentModelClient.ConversationMessage("tool", actual.content,
                        toolCallId = recovery.toolCallId, dataOrigins = dataBoundary.originNames())
                    var continued = io.github.mangi.nexo.agent.model.AgentToolBatchRecovery.completeInterrupted(recovery.messages + receipt)
                    if (actual.images.isNotEmpty() && config.supportsImageInput) continued = continued +
                        AgentConversationCodec.fromJsonObject(AgentConversationCodec.userMessage("MCP续传返回的真实工具观察图片", actual.images))
                    recoveredInput = recovery.copy(messages = continued, mcpContinuationId = null)
                    acceptEvent(session, AgentEvent.ToolFinished(1, originalCall.id, originalCall.name,
                        "MCP续传已返回真实工具结果", actual.images.size, actual.images.sumOf { it.bytes },
                        success = runCatching { JSONObject(actual.content).optBoolean("ok", true) }.getOrDefault(true),
                        artifacts = actual.artifacts), archivedEvents, entrySurfaceGuard, checkpointRecorder)
                }
                currentModel.set(config)
                session.telemetry?.modelAttempt(config)
                if (!runController.isOnDeviceOnly && plugin2Runtime.store.listOperational().any { rec ->
                        rec.manifest.contributes.hooks.any {
                            it.event == io.github.mangi.nexo.agent.plugin2.Plugin2HookEvents.AGENT_RUN_STARTED && it.mode == "observe"
                        }
                    }
                ) {
                    runCatching {
                        runBlocking(RuntimeInvocationScope.coroutineContext(runController)) {
                            kotlinx.coroutines.withTimeoutOrNull(1_500L) {
                                plugin2Runtime.dispatchObserveHook(
                                    io.github.mangi.nexo.agent.plugin2.Plugin2HookEvents.AGENT_RUN_STARTED,
                                    JSONObject().put("runId", request.runId).put("model", config.model),
                                )
                            }
                        }
                    }
                }
                return AgentModelClient.complete(
                    config = config,
                    compactionConfig = compactionConfig,
                    metricsScope = session.telemetry?.scope,
                    sessionId = request.effectiveModelSessionId,
                    operationId = request.runId,
                    initialUserMessageId = uiPayload?.promptMessageId(request.runId) ?: "user-${request.runId}",
                    initialSourcePluginIds = uiPayload?.let {
                        it.sourcePluginIds + it.promptSupplement?.sourcePluginIds.orEmpty()
                    }.orEmpty(),
                    initialSourcePluginRequestIds = uiPayload?.promptSourcePluginRequestIds.orEmpty(),
                    initialSupplementIndex = uiPayload?.lastSupplementIndex ?: request.handoff?.payload
                        ?.let { AgentExternalArchivePayload.from(it)?.supplements?.maxOfOrNull { supplement -> supplement.index } } ?: 0,
                    roleplayContext = roleplayContext,
                    rewriteReply = request.operation == AgentRuntimeWire.OP_REWRITE_REPLY,
                    compactOnly = request.operation == AgentRuntimeWire.OP_COMPACT,
                    compactionSelection = request.compactionSelection,
                    compactionSelections = request.compactionSelections,
                    onContextSnapshot = { snapshot ->
                        // 压缩会把历史里的记忆写入摘要掉，下一轮需要重新注入最新记忆。
                        ConversationMemoryPins.forget(conversationId)
                        val committed = linkContext(snapshot, request, conversationId, workflowScopeId)
                        AgentRunCheckpointStore.saveContext(appContext, request.runId, committed)
                        session.updateContext(committed)
                    },
                    onTranscript = { transcript ->
                        AgentRunCheckpointStore.saveTranscript(appContext, request.runId, transcript)
                        session.updateTranscript(transcript)
                    },
                    capabilitiesProvider = { AgentToolCapabilities.capture(appContext) },
                    workflowModeInstruction = workflowModeInstruction,
                    prompt = if (recoveredInput != null) "" else request.prompt,
                    assistantScreenContext = request.assistantScreenContext,
                    toolExecutor = runToolExecutor,
                    images = request.images,
                    history = recoveredInput?.messages ?: request.history,
                    runController = runController,
                    skillContext = if (simpleChatMode) SkillContext.EMPTY else skillContext,
                    memoryContext = memoryContext,
                    additionalTools = runTools,
                    lazyToolCatalog = if (simpleChatMode) null else lazyToolCatalog.takeUnless { config.isEmbeddedLocalTextModel() },
                    toolFilter = if (simpleChatMode) { _ -> JSONArray() } else { schemas ->
                        currentRunToolPolicy().filterSchemas(schemas).let { parentFiltered ->
                            val selected = (selectedSkillPolicy ?: AgentToolPolicy.UNRESTRICTED).filterSchemas(parentFiltered)
                            JSONArray().also { visible -> for (i in 0 until selected.length()) {
                                val schema = selected.getJSONObject(i)
                                val name = schema.getJSONObject("function").getString("name")
                                if (modelToolAvailable(name)) visible.put(schema)
                            } }
                        }
                    },
                    executionContext = if (simpleChatMode) null else executor.terminalExecutionContext,
                    initialRound = if (retryInOrder) fallbackProgress.lastRound + 1 else 1,
                    resumeToolResult = recoveredInput != null,
                    simpleChat = simpleChatMode,
                    promptScope = promptScope,
                    runBudget = canonicalRun.budget,
                    budgetGuard = runBudgetGuard,
                    extensions = if (simpleChatMode) AgentRunExtensions.NONE else packageHooks,
                    maxParallelAgents = subagentParallelism,
                    captureModelMedia = { round, files ->
                        RuntimeInvocationScope.withController(runController) {
                            io.github.mangi.nexo.data.repository.RunArtifactCapture.modelResult(appContext, request.runId, round, files,
                                when { meetingId != null -> "meeting"; conversationId != null -> "conversation"; taskId != null -> "task"; else -> null },
                                meetingId ?: conversationId ?: taskId)
                        }
                    },
                ) { event ->
                    if (event is AgentEvent.ToolStarted || event is AgentEvent.ToolFinished) {
                        if (experienceEvents.size >= 100) {
                            experienceTruncated = true
                            experienceEvents.removeAt(0)
                        }
                        experienceEvents.add(event)
                    }
                    fallbackProgress.accept(event)
                    timing.accept(event)
                    acceptEvent(
                        session,
                        event,
                        archivedEvents,
                        entrySurfaceGuard,
                        checkpointRecorder,
                    )
                }
            }
            executionPhase = "execute"
            val completedResponse = trace("Nexo/runtime execution") {
                if (projectReceipt != null || explicitMemoryCommand && (explicitMemoryReceipt != null || !memoryEnabled)) {
                    val text = projectReceipt ?: explicitMemoryReceipt?.message ?: "未保存：没有取得记忆写入回执。"
                    AgentModelClient.ModelResponse.Text(text, transcript = listOf(AgentModelClient.ConversationMessage("assistant", text)))
                } else if (skillDraftCommand) {
                    runController.throwIfCancelled()
                    val text = runBlocking { io.github.mangi.nexo.agent.skill.SkillEvolution.requestDraft(
                        appContext, request.runId, runMemoryScope.key, request.prompt,
                    ) }
                    AgentModelClient.ModelResponse.Text(text, transcript = listOf(AgentModelClient.ConversationMessage("assistant", text)))
                } else {
                    val requiresWorkflowTools = workflowPolicy?.mode in setOf(
                        io.github.zhh_lgtm.nexo.kernel.api.RunMode.PLAN,
                        io.github.zhh_lgtm.nexo.kernel.api.RunMode.GOAL,
                    )
                    if (requiresWorkflowTools && !request.config.supportsTools) {
                        throw AgentModelFailure("WORKFLOW_TOOLS_REQUIRED", false, "计划和持久目标需要支持工具调用的模型，请切换模型后重试。")
                    }
                    if (request.operation == AgentRuntimeWire.OP_PACKAGE_ACTION) RuntimePackageActions.execute(request, runToolExecutor,
                        runBudgetGuard, runController, runHosts::contains) { event -> acceptEvent(session, event, archivedEvents, entrySurfaceGuard, checkpointRecorder) }
                    else {
                        OrderedModelFallback.run(
                            primary = request.config,
                            trackedFailureType = AgentModelExecutionException::class.java,
                            progress = fallbackProgress.state,
                            eligibleRun = {
                                request.operation == AgentRuntimeWire.OP_CHAT && recoveredInput == null &&
                                    request.handoff?.source in setOf(AgentRuntimeWire.AGENT_UI_HANDOFF_SOURCE,
                                        AgentRuntimeWire.MEETING_HANDOFF_SOURCE, "scheduled_task") &&
                                    packageHooks === AgentRunExtensions.NONE && !runController.isCancelled &&
                                    (runController.isLocalFullAccess ||
                                        io.github.mangi.nexo.agent.model.AgentModelFallbackPolicy.allowsAutomaticAlternate(
                                            runController.dataBoundary, request.history,
                                        ))
                            },
                            hasTranscript = { it.transcript.isNotEmpty() },
                            routeRequirements = {
                                val fallbackHistory = if (runController.isOnDeviceOnly) request.history
                                    else io.github.mangi.nexo.agent.model.ChatHistoryPrivacy.cloudHistory(request.history)
                                ModelCandidateRouteRequest(
                                    estimatedInputTokens = ContextBudgetPolicy.estimateTextTokens(request.prompt) +
                                        ContextBudgetPolicy.estimateTextTokens(request.config.systemPrompt) +
                                        ContextBudgetPolicy.estimateMessages(fallbackHistory) +
                                        ContextBudgetPolicy.estimateImages(request.images.size),
                                    requiredTools = requiresWorkflowTools || request.config.supportsTools,
                                    requiredVision = request.images.isNotEmpty() || request.config.supportsImageInput &&
                                        fallbackHistory.any { it.contentJson.contains("image", ignoreCase = true) },
                                )
                            },
                            loadCandidates = { requirements ->
                                runBlocking(kotlinx.coroutines.Dispatchers.IO) {
                                    RuntimeConfigRepository.orderedFallbackConfigs(request.config, requirements)
                                }
                            },
                            onLookupFailure = { failure ->
                                AndroidAgentLogger.warn("Ordered fallback unavailable: type=${failure.safeLogType()}")
                            },
                            onFallback = { attempt ->
                                acceptEvent(
                                    session,
                                    AgentEvent.ModelRetryScheduled(attempt.previousRound, attempt.index, attempt.count, 0,
                                        "fallback_${attempt.failureKind.name.lowercase()}"),
                                    archivedEvents, entrySurfaceGuard, checkpointRecorder,
                                )
                            },
                            constrainAlternate = { alternate ->
                                alternate.copy(
                                    contextWindow = listOfNotNull(alternate.knownContextWindow, request.config.knownContextWindow).minOrNull(),
                                    systemPrompt = request.config.systemPrompt,
                                    hostedWebSearchEnabled = alternate.hostedWebSearchEnabled && request.config.hostedWebSearchEnabled,
                                )
                            },
                            complete = ::completeWith,
                        )
                    }
                }
            }
            executionPhase = "finalize"
            response = completedResponse
            val auxiliaryLocalOnly = runController.isOnDeviceOnly ||
                (request.operation == AgentRuntimeWire.OP_CHAT &&
                    io.github.mangi.nexo.agent.model.AuxiliaryHistoryPrivacy.requiresDevice(request.history))
            if (skillDraftCommand) runCatching { runBlocking {
                io.github.mangi.nexo.agent.skill.SkillEvolution.finishDraft(appContext, request.runId, auxiliaryLocalOnly)
            } }.onFailure { AndroidAgentLogger.warn("Skill draft privacy settlement unavailable: type=${it.safeLogType()}") }
            if (projectReceipt == null && !explicitMemoryCommand && !skillDraftCommand && !experienceTruncated && !runController.isCancelled && roleplayContext == null && request.operation == AgentRuntimeWire.OP_CHAT) {
                if (trustedMemoryTurn) runCatching { runBlocking(kotlinx.coroutines.Dispatchers.IO) {
                    NexoMemoryWorkspace.consumeRunFeedback(appContext, canonicalRun.runId.value,
                        LayeredMemoryRouting.experienceScope(subjectMemory), request.prompt, experienceEvents, completed = true)
                } }.onFailure { AndroidAgentLogger.warn("Memory experience capture unavailable: type=${it.safeLogType()}") }
                runCatching { runBlocking { io.github.mangi.nexo.agent.skill.SkillEvolution.capture(
                    appContext, request.runId, io.github.mangi.nexo.agent.skill.SkillEvolution.captureScope(
                        subjectMemory.project?.key, runMemoryScope.key, trustedMemoryTurn && personalMemoryAllowed),
                    request.prompt, experienceEvents, usedSkillIds.toList(), trustedUserTurn = trustedMemoryTurn,
                    onDeviceOnly = auxiliaryLocalOnly) } }
                    .onFailure { AndroidAgentLogger.warn("Skill experience capture unavailable: type=${it.safeLogType()}") }
            }
            AgentRuntimeWire.RunResult(
                runId = request.runId,
                ok = true,
                content = completedResponse.content,
                onDeviceOnly = runController.isOnDeviceOnly,
                reasoningContent = completedResponse.reasoningContent,
                transcript = completedResponse.transcript,
                contextSnapshot = completedResponse.contextSnapshot
                    ?.let { linkContext(it, request, conversationId, workflowScopeId) },
                operation = request.operation,
                rewriteTargetMessageId = request.rewriteTargetMessageId,
            )
        } catch (throwable: Throwable) {
            // 失败时历史是否完整落盘不确定，放弃固定的记忆快照；记忆未变时重新注入的内容逐字节相同。
            ConversationMemoryPins.forget(memoryConversationId)
            cancelled = runController.abortFailure == null && (runController.isCancelled || throwable is AgentRunCancelledException)
            if (!cancelled) {
                AndroidAgentLogger.warnThrottled("runtime_${executionPhase}_${throwable.safeLogType()}") {
                    "Agent runtime failed: phase=$executionPhase type=${throwable.safeLogType()}"
                }
            }
            val modelFailure = throwable as? AgentModelExecutionException
            // try 内的会话标识在 catch 作用域不可见；UI 入口可由 handoff 重建同一身份。
            val failureScopeId = memoryConversationId
                ?: request.handoff
                    ?.takeIf { it.source == AgentRuntimeWire.AGENT_UI_HANDOFF_SOURCE }
                    ?.let { AgentUiHandoffPayload.from(it.payload).conversationId }
                    ?.takeIf { it.isNotBlank() }
            val pause = (runController.abortFailure as? AgentRunPauseException)?.pause
                ?: (throwable as? AgentRunPauseException)?.pause
            val failedPolicy = runController.workflowPolicy
            if (failedPolicy != null && failedPolicy.mode !in setOf(
                    io.github.zhh_lgtm.nexo.kernel.api.RunMode.CHAT,
                    io.github.zhh_lgtm.nexo.kernel.api.RunMode.SIMPLE,
                )) {
                val code = (throwable as? AgentModelFailure)?.code ?: (modelFailure?.cause as? AgentModelFailure)?.code
                    ?: (runController.abortFailure as? AgentModelFailure)?.code.orEmpty()
                runCatching {
                    io.github.mangi.nexo.agent.workflow.GoalPlanNotepadStore.get(appContext).interrupt(
                        failedPolicy, if (cancelled) "用户停止了本次运行" else throwable.message.orEmpty(),
                        budget = "BUDGET" in code, input = code == "WORKFLOW_INPUT_UNANSWERED")
                }.onFailure { AndroidAgentLogger.warnThrottled("workflow_interruption_save_failed") { "Unable to save workflow interruption" } }
            }
            val message = if (cancelled) {
                "已停止"
            } else {
                pause?.let { (runController.abortFailure as? AgentRunPauseException)?.message } ?: throwable.message
                    ?: throwable.javaClass.simpleName
            }
            if (cancelled) {
                AndroidAgentLogger.info("Agent runtime stopped")
            } else {
                val requestFailure = modelFailure?.cause as? AgentModelFailure
                AndroidAgentLogger.error(
                    "Agent runtime failed: type=${throwable.safeLogType()}, " +
                        "model_code=${requestFailure?.code.orEmpty()}, " +
                        "cause_type=${requestFailure?.cause?.safeLogType().orEmpty()}",
                    throwable,
                )
                val event = AgentEvent.RunFailed(message)
                runCatching {
                    acceptEvent(
                        session,
                        event,
                        archivedEvents,
                        entrySurfaceGuard,
                        checkpointRecorder,
                    )
                }.onFailure { checkpointFailure ->
                    AndroidAgentLogger.error(
                        "Agent runtime failure checkpoint failed: " +
                            "type=${checkpointFailure.safeLogType()}"
                    )
                    session.emit(event)
                }
            }
            AgentRuntimeWire.RunResult(
                runId = request.runId,
                ok = false,
                content = "",
                error = message,
                failureCode = pause?.let { "A2A_${it.kind}" } ?: (runController.abortFailure as? AgentModelFailure)?.code ?: (modelFailure?.cause as? AgentModelFailure)?.code ?: (throwable as? AgentModelFailure)?.code,
                reasoningContent = modelFailure?.reasoningContent.orEmpty(),
                // A pause ends the run before an answer exists, but the entry surface still needs
                // the incremental messages already produced by this turn. The transcript is local
                // runtime state; callers decide how to store it and never publish it to a peer.
                transcript = modelFailure?.transcript?.takeIf { it.isNotEmpty() }
                    ?: session.transcript,
                contextSnapshot = modelFailure?.contextSnapshot
                    ?.let { linkContext(it, request, failureScopeId, failureScopeId) } ?: session.contextSnapshot,
                operation = request.operation,
                rewriteTargetMessageId = request.rewriteTargetMessageId,
                pause = pause,
            )
        } finally {
            if (recoveredInput != null) runCatching { RecoveredRunInputStore(appContext).use { it.finish(request.runId, response != null) } }
            val preloadedSkill = request.preloadedWorkflowSkill?.takeIf {
                request.handoff?.source == AgentRuntimeWire.SCHEDULED_TASK_HANDOFF_SOURCE
            }
            val usageIds = (usedSkillIds + listOfNotNull(preloadedSkill?.id)).toList()
            val usedSkillsSucceeded = if (usageIds.size == 1 && !experienceTruncated) {
                io.github.mangi.nexo.agent.skill.SkillRunQuality.outcome(
                    response != null, cancelled || runController.isCancelled, experienceEvents, preloadedSkill != null,
                    preloadedSkill?.tools ?: skillEvidenceTools,
                )
            } else null
            runCatching {
                io.github.mangi.nexo.agent.skill.SkillUsageStore(appContext).recordRun(
                    skillIds = usageIds,
                    successful = usedSkillsSucceeded,
                    runId = request.runId,
                )
            }
            runCatching { runBlocking { io.github.mangi.nexo.agent.skill.SkillEvolution.recordUse(appContext, request.runId, usageIds,
                usedSkillsSucceeded) } }
            MemoryAutomationCapture.activeRuns.decrementAndGet()
            runCatching { MemoryAutomationSettingsStore.touch(appContext) }
            runCatching { toolsBinding?.close() }
            runCatching { toolExecutor?.close() }
            runCatching { guiRun?.close() }
            runCatching { browserBinding?.close() }
            runCatching { executionDeadline?.close() }
            runCatching { packageHooks.close() }
        }

        val settlement = RunSettlement.settle(
            surface = RunSettlement.Surface.CONVERSATION,
            result = result,
            response = response,
            isTerminal = { session.isTerminal },
            terminalResult = { session.terminalResult },
            succeeded = AgentRuntimeWire.RunResult::ok,
            snapshotRequest = {
                runCatching { snapshotRequest(request) }.getOrElse { failure ->
                    AndroidAgentLogger.error("Agent runtime request snapshot failed: type=${failure.safeLogType()}")
                    request
                }
            },
            complete = { attempted, persist ->
                trace("Nexo/runtime settlement") { session.complete(attempted, persist) }
            },
            persist = { completed, published ->
                persistArtifacts(completed, published, AgentRunArchiveStore.snapshot(archivedEvents))
            },
            onPersistFailure = {
                AndroidAgentLogger.error("Agent runtime artifact persistence failed: type=${it.safeLogType()}")
            },
            sealCheckpoint = { checkpointRecorder?.seal() },
            onSealFailure = {
                AndroidAgentLogger.error("Agent runtime checkpoint seal failed: type=${it.safeLogType()}")
            },
            cancelled = cancelled,
            archiveCancelled = { attempted ->
                persistArtifacts(snapshotRequest(request), attempted, AgentRunArchiveStore.snapshot(archivedEvents))
            },
            onCancelArchiveFailure = {
                AndroidAgentLogger.error("Agent runtime cancelled result persistence failed: type=${it.safeLogType()}")
            },
        )
        return settlement.toExecutorOutcome(entrySurfaceGuard)
    }

    private fun RunSettlement.Outcome<AgentRuntimeWire.RunResult, AgentRuntimeWire.RunRequest, AgentModelClient.ModelResponse.Text>
        .toExecutorOutcome(entrySurfaceGuard: EntrySurfaceGuard? = null): Outcome =
        Outcome(result, entrySurfaceGuard, completedRequest, response, shouldUpdateHost)

    private fun acceptEvent(
        session: AgentRuntimeSession,
        event: AgentEvent,
        archivedEvents: MutableList<AgentEvent>?,
        entrySurfaceGuard: EntrySurfaceGuard?,
        checkpointRecorder: AgentRunCheckpointRecorder?,
    ) {
        if (event is AgentEvent.PluginUiFrame) { session.emit(event); return }
        checkpointRecorder?.accept(event)
        if (!session.emit(event)) return
        AgentRunArchiveStore.record(archivedEvents, event)
        if (event is AgentEvent.ModelRetryScheduled) {
            AndroidAgentLogger.warn("Agent runtime event: ${event.toLogLine()}")
        } else if (event !is AgentEvent.AssistantBlockDelta) {
            AndroidAgentLogger.debug { "Agent runtime event: ${event.toLogLine()}" }
        }
        runCatching { onAcceptedEvent(event, entrySurfaceGuard) }
            .onFailure { throwable ->
                AndroidAgentLogger.warnThrottled("runtime_event_projection_failed") {
                    "Agent runtime event projection failed: type=${throwable.safeLogType()}"
                }
            }
    }

    /**
     * 四层上下文关联只写标识与游标；作用域无法确定时不写关联，恢复时沿用旧的安全策略。
     * 事件、摘要与工作集正文仍存于原有 store，本链接不复制数据。
     */
    private fun linkContext(
        snapshot: AgentContextSnapshot,
        request: AgentRuntimeWire.RunRequest,
        conversationId: String?,
        workflowScopeId: String?,
    ): AgentContextSnapshot {
        val linked = snapshot.copy(operationId = request.runId)
        val scope = workflowScopeId?.takeIf { it.isNotBlank() } ?: return linked
        val workflow = runCatching {
            io.github.mangi.nexo.agent.workflow.GoalPlanNotepadStore.get(appContext).snapshot(scope)
        }.getOrNull() ?: return linked
        return linked.copy(
            link = AgentContextLink.create(
                runId = request.runId,
                ledgerRunId = NexoRunMapper.canonicalRunId(request.runId).value,
                conversationId = conversationId?.takeIf { it.isNotBlank() } ?: scope,
                scopeId = scope,
                compactedThrough = snapshot.coveredUserTurns,
                messages = snapshot.messages,
                checkpointRef = AgentContextLink.runtimeCheckpointRef(request.runId),
                mode = workflow.mode.name,
                goalId = workflow.goal?.goalId?.value,
                goalRevision = workflow.goal?.revision ?: 0,
                planRevision = workflow.plan?.revision ?: 0,
            ),
        )
    }

    private fun executeDirectMedia(session: AgentRuntimeSession, request: AgentRuntimeWire.RunRequest): Outcome {
        val controller = session.controller
        var toolStarted = false
        var checkpoint: AgentRunCheckpointRecorder? = null
        fun event(value: AgentEvent) {
            acceptEvent(session, value, null, null, checkpoint)
            if (value is AgentEvent.ToolStarted) toolStarted = true
        }
        val result = try {
            val command = RuntimeDirectMediaActions.command(request)
            val canonical = session.executionRequest ?: NexoRunMapper.fromLegacy(request).request
            controller.throwIfCancelled()
            fun subjectExists() = runBlocking(kotlinx.coroutines.Dispatchers.IO) {
                when (command.subject.kind) {
                    ConversationSubject.Kind.CHAT -> NexoDatabase.get(appContext).conversationDao().conversationExists(command.subject.id)
                    ConversationSubject.Kind.MEETING -> io.github.mangi.nexo.fork.meeting.MeetingRepository.room(appContext, command.subject.id).first() != null
                    ConversationSubject.Kind.NEW_CHAT -> false
                }
            }
            if (!subjectExists() || command.subject.kind == ConversationSubject.Kind.CHAT &&
                !runBlocking(kotlinx.coroutines.Dispatchers.IO) {
                    io.github.mangi.nexo.data.repository.ConversationBranchSetupCoordinator.ensure(appContext, command.subject.id)
                }) throw AgentModelFailure("DIRECT_MEDIA_SUBJECT_UNAVAILABLE", false, "媒体请求所属会话不可用。")
            val subjectScope = AgentConversationIdentity.fromHandoff(request.handoff, request.runId)
            val approval = RunApprovalSession(appContext, request.prompt, "conversation:$subjectScope")
            val initialPermission = runBlocking { SettingsDataStore.agentPermissionState() }
            val policy = RunPolicySnapshot(canonical.runId.value, System.currentTimeMillis(), initialPermission.revision,
                initialPermission.mode, request.toolPolicy.intersect(AgentBoundaryStore.load()))
            policy.persistRestriction = { approval.store.rememberPolicy(policy) }
            approval.store.rememberPolicy(policy)
            ActiveRunPolicies.register(policy)
            // No independent model can be called on this route. Smart approval uses its existing
            // ask-user fallback; the presence of an explicit command does not count as approval.
            controller.bindApprovalPolicy(policy, session = approval)
            val guard = AgentRunBudgetGuard(canonical.budget)
            val grantExpiresAt = System.currentTimeMillis() + checkNotNull(canonical.budget.hardDurationMs)
            guard.watch(controller).use {
                session.beginExecution()
                session.prepareInput(request)
                checkpoint = AgentRunCheckpointRecorder.create(appContext, request)
                event(AgentEvent.RunStarted(0, 0, 1, false))
                event(AgentEvent.RoundStarted(1, 0))
                RuntimeInvocationScope.withController(controller) {
                    var authorizedMode: io.github.zhh_lgtm.nexo.approval.AgentPermissionMode? = null
                    RuntimeDirectMediaActions.execute(request, command,
                        authorize = { call ->
                            guard.beforeToolCall()
                            runBlocking(RuntimeInvocationScope.coroutineContext()) {
                                val before = AgentPermissionPolicy.effectiveMode(controller)
                                val authorized = NexoExecutionGate.authorize(
                                    context = appContext, request = request, toolName = call.name,
                                    arguments = JSONObject(call.argumentsJson), controller = controller,
                                    grantExpiresAt = grantExpiresAt, workflowScopeId = command.subject.id,
                                    toolHostId = HostId("native-android"),
                                    toolCallId = call.id,
                                )
                                if (authorized is CapabilityAuthorization.Allowed &&
                                    before != AgentPermissionPolicy.effectiveMode(controller)) {
                                    CapabilityAuthorization.Denied("APPROVAL_POLICY_CHANGED", "等待期间工具授权已变化，本次未执行。")
                                } else authorized.also { if (it is CapabilityAuthorization.Allowed) authorizedMode = before }
                            }
                        },
                        dispatch = { pinned ->
                            val call = pinned.call
                            // Recheck live boundaries immediately before entering the same cloud
                            // host used by AgentLocalTools. It rechecks availability before IO.
                            val denial = when {
                                !subjectExists() -> "DIRECT_MEDIA_SUBJECT_UNAVAILABLE"
                                System.currentTimeMillis() >= grantExpiresAt -> "GRANT_EXPIRED"
                                !policy.toolPolicy.isAllowed(call.name) || !AgentBoundaryStore.load().isAllowed(call.name) ->
                                    "TOOL_NOT_ALLOWED_BY_RUNTIME_POLICY"
                                authorizedMode != runBlocking { AgentPermissionPolicy.effectiveMode(controller) } -> "APPROVAL_POLICY_CHANGED"
                                else -> null
                            }
                            if (denial != null) AgentModelClient.ToolResult(JSONObject().put("ok", false).put("code", denial).toString())
                            else {
                                val digest = A2AToolCallIdentity.canonicalArgumentsDigest(call.argumentsJson)
                                try {
                                    runBlocking(RuntimeInvocationScope.coroutineContext()) {
                                        RuntimeDirectMediaActions.dispatchOnce(appContext, pinned) {
                                            val subjectType = if (pinned.subject.kind == ConversationSubject.Kind.CHAT) "conversation" else "meeting"
                                            if (pinned.speechProvider != null) {
                                                VoiceSynthesisTool.executeDirect(appContext, call, pinned.speechProvider,
                                                    subjectType, pinned.subject.id)
                                            } else {
                                                AgentCloudTools.execute(appContext, call, JSONObject(call.argumentsJson),
                                                    subjectType = subjectType, subjectId = pinned.subject.id, projectWorkspace = null,
                                                    pinnedImageModel = pinned.selection, directVideo = pinned.operation == RuntimeDirectMediaActions.VIDEO)
                                            }
                                        }
                                    }.also { receipt ->
                                            val body = runCatching { JSONObject(receipt.content) }.getOrNull()
                                            runCatching {
                                                approval.store.executionResult(canonical.runId.value, call.name, digest,
                                                    if (body?.optBoolean("ok") == true) "returned" else "tool_reported_failure",
                                                    call.id, "native-android")
                                            }.onFailure {
                                                AndroidAgentLogger.warn("Direct media approval audit failed: type=${it.safeLogType()}")
                                            }
                                        }
                                } catch (failure: Exception) {
                                    runCatching { approval.store.executionResult(canonical.runId.value, call.name, digest,
                                        "uncertain_or_failed", call.id, "native-android") }
                                    throw failure
                                }
                            }
                        },
                        checkActive = { controller.throwIfCancelled(); guard.checkDuration() },
                        event = ::event,
                    )
                }
            }
        } catch (failure: Exception) {
            val cancelled = controller.isUserCancelled || failure is AgentRunCancelledException
            val code = (controller.abortFailure as? AgentModelFailure)?.code ?: (failure as? AgentModelFailure)?.code ?: when {
                cancelled -> "DIRECT_MEDIA_CANCELLED"
                toolStarted -> "DIRECT_MEDIA_RECEIPT_MISSING"
                else -> "DIRECT_MEDIA_NOT_STARTED"
            }
            val safeError = when {
                toolStarted -> "媒体请求结果未确认；请先核对原请求，不要重新提交。"
                cancelled -> "已停止"
                code == "DIRECT_MEDIA_SUBJECT_UNAVAILABLE" -> "媒体请求所属会话不可用，未提交请求。"
                else -> "媒体请求未提交。"
            }
            if (!cancelled) AndroidAgentLogger.warnThrottled("direct_media_execution_failed") {
                "Direct media runtime failed: type=${failure.safeLogType()}"
            }
            AgentRuntimeWire.RunResult(request.runId, false, "", safeError, operation = request.operation, failureCode = code)
        }
        val terminalEvent = if (result.ok) AgentEvent.RunFinished(1, result.content.length)
            else AgentEvent.RunFailed(result.error.orEmpty())
        if (!controller.isUserCancelled) runCatching { event(terminalEvent) }
        return RunSettlement.settle<AgentRuntimeWire.RunResult, AgentRuntimeWire.RunRequest, AgentModelClient.ModelResponse.Text>(
            surface = RunSettlement.Surface.AUXILIARY,
            result = result,
            response = null,
            isTerminal = { session.isTerminal },
            terminalResult = { session.terminalResult },
            succeeded = AgentRuntimeWire.RunResult::ok,
            snapshotRequest = { snapshotRequest(request) },
            complete = session::complete,
            persist = { completed, published -> persistArtifacts(completed, published, emptyList()) },
            onPersistFailure = {
                AndroidAgentLogger.error("Direct media result persistence failed: type=${it.safeLogType()}")
            },
            sealCheckpoint = { checkpoint?.seal() },
            onSealFailure = {
                AndroidAgentLogger.error("Direct media checkpoint seal failed: type=${it.safeLogType()}")
            },
        ).toExecutorOutcome()
    }

    private fun executeModelTask(session: AgentRuntimeSession, request: AgentRuntimeWire.RunRequest): Outcome {
        val controller = session.controller
        var response: AgentModelClient.ModelResponse.Text? = null
        val result = try {
            val kind = RuntimeModelTasks.kind(request)
            require(request.history.isEmpty()) { "MODEL_TASK_HISTORY_NOT_ALLOWED" }
            require(request.images.isEmpty() || kind == RuntimeModelTaskKind.NOTEPAD && request.config.supportsImageInput && request.images.size <= 4) { "MODEL_TASK_IMAGES_NOT_ALLOWED" }
            require(request.prompt.length in 1..64_000 && request.config.systemPrompt.length in 1..16_000) { "MODEL_TASK_INPUT_INVALID" }
            controller.throwIfCancelled()
            session.beginExecution()
            session.prepareInput(request)
            val config = RuntimeModelTasks.restrictedConfig(request.config, request.config.systemPrompt)
            val budget = (session.executionRequest?.budget ?: NexoRunMapper.fromLegacy(request).request.budget)
                .intersect(io.github.zhh_lgtm.nexo.kernel.api.RunBudget(hardDurationMs = kind.timeoutMs))
            val guard = AgentRunBudgetGuard(budget)
            val messages = JSONArray().put(JSONObject().put("role", "system").put("content", config.systemPrompt))
                .put(if (request.images.isEmpty()) JSONObject().put("role", "user").put("content", request.prompt)
                    else AgentConversationCodec.userMessage(request.prompt, request.images))
            val transcript = JSONArray()
            fun event(value: AgentEvent) { acceptEvent(session, value, null, null, null) }
            session.telemetry?.modelAttempt(config)
            event(AgentEvent.RunStarted(0, 0, 0, false))
            val loop = io.github.mangi.nexo.agent.model.AgentLoop(config, messages, JSONArray(),
                io.github.mangi.nexo.agent.model.BudgetedAgentProvider.wrap(modelTaskProvider(config)),
                AgentModelClient.ToolExecutor { error("MODEL_TASK_TOOLS_FORBIDDEN") }, controller,
                io.github.mangi.nexo.agent.model.AgentTraceFormatter(), ::event,
                sessionId = request.effectiveModelSessionId, transcript = transcript, systemCount = 1, operationId = request.runId,
                onContextSnapshot = session::updateContext, onTranscript = session::updateTranscript,
                purpose = kind.purpose, metricsScope = session.telemetry?.scope, budgetGuard = guard)
            val completed = guard.watch(controller).use { loop.run().also { guard.checkDuration(); controller.throwIfCancelled() } }
            response = AgentModelClient.ModelResponse.Text(completed.content, contextSnapshot = loop.contextSnapshot(),
                reasoningContent = completed.reasoningContent,
                transcript = AgentConversationCodec.transcript(transcript, 0, completed.sensitiveToolCallIds))
            AgentRuntimeWire.RunResult(request.runId, true, completed.content, reasoningContent = completed.reasoningContent,
                transcript = response.transcript, contextSnapshot = response.contextSnapshot, operation = request.operation)
        } catch (failure: Exception) {
            val cancelled = controller.isUserCancelled || failure is AgentRunCancelledException
            val error = if (cancelled) "已停止" else failure.message ?: "MODEL_TASK_FAILED"
            if (!cancelled) runCatching { acceptEvent(session, AgentEvent.RunFailed(error), null, null, null) }
            AgentRuntimeWire.RunResult(request.runId, false, "", error, transcript = session.transcript,
                failureCode = (controller.abortFailure as? AgentModelFailure)?.code ?: (failure as? AgentModelFailure)?.code,
                contextSnapshot = session.contextSnapshot, operation = request.operation)
        }
        return RunSettlement.settle(
            surface = RunSettlement.Surface.AUXILIARY,
            result = result,
            response = response,
            isTerminal = { session.isTerminal },
            terminalResult = { session.terminalResult },
            succeeded = AgentRuntimeWire.RunResult::ok,
            snapshotRequest = { request },
            complete = session::complete,
            persist = { completed, published -> persistArtifacts(completed, published, emptyList()) },
            onPersistFailure = {
                AndroidAgentLogger.error("Model task result persistence failed: type=${it.safeLogType()}")
            },
        ).toExecutorOutcome()
    }
}
