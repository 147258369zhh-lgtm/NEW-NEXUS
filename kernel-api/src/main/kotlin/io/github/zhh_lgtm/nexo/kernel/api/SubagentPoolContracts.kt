package io.github.zhh_lgtm.nexo.kernel.api

/**
 * Explicit lifecycle partition separating spawn-and-dispose chat subagents from
 * durable standing specialists available for Meeting Room recruitment.
 */
enum class SubagentLifecycleMode(val wireValue: String) {
    EPHEMERAL("ephemeral"),
    STANDING_SPECIALIST("standing_specialist"),
    ;

    val isPersisted: Boolean
        get() = this == STANDING_SPECIALIST

    companion object {
        fun fromWireValue(value: String?): SubagentLifecycleMode? {
            val normalized = value?.trim()?.lowercase().orEmpty()
            if (normalized.isEmpty()) return null
            return entries.firstOrNull {
                it.wireValue == normalized || it.name.equals(normalized, ignoreCase = true)
            }
        }
    }
}

/**
 * Pure-Kotlin descriptor of a specialist agent available in Nexo's Standing Specialist Pool.
 */
data class StandingSpecialistDescriptor(
    val profileName: String,
    val displayName: String,
    val summary: String,
    val whenToUse: String = "",
    val lifecycleMode: SubagentLifecycleMode = SubagentLifecycleMode.STANDING_SPECIALIST,
    val builtIn: Boolean = true,
    val toolHighlights: List<String> = emptyList(),
    val prefersReasoning: Boolean = false,
    val prefersVision: Boolean = false,
    val prefersStructuredOutput: Boolean = false,
) {
    init {
        require(profileName.isNotBlank()) { "StandingSpecialistDescriptor profileName must not be blank" }
        require(displayName.isNotBlank()) { "StandingSpecialistDescriptor displayName must not be blank" }
    }
}

/**
 * Target destinations for one-tap Meeting Room outcome handoff.
 */
enum class MeetingHandoffTarget(val wireValue: String) {
    SCHEDULED_TASK("scheduled_task"),
    WORKSPACE_DELIVERABLE("workspace_deliverable"),
    ;

    companion object {
        fun fromWireValue(value: String?): MeetingHandoffTarget? {
            val normalized = value?.trim()?.lowercase().orEmpty()
            if (normalized.isEmpty()) return null
            return entries.firstOrNull {
                it.wireValue == normalized || it.name.equals(normalized, ignoreCase = true)
            }
        }
    }
}

data class MeetingOutcomeHandoffRequest(
    val roomId: String,
    val target: MeetingHandoffTarget,
    val title: String,
    val summaryMarkdown: String,
    val relativeWorkspacePath: String? = null,
    val scheduleIntervalMinutes: Long? = null,
    val scheduleOnceAtMs: Long? = null,
    val deterministicStepsJson: String? = null,
    val sourceMessageIds: List<String> = emptyList(),
) {
    init {
        require(roomId.isNotBlank()) { "MeetingOutcomeHandoffRequest roomId must not be blank" }
        require(title.isNotBlank() && title.length <= 100) { "MeetingOutcomeHandoffRequest title must be 1..100 chars" }
        require(summaryMarkdown.isNotBlank()) { "MeetingOutcomeHandoffRequest summaryMarkdown must not be blank" }
        require(scheduleIntervalMinutes == null || scheduleIntervalMinutes >= 15L) {
            "scheduleIntervalMinutes must be >= 15 when set"
        }
        require(scheduleIntervalMinutes == null || scheduleOnceAtMs == null) {
            "Specify either scheduleIntervalMinutes or scheduleOnceAtMs, not both"
        }
    }
}

data class MeetingOutcomeHandoffResult(
    val target: MeetingHandoffTarget,
    val roomId: String,
    val taskDefinitionId: String? = null,
    val workspaceRelativePath: String? = null,
    val workspaceHostPath: String? = null,
    val artifactHandleId: String? = null,
    val createdAtMs: Long,
) {
    init {
        require(roomId.isNotBlank()) { "MeetingOutcomeHandoffResult roomId must not be blank" }
        require(createdAtMs >= 0L) { "MeetingOutcomeHandoffResult createdAtMs must be non-negative" }
        when (target) {
            MeetingHandoffTarget.SCHEDULED_TASK ->
                require(!taskDefinitionId.isNullOrBlank()) { "SCHEDULED_TASK handoff requires taskDefinitionId" }
            MeetingHandoffTarget.WORKSPACE_DELIVERABLE -> {
                require(!workspaceRelativePath.isNullOrBlank()) { "WORKSPACE_DELIVERABLE handoff requires workspaceRelativePath" }
                require(!artifactHandleId.isNullOrBlank() && ArtifactHandleIds.isValid(artifactHandleId)) {
                    "WORKSPACE_DELIVERABLE handoff requires valid artifactHandleId"
                }
            }
        }
    }
}
