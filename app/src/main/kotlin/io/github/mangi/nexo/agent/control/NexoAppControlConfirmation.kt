package io.github.mangi.nexo.agent.control

import io.github.mangi.nexo.agent.runtime.RuntimePhase
import io.github.mangi.nexo.agent.runtime.RuntimePhaseMetrics
import io.github.mangi.nexo.agent.runtime.RuntimePhaseOutcome
import java.util.UUID
import java.util.ArrayDeque
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.CancellationException
import io.github.mangi.nexo.agent.runtime.AgentRunController
import io.github.mangi.nexo.agent.runtime.AgentRunCancelledException
import io.github.mangi.nexo.agent.runtime.RunApprovalPhase
import io.github.mangi.nexo.agent.runtime.RuntimeInvocationScope
import org.json.JSONObject

internal data class NexoAppControlConfirmationRequest(
    val id: String,
    val capabilityId: String,
    val title: String,
    val summary: String,
    val parameters: List<Pair<String, String>>,
)

/**
 * Process-local approval gate for app-shell mutations. The model can request an operation, but only
 * the visible confirmation host can approve it. The legacy `confirmed` tool argument is ignored.
 */
internal object NexoAppControlConfirmation {
    private const val APPROVAL_TIMEOUT_MILLIS = 120_000L
    private const val MAX_QUEUED_APPROVALS = 32
    private const val RUNTIME_TOOL_CAPABILITY_PREFIX = "runtime_tool:"
    private val lock = Any()
    private var active: Pending? = null
    private val queue = ArrayDeque<Pending>()
    private val mutablePending = MutableStateFlow<NexoAppControlConfirmationRequest?>(null)
    private val mutablePendingCount = MutableStateFlow(0)

    val pending: StateFlow<NexoAppControlConfirmationRequest?> = mutablePending.asStateFlow()
    val pendingCount: StateFlow<Int> = mutablePendingCount.asStateFlow()

