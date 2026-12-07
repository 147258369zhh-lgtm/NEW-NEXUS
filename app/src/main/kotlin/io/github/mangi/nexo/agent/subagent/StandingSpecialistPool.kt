package io.github.mangi.nexo.agent.subagent

import android.content.Context
import io.github.mangi.nexo.fork.meeting.MeetingModelOption
import io.github.mangi.nexo.fork.meeting.MeetingParticipantEntity
import io.github.mangi.nexo.fork.meeting.MeetingRepository
import io.github.mangi.nexo.fork.meeting.MeetingRoomCreationBridge
import io.github.zhh_lgtm.nexo.kernel.api.StandingSpecialistDescriptor
import io.github.zhh_lgtm.nexo.kernel.api.SubagentLifecycleMode

internal data class SubagentPoolPartition(
    val host: StandingSpecialistDescriptor?,
    val standingSpecialists: List<StandingSpecialistDescriptor>,
)

internal data class RecruitedMeetingSpecialist(
    val participant: MeetingParticipantEntity,
    val profile: SubagentProfile,
    val selectedModel: MeetingModelOption?,
)

/**
 * Explicit boundary between:
 * 1. **Ephemeral Chat Subagents** (`SubagentLifecycleMode.EPHEMERAL`): spawn-and-dispose helpers for
 *    main-chat subtasks; never persisted to `agents/<name>.md` or the standing specialist pool.
 * 2. **Standing Specialist Pool** (`SubagentLifecycleMode.STANDING_SPECIALIST`): durable built-in and
 *    user-defined specialists (excluding `meeting-host`) ready for Meeting Rooms, plus room-scoped
 *    ad-hoc specialist recruitment.
 */
internal object StandingSpecialistPool {
    fun listStandingSpecialists(
        catalog: List<SubagentProfile> = SubagentProfileCatalog.listAll(),
    ): List<StandingSpecialistDescriptor> = catalog
        .filter { it.isStandingSpecialist && it.name != SubagentProfile.TYPE_MEETING_HOST }
        .map { it.toDescriptor() }

    fun partition(
        catalog: List<SubagentProfile> = SubagentProfileCatalog.listAll(),
    ): SubagentPoolPartition {
        val host = catalog.firstOrNull { it.name == SubagentProfile.TYPE_MEETING_HOST }?.toDescriptor()
        val specialists = listStandingSpecialists(catalog)
        return SubagentPoolPartition(host = host, standingSpecialists = specialists)
    }

    fun resolveStandingSpecialist(
        name: String,
        catalog: List<SubagentProfile> = SubagentProfileCatalog.listAll(),
    ): SubagentProfile? {
        val normalized = name.trim().lowercase()
        if (normalized.isEmpty() || normalized == SubagentProfile.TYPE_MEETING_HOST) return null
        return catalog.firstOrNull { it.name.equals(normalized, ignoreCase = true) && it.isStandingSpecialist }
    }

    /**
     * Spawns an ephemeral chat subagent that is strictly scoped to a single turn/run and never
     * written into the persistent Standing Specialist Pool.
     */
    fun createEphemeralSubagent(
        name: String?,
        customRole: String,
        customTools: List<String>? = null,
    ): SubagentProfile {
        val cleanName = name?.trim()?.lowercase()
            ?.replace(Regex("[^a-z0-9_-]+"), "-")
            ?.trim('-')
            ?.takeIf(String::isNotBlank)
            ?: "ephemeral-worker"
        val cleanRole = customRole.trim().ifBlank { "临时专职 Subagent（$cleanName）" }
        val filteredTools = customTools
            ?.map(String::trim)
            ?.filter { it.isNotEmpty() && it !in SubagentProfile.FORBIDDEN_TOOLS }
            ?.distinct()
        return SubagentProfile(
            name = cleanName,
            displayName = cleanName,
            summary = cleanRole.take(120),
            whenToUse = cleanRole,
            toolHighlights = filteredTools?.take(8)
                ?: listOf("read_file", "glob_files", "grep_files", "web_search"),
            roleInstruction = cleanRole,
            allowWriteFilesAndTerminal = filteredTools != null,
            builtin = false,
            explicitTools = filteredTools?.toSet() ?: setOf("*"),
            filePath = null,
            lifecycleMode = SubagentLifecycleMode.EPHEMERAL,
        ).withRequestedTools(filteredTools)
    }

    /**
     * Ad-hoc recruitment of a specialist into one Meeting Room without mutating the persistent
     * global Standing Specialist Pool. Uses [MeetingRoomCreationBridge.chooseModel] when models
     * are available and persists only a room-scoped [MeetingParticipantEntity].
     */
    suspend fun recruitAdHocSpecialistForMeeting(
        context: Context,
        roomId: String,
        profileName: String,
        displayName: String,
        roleSummary: String,
        availableModels: List<MeetingModelOption>? = null,
        usedModels: List<MeetingModelOption> = emptyList(),
        customTools: List<String>? = null,
    ): RecruitedMeetingSpecialist {
        val normalized = profileName.trim().lowercase()
            .replace(Regex("[^a-z0-9_-]+"), "-")
            .trim('-')
        require(normalized.isNotBlank() && normalized != SubagentProfile.TYPE_MEETING_HOST) {
            "招募的专家名称无效或与主持人冲突"
        }
        val models = availableModels ?: runCatching {
            MeetingRoomCreationBridge.loadOptions(context).models
        }.getOrDefault(emptyList())
        val selectedModel = if (models.isNotEmpty()) {
            MeetingRoomCreationBridge.chooseModel(
                models = models,
                role = normalized,
                isHost = false,
                used = usedModels,
                requiresTools = true,
            )
        } else {
            null
        }
        val participant = MeetingRepository.createDynamicParticipant(
            context = context,
            roomId = roomId,
            profileName = normalized,
            displayName = displayName.trim().ifBlank { normalized },
            profileSummary = roleSummary.trim().ifBlank { "临时招募会议专家：$displayName" },
            providerId = selectedModel?.providerId,
            modelId = selectedModel?.modelId,
        )
        val ephemeralProfile = createEphemeralSubagent(
            name = participant.profileName,
            customRole = participant.profileSummary,
            customTools = customTools,
        ).copy(displayName = participant.displayName)
        return RecruitedMeetingSpecialist(
            participant = participant,
            profile = ephemeralProfile,
            selectedModel = selectedModel,
        )
    }

    private fun SubagentProfile.toDescriptor(): StandingSpecialistDescriptor = StandingSpecialistDescriptor(
        profileName = name,
        displayName = displayName,
        summary = summary,
        whenToUse = whenToUse,
        lifecycleMode = lifecycleMode,
        builtIn = builtin,
        toolHighlights = toolHighlights,
        prefersReasoning = modelRequirements.prefersReasoning,
        prefersVision = modelRequirements.prefersVision,
        prefersStructuredOutput = modelRequirements.prefersStructuredOutput,
    )
}
