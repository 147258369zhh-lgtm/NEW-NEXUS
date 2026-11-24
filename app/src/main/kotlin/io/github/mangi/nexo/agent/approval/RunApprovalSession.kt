package io.github.mangi.nexo.agent.approval

import io.github.zhh_lgtm.nexo.approval.ApprovalEvidence
import io.github.zhh_lgtm.nexo.approval.ApprovalReview
import io.github.zhh_lgtm.nexo.approval.ApprovalReviewRouter
import android.content.Context
import io.github.mangi.nexo.agent.control.NexoControlCapabilityInfo
import io.github.mangi.nexo.agent.control.SettingsControlSnapshots
import io.github.mangi.nexo.agent.runtime.AgentRunController
import io.github.zhh_lgtm.nexo.approval.AgentPermissionMode
import io.github.zhh_lgtm.nexo.kernel.api.EffectClass
import org.json.JSONObject

/** Execution owner, never reachable as a model tool or an authorization-setting capability. */
internal class RunApprovalSession(context: Context, private val task: String, private val project: String) {
    val store = ApprovalLearningStore(context)

    fun scope(info: NexoControlCapabilityInfo, parameters: JSONObject, effect: EffectClass?,
        digest: String?, explicit: ActionScope?): ActionScope = explicit ?: ActionScope(
        info.id, "native-android", SettingsControlSnapshots.hash(info.parameters), effect ?: EffectClass.HIGH_RISK,
        project, digest ?: SettingsControlSnapshots.hash(parameters), false,
    )

    fun review(mode: AgentPermissionMode, controller: AgentRunController, scope: ActionScope,
        parameters: JSONObject): ApprovalReview {
        return ApprovalReviewRouter.review(mode, task, scope.learnable, scope::json, parameters, {
            store.matching(scope)?.let {
                ApprovalEvidence(it.approvals, it.refusals, it.expiresAt, it.revoked, it.isCandidate)
            }
        }, controller.approvalReviewer)
    }
}
