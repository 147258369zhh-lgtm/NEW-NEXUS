package io.github.mangi.nexo.agent.runtime

import android.content.Context
import io.github.mangi.nexo.agent.model.AgentContextSnapshot
import io.github.mangi.nexo.agent.model.AgentConversationCodec
import io.github.mangi.nexo.agent.model.AgentModelClient
import io.github.mangi.nexo.core.AndroidAgentLogger
import io.github.mangi.nexo.core.safeLogType
import io.github.mangi.nexo.data.db.NexoDatabase
import io.github.mangi.nexo.data.db.RuntimeResultEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.runInterruptible

/** 终态先落盘，入口成功提交后 ACK；未确认结果不按年龄或数量淘汰。 */
internal object AgentRuntimeResultStore {
    private const val MAX_AGE_MS = 12L * 60L * 60L * 1000L
    private const val MAX_RECENT_ACKNOWLEDGEMENTS = 32

    private val deliveryLock = Any()
    private val recentlyAcknowledgedRunIds = LinkedHashMap<String, Long>()

    /**
     * 返回 false 表示同一 run 已先收到 ACK，不应在 ACK 之后重新写回待交付队列。
     */
    fun add(context: Context, completedRun: AgentRuntimeWire.CompletedRun): Boolean {
        val appContext = context.applicationContext
        val entity = completedRun.toEntity()
        synchronized(deliveryLock) {
            pruneAcknowledgements(System.currentTimeMillis())
            if (recentlyAcknowledgedRunIds.containsKey(entity.runId)) {
                AgentPendingTerminalReceipt.discard(appContext, entity.runId)
                return false
            }
            runBlocking(Dispatchers.IO) {
                val dao = NexoDatabase.get(appContext).runtimeRunDao()
                dao.upsertRuntimeResult(entity)
            }
            AgentPendingTerminalReceipt.discard(appContext, entity.runId)
            return true
        }
    }

    fun list(context: Context): List<AgentRuntimeWire.CompletedRun> {
        val appContext = context.applicationContext
        recoverPending(appContext)
        return synchronized(deliveryLock) {
            runBlocking(Dispatchers.IO) {
                NexoDatabase.get(appContext).runtimeRunDao().runtimeResults()
                    .map { it.toDomain() }
            }
        }
    }

    fun pendingPage(
        context: Context,
        source: String? = null,
        afterCreatedAt: Long = Long.MIN_VALUE,
        afterRunId: String = "",
    ): List<AgentRuntimeWire.CompletedRun> {
        recoverPending(context, source)
        return runBlocking(Dispatchers.IO) {
            val dao = NexoDatabase.get(context.applicationContext).runtimeRunDao()
            val headers = if (source.isNullOrBlank()) {
                dao.pendingResultHeaders(AgentRuntimeWire.RESULT_PAGE_SIZE, afterCreatedAt, afterRunId)
            } else {
                dao.pendingResultHeadersForSource(source, AgentRuntimeWire.RESULT_PAGE_SIZE, afterCreatedAt, afterRunId)
            }
            headers.map { header ->
                AgentRuntimeWire.CompletedRun(
                    AgentRuntimeWire.EntryHandoff(header.handoffId, header.handoffSource, header.handoffPayload, header.dismissEntrySurface),
                    AgentRuntimeWire.RunResult(header.runId, header.ok, "", contextSnapshotRef = header.runId,
                        operation = header.operation, rewriteTargetMessageId = header.rewriteTargetMessageId),
                    header.createdAt,
                )
            }
        }
    }

    fun readOwned(context: Context, runId: String, owner: String): AgentRuntimeWire.CompletedRun? {
        val staged = stagedResult(context, runId, owner)
        return try {
            runBlocking(Dispatchers.IO) {
                NexoDatabase.get(context.applicationContext).runtimeRunDao().ownedResult(runId, owner)?.toDomain()
            } ?: staged
        } catch (failure: Exception) {
            staged ?: throw failure
        }
    }

    /** Scheduled results are bound to the exact Runtime attempt and its owning task definition. */
    suspend fun readScheduledResult(context: Context, runId: String, definitionId: String): AgentRuntimeWire.RunResult? =
        runInterruptible(Dispatchers.IO) {
            val completed = readOwned(context, runId, definitionId) ?: return@runInterruptible null
            if (completed.handoff.source != AgentRuntimeWire.SCHEDULED_TASK_HANDOFF_SOURCE || completed.handoff.id != runId) {
                return@runInterruptible null
            }
            completed.result.takeIf {
                it.operation == AgentRuntimeWire.OP_CHAT && it.runId == runId && it.pause == null && it.contextSnapshotRef.isBlank()
            }
        }

    private fun stagedResult(context: Context, runId: String, owner: String): AgentRuntimeWire.CompletedRun? =
        runCatching {
            AgentPendingTerminalReceipt.read(context, runId)?.takeIf {
                it.owner == owner && AgentPendingTerminalReceipt.isCommitted(context, it)
            }?.completed()
        }.onFailure(::logRecoveryFailure).getOrNull()

