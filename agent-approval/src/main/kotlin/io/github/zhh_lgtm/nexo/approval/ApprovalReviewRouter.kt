package io.github.zhh_lgtm.nexo.approval

import org.json.JSONObject

/** A read-only projection of exact-scope, genuine user decisions. */
data class ApprovalEvidence(val approvals: Int, val refusals: Int, val expiresAt: Long,
    val revoked: Boolean, val isCandidate: Boolean)

object ApprovalReviewRouter {
    fun review(mode: AgentPermissionMode, task: String, scopeLearnable: Boolean,
        scopeJson: () -> JSONObject, parameters: JSONObject, matchingEvidence: () -> ApprovalEvidence?,
        reviewer: ((JSONObject) -> ApprovalReview)?): ApprovalReview {
        if (mode != AgentPermissionMode.SMART_APPROVAL) return ApprovalReview("ask_user", "由用户批准此动作",
            cause = ApprovalReviewCause.MANUAL_MODE)
        val preference = matchingEvidence()
        if (preference?.revoked == true || (preference?.refusals ?: 0) > 0) {
            return ApprovalReview("ask_user", "该动作有真实用户拒绝或撤销记录，需要用户重新决定",
                cause = ApprovalReviewCause.PRIOR_BLOCK)
        }
        val evidence = JSONObject().put("matching_approvals", preference?.approvals ?: 0)
            .put("candidate", preference?.isCandidate == true).put("expires_at", preference?.expiresAt ?: JSONObject.NULL)
            .put("scope_is_verified_for_reuse", scopeLearnable)
        val input = JSONObject().put("task", task.take(12_000)).put("action_scope", scopeJson())
            .put("parameters", parameters).put("user_preference_evidence", evidence)
        val reviewAction = reviewer ?: return ApprovalReview("ask_user", "独立审查未就绪，交由用户决定",
            cause = ApprovalReviewCause.UNAVAILABLE)
        return reviewAction(input).copy(evidenceExpiresAt = preference?.expiresAt,
            usesLearnedPreference = preference?.isCandidate == true)
    }
}
