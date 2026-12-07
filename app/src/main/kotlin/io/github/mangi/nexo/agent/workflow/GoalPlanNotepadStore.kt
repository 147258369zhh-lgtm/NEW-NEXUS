package io.github.mangi.nexo.agent.workflow

import android.content.Context
import io.github.zhh_lgtm.nexo.application.api.GoalTransition
import io.github.zhh_lgtm.nexo.application.api.WorkflowActor
import io.github.zhh_lgtm.nexo.application.api.WorkflowMode
import io.github.zhh_lgtm.nexo.application.api.WorkflowSnapshot
import io.github.zhh_lgtm.nexo.application.api.WorkflowStateEngine
import io.github.zhh_lgtm.nexo.kernel.api.EffectClass
import io.github.zhh_lgtm.nexo.kernel.api.GoalId
import io.github.zhh_lgtm.nexo.kernel.api.GoalCompletionNote
import io.github.zhh_lgtm.nexo.kernel.api.GoalSpec
import io.github.zhh_lgtm.nexo.kernel.api.GoalState
import io.github.zhh_lgtm.nexo.kernel.api.NotepadRevision
import io.github.zhh_lgtm.nexo.kernel.api.PlanDocument
import io.github.zhh_lgtm.nexo.kernel.api.PlanId
import io.github.zhh_lgtm.nexo.kernel.api.PlanStep
import io.github.zhh_lgtm.nexo.kernel.api.PlanStepProgress
import io.github.zhh_lgtm.nexo.kernel.api.PlanStepState
import io.github.zhh_lgtm.nexo.kernel.api.RunBudget
import io.github.zhh_lgtm.nexo.kernel.api.RunMode
import io.github.zhh_lgtm.nexo.kernel.api.SessionId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.SendChannel
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.UUID
import org.json.JSONArray
import org.json.JSONObject

/** Issued by the local confirmation path, never deserialized from model arguments. */
internal data class WorkflowLocalApproval(val scopeId: String, val stateHash: String)

/** Durable Goal, Plan and conversation Notepad state for one conversation/project scope. */
internal class GoalPlanNotepadStore private constructor(private val appContext: Context) {
    // Each active card has a conflated invalidation of its own. A burst in another
    // conversation cannot evict this scope's last commit while its collector is busy.
    private val observers = mutableMapOf<String, MutableSet<SendChannel<Unit>>>()

    fun observeSnapshot(scopeId: String) = callbackFlow<Unit> {
        synchronized(this@GoalPlanNotepadStore) {
            observers.getOrPut(scopeId) { mutableSetOf() }.add(channel)
            trySend(Unit) // include commits before subscription, including after a restart
        }
        awaitClose {
            synchronized(this@GoalPlanNotepadStore) {
                val listeners = observers[scopeId] ?: return@synchronized
                listeners.remove(channel)
                if (listeners.isEmpty()) observers.remove(scopeId)
            }
        }
    }.conflate()
        .map { snapshot(scopeId) }
        .distinctUntilChanged()
        .flowOn(Dispatchers.IO)

    @Synchronized
    fun snapshot(scopeId: String): WorkflowSnapshot = decode(scopeId, read(scopeId))

    /** Admission cannot silently replace a corrupt goal budget with the default budget. */
    @Synchronized
    fun executionSnapshot(scopeId: String): WorkflowSnapshot {
        val target = file(scopeId)
        if (!target.exists()) return decode(scopeId, JSONObject())
        val root = JSONObject(target.readText(Charsets.UTF_8))
        check(root.optInt("version") == 1 && root.optString("scope_id") == scopeId) { "WORKFLOW_STATE_INVALID" }
        check(!root.has("goal") || root.isNull("goal") || root.optJSONObject("goal") != null) { "GOAL_STATE_INVALID" }
        return decode(scopeId, root)
    }

    /** The persisted goal is authoritative for this run; the in-process latch is the fast path. */
    @Synchronized
    fun isTerminalGoal(scopeId: String, goalId: GoalId): Boolean = runCatching {
        executionSnapshot(scopeId).goal?.let { it.goalId == goalId && it.state in terminalGoalStates } == true
    }.getOrDefault(false)

    /** Paused goals keep their checkpoint and plan, but no new effectful work may start. */
    @Synchronized
    fun isPausedGoal(scopeId: String, goalId: GoalId): Boolean = runCatching {
        executionSnapshot(scopeId).goal?.let { it.goalId == goalId && WorkflowStateEngine.isPaused(it.state) } == true
    }.getOrDefault(false)

    /** Persist the user's workflow mode without creating a goal or plan implicitly. */
    @Synchronized
    fun setMode(scopeId: String, mode: WorkflowMode): WorkflowSnapshot {
        val current = executionSnapshot(scopeId)
        if (current.mode == mode) return current
        val updated = current.copy(mode = mode, updatedAt = System.currentTimeMillis())
        write(scopeId, updated)
        return updated
    }

    /** Validate before asking the current run to stop; the persisted version is checked again at commit. */
    @Synchronized
    fun ownerGoalEditChangesContent(scopeId: String, edit: OwnerGoalEdit): Boolean {
        val goal = executionSnapshot(scopeId).goal ?: error("GOAL_NOT_FOUND")
        return projectOwnerGoalEdit(goal, edit).contentDiffersFrom(goal)
    }

    @Synchronized
    fun ownerGoalEditHasChanges(scopeId: String, edit: OwnerGoalEdit): Boolean {
        val goal = executionSnapshot(scopeId).goal ?: error("GOAL_NOT_FOUND")
        return projectOwnerGoalEdit(goal, edit) != goal
    }

    /** Owner edit is not a model tool. The initiating surface must settle any active run first. */
    @Synchronized
    fun editOwnerGoal(scopeId: String, edit: OwnerGoalEdit): WorkflowSnapshot = commitOwnerGoalEdit(scopeId, edit, false)

