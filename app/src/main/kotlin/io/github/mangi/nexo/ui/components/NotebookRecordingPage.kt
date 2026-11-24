@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package io.github.mangi.nexo.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.mangi.nexo.agent.workflow.NotebookRecordingPhase
import io.github.mangi.nexo.agent.workflow.NotebookRecordingState
import io.github.mangi.nexo.ui.voice.ComposerVoiceOrb
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable internal fun ColumnScope.NotebookRecordingPage(state: NotebookRecordingState, onBack: () -> Unit,
    onPause: () -> Unit, onFinish: () -> Unit, onDiscard: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = NotebookHeaderHeight).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        NotebookIcon(Icons.Rounded.KeyboardArrowDown, "收起录音", onBack)
        Text("语音记录", Modifier.weight(1f), style = MiuixTheme.textStyles.title3)
        NotebookIcon(Icons.Rounded.DeleteOutline, "放弃录音", onDiscard,
            state.phase == NotebookRecordingPhase.RECORDING || state.phase == NotebookRecordingPhase.PAUSED)
    }
    Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(24.dp)) {
        Text(when (state.phase) {
            NotebookRecordingPhase.STARTING -> "正在准备麦克风…"
            NotebookRecordingPhase.PAUSED -> "已暂停"
            NotebookRecordingPhase.SAVING -> "正在保存录音…"
            else -> "正在录音"
        }, color = if (state.phase == NotebookRecordingPhase.RECORDING) MiuixTheme.colorScheme.error else MiuixTheme.colorScheme.onSurfaceVariantSummary,
            style = MiuixTheme.textStyles.body2)
        val seconds = state.durationMs / 1000
        Text("%02d:%02d".format(seconds / 60, seconds % 60), style = MiuixTheme.textStyles.title1.copy(fontSize = 44.sp, fontFamily = FontFamily.Monospace))
        ComposerVoiceOrb(active = state.phase == NotebookRecordingPhase.RECORDING, level = { state.level },
            modifier = Modifier.size(136.dp).semantics { contentDescription = "录音音量" })
        Text("先把想法说下来\n完成后自动保存为语音笔记", style = MiuixTheme.textStyles.body2,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary, textAlign = TextAlign.Center)
        Text("原始录音会保留，可稍后转成文字", style = MiuixTheme.textStyles.footnote2, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
    }
    FlowRow(
        Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 20.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        val controlsEnabled = state.phase in setOf(NotebookRecordingPhase.RECORDING, NotebookRecordingPhase.PAUSED)
        NotebookPill(
            label = if (state.phase == NotebookRecordingPhase.PAUSED) "继续" else "暂停",
            icon = if (state.phase == NotebookRecordingPhase.PAUSED) Icons.Rounded.Mic else Icons.Rounded.Pause,
            onClick = onPause,
            enabled = controlsEnabled,
            modifier = Modifier.widthIn(min = 120.dp),
            height = NotebookPrimaryButtonHeight,
        )
        NotebookPrimaryAction(
            label = "完成并保存",
            icon = Icons.Rounded.Check,
            onClick = onFinish,
            enabled = controlsEnabled,
            modifier = Modifier.widthIn(min = 148.dp),
            height = NotebookPrimaryButtonHeight,
        )
    }
}
