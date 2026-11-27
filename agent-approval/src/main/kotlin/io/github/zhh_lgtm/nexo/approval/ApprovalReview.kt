package io.github.zhh_lgtm.nexo.approval

data class ApprovalReview(val decision: String, val reason: String,
    val evidenceExpiresAt: Long? = null, val usesLearnedPreference: Boolean = false,
    val cause: ApprovalReviewCause = ApprovalReviewCause.REVIEWED)

/** Only deterministic causes may be rendered directly in confirmation UI. */
enum class ApprovalReviewCause(val message: String) {
    REVIEWED("此操作需要你确认"),
    MANUAL_MODE("当前运行使用手动审批"),
    PRIOR_BLOCK("此范围曾被拒绝或撤销，需要你重新决定"),
    UNAVAILABLE("独立审查未就绪或连接失败"),
    TIMEOUT("独立审查超时"),
    INVALID_RESPONSE("独立审查返回了无效结果"),
    INCOMPLETE_RESPONSE("独立审查没有完成"),
    FILTERED_RESPONSE("服务商未返回审查结果"),
    UNCERTAIN("独立审查无法确认操作符合当前任务"),
    NO_SCOPED_GRANT("此操作没有可复用的明确授权，需要你确认"),
}