    /** Called only by the Runtime owner while it holds admission and has verified the old ledger. */
    @Synchronized
    fun editDrainedOwnerGoal(scopeId: String, edit: OwnerGoalEdit, beforeReplace: () -> Unit): WorkflowSnapshot =
        commitOwnerGoalEdit(scopeId, edit, true, beforeReplace)

    private fun commitOwnerGoalEdit(
        scopeId: String,
        edit: OwnerGoalEdit,
        drained: Boolean,
        beforeReplace: () -> Unit = {},
    ): WorkflowSnapshot {
        val current = executionSnapshot(scopeId)
        val goal = current.goal ?: error("GOAL_NOT_FOUND")
        val revised = projectOwnerGoalEdit(goal, edit)
        val revisedBudget = revised.budget
        val contentChanged = revised.contentDiffersFrom(goal)
        check(drained || !contentChanged || goal.state !in activeExecutionStates) { "GOAL_EDIT_STILL_RUNNING" }
        if (!contentChanged && revisedBudget == goal.budget) return current
        val nextState = when {
            contentChanged -> GoalState.DRAFT
            drained && goal.state in activeExecutionStates -> GoalState.PAUSED
            else -> goal.state
        }
        val updated = current.copy(
            goal = revised.copy(
                revision = goal.revision + 1,
                state = nextState,
                completionNote = if (contentChanged) null else goal.completionNote,
                planId = if (contentChanged) null else goal.planId),
            plan = if (contentChanged) null else current.plan,
            ownerBudgetGoalId = if (revisedBudget != goal.budget) goal.goalId else current.ownerBudgetGoalId,
            updatedAt = System.currentTimeMillis(),
        )
        write(scopeId, updated, beforeReplace)
        return updated
    }

    private fun projectOwnerGoalEdit(goal: GoalSpec, edit: OwnerGoalEdit): GoalSpec {
        check(goal.goalId == edit.goalId && goal.revision == edit.revision && goal.budget == edit.originalBudget) {
            "GOAL_EDIT_CONFLICT"
        }
        val objective = edit.objective.trim()
        val criteria = edit.criteria.map(String::trim).filter(String::isNotEmpty).distinct()
        require(objective.length in 1..1200 && criteria.size in 1..30 && criteria.all { it.length <= 500 }) {
            "GOAL_EDIT_INVALID"
        }
        return goal.copy(objective = objective, completionCriteria = criteria, budget = edit.budget.applyTo(goal.budget))
    }

    private fun GoalSpec.contentDiffersFrom(other: GoalSpec): Boolean =
        objective != other.objective || completionCriteria != other.completionCriteria

    @Synchronized
    fun goalManage(scopeId: String, arguments: JSONObject, approval: WorkflowLocalApproval? = null,
        policy: WorkflowRunPolicy? = null): JSONObject = runCatching {
        val action = arguments.optString("action", "status")
        val current = executionSnapshot(scopeId)
        when (action) {
            "status" -> stateJson(current).put("ok", true).also { json ->
                current.checklist?.let { checklist ->
                    json.put("checklist", planJson(checklist))
                    json.put("checklist_revision", checklist.revision)
                    if (current.plan == null) json.put("current_revision", checklist.revision)
                }
            }
            "create" -> {
                val existingGoal = current.goal
                if (existingGoal != null && existingGoal.state !in terminalGoalStates) {
                    error("GOAL_ALREADY_ACTIVE")
                }
                val now = System.currentTimeMillis()
                val goal = GoalSpec(
                    goalId = GoalId("goal-${UUID.randomUUID()}"),
                    sessionId = SessionId(scopeId),
                    objective = arguments.optString("objective").trim().also {
                        require(it.isNotBlank()) { "objective 不能为空" }
                    },
                    constraints = arguments.optJSONArray("constraints").stringList(),
                    completionCriteria = arguments.optJSONArray("completion_criteria").stringList(),
                    state = GoalState.DRAFT,
                    budget = parseBudget(arguments),
                )
                write(scopeId, current.copy(goal = goal, plan = null, ownerBudgetGoalId = null, updatedAt = now))
                stateJson(snapshot(scopeId)).put("ok", true)
            }
            "revise" -> {
                val goal = current.goal ?: error("GOAL_NOT_FOUND")
                require(goal.goalId.value == arguments.optString("goal_id")) { "goal_id 不匹配" }
                check(goal.state !in terminalGoalStates) { "GOAL_ALREADY_TERMINAL" }
                check(goal.state !in activeExecutionStates) { "GOAL_PAUSE_REQUIRED" }
                require(arguments.has("expected_revision")) { "expected_revision 不能为空" }
                require(goal.revision == arguments.getLong("expected_revision")) { "GOAL_REVISION_CONFLICT" }
                if (policy?.mode == RunMode.GOAL) {
                    check(current.plan?.progress.orEmpty().isEmpty()) { "GOAL_EDIT_REQUIRES_OWNER" }
                }
                val objective = if (arguments.has("objective")) {
                    arguments.optString("objective").trim().also { require(it.isNotBlank()) { "objective 不能为空" } }
                } else goal.objective
                val constraints = if (arguments.has("constraints")) {
                    arguments.optJSONArray("constraints").stringList()
                } else goal.constraints
                val completionCriteria = if (arguments.has("completion_criteria")) {
                    arguments.optJSONArray("completion_criteria").stringList()
                } else goal.completionCriteria
                // A revision is a new immutable goal version. Old plan approval and old checkpoints
                // no longer identify this task; explicitly return to plan approval.
                val revised = goal.copy(
                    objective = objective,
                    constraints = constraints,
                    completionCriteria = completionCriteria,
                    revision = goal.revision + 1,
                    completionNote = null,
                    planId = null,
                    state = GoalState.WAITING_PLAN_APPROVAL,
                )
                write(scopeId, current.copy(goal = revised, plan = null, updatedAt = System.currentTimeMillis()))
                stateJson(snapshot(scopeId)).put("ok", true)
            }
            "transition" -> {
                val goal = current.goal ?: error("GOAL_NOT_FOUND")
                require(goal.goalId.value == arguments.optString("goal_id")) { "goal_id 不匹配" }
                val transition = parseTransition(arguments.optString("transition"))
                val documented = if (transition == GoalTransition.Complete) {
                    val note = parseCompletionNote(arguments)
                    // Resolve model labels against the goal we are actually committing, not a
                    // snapshot taken before the ledger intent / another owner edit.
                    val committed = if (policy?.mode == RunMode.GOAL) {
                        check(policy.scope == scopeId) { "WORKFLOW_SCOPE_REQUIRED" }
                        note.copy(evidence = checkNotNull(policy.completionReferences(goal, note.evidence)) { "GOAL_EVIDENCE_REQUIRED" })
                    } else note
                    goal.copy(completionNote = committed)
                } else goal
                if (transition in approvalTransitions) {
                    check(approval != null && approval.scopeId == scopeId) { "LOCAL_APPROVAL_REQUIRED" }
                    check(approval.stateHash == fingerprint(current)) { "WORKFLOW_CHANGED_SINCE_APPROVAL" }
                }
                val next = WorkflowStateEngine.transition(documented, transition)
                write(scopeId, current.copy(goal = next, updatedAt = System.currentTimeMillis()))
                stateJson(snapshot(scopeId)).put("ok", true)
            }
            else -> error("UNKNOWN_GOAL_ACTION")
        }
    }.getOrElse { failure -> failureJson(failure) }

