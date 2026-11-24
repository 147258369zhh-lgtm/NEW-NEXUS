package io.github.mangi.nexo.ui.components

import android.app.TimePickerDialog
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import io.github.mangi.nexo.agent.workflow.NotebookAutoMode
import io.github.mangi.nexo.agent.workflow.NotebookAutoResult
import io.github.mangi.nexo.agent.workflow.NotebookAutoSettings
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun NotebookAutomationPage(settings: NotebookAutoSettings, busy: Boolean, onBack: () -> Unit, onChange: (NotebookAutoSettings) -> Unit) {
    val context = LocalContext.current
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = NotebookHeaderHeight).padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            NotebookIcon(Icons.AutoMirrored.Rounded.ArrowBack, "返回", onBack)
            Text("自动整理", Modifier.weight(1f), style = MiuixTheme.textStyles.title3)
        }
        Column(Modifier.padding(horizontal = 20.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text("整理时间", style = MiuixTheme.textStyles.title4)
            Column(Modifier.fillMaxWidth().notebookPaper(radius = 20).padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    for ((mode, label) in listOf(NotebookAutoMode.OFF to "关闭", NotebookAutoMode.ON_SAVE to "完成笔记后", NotebookAutoMode.DAILY to "每天一次")) {
                        NotebookFilter(label, settings.mode == mode) { if (!busy) onChange(settings.copy(mode = mode)) }
                    }
                }
                if (settings.mode == NotebookAutoMode.DAILY) {
                    val time = LocalTime.of(settings.minuteOfDay / 60, settings.minuteOfDay % 60)
                    NotebookPill(time.format(DateTimeFormatter.ofPattern("HH:mm")), Icons.Rounded.Schedule, onClick = {
                        TimePickerDialog(context, { _, hour, minute -> onChange(settings.copy(minuteOfDay = hour * 60 + minute)) },
                            time.hour, time.minute, true).show()
                    }, enabled = !busy)
                    Text("按手机本地时间安排，后台执行可能稍晚。", style = MiuixTheme.textStyles.footnote2, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                }
            }
            Text("启用后处理新建或更新的笔记，提炼要点，并把未分类的笔记整理到合适的文件夹。资料会交给当前配置的模型处理；原文和录音会保留。",
                style = MiuixTheme.textStyles.body2, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
            Text("笔记提醒", style = MiuixTheme.textStyles.title4)
            NotebookFilter(if (settings.allowReminders) "允许自动加入定时任务" else "仅记录待确认的提醒", settings.allowReminders) {
                if (!busy) onChange(settings.copy(allowReminders = !settings.allowReminders))
            }
            Text("同时开启全权执行且原文明确要求提醒、日期和时间也明确时，才自动加入定时任务。其他提醒显示为待确认。",
                style = MiuixTheme.textStyles.body2, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
        }
    }
}

@Composable
internal fun NotebookAutoResultCard(result: NotebookAutoResult) {
    if (result.summary.isBlank() && result.reminders.isEmpty()) return
    Column(Modifier.fillMaxWidth().notebookPaper(radius = 12).padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("整理结果", style = MiuixTheme.textStyles.footnote1, color = MiuixTheme.colorScheme.primary)
        if (result.summary.isNotBlank()) Text(result.summary, style = MiuixTheme.textStyles.body2)
        result.reminders.forEach { Text(it, style = MiuixTheme.textStyles.footnote2, color = MiuixTheme.colorScheme.onSurfaceVariantSummary) }
    }
}
