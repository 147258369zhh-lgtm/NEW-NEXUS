package io.github.mangi.nexo.ui.components

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.LibraryBooks
import androidx.compose.material.icons.automirrored.rounded.Notes
import androidx.compose.material.icons.rounded.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.mangi.nexo.agent.workflow.*
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable internal fun ColumnScope.NotebookHomeAiPage(question: String, onQuestion: (String) -> Unit, selectedCount: Int,
    choosing: Boolean, onChoosePage: () -> Unit, notes: List<NotebookSummary>, selected: Set<String>, onChoose: (String) -> Unit,
    onMore: () -> Unit, hasMore: Boolean, result: NotebookAiResult?, busy: Boolean,
    onAction: (NotebookHomeAiAction) -> Unit, onCancel: () -> Unit, onBack: () -> Unit,
    onSource: (String) -> Unit, onSave: (NotebookAiResult) -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = NotebookHeaderHeight).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        NotebookIcon(Icons.AutoMirrored.Rounded.ArrowBack, "返回笔记首页", onBack)
        Text("笔记助手", Modifier.weight(1f), style = MiuixTheme.textStyles.title3)
        Text(
            text = "Nexo AI",
            style = MiuixTheme.textStyles.footnote2.copy(fontWeight = FontWeight.SemiBold),
            color = MiuixTheme.colorScheme.primary,
            modifier = Modifier
                .nexoControlSurface(
                    cornerRadius = 12.dp,
                    accent = MiuixTheme.colorScheme.primary,
                    selected = true,
                    elevated = false,
                    shadowElevation = 0.dp,
                )
                .padding(horizontal = 10.dp, vertical = 4.dp),
        )
    }
    Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("让记录派上用场", style = MiuixTheme.textStyles.title2.copy(fontSize = 22.sp, fontWeight = FontWeight.SemiBold))
            Text("选择笔记，结果先预览", style = MiuixTheme.textStyles.body2, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
        }
        NexoTextField(question, onQuestion, label = "描述要找的内容，或补充整理要求", modifier = Modifier.fillMaxWidth(), enabled = !busy)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            NotebookPill(
                label = if (selectedCount > 0) "已选 $selectedCount 篇" else "选择笔记",
                icon = Icons.AutoMirrored.Rounded.LibraryBooks,
                onClick = onChoosePage,
                enabled = !busy,
                primary = selectedCount > 0,
            )
        }
        if (choosing) {
            Column(Modifier.fillMaxWidth().notebookPaper().padding(14.dp)) {
                if (notes.isEmpty()) Text("还没有可选择的笔记", style = MiuixTheme.textStyles.body2)
                notes.forEach { note -> Row(Modifier.fillMaxWidth().clickable(enabled = !busy, role = Role.Checkbox) { onChoose(note.id) }
                    .padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Icon(if (note.id in selected) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
                        null, Modifier.size(20.dp), tint = MiuixTheme.colorScheme.primary)
                    Text(note.title.ifBlank { note.preview.take(60) }.ifBlank { "附件笔记" }, Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis)
                } }
                if (hasMore) NotebookTextAction("加载更多", onClick = onMore)
            }
        }
        NotebookHomeAiAction.entries.forEach { type ->
            val icon = when (type) {
                NotebookHomeAiAction.FIND -> Icons.Rounded.Search
                NotebookHomeAiAction.SUMMARY -> Icons.AutoMirrored.Rounded.Notes
                NotebookHomeAiAction.TODOS -> Icons.Rounded.Checklist
            }
            Column(Modifier.fillMaxWidth().notebookPaper().clickable(enabled = !busy, role = Role.Button) { onAction(type) }.padding(14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    NexoIconTile(
                        icon = icon,
                        tone = NexoIconTone.MODEL,
                        accentColor = MiuixTheme.colorScheme.primary,
                        size = 38.dp,
                        glyphSize = 20.dp,
                    )
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(type.label, style = MiuixTheme.textStyles.body1.copy(fontWeight = FontWeight.Medium))
                        Text(when (type) {
                            NotebookHomeAiAction.FIND -> if (selectedCount == 0) "按描述查找，回答附来源" else "在选中笔记里查找答案"
                            NotebookHomeAiAction.SUMMARY -> "梳理选中笔记中的要点"
                            NotebookHomeAiAction.TODOS -> "列出待确认的行动清单"
                        }, style = MiuixTheme.textStyles.footnote2, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                    }
                    Icon(Icons.Rounded.ChevronRight, null, Modifier.size(19.dp), tint = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                }
            }
        }
        if (busy) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("正在处理笔记…", Modifier.weight(1f), style = MiuixTheme.textStyles.body2)
            NotebookTextAction("取消", icon = Icons.Rounded.Close, destructive = true, onClick = onCancel)
        }
        result?.let { value -> Column(Modifier.fillMaxWidth().notebookPaper().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("结果预览", style = MiuixTheme.textStyles.title4)
            Text(value.content, style = MiuixTheme.textStyles.body1)
            if (value.sources.isNotEmpty()) {
                Text("来源笔记", style = MiuixTheme.textStyles.footnote1, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    value.sources.forEachIndexed { index, source ->
                        NotebookTextAction("[${index + 1}] ${source.title}", icon = Icons.Rounded.Description) { onSource(source.id) }
                    }
                }
            }
            NotebookPrimaryAction("另存为笔记", Icons.Rounded.Add, { onSave(value) })
        } }
        Text("手动调用 · 保留原始笔记\n使用当前模型；仅处理正文和已有转写，图片与未转写录音不自动发送。",
            style = MiuixTheme.textStyles.footnote2, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
        Spacer(Modifier.height(24.dp))
    }
}
