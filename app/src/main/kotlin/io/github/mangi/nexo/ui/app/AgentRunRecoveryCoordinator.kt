package io.github.mangi.nexo.ui.app

import io.github.mangi.nexo.agent.runtime.AgentRunCheckpointStore
import io.github.mangi.nexo.agent.runtime.AgentRuntimeWire
import io.github.mangi.nexo.agent.runtime.AgentUiHandoffPayload
import io.github.mangi.nexo.agent.runtime.RuntimeDirectMediaActions
import io.github.zhh_lgtm.nexo.ui.chat.ChatRunRecovery

/** 用持久 checkpoint、终态 outbox 与 Runtime 活跃状态共同判定恢复动作。 */
internal object AgentRunRecoveryCoordinator {
    fun owner(handoff: AgentRuntimeWire.EntryHandoff): AgentUiHandoffPayload? =
        if (handoff.source == AgentRuntimeWire.AGENT_UI_HANDOFF_SOURCE) AgentUiHandoffPayload.from(handoff.payload)
        else RuntimeDirectMediaActions.chatSubjectId(handoff)?.let { AgentUiHandoffPayload(conversationId = it) }

    fun plan(
        checkpoints: List<AgentRunCheckpointStore.Checkpoint>,
        completedRuns: List<AgentRuntimeWire.CompletedRun>,
        activeStateKnown: Boolean,
        terminalStateKnown: Boolean,
        activeRunIds: Set<String>,
        locallyObservedRunIds: Set<String>,
    ): ChatRunRecovery.Plan<AgentRunCheckpointStore.Checkpoint, AgentRuntimeWire.CompletedRun> =
        ChatRunRecovery.plan(
            checkpoints = checkpoints.filter { owner(it.handoff) != null },
            results = completedRuns.filter { owner(it.handoff) != null },
            activeRunIds = activeRunIds.takeIf { activeStateKnown }, terminalKnown = terminalStateKnown,
            localRunIds = locallyObservedRunIds, checkpointId = { it.runId }, checkpointTime = { it.createdAt },
            resultId = { it.stableRunId }, resultTime = { it.createdAt },
        )

    internal val AgentRuntimeWire.CompletedRun.stableRunId: String
        get() = result.runId.ifBlank { handoff.id }
}
