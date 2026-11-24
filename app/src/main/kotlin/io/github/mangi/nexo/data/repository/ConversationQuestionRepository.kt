package io.github.mangi.nexo.data.repository

import android.content.Context
import io.github.mangi.nexo.data.db.NexoDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** A text-only index; it never loads media or the full historical transcript. */
internal object ConversationQuestionRepository {
    suspend fun index(context: Context, conversationId: String) = withContext(Dispatchers.IO) {
        NexoDatabase.get(context.applicationContext).conversationDao().questionIndex(conversationId)
    }
}
