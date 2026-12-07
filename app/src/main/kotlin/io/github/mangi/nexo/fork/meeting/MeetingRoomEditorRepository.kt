package io.github.mangi.nexo.fork.meeting

import android.content.Context
import androidx.room.withTransaction
import org.json.JSONArray
import org.json.JSONObject

internal data class MeetingRoomEditSpec(
    val title: String,
    val hostProfile: String,
    val participants: List<MeetingParticipantDraft>,
    val templateId: String?,
    val templateVersion: Int = 1,
)

internal object MeetingRoomEditorRepository {
    /**
     * Returns true when the room already completed at least one workflow delivery for [templateId]
     * after the most recent template switch or explicit new-round reset.
     */
    suspend fun hasCompletedWorkflowDelivery(
        context: Context,
        roomId: String,
        templateId: String,
    ): Boolean {
        val dao = MeetingDatabase.get(context).meetingDao()
        val templateChangedId = dao.latestEvent(roomId, "workflow_template_changed")?.id ?: Long.MIN_VALUE
        val roundResetId = dao.latestEvent(roomId, "workflow_round_reset")?.id ?: Long.MIN_VALUE
        val barrierId = maxOf(templateChangedId, roundResetId)
        val checkpoints = dao.workflowCheckpoints(roomId)
        return checkpoints.any { event ->
            if (event.id <= barrierId) return@any false
            val payload = runCatching { JSONObject(event.payloadJson) }.getOrNull() ?: return@any false
            val stageId = payload.optString("stage_id")
            val state = payload.optString("state")
            val eventTemplateId = payload.optString("template_id")
            val submitted = payload.optInt("submitted", 0)
            stageId == "run" &&
                (eventTemplateId.isBlank() || eventTemplateId == templateId) &&
                (state == "completed" || (state == "partial" && submitted > 0))
        }
    }

    /** Arms the workflow room so the next user message executes a fresh full multi-stage workflow. */
    suspend fun requestNewWorkflowRound(
        context: Context,
        roomId: String,
        now: Long = System.currentTimeMillis(),
    ) {
        val db = MeetingDatabase.get(context)
        db.withTransaction {
            val dao = db.meetingDao()
            val room = dao.room(roomId) ?: return@withTransaction
            require(room.status != MeetingRoomStatus.RUNNING) { "会议室运行中，请先停止当前轮次" }
            dao.insertEvent(
                MeetingEventEntity(
                    roomId = roomId,
                    type = "workflow_round_reset",
                    payloadJson = JSONObject().put("requested_at", now).toString(),
                    createdAt = now,
                ),
            )
            dao.updateRoom(room.copy(updatedAt = now))
        }
    }

    /**
     * Atomically updates a meeting room's title, workflow preset, host, participants, and model bindings.
     * Participants with existing messages or tasks are disabled instead of deleted to keep history inspectable.
     */
    suspend fun updateRoomConfiguration(
        context: Context,
        roomId: String,
        spec: MeetingRoomEditSpec,
        now: Long = System.currentTimeMillis(),
    ) {
        val normalizedTitle = spec.title.trim().take(120)
        require(normalizedTitle.isNotBlank()) { "会议室名称不能为空" }
        require(spec.hostProfile.isNotBlank()) { "主持人不能为空" }
        val workflow = spec.templateId?.let { id ->
            requireNotNull(MeetingWorkflowCatalog.find(id)) { "会议用途不可用" }
                .also { require(it.version == spec.templateVersion) { "会议用途版本已变化，请重新选择" } }
        }
        val orderedDrafts = buildList {
            val hostDraft = spec.participants.firstOrNull { it.profileName == spec.hostProfile }
                ?: error("所选主持人不在成员列表中")
            add(hostDraft.copy(isHost = true))
            spec.participants
                .filter { it.profileName.isNotBlank() && it.profileName != spec.hostProfile }
                .distinctBy { it.profileName }
                .forEach { add(it.copy(isHost = false)) }
        }
        val selectedByProfile = orderedDrafts.associateBy { it.profileName }
        val db = MeetingDatabase.get(context)
        db.withTransaction {
            val dao = db.meetingDao()
            val room = dao.room(roomId) ?: throw IllegalArgumentException("MEETING_NOT_FOUND")
            require(room.status != MeetingRoomStatus.RUNNING) { "会议室运行中，请先停止本轮后再修改配置" }

            val previousTemplateId = room.workflowSnapshotJson
                ?.takeIf { it.isNotBlank() }
                ?.let { raw -> runCatching { MeetingWorkflowTemplate.decode(raw).id }.getOrNull() }
            val nextWorkflowJson = when {
                spec.templateId == null -> null
                spec.templateId == previousTemplateId && !room.workflowSnapshotJson.isNullOrBlank() ->
                    room.workflowSnapshotJson
                else -> workflow?.encode()
            }
            dao.updateRoom(
                room.copy(
                    title = normalizedTitle,
                    hostProfile = spec.hostProfile,
                    workflowSnapshotJson = nextWorkflowJson,
                    updatedAt = now,
                ),
            )

            val existingParticipants = dao.participants(roomId)
            val messages = dao.messages(roomId)
            val tasks = dao.tasks(roomId)
            val profilesWithHistory = buildSet {
                messages.mapNotNullTo(this) { it.authorProfile }
                tasks.mapTo(this) { it.participantProfile }
            }

            val updatedEntities = mutableListOf<MeetingParticipantEntity>()
            orderedDrafts.forEachIndexed { index, draft ->
                val existing = existingParticipants.firstOrNull { it.profileName == draft.profileName }
                updatedEntities.add(
                    MeetingParticipantEntity(
                        roomId = roomId,
                        profileName = draft.profileName,
                        displayName = draft.displayName.trim().ifBlank { existing?.displayName ?: draft.profileName },
                        profileSummary = draft.profileSummary.trim().ifBlank { existing?.profileSummary.orEmpty() },
                        providerId = draft.providerId?.trim()?.takeIf(String::isNotEmpty),
                        modelId = draft.modelId?.trim()?.takeIf(String::isNotEmpty),
                        isHost = index == 0,
                        sortOrder = index,
                        enabled = true,
                    ),
                )
            }
            var disabledOrder = orderedDrafts.size
            existingParticipants
                .filter { it.profileName !in selectedByProfile }
                .forEach { removed ->
                    if (removed.profileName in profilesWithHistory) {
                        updatedEntities.add(
                            removed.copy(
                                isHost = false,
                                enabled = false,
                                sortOrder = disabledOrder++,
                            ),
                        )
                    } else {
                        dao.deleteParticipant(roomId, removed.profileName)
                    }
                }
            dao.insertParticipants(updatedEntities)

            if (previousTemplateId != spec.templateId) {
                dao.insertEvent(
                    MeetingEventEntity(
                        roomId = roomId,
                        type = "workflow_template_changed",
                        payloadJson = JSONObject()
                            .put("previous_template_id", previousTemplateId ?: JSONObject.NULL)
                            .put("template_id", spec.templateId ?: JSONObject.NULL)
                            .toString(),
                        createdAt = now,
                    ),
                )
            }
            dao.insertEvent(
                MeetingEventEntity(
                    roomId = roomId,
                    type = "room_updated",
                    payloadJson = JSONObject()
                        .put("title", normalizedTitle)
                        .put("host", spec.hostProfile)
                        .put("template_id", spec.templateId ?: JSONObject.NULL)
                        .put("participants", JSONArray(orderedDrafts.map { it.profileName }))
                        .toString(),
                    createdAt = now,
                ),
            )
        }
    }
}
