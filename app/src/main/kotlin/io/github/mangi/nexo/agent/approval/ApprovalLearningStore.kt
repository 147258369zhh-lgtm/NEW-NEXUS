package io.github.mangi.nexo.agent.approval

import io.github.zhh_lgtm.nexo.approval.RunPolicySnapshot
import android.content.Context
import io.github.mangi.nexo.agent.control.SettingsControlSnapshots
import io.github.mangi.nexo.agent.runtime.DeviceExecutionTrace
import io.github.zhh_lgtm.nexo.kernel.api.EffectClass
import io.github.zhh_lgtm.nexo.kernel.api.HardRedLine
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/** Exact action identity; unknown account/server versions never become reusable preferences. */
internal data class ActionScope(
    val tool: String, val hostIdentity: String, val schemaDigest: String, val effect: EffectClass,
    val project: String, val argumentsDigest: String, val learnable: Boolean,
    val targetLabel: String = "",
    val recipientDigest: String? = null,
) {
    fun json() = JSONObject().put("tool", tool).put("host", hostIdentity).put("schema", schemaDigest)
        .put("effect_version", 1).put("effect", effect.name).put("project", project)
        .put("arguments", argumentsDigest).put("learnable", learnable).put("target", targetLabel)
        .put("recipient_digest", recipientDigest)
    val key: String get() = SettingsControlSnapshots.hash(json())

    companion object {
        fun fromJson(raw: String): ActionScope? = runCatching {
            if (raw.isBlank()) return null
            val obj = JSONObject(raw)
            val tool = obj.optString("tool").takeIf(String::isNotBlank) ?: return null
            val host = obj.optString("host").takeIf(String::isNotBlank) ?: "native-android"
            val schema = obj.optString("schema")
            val effect = EffectClass.valueOf(obj.optString("effect"))
            val project = obj.optString("project")
            val args = obj.optString("arguments")
            val learnable = obj.optBoolean("learnable", false)
            val target = obj.optString("target")
            val recipient = obj.optString("recipient_digest").takeIf { it.isNotBlank() && it != "null" }
            ActionScope(tool, host, schema, effect, project, args, learnable, target, recipient)
        }.getOrNull()
    }
}

internal data class ApprovalPreference(
    val key: String, val tool: String, val project: String, val effect: String, val approvals: Int,
    val refusals: Int, val expiresAt: Long, val revoked: Boolean, val lastEvidenceAt: Long,
    val targetLabel: String = "",
    val restoredPending: Boolean = false,
) {
    val isCandidate: Boolean get() = approvals >= 3 && refusals == 0 && !revoked && !restoredPending
}

internal fun JSONObject.linkToolCall(callId: String?): JSONObject =
    put("call_ref", callId?.let { SettingsControlSnapshots.hash(JSONObject().put("call_id", it)) })

/** Separate from model-writable learning_feedback and from settings grants. */
internal class ApprovalLearningStore(context: Context) {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences("nexo_execution_approval_v1", Context.MODE_PRIVATE)
    fun learningEnabled(): Boolean = prefs.getBoolean("learning_enabled", true)
    fun validityDays(): Int = prefs.getInt("validity_days", 7).coerceIn(1, 30)
    fun setLearningEnabledFromUi(enabled: Boolean) = synchronized(lock) {
        commit(prefs.edit().putBoolean("learning_enabled", enabled))
    }
    fun setValidityDaysFromUi(days: Int) = synchronized(lock) {
        require(days in setOf(1, 7, 30))
        commit(prefs.edit().putInt("validity_days", days))
    }
    fun list(): List<ApprovalPreference> = synchronized(lock) {
        val rows = rows()
        (0 until rows.length()).mapNotNull { rows.optJSONObject(it)?.let(::decode) }
            .sortedByDescending { it.lastEvidenceAt }
    }
    fun matching(scope: ActionScope): ApprovalPreference? = synchronized(lock) {
        if (!scope.learnable) return@synchronized null
        val key = scope.key
        val now = System.currentTimeMillis()
        val all = rows()
        (0 until all.length()).asSequence().mapNotNull(all::optJSONObject)
            .filter { it.optString("key") == key && it.optLong("expires_at") > now }
            .maxByOrNull { it.optLong("last_evidence_at") }?.let(::decode)
            ?.takeIf { (learningEnabled() && !it.restoredPending) || it.revoked || it.refusals > 0 }
    }

