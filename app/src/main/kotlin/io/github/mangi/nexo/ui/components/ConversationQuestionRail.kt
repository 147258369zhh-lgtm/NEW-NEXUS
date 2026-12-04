package io.github.mangi.nexo.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.abs
import kotlin.math.roundToInt
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

internal data class ConversationQuestionNode(val id: String, val label: String)
internal data class ConversationQuestionNavigation(
    val key: String?,
    val nodes: List<ConversationQuestionNode>,
    val loadWindow: suspend (String, Int) -> List<io.github.mangi.nexo.ui.model.AgentChatMessageUi>,
    val enabled: Boolean,
)
internal val LocalConversationQuestionNavigation = staticCompositionLocalOf<ConversationQuestionNavigation?> { null }

/**
 * Refined right-edge chronological scrubber.
 * Resting state: minimal slim capsule handle with a quiet current-turn dot.
 * Active (long-press drag): expands into a frosted capsule rail with node ticks and aligned preview pill.
 */
@Composable
internal fun ConversationQuestionRail(
    nodes: List<ConversationQuestionNode>,
    currentIndex: Int,
    onSelect: (ConversationQuestionNode) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (nodes.isEmpty()) return
    var dragging by remember(nodes) { mutableStateOf(false) }
    var selected by remember { mutableIntStateOf(currentIndex.coerceIn(0, nodes.lastIndex)) }
    val latestSelect by rememberUpdatedState(onSelect)
    val reveal by animateFloatAsState(
        targetValue = if (dragging) 1f else 0f,
        animationSpec = spring(dampingRatio = 0.78f, stiffness = 540f),
        label = "question-rail-reveal",
    )
    val colors = MiuixTheme.colorScheme
    val haptic = LocalHapticFeedback.current
    val activeIdx = (if (dragging) selected else currentIndex).coerceIn(0, nodes.lastIndex)
    val ratio = if (nodes.size > 1) activeIdx.toFloat() / nodes.lastIndex else 0.5f

    Row(
        modifier = modifier.padding(end = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
    ) {
        AnimatedVisibility(
            visible = dragging,
            enter = fadeIn() + scaleIn(initialScale = 0.9f),
            exit = fadeOut() + scaleOut(targetScale = 0.9f),
        ) {
            val offsetYPx = ((ratio - 0.5f) * 120f).roundToInt()
            Column(
                modifier = Modifier
                    .offset { IntOffset(0, offsetYPx) }
                    .widthIn(min = 148.dp, max = 232.dp)
                    .nexoGlassSurface(cornerRadius = 16.dp, elevated = true, shadowElevation = 10.dp)
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(colors.primary.copy(alpha = 0.14f))
                            .padding(horizontal = 7.dp, vertical = 2.dp),
                    ) {
                        Text(
                            text = "Q${selected + 1} / ${nodes.size}",
                            style = MiuixTheme.textStyles.footnote2.copy(
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.SemiBold,
                            ),
                            color = colors.primary,
                        )
                    }
                    Text(
                        text = "松手定位",
                        style = MiuixTheme.textStyles.footnote2.copy(fontSize = 10.5.sp),
                        color = colors.onSurfaceVariantSummary,
                    )
                }
                Text(
                    text = nodes.getOrNull(selected)?.label.orEmpty().ifBlank { "图片或附件消息" },
                    style = MiuixTheme.textStyles.footnote1.copy(fontWeight = FontWeight.Medium),
                    color = colors.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        Box(
            modifier = Modifier
                .width(34.dp)
                .height(196.dp)
                .semantics {
                    contentDescription = "聊天时间轴，长按滑动按问题定位"
                    progressBarRangeInfo = ProgressBarRangeInfo(
                        currentIndex.coerceIn(0, nodes.lastIndex).toFloat(),
                        0f..nodes.lastIndex.toFloat(),
                        (nodes.lastIndex - 1).coerceAtLeast(0),
                    )
                    setProgress { value ->
                        latestSelect(nodes[value.roundToInt().coerceIn(0, nodes.lastIndex)])
                        true
                    }
                }
                .pointerInput(nodes) {
                    fun update(y: Float) {
                        val next = ((y / size.height).coerceIn(0f, 1f) * nodes.lastIndex).roundToInt()
                        if (next != selected) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        selected = next
                    }
                    detectDragGesturesAfterLongPress(
                        onDragStart = {
                            dragging = true
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            update(it.y)
                        },
                        onDrag = { change, _ ->
                            change.consume()
                            update(change.position.y)
                        },
                        onDragEnd = {
                            dragging = false
                            latestSelect(nodes[selected.coerceIn(0, nodes.lastIndex)])
                        },
                        onDragCancel = { dragging = false },
                    )
                },
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val trackW = 4.dp.toPx() + reveal * 16.dp.toPx()
                val trackH = if (dragging || reveal > 0.05f) {
                    size.height * (0.28f + 0.72f * reveal)
                } else {
                    44.dp.toPx().coerceAtMost(size.height * 0.34f)
                }
                val topY = (size.height - trackH) * 0.5f
                val leftX = size.width - trackW - 4.dp.toPx()

                if (reveal <= 0.02f) {
                    // 静默极简侧边微胶囊手柄，不挡阅读视线
                    drawRoundRect(
                        color = colors.onSurfaceVariantSummary.copy(alpha = 0.24f),
                        topLeft = Offset(leftX, topY),
                        size = Size(trackW, trackH),
                        cornerRadius = CornerRadius(trackW / 2f, trackW / 2f),
                    )
                    val dotY = topY + 6.dp.toPx() + ratio * (trackH - 12.dp.toPx())
                    drawCircle(
                        color = colors.primary.copy(alpha = 0.85f),
                        radius = 2.2.dp.toPx(),
                        center = Offset(leftX + trackW / 2f, dotY),
                    )
                } else {
                    // 长按展开精致磨砂刻度胶囊轨道
                    drawRoundRect(
                        color = colors.surface.copy(alpha = 0.88f * reveal),
                        topLeft = Offset(leftX, topY),
                        size = Size(trackW, trackH),
                        cornerRadius = CornerRadius(trackW / 2f, trackW / 2f),
                    )
                    drawRoundRect(
                        color = colors.outline.copy(alpha = 0.24f * reveal),
                        topLeft = Offset(leftX, topY),
                        size = Size(trackW, trackH),
                        cornerRadius = CornerRadius(trackW / 2f, trackW / 2f),
                        style = Stroke(width = 0.8.dp.toPx()),
                    )
                    val innerTop = topY + 12.dp.toPx()
                    val innerSpan = (trackH - 24.dp.toPx()).coerceAtLeast(1f)
                    val centerX = leftX + trackW / 2f
                    val step = maxOf(1, nodes.size / 14)
                    for (idx in nodes.indices step step) {
                        val nodeRatio = if (nodes.size > 1) idx.toFloat() / nodes.lastIndex else 0.5f
                        val ny = innerTop + nodeRatio * innerSpan
                        val dist = abs(idx - selected).toFloat()
                        val proximity = (1f - dist / 2.2f).coerceIn(0f, 1f)
                        drawCircle(
                            color = colors.onSurfaceVariantSummary.copy(alpha = (0.28f + proximity * 0.45f) * reveal),
                            radius = (1.5.dp.toPx() + proximity * 1.2.dp.toPx()),
                            center = Offset(centerX, ny),
                        )
                    }
                    // 高亮焦点圆点
                    val thumbY = innerTop + ratio * innerSpan
                    drawCircle(
                        color = colors.primary.copy(alpha = 0.22f * reveal),
                        radius = 7.dp.toPx(),
                        center = Offset(centerX, thumbY),
                    )
                    drawCircle(
                        color = colors.primary,
                        radius = 3.8.dp.toPx(),
                        center = Offset(centerX, thumbY),
                    )
                }
            }
        }
    }
}
