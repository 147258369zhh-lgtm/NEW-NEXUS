package io.github.mangi.nexo.fork.conversations

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import io.github.mangi.nexo.agent.runtime.AgentRuntimeClient
import io.github.mangi.nexo.core.AndroidAgentLogger
import io.github.mangi.nexo.core.safeLogType
import io.github.mangi.nexo.data.db.NexoDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal class ConversationArchiveWorker(
    appContext: Context,
    workerParams: WorkerParameters,
) : CoroutineWorker(appContext, workerParams) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        try {
            val dao = NexoDatabase.get(applicationContext).conversationDao()
            val conversations = dao.conversationIdentities()
            val countsById = dao.conversationMessageCounts().associate { it.conversationId to it.messageCount }
            val activeConversationIds = when (
                val query = AgentRuntimeClient(applicationContext, AndroidAgentLogger).queryActiveRuns()
            ) {
                is AgentRuntimeClient.ActiveRunsQuery.Known -> query.runs.mapTo(hashSetOf()) { it.conversationId }
                AgentRuntimeClient.ActiveRunsQuery.Unavailable -> error("RUNTIME_PRESENCE_UNAVAILABLE")
            }
            val pinnedIds = conversations.asSequence().filter { it.isPinned }.mapTo(hashSetOf()) { it.id }
            val eligibility = { conversationId: String ->
                ConversationArchiveEligibility(
                    isPinned = conversationId in pinnedIds,
                    isMeeting = false,
                    isRunning = conversationId in activeConversationIds,
                    isExempt = false,
                    messageCount = countsById[conversationId] ?: 0,
                )
            }
            ConversationExtensionRepository.archiveEligibleConversations(
                context = applicationContext,
                now = now,
                eligibility = eligibility,
            )
            ConversationExtensionRepository.evaluateSemanticCandidates(
                context = applicationContext,
                now = now,
                eligibility = eligibility,
            )
            ConversationExtensionRepository.recordArchiveCheck(
                context = applicationContext,
                checkedAt = now,
                error = null,
            )
            Result.success()
        } catch (failure: Throwable) {
            if (failure is kotlinx.coroutines.CancellationException) throw failure
            AndroidAgentLogger.warn(
                "Conversation auto archive failed: type=${failure.safeLogType()}",
            )
            runCatching {
                ConversationExtensionRepository.recordArchiveCheck(
                    context = applicationContext,
                    checkedAt = now,
                    error = failure.javaClass.simpleName,
                )
            }
            Result.retry()
        }
    }
}