    @Synchronized
    fun increaseBudget(approval: ApprovedGoalBudgetIncrease): JSONObject {
        val current = executionSnapshot(approval.scope)
        check(fingerprint(current) == approval.stateHash) { "WORKFLOW_CHANGED_SINCE_APPROVAL" }
        val goal = checkNotNull(current.goal)
        check(goal.goalId == approval.goalId && goal.budget == approval.before) { "GOAL_SCOPE_MISMATCH" }
        write(approval.scope, current.copy(goal = goal.copy(budget = approval.after),
            ownerBudgetGoalId = goal.goalId, updatedAt = System.currentTimeMillis()))
        return stateJson(executionSnapshot(approval.scope)).put("ok", true)
    }

    @Synchronized
    fun planManage(scopeId: String, arguments: JSONObject): JSONObject = runCatching {
        val action = arguments.optString("action", "status")
        val current = executionSnapshot(scopeId)
        when (action) {
            "status" -> stateJson(current).put("ok", true).also { json ->
                current.checklist?.let { checklist ->
                    json.put("checklist", planJson(checklist))
                    json.put("checklist_revision", checklist.revision)
                    if (current.plan == null) json.put("current_revision", checklist.revision)
                }
            }
            "replace" -> {
                val goalId = arguments.optString("goal_id").takeIf(String::isNotBlank)?.let(::GoalId)
                require(goalId == null || goalId == current.goal?.goalId) { "GOAL_SCOPE_MISMATCH" }
                check(current.plan?.executionRunId == null) { "CHECKLIST_ADOPT_REQUIRED" }
                check(current.goal?.state !in activeExecutionStates) { "GOAL_PAUSE_REQUIRED" }
                val planId = arguments.optString("plan_id").takeIf(String::isNotBlank)?.let(::PlanId)
                    ?: PlanId("plan-${UUID.randomUUID()}")
                require(arguments.has("expected_revision")) { "expected_revision 不能为空" }
                val expected = arguments.getLong("expected_revision")
                require((current.plan?.revision ?: 0L) == expected) { "PLAN_REVISION_CONFLICT" }
                val steps = parsePlanSteps(arguments.getJSONArray("steps"))
                val plan = PlanDocument(
                    planId = planId,
                    goalId = goalId ?: current.goal?.goalId,
                    revision = (current.plan?.revision ?: 0L) + 1,
                    steps = steps,
                )
                val goal = current.goal?.copy(planId = plan.planId)
                write(scopeId, current.copy(goal = goal, plan = plan, updatedAt = System.currentTimeMillis()))
                stateJson(snapshot(scopeId)).put("ok", true)
            }
            else -> error("UNKNOWN_PLAN_ACTION")
        }
    }.getOrElse { failure ->
        val result = failureJson(failure)
        if (result.optString("code") in setOf("UNKNOWN_PLAN_ACTION", "PLAN_REVISION_CONFLICT")) {
            result.put("current_revision", executionSnapshot(scopeId).plan?.revision ?: 0)
                .put("hint", "Use action=replace to prepare the goal's plan with the current revision. Progress and adopt are checklist-only.")
        }
        result
    }

