package io.github.mangi.nexo.agent.runtime

import android.content.Context
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import io.github.mangi.nexo.core.AgentLogger
import io.github.mangi.nexo.core.safeLogType
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/**
 * 入口进程侧的 Runtime 客户端。
 *
 * 它只负责把一次 Agent 请求交给模块进程，并把事件/结果带回入口适配层；
 * 不执行模型、不执行工具、不渲染 UI。
 */
internal class AgentRuntimeClient(
    private val context: Context,
    private val logger: AgentLogger
) {
    sealed interface AttachOutcome {
        data class Completed(val result: AgentRuntimeWire.RunResult) : AttachOutcome
        data object NotActive : AttachOutcome
        data object Unavailable : AttachOutcome
    }

    sealed interface ActiveRunQuery {
        data class Known(val runId: String?) : ActiveRunQuery
        data object Unavailable : ActiveRunQuery
    }

    sealed interface ActiveRunsQuery {
        data class Known(val runs: List<AgentRuntimeWire.ActiveRunSnapshot>) : ActiveRunsQuery {
            val runIds: Set<String> get() = runs.mapTo(linkedSetOf()) { it.runId }
        }
        data object Unavailable : ActiveRunsQuery
    }

    sealed interface CompletedRunsQuery {
        data class Known(val runs: List<AgentRuntimeWire.CompletedRun>) : CompletedRunsQuery
        data object Unavailable : CompletedRunsQuery
    }

    fun run(request: AgentRuntimeWire.RunRequest, onEvent: (AgentEvent) -> Unit): AgentRuntimeWire.RunResult =
        run(request, onEvent, controller = null)

    fun run(
        request: AgentRuntimeWire.RunRequest,
        onEvent: (AgentEvent) -> Unit,
        controller: AgentRunController?,
    ): AgentRuntimeWire.RunResult {
        val resultLatch = CountDownLatch(1)
        val resultRef = AgentResultMailbox()
        val preparedImagesRef = AtomicReference<AgentRuntimeImageTransfer.PreparedImages?>()
        val clientMessenger = Messenger(
            ClientHandler(
                onEvent = onEvent,
                onResult = { result ->
                    resultRef.set(result)
                    resultLatch.countDown()
                },
                onRequestIngested = {
                    preparedImagesRef.getAndSet(null)?.close()
                },
            )
        )

        var lease: AgentRuntimeConnection.Lease? = null
        var startRequested = false
        var cancellation: AgentRunController.ResourceBinding? = null
        val deathRecipient = IBinder.DeathRecipient { resultLatch.countDown() }

        try {
            controller?.throwIfStopped()
            val connected = AgentRuntimeConnection.acquire(context, logger)
                ?: return AgentRuntimeWire.RunResult(
                    request.runId, false, "", "Agent Runtime 服务绑定失败",
                    operation = request.operation, rewriteTargetMessageId = request.rewriteTargetMessageId,
                )
            lease = connected
            val serviceMessenger = connected.messenger
            connected.binder.linkToDeath(deathRecipient, 0)
            val msg = Message.obtain(null, AgentRuntimeWire.MSG_START_RUN)
            msg.replyTo = clientMessenger
            val preparedImages = AgentRuntimeImageTransfer.prepare(context, request.images)
            preparedImagesRef.set(preparedImages)
            msg.data = AgentRuntimeWire.toBundle(request, preparedImages.images, context.cacheDir)
            controller?.throwIfStopped()
            startRequested = true // A send failure may still mean the remote process ingested START.
            AgentWireText.send(serviceMessenger, msg)
            // Register after START is sent: an earlier cancellation then immediately sends CANCEL,
            // while a cancellation before START is caught by the check above.
            cancellation = controller?.register {
                runCatching { serviceMessenger.send(Message.obtain(null, AgentRuntimeWire.MSG_CANCEL).apply {
                    data = AgentRuntimeWire.ackBundle(request.runId)
                }) }
            }
            // A lost Binder notice must not leave a committed result waiting on this latch.
            while (!resultLatch.await(RESULT_RECONCILE_SECONDS, TimeUnit.SECONDS)) {
                recoverCompletedResult(request)?.let { return it }
            }
            val delivered = resultRef.get()?.let(AgentRuntimeWire::runResultFromBundle)
            if (delivered != null && delivered.contextSnapshotRef.isBlank() && delivered.failureCode != "RUN_ALREADY_TERMINAL") return delivered
            return recoverCompletedResult(request) ?: delivered ?: AgentRuntimeWire.RunResult(
                request.runId, false, "", "Agent Runtime 服务连接已断开", contextSnapshotRef = request.runId,
                operation = request.operation, rewriteTargetMessageId = request.rewriteTargetMessageId,
            )
        } catch (interrupted: InterruptedException) {
            Thread.currentThread().interrupt()
            runCatching {
                val cancelMessage = Message.obtain(null, AgentRuntimeWire.MSG_CANCEL)
                cancelMessage.data = AgentRuntimeWire.ackBundle(request.runId)
                lease?.messenger?.send(cancelMessage)
            }
            return AgentRuntimeWire.RunResult(request.runId, false, "", "Agent Runtime 等待被中断",
                contextSnapshotRef = if (startRequested) request.runId else "",
                operation = request.operation, rewriteTargetMessageId = request.rewriteTargetMessageId)
        } catch (throwable: Throwable) {
            logger.warn("Agent runtime start request failed: type=${throwable.safeLogType()}")
            if (startRequested) recoverCompletedResult(request)?.let { return it }
            return AgentRuntimeWire.RunResult(
                runId = request.runId,
                contextSnapshotRef = if (startRequested) request.runId else "",
                ok = false,
                content = "",
                error = when (throwable) {
                    is AgentRunCancelledException -> "已停止"
                    is AgentRuntimeWire.PayloadTooLargeException -> throwable.message
                    is AgentRuntimeImageTransfer.ImageTransferException -> throwable.message
                    else -> "Agent Runtime 请求发送失败（${throwable.safeLogType()}）"
                },
                operation = request.operation, rewriteTargetMessageId = request.rewriteTargetMessageId,
            )
        } finally {
            cancellation?.close()
            resultRef.close()
            preparedImagesRef.getAndSet(null)?.close()
            runCatching { lease?.binder?.unlinkToDeath(deathRecipient, 0) }
            lease?.close()
        }
    }

    private fun recoverCompletedResult(request: AgentRuntimeWire.RunRequest): AgentRuntimeWire.RunResult? {
        val handoff = request.handoff ?: return null
        return runCatching { AgentRuntimeResultStore.readOwned(context, request.runId, handoff.payload) }.getOrNull()
            ?.takeIf { it.handoff == handoff }
            ?.result?.takeIf { it.runId == request.runId && it.operation == request.operation && it.contextSnapshotRef.isBlank() }
    }

    fun cancelRun(runId: String) {
        if (runId.isBlank()) return
        withRuntimeMessenger(Unit) { serviceMessenger ->
            val msg = Message.obtain(null, AgentRuntimeWire.MSG_CANCEL)
            msg.data = AgentRuntimeWire.ackBundle(runId)
            serviceMessenger.send(msg)
        }
    }

    fun saveOwnerGoal(conversationId: String, expectedRunId: String?, edit: io.github.mangi.nexo.agent.workflow.OwnerGoalEdit) {
        val requestId = java.util.UUID.randomUUID().toString()
        val response = AtomicReference<String?>()
        val received = CountDownLatch(1)
        val target = Messenger(object : Handler(Looper.getMainLooper()) {
            override fun handleMessage(msg: Message) {
                if (msg.what != AgentRuntimeWire.MSG_SAVE_OWNER_GOAL_RESPONSE ||
                    msg.data?.getString(RuntimeGoalEditCommand.REQUEST_ID) != requestId) return
                response.set(msg.data.getString(RuntimeGoalEditCommand.ERROR))
                received.countDown()
            }
        })
        val error = withRuntimeMessenger<String?>(RuntimeGoalEditCommand.UNAVAILABLE) { service ->
            service.send(Message.obtain(null, AgentRuntimeWire.MSG_SAVE_OWNER_GOAL).apply {
                replyTo = target
                data = RuntimeGoalEditCommand.encode(conversationId, expectedRunId, edit, requestId)
            })
            if (received.await(RuntimeGoalEditCommand.TIMEOUT_MS + 2_000, TimeUnit.MILLISECONDS)) response.get()
            else RuntimeGoalEditCommand.UNAVAILABLE
        }
        check(error == null) { error ?: RuntimeGoalEditCommand.UNAVAILABLE }
    }

    enum class SupplementOutcome { ACCEPTED, NOT_ACCEPTING, UNAVAILABLE }

    fun supplement(
        runId: String, text: String, queueId: String? = null, sourcePluginIds: Set<String> = emptySet(),
        sourcePluginRequestIds: Set<String> = emptySet(),
    ): SupplementOutcome {
        if (runId.isBlank() || text.trim().length !in 1..12_000) return SupplementOutcome.NOT_ACCEPTING
        val received = CountDownLatch(1)
        val accepted = java.util.concurrent.atomic.AtomicBoolean(false)
        val reply = Messenger(object : Handler(Looper.getMainLooper()) {
            override fun handleMessage(msg: Message) {
                if (msg.what == AgentRuntimeWire.MSG_SUPPLEMENT_RESPONSE && AgentRuntimeWire.runIdFromBundle(msg.data) == runId) {
                    accepted.set(msg.data.getBoolean("accepted")); received.countDown()
                }
            }
        })
        return withRuntimeMessenger(SupplementOutcome.UNAVAILABLE) { service ->
            service.send(Message.obtain(null, AgentRuntimeWire.MSG_SUPPLEMENT).apply {
                replyTo = reply
                data = AgentRuntimeWire.ackBundle(runId).apply {
                    putString("supplement_text", text.trim())
                    putString("queue_id", queueId)
                    if (sourcePluginIds.isNotEmpty()) putStringArrayList("source_plugin_ids", ArrayList(sourcePluginIds))
                    if (sourcePluginRequestIds.isNotEmpty()) {
                        putStringArrayList("source_plugin_request_ids", ArrayList(sourcePluginRequestIds))
                    }
                }
            })
            if (!received.await(RESPONSE_TIMEOUT_SECONDS, TimeUnit.SECONDS)) SupplementOutcome.UNAVAILABLE
            else if (accepted.get()) SupplementOutcome.ACCEPTED else SupplementOutcome.NOT_ACCEPTING
        }
    }

    fun ackResult(runId: String): Boolean {
        if (runId.isBlank()) return false
        return withRuntimeMessenger(false) { serviceMessenger ->
            val msg = Message.obtain(null, AgentRuntimeWire.MSG_ACK_RESULT)
            msg.data = AgentRuntimeWire.ackBundle(runId)
            serviceMessenger.send(msg)
            true
        }
    }

    fun drainCompletedRuns(): List<AgentRuntimeWire.CompletedRun> {
        return when (val query = queryCompletedRuns()) {
            is CompletedRunsQuery.Known -> query.runs
            CompletedRunsQuery.Unavailable -> emptyList()
        }
    }

    fun queryCompletedRuns(source: String? = null): CompletedRunsQuery {
        return withRuntimeMessenger<CompletedRunsQuery>(CompletedRunsQuery.Unavailable) { serviceMessenger ->
            val resolved = linkedMapOf<String, AgentRuntimeWire.CompletedRun>()
            var after: AgentRuntimeWire.CompletedRun? = null
            // A page is not the terminal-state inventory: exhaust it before classifying absent runs.
            while (true) {
                val resultLatch = CountDownLatch(1)
                val resultRef = AtomicReference<List<AgentRuntimeWire.CompletedRun>>(emptyList())
                val clientMessenger = Messenger(DrainHandler { results ->
                    resultRef.set(results)
                    resultLatch.countDown()
                })
                val msg = Message.obtain(null, AgentRuntimeWire.MSG_DRAIN_RESULTS)
                msg.data = AgentRuntimeWire.completedResultsQueryBundle(source, after)
                msg.replyTo = clientMessenger
                serviceMessenger.send(msg)
                if (!resultLatch.await(RESPONSE_TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                    return@withRuntimeMessenger CompletedRunsQuery.Unavailable
                }
                val page = resultRef.get()
                if (page.isEmpty()) break
                val last = page.last()
                val previous = after
                if (previous != null && (last.createdAt < previous.createdAt ||
                        last.createdAt == previous.createdAt && last.result.runId <= previous.result.runId)) {
                    return@withRuntimeMessenger CompletedRunsQuery.Unavailable
                }
                page.forEach { completed ->
                    val full =
                    if (completed.result.contextSnapshotRef.isBlank()) completed else {
                        val full = readCompletedResult(serviceMessenger, completed)
                            ?: return@withRuntimeMessenger CompletedRunsQuery.Unavailable
                        completed.copy(result = full)
                    }
                    resolved[full.result.runId.ifBlank { full.handoff.id }] = full
                }
                after = last
                if (page.size < AgentRuntimeWire.RESULT_PAGE_SIZE) break
            }
            CompletedRunsQuery.Known(resolved.values.toList())
        }
    }

    private fun readCompletedResult(
        service: Messenger,
        completed: AgentRuntimeWire.CompletedRun,
    ): AgentRuntimeWire.RunResult? = AgentResultMailbox().use { mailbox ->
        val received = CountDownLatch(1)
        val receiver = Messenger(ClientHandler(onEvent = {}, onResult = {
            mailbox.set(it)
            received.countDown()
        }, onRequestIngested = {}))
        service.send(Message.obtain(null, AgentRuntimeWire.MSG_READ_CONTEXT_RESULT).apply {
            replyTo = receiver
            data = AgentRuntimeWire.ackBundle(completed.result.runId).apply {
                putString("context_owner", completed.handoff.payload)
            }
        })
        if (!received.await(RESPONSE_TIMEOUT_SECONDS, TimeUnit.SECONDS)) return@use null
        val bundle = mailbox.get() ?: return@use null
        AgentRuntimeWire.runResultFromBundle(bundle).takeIf {
            it.runId == completed.result.runId && it.contextSnapshotRef.isBlank()
        }
    }

    fun queryActiveRun(): ActiveRunQuery {
        val responseLatch = CountDownLatch(1)
        val runIdRef = AtomicReference("")
        val clientMessenger = Messenger(
            ActiveRunHandler { runId ->
                runIdRef.set(runId)
                responseLatch.countDown()
            }
        )

        return withRuntimeMessenger<ActiveRunQuery>(ActiveRunQuery.Unavailable) { serviceMessenger ->
            val msg = Message.obtain(null, AgentRuntimeWire.MSG_QUERY_ACTIVE_RUN)
            msg.replyTo = clientMessenger
            serviceMessenger.send(msg)
            if (!responseLatch.await(RESPONSE_TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                ActiveRunQuery.Unavailable
            } else {
                ActiveRunQuery.Known(runIdRef.get().takeIf(String::isNotBlank))
            }
        }
    }

    fun queryActiveRuns(): ActiveRunsQuery {
        val responseLatch = CountDownLatch(1)
        val response = AtomicReference<List<AgentRuntimeWire.ActiveRunSnapshot>>()
        val clientMessenger = Messenger(object : Handler(Looper.getMainLooper()) {
            override fun handleMessage(msg: Message) {
                if (msg.what != AgentRuntimeWire.MSG_QUERY_ACTIVE_RUNS_RESPONSE) return
                response.set(AgentRuntimeWire.activeRunsFromBundle(msg.data ?: Bundle()))
                responseLatch.countDown()
            }
        })
        return withRuntimeMessenger<ActiveRunsQuery>(ActiveRunsQuery.Unavailable) { serviceMessenger ->
            serviceMessenger.send(Message.obtain(null, AgentRuntimeWire.MSG_QUERY_ACTIVE_RUNS).apply {
                replyTo = clientMessenger
            })
            if (responseLatch.await(RESPONSE_TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                ActiveRunsQuery.Known(response.get().orEmpty())
            } else {
                ActiveRunsQuery.Unavailable
            }
        }
    }

    /** 历史一次性交给 onReplay；未指定时沿用 onEvent。后续新增事件始终交给 onEvent。 */
    fun attachRun(
        runId: String,
        onReplay: ((List<AgentEvent>) -> Unit)? = null,
        onEvent: (AgentEvent) -> Unit,
    ): AttachOutcome {
        if (runId.isBlank()) return AttachOutcome.NotActive
        val terminalLatch = CountDownLatch(1)
        val attachLatch = CountDownLatch(1)
        val attachedRef = AtomicReference<Boolean?>(null)
        val resultRef = AgentResultMailbox()
        val clientMessenger = Messenger(
            AttachHandler(
                onReplay = onReplay,
                onEvent = onEvent,
                onAttachResponse = { attached ->
                    attachedRef.set(attached)
                    attachLatch.countDown()
                    if (!attached) terminalLatch.countDown()
                },
                onResult = { result ->
                    resultRef.set(result)
                    attachLatch.countDown()
                    terminalLatch.countDown()
                },
            )
        )
        var lease: AgentRuntimeConnection.Lease? = null
        val deathRecipient = IBinder.DeathRecipient {
            attachLatch.countDown()
            terminalLatch.countDown()
        }

        try {
            val connected = AgentRuntimeConnection.acquire(context, logger) ?: return AttachOutcome.Unavailable
            lease = connected
            connected.binder.linkToDeath(deathRecipient, 0)
            val msg = Message.obtain(null, AgentRuntimeWire.MSG_ATTACH_RUN)
            msg.replyTo = clientMessenger
            msg.data = AgentRuntimeWire.ackBundle(runId)
            connected.messenger.send(msg)
            if (!attachLatch.await(RESPONSE_TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                return AttachOutcome.Unavailable
            }
            while (!terminalLatch.await(RESULT_RECONCILE_SECONDS, TimeUnit.SECONDS)) {
                val active = queryActiveRuns()
                if (active is ActiveRunsQuery.Known && runId !in active.runIds) {
                    return AttachOutcome.NotActive
                }
            }
            resultRef.get()?.let { return AttachOutcome.Completed(AgentRuntimeWire.runResultFromBundle(it)) }
            return if (attachedRef.get() == false) {
                AttachOutcome.NotActive
            } else {
                AttachOutcome.Unavailable
            }
        } catch (interrupted: InterruptedException) {
            Thread.currentThread().interrupt()
            return AttachOutcome.Unavailable
        } catch (throwable: Throwable) {
            logger.warn("Agent runtime attach failed: type=${throwable.safeLogType()}")
            return AttachOutcome.Unavailable
        } finally {
            resultRef.close()
            runCatching { lease?.binder?.unlinkToDeath(deathRecipient, 0) }
            lease?.close()
        }
    }

    private fun <T> withRuntimeMessenger(defaultValue: T, block: (Messenger) -> T): T {
        var lease: AgentRuntimeConnection.Lease? = null
        try {
            val connected = AgentRuntimeConnection.acquire(context, logger) ?: return defaultValue
            lease = connected
            return block(connected.messenger)
        } catch (interrupted: InterruptedException) {
            Thread.currentThread().interrupt()
            return defaultValue
        } catch (throwable: Throwable) {
            logger.warn("Agent runtime service call failed: type=${throwable.safeLogType()}")
            return defaultValue
        } finally {
            lease?.close()
        }
    }

    private class ClientHandler(
        private val onEvent: (AgentEvent) -> Unit,
        private val onResult: (Bundle) -> Unit,
        private val onRequestIngested: () -> Unit,
    ) : Handler(Looper.getMainLooper()) {
        override fun handleMessage(msg: Message) {
            when (msg.what) {
                AgentRuntimeWire.MSG_EVENT -> {
                    try { AgentRuntimeWire.eventFromBundle(msg.data ?: return)?.let(onEvent) }
                    catch (failure: Exception) { io.github.mangi.nexo.core.AndroidAgentLogger.warnThrottled("runtime_event_projection_failed") {
                        "Runtime event projection failed: type=${failure.safeLogType()}"
                    } }
                }

                AgentRuntimeWire.MSG_RESULT -> {
                    onResult(msg.data ?: return)
                }

                AgentRuntimeWire.MSG_REQUEST_INGESTED -> onRequestIngested()
            }
        }
    }

    private class DrainHandler(
        private val onResults: (List<AgentRuntimeWire.CompletedRun>) -> Unit
    ) : Handler(Looper.getMainLooper()) {
        override fun handleMessage(msg: Message) {
            if (msg.what == AgentRuntimeWire.MSG_DRAIN_RESULTS_RESPONSE) {
                onResults(AgentRuntimeWire.completedRunsFromBundle(msg.data ?: return))
            }
        }
    }

    private class ActiveRunHandler(
        private val onResponse: (String) -> Unit,
    ) : Handler(Looper.getMainLooper()) {
        override fun handleMessage(msg: Message) {
            if (msg.what == AgentRuntimeWire.MSG_QUERY_ACTIVE_RUN_RESPONSE) {
                onResponse(AgentRuntimeWire.runIdFromBundle(msg.data ?: return))
            }
        }
    }

    private class AttachHandler(
        onReplay: ((List<AgentEvent>) -> Unit)?,
        onEvent: (AgentEvent) -> Unit,
        onAttachResponse: (Boolean) -> Unit,
        private val onResult: (Bundle) -> Unit,
    ) : Handler(Looper.getMainLooper()) {
        private val delivery = AgentRuntimeAttachDelivery(
            onReplay = onReplay,
            onEvent = onEvent,
            onAttachResponse = onAttachResponse,
            onResult = {},
            onProjectionFailure = { failure -> io.github.mangi.nexo.core.AndroidAgentLogger.warnThrottled("runtime_event_projection_failed") {
                "Runtime event projection failed: type=${failure.safeLogType()}"
            } },
        )

        override fun handleMessage(msg: Message) {
            when (msg.what) {
                AgentRuntimeWire.MSG_EVENT ->
                    AgentRuntimeWire.eventFromBundle(msg.data ?: return)?.let(delivery::event)
                AgentRuntimeWire.MSG_RESULT ->
                    if (delivery.beginResult()) onResult(msg.data ?: return)
                AgentRuntimeWire.MSG_ATTACH_RUN_RESPONSE ->
                    delivery.attachResponse(AgentRuntimeWire.attachRunSucceeded(msg.data ?: return))
            }
        }
    }

    private companion object {
        const val RESPONSE_TIMEOUT_SECONDS = 8L
        const val RESULT_RECONCILE_SECONDS = 5L
    }
}
