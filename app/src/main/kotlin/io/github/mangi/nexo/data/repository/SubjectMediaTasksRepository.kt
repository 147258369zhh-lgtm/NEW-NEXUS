package io.github.mangi.nexo.data.repository

import android.content.Context
import io.github.mangi.nexo.agent.cloud.CloudMediaTaskStore
import io.github.mangi.nexo.data.model.ConversationSubject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Local, read-only projection for the existing media menu; querying an upstream still goes through Runtime. */
internal object SubjectMediaTasksRepository {
    data class Entry(val id: String, val video: Boolean, val status: Status) {
        enum class Status { PENDING, RUNNING, READY, SAVED, FAILED, CANCELED, EXPIRED, UNKNOWN }
        val canQuery: Boolean get() = status !in setOf(Status.SAVED, Status.FAILED, Status.CANCELED, Status.EXPIRED)
    }

    suspend fun recent(context: Context, subject: ConversationSubject): List<Entry> = withContext(Dispatchers.IO) {
        val type = when (subject.kind) {
            ConversationSubject.Kind.CHAT -> "conversation"
            ConversationSubject.Kind.MEETING -> "meeting"
            ConversationSubject.Kind.NEW_CHAT -> return@withContext emptyList()
        }
        // Direct chat/meeting admission has no project ID; never enumerate other scope directories.
        CloudMediaTaskStore.subjectSummaries(context, type, subject.id, projectId = null).map { summary ->
            val status = summary.getString("task_status")
            val saved = summary.getInt("files_saved") > 0 && summary.getBoolean("all_outputs_saved")
            Entry(summary.getString("task_id"), summary.getString("kind") == "video",
                when {
                    status == "SUCCEEDED" && saved -> Entry.Status.SAVED
                    status == "FAILED" -> Entry.Status.FAILED
                    status == "CANCELED" -> Entry.Status.CANCELED
                    summary.getLong("expires_at") <= System.currentTimeMillis() -> Entry.Status.EXPIRED
                    status == "SUCCEEDED" -> Entry.Status.READY
                    status == "PENDING" -> Entry.Status.PENDING
                    status == "RUNNING" -> Entry.Status.RUNNING
                    else -> Entry.Status.UNKNOWN
                })
        }.sortedByDescending(Entry::canQuery).take(8)
    }
}