    @Synchronized
    fun checklistManage(scopeId: String, args: JSONObject, owner: WorkflowRunPolicy): JSONObject = runCatching {
        val current = executionSnapshot(scopeId)
        val goalMode = owner.mode == RunMode.GOAL
        val goal = current.goal
        val old = if (goalMode) current.plan else current.checklist
        val action = args.optString("action", "status")
        if (action == "status") return@runCatching checklistResult(current, old)
        check(owner.scope == scopeId) { "WORKFLOW_SCOPE_REQUIRED" }
        if (goalMode) {
            check(goal != null && !owner.reviewOnly && !WorkflowStateEngine.isTerminal(goal.state)) { "GOAL_REQUIRED" }
            check(old == null || (old.goalId == goal.goalId && old.planId == goal.planId)) { "GOAL_SCOPE_MISMATCH" }
            if (action == "progress") check(owner.ownsActiveGoal(goal.goalId) && goal.state == GoalState.RUNNING) { "GOAL_EXECUTION_REQUIRED" }
            if (action == "replace") check(goal.state !in activeExecutionStates) { "GOAL_PAUSE_REQUIRED" }
        }
        val expectedRevision = if (action == "replace" && old == null && !args.has("expected_revision")) 0L
        else {
            check(args.has("expected_revision")) { "PLAN_REVISION_CONFLICT" }
            args.getLong("expected_revision")
        }
        check(expectedRevision == (old?.revision ?: 0L)) { "PLAN_REVISION_CONFLICT" }
        val owned = old?.takeIf(owner::owns)
        val next = when (action) {
            "replace" -> {
                val unresolvedWrite = old?.steps.orEmpty().any { step ->
                    step.effectClass != EffectClass.READ && old?.progress?.get(step.id)?.let {
                        it.state == PlanStepState.RUNNING || it.recoveryVerification
                    } == true
                }
                check(owned != null || old == null || (!goalMode && !owner.resumeAllowed && !unresolvedWrite)) {
                    "CHECKLIST_ADOPT_REQUIRED"
                }
                if (goalMode && old == null && owner.mustVerifyLegacyGoal(goal)) error("GOAL_CHECKPOINT_MISSING")
                val steps = parsePlanSteps(args.getJSONArray("steps"))
                require(steps.size in 1..40) { "CHECKLIST_SIZE_INVALID" }
                // Lock DONE and RUNNING steps, but allow revising/replacing BLOCKED steps so the model can recover mid-plan.
                val locked = owned?.progress.orEmpty().filterValues { it.state in setOf(PlanStepState.DONE, PlanStepState.RUNNING) }
                locked.keys.forEach { id ->
                    check(steps.firstOrNull { it.id == id } == owned?.steps?.firstOrNull { it.id == id }) { "CHECKLIST_ACTIVE_STEP_CHANGED" }
                }
                val preserved = owned?.progress.orEmpty().filter { (id, prog) ->
                    prog.state == PlanStepState.DONE ||
                        prog.state == PlanStepState.RUNNING ||
                        (prog.state == PlanStepState.BLOCKED && steps.firstOrNull { it.id == id } == owned?.steps?.firstOrNull { it.id == id })
                }
                PlanDocument(owned?.planId ?: PlanId("plan-${UUID.randomUUID()}"), if (goalMode) goal?.goalId else null,
                    (old?.revision ?: 0L) + 1, steps, owner.runId,
                    owner.reviewOnly || owned?.reviewOnly == true || args.optBoolean("review_only"), preserved)
            }
            "adopt" -> {
                val previous = checkNotNull(old) { "CHECKLIST_REQUIRED" }
                check(!owner.reviewOnly && owner.resumeAllowed) { "CHECKLIST_RESUME_REQUIRES_USER" }
                WorkflowStepRecovery.adopt(previous, owner.runId, goalMode && previous.executionRunId == null &&
                    owner.mustVerifyLegacyGoal(goal))
            }
            "progress" -> {
                val plan = checkNotNull(owned) { "CHECKLIST_REQUIRED" }
                check(!plan.reviewOnly && !owner.reviewOnly) { "CHECKLIST_REVIEW_ONLY" }
                val step = plan.steps.firstOrNull { it.id == args.optString("step_id") } ?: error("CHECKLIST_STEP_UNKNOWN")
                val previous = plan.progress[step.id]
                val oldState = previous?.state ?: PlanStepState.PENDING
                val status = args.optString("status")
                val detail = args.optString("detail").trim().take(1000)
                // A provider can repeat a progress call after losing its response. Do not clear
                // evidence or advance the revision when the current step is already running.
                if (oldState == PlanStepState.RUNNING && status == "running") return@runCatching checklistResult(current, plan)
                val update = when (status) {
                    "running" -> {
                        check(oldState in setOf(PlanStepState.PENDING, PlanStepState.BLOCKED) &&
                            plan.progress.values.none { it.state == PlanStepState.RUNNING } &&
                            step.dependsOn.all { plan.progress[it]?.state == PlanStepState.DONE }) { "CHECKLIST_STEP_NOT_READY" }
                        val clearRecovery = oldState == PlanStepState.BLOCKED &&
                            (args.optBoolean("verified_not_applied", false) || owner.hasObservedReadEvidence())
                        PlanStepProgress(
                            PlanStepState.RUNNING,
                            recoveryVerification = previous?.recoveryVerification == true && !clearRecovery,
                        )
                    }
                    "done" -> {
                        check(oldState == PlanStepState.RUNNING) { "CHECKLIST_STEP_NOT_RUNNING" }
                        check(detail.isNotBlank()) { "CHECKLIST_STEP_DETAIL_REQUIRED" }
                        val evidence = args.optString("evidence_call_id")
                        val ref = owner.evidenceRef(evidence, step.id, goal)
                        check(ref != null || (step.effectClass == EffectClass.READ && previous?.recoveryVerification != true && evidence.isBlank())) { "CHECKLIST_EVIDENCE_REQUIRED" }
                        PlanStepProgress(PlanStepState.DONE, detail, ref)
                    }
                    "blocked" -> {
                        check(oldState != PlanStepState.DONE && detail.isNotBlank()) { "CHECKLIST_BLOCK_REASON_REQUIRED" }
                        WorkflowStepRecovery.blocked(previous, step.effectClass, detail)
                    }
                    else -> error("CHECKLIST_STATUS_INVALID")
                }
                plan.copy(revision = plan.revision + 1, progress = plan.progress + (step.id to update))
            }
            else -> error("UNKNOWN_PLAN_ACTION")
        }
        if (next == old) return@runCatching checklistResult(current, old)
        val now = System.currentTimeMillis()
        val saved = if (goalMode) current.copy(plan = next, goal = goal?.copy(planId = next.planId), updatedAt = now)
            else current.copy(checklist = next, updatedAt = now)
        write(scopeId, saved)
        if (action == "progress" && args.optString("status") == "running") {
            owner.clearStepEvidence(args.optString("step_id"))
        }
        checklistResult(saved, next)
    }.getOrElse { failure ->
        val result = failureJson(failure)
        val state = executionSnapshot(scopeId)
        val current = if (owner.mode == RunMode.GOAL) state.plan else state.checklist
        val code = result.optString("code")
        result.put("current_revision", current?.revision ?: 0)
            .put("hint", when (code) {
                "PLAN_REVISION_CONFLICT" -> "Use current_revision; read status and compare steps before retrying."
                "CHECKLIST_STEP_NOT_RUNNING" -> "Use action=progress, status=running on the ready step before marking it done."
                "CHECKLIST_STEP_DETAIL_REQUIRED" -> "Provide a short actual result or verification in detail."
                "CHECKLIST_EVIDENCE_REQUIRED" -> "Use the verified receipt label eN for this running step, not the provider call ID."
                "CHECKLIST_ADOPT_REQUIRED" -> "Use adopt before changing an existing checkpoint; do not recreate finished steps."
                "GOAL_CHECKPOINT_MISSING" -> "No trusted step checkpoint for the active legacy goal. Explain the limit; do not replay it."
                "CHECKLIST_STEP_NOT_READY" -> "Finish the current step and all prerequisites before starting this step."
                "UNKNOWN_PLAN_ACTION" -> "Use status, replace, adopt or progress. running/done/blocked belong in status."
                else -> "Read plan_manage status before correcting the arguments."
            })
    }