    suspend fun awaitApproval(
        info: NexoControlCapabilityInfo,
        parameters: JSONObject,
        requestId: String? = null,
        timeoutMillis: Long = APPROVAL_TIMEOUT_MILLIS,
        effect: io.github.zhh_lgtm.nexo.kernel.api.EffectClass? = null,
        /**
         * Digest of the real tool arguments. Callers with wrapper envelopes (host, run id,
         * expiry) must pass this so the approval is bound to stable call arguments only.
         */
        argumentsDigest: String? = null,
        controller: AgentRunController? = RuntimeInvocationScope.controller,
        actionScope: io.github.mangi.nexo.agent.approval.ActionScope? = null,
        ownerDecisionOnly: Boolean = false,
        toolCallId: String? = RuntimeInvocationScope.toolInvocation?.callId,
    ): Boolean {
        require(requestId == null || requestId.matches(Regex("[A-Za-z0-9._:-]{1,128}")))
        require(timeoutMillis in 1..APPROVAL_TIMEOUT_MILLIS)
        controller?.throwIfStopped()
        if (controller?.instructionsPending == true) throw taskUpdated()
        // Tool authority is not authority to widen a user's spending/resource envelope.
        if (ownerDecisionOnly && controller?.isRemoteA2AInbound == true) return false
        val mode = io.github.mangi.nexo.agent.permission.AgentPermissionPolicy.effectiveMode(controller)
        // Full access changes only the app's execution approval. Android/Root/account checks
        // still run in their real executors, and permission-setting writes are separately local-only.
        val session = controller?.approvalSession
        val scope = session?.scope(info, parameters, effect, argumentsDigest, actionScope)
        val runId = controller?.executionIdentity?.runId?.value ?: controller?.approvalPolicy?.runId.orEmpty()
        if (!ownerDecisionOnly && mode == io.github.zhh_lgtm.nexo.approval.AgentPermissionMode.FULL_ACCESS) {
            if (session != null && scope != null) {
                session.store.auditDecision(scope, runId, "allow", "run_full_access", callId = toolCallId)
            }
            controller?.recordPolicyApproval(runToolId(info.id))
            return true
        }
        var approvalCause: io.github.zhh_lgtm.nexo.approval.ApprovalReviewCause? = null
        if (!ownerDecisionOnly && session != null && scope != null && controller != null) {
            val review = session.review(mode, controller, scope, parameters)
            controller.throwIfStopped()
            val latestMode = io.github.mangi.nexo.agent.permission.AgentPermissionPolicy.effectiveMode(controller)
            approvalCause = when {
                latestMode == io.github.zhh_lgtm.nexo.approval.AgentPermissionMode.MANUAL_APPROVAL ->
                    io.github.zhh_lgtm.nexo.approval.ApprovalReviewCause.MANUAL_MODE
                // This path is entered only after policy requires approval. A model answer or
                // accumulated one-time approvals are not an explicit reusable resource grant.
                review.decision == "allow" -> io.github.zhh_lgtm.nexo.approval.ApprovalReviewCause.NO_SCOPED_GRANT
                else -> review.cause
            }
            session.store.auditDecision(scope, runId, "ask_user", approvalCause.message, callId = toolCallId)
        }
        val wait = controller?.beginApproval(
            runToolId(info.id),
            effect,
            argumentsDigest?.takeIf { it.length == io.github.mangi.nexo.agent.capability.A2AToolCallIdentity.DIGEST_CHARS }
                ?: io.github.mangi.nexo.agent.capability.A2AToolCallIdentity.canonicalArgumentsDigest(parameters),
        )
        if (wait?.isPreapproved == true) return true
        val completion = CompletableDeferred<LocalDecision>()
        val cancellation = controller?.register { completion.cancel() }
        val instructionChange = controller?.onInstructionChange {
            completion.complete(LocalDecision(approved = false, recordEvidence = false, superseded = true))
        }
        var pending: Pending? = null
        var timing: RuntimePhaseMetrics.Timer? = null
        var outcome = RuntimePhaseOutcome.FAILURE
        return try {
            controller?.throwIfStopped()
            val request = NexoAppControlConfirmationRequest(
                id = wait?.id ?: requestId ?: UUID.randomUUID().toString(),
                capabilityId = info.id,
                title = info.title,
                summary = listOfNotNull(info.summary.takeIf(String::isNotBlank), approvalCause?.message).joinToString("\n"),
                parameters = parameters.confirmationDetails(),
            )
            pending = Pending(request, completion, System.currentTimeMillis() + timeoutMillis)
            synchronized(lock) {
                if (active == null) {
                    active = pending
                } else {
                    if (queue.size >= MAX_QUEUED_APPROVALS) {
                        throw NexoControlException("CONFIRMATION_QUEUE_FULL", "待审批操作过多，请先处理现有请求")
                    }
                    queue.addLast(pending)
                }
                timing = RuntimePhaseMetrics.Timer(io.github.mangi.nexo.agent.runtime.AgentAppContext.resolve(), RuntimePhase.APPROVAL_WAIT, runId)
                publishLocked()
            }
            val decision = withTimeoutOrNull(timeoutMillis) { completion.await() }
            if (decision == null) {
                outcome = RuntimePhaseOutcome.TIMED_OUT
                wait?.resolve(RunApprovalPhase.TIMED_OUT)
                throw NexoControlException(
                    "CONFIRMATION_TIMEOUT",
                    "操作确认已超时，未修改任何数据",
                )
            }
            controller?.throwIfStopped()
            if (decision.superseded || controller?.instructionsPending == true) {
                outcome = RuntimePhaseOutcome.CANCELLED
                wait?.resolve(RunApprovalPhase.CANCELLED)
                throw taskUpdated()
            }
            val approved = decision.approved
            if (decision.recordEvidence && session != null && scope != null) withContext(Dispatchers.IO) {
                session.store.recordLocalUserDecision(scope, approved, runId, request.id, toolCallId)
            }
            controller?.throwIfStopped()
            wait?.resolve(if (approved) RunApprovalPhase.APPROVED else RunApprovalPhase.REJECTED)
            controller?.throwIfCancelled()
            if (approved && session != null && scope != null) session.store.consumeSingleActionGrant(
                scope, runId, "local_user", System.currentTimeMillis() + timeoutMillis, toolCallId)
            outcome = if (approved) RuntimePhaseOutcome.SUCCESS else RuntimePhaseOutcome.REJECTED
            approved
        } catch (failure: CancellationException) {
            outcome = RuntimePhaseOutcome.CANCELLED
            wait?.resolve(RunApprovalPhase.CANCELLED)
            throw failure
        } catch (failure: AgentRunCancelledException) {
            outcome = RuntimePhaseOutcome.CANCELLED
            wait?.resolve(RunApprovalPhase.CANCELLED)
            throw failure
        } catch (failure: Exception) {
            wait?.resolve(RunApprovalPhase.FAILED)
            throw failure
        } finally {
            timing?.finish(outcome)
            synchronized(lock) {
                if (active === pending) {
                    active = null
                } else {
                    queue.remove(pending)
                }
                if (active == null && queue.isNotEmpty()) active = queue.removeFirst()
                publishLocked()
            }
            cancellation?.close()
            instructionChange?.close()
            wait?.close()
        }
    }