    /** Called only by the visible local confirmation host's successful button resolution. */
    internal fun recordLocalUserDecision(
        scope: ActionScope,
        approved: Boolean,
        runId: String,
        requestId: String,
        callId: String? = null,
        redLine: HardRedLine? = null,
    ) = synchronized(lock) {
        val now = System.currentTimeMillis()
        appendAuditLocked(JSONObject().put("type", "local_user_decision").put("run_id", runId)
            .linkToolCall(callId).put("request_id", requestId).put("scope", scope.json())
            .put("approved", approved)
            .put("red_line", redLine?.wireValue ?: JSONObject.NULL)
            .put("at", now))
        // Option B invariant: Hard red lines NEVER enter automatic preference learning.
        if (redLine != null || !scope.learnable || !learningEnabled()) return@synchronized
        val key = scope.key
        val all = rows()
        val entries = (0 until all.length()).mapNotNull { all.optJSONObject(it) }.toMutableList()
        val existing = entries.firstOrNull { it.optString("key") == key }
        val current = existing?.takeIf { !it.optBoolean("revoked") && it.optLong("expires_at") > now }
            ?: JSONObject().put("key", key).put("tool", scope.tool).put("project", scope.project)
                .put("scope", scope.json()).put("effect", scope.effect.name).put("target", scope.targetLabel)
                .put("approvals", 0).put("refusals", 0)
        // Refusals block reuse until a new local decision for this exact scope. The audit
        // still records every refusal. Never revive older positive evidence after a block.
        val hadBlock = current.optInt("refusals") > 0 || current.optBoolean("restored_pending")
        if (approved) {
            current.put("approvals", if (hadBlock) 1 else current.optInt("approvals") + 1)
                .put("refusals", 0)
        } else {
            current.put("approvals", 0).put("refusals", current.optInt("refusals") + 1)
        }
        current.put("revoked", false).put("restored_pending", false).put("last_evidence_at", now)
            .put("expires_at", now + validityDays() * 86_400_000L)
        entries.removeAll { it.optString("key") == key }
        entries.add(current)
        commit(prefs.edit().putString("preferences", JSONArray(entries.takeLast(200)).toString()))
    }

    /** Revocation is retained as a tombstone; deleting a row must not resurrect automatic reuse. */
    fun revokeFromUi(key: String): Boolean = synchronized(lock) {
        val all = rows()
        var found = false
        for (index in 0 until all.length()) all.optJSONObject(index)?.takeIf { it.optString("key") == key }?.let {
            it.put("revoked", true).put("approvals", 0).put("last_evidence_at", System.currentTimeMillis())
            found = true
        }
        if (found) {
            commit(prefs.edit().putString("preferences", all.toString()))
            appendAuditLocked(JSONObject().put("type", "local_user_revocation").put("scope_key", key)
                .put("at", System.currentTimeMillis()))
        }
        found
    }

    fun rememberPolicy(policy: RunPolicySnapshot) = synchronized(lock) {
        val policies = JSONObject(prefs.getString("policies", "{}").orEmpty())
        policies.put(policy.runId, policy.toJson())
        // Do not evict policy identities while persistent goals/checkpoints may still resume them.
        commit(prefs.edit().putString("policies", policies.toString()), preferenceChanged = false)
    }
    fun rememberedPolicy(runId: String): JSONObject? = synchronized(lock) {
        JSONObject(prefs.getString("policies", "{}").orEmpty()).optJSONObject(runId)
    }

    fun exportEvidence(): ApprovalPreferenceBackup = synchronized(lock) {
        val source = rows()
        ApprovalPreferenceBackup(exportedAt = System.currentTimeMillis(), validityDays = validityDays(),
            records = (0 until source.length()).map { ApprovalPreferenceEvidence.fromJson(source.getJSONObject(it)) })
            .also { it.validate() }
    }

