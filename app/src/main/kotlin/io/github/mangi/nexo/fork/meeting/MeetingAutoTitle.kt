package io.github.mangi.nexo.fork.meeting

import android.content.Context
import androidx.room.withTransaction
import io.github.mangi.nexo.agent.model.AutomaticTitleGenerator
import io.github.mangi.nexo.data.repository.NexoBackupOperations
import java.util.UUID
import org.json.JSONObject

/**
 * Automatic room title claiming and CAS application extracted from [MeetingRepository].
 * Ensures at most one title attempt per explicitly system-named room using committed messages only.
 */
internal object MeetingAutoTitle {
    const val TITLE_PLACEHOLDER_KEY = "system_title_placeholder"
    private const val TITLE_ATTEMPT_EVENT = "room_auto_title_attempt"
    private const val TITLE_APPLIED_EVENT = "room_auto_titled"

    internal data class TitleCandidate(
        val attemptId: String,
        val expected: String,
        val reply: MeetingMessageEntity,
    )

    suspend fun claim(
        context: Context,
        roomId: String,
        userMessageId: String,
        eligibleReplyIds: Set<String>,
    ): TitleCandidate? {
        if (NexoBackupOperations.dataOperationActive) return null
        val db = MeetingDatabase.get(context)
        return db.withTransaction {
            if (NexoBackupOperations.dataOperationActive) return@withTransaction null
            val dao = db.meetingDao()
            val room = dao.room(roomId) ?: return@withTransaction null
            if (room.archivedAt != null || dao.latestEvent(roomId, "room_renamed") != null ||
                dao.latestEvent(roomId, TITLE_ATTEMPT_EVENT) != null
            ) return@withTransaction null
            val created = dao.latestEvent(roomId, "room_created") ?: return@withTransaction null
            val expected = JSONObject(created.payloadJson).optString(TITLE_PLACEHOLDER_KEY)
            if (expected.isBlank() || room.title != expected) return@withTransaction null
            val user = dao.message(userMessageId)?.takeIf {
                it.roomId == roomId && it.authorType == MeetingAuthorType.USER
            } ?: return@withTransaction null
            val reply = dao.lastTitleReply(roomId, user.sortIndex)?.takeIf {
                it.id in eligibleReplyIds
            } ?: return@withTransaction null
            val attemptId = UUID.randomUUID().toString()
            dao.insertEvent(
                MeetingEventEntity(
                    roomId = roomId,
                    type = TITLE_ATTEMPT_EVENT,
                    payloadJson = JSONObject().put("attempt_id", attemptId).toString(),
                    createdAt = System.currentTimeMillis(),
                ),
            )
            TitleCandidate(attemptId, expected, reply)
        }
    }

    /** A rename to exactly the old placeholder still revokes automatic ownership. */
    suspend fun apply(
        context: Context,
        roomId: String,
        candidate: TitleCandidate,
        title: String,
    ): Boolean {
        val sanitized = AutomaticTitleGenerator.sanitize(title) ?: return false
        if (NexoBackupOperations.dataOperationActive) return false
        val db = MeetingDatabase.get(context)
        return db.withTransaction {
            if (NexoBackupOperations.dataOperationActive) return@withTransaction false
            val dao = db.meetingDao()
            val room = dao.room(roomId) ?: return@withTransaction false
            if (room.archivedAt != null || room.title != candidate.expected || room.title == sanitized ||
                dao.latestEvent(roomId, "room_renamed") != null || dao.latestEvent(roomId, TITLE_APPLIED_EVENT) != null
            ) return@withTransaction false
            val attempt = dao.latestEvent(roomId, TITLE_ATTEMPT_EVENT) ?: return@withTransaction false
            if (JSONObject(attempt.payloadJson).optString("attempt_id") != candidate.attemptId) {
                return@withTransaction false
            }
            dao.updateRoom(room.copy(title = sanitized))
            dao.insertEvent(
                MeetingEventEntity(
                    roomId = roomId,
                    type = TITLE_APPLIED_EVENT,
                    payloadJson = "{}",
                    createdAt = System.currentTimeMillis(),
                ),
            )
            true
        }
    }
}