    fun approve(requestId: String): Boolean = resolve(requestId, approved = true, recordEvidence = true)

    /** Closing a dialog is cancellation, not a negative preference. */
    fun cancel(requestId: String): Boolean = resolve(requestId, approved = false, recordEvidence = false)

    fun reject(requestId: String): Boolean = resolve(requestId, approved = false, recordEvidence = true)

    /**
     * This gate owns both identities: [NexoControlCapabilityInfo.id] is the UI-facing capability id,
     * while the run controller and scoped A2A grants address tools by their stable bare id.
     * Translate once here so every approval path reaches the controller with the same identity.
     */
    private fun runToolId(capabilityId: String): String =
        if (capabilityId.startsWith(RUNTIME_TOOL_CAPABILITY_PREFIX)) {
            capabilityId.removePrefix(RUNTIME_TOOL_CAPABILITY_PREFIX)
        } else {
            capabilityId
        }

    private fun resolve(requestId: String, approved: Boolean, recordEvidence: Boolean): Boolean {
        val pending = synchronized(lock) {
            active?.takeIf { it.request.id == requestId }?.also {
                active = null
                if (queue.isNotEmpty()) active = queue.removeFirst()
                publishLocked()
            }
        } ?: return false
        if (!pending.completion.isActive || System.currentTimeMillis() >= pending.expiresAt) return false
        return pending.completion.complete(LocalDecision(approved, recordEvidence))
    }

    private fun publishLocked() {
        mutablePending.value = active?.request
        mutablePendingCount.value = (if (active == null) 0 else 1) + queue.size
    }

    private fun JSONObject.confirmationDetails(): List<Pair<String, String>> {
        if (length() == 0) return emptyList()
        val details = linkedMapOf<String, String>()
        keys().asSequence().sorted().forEach { key ->
            if (key == "parameters") {
                optJSONObject("parameters")?.let { nested ->
                    nested.keys().asSequence().sorted().take(12).forEach { nestedKey ->
                        details[nestedKey] = detailValue(nestedKey, nested.opt(nestedKey))
                    }
                } ?: run { details[key] = detailValue(key, opt(key)) }
            } else {
                details[key] = detailValue(key, opt(key))
            }
        }
        return details.entries.take(16).map { it.key to it.value }
    }

    private fun detailValue(key: String, value: Any?): String {
        val sensitive = listOf("password", "token", "secret", "api_key", "authorization", "credential")
            .any { key.contains(it, ignoreCase = true) }
        return if (sensitive) {
            "已设置"
        } else {
            value?.toString()?.replace(Regex("\\s+"), " ")?.trim()?.take(240).orEmpty()
        }
    }

    private fun taskUpdated() = NexoControlException("USER_UPDATED_TASK", "用户已补充要求，原操作未执行。")

    private data class LocalDecision(val approved: Boolean, val recordEvidence: Boolean, val superseded: Boolean = false)

    private data class Pending(
        val request: NexoAppControlConfirmationRequest,
        val completion: CompletableDeferred<LocalDecision>,
        val expiresAt: Long,
    )
}
