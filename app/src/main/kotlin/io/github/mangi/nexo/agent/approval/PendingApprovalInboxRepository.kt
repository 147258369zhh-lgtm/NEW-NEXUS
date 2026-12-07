package io.github.mangi.nexo.agent.approval

import android.content.Context
import io.github.mangi.nexo.agent.runtime.NexoRunMapper
import io.github.mangi.nexo.storage.NexoRunDatabase
import io.github.mangi.nexo.storage.PendingApprovalEntity
import io.github.zhh_lgtm.nexo.approval.OtpPlaceholderVault
import io.github.zhh_lgtm.nexo.kernel.api.ApprovalGrantScope
import io.github.zhh_lgtm.nexo.kernel.api.HardRedLine
import io.github.zhh_lgtm.nexo.kernel.api.PendingApprovalItem
import io.github.zhh_lgtm.nexo.kernel.api.PendingApprovalRequest
import io.github.zhh_lgtm.nexo.kernel.api.PendingApprovalStatus
import io.github.zhh_lgtm.nexo.kernel.api.PolicyOrigin
import io.github.zhh_lgtm.nexo.kernel.api.PolicyRisk
import io.github.zhh_lgtm.nexo.kernel.api.RunId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * Durable repository backing the 0-thread `WAITING_FOR_APPROVAL` Pending Approval Inbox
 * over `NexoRunDatabase.pendingApprovalDao()` (zero schema changes).
 */
