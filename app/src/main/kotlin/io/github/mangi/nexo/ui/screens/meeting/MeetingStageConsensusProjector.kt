package io.github.mangi.nexo.ui.screens.meeting

import androidx.compose.runtime.Immutable
import io.github.mangi.nexo.fork.meeting.MeetingAuthorType
import io.github.mangi.nexo.fork.meeting.MeetingEventEntity
import io.github.mangi.nexo.fork.meeting.MeetingRoomStatus
import io.github.mangi.nexo.fork.meeting.MeetingRoomUiState
import io.github.mangi.nexo.fork.meeting.MeetingTaskStatus
import io.github.mangi.nexo.fork.meeting.MeetingWorkflowTemplate
import io.github.mangi.nexo.ui.components.MeetingSpeechDigestExtractor
import org.json.JSONObject

internal enum class MeetingStageTone { Idle, Active, Completed, Failed }

internal enum class MeetingStageStepState { Pending, Active, Completed, Skipped, Failed }

@Immutable
internal data class MeetingStageStepUi(
    val id: String,
    val title: String,
    val state: MeetingStageStepState,
)

@Immutable
internal data class MeetingActiveSpeakerUi(
    val profileName: String,
    val displayName: String,
    val isHost: Boolean,
    val isRunning: Boolean,
    val statusLabel: String,
)

@Immutable
internal data class MeetingStageConsensusModel(
    val phasePill: String,
    val phaseTone: MeetingStageTone,
    val progressFraction: Float,
    val progressCounter: String,
    val statusHint: String,
    val workflowTitle: String?,
    val stageIndex: Int?,
    val stageTotal: Int?,
    val activeSpeakers: List<MeetingActiveSpeakerUi>,
    val consensusHeadline: String?,
    val consensusBullets: List<String>,
    val hasSummaryMessage: Boolean,
    val stages: List<MeetingStageStepUi> = emptyList(),
    val workflowCompleted: Boolean = false,
)

/**
 * Pure-JVM projector turning [MeetingRoomUiState] + workflow checkpoint events into a compact
 * stage progress & distilled consensus card for small mobile viewports.
 */
internal object MeetingStageConsensusProjector {
    private const val CHECKPOINT_PREFIX = "workflow_checkpoint:"
    private val COMPLETED_STATES = setOf(
        "committed",
        "completed",
        "done",
        "skipped",
        "skipped_not_needed",
        "passed",
    )
    private val SKIPPED_STATES = setOf("skipped", "skipped_not_needed")
    private val FAILED_STATES = setOf(
        "failed",
        "interrupted",
        "cancelled",
        "blocked",
        "blocked_missing_input",
        "blocked_dependency",
        "blocked_invalid_graph",
    )

