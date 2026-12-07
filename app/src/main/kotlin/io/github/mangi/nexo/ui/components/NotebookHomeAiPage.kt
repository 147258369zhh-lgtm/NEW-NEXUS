@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package io.github.mangi.nexo.ui.components

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.LibraryBooks
import androidx.compose.material.icons.automirrored.rounded.Notes
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Checklist
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Search
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.mangi.nexo.agent.workflow.NotebookAiResult
import io.github.mangi.nexo.agent.workflow.NotebookExtractedMemory
import io.github.mangi.nexo.agent.workflow.NotebookExtractedReminder
import io.github.mangi.nexo.agent.workflow.NotebookExtractedTask
import io.github.mangi.nexo.agent.workflow.NotebookHomeAiAction
import io.github.mangi.nexo.agent.workflow.NotebookStructuredExtraction
import io.github.mangi.nexo.agent.workflow.NotebookSummary
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 独立记事本 AI 智能提取与整理中枢：
 * 1. 核心能力：从独立记事本信息中一键提取「对应记忆 / 定时任务 / 到点提醒」并直接入库；
 * 2. 兼容保留：前 17 个位置参数保持不变，兼容既有查找、总结、提取待办及单测调用。
 */
@Composable
internal fun ColumnScope.NotebookHomeAiPage(
    question: String,
    onQuestion: (String) -> Unit,
    selectedCount: Int,
    choosing: Boolean,
    onChoosePage: () -> Unit,
    notes: List<NotebookSummary>,
    selected: Set<String>,
    onChoose: (String) -> Unit,
    onMore: () -> Unit,
    hasMore: Boolean,
    result: NotebookAiResult?,
    busy: Boolean,
    onAction: (NotebookHomeAiAction) -> Unit,
    onCancel: () -> Unit,
    onBack: () -> Unit,
    onSource: (String) -> Unit,
    onSave: (NotebookAiResult) -> Unit,
    extraction: NotebookStructuredExtraction? = null,
    committedIds: Set<String> = emptySet(),
    onExtractStructured: () -> Unit = {},
    onCommitMemory: (NotebookExtractedMemory) -> Unit = {},
    onCommitTask: (NotebookExtractedTask) -> Unit = {},
    onUpdateTaskTime: (String, Int, Int) -> Unit = { _, _, _ -> },
    onCommitReminder: (NotebookExtractedReminder) -> Unit = {},
    onUpdateReminderDue: (String, Long) -> Unit = { _, _ -> },
) {
    val colors = MiuixTheme.colorScheme
    val context = LocalContext.current

    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = NotebookHeaderHeight)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        NotebookIcon(Icons.AutoMirrored.Rounded.ArrowBack, "返回笔记首页", onBack)
        Text(
            text = "笔记智能中枢",
            modifier = Modifier.weight(1f),
            style = MiuixTheme.textStyles.title3.copy(fontWeight = FontWeight.SemiBold),
        )
        Text(
            text = "独立信息仓",
            style = MiuixTheme.textStyles.footnote2.copy(fontWeight = FontWeight.SemiBold),
            color = colors.primary,
            modifier = Modifier
                .nexoControlSurface(
                    cornerRadius = 12.dp,
                    accent = colors.primary,
                    selected = true,
                    elevated = false,
                    shadowElevation = 0.dp,
                )
                .padding(horizontal = 10.dp, vertical = 4.dp),
        )
    }

    LazyColumn(
        modifier = Modifier
            .weight(1f)
            .fillMaxWidth(),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 36.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // 顶部范围选择与补充说明舱
        item(key = "scope_card") {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .notebookPaper(radius = 22)
                    .padding(15.dp),
                verticalArrangement = Arrangement.spacedBy(11.dp),
            ) {
                Text(
                    text = "把随手记录转化为记忆与行动",
                    style = MiuixTheme.textStyles.title4.copy(fontSize = 18.sp, fontWeight = FontWeight.SemiBold),
                )
                Text(
                    text = "不绑定任何聊天会话。选择笔记后可由 AI 自动提取长期记忆、周期定时任务与准点提醒。",
                    style = MiuixTheme.textStyles.footnote1,
                    color = colors.onSurfaceVariantSummary,
                    lineHeight = 18.sp,
                )
                NexoTextField(
                    value = question,
                    onValueChange = onQuestion,
                    label = "提取偏好（可选）",
                    supportingText = "补充提取偏好或查找关键词",
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !busy,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    NotebookPill(
                        label = if (selectedCount > 0) "已选 $selectedCount 篇笔记" else "选择目标笔记（默认最近 6 篇）",
                        icon = Icons.AutoMirrored.Rounded.LibraryBooks,
                        onClick = onChoosePage,
                        enabled = !busy,
                        primary = selectedCount > 0,
                    )
                }
            }
        }

        if (choosing) {
            if (notes.isEmpty()) {
                item(key = "choose_empty") {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .notebookPaper(radius = 20)
                            .padding(14.dp),
                    ) {
                        Text("还没有可选择的笔记", style = MiuixTheme.textStyles.body2)
                    }
                }
            } else {
                items(notes, key = { "pick_note:${it.id}" }) { note ->
                    val checked = note.id in selected
                    val rowInteraction = remember { MutableInteractionSource() }
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .nexoPressScale(rowInteraction, enabled = !busy, pressedScale = 0.975f, label = "ai-pick-${note.id}")
                            .notebookPaper(selected = checked, radius = 16)
                            .clip(smoothShape(16.dp))
                            .clickable(
                                interactionSource = rowInteraction,
                                indication = null,
                                enabled = !busy,
                                role = Role.Checkbox,
                            ) { onChoose(note.id) }
                            .padding(horizontal = 14.dp, vertical = 11.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(
                            imageVector = if (checked) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
                            contentDescription = null,
                            modifier = Modifier.size(20.dp),
                            tint = if (checked) colors.primary else colors.onSurfaceVariantSummary,
                        )
                        Text(
                            text = note.title.ifBlank { note.preview.take(60) }.ifBlank { "图文记录" },
                            modifier = Modifier.weight(1f),
                            style = MiuixTheme.textStyles.body2.copy(
                                fontWeight = if (checked) FontWeight.SemiBold else FontWeight.Normal,
                            ),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
            if (hasMore) {
                item(key = "choose_more") {
                    NotebookTextAction("加载更多", onClick = onMore)
                }
            }
        }

        // 核心王牌卡片：AI 一键提取【记忆 · 定时任务 · 提醒】
        item(key = "extract_hero") {
            val heroInteraction = remember { MutableInteractionSource() }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .nexoPressScale(heroInteraction, enabled = !busy, pressedScale = 0.968f, label = "nb-ai-extract-hero")
                    .notebookPaper(selected = true, radius = 22)
                    .clickable(
                        interactionSource = heroInteraction,
                        indication = null,
                        enabled = !busy,
                        role = Role.Button,
                        onClick = onExtractStructured,
                    )
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    NexoIconTile(
                        icon = Icons.Rounded.AutoAwesome,
                        tone = NexoIconTone.AUTOMATION,
                        accentColor = colors.primary,
                        size = 42.dp,
                        glyphSize = 22.dp,
                    )
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(
                            text = "智能提取：记忆 · 定时任务 · 提醒",
                            style = MiuixTheme.textStyles.body1.copy(fontWeight = FontWeight.SemiBold, fontSize = 15.5.sp),
                            color = colors.onSurface,
                        )
                        Text(
                            text = "自动识别偏好事实存入对应记忆库，或一键创建周期任务与准点提醒",
                            style = MiuixTheme.textStyles.footnote2,
                            color = colors.onSurfaceVariantSummary,
                        )
                    }
                    Icon(Icons.Rounded.ChevronRight, null, Modifier.size(20.dp), tint = colors.primary)
                }
            }
        }

        if (busy) {
            item(key = "busy_banner") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .notebookPaper(radius = 16)
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(colors.primary),
                    )
                    Text("AI 正在深度解析笔记内容…", Modifier.weight(1f), style = MiuixTheme.textStyles.body2)
                    NotebookTextAction("取消", icon = Icons.Rounded.Close, destructive = true, onClick = onCancel)
                }
            }
        }

        // 结构化提取结果工作台（支持逐项一键入库！）
        if (extraction != null) {
            item(key = "extraction_overview") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .notebookPaper(radius = 20)
                        .padding(16.dp),
                ) {
                    Text(
                        text = extraction.overview,
                        style = MiuixTheme.textStyles.body2.copy(fontWeight = FontWeight.SemiBold),
                        color = colors.primary,
                    )
                }
            }

            if (extraction.memories.isNotEmpty()) {
                item(key = "extraction_memories_header") {
                    ExtractionSectionHeader("对应记忆候选 (${extraction.memories.size})", Color(0xFF8B5CF6))
                }
                items(extraction.memories, key = { "ext_mem:${it.id}" }) { mem ->
                    val saved = mem.id in committedIds
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .notebookPaper(radius = 18)
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(7.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(7.dp),
                        ) {
                            Text(
                                text = mem.layerLabel,
                                style = MiuixTheme.textStyles.footnote2.copy(fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold),
                                color = Color(0xFF8B5CF6),
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(Color(0xFF8B5CF6).copy(alpha = 0.14f))
                                    .padding(horizontal = 8.dp, vertical = 2.5.dp),
                            )
                            Text(
                                text = mem.topic,
                                modifier = Modifier.weight(1f),
                                style = MiuixTheme.textStyles.body2.copy(fontWeight = FontWeight.SemiBold),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Text(
                            text = mem.content,
                            style = MiuixTheme.textStyles.footnote1,
                            color = colors.onSurfaceVariantSummary,
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End,
                        ) {
                            NotebookTextAction(
                                label = if (saved) "已存入记忆" else "存入对应记忆",
                                icon = if (saved) Icons.Rounded.Check else Icons.Rounded.Psychology,
                                accentOverride = if (saved) Color(0xFF10B981) else Color(0xFF8B5CF6),
                            ) {
                                if (!saved) onCommitMemory(mem)
                            }
                        }
                    }
                }
            }

            if (extraction.tasks.isNotEmpty()) {
                item(key = "extraction_tasks_header") {
                    ExtractionSectionHeader("定时任务候选 (${extraction.tasks.size})", Color(0xFF0EA5E9))
                }
                items(extraction.tasks, key = { "ext_task:${it.id}" }) { task ->
                    val saved = task.id in committedIds
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .notebookPaper(radius = 18)
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(7.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = task.title,
                                modifier = Modifier.weight(1f),
                                style = MiuixTheme.textStyles.body2.copy(fontWeight = FontWeight.SemiBold),
                            )
                            NotebookTextAction(
                                label = task.scheduleSummary(),
                                icon = Icons.Rounded.Schedule,
                                accentOverride = Color(0xFF0EA5E9),
                            ) {
                                if (!saved) {
                                    TimePickerDialog(
                                        context,
                                        { _, h, m -> onUpdateTaskTime(task.id, h, m) },
                                        task.hour.coerceIn(0, 23),
                                        task.minute.coerceIn(0, 59),
                                        true,
                                    ).show()
                                }
                            }
                        }
                        Text(
                            text = task.prompt,
                            style = MiuixTheme.textStyles.footnote1,
                            color = colors.onSurfaceVariantSummary,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End,
                        ) {
                            NotebookTextAction(
                                label = if (saved) "已创建定时任务" else "创建定时任务",
                                icon = if (saved) Icons.Rounded.Check else Icons.Rounded.Schedule,
                                accentOverride = if (saved) Color(0xFF10B981) else Color(0xFF0EA5E9),
                            ) {
                                if (!saved) onCommitTask(task)
                            }
                        }
                    }
                }
            }

            if (extraction.reminders.isNotEmpty()) {
                item(key = "extraction_reminders_header") {
                    ExtractionSectionHeader("准点提醒候选 (${extraction.reminders.size})", Color(0xFFF59E0B))
                }
                items(extraction.reminders, key = { "ext_rem:${it.id}" }) { rem ->
                    val saved = rem.id in committedIds
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .notebookPaper(radius = 18)
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(7.dp),
                    ) {
                        Text(
                            text = rem.content,
                            style = MiuixTheme.textStyles.body2.copy(fontWeight = FontWeight.Medium),
                            color = colors.onSurface,
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            NotebookTextAction(
                                label = rem.formattedDueTime(),
                                icon = Icons.Rounded.Schedule,
                                accentOverride = Color(0xFFD97706),
                            ) {
                                if (!saved) {
                                    val zone = ZoneId.systemDefault()
                                    val zdt = Instant.ofEpochMilli(rem.dueAtEpochMs).atZone(zone)
                                    DatePickerDialog(
                                        context,
                                        { _, year, monthZero, day ->
                                            TimePickerDialog(
                                                context,
                                                { _, h, m ->
                                                    val updated = LocalDate.of(year, monthZero + 1, day)
                                                        .atTime(LocalTime.of(h, m))
                                                        .atZone(zone)
                                                        .toInstant()
                                                        .toEpochMilli()
                                                    onUpdateReminderDue(rem.id, updated)
                                                },
                                                zdt.hour,
                                                zdt.minute,
                                                true,
                                            ).show()
                                        },
                                        zdt.year,
                                        zdt.monthValue - 1,
                                        zdt.dayOfMonth,
                                    ).show()
                                }
                            }
                            NotebookTextAction(
                                label = if (saved) "已设提醒" else "设为提醒",
                                icon = if (saved) Icons.Rounded.Check else Icons.Rounded.NotificationsActive,
                                accentOverride = if (saved) Color(0xFF10B981) else Color(0xFFD97706),
                            ) {
                                if (!saved) onCommitReminder(rem)
                            }
                        }
                    }
                }
            }
        }

        // 传统三大笔记助手能力卡片（保持语义兼容）
        items(NotebookHomeAiAction.entries, key = { "ai_action:${it.name}" }) { type ->
            val icon = when (type) {
                NotebookHomeAiAction.FIND -> Icons.Rounded.Search
                NotebookHomeAiAction.SUMMARY -> Icons.AutoMirrored.Rounded.Notes
                NotebookHomeAiAction.TODOS -> Icons.Rounded.Checklist
            }
            val tone = when (type) {
                NotebookHomeAiAction.FIND -> NexoIconTone.TOOL
                NotebookHomeAiAction.SUMMARY -> NexoIconTone.MODEL
                NotebookHomeAiAction.TODOS -> NexoIconTone.SYSTEM
            }
            val actionInteraction = remember { MutableInteractionSource() }
            Column(
                Modifier
                    .fillMaxWidth()
                    .nexoPressScale(actionInteraction, enabled = !busy, pressedScale = 0.972f, label = "nb-ai-${type.name}")
                    .notebookPaper(radius = 20)
                    .clickable(
                        interactionSource = actionInteraction,
                        indication = null,
                        enabled = !busy,
                        role = Role.Button,
                    ) { onAction(type) }
                    .padding(14.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    NexoIconTile(
                        icon = icon,
                        tone = tone,
                        size = 38.dp,
                        glyphSize = 20.dp,
                    )
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(type.label, style = MiuixTheme.textStyles.body1.copy(fontWeight = FontWeight.SemiBold))
                        Text(
                            text = when (type) {
                                NotebookHomeAiAction.FIND -> if (selectedCount == 0) "跨笔记检索事实并附来源编号" else "在已选笔记中精准定位答案"
                                NotebookHomeAiAction.SUMMARY -> "按主题梳理要点、事实与待决问题"
                                NotebookHomeAiAction.TODOS -> "汇总笔记中的明确行动清单"
                            },
                            style = MiuixTheme.textStyles.footnote2,
                            color = colors.onSurfaceVariantSummary,
                        )
                    }
                    Icon(Icons.Rounded.ChevronRight, null, Modifier.size(19.dp), tint = colors.onSurfaceVariantSummary)
                }
            }
        }

        if (result != null) {
            item(key = "result_body") {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .notebookPaper(radius = 22)
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text("分析结果预览", style = MiuixTheme.textStyles.title4.copy(fontWeight = FontWeight.SemiBold))
                    Text(result.content, style = MiuixTheme.textStyles.body1.copy(lineHeight = 24.sp))
                }
            }
            if (result.sources.isNotEmpty()) {
                item(key = "result_sources_header") {
                    Text(
                        text = "引用来源",
                        style = MiuixTheme.textStyles.footnote1,
                        color = colors.onSurfaceVariantSummary,
                    )
                }
                itemsIndexed(result.sources, key = { index, source -> "result_src:$index:${source.id}" }) { index, source ->
                    NotebookTextAction("[${index + 1}] ${source.title}", icon = Icons.Rounded.Description) {
                        onSource(source.id)
                    }
                }
            }
            item(key = "result_save") {
                NotebookPrimaryAction("另存为笔记", Icons.Rounded.Add, { onSave(result) })
            }
        }
    }
}

@Composable
private fun ExtractionSectionHeader(title: String, accent: Color) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(
            modifier = Modifier
                .size(6.dp)
                .clip(CircleShape)
                .background(accent),
        )
        Text(
            text = title,
            style = MiuixTheme.textStyles.footnote1.copy(fontWeight = FontWeight.SemiBold),
            color = accent,
        )
    }
}
