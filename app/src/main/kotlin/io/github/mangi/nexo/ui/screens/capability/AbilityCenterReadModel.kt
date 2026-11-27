package io.github.mangi.nexo.ui.screens.capability

import io.github.mangi.nexo.agent.capability.ApiConnectorAuthType
import io.github.mangi.nexo.agent.capability.ApiConnectorDefinition
import io.github.mangi.nexo.agent.capability.SkillSourceDefinition
import io.github.mangi.nexo.agent.capability.SkillSourceFetchStatus
import io.github.mangi.nexo.agent.skill.SkillIndexEntry
import io.github.mangi.nexo.data.model.McpServerSetting
import io.github.zhh_lgtm.nexo.metrics.MetricDetail

internal fun abilityNamesPreview(names: Sequence<String>): String? {
    val sample = names.take(4).toList()
    if (sample.isEmpty()) return null
    return sample.take(3).joinToString(" · ") { it.take(40) } + if (sample.size > 3) " 等" else ""
}

internal enum class AbilityAttentionKind {
    SKILL_INCOMPATIBLE, MCP_CHECK_FAILED, MCP_DIRECTORY_EXPIRED, API_CREDENTIAL_UNAVAILABLE, API_NO_ACTIONS, SOURCE_FETCH_FAILED,
}

internal data class AbilityAttentionItem(val kind: AbilityAttentionKind, val name: String)

/** Only turn evidence from the owning service into a task; disabled entries and unknown health aren't failures. */
internal fun abilityAttentionItems(
    skills: List<SkillIndexEntry>?,
    mcpServers: List<McpServerSetting>?,
    apiConnectors: List<ApiConnectorDefinition>?,
    sources: List<SkillSourceDefinition>?,
    fetchedSources: List<SkillSourceFetchStatus>,
    now: Long,
    apiCredentialAvailable: Map<String, Boolean> = emptyMap(),
): List<AbilityAttentionItem> = buildList {
    skills.orEmpty().filter { it.installed && it.enabled && it.declaration.compatibilityProblems.isNotEmpty() }
        .forEach { add(AbilityAttentionItem(AbilityAttentionKind.SKILL_INCOMPATIBLE, it.name.ifBlank { it.id })) }
    mcpServers.orEmpty().filter { it.enabled }.forEach { server ->
        val kind = when {
            !server.lastError.isNullOrBlank() -> AbilityAttentionKind.MCP_CHECK_FAILED
            server.toolsExpireAt?.let { it <= now } == true -> AbilityAttentionKind.MCP_DIRECTORY_EXPIRED
            else -> null
        }
        if (kind != null) add(AbilityAttentionItem(kind, server.name.ifBlank { server.id }))
    }
    apiConnectors.orEmpty().filter { it.enabled }.forEach { connector ->
        val kind = when {
            connector.authType != ApiConnectorAuthType.NONE && apiCredentialAvailable[connector.id] == false ->
                AbilityAttentionKind.API_CREDENTIAL_UNAVAILABLE
            connector.actions.isNotEmpty() && connector.activeActions.isEmpty() -> AbilityAttentionKind.API_NO_ACTIONS
            else -> null
        }
        if (kind != null) add(AbilityAttentionItem(kind, connector.name.ifBlank { connector.id }))
    }
    val enabledSources = sources.orEmpty().filter { it.enabled }.associateBy { it.id }
    fetchedSources.filterNot { it.succeeded }.distinctBy { it.sourceId }.forEach { status ->
        enabledSources[status.sourceId]?.let { add(AbilityAttentionItem(AbilityAttentionKind.SOURCE_FETCH_FAILED, it.name)) }
    }
}

internal const val ABILITY_CALL_RUN_LIMIT = 24
internal const val ABILITY_CALL_EVENT_LIMIT = 100

internal data class AbilityCallEvent(
    val recordId: String,
    val sequence: Long,
    val tool: String,
    val source: String,
    val runStartedAt: Long,
    val elapsedMs: Long,
    val hosted: Boolean,
    val finished: Boolean,
    val success: Boolean?,
    val round: Int? = null,
)

internal data class AbilityCallsSnapshot(
    val events: List<AbilityCallEvent>,
    val missingDetails: Int,
    val runLimitReached: Boolean,
    val eventLimitReached: Boolean,
    val omittedTraceSteps: Boolean,
)

/** Trace events have no durable per-call id. Do not pair starts and finishes by name or infer outcomes. */
internal fun abilityCallsSnapshot(details: List<MetricDetail?>, runLimitReached: Boolean): AbilityCallsSnapshot {
    val events = details.filterNotNull().flatMap { detail ->
        detail.trace.mapNotNull { step ->
            val finished = when (step.kind) {
                "tool_start", "hosted_start" -> false
                "tool_finish", "hosted_finish" -> true
                else -> return@mapNotNull null
            }
            AbilityCallEvent(
                recordId = detail.run.recordId,
                sequence = step.sequence,
                tool = step.label,
                source = detail.run.source,
                runStartedAt = detail.run.startedAt,
                elapsedMs = step.elapsedMs,
                hosted = step.kind.startsWith("hosted_"),
                finished = finished,
                success = step.success.takeIf { finished },
                round = step.round,
            )
        }
    }.sortedWith(compareByDescending<AbilityCallEvent> { event ->
        val offset = event.elapsedMs.coerceAtLeast(0L)
        if (event.runStartedAt <= 0L) 0L else event.runStartedAt.coerceAtMost(Long.MAX_VALUE - offset) + offset
    }.thenBy { it.recordId }.thenByDescending { it.sequence })
    return AbilityCallsSnapshot(
        events = events.take(ABILITY_CALL_EVENT_LIMIT),
        missingDetails = details.count { it == null },
        runLimitReached = runLimitReached,
        eventLimitReached = events.size > ABILITY_CALL_EVENT_LIMIT,
        omittedTraceSteps = details.any { (it?.run?.omittedTraceSteps ?: 0L) > 0L },
    )
}