    private fun checklistResult(state: WorkflowSnapshot, plan: PlanDocument?): JSONObject =
        stateJson(state.copy(plan = plan)).put("ok", true).put("current_revision", plan?.revision ?: 0)

    @Synchronized
    fun resumeChecklistInput(owner: WorkflowRunPolicy, originalRunId: String) {
        val current = executionSnapshot(owner.scope)
        val goalMode = owner.mode == RunMode.GOAL
        val plan = (if (goalMode) current.plan else current.checklist) ?: return
        check(plan.executionRunId == originalRunId) { "WORKFLOW_INPUT_CHECKPOINT_CHANGED" }
        val updated = WorkflowStepRecovery.resumeInput(plan, owner.runId)
        val now = System.currentTimeMillis()
        write(owner.scope, if (goalMode) current.copy(plan = updated, updatedAt = now)
            else current.copy(checklist = updated, updatedAt = now))
        owner.refreshVisibility()
    }

    /**
     * Transfers in-flight step ownership after a 0-thread Pending Approval Inbox suspension
     * (the suspended call never dispatched, so the active running step remains live).
     */
    @Synchronized
    fun resumeApprovalCheckpoint(owner: WorkflowRunPolicy, previousRunIds: Set<String>) {
        val current = executionSnapshot(owner.scope)
        val goalMode = owner.mode == RunMode.GOAL
        val plan = if (goalMode) current.plan else current.checklist
        val ownedBySuspendedParent = plan != null && plan.executionRunId in previousRunIds
        if (plan != null && plan.executionRunId in previousRunIds && plan.executionRunId != owner.runId) {
            val updated = plan.copy(executionRunId = owner.runId, revision = plan.revision + 1)
            val now = System.currentTimeMillis()
            write(
                owner.scope,
                if (goalMode) current.copy(plan = updated, updatedAt = now)
                else current.copy(checklist = updated, updatedAt = now),
            )
        }
        if (goalMode) {
            val goal = current.goal
            if (goal != null && goal.state in activeExecutionStates &&
                (ownedBySuspendedParent || plan?.executionRunId == owner.runId)
            ) {
                owner.activateGoal(goal.goalId, goal.revision)
            }
        }
        owner.refreshVisibility()
    }

    /** A stopped run never leaves its current step falsely looking live. Do not replay effects. */
    @Synchronized
    fun interrupt(owner: WorkflowRunPolicy, detail: String, budget: Boolean, input: Boolean) {
        val current = executionSnapshot(owner.scope)
        val now = System.currentTimeMillis()
        if (owner.mode == RunMode.GOAL) {
            val goal = current.goal ?: return
            if (!owner.ownsActiveGoal(goal.goalId) || goal.state !in activeExecutionStates) return
            val state = when {
                input -> GoalState.WAITING_USER
                budget -> GoalState.BUDGET_PAUSED
                else -> GoalState.PAUSED
            }
            val plan = current.plan?.takeIf(owner::owns)
            // A trusted outstanding user question may continue the same checkpoint; all other
            // interruptions turn an in-flight write into verification only.
            val updated = if (input) plan else plan?.let { interruptStep(it, detail) }
            write(owner.scope, current.copy(goal = goal.copy(state = state), plan = updated ?: current.plan, updatedAt = now))
        } else {
            val plan = current.checklist?.takeIf(owner::owns) ?: return
            // Even when interrupted by unanswered/cancelled user input, revert any RUNNING checklist step
            // so the plan never stays falsely locked in RUNNING on the next turn.
            val updated = interruptStep(
                plan,
                if (input) "等待用户确认已取消或超时，可调整计划或重新确认" else detail,
            )
            if (updated != plan) write(owner.scope, current.copy(checklist = updated, updatedAt = now))
        }
        owner.refreshVisibility()
    }

    /** Clears the persisted checklist for a scope so the user can dismiss/exit Plan Mode cleanly. */
    @Synchronized
    fun clearChecklist(scopeId: String) {
        if (scopeId.isBlank()) return
        val current = executionSnapshot(scopeId)
        if (current.checklist == null) return
        write(scopeId, current.copy(checklist = null, updatedAt = System.currentTimeMillis()))
    }

