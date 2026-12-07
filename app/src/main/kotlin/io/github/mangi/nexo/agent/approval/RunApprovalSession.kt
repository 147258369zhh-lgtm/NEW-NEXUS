package io.github.mangi.nexo.agent.approval

import android.content.Context
import io.github.mangi.nexo.agent.control.NexoControlCapabilityInfo
import io.github.mangi.nexo.agent.control.SettingsControlSnapshots
import io.github.mangi.nexo.agent.runtime.AgentRunController
import io.github.zhh_lgtm.nexo.approval.AgentPermissionMode
import io.github.zhh_lgtm.nexo.approval.ApprovalEvidence
import io.github.zhh_lgtm.nexo.approval.ApprovalReview
import io.github.zhh_lgtm.nexo.approval.ApprovalReviewRouter
import io.github.zhh_lgtm.nexo.kernel.api.EffectClass
import io.github.zhh_lgtm.nexo.kernel.api.HardRedLine
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap

/**
 * In-memory per-run `FOR_THIS_RUN` and one-shot resume grants.
 * Never persists across app restarts and NEVER applies to any of the 4 Hard Red Lines.
 */
internal object RunSessionApprovalGrants {
    private data class OnceGrant(
        val approvalId: String,
        val toolName: String,
        val argumentsDigest: String?,
    )

    private val runGrants = ConcurrentHashMap<String, MutableSet<String>>()
    private val onceGrants = ConcurrentHashMap<String, MutableList<OnceGrant>>()

    fun grantForRun(runId: String, toolName: String, scopeKey: String? = null) {
        if (runId.isBlank() || toolName.isBlank()) return
        val set = runGrants.computeIfAbsent(runId) { ConcurrentHashMap.newKeySet() }
        set.add("tool:$toolName")
        if (!scopeKey.isNullOrBlank()) set.add("scope:$scopeKey")
    }

    fun isGrantedForRun(runId: String, toolName: String, scopeKey: String? = null): Boolean {
        if (runId.isBlank()) return false
        val set = runGrants[runId] ?: return false
        return "tool:$toolName" in set || (!scopeKey.isNullOrBlank() && "scope:$scopeKey" in set)
    }

    fun grantOnce(runId: String, approvalId: String, toolName: String, argumentsDigest: String?) {
        if (runId.isBlank() || toolName.isBlank()) return
        val list = onceGrants.computeIfAbsent(runId) { java.util.Collections.synchronizedList(mutableListOf()) }
        list.add(OnceGrant(approvalId, toolName, argumentsDigest))
    }

    fun consumeOnce(runId: String, toolName: String, argumentsDigest: String?): Boolean {
        if (runId.isBlank()) return false
        val list = onceGrants[runId] ?: return false
        synchronized(list) {
            val iterator = list.iterator()
            while (iterator.hasNext()) {
                val entry = iterator.next()
                val digestMatches = entry.argumentsDigest.isNullOrBlank() ||
                    argumentsDigest.isNullOrBlank() ||
                    entry.argumentsDigest == argumentsDigest
                if (entry.toolName == toolName && digestMatches) {
                    iterator.remove()
                    return true
                }
            }
        }
        return false
    }

    fun clearRun(runId: String) {
        if (runId.isBlank()) return
        runGrants.remove(runId)
        onceGrants.remove(runId)
    }

    fun clearAllForTests() {
        runGrants.clear()
        onceGrants.clear()
    }
}

/** Execution owner, never reachable as a model tool or an authorization-setting capability. */
internal class RunApprovalSession(
    context: Context,
    val task: String,
    private val project: String,
) {
    val store = ApprovalLearningStore(context)
    private val sessionGrantedTools = ConcurrentHashMap.newKeySet<String>()

    fun scope(
        info: NexoControlCapabilityInfo,
        parameters: JSONObject,
        effect: EffectClass?,
        digest: String?,
        explicit: ActionScope?,
    ): ActionScope = explicit ?: ActionScope(
        info.id,
        "native-android",
        SettingsControlSnapshots.hash(info.parameters),
        effect ?: EffectClass.HIGH_RISK,
        project,
        digest ?: SettingsControlSnapshots.hash(parameters),
        false,
    )

    fun grantForThisRun(runId: String, toolOrCapability: String, scopeKey: String? = null) {
        sessionGrantedTools.add("tool:$toolOrCapability")
        if (!scopeKey.isNullOrBlank()) sessionGrantedTools.add("scope:$scopeKey")
        if (runId.isNotBlank()) RunSessionApprovalGrants.grantForRun(runId, toolOrCapability, scopeKey)
    }

    fun isGrantedForThisRun(runId: String, toolOrCapability: String, scopeKey: String? = null): Boolean {
        if ("tool:$toolOrCapability" in sessionGrantedTools) return true
        if (!scopeKey.isNullOrBlank() && "scope:$scopeKey" in sessionGrantedTools) return true
        return RunSessionApprovalGrants.isGrantedForRun(runId, toolOrCapability, scopeKey)
    }

    fun hasLearnedPreference(scope: ActionScope, nowMs: Long = System.currentTimeMillis()): Boolean {
        val pref = store.matching(scope) ?: return false
        return ApprovalEvidence(pref.approvals, pref.refusals, pref.expiresAt, pref.revoked, pref.isCandidate)
            .qualifiesForSmartAutoAllow(nowMs)
    }

    fun hasPriorBlock(scope: ActionScope): Boolean {
        val pref = store.matching(scope) ?: return false
        return pref.revoked || pref.refusals > 0
    }

    /** Deterministic local review (0 LLM calls). Red lines never auto-allow. */
    fun review(
        mode: AgentPermissionMode,
        @Suppress("UNUSED_PARAMETER") controller: AgentRunController,
        scope: ActionScope,
        @Suppress("UNUSED_PARAMETER") parameters: JSONObject,
        redLine: HardRedLine? = null,
        nowMs: Long = System.currentTimeMillis(),
    ): ApprovalReview = ApprovalReviewRouter.review(
        mode = mode,
        scopeLearnable = scope.learnable && redLine == null,
        matchingEvidence = {
            store.matching(scope)?.let {
                ApprovalEvidence(it.approvals, it.refusals, it.expiresAt, it.revoked, it.isCandidate)
            }
        },
        redLine = redLine,
        nowMs = nowMs,
    )
}
