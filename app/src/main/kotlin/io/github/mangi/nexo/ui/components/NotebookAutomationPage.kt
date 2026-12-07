package io.github.mangi.nexo.ui.components

import android.app.TimePickerDialog
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.mangi.nexo.agent.workflow.NotebookAutoMode
import io.github.mangi.nexo.agent.workflow.NotebookAutoResult
import io.github.mangi.nexo.agent.workflow.NotebookAutoSettings
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun NotebookAutomationPage(
    settings: NotebookAutoSettings,
    busy: Boolean,
    onBack: () -> Unit,
    onChange: (NotebookAutoSettings) -> Unit,
) {
    val context = LocalContext.current
    val colors = MiuixTheme.colorScheme
    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = NotebookHeaderHeight)
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            NotebookIcon(Icons.AutoMirrored.Rounded.ArrowBack, "返回", onBack)
            Text(
                text = "自动整理与提醒策略",
                modifier = Modifier.weight(1f),
                style = MiuixTheme.textStyles.title3.copy(fontWeight = FontWeight.SemiBold),
            )
        }

        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item(key = "auto_organize_timing") {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .notebookPaper(radius = 22)
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        NexoIconTile(
                            icon = Icons.Rounded.AutoAwesome,
                            tone = NexoIconTone.AUTOMATION,
                            size = 36.dp,
                            glyphSize = 19.dp,
                        )
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = "后台自动整理时机",
                                style = MiuixTheme.textStyles.body1.copy(fontWeight = FontWeight.SemiBold),
                            )
                            Text(
                                text = "自动提炼笔记摘要、归类未分类笔记，并保留全部原文与录音",
                                style = MiuixTheme.textStyles.footnote2,
                                color = colors.onSurfaceVariantSummary,
                            )
                        }
                    }

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        for ((mode, label) in listOf(
                            NotebookAutoMode.OFF to "关闭",
                            NotebookAutoMode.ON_SAVE to "保存笔记后自动整理",
                            NotebookAutoMode.DAILY to "每天定时巡检",
                        )) {
                            NotebookFilter(label, settings.mode == mode) {
                                if (!busy) onChange(settings.copy(mode = mode))
                            }
                        }
                    }

                    if (settings.mode == NotebookAutoMode.DAILY) {
                        val time = LocalTime.of(settings.minuteOfDay / 60, settings.minuteOfDay % 60)
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            NotebookPill(
                                label = "每日执行时间 · ${time.format(DateTimeFormatter.ofPattern("HH:mm"))}",
                                icon = Icons.Rounded.Schedule,
                                onClick = {
                                    TimePickerDialog(
                                        context,
                                        { _, hour, minute -> onChange(settings.copy(minuteOfDay = hour * 60 + minute)) },
                                        time.hour,
                                        time.minute,
                                        true,
                                    ).show()
                                },
                                enabled = !busy,
                                primary = true,
                            )
                        }
                        Text(
                            text = "按手机本地时区调度，系统省电策略下可能顺延数分钟执行。",
                            style = MiuixTheme.textStyles.footnote2,
                            color = colors.onSurfaceVariantSummary,
                        )
                    }
                }
            }

            item(key = "auto_reminder_policy") {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .notebookPaper(radius = 22)
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        NexoIconTile(
                            icon = Icons.Rounded.NotificationsActive,
                            tone = NexoIconTone.MEMORY,
                            size = 36.dp,
                            glyphSize = 19.dp,
                        )
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = "自动创建准点提醒",
                                style = MiuixTheme.textStyles.body1.copy(fontWeight = FontWeight.SemiBold),
                            )
                            Text(
                                text = "当笔记中包含明确日期与时间提醒原句且处于全权模式时，自动注册提醒任务",
                                style = MiuixTheme.textStyles.footnote2,
                                color = colors.onSurfaceVariantSummary,
                            )
                        }
                    }
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        NotebookFilter("自动加入定时提醒", settings.allowReminders) {
                            if (!busy) onChange(settings.copy(allowReminders = true))
                        }
                        NotebookFilter("仅标记为待确认", !settings.allowReminders) {
                            if (!busy) onChange(settings.copy(allowReminders = false))
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun NotebookAutoResultCard(result: NotebookAutoResult) {
    if (result.summary.isBlank() && result.reminders.isEmpty()) return
    val colors = MiuixTheme.colorScheme
    Column(
        Modifier
            .fillMaxWidth()
            .notebookPaper(selected = true, radius = 18)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.AutoAwesome,
                contentDescription = null,
                tint = colors.primary,
                modifier = Modifier.padding(end = 2.dp),
            )
            Text(
                text = "AI 自动整理摘要",
                style = MiuixTheme.textStyles.footnote1.copy(fontWeight = FontWeight.SemiBold),
                color = colors.primary,
            )
        }
        if (result.summary.isNotBlank()) {
            Text(result.summary, style = MiuixTheme.textStyles.body2, color = colors.onSurface)
        }
        result.reminders.forEach { reminder ->
            Text(
                text = "🔔 $reminder",
                style = MiuixTheme.textStyles.footnote2,
                color = colors.onSurfaceVariantSummary,
            )
        }
    }
}