    /** Removes persisted workflow state file when a conversation is deleted. */
    @Synchronized
    fun deleteScope(scopeId: String) {
        if (scopeId.isBlank()) return
        runCatching { file(scopeId).delete() }
    }

    private fun interruptStep(plan: PlanDocument, detail: String): PlanDocument {
        val step = plan.steps.firstOrNull { plan.progress[it.id]?.state == PlanStepState.RUNNING } ?: return plan
        val progress = if (step.effectClass == EffectClass.READ) plan.progress - step.id else plan.progress +
            (step.id to WorkflowStepRecovery.blocked(plan.progress[step.id], step.effectClass,
                detail.take(600).ifBlank { "运行中断，请核对该步骤的结果" }))
        return plan.copy(revision = plan.revision + 1, progress = progress)
    }

    @Synchronized
    fun notepadManage(scopeId: String, arguments: JSONObject): JSONObject = runCatching {
        val action = arguments.optString("action", "read")
        val current = executionSnapshot(scopeId)
        when (action) {
            "read" -> notepadJson(current.notepadRevision).put("ok", true)
            "replace", "append" -> {
                check(current.goal?.state !in pausedGoalStates) { "GOAL_PAUSED_SIDE_EFFECT_DENIED" }
                val expected = arguments.optLong("expected_revision", -1L)
                require(expected >= 0) { "expected_revision 不能为空" }
                require((current.notepadRevision?.revision ?: 0L) == expected) { "NOTEPAD_REVISION_CONFLICT" }
                val value = arguments.optString("content", "")
                val content = if (action == "append") {
                    listOfNotNull(current.notepadRevision?.content?.takeIf(String::isNotBlank), value.takeIf(String::isNotBlank))
                        .joinToString("\n\n")
                } else {
                    value
                }
                val revision = WorkflowStateEngine.appendNotepadRevision(
                    current.notepadRevision,
                    content,
                    WorkflowActor.AGENT,
                    System.currentTimeMillis(),
                )
                write(scopeId, current.copy(notepadRevision = revision, updatedAt = revision.createdAt))
                notepadJson(revision).put("ok", true)
            }
            else -> error("UNKNOWN_NOTEPAD_ACTION")
        }
    }.getOrElse { failure -> failureJson(failure) }

    private fun read(scopeId: String): JSONObject {
        val file = file(scopeId)
        if (!file.exists()) return JSONObject()
        return runCatching { JSONObject(file.readText(Charsets.UTF_8)) }
            .getOrDefault(JSONObject())
    }

    fun fingerprint(snapshot: WorkflowSnapshot): String = MessageDigest.getInstance("SHA-256")
        .digest(encode(snapshot).toString().toByteArray(Charsets.UTF_8))
        .joinToString("") { "%02x".format(it.toInt() and 0xff) }

    private fun parseBudget(arguments: JSONObject): RunBudget {
        fun positive(name: String, default: Long): Long {
            if (!arguments.has(name)) return default
            val number = arguments.opt(name) as? Number ?: error("INVALID_GOAL_BUDGET")
            val value = number.toLong()
            require(value > 0 && number.toDouble() == value.toDouble()) { "INVALID_GOAL_BUDGET" }
            return value
        }
        fun integer(name: String, default: Int): Int = positive(name, default.toLong()).also {
            require(it <= Int.MAX_VALUE) { "INVALID_GOAL_BUDGET" }
        }.toInt()
        val rounds = integer("hard_rounds", 20)
        val tools = integer("hard_tool_calls", 300)
        val duration = positive("hard_duration_ms", 60 * 60_000L)
        return RunBudget(
            softRounds = integer("soft_rounds", minOf(10, rounds)), hardRounds = rounds,
            softToolCalls = integer("soft_tool_calls", minOf(100, tools)), hardToolCalls = tools,
            softDurationMs = positive("soft_duration_ms", minOf(15 * 60_000L, duration)), hardDurationMs = duration,
            costLimitMicros = if (arguments.has("cost_limit_micros")) positive("cost_limit_micros", 1) else null,
            costCurrency = arguments.optString("cost_currency", "USD").uppercase(java.util.Locale.ROOT),
        )
    }

