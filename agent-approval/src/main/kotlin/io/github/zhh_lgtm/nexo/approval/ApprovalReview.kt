package io.github.zhh_lgtm.nexo.approval

import io.github.zhh_lgtm.nexo.kernel.api.HardRedLine

data class ApprovalReview(
    val decision: String,
    val reason: String,
    val evidenceExpiresAt: Long? = null,
    val usesLearnedPreference: Boolean = false,
    val cause: ApprovalReviewCause = ApprovalReviewCause.REVIEWED,
    val redLine: HardRedLine? = null,
)

/** Deterministic causes rendered directly in confirmation UI (zero LLM reviewer). */
enum class ApprovalReviewCause(val message: String) {
    REVIEWED("此操作需要你确认"),
    MANUAL_MODE("当前运行使用手动审批"),
    PRIOR_BLOCK("此范围曾被拒绝或撤销，需要你重新决定"),
    LEARNED_PREFERENCE("已匹配你的真实授权偏好，自动放行"),
    HARD_RED_LINE("命中安全红线，必须由你明确确认"),
    NO_SCOPED_GRANT("此操作没有可复用的真实授权偏好，需要你确认"),
    UNAVAILABLE("本地策略未找到可复用授权，交由你确认"),
    TIMEOUT("确认超时，已转入待审批收件箱"),
    INVALID_RESPONSE("策略结果无效，交由你确认"),
    INCOMPLETE_RESPONSE("策略检查未完成，交由你确认"),
    FILTERED_RESPONSE("策略检查受限，交由你确认"),
    UNCERTAIN("无法自动放行，需要你确认"),
}