    /** Imported positive evidence never supplies approval counts for automatic candidate reuse. */
    fun restoreEvidence(backup: ApprovalPreferenceBackup, clearRuntimeState: Boolean = false,
        localBlockers: ApprovalPreferenceBackup? = null) = synchronized(lock) {
        backup.validate(); localBlockers?.validate()
        val existing = rows()
        val merged = linkedMapOf<String, JSONObject>()
        for (i in 0 until existing.length()) {
            val raw = existing.getJSONObject(i)
            val record = ApprovalPreferenceEvidence.fromJson(raw).also { it.validate() }
            merged[record.key] = if (clearRuntimeState) record.json(pending = true) else JSONObject(raw.toString())
        }
        fun importEvidence(record: ApprovalPreferenceEvidence) {
            val previous = merged[record.key]
            val next = record.json(pending = true)
            if (previous != null) {
                next.put("revoked", previous.optBoolean("revoked") || record.revoked)
                    .put("refusals", maxOf(previous.optInt("refusals"), record.refusals))
                    .put("historical_approvals", maxOf(previous.optInt("historical_approvals"), record.historicalApprovals, record.approvals))
                if (!clearRuntimeState && !previous.optBoolean("restored_pending")) {
                    // Genuine evidence already on this device is never inflated by an import.
                    next.put("approvals", previous.optInt("approvals")).put("restored_pending", false)
                }
                if (next.optBoolean("revoked") || next.optInt("refusals") > 0) {
                    next.put("expires_at", maxOf(previous.optLong("expires_at"), record.expiresAt))
                }
            }
            merged[record.key] = next
        }
        backup.records.forEach(::importEvidence)
        localBlockers?.records?.forEach(::importEvidence)
        require(merged.values.count { it.optBoolean("revoked") || it.optInt("refusals") > 0 } <= 200) {
            "审批拒绝或撤销范围超过恢复限额，未删除任何负偏好"
        }
        // Local denials/revocations win retention too; imported evidence cannot evict them.
        val retained = merged.values.sortedWith(compareByDescending<JSONObject> { it.optBoolean("revoked") || it.optInt("refusals") > 0 }
            .thenByDescending { it.optLong("last_evidence_at") }).take(200)
        val editor = prefs.edit().putString("preferences", JSONArray(retained).toString())
            .putBoolean("learning_enabled", false).putInt("validity_days", backup.validityDays)
        if (clearRuntimeState) {
            // Raw history is never activated on restore, including when opening an older archive.
            ApprovalAuditJournal.discardForRestore(appContext)
            editor.remove(LEGACY_AUDIT_KEY)
        }
        commit(editor)
        appendAuditLocked(JSONObject().put("type", "evidence_restored_pending_review").put("records", backup.records.size)
            .put("at", System.currentTimeMillis()))
    }

    /** Mint and atomically spend exactly one decision for exactly one action; never a wildcard. */
    fun consumeSingleActionGrant(
        scope: ActionScope, runId: String, basis: String, validUntil: Long, callId: String? = null,
    ): String = synchronized(lock) {
        check(System.currentTimeMillis() < validUntil) { "APPROVAL_GRANT_EXPIRED" }
        val id = UUID.randomUUID().toString()
        appendAuditLocked(JSONObject().put("type", "grant_consumed").put("grant_id", id)
            .put("run_id", runId).linkToolCall(callId).put("scope", scope.json()).put("basis", basis)
            .put("valid_until", validUntil).put("at", System.currentTimeMillis()))
        id
    }
    fun auditDecision(
        scope: ActionScope,
        runId: String,
        decision: String,
        reason: String,
        parameters: JSONObject? = null,
        callId: String? = null,
        redLine: HardRedLine? = null,
    ) = synchronized(lock) {
        appendAuditLocked(JSONObject().put("type", "decision").put("run_id", runId).put("scope", scope.json())
            .linkToolCall(callId).put("decision", decision).put("reason", protectedReason(reason, parameters))
            .put("red_line", redLine?.wireValue ?: JSONObject.NULL)
            .put("at", System.currentTimeMillis()))
    }