    private fun recoverPending(context: Context, source: String? = null) {
        synchronized(deliveryLock) {
            AgentPendingTerminalReceipt.recoverAll(context).filter { source.isNullOrBlank() || it.source == source }.forEach { receipt ->
                runCatching {
                    if (AgentPendingTerminalReceipt.isCommitted(context, receipt)) add(context, receipt.completed())
                }.onFailure(::logRecoveryFailure)
            }
        }
    }

    private fun logRecoveryFailure(failure: Throwable) = AndroidAgentLogger.warnThrottled("runtime_receipt_recovery_failed") {
        "Runtime receipt recovery failed: type=${failure.safeLogType()}"
    }

    fun remove(context: Context, runId: String, source: String? = null) {
        if (runId.isBlank()) return
        val appContext = context.applicationContext
        synchronized(deliveryLock) {
            val removed = runBlocking(Dispatchers.IO) {
                val dao = NexoDatabase.get(appContext).runtimeRunDao()
                if (source != null && !dao.hasRuntimeResultForSource(runId, source)) {
                    val receipt = AgentPendingTerminalReceipt.read(appContext, runId)
                    if (receipt?.source != source || !AgentPendingTerminalReceipt.isCommitted(appContext, receipt)) return@runBlocking false
                }
                dao.acknowledgeRuntimeResult(runId)
                true
            }
            if (!removed) return
            AgentPendingTerminalReceipt.discard(appContext, runId)
            rememberAcknowledgement(runId, System.currentTimeMillis())
        }
    }

    private fun rememberAcknowledgement(runId: String, now: Long) {
        pruneAcknowledgements(now)
        recentlyAcknowledgedRunIds.remove(runId)
        while (recentlyAcknowledgedRunIds.size >= MAX_RECENT_ACKNOWLEDGEMENTS) {
            val oldestRunId = recentlyAcknowledgedRunIds.keys.firstOrNull() ?: break
            recentlyAcknowledgedRunIds.remove(oldestRunId)
        }
        recentlyAcknowledgedRunIds[runId] = now
    }

    private fun pruneAcknowledgements(now: Long) {
        recentlyAcknowledgedRunIds.entries.removeAll { (_, acknowledgedAt) ->
            now - acknowledgedAt > MAX_AGE_MS
        }
    }

    private fun AgentRuntimeWire.CompletedRun.toEntity(): RuntimeResultEntity {
        val stableRunId = result.runId.ifBlank { handoff.id }
        return RuntimeResultEntity(
            runId = stableRunId,
            handoffId = handoff.id,
            handoffSource = handoff.source,
            handoffPayload = handoff.payload,
            dismissEntrySurface = handoff.dismissEntrySurfaceOnForegroundOperation,
            ok = result.ok,
            content = result.content,
            error = result.error,
            reasoningContent = result.reasoningContent,
            transcriptJson = AgentConversationCodec.encodeTranscriptForStorage(
                if (result.operation == AgentRuntimeWire.OP_DIRECT_MEDIA) emptyList() else result.transcript,
            ),
            contextSnapshotJson = result.contextSnapshot?.encode().orEmpty(),
            operation = result.operation,
            rewriteTargetMessageId = result.rewriteTargetMessageId,
            pauseJson = result.pause?.let(AgentRuntimeWire::pauseToJson),
            failureCode = result.failureCode,
            onDeviceOnly = result.onDeviceOnly,
            createdAt = createdAt,
        )
    }

    private fun RuntimeResultEntity.toDomain(): AgentRuntimeWire.CompletedRun =
        AgentRuntimeWire.CompletedRun(
            handoff = AgentRuntimeWire.EntryHandoff(
                id = handoffId,
                source = handoffSource,
                payload = handoffPayload,
                dismissEntrySurfaceOnForegroundOperation = dismissEntrySurface,
            ),
            result = AgentRuntimeWire.RunResult(
                runId = runId,
                ok = ok,
                content = content,
                error = error,
                reasoningContent = reasoningContent,
                contextSnapshot = AgentContextSnapshot.decode(contextSnapshotJson),
                operation = operation,
                rewriteTargetMessageId = rewriteTargetMessageId,
                pause = AgentRuntimeWire.pauseFromJson(pauseJson),
                failureCode = failureCode,
                onDeviceOnly = onDeviceOnly,
                transcript = if (operation == AgentRuntimeWire.OP_DIRECT_MEDIA) emptyList() else legacyCompatibleTranscript(
                    raw = transcriptJson,
                    ok = ok,
                    content = content,
                    reasoningContent = reasoningContent,
                ),
            ),
            createdAt = createdAt,
        )

    private fun legacyCompatibleTranscript(
        raw: String,
        ok: Boolean,
        content: String,
        reasoningContent: String,
    ): List<AgentModelClient.ConversationMessage> =
        AgentConversationCodec.decodeTranscript(raw).ifEmpty {
            if (!ok || content.isBlank()) return@ifEmpty emptyList()
            listOf(
                AgentModelClient.ConversationMessage(
                    role = "assistant",
                    content = content,
                    reasoningContent = reasoningContent,
                )
            )
        }
}
