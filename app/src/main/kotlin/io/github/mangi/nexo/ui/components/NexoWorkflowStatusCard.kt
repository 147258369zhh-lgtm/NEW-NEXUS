package io.github.mangi.nexo.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import io.github.mangi.nexo.R
import io.github.mangi.nexo.agent.workflow.GoalBudgetLimits
import io.github.mangi.nexo.agent.workflow.OwnerGoalEdit
import io.github.zhh_lgtm.nexo.application.api.WorkflowMode
import io.github.zhh_lgtm.nexo.application.api.WorkflowSnapshot
import io.github.zhh_lgtm.nexo.kernel.api.GoalSpec
import io.github.zhh_lgtm.nexo.kernel.api.GoalState
import io.github.zhh_lgtm.nexo.kernel.api.PlanStepState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

internal val LocalWorkflowGoalEditor = staticCompositionLocalOf<(suspend (OwnerGoalEdit) -> Unit)?> { null }

/** Composer-aligned summary; the expanded area scrolls without moving the composer off screen. */
@Composable
internal fun NexoWorkflowStatusCard(
    snapshot: WorkflowSnapshot,
    selectedMode: WorkflowMode,
    running: Boolean,
    onResumeGoal: () -> Unit,
    onResumeChecklist: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (selectedMode == WorkflowMode.SIMPLE) return
    val checklist = when (selectedMode) {
        WorkflowMode.PLAN -> true
        WorkflowMode.GOAL -> false
        else -> snapshot.checklist != null && snapshot.goal == null
    }
    val plan = if (checklist) snapshot.checklist ?: snapshot.plan?.takeIf { it.goalId == null } else snapshot.plan
    val goal = snapshot.goal.takeUnless { checklist }
    if (plan == null && goal == null) return
    val autoActivated = selectedMode == WorkflowMode.CHAT
    val colors = MiuixTheme.colorScheme
    val type = MiuixTheme.textStyles
    val steps = plan?.steps.orEmpty()
    val done = steps.count { plan?.progress?.get(it.id)?.state == PlanStepState.DONE }
    val active = steps.firstOrNull { plan?.progress?.get(it.id)?.state == PlanStepState.RUNNING }
    val blocked = steps.firstOrNull { plan?.progress?.get(it.id)?.state == PlanStepState.BLOCKED }
    val goalStatus = if (goal == null) null else if (!running && goal.state in activeGoalStates) "待继续"
        else stringResource(goalStateLabel(goal.state))
    val subtitle = when {
        goal != null -> goal.objective
        plan?.reviewOnly == true -> "待确认 · 尚未执行"
        active != null -> (if (running) "正在做 · " else "未完成 · ") + active.title
        blocked != null -> "受阻 · ${blocked.title}"
        steps.isNotEmpty() && done == steps.size -> "所有步骤已完成"
        else -> "准备下一步"
    }
    var expanded by rememberSaveable(snapshot.scopeId, selectedMode) { mutableStateOf(false) }
    var editing by rememberSaveable(snapshot.scopeId, goal?.goalId?.value) { mutableStateOf(false) }
    val save = LocalWorkflowGoalEditor.current
    // 采用与全局弹窗/输入栏完全一致的 NexoGlassPopupSurface 实时磨砂玻璃/卡片材质，彻底消除透明漏字。
    NexoGlassPopupSurface(
        modifier = modifier.fillMaxWidth(),
        cornerRadius = 22.dp,
        contentPadding = PaddingValues(0.dp),
    ) {
        Row(Modifier.fillMaxWidth().clickable(onClickLabel = if (expanded) "收起详情" else "展开详情") { expanded = !expanded }
            .padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(9.dp)) {
            Box(Modifier.size(35.dp).clip(smoothShape(11.dp)).background(colors.primary.copy(alpha = 0.12f)), contentAlignment = Alignment.Center) {
                Icon(if (checklist) Icons.Rounded.Checklist else Icons.Rounded.Flag, null, Modifier.size(19.dp), tint = colors.primary)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        if (checklist) "计划模式" else "持久目标",
                        style = type.footnote1,
                        fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold,
                        color = colors.onSurface,
                    )
                    if (autoActivated) {
                        Text(
                            "AI 自动启用",
                            modifier = Modifier
                                .clip(smoothShape(6.dp))
                                .background(colors.primary.copy(alpha = 0.12f))
                                .padding(horizontal = 5.dp, vertical = 1.dp),
                            style = type.footnote2,
                            color = colors.primary,
                        )
                    }
                }
                Text(subtitle, style = type.footnote2, color = colors.onSurfaceVariantSummary,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (checklist || goalStatus != null) Text(
                if (checklist) "$done / ${steps.size}" else goalStatus.orEmpty(),
                modifier = Modifier.clip(smoothShape(12.dp)).background(colors.primary.copy(alpha = 0.10f))
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                style = type.footnote2, color = colors.primary, maxLines = 1,
            )
            Icon(if (expanded) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown, null,
                Modifier.size(19.dp), tint = colors.onSurfaceVariantSummary)
        }
        if (steps.isNotEmpty()) {
            Box(Modifier.padding(start = 56.dp, end = 39.dp, bottom = 8.dp).fillMaxWidth().height(3.dp)
                .clip(RoundedCornerShape(2.dp)).background(colors.primary.copy(alpha = 0.12f))) {
                if (done > 0) Box(Modifier.fillMaxWidth((done.toFloat() / steps.size).coerceIn(0f, 1f)).fillMaxHeight().clip(RoundedCornerShape(2.dp)).background(colors.primary))
            }
        }
        AnimatedVisibility(expanded) {
            Column(Modifier.padding(start = 12.dp, end = 12.dp, bottom = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Column(Modifier.fillMaxWidth().heightIn(max = 214.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    if (goal != null) {
                        Text(goal.objective, Modifier.padding(horizontal = 5.dp), style = type.body2, color = colors.onSurface)
                        if (goal.completionCriteria.isNotEmpty()) Text("验收条件", Modifier.padding(start = 5.dp, top = 4.dp),
                            style = type.footnote2, color = colors.onSurfaceVariantSummary)
                        goal.completionCriteria.forEachIndexed { index, criterion ->
                            Text("${index + 1}. $criterion", Modifier.padding(horizontal = 5.dp), style = type.footnote1, color = colors.onSurface)
                        }
                        val limits = GoalBudgetLimits.from(goal.budget)
                        Text("预算上限 · ${limits.rounds} 轮 / ${limits.toolCalls} 次工具 / ${limits.minutes} 分钟",
                            Modifier.padding(start = 5.dp, top = 4.dp), style = type.footnote2, color = colors.onSurfaceVariantSummary)
                    }
                    if (steps.isNotEmpty()) steps.forEachIndexed { index, step ->
                        val progress = plan?.progress?.get(step.id)
                        val status = progress?.state ?: PlanStepState.PENDING
                        val tint = when (status) {
                            PlanStepState.BLOCKED -> colors.error
                            PlanStepState.DONE, PlanStepState.RUNNING -> colors.primary
                            PlanStepState.PENDING -> colors.onSurfaceVariantSummary
                        }
                        val label = when (status) {
                            PlanStepState.DONE -> "已完成"
                            PlanStepState.RUNNING -> if (running) "进行中" else "未完成"
                            PlanStepState.BLOCKED -> "受阻"
                            PlanStepState.PENDING -> "待处理"
                        }
                        Row(Modifier.fillMaxWidth().clip(smoothShape(14.dp)).background(colors.surfaceContainerHigh.copy(alpha = 0.55f))
                            .padding(horizontal = 10.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                            when (status) {
                                PlanStepState.DONE -> Icon(Icons.Rounded.CheckCircle, label, Modifier.size(17.dp), tint = tint)
                                PlanStepState.BLOCKED -> Icon(Icons.Rounded.PauseCircle, label, Modifier.size(17.dp), tint = tint)
                                PlanStepState.RUNNING -> Box(
                                    Modifier.size(17.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Box(Modifier.size(8.dp).clip(androidx.compose.foundation.shape.CircleShape).background(colors.primary))
                                }
                                PlanStepState.PENDING -> Text("${index + 1}".padStart(2, '0'), Modifier.width(17.dp), style = type.footnote2, color = tint)
                            }
                            Column(Modifier.weight(1f)) {
                                Text(step.title, style = type.footnote1, color = colors.onSurface)
                                progress?.detail?.takeIf(String::isNotBlank)?.let { detail ->
                                    Text(detail, style = type.footnote2, color = colors.onSurfaceVariantSummary,
                                        maxLines = 3, overflow = TextOverflow.Ellipsis)
                                }
                            }
                            Text(label, style = type.footnote2, color = tint)
                        }
                    }
                }
                val canResumeChecklist = checklist && snapshot.checklist != null && !running && done < steps.size
                val canResumeGoal = goal != null && !running && goal.state !in terminalGoalStates
                if (canResumeChecklist || canResumeGoal || (goal != null && save != null)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                        if (canResumeChecklist) NexoTextButton(if (plan?.reviewOnly == true) "按此计划执行" else "继续计划",
                            onClick = onResumeChecklist, cornerRadius = 18.dp)
                        if (goal != null && save != null) NexoTextButton("修改目标与预算", onClick = { editing = true }, cornerRadius = 18.dp)
                        if (canResumeGoal) NexoTextButton("继续目标", onClick = onResumeGoal, cornerRadius = 18.dp)
                    }
                }
            }
        }
    }
    if (editing && goal != null && save != null) {
        WorkflowGoalEditor(goal, running, onDismiss = { editing = false }, onSave = save)
    }
}

@Composable
private fun WorkflowGoalEditor(goal: GoalSpec, running: Boolean, onDismiss: () -> Unit, onSave: suspend (OwnerGoalEdit) -> Unit) {
    val initial = remember(goal.goalId, goal.revision, goal.budget) { GoalBudgetLimits.from(goal.budget) }
    val colors = MiuixTheme.colorScheme
    val type = MiuixTheme.textStyles
    val scope = rememberCoroutineScope()
    var objective by rememberSaveable(goal.goalId.value, goal.revision) { mutableStateOf(goal.objective) }
    var criteria by rememberSaveable(goal.goalId.value, goal.revision) { mutableStateOf(goal.completionCriteria.joinToString("\n")) }
    var rounds by rememberSaveable(goal.goalId.value, goal.revision, initial.rounds) { mutableStateOf(initial.rounds.toString()) }
    var tools by rememberSaveable(goal.goalId.value, goal.revision, initial.toolCalls) { mutableStateOf(initial.toolCalls.toString()) }
    var minutes by rememberSaveable(goal.goalId.value, goal.revision, initial.minutes) { mutableStateOf(initial.minutes.toString()) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val limits = GoalBudgetLimits.parse(rounds, tools, minutes)
    val valid = objective.isNotBlank() && criteria.isNotBlank() && limits != null
    NexoWindowBottomSheet(show = true, title = "修改目标与预算", onDismissRequest = onDismiss,
        outsideMargin = DpSize(16.dp, 10.dp), sheetMaxWidth = 500.dp, allowDismiss = !busy, opaqueSurface = false) {
        Column(Modifier.fillMaxWidth().heightIn(max = 420.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(9.dp)) {
            NexoTextField(objective, { objective = it.take(1200) }, Modifier.fillMaxWidth(), label = "目标",
                maxLines = 4, enabled = !busy)
            NexoTextField(criteria, { criteria = it.take(15_000) }, Modifier.fillMaxWidth(), label = "验收条件 · 每行一项",
                maxLines = 5, enabled = !busy)
            Text("预算上限", style = type.footnote1, color = colors.onSurface)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                GoalLimitField(rounds, { rounds = it }, "轮数", Modifier.weight(1f), !busy)
                GoalLimitField(tools, { tools = it }, "工具次数", Modifier.weight(1f), !busy)
                GoalLimitField(minutes, { minutes = it }, "分钟", Modifier.weight(1f), !busy)
            }
            Text("请填写正整数。保存后从下一次继续时生效。",
                style = type.footnote2, color = colors.onSurfaceVariantSummary)
            if (running) Text("保存会先停止当前运行，等待已发生的操作结算。", style = type.footnote2,
                color = colors.onSurfaceVariantSummary)
            error?.let { Text(it, style = type.footnote2, color = colors.error) }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                NexoTextButton("取消", onClick = onDismiss, enabled = !busy)
                NexoTextButton(if (running) "停止并保存" else "保存", enabled = valid && !busy, onClick = {
                    if (busy || !valid) return@NexoTextButton
                    busy = true
                    val edit = OwnerGoalEdit(goal.goalId, goal.revision, goal.budget, objective, criteria.lines(),
                        checkNotNull(limits))
                    scope.launch {
                        try {
                            onSave(edit)
                            onDismiss()
                        } catch (cancelled: CancellationException) { throw cancelled }
                        catch (failure: Exception) {
                            error = when (failure.message) {
                                "GOAL_EDIT_STILL_RUNNING" -> "当前运行尚未停止，未保存。请稍后重试。"
                                "GOAL_EDIT_EFFECT_REVIEW_REQUIRED" -> "旧运行有操作尚未核对，请先核对运行记录，目标未修改。"
                                "GOAL_EDIT_CONFLICT" -> "目标已变化，请重新打开后编辑。"
                                "GOAL_EDIT_INVALID" -> "目标不能为空；请填写 1–30 条不超过 500 字的验收条件。"
                                else -> "保存未完成，请稍后重试。"
                            }
                        } finally { busy = false }
                    }
                })
            }
        }
    }
}

@Composable
private fun GoalLimitField(text: String, onChange: (String) -> Unit, label: String, modifier: Modifier, enabled: Boolean) {
    NexoTextField(text, { onChange(it.filter { ch -> ch in '0'..'9' }.take(10)) }, modifier, label = label,
        enabled = enabled, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
}

private val activeGoalStates = setOf(GoalState.RUNNING, GoalState.VERIFYING)
private val terminalGoalStates = setOf(GoalState.COMPLETED, GoalState.CANCELLED, GoalState.FAILED)

private fun goalStateLabel(state: GoalState): Int = when (state) {
    GoalState.DRAFT -> R.string.workflow_goal_draft
    GoalState.WAITING_PLAN_APPROVAL -> R.string.workflow_goal_waiting_plan
    GoalState.RUNNING -> R.string.workflow_goal_running
    GoalState.VERIFYING -> R.string.workflow_goal_verifying
    GoalState.PAUSED -> R.string.workflow_goal_paused
    GoalState.WAITING_USER -> R.string.workflow_goal_waiting_user
    GoalState.BUDGET_PAUSED -> R.string.workflow_goal_budget_paused
    GoalState.COMPLETED -> R.string.workflow_goal_completed
    GoalState.FAILED -> R.string.workflow_goal_failed
    GoalState.CANCELLED -> R.string.workflow_goal_cancelled
}