    fun auditUnifiedPolicy(
        origin: String,
        action: String,
        decision: String,
        reasonCode: String,
        runId: String? = null,
        actor: String? = null,
        target: String? = null,
        redLine: HardRedLine? = null,
    ) = synchronized(lock) {
        appendAuditLocked(JSONObject()
            .put("type", "unified_policy_decision")
            .put("origin", origin)
            .put("action", action)
            .put("decision", decision)
            .put("reason_code", reasonCode)
            .put("run_id", runId ?: JSONObject.NULL)
            .put("actor", actor ?: JSONObject.NULL)
            .put("target", target ?: JSONObject.NULL)
            .put("red_line", redLine?.wireValue ?: JSONObject.NULL)
            .put("at", System.currentTimeMillis()))
    }
    fun executionResult(
        runId: String, tool: String, argumentsDigest: String, outcome: String,
        callId: String? = null, handlerHost: String? = null, sourcePluginIds: Set<String> = emptySet(),
        deviceExecution: List<DeviceExecutionTrace.Observation> = emptyList(),
    ) = synchronized(lock) {
        appendAuditLocked(JSONObject().put("type", "execution_result").put("run_id", runId).put("tool", tool)
            .linkToolCall(callId)
            .put("handler_host", handlerHost)
            .put("dispatch_state", callId?.let { if (handlerHost == null) "not_dispatched" else "handler_handoff" })
            .put("source_plugin_ids", sourcePluginIds.takeIf { it.isNotEmpty() }?.let { JSONArray(it.sorted()) })
            .put("device_execution", deviceExecution.takeIf { it.isNotEmpty() }?.let { observations ->
                JSONArray(observations.map { observation ->
                    JSONObject().put("channel", observation.channel.wireName).put("stage", observation.stage.wireName)
                })
            })
            .put("arguments", argumentsDigest).put("outcome", outcome).put("at", System.currentTimeMillis()))
    }
    private fun rows(): JSONArray = JSONArray(prefs.getString("preferences", "[]").orEmpty())
    private fun protectedReason(reason: String, parameters: JSONObject?): String {
        var safe = reason.take(800)
        fun redact(value: Any?, sensitive: Boolean = false) {
            when (value) {
                is JSONObject -> value.keys().forEach { key -> redact(value.opt(key), sensitive ||
                    Regex("password|token|secret|api.?key|authorization|credential", RegexOption.IGNORE_CASE).containsMatchIn(key)) }
                is JSONArray -> (0 until value.length()).forEach { redact(value.opt(it), sensitive) }
                else -> if (sensitive && value != null && value != JSONObject.NULL && value.toString().length >= 3) {
                    safe = safe.replace(value.toString(), "[已保护]")
                }
            }
        }
        redact(parameters)
        return safe
    }
    private fun decode(j: JSONObject) = ApprovalPreference(j.getString("key"), j.getString("tool"), j.getString("project"),
        j.getString("effect"), j.optInt("approvals"), j.optInt("refusals"), j.optLong("expires_at"),
        j.optBoolean("revoked"), j.optLong("last_evidence_at"), j.optString("target"), j.optBoolean("restored_pending"))
    private fun appendAuditLocked(value: JSONObject) {
        val legacyAudit = prefs.getString(LEGACY_AUDIT_KEY, null)
        ApprovalAuditJournal.get(appContext).append(value, legacyAudit)
        // The SQLite marker makes a restart between these two commits safe.
        if (legacyAudit != null) commit(prefs.edit().remove(LEGACY_AUDIT_KEY), preferenceChanged = false)
    }
    private fun commit(editor: android.content.SharedPreferences.Editor, preferenceChanged: Boolean = true) {
        check(editor.commit()) { "APPROVAL_STORAGE_UNAVAILABLE" }
        if (preferenceChanged) revision.value += 1L
    }
    companion object {
        private const val LEGACY_AUDIT_KEY = "audit"
        private val lock = Any()
        private val revision = MutableStateFlow(0L)
        val changes = revision.asStateFlow()
    }
}
