@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package io.github.mangi.nexo.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.mangi.nexo.agent.workflow.NotebookRecordingPhase
import io.github.mangi.nexo.agent.workflow.NotebookRecordingState
import io.github.mangi.nexo.ui.voice.ComposerVoiceOrb
import io.github.mangi.nexo.ui.voice.NexoFluidSpectrumWave
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 独立记事本全屏声波录音舱：
 * 中央融合多层极光谐波光球与实时对称声波频谱带，底部配备等高 Q 弹暂停/保存主次胶囊。
 */
@Composable
internal fun ColumnScope.NotebookRecordingPage(
    state: NotebookRecordingState,
    onBack: () -> Unit,
    onPause: () -> Unit,
    onFinish: () -> Unit,
    onDiscard: () -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    val isRecording = state.phase == NotebookRecordingPhase.RECORDING
    val statusColor by animateColorAsState(
        targetValue = when (state.phase) {
            NotebookRecordingPhase.RECORDING -> Color(0xFF10B981)
            NotebookRecordingPhase.PAUSED -> Color(0xFFF59E0B)
            else -> colors.primary
        },
        animationSpec = tween(220),
        label = "nb-rec-status-color",
    )
    val pulseAlphaState = if (isRecording && rememberIsForegroundAnimationActive()) {
        val pulse = rememberInfiniteTransition(label = "nb-rec-dot")
        pulse.animateFloat(
            initialValue = 0.35f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(750), RepeatMode.Reverse),
            label = "nb-rec-alpha",
        )
    } else {
        null
    }

    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = NotebookHeaderHeight)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        NotebookIcon(Icons.Rounded.KeyboardArrowDown, "收起录音", onBack)
        Text(
            text = "语音速记舱",
            modifier = Modifier.weight(1f),
            style = MiuixTheme.textStyles.title3.copy(fontWeight = FontWeight.SemiBold),
        )
        NotebookIcon(
            icon = Icons.Rounded.DeleteOutline,
            label = "放弃录音",
            onClick = onDiscard,
            enabled = state.phase == NotebookRecordingPhase.RECORDING || state.phase == NotebookRecordingPhase.PAUSED,
        )
    }

    Column(
        Modifier
            .weight(1f)
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(20.dp, Alignment.CenterVertically),
    ) {
        Row(
            modifier = Modifier
                .nexoControlSurface(
                    cornerRadius = 16.dp,
                    accent = statusColor,
                    elevated = false,
                    selected = true,
                    shadowElevation = 0.dp,
                )
                .padding(horizontal = 14.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(7.5.dp)
                    .graphicsLayer { alpha = pulseAlphaState?.value ?: 0.9f }
                    .clip(CircleShape)
                    .background(statusColor),
            )
            Text(
                text = when (state.phase) {
                    NotebookRecordingPhase.STARTING -> "正在准备麦克风…"
                    NotebookRecordingPhase.PAUSED -> "已暂停录音"
                    NotebookRecordingPhase.SAVING -> "正在封存语音笔记…"
                    else -> "正在高保真录音"
                },
                color = statusColor,
                style = MiuixTheme.textStyles.footnote1.copy(fontWeight = FontWeight.SemiBold),
            )
        }

        val seconds = state.durationMs / 1000
        Text(
            text = "%02d:%02d".format(seconds / 60, seconds % 60),
            style = MiuixTheme.textStyles.title1.copy(
                fontSize = 48.sp,
                fontWeight = FontWeight.SemiBold,
                fontFamily = FontFamily.Monospace,
                letterSpacing = 1.5.sp,
            ),
            color = colors.onSurface,
        )

        Box(
            modifier = Modifier
                .size(164.dp)
                .semantics { contentDescription = "录音音量" },
            contentAlignment = Alignment.Center,
        ) {
            ComposerVoiceOrb(
                active = isRecording,
                level = { state.level },
                modifier = Modifier.size(164.dp),
            )
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 320.dp)
                .notebookPaper(radius = 22)
                .padding(horizontal = 18.dp, vertical = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            NexoFluidSpectrumWave(
                active = isRecording,
                level = { state.level },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(34.dp),
                barCount = 23,
                primaryColor = Color(0xFF10B981),
                secondaryColor = colors.primary,
            )
            Text(
                text = "随手说出灵感、偏好、待办或日程\n保存后可一键交由 AI 提取为记忆、定时任务或提醒",
                style = MiuixTheme.textStyles.footnote1,
                color = colors.onSurfaceVariantSummary,
                textAlign = TextAlign.Center,
                lineHeight = 18.sp,
            )
        }
        Spacer(Modifier.height(4.dp))
    }

    FlowRow(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 20.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        val controlsEnabled = state.phase in setOf(NotebookRecordingPhase.RECORDING, NotebookRecordingPhase.PAUSED)
        NotebookPill(
            label = if (state.phase == NotebookRecordingPhase.PAUSED) "继续" else "暂停",
            icon = if (state.phase == NotebookRecordingPhase.PAUSED) Icons.Rounded.Mic else Icons.Rounded.Pause,
            onClick = onPause,
            enabled = controlsEnabled,
            modifier = Modifier.widthIn(min = 124.dp),
            height = NotebookPrimaryButtonHeight,
        )
        NotebookPrimaryAction(
            label = "完成并保存",
            icon = Icons.Rounded.Check,
            onClick = onFinish,
            enabled = controlsEnabled,
            modifier = Modifier.widthIn(min = 156.dp),
            height = NotebookPrimaryButtonHeight,
        )
    }
}