    fun project(state: MeetingRoomUiState): MeetingStageConsensusModel {
        val workflow = state.room.workflowSnapshotJson
            ?.takeIf { it.isNotBlank() }
            ?.let { raw -> runCatching { MeetingWorkflowTemplate.decode(raw) }.getOrNull() }
        val resetBarrierId = state.timelineEvents
            .asSequence()
            .filter { it.roomId == state.room.id && it.type in setOf("workflow_template_changed", "workflow_round_reset") }
            .maxOfOrNull { it.id } ?: Long.MIN_VALUE
        val checkpoints = parseLatestRunCheckpoints(state.timelineEvents, state.room.id, afterEventId = resetBarrierId)
        val completedTasks = state.latestRoundTasks.count { it.status == MeetingTaskStatus.COMPLETED }
        val totalTasks = state.latestRoundTasks.size

        val activeSpeakers = deriveActiveSpeakers(state)
        val (consensusHeadline, consensusBullets) = deriveConsensus(state)

        if (workflow != null && workflow.stages.isNotEmpty()) {
            val totalStages = workflow.stages.size
            val validStageIds = workflow.stages.mapTo(hashSetOf()) { it.id }
            val completedStageIds = checkpoints
                .filter { it.stageId in validStageIds && it.state in COMPLETED_STATES }
                .mapTo(linkedSetOf()) { it.stageId }
            val skippedStageIds = checkpoints
                .filter { it.stageId in validStageIds && it.state in SKIPPED_STATES }
                .mapTo(linkedSetOf()) { it.stageId }
            val failedStageIds = checkpoints
                .filter { it.stageId in validStageIds && it.state in FAILED_STATES }
                .mapTo(linkedSetOf()) { it.stageId }
            val latestStageCheckpoint = checkpoints.lastOrNull { cp ->
                cp.stageId in validStageIds
            }
            val failedCheckpoint = checkpoints.lastOrNull {
                it.state in FAILED_STATES
            }
            val runFinishedCompleted = checkpoints.any { it.stageId == "run" && it.state == "completed" }
            val runDelivered = checkpoints.any { it.stageId == "run" && it.state in setOf("completed", "partial") }
            val activeStage = latestStageCheckpoint?.let { cp ->
                workflow.stages.firstOrNull { it.id == cp.stageId }
            } ?: workflow.stages.firstOrNull { it.id !in completedStageIds } ?: workflow.stages.last()
            val stageIdx = (workflow.stages.indexOfFirst { it.id == activeStage.id }.coerceAtLeast(0)) + 1

            val allCompleted = completedStageIds.size >= totalStages ||
                runFinishedCompleted ||
                (state.latestSummary != null && !state.isRunning && !state.isFailed && failedCheckpoint == null && checkpoints.isNotEmpty())
            val tone = when {
                state.isFailed || (failedCheckpoint != null && !state.isRunning) -> MeetingStageTone.Failed
                state.isRunning -> MeetingStageTone.Active
                allCompleted || state.latestSummary != null -> MeetingStageTone.Completed
                else -> MeetingStageTone.Idle
            }
            val fraction = when (tone) {
                MeetingStageTone.Completed -> 1f
                MeetingStageTone.Idle -> if (completedStageIds.isEmpty()) 0f else completedStageIds.size.toFloat() / totalStages
                else -> ((completedStageIds.size + if (state.isRunning) 0.4f else 0f) / totalStages).coerceIn(0.08f, 0.96f)
            }
            val stageSteps = workflow.stages.map { stage ->
                val stepState = when {
                    stage.id in failedStageIds -> MeetingStageStepState.Failed
                    stage.id in skippedStageIds -> MeetingStageStepState.Skipped
                    stage.id in completedStageIds -> MeetingStageStepState.Completed
                    state.isRunning && stage.id == activeStage.id -> MeetingStageStepState.Active
                    allCompleted -> MeetingStageStepState.Completed
                    else -> MeetingStageStepState.Pending
                }
                MeetingStageStepUi(id = stage.id, title = stage.title, state = stepState)
            }
            val counter = if (totalTasks > 0) "$completedTasks/$totalTasks" else "$stageIdx/$totalStages"
            return MeetingStageConsensusModel(
                phasePill = "阶段 $stageIdx/$totalStages · ${activeStage.title}",
                phaseTone = tone,
                progressFraction = fraction,
                progressCounter = counter,
                statusHint = buildHint(state, workflow.title),
                workflowTitle = workflow.title,
                stageIndex = stageIdx,
                stageTotal = totalStages,
                activeSpeakers = activeSpeakers,
                consensusHeadline = consensusHeadline,
                consensusBullets = consensusBullets,
                hasSummaryMessage = state.latestSummary != null,
                stages = stageSteps,
                workflowCompleted = !state.isRunning && (allCompleted || runDelivered),
            )
        }

        val hasActiveTasks = state.latestRoundTasks.any {
            it.status == MeetingTaskStatus.RUNNING || it.status == MeetingTaskStatus.QUEUED
        }
        val (phasePill, phaseTone) = when {
            state.isFailed -> "本轮中断" to MeetingStageTone.Failed
            state.isRunning && hasActiveTasks -> "并行讨论中" to MeetingStageTone.Active
            state.isRunning -> "主持归纳中" to MeetingStageTone.Active
            state.latestSummary != null -> "本轮已收敛" to MeetingStageTone.Completed
            state.room.status == MeetingRoomStatus.WAITING_FOR_USER -> "等待继续" to MeetingStageTone.Completed
            else -> "待命" to MeetingStageTone.Idle
        }
        val progressFraction = when {
            totalTasks > 0 -> (completedTasks.toFloat() / totalTasks.toFloat()).coerceIn(0f, 1f)
            phaseTone == MeetingStageTone.Completed -> 1f
            phaseTone == MeetingStageTone.Active -> 0.5f
            else -> 0f
        }
        val progressCounter = if (totalTasks > 0) {
            "$completedTasks/$totalTasks"
        } else {
            "${state.mentionCandidates.size} 位专家"
        }
        return MeetingStageConsensusModel(
            phasePill = phasePill,
            phaseTone = phaseTone,
            progressFraction = progressFraction,
            progressCounter = progressCounter,
            statusHint = buildHint(state, workflowTitle = null),
            workflowTitle = null,
            stageIndex = null,
            stageTotal = null,
            activeSpeakers = activeSpeakers,
            consensusHeadline = consensusHeadline,
            consensusBullets = consensusBullets,
            hasSummaryMessage = state.latestSummary != null,
        )
    }