internal class PendingApprovalInboxRepository(
    context: Context,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val appContext = context.applicationContext ?: context
    private fun dao() = NexoRunDatabase.get(appContext).pendingApprovalDao()

    sealed interface ResolutionOutcome {
        data class Resolved(val item: PendingApprovalItem) : ResolutionOutcome
        data object NotFound : ResolutionOutcome
        data class Expired(val item: PendingApprovalItem) : ResolutionOutcome
        data class AlreadyResolved(val item: PendingApprovalItem) : ResolutionOutcome
    }

    suspend fun enqueue(item: PendingApprovalItem): PendingApprovalRequest = withContext(Dispatchers.IO) {
        val summaryJson = encodeSummary(item)
        val entity = PendingApprovalEntity(
            approvalId = item.approvalId,
            runId = item.runId,
            toolName = item.toolName,
            origin = item.origin.wireValue,
            riskClass = item.risk.wireValue,
            summaryJson = summaryJson,
            status = PendingApprovalStatus.PENDING.wireValue,
            createdAt = item.createdAtMs,
            expiresAt = item.expiresAtMs,
            resolvedAt = null,
        )
        dao().upsert(entity)
        runCatching {
            ApprovalAuditJournal.get(appContext).append(
                JSONObject()
                    .put("type", "pending_approval_enqueued")
                    .put("approval_id", item.approvalId)
                    .put("run_id", item.runId)
                    .put("tool", item.toolName)
                    .put("origin", item.origin.wireValue)
                    .put("risk", item.risk.wireValue)
                    .put("red_line", item.redLine?.wireValue ?: JSONObject.NULL)
                    .put("expires_at", item.expiresAtMs)
                    .put("at", item.createdAtMs),
                legacyAudit = null,
            )
        }
        PendingApprovalRequest(
            approvalId = item.approvalId,
            runId = NexoRunMapper.canonicalRunId(item.runId),
            toolName = item.toolName,
            origin = item.origin.wireValue,
            riskClass = item.risk.wireValue,
            summaryJson = summaryJson,
            toolCallId = item.toolCallId,
            argumentsDigest = item.argumentsDigest.orEmpty(),
            createdAtMs = item.createdAtMs,
            expiresAtMs = item.expiresAtMs,
        )
    }

    fun observePending(): Flow<List<PendingApprovalItem>> =
        dao().observePending(clock()).map { rows ->
            val now = clock()
            rows.map(::decodeEntity).filter { !it.isExpiredAt(now) }
        }

    suspend fun listPending(): List<PendingApprovalItem> = withContext(Dispatchers.IO) {
        val now = clock()
        dao().expireStale(now)
        dao().byStatus(PendingApprovalStatus.PENDING.wireValue)
            .map(::decodeEntity)
            .filter { !it.isExpiredAt(now) }
    }

    suspend fun find(approvalId: String): PendingApprovalItem? = withContext(Dispatchers.IO) {
        dao().find(approvalId)?.let(::decodeEntity)
    }

    suspend fun latestForRun(runId: String): PendingApprovalItem? = withContext(Dispatchers.IO) {
        dao().latestForRun(runId)?.let(::decodeEntity)
    }

    suspend fun expireStale(): Int = withContext(Dispatchers.IO) {
        dao().expireStale(clock())
    }

    suspend fun resolve(
        approvalId: String,
        approved: Boolean,
        grantScope: ApprovalGrantScope = ApprovalGrantScope.ONCE,
        resolutionNote: String? = null,
    ): ResolutionOutcome = withContext(Dispatchers.IO) {
        val now = clock()
        val existingEntity = dao().find(approvalId) ?: return@withContext ResolutionOutcome.NotFound
        val existing = decodeEntity(existingEntity)
        val effectiveScope = if (existing.redLine != null) ApprovalGrantScope.ONCE else grantScope
        val targetStatus = when {
            !approved -> PendingApprovalStatus.REJECTED
            effectiveScope == ApprovalGrantScope.FOR_THIS_RUN -> PendingApprovalStatus.APPROVED_RUN
            else -> PendingApprovalStatus.APPROVED_ONCE
        }
        val updatedRows = dao().resolveIfPending(approvalId, targetStatus.wireValue, now)
        if (updatedRows <= 0) {
            dao().expireStale(now)
            val refreshed = dao().find(approvalId)?.let(::decodeEntity) ?: existing
            return@withContext if (refreshed.status == PendingApprovalStatus.EXPIRED || now >= refreshed.expiresAtMs) {
                ResolutionOutcome.Expired(refreshed.copy(status = PendingApprovalStatus.EXPIRED))
            } else {
                ResolutionOutcome.AlreadyResolved(refreshed)
            }
        }
        val resolvedItem = existing.copy(
            status = targetStatus,
            decidedAtMs = now,
            grantScope = if (approved) effectiveScope else null,
            resolutionNote = resolutionNote?.take(240),
        )
        runCatching {
            ApprovalAuditJournal.get(appContext).append(
                JSONObject()
                    .put("type", "pending_approval_resolved")
                    .put("approval_id", approvalId)
                    .put("run_id", resolvedItem.runId)
                    .put("tool", resolvedItem.toolName)
                    .put("status", targetStatus.wireValue)
                    .put("approved", approved)
                    .put("grant_scope", effectiveScope.wireValue)
                    .put("red_line", resolvedItem.redLine?.wireValue ?: JSONObject.NULL)
                    .put("at", now),
                legacyAudit = null,
            )
        }
        ResolutionOutcome.Resolved(resolvedItem)
    }

    suspend fun cancelForRun(runId: String): Unit = withContext(Dispatchers.IO) {
        val latest = dao().latestForRun(runId)
        if (latest != null && latest.status == PendingApprovalStatus.PENDING.wireValue) {
            dao().resolve(latest.approvalId, PendingApprovalStatus.CANCELLED.wireValue, clock())
        }
    }

    suspend fun deleteForRun(runId: String) = withContext(Dispatchers.IO) {
        dao().deleteForRun(runId)
    }

    private fun encodeSummary(item: PendingApprovalItem): String {
        fun safe(text: String, limit: Int): String =
            redactSecrets(OtpPlaceholderVault.Default.redactForPersistence(text, item.runId)).take(limit)
        return JSONObject()
            .put("title", safe(item.title, 160))
            .put("who", safe(item.who, 120))
            .put("what", safe(item.what, 300))
            .put("target", safe(item.target, 240))
            .put("reason", safe(item.reason, 480))
            .put("red_line", item.redLine?.wireValue ?: JSONObject.NULL)
            .put("allow_for_this_run", item.allowForThisRunOption && item.redLine == null)
            .put("learnable", item.learnable && item.redLine == null)
            .put("reason_code", item.reasonCode.take(80))
            .put("tool_call_id", item.toolCallId ?: JSONObject.NULL)
            .put("arguments_digest", item.argumentsDigest ?: JSONObject.NULL)
            .put("scope_key", item.scopeKey ?: JSONObject.NULL)
            .put("learning_scope_json", item.learningScopeJson ?: JSONObject.NULL)
            .toString()
    }

    private fun decodeEntity(entity: PendingApprovalEntity): PendingApprovalItem {
        val summary = runCatching { JSONObject(entity.summaryJson) }.getOrDefault(JSONObject())
        val status = PendingApprovalStatus.fromWireValue(entity.status)
        val redLine = HardRedLine.fromWireValue(summary.optString("red_line").takeIf { it.isNotBlank() && it != "null" })
        val grantScope = when (status) {
            PendingApprovalStatus.APPROVED_RUN -> ApprovalGrantScope.FOR_THIS_RUN
            PendingApprovalStatus.APPROVED_ONCE -> ApprovalGrantScope.ONCE
            else -> null
        }
        return PendingApprovalItem(
            approvalId = entity.approvalId,
            runId = entity.runId,
            toolName = entity.toolName,
            origin = PolicyOrigin.fromWireValue(entity.origin),
            risk = PolicyRisk.fromWireValue(entity.riskClass),
            status = status,
            title = summary.optString("title").ifBlank { "待你确认的操作" },
            who = summary.optString("who").ifBlank { "本地任务" },
            what = summary.optString("what").ifBlank { entity.toolName },
            target = summary.optString("target").ifBlank { entity.toolName },
            reason = summary.optString("reason").ifBlank { "需要你确认后继续执行" },
            redLine = redLine,
            allowForThisRunOption = summary.optBoolean("allow_for_this_run", false) && redLine == null,
            learnable = summary.optBoolean("learnable", false) && redLine == null,
            reasonCode = summary.optString("reason_code"),
            toolCallId = summary.optString("tool_call_id").takeIf { it.isNotBlank() && it != "null" },
            argumentsDigest = summary.optString("arguments_digest").takeIf { it.isNotBlank() && it != "null" },
            scopeKey = summary.optString("scope_key").takeIf { it.isNotBlank() && it != "null" },
            createdAtMs = entity.createdAt,
            expiresAtMs = entity.expiresAt,
            decidedAtMs = entity.resolvedAt,
            grantScope = grantScope,
            learningScopeJson = summary.optString("learning_scope_json").takeIf { it.isNotBlank() && it != "null" },
        )
    }

    companion object {
        const val DEFAULT_TTL_MS: Long = 24L * 60L * 60L * 1000L

        private val SECRET_KEY_VALUE = Regex(
            """(?i)\b(password|passwd|token|secret|api[_-]?key|authorization|credential)\b\s*[:=]\s*\S+""",
        )

        private fun redactSecrets(input: String): String =
            SECRET_KEY_VALUE.replace(input) { match -> "${match.groupValues[1]}=[已保护]" }
    }
}
