package io.github.mangi.nexo.agent.runtime

import io.github.mangi.nexo.agent.model.AgentModelFailure
import io.github.zhh_lgtm.nexo.application.api.WorkflowSnapshot
import io.github.zhh_lgtm.nexo.application.api.WorkflowStateEngine
import io.github.zhh_lgtm.nexo.kernel.api.RunMode

/** Explicit continuation may reuse a saved workflow only after its older execution is reconciled. */
internal object WorkflowContinuationCheck {
    private val directive = Regex(
        "^(?:(?:好的|行|可以|嗯|ok|yes)\\s*[,，。！!\\s]*)?(?:(?:请|帮我)\\s*)?(?:继续|恢复|接着|(?:按(?:照)?(?:此|这个|该|当前)?(?:计划|方案|清单)|照(?:此|这个)(?:计划|方案)?|确认|同意并|开始)\\s*(?:执行|实施|推进|来做|做)|执行(?:此|这个|该|当前)?(?:计划|方案|清单)|(?:resume|continue|proceed|go ahead|execute(?: the)? plan)\\b)",
        RegexOption.IGNORE_CASE,
    )

    fun isExplicit(prompt: String): Boolean = directive.containsMatchIn(prompt.trim())

    fun requiresLedger(mode: RunMode, explicit: Boolean, reviewOnly: Boolean, recoveringInput: Boolean,
        snapshot: () -> WorkflowSnapshot): Boolean =
        mode in setOf(RunMode.PLAN, RunMode.GOAL) && explicit && !reviewOnly && !recoveringInput && hasTarget(mode, snapshot())

    private fun hasTarget(mode: RunMode, snapshot: WorkflowSnapshot): Boolean = when (mode) {
        RunMode.PLAN -> snapshot.checklist != null
        RunMode.GOAL -> snapshot.goal?.let { !WorkflowStateEngine.isTerminal(it.state) } == true
        else -> false
    }

    fun verify(requireSettled: () -> Unit) {
        try { requireSettled() }
        catch (failure: IllegalStateException) {
            if (failure.message != RuntimeGoalEditCommand.REVIEW_REQUIRED) throw failure
            throw AgentModelFailure("WORKFLOW_RECOVERY_EFFECT_REVIEW_REQUIRED", false,
                "上次运行有操作尚未核对。请先检查运行记录，再继续；本次没有发送模型请求或重做旧操作。")
        }
    }
}
