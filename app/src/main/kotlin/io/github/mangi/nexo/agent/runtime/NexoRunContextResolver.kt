package io.github.mangi.nexo.agent.runtime

import android.content.Context
import io.github.mangi.nexo.agent.workflow.GoalPlanNotepadStore
import io.github.zhh_lgtm.nexo.kernel.api.GoalId
import io.github.zhh_lgtm.nexo.kernel.api.GoalState
import io.github.zhh_lgtm.nexo.kernel.api.RunBudget
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking

/** Trusted admission metadata: no model instructions, credentials or user content. */
internal data class NexoRunContext(
    val projectId: String? = null,
    val goalId: GoalId? = null,
    val goalBudget: RunBudget? = null,
    val ownerApprovedBudget: Boolean = false,
    val interactiveBudget: RunBudget? = null,
) {
    init {
        require(goalId != null || goalBudget == null)
        require(!ownerApprovedBudget || goalBudget != null)
    }
}

/** Resolve once inside successful admission; execution must use the committed association. */
internal class NexoRunContextResolver(context: Context) {
    private val appContext = context.applicationContext

    fun resolve(request: AgentRuntimeWire.RunRequest): NexoRunContext = runBlocking(Dispatchers.IO) {
        val handoff = request.handoff
        val ui = handoff?.takeIf { it.source == AgentRuntimeWire.AGENT_UI_HANDOFF_SOURCE }
            ?.let { AgentUiHandoffPayload.from(it.payload) }
        val packageSubject = RuntimePackageActions.subject(handoff)
        val conversationId = ui?.conversationId?.takeIf(String::isNotBlank) ?: packageSubject?.takeIf { it.kind == io.github.mangi.nexo.data.model.ConversationSubject.Kind.CHAT }?.id
        // Legacy bindings are retained on disk, but no longer participate in run admission.
        if (request.operation == AgentRuntimeWire.OP_MODEL_TASK) RuntimeModelTasks.kind(request)
        val snapshot = if (conversationId != null && ui?.workflowMode.equals("GOAL", ignoreCase = true)) {
            GoalPlanNotepadStore.get(appContext).executionSnapshot(conversationId)
        } else null
        val goal = snapshot?.goal?.also {
            check(it.sessionId.value == conversationId) { "GOAL_SCOPE_MISMATCH" }
        }?.takeUnless { it.state in setOf(GoalState.COMPLETED, GoalState.FAILED, GoalState.CANCELLED) }
        NexoRunContext(goalId = goal?.goalId, goalBudget = goal?.budget,
            ownerApprovedBudget = goal != null && snapshot?.ownerBudgetGoalId == goal.goalId,
            interactiveBudget = AgentRunResourceSettings.budgetFor(request))
    }
}
