package io.github.mangi.nexo.application.conversation

import android.content.Context
import io.github.mangi.nexo.core.AndroidAgentLogger
import io.github.mangi.nexo.core.safeLogType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.launch

/** Serializes snapshots and their durability receipts; importing a backup gates older snapshots. */
internal class ConversationSaveQueue(
    private val context: Context,
    private val scope: CoroutineScope,
    initial: AgentConversationStore.Snapshot,
) {
    private val lock = Any()
    private var tail: Job? = null
    private var paused = false
    private var persistence = AgentConversationPersistence(initial)

    suspend fun awaitPending() = synchronized(lock) { tail }?.join()

    fun pauseForRestore(): Job? = synchronized(lock) {
        check(!paused) { "备份正在导入" }
        paused = true
        tail
    }

    fun replaceRestoreBaseline(snapshot: AgentConversationStore.Snapshot) = synchronized(lock) {
        check(paused && tail?.isCompleted != false)
        persistence = AgentConversationPersistence(snapshot)
    }

    fun resumeAfterRestore() = synchronized(lock) { paused = false }

    suspend fun adoptConversation(id: String, state: AgentChatUiState, title: String, updatedAt: Long,
        isPinned: Boolean, shouldAdopt: () -> Boolean = { true }): Boolean =
        synchronized(lock) { persistence }.adoptConversation(id, state, title, updatedAt, isPinned, shouldAdopt)

    suspend fun forgetConversation(id: String) = synchronized(lock) { persistence }.forgetConversation(id)

    fun enqueue(snapshot: AgentConversationStore.Snapshot, afterCommit: (() -> Unit)?, releaseWindows: suspend (Map<String, AgentChatUiState>) -> Unit): Deferred<Boolean> =
        synchronized(lock) {
            if (paused) return@synchronized CompletableDeferred(false)
            val previous = tail
            val writer = persistence
            scope.async(Dispatchers.IO) {
                try {
                    previous?.join()
                    writer.save(context, snapshot)
                    afterCommit?.invoke()
                    // Only a loaded snapshot can (re)introduce a retained history window.
                    // Filter on IO, not in a Main-thread loop over all archived sessions.
                    val loaded = snapshot.conversationsById.filterValues(AgentChatUiState::isConversationLoaded)
                    scope.launch(Dispatchers.Main.immediate) { releaseWindows(loaded) }
                    true
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (failure: Throwable) {
                    AndroidAgentLogger.error("Agent conversation persistence failed: type=${failure.safeLogType()}")
                    false
                }
            }.also { tail = it }
        }
}
