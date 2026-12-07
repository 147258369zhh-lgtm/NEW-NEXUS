package io.github.mangi.nexo.agent.workflow

import io.github.mangi.nexo.agent.model.AgentModelFailure
import io.github.mangi.nexo.agent.runtime.AgentEvent
import io.github.mangi.nexo.agent.runtime.NexoExecutionIds
import io.github.zhh_lgtm.nexo.kernel.api.GoalId
import io.github.zhh_lgtm.nexo.application.api.WorkflowSnapshot
import io.github.zhh_lgtm.nexo.kernel.api.EffectClass
import io.github.zhh_lgtm.nexo.kernel.api.GoalSpec
import io.github.zhh_lgtm.nexo.kernel.api.GoalState
import io.github.zhh_lgtm.nexo.kernel.api.PlanDocument
import io.github.zhh_lgtm.nexo.kernel.api.PlanStepState
import io.github.zhh_lgtm.nexo.kernel.api.RunMode
import org.json.JSONObject

/** Run-scoped permissions and continuation. Persisted workflow state is read from its owning scope. */
internal class WorkflowRunPolicy(
    mode: RunMode,
    val runId: String,
    val scope: String,
    val reviewOnly: Boolean,
    val resumeAllowed: Boolean = false,
    val allowAutoEscalation: Boolean = false,
    private val snapshot: () -> WorkflowSnapshot,
) {
    @Volatile
    var mode: RunMode = mode
        private set

    @Volatile
    private var escalatedFromChat: Boolean = false

    fun escalateFromChat(target: RunMode): Boolean {
        if (!allowAutoEscalation || mode != RunMode.CHAT || reviewOnly) return false
        if (target != RunMode.PLAN && target != RunMode.GOAL) return false
        mode = target
        escalatedFromChat = true
        refreshVisibility()
        return true
    }

    /** Reverts an uncommitted auto-escalation when the triggering workflow mutation fails. */
    fun revertEscalationToChat() {
        if (!escalatedFromChat) return
        escalatedFromChat = false
        mode = RunMode.CHAT
        visibleStage = Stage.WRITE
    }
    private data class GoalVersion(val id: GoalId, val revision: Long)
    private data class Receipt(
        val id: String, val step: String?, val goal: GoalVersion?, val verification: Boolean, val fingerprint: Int, val itemId: String,
    )
    private val receipts = linkedMapOf<String, Receipt>()
    private var receiptSequence = 0
    private var lastProgress: Any? = null
    private var idleRounds = 0
    private val initialGoal = if (mode == RunMode.GOAL) snapshot().goal else null
    private val initialTerminalGoal = initialGoal?.takeIf {
        it.state in terminalGoalStates
    }?.goalId
    @Volatile private var activeGoal: GoalVersion? = null
    internal fun activeGoalSnapshot(): Pair<GoalId, Long>? = activeGoal?.let { it.id to it.revision }
    // Sticky for this run (and its children). Only a new reconciled run may start
    // effects again; an unrelated successful read cannot settle an unknown dispatch.
    @Volatile private var effectReviewRequired = false
    fun requireEffectReview() { effectReviewRequired = true }
    private enum class Stage { PREPARATION, READ, WRITE }

    @Volatile private var visibleStage = if (mode in setOf(RunMode.CHAT, RunMode.SIMPLE)) Stage.WRITE else stage(snapshot())

    fun activateGoal(id: GoalId, revision: Long) {
        val goal = snapshot().goal?.takeIf { it.goalId == id && it.revision == revision } ?: return
        activeGoal = GoalVersion(goal.goalId, goal.revision)
    }

    private fun ownsActiveGoal(goal: GoalSpec): Boolean = activeGoal == GoalVersion(goal.goalId, goal.revision)
    fun ownsActiveGoal(id: GoalId): Boolean = snapshot().goal?.let { it.goalId == id && ownsActiveGoal(it) } == true

    /** A durable question must never carry an old objective's answer into a new revision. */
    fun inputGoalRevision(): String? = if (mode == RunMode.GOAL) goalRevisionKey(snapshot().goal) else null

    fun refreshVisibility() { if (mode !in setOf(RunMode.CHAT, RunMode.SIMPLE)) visibleStage = stage(snapshot()) }

    fun visible(tool: String, effect: EffectClass): Boolean = mode != RunMode.SIMPLE && (
        tool in WORKFLOW_TOOLS ||
            (!effectReviewRequired || effect == EffectClass.READ) && effectAllowed(visibleStage, tool, effect)
        )

    private fun stage(state: WorkflowSnapshot): Stage {
        if (reviewOnly && (mode != RunMode.PLAN || owns(state.checklist))) return Stage.READ
        return when (mode) {
            RunMode.PLAN -> stepStage(state.checklist)
            RunMode.GOAL -> when (state.goal?.takeIf(::ownsActiveGoal)?.state) {
                GoalState.RUNNING -> stepStage(state.plan)
                GoalState.VERIFYING -> Stage.READ
                else -> Stage.PREPARATION
            }
            else -> Stage.WRITE
        }
    }

    private fun stepStage(document: PlanDocument?): Stage {
        val plan = document?.takeIf(::owns) ?: return Stage.PREPARATION
        if (plan.reviewOnly) return Stage.READ
        val running = plan.steps.firstOrNull { plan.progress[it.id]?.state == PlanStepState.RUNNING }
            ?: return Stage.PREPARATION
        return if (running.effectClass == EffectClass.READ || plan.progress[running.id]?.recoveryVerification == true)
            Stage.READ else Stage.WRITE
    }

    fun mustVerifyLegacyGoal(goal: GoalSpec?): Boolean = goal != null && goal.goalId == initialGoal?.goalId &&
        initialGoal.state in setOf(GoalState.RUNNING, GoalState.VERIFYING, GoalState.PAUSED, GoalState.WAITING_USER, GoalState.BUDGET_PAUSED)

    private fun effectAllowed(stage: Stage, tool: String, effect: EffectClass): Boolean =
        stage == Stage.WRITE || (effect == EffectClass.READ && (stage == Stage.READ || tool in PREFLIGHT_TOOLS))

    internal data class ModelRound(val presentReply: Boolean, val hostedRead: Boolean)

    fun beginModelRound(): ModelRound {
        if (mode == RunMode.SIMPLE) return ModelRound(presentReply = true, hostedRead = false)
        if (mode == RunMode.CHAT) return ModelRound(presentReply = true, hostedRead = true)
        val state = snapshot()
        val stage = stage(state)
        visibleStage = stage
        val present = when (mode) {
            RunMode.PLAN -> state.checklist?.let { owns(it) && it.steps.isNotEmpty() } == true
            RunMode.GOAL -> reviewOnly || state.goal?.let {
                ownsActiveGoal(it) || (it.goalId != initialTerminalGoal &&
                    (it.state in reportableGoalStates || (!resumeAllowed && it.goalId == initialGoal?.goalId)))
            } == true
            else -> true
        }
        return ModelRound(present, hostedRead = stage != Stage.PREPARATION)
    }

    fun owns(plan: PlanDocument?): Boolean = plan?.executionRunId == runId

    fun allows(tool: String, effect: EffectClass, arguments: JSONObject, child: Boolean = false): Boolean {
        if (mode == RunMode.SIMPLE) return false
        val action = arguments.optString("action")
        if (effectReviewRequired) {
            if (tool in WORKFLOW_TOOLS && action !in setOf("", "read", "status", "revision")) return false
            if (tool !in WORKFLOW_TOOLS && effect != EffectClass.READ) return false
        }
        if (mode == RunMode.CHAT) {
            if (allowAutoEscalation && !child && !reviewOnly) {
                if (tool == "goal_manage" && action == "create") return true
                if (tool == "goal_manage" && action == "transition" && resumeAllowed) {
                    val requestedTransition = arguments.optString("transition")
                    val existingGoal = snapshot().goal
                    if (existingGoal != null && existingGoal.state !in terminalGoalStates && (
                            requestedTransition in setOf("start_planning", "start_running", "resume") ||
                                (requestedTransition == "pause" && existingGoal.state in setOf(GoalState.RUNNING, GoalState.VERIFYING))
                        )
                    ) return true
                }
                if (tool == "plan_manage" && action == "replace") return true
                if (tool == "plan_manage" && action == "adopt" && resumeAllowed) {
                    val state = snapshot()
                    val hasActiveGoalPlan = state.goal?.let { it.state !in terminalGoalStates } == true && state.plan != null
                    if (hasActiveGoalPlan || state.checklist != null) return true
                }
            }
            return tool != "goal_manage" || action in setOf("", "status", "revision")
        }
        if (tool in WORKFLOW_TOOLS) {
            val read = action in setOf("", "read", "status", "revision")
            if (child || (mode == RunMode.GOAL && reviewOnly)) return read
            if (mode == RunMode.PLAN && tool == "goal_manage") return action in setOf("", "status", "revision")
            if (tool == "notepad_manage" && !read) {
                return stage(snapshot()) == Stage.WRITE
            }
            if (mode == RunMode.GOAL && tool == "goal_manage" && action == "transition") {
                val transition = arguments.optString("transition")
                val state = snapshot()
                val goal = state.goal
                if (transition in setOf("resume", "start_running") &&
                    (goal == null || state.plan?.let { owns(it) && !it.reviewOnly && it.goalId == goal.goalId } != true)) return false
                if (transition in setOf("resume", "start_running") && !resumeAllowed &&
                    goal?.goalId == initialGoal?.goalId) return false
                if (transition in setOf("start_verification", "complete") &&
                    (goal == null || goal.goalId.value != arguments.optString("goal_id") || !ownsActiveGoal(goal) ||
                        state.plan?.let { owns(it) && !it.reviewOnly && it.steps.isNotEmpty() &&
                            it.steps.all { step -> it.progress[step.id]?.state == PlanStepState.DONE } } != true)) return false
            }
            return true
        }
        return effectAllowed(stage(snapshot()), tool, effect)
    }

    fun observe(event: AgentEvent.ToolFinished, arguments: String = "", verifiedResult: Boolean = true) {
        if (mode == RunMode.CHAT || reviewOnly || !verifiedResult || event.success != true || event.effectUnknown ||
            (event.name in NON_EVIDENCE && !(mode == RunMode.GOAL && event.name == "notepad_manage" && event.workflowReference != null))) return
        val state = snapshot()
        val plan = (if (mode == RunMode.GOAL) state.plan else state.checklist)?.takeIf(::owns)?.takeUnless { it.reviewOnly }
        val step = plan?.progress?.entries?.firstOrNull { it.value.state == PlanStepState.RUNNING }?.key
        if (mode == RunMode.PLAN && step == null) return
        val goal = if (mode == RunMode.GOAL) state.goal?.takeIf {
            ownsActiveGoal(it) && it.state in setOf(GoalState.RUNNING, GoalState.VERIFYING)
        } ?: return else null
        synchronized(this) {
            // Fingerprints count concrete changes only; repeated identical reads are not new progress.
            val fingerprint = listOf(event.name, arguments, event.resultSummary, event.artifactId).hashCode()
            receipts.getOrPut(event.toolCallId) {
                Receipt("e${++receiptSequence}", step, goal?.let { GoalVersion(it.goalId, it.revision) },
                    goal?.state == GoalState.VERIFYING, fingerprint, NexoExecutionIds.tool(runId, event.round, event.toolCallId))
            }
        }
    }

    @Synchronized
    fun evidenceRef(id: String, step: String, goal: GoalSpec? = null): String? {
        val version = if (mode == RunMode.GOAL) goal?.takeIf(::ownsActiveGoal)?.let { GoalVersion(it.goalId, it.revision) }
            ?: return null else null
        return receipts.values.firstOrNull { it.id == id && it.step == step && it.goal == version }?.itemId
    }

    @Synchronized
    fun hasObservedReadEvidence(): Boolean = receipts.isNotEmpty()

    @Synchronized
    fun clearStepEvidence(step: String) {
        receipts.values.removeAll { it.step == step }
    }

    @Synchronized
    fun completionReferences(goal: GoalSpec, evidence: List<String>): List<String>? {
        if (mode != RunMode.GOAL || reviewOnly || !ownsActiveGoal(goal) || goal.state != GoalState.VERIFYING ||
            goal.completionCriteria.isEmpty() || goal.completionCriteria.size != evidence.size) return null
        val revision = GoalVersion(goal.goalId, goal.revision)
        val matched = evidence.map { id -> receipts.values.firstOrNull { it.id == id && it.goal == revision && it.verification } ?: return null }
        if (matched.map { it.fingerprint }.distinct().size != matched.size) return null
        return matched.map { it.itemId }
    }

    @Synchronized
    fun receiptLabel(callId: String): String? = receipts[callId]?.id

    /** Natural model replies do not end unfinished work. Actual budget and cancellation stay in AgentLoop. */
    fun nextInstruction(): String? {
        if (mode == RunMode.CHAT || effectReviewRequired) return null
        val state = snapshot()
        val plan = if (mode == RunMode.PLAN) state.checklist else state.plan
        val goal = state.goal
        val next = when (mode) {
            RunMode.GOAL -> when {
                reviewOnly -> return null
                initialTerminalGoal != null && goal?.goalId == initialTerminalGoal ->
                    "之前的目标已经结束。如果本轮是新任务，建立新的持久目标；不要把上个目标的完成状态当成本轮完成。"
                else -> when (goal?.state) {
                GoalState.COMPLETED, GoalState.FAILED, GoalState.CANCELLED, GoalState.WAITING_USER,
                GoalState.PAUSED, GoalState.BUDGET_PAUSED -> return null
                GoalState.RUNNING, GoalState.VERIFYING -> if (ownsActiveGoal(goal))
                    "目标未验收。读取目标计划；按检查点推进依赖已完成的步骤。标记为仅核对的步骤只读验证，禁止重做。逐条核对目标条件，无法继续时记录原因。"
                else if (resumeAllowed) "上次的目标没有在本轮取得执行许可。先核对上次结果，再 pause 并 resume；不要重放效果不明的操作。"
                else return null
                else -> "尚未启动目标。创建或读取目标、准备同目标的计划，然后按规则启动；缺少重要决定时请调用选择工具。"
                }
            }
            RunMode.PLAN -> when {
                owns(plan) && (reviewOnly || plan?.reviewOnly == true) -> return null
                owns(plan) && plan?.steps?.all { plan.progress[it.id]?.state == PlanStepState.DONE } == true -> return null
                owns(plan) && plan?.progress?.values?.any { it.state == PlanStepState.BLOCKED } == true &&
                    plan.steps.none { step ->
                        val progress = plan.progress[step.id]?.state ?: PlanStepState.PENDING
                        progress == PlanStepState.RUNNING || (progress == PlanStepState.PENDING &&
                            step.dependsOn.all { plan.progress[it]?.state == PlanStepState.DONE })
                    } -> return null
                else -> "计划还未执行完。先保存本轮清单，再用 plan_manage 更新正在做的项、实际成果或阻塞原因。不要只回复进度而停止。"
            }
            else -> return null
        }
        val progress = Triple(goal?.let { goalRevisionKey(it) to it.state }, plan?.takeIf(::owns)
            ?.progress?.mapValues { (_, item) -> item.state }, synchronized(this) { receipts.values.map { it.fingerprint }.toSet().size })
        idleRounds = if (lastProgress == progress) idleRounds + 1 else 0
        lastProgress = progress
        if (idleRounds >= 2) throw AgentModelFailure("WORKFLOW_NO_PROGRESS", false,
            "连续多轮没有可确认的进展，已停止自动继续。已保存目标或清单，请查看卡住的步骤后再继续。")
        return next
    }

    fun stageDenialReason(tool: String, effect: EffectClass): String {
        if (effectReviewRequired) {
            return "上次中断包含状态未确认的操作，当前只允许只读核对，不能执行写入或副作用操作。"
        }
        val currentStage = stage(snapshot())
        return when {
            mode == RunMode.PLAN && currentStage == Stage.PREPARATION ->
                "计划模式准备阶段尚未启动步骤：如需向用户澄清请先调用 request_user_input；否则先调用 plan_manage(action=\"replace\" 或 \"adopt\") 保存清单，并用 plan_manage(action=\"progress\", step_id=..., status=\"running\") 标记当前步骤为 running 后再执行 $tool。"
            mode == RunMode.PLAN && currentStage == Stage.READ ->
                "当前计划步骤为只读或核对阶段，不允许执行非只读工具 $tool；请使用只读文件/调研工具（如 list_directory、glob_files、grep_files、read_file、stat_file）完成当前步骤，或先完成本步再将写入步骤标为 running。"
            mode == RunMode.GOAL && currentStage == Stage.PREPARATION ->
                "目标模式准备阶段：请先创建或读取目标（goal_manage）、保存或接管关联计划（plan_manage）、完成 start_planning 与 start_running，并将一个就绪步骤标为 running 后再执行 $tool。"
            mode == RunMode.GOAL && currentStage == Stage.READ ->
                "当前目标处于只读步骤或验收阶段，不允许执行写入/高风险工具 $tool；请使用只读工具核对结果。"
            else -> "当前工作流阶段暂不允许执行 $tool（effect=${effect.name}）；请先更新工作流状态或使用当前阶段允许的工具。"
        }
    }

    /** A reportable stop is not necessarily a successful run. */
    fun incompleteOutcome(): AgentModelFailure? {
        if (effectReviewRequired) return AgentModelFailure("WORKFLOW_RECOVERY_EFFECT_REVIEW_REQUIRED", false,
            "有操作结果未确认。本次已停止新的写入，请先核对执行记录。")
        if (mode == RunMode.CHAT || reviewOnly) return null
        val state = snapshot()
        if (mode == RunMode.PLAN) {
            val plan = state.checklist?.takeIf(::owns)?.takeUnless { it.reviewOnly } ?: return null
            if (plan.steps.any { plan.progress[it.id]?.state != PlanStepState.DONE }) {
                return AgentModelFailure("WORKFLOW_PLAN_BLOCKED", false, "还有计划步骤未完成，请查看清单中的阻塞原因。")
            }
            return null
        }
        val goal = state.goal ?: return null
        if (!ownsActiveGoal(goal) && goal.goalId == initialGoal?.goalId && !resumeAllowed) return null
        return when (goal.state) {
            GoalState.COMPLETED -> null
            GoalState.WAITING_USER -> AgentModelFailure("WORKFLOW_INPUT_UNANSWERED", false, "目标正在等待你的决定。")
            GoalState.BUDGET_PAUSED -> AgentModelFailure("WORKFLOW_GOAL_BUDGET_PAUSED", false, "目标因预算暂停，还未达到验收条件。")
            GoalState.PAUSED -> AgentModelFailure("WORKFLOW_GOAL_PAUSED", false, "目标已暂停，还未达到验收条件。")
            GoalState.CANCELLED -> AgentModelFailure("WORKFLOW_GOAL_CANCELLED", false, "目标已取消。")
            GoalState.FAILED -> AgentModelFailure("WORKFLOW_GOAL_FAILED", false, "目标未通过验收，请检查已保存的目标状态。")
            else -> AgentModelFailure("WORKFLOW_GOAL_INCOMPLETE", false, "目标还未达到验收条件。")
        }
    }

    companion object {
        private val terminalGoalStates = setOf(GoalState.COMPLETED, GoalState.FAILED, GoalState.CANCELLED)
        private val PREFLIGHT_TOOLS = setOf("request_user_input", "tool_search", "tool_describe")
        private val reportableGoalStates = setOf(GoalState.COMPLETED, GoalState.FAILED, GoalState.CANCELLED,
            GoalState.WAITING_USER, GoalState.PAUSED, GoalState.BUDGET_PAUSED)
        private val WORKFLOW_TOOLS = setOf("goal_manage", "plan_manage", "notepad_manage")
        private val NON_EVIDENCE = WORKFLOW_TOOLS + setOf("request_user_input", "tool_search", "tool_describe", "wait", "get_current_context")
        // Conservative recognition of explicit review instructions; the draft tool also
        // accepts review_only when the model understands phrasing not listed here.
        private val PLAN_ONLY = Regex(
            """先.{0,12}(?:方案|计划|清单).{0,16}(?:别|不要|不准|不需要)\s*(?:先)?\s*(?:动|做|执行|修改)|(?:只|仅)\s*(?:要|做|出|给|列)?\s*(?:我)?\s*(?:一份|个)?\s*(?:方案|计划|清单)(?=$|[。.!！、,，；;\s])|(?:先\s*(?:别|不要)|(?:别|不要)\s*先)\s*(?:执行|做|动手|修改|改代码)|先\s*不\s*(?:干活|动手|执行|改代码)|等我\s*(?:看完|审批|批准|确认|同意)\s*(?:之后|以后|后)?\s*(?:再|才能)|经我\s*(?:审批|批准|确认|同意)\s*(?:后|再)|\b(?:plan only|do not execute yet)\b""",
            RegexOption.IGNORE_CASE,
        )
        fun reviewOnly(prompt: String): Boolean = PLAN_ONLY.containsMatchIn(prompt)
    }
}

/** The no-goal checkpoint is distinct from old records without a checkpoint. */
internal fun goalRevisionKey(goal: GoalSpec?): String = goal?.let { "${it.goalId.value}:${it.revision}" } ?: "none"