    private fun write(scopeId: String, snapshot: WorkflowSnapshot, beforeReplace: () -> Unit = {}) {
        val target = file(scopeId)
        target.parentFile?.mkdirs()
        val temporary = File(target.parentFile, "${target.name}.tmp-${UUID.randomUUID()}")
        try {
            FileOutputStream(temporary).use { output ->
                output.write(encode(snapshot).toString().toByteArray(Charsets.UTF_8))
                output.fd.sync()
            }
            beforeReplace()
            runCatching {
                Files.move(
                    temporary.toPath(),
                    target.toPath(),
                    StandardCopyOption.REPLACE_EXISTING,
                    StandardCopyOption.ATOMIC_MOVE,
                )
            }.getOrElse {
                beforeReplace()
                Files.move(temporary.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
            observers[scopeId]?.forEach { it.trySend(Unit) }
        } catch (failure: Throwable) {
            temporary.delete()
            throw failure
        }
    }

    private fun encode(snapshot: WorkflowSnapshot): JSONObject = JSONObject()
        .put("version", 1)
        .put("scope_id", snapshot.scopeId)
        .put("mode", snapshot.mode.name)
        .put("updated_at", snapshot.updatedAt)
        .put("goal", snapshot.goal?.let(::goalJson) ?: JSONObject.NULL)
        .put("plan", snapshot.plan?.let(::planJson) ?: JSONObject.NULL)
        .put("checklist", snapshot.checklist?.let(::planJson) ?: JSONObject.NULL)
        .put("owner_budget_goal_id", snapshot.ownerBudgetGoalId?.value ?: JSONObject.NULL)
        .put("notepad", snapshot.notepadRevision?.let(::notepadJson) ?: JSONObject.NULL)

    private fun decode(scopeId: String, root: JSONObject): WorkflowSnapshot = WorkflowSnapshot(
        scopeId = scopeId,
        mode = runCatching { WorkflowMode.valueOf(root.optString("mode")) }.getOrDefault(WorkflowMode.CHAT),
        goal = root.optJSONObject("goal")?.let(::parseGoal),
        plan = root.optJSONObject("plan")?.let(::parsePlan),
        notepadRevision = root.optJSONObject("notepad")?.let(::parseNotepad),
        updatedAt = root.optLong("updated_at"),
        checklist = root.optJSONObject("checklist")?.let(::parsePlan),
        ownerBudgetGoalId = (root.opt("owner_budget_goal_id") as? String)?.takeIf(String::isNotBlank)?.let(::GoalId),
    )

    private fun goalJson(goal: GoalSpec): JSONObject = JSONObject()
        .put("goal_id", goal.goalId.value)
        .put("session_id", goal.sessionId.value)
        .put("project_id", goal.projectId)
        .put("objective", goal.objective)
        .put("constraints", JSONArray(goal.constraints))
        .put("completion_criteria", JSONArray(goal.completionCriteria))
        .put("completion", goal.completionNote?.let { note -> JSONObject()
            .put("core_criteria_verified", note.coreCriteriaVerified)
            .put("missing_noncritical_items", JSONArray(note.missingNoncriticalItems))
            .put("impact", note.impact)
            .put("evidence", JSONArray(note.evidence)) })
        .put("plan_id", goal.planId?.value)
        .put("revision", goal.revision)
        .put("state", goal.state.name)
        .put("budget", JSONObject()
            .put("soft_rounds", goal.budget.softRounds)
            .put("hard_rounds", goal.budget.hardRounds)
            .put("soft_duration_ms", goal.budget.softDurationMs)
            .put("hard_duration_ms", goal.budget.hardDurationMs)
            .put("soft_tool_calls", goal.budget.softToolCalls)
            .put("hard_tool_calls", goal.budget.hardToolCalls)
            .put("cost_limit_micros", goal.budget.costLimitMicros).put("cost_currency", goal.budget.costCurrency))

    private fun parseGoal(json: JSONObject): GoalSpec = GoalSpec(
        goalId = GoalId(json.getString("goal_id")),
        sessionId = SessionId(json.getString("session_id")),
        projectId = json.optString("project_id").takeIf(String::isNotBlank),
        objective = json.optString("objective"),
        constraints = json.optJSONArray("constraints").stringList(),
        completionCriteria = json.optJSONArray("completion_criteria").stringList(),
        completionNote = json.optJSONObject("completion")?.let { note ->
            GoalCompletionNote(
                coreCriteriaVerified = note.optBoolean("core_criteria_verified", false),
                missingNoncriticalItems = note.optJSONArray("missing_noncritical_items").stringList(),
                impact = note.optString("impact"),
                evidence = note.optJSONArray("evidence").stringList(),
            )
        },
        planId = json.optString("plan_id").takeIf(String::isNotBlank)?.let(::PlanId),
        revision = json.optLong("revision", 0),
        state = GoalState.valueOf(json.optString("state", GoalState.DRAFT.name)),
        budget = json.optJSONObject("budget")?.let { budget ->
            RunBudget(
                budget.optNullableInt("soft_rounds"),
                budget.optNullableInt("hard_rounds"),
                budget.optNullableLong("soft_duration_ms"),
                budget.optNullableLong("hard_duration_ms"),
                budget.optNullableInt("soft_tool_calls"),
                budget.optNullableInt("hard_tool_calls"),
                budget.optNullableLong("cost_limit_micros"),
                budget.optString("cost_currency", "USD"),
            )
        } ?: RunBudget(),
    )

    private fun planJson(plan: PlanDocument): JSONObject = JSONObject()
        .put("plan_id", plan.planId.value)
        .put("goal_id", plan.goalId?.value)
        .put("revision", plan.revision)
        .put("execution_run_id", plan.executionRunId)
        .put("review_only", plan.reviewOnly)
        .put("progress", JSONObject().also { out -> plan.progress.forEach { (id, value) ->
            out.put(id, JSONObject().put("state", value.state.name).put("detail", value.detail).put("evidence_ref", value.evidenceRef).put("recovery_verification", value.recoveryVerification))
        } })
        .put("steps", JSONArray().also { array ->
            plan.steps.forEach { step ->
                array.put(JSONObject()
                    .put("id", step.id)
                    .put("title", step.title)
                    .put("description", step.description)
                    .put("depends_on", JSONArray(step.dependsOn.toList()))
                    .put("required_capabilities", JSONArray(step.requiredCapabilities.toList()))
                    .put("effect", step.effectClass.name)
                    .put("estimated_cost", step.estimatedCost)
                    .put("verification", step.verification)
                    .put("reversible", step.reversible))
            }
        })

    private fun parsePlan(json: JSONObject): PlanDocument = PlanDocument(
        planId = PlanId(json.getString("plan_id")),
        goalId = json.optString("goal_id").takeIf(String::isNotBlank)?.let(::GoalId),
        revision = json.optLong("revision"),
        steps = parsePlanSteps(json.getJSONArray("steps")),
        executionRunId = json.optString("execution_run_id").takeIf(String::isNotBlank),
        reviewOnly = json.optBoolean("review_only"),
        progress = json.optJSONObject("progress")?.let { data -> data.keys().asSequence().associateWith { id ->
            val item = data.getJSONObject(id)
            PlanStepProgress(PlanStepState.valueOf(item.getString("state")), item.optString("detail"),
                item.optString("evidence_ref").takeIf(String::isNotBlank), item.optBoolean("recovery_verification"))
        } }.orEmpty(),
    )

    private fun parsePlanSteps(array: JSONArray): List<PlanStep> = buildList {
        for (index in 0 until array.length()) {
            val item = array.getJSONObject(index)
            val parsedEffect = runCatching {
                EffectClass.valueOf(
                    item.optString("effect").trim().uppercase(java.util.Locale.ROOT).ifBlank { EffectClass.READ.name },
                )
            }.getOrDefault(EffectClass.HIGH_RISK)
            val explicitReversible = if (item.has("reversible") && !item.isNull("reversible")) {
                item.optBoolean("reversible")
            } else null
            val reversible = explicitReversible ?: (
                parsedEffect in setOf(EffectClass.READ, EffectClass.REVERSIBLE_WRITE, EffectClass.IDEMPOTENT_WRITE)
            )
            val effectClass = if (!reversible && parsedEffect != EffectClass.READ && parsedEffect != EffectClass.HIGH_RISK) {
                EffectClass.HIGH_RISK
            } else {
                parsedEffect
            }
            add(PlanStep(
                id = item.getString("id"),
                title = item.getString("title"),
                description = item.optString("description"),
                dependsOn = item.optJSONArray("depends_on").stringList().toSet(),
                requiredCapabilities = item.optJSONArray("required_capabilities").stringList().toSet(),
                effectClass = effectClass,
                estimatedCost = item.optString("estimated_cost").takeIf(String::isNotBlank),
                verification = item.optString("verification").trim().ifBlank { "核对执行结果" },
                reversible = reversible,
            ))
        }
    }

    private fun notepadJson(revision: NotepadRevision?): JSONObject = if (revision == null) JSONObject()
        .put("revision", 0).put("content", "").put("author", "").put("created_at", 0L)
    else JSONObject()
        .put("revision", revision.revision)
        .put("content", revision.content)
        .put("author", revision.author)
        .put("created_at", revision.createdAt)

    private fun parseNotepad(json: JSONObject): NotepadRevision = NotepadRevision(
        revision = json.optLong("revision"),
        content = json.optString("content"),
        author = json.optString("author"),
        createdAt = json.optLong("created_at"),
    )

    private fun stateJson(snapshot: WorkflowSnapshot): JSONObject = JSONObject()
        .put("scope_id", snapshot.scopeId)
        .put("mode", snapshot.mode.name)
        .put("goal", snapshot.goal?.let(::goalJson) ?: JSONObject.NULL)
        .put("plan", snapshot.plan?.let(::planJson) ?: JSONObject.NULL)
        .put("notepad", notepadJson(snapshot.notepadRevision))
        .put("updated_at", snapshot.updatedAt)

    private fun parseTransition(value: String): GoalTransition = when (value) {
        "start_planning" -> GoalTransition.StartPlanning
        "start_running" -> GoalTransition.StartRunning
        "start_verification" -> GoalTransition.StartVerification
        "pause" -> GoalTransition.Pause
        "pause_for_budget" -> GoalTransition.PauseForBudget
        "wait_for_user" -> GoalTransition.WaitForUser
        "resume" -> GoalTransition.Resume
        "complete" -> GoalTransition.Complete
        "fail" -> GoalTransition.Fail
        "cancel" -> GoalTransition.Cancel
        else -> error("UNKNOWN_GOAL_TRANSITION")
    }

    private fun parseCompletionNote(arguments: JSONObject): GoalCompletionNote {
        val completion = arguments.optJSONObject("completion")
            ?: error("GOAL_COMPLETION_NOTE_REQUIRED")
        return GoalCompletionNote(
            coreCriteriaVerified = completion.optBoolean("core_criteria_verified", false),
            missingNoncriticalItems = completion.optJSONArray("missing_noncritical_items").stringList(),
            impact = completion.optString("impact").take(4_000),
            evidence = completion.optJSONArray("evidence").stringList(),
        )
    }

    private fun failureJson(failure: Throwable): JSONObject = JSONObject()
        .put("ok", false)
        .put("code", (failure.message ?: "WORKFLOW_ERROR").substringBefore(':'))
        .put("message", failure.message ?: failure.javaClass.simpleName)

    private fun file(scopeId: String): File {
        require(scopeId.matches(Regex("[A-Za-z0-9._:-]{1,256}"))) { "Invalid workflow scope" }
        val directory = File(appContext.filesDir, "workflow-state")
        val digest = MessageDigest.getInstance("SHA-256").digest(scopeId.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
        return File(directory, "$digest.json")
    }

    private fun JSONArray?.stringList(): List<String> = buildList {
        if (this@stringList == null) return@buildList
        for (index in 0 until length()) optString(index).trim().takeIf(String::isNotBlank)?.let(::add)
    }

    private fun JSONObject.optNullableInt(name: String): Int? =
        if (!has(name) || isNull(name)) null else optInt(name)

    private fun JSONObject.optNullableLong(name: String): Long? =
        if (!has(name) || isNull(name)) null else optLong(name)

    companion object {
        /** Starting or resuming needs a local confirmation; completion is a verified conclusion. */
        private val approvalTransitions = setOf(GoalTransition.StartRunning, GoalTransition.Resume)
        private val terminalGoalStates = setOf(GoalState.COMPLETED, GoalState.FAILED, GoalState.CANCELLED)
        private val pausedGoalStates = setOf(GoalState.PAUSED, GoalState.BUDGET_PAUSED)
        private val activeExecutionStates = setOf(GoalState.RUNNING, GoalState.VERIFYING)

        @Volatile private var instance: GoalPlanNotepadStore? = null

        fun get(context: Context): GoalPlanNotepadStore = synchronized(this) {
            val app = context.applicationContext
            instance?.takeIf { it.appContext === app } ?: GoalPlanNotepadStore(app).also { instance = it }
        }
    }
}
