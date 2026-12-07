package io.github.zhh_lgtm.nexo.approval

import io.github.zhh_lgtm.nexo.kernel.api.HardRedLine

/** A read-only projection of exact-scope, genuine user decisions. */
data class ApprovalEvidence(
    val approvals: Int,
    val refusals: Int,
    val expiresAt: Long,
    val revoked: Boolean,
    val isCandidate: Boolean,
) {
    fun qualifiesForSmartAutoAllow(nowMs: Long): Boolean =
        isCandidate &&
            approvals >= MIN_LEARNED_APPROVALS &&
            refusals == 0 &&
            !revoked &&
            nowMs < expiresAt

    companion object {
        const val MIN_LEARNED_APPROVALS: Int = 3
    }
}

/**
 * Deterministic local approval router (0 LLM calls).
 *
 * - Hard red lines NEVER auto-allow and NEVER use learned preferences.
 * - SMART_APPROVAL auto-allows ONLY when real-user click evidence satisfies:
 *   `approvals >= 3 && refusals == 0 && !revoked && now < expiresAt && scopeLearnable && redLine == null`.
 */
object ApprovalReviewRouter {
    fun review(
        mode: AgentPermissionMode,
        scopeLearnable: Boolean,
        matchingEvidence: () -> ApprovalEvidence?,
        redLine: HardRedLine? = null,
        nowMs: Long = System.currentTimeMillis(),
    ): ApprovalReview {
        if (redLine != null) {
            return ApprovalReview(
                decision = "ask_user",
                reason = "命中安全红线（${redLine.displayLabel}），必须由你亲自确认",
                cause = ApprovalReviewCause.HARD_RED_LINE,
                redLine = redLine,
            )
        }
        if (mode == AgentPermissionMode.FULL_ACCESS) {
            return ApprovalReview(
                decision = "allow",
                reason = "当前为全权执行模式且未命中安全红线",
                cause = ApprovalReviewCause.REVIEWED,
            )
        }
        if (mode != AgentPermissionMode.SMART_APPROVAL) {
            return ApprovalReview(
                decision = "ask_user",
                reason = "当前运行使用手动审批，由用户批准此动作",
                cause = ApprovalReviewCause.MANUAL_MODE,
            )
        }
        val preference = matchingEvidence()
        if (preference?.revoked == true || (preference?.refusals ?: 0) > 0) {
            return ApprovalReview(
                decision = "ask_user",
                reason = "该动作有真实用户拒绝或撤销记录，需要用户重新决定",
                evidenceExpiresAt = preference?.expiresAt,
                cause = ApprovalReviewCause.PRIOR_BLOCK,
            )
        }
        if (scopeLearnable && preference != null && preference.qualifiesForSmartAutoAllow(nowMs)) {
            return ApprovalReview(
                decision = "allow",
                reason = "已匹配你的真实历史授权偏好，自动放行",
                evidenceExpiresAt = preference.expiresAt,
                usesLearnedPreference = true,
                cause = ApprovalReviewCause.LEARNED_PREFERENCE,
            )
        }
        return ApprovalReview(
            decision = "ask_user",
            reason = "此操作没有可复用的真实用户授权偏好，需要你确认",
            evidenceExpiresAt = preference?.expiresAt,
            cause = ApprovalReviewCause.NO_SCOPED_GRANT,
        )
    }
}