    private data class WorkflowCheckpoint(
        val runId: String,
        val stageId: String,
        val state: String,
    )

    private fun parseLatestRunCheckpoints(
        events: List<MeetingEventEntity>,
        roomId: String,
        afterEventId: Long = Long.MIN_VALUE,
    ): List<WorkflowCheckpoint> {
        val parsed = events
            .asSequence()
            .filter { it.roomId == roomId && it.id > afterEventId && it.type.startsWith(CHECKPOINT_PREFIX) }
            .sortedBy { it.id }
            .mapNotNull { event ->
                val payload = runCatching { JSONObject(event.payloadJson) }.getOrNull()
                val parts = event.type.removePrefix(CHECKPOINT_PREFIX).split(':')
                val runId = payload?.optString("run_id").orEmpty().ifBlank { parts.getOrNull(0).orEmpty() }
                val stageId = payload?.optString("stage_id").orEmpty().ifBlank { parts.getOrNull(1).orEmpty() }
                val state = payload?.optString("state").orEmpty().ifBlank { parts.getOrNull(3).orEmpty() }
                if (runId.isBlank() || stageId.isBlank()) null
                else WorkflowCheckpoint(runId = runId, stageId = stageId, state = state.lowercase())
            }
            .toList()
        val latestRunId = parsed.lastOrNull()?.runId ?: return emptyList()
        return parsed.filter { it.runId == latestRunId }
    }

    private fun deriveActiveSpeakers(state: MeetingRoomUiState): List<MeetingActiveSpeakerUi> {
        val tasksByProfile = state.latestRoundTasks.associateBy { it.participantProfile }
        return state.participants.mapNotNull { participant ->
            val task = tasksByProfile[participant.profileName]
            when {
                task?.status == MeetingTaskStatus.RUNNING -> MeetingActiveSpeakerUi(
                    profileName = participant.profileName,
                    displayName = participant.displayName,
                    isHost = participant.isHost,
                    isRunning = true,
                    statusLabel = "发言中",
                )
                task?.status == MeetingTaskStatus.QUEUED -> MeetingActiveSpeakerUi(
                    profileName = participant.profileName,
                    displayName = participant.displayName,
                    isHost = participant.isHost,
                    isRunning = false,
                    statusLabel = "排队中",
                )
                participant.isHost && state.isRunning -> MeetingActiveSpeakerUi(
                    profileName = participant.profileName,
                    displayName = participant.displayName,
                    isHost = true,
                    isRunning = true,
                    statusLabel = "协调归纳",
                )
                else -> null
            }
        }.sortedWith(compareByDescending<MeetingActiveSpeakerUi> { it.isRunning }.thenBy { it.isHost })
    }

    private fun deriveConsensus(state: MeetingRoomUiState): Pair<String?, List<String>> {
        val summaryText = state.latestSummary?.content?.trim().orEmpty()
        if (summaryText.isNotEmpty()) {
            val bullets = MeetingSpeechDigestExtractor.extractBullets(summaryText, maxBullets = 3, maxChars = 90)
            if (bullets.isNotEmpty()) {
                return bullets.first() to bullets
            }
        }
        val latestUserIdx = state.messages.indexOfLast { it.authorType == MeetingAuthorType.USER }
        val roundReplies = state.messages
            .drop((latestUserIdx + 1).coerceAtLeast(0))
            .filter {
                (it.authorType == MeetingAuthorType.AGENT || it.authorType == MeetingAuthorType.HOST) &&
                    it.content.isNotBlank()
            }
        if (roundReplies.isEmpty()) return null to emptyList()
        val viewpoints = roundReplies.takeLast(3).mapNotNull { msg ->
            val firstBullet = MeetingSpeechDigestExtractor.extractBullets(msg.content, maxBullets = 1, maxChars = 72)
                .firstOrNull() ?: return@mapNotNull null
            "${msg.authorName}：$firstBullet"
        }
        return viewpoints.firstOrNull() to viewpoints
    }

    private fun buildHint(state: MeetingRoomUiState, workflowTitle: String?): String = when {
        state.isRunning && state.completingTasks > 0 -> "${state.completingTasks} 位成员正在并行推进"
        state.isRunning -> "主持人正在协调并收敛本轮结论"
        state.isFailed -> "本轮未完成，可点按成员查看进程后重试"
        state.latestSummary != null -> workflowTitle?.let { "$it · 已生成本轮共识" } ?: "本轮已生成阶段共识"
        state.isWaiting -> "本轮已结束，可继续追问或开启下一轮"
        else -> workflowTitle ?: "@ 一位直达执行，@ 多位并行讨论"
    }
}
