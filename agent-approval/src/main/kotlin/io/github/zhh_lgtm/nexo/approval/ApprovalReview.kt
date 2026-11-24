package io.github.zhh_lgtm.nexo.approval

data class ApprovalReview(val decision: String, val reason: String,
    val evidenceExpiresAt: Long? = null, val usesLearnedPreference: Boolean = false)
