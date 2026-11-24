package io.github.mangi.nexo.application.conversation

import android.content.Context
import androidx.room.withTransaction
import io.github.mangi.nexo.data.db.ConversationMessageEntity
import io.github.mangi.nexo.data.db.NexoDatabase
import io.github.mangi.nexo.data.db.openTextStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.withContext

internal object ConversationBranchQueries {
    fun observe(context: Context) = NexoDatabase.get(context).conversationDao().let { dao ->
        combine(dao.branchesFlow(), dao.conversationIdentitiesFlow(), dao.branchSetupsFlow(), ::Triple)
    }

    suspend fun sourceExcerpt(context: Context, conversationId: String?, messageId: String?): List<ConversationMessageEntity> =
        withContext(Dispatchers.IO) {
            if (conversationId == null || messageId == null) return@withContext emptyList()
            val db = NexoDatabase.get(context)
            db.withTransaction {
                val dao = db.conversationDao()
                val row = dao.messageRow(conversationId, messageId) ?: return@withTransaction emptyList()
                dao.messageRowsRange(conversationId, (row.sortIndex - 2).coerceAtLeast(0), row.sortIndex + 2)
                    .map { message ->
                        val text = dao.openTextStream("conversation_messages", message.id, "content", message.content)
                            .reader(Charsets.UTF_8).use { reader ->
                                val preview = CharArray(640)
                                var length = 0
                                while (length < preview.size) {
                                    val count = reader.read(preview, length, preview.size - length)
                                    if (count < 0) break
                                    length += count
                                }
                                String(preview, 0, length)
                            }
                        message.copy(content = text, imagesJson = "[]")
                    }
            }
        }
}
