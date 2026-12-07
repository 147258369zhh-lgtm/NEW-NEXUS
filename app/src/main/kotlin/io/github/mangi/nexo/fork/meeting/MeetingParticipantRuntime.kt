package io.github.mangi.nexo.fork.meeting

import android.content.Context
import io.github.mangi.nexo.agent.runtime.AgentEvent
import io.github.mangi.nexo.agent.runtime.AgentExecutionPort
import io.github.mangi.nexo.agent.runtime.AgentRuntimeClient
import io.github.mangi.nexo.agent.runtime.AgentRuntimeWire
import io.github.mangi.nexo.core.AndroidAgentLogger
import io.github.mangi.nexo.data.model.ModelCandidatePurpose
import io.github.mangi.nexo.data.repository.ResolvedSubagentConfig
import io.github.mangi.nexo.data.repository.RuntimeConfigRepository

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible

/** Meeting orchestration shapes tasks; this port resolves models and uses the shared Runtime. */
internal interface MeetingParticipantRuntime {
    suspend fun configuration(
        participant: MeetingParticipantEntity,
        candidateRoutingEnabled: Boolean = false,
        requiresTools: Boolean = true,
        requiresVision: Boolean = false,
        /** 调用方已知的本轮请求输入估算；拿不到时保持 0。 */
        estimatedInputTokens: Int = 0,
    ): ResolvedSubagentConfig
    fun execute(context: Context, request: AgentRuntimeWire.RunRequest, onEvent: (AgentEvent) -> Unit): AgentRuntimeWire.RunResult
    suspend fun executeSuspend(
        context: Context,
        request: AgentRuntimeWire.RunRequest,
        onEvent: (AgentEvent) -> Unit,
    ): AgentRuntimeWire.RunResult = runInterruptible(Dispatchers.IO) { execute(context, request, onEvent) }
    suspend fun cancel(context: Context, runId: String) {
        AgentRuntimeClient(context.applicationContext, AndroidAgentLogger).cancelRunSuspend(runId)
    }
    fun acknowledge(context: Context, runId: String): Boolean = false
}

internal object DefaultMeetingParticipantRuntime : MeetingParticipantRuntime {
    override suspend fun configuration(
        participant: MeetingParticipantEntity,
        candidateRoutingEnabled: Boolean,
        requiresTools: Boolean,
        requiresVision: Boolean,
        estimatedInputTokens: Int,
    ): ResolvedSubagentConfig {
        val primary = io.github.mangi.nexo.application.model.NexoModelCatalog.currentPrimaryRuntimeConfig()
            ?: io.github.mangi.nexo.agent.model.AgentModelClient.loadConfig()
        return RuntimeConfigRepository.subagentRuntimeConfig(
            primaryConfig = primary,
            profileName = participant.profileName,
            explicitProviderId = participant.providerId,
            explicitModelId = participant.modelId,
            allowCandidateRouting = candidateRoutingEnabled,
            candidatePurpose = ModelCandidatePurpose.MEETING,
            requiresTools = requiresTools,
            requiresVision = requiresVision,
            estimatedInputTokens = estimatedInputTokens,
        )
    }

    override fun execute(context: Context, request: AgentRuntimeWire.RunRequest, onEvent: (AgentEvent) -> Unit) =
        AgentExecutionPort.run(context.applicationContext, request, onEvent)

    override suspend fun executeSuspend(
        context: Context,
        request: AgentRuntimeWire.RunRequest,
        onEvent: (AgentEvent) -> Unit,
    ): AgentRuntimeWire.RunResult =
        AgentExecutionPort.runSuspend(context.applicationContext, request, onEvent)

    override suspend fun cancel(context: Context, runId: String) {
        AgentRuntimeClient(context.applicationContext, AndroidAgentLogger).cancelRunSuspend(runId)
    }

    override fun acknowledge(context: Context, runId: String): Boolean =
        AgentRuntimeClient(context.applicationContext, AndroidAgentLogger).ackResult(runId)
}

internal enum class MeetingExecutionPhase { PLANNING, WORK, SUMMARY, FACILITATION, INTERVIEW }
