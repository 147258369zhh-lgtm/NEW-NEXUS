package io.github.mangi.nexo.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.mangi.nexo.R
import io.github.mangi.nexo.ui.model.AgentContextUsageUi
import io.github.mangi.nexo.ui.model.formatCompactTokenCount
import io.github.mangi.nexo.ui.model.formatContextUsage
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

private val ContextGreenStart = Color(0xFF10B981)
private val ContextGreenVibrant = Color(0xFF22C55E)
private val ContextAmberMid = Color(0xFFF59E0B)
private val ContextOrangeHigh = Color(0xFFF97316)
private val ContextRedCritical = Color(0xFFEF4444)

/**
 * 上下文占用连续色彩映射：
 * 0% 翡翠绿起步 → 45%~70% 暖琥珀 → 70%~88% 珊瑚橙 → 88%~100% 绯红临界。
 */
internal fun contextUsageRingColor(progress: Float): Color {
    val p = progress.coerceIn(0f, 1f)
    return when {
        p <= 0.45f -> lerp(ContextGreenStart, ContextGreenVibrant, (p / 0.45f).coerceIn(0f, 1f))
        p <= 0.70f -> lerp(ContextGreenVibrant, ContextAmberMid, ((p - 0.45f) / 0.25f).coerceIn(0f, 1f))
        p <= 0.88f -> lerp(ContextAmberMid, ContextOrangeHigh, ((p - 0.70f) / 0.18f).coerceIn(0f, 1f))
        else -> lerp(ContextOrangeHigh, ContextRedCritical, ((p - 0.88f) / 0.12f).coerceIn(0f, 1f))
    }
}

private fun contextUsageStatusLabel(progress: Float?): String = when {
    progress == null || progress <= 0.01f -> "充裕 · 初始绿区"
    progress <= 0.45f -> "充裕"
    progress <= 0.72f -> "适中"
    progress <= 0.88f -> "偏高"
    else -> "即将触顶"
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun AgentContextUsageButton(
    usage: AgentContextUsageUi,
    popupAnchorTopPx: Int,
    popupMaxHeight: Dp,
    isCompacting: Boolean = false,
    onCompact: () -> Unit = {},
    onConfigure: () -> Unit = {},
    canCompact: Boolean = false,
    modifier: Modifier = Modifier,
) {
    var showPopup by remember { mutableStateOf(false) }
    val colors = MiuixTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val locale = LocalConfiguration.current.locales[0]
    val noUsage = stringResource(R.string.context_no_previous_usage)
    val noLimit = stringResource(R.string.context_no_model_limit)
    val summary = remember(usage, locale, noUsage, noLimit) {
        formatContextUsage(usage, noUsage, noLimit, locale)
    }

    val rawProgress = usage.progress ?: 0f
    val animatedProgress by animateFloatAsState(
        targetValue = rawProgress.coerceIn(0f, 1f),
        animationSpec = spring(dampingRatio = 0.66f, stiffness = 240f),
        label = "context-ring-progress",
    )
    val ringColor by animateColorAsState(
        targetValue = contextUsageRingColor(rawProgress),
        animationSpec = tween(durationMillis = 280),
        label = "context-ring-color",
    )
    val startColor = contextUsageRingColor((rawProgress * 0.45f).coerceIn(0f, 1f))
    val description = stringResource(R.string.context_usage_description, summary.replace('\n', ' '))

    Box(modifier.padding(horizontal = 2.dp)) {
        Box(
            modifier = Modifier
                .size(36.dp)
                .nexoPressScale(interaction, enabled = true, pressedScale = 0.86f, label = "context-usage")
                .nexoEmbeddedIconSurface(18.dp, accent = ringColor, selected = showPopup, pressed = pressed)
                .semantics { contentDescription = description }
                .combinedClickable(
                    interactionSource = interaction,
                    indication = null,
                    role = Role.Button,
                    onClick = { showPopup = true },
                    onLongClick = onConfigure,
                ),
            contentAlignment = Alignment.Center,
        ) {
            ContextGradientRingCanvas(
                progress = animatedProgress,
                hasMeasuredTokens = usage.progress != null && (usage.contextTokens ?: 0) > 0,
                startColor = startColor,
                endColor = ringColor,
                trackColor = colors.onSurface.copy(alpha = 0.16f),
                isCompacting = isCompacting,
                ringSize = 24.dp,
                strokeWidth = 2.45.dp,
            )
        }

        ComposerPopup(
            show = showPopup,
            anchorTopPx = popupAnchorTopPx,
            maxHeight = popupMaxHeight,
            onDismiss = { showPopup = false },
            opaqueSurface = false,
        ) {
            Column(
                modifier = Modifier
                    .width(ChatInputPopupWidth)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 9.dp, vertical = 9.dp),
                verticalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 5.dp, end = 3.dp, top = 1.dp, bottom = 1.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(R.string.context_compaction),
                        style = MiuixTheme.textStyles.body2.copy(fontWeight = FontWeight.SemiBold),
                        color = colors.onSurface,
                        modifier = Modifier.weight(1f),
                    )
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(ringColor.copy(alpha = 0.14f))
                            .padding(horizontal = 8.dp, vertical = 2.5.dp),
                    ) {
                        Text(
                            text = contextUsageStatusLabel(usage.progress),
                            style = MiuixTheme.textStyles.footnote2.copy(
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                            ),
                            color = ringColor,
                        )
                    }
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .nexoControlSurface(
                            cornerRadius = 15.dp,
                            accent = ringColor,
                            elevated = false,
                            selected = true,
                            shadowElevation = 0.dp,
                        )
                        .padding(horizontal = 12.dp, vertical = 11.dp),
                    verticalArrangement = Arrangement.spacedBy(9.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(11.dp),
                    ) {
                        Box(
                            modifier = Modifier.size(46.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            ContextGradientRingCanvas(
                                progress = animatedProgress,
                                hasMeasuredTokens = usage.progress != null && (usage.contextTokens ?: 0) > 0,
                                startColor = startColor,
                                endColor = ringColor,
                                trackColor = colors.onSurface.copy(alpha = 0.12f),
                                isCompacting = isCompacting,
                                ringSize = 44.dp,
                                strokeWidth = 3.8.dp,
                                showCenterDot = false,
                            )
                            Text(
                                text = if (usage.progress != null) {
                                    "${(rawProgress * 100f).roundToInt()}%"
                                } else {
                                    "0%"
                                },
                                style = MiuixTheme.textStyles.footnote2.copy(
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                ),
                                color = ringColor,
                            )
                        }

                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            Text(
                                text = if (usage.contextTokens != null && usage.contextWindow != null && usage.contextWindow > 0) {
                                    "${formatCompactTokenCount(usage.contextTokens, locale)} / ${formatCompactTokenCount(usage.contextWindow, locale)}"
                                } else if (usage.contextWindow != null && usage.contextWindow > 0) {
                                    "上限 ${formatCompactTokenCount(usage.contextWindow, locale)}"
                                } else {
                                    summary
                                },
                                style = MiuixTheme.textStyles.body2.copy(fontWeight = FontWeight.SemiBold),
                                color = colors.onSurface,
                                maxLines = 1,
                            )
                            Text(
                                text = when {
                                    usage.contextWindow == null -> summary
                                    usage.contextTokens == null -> stringResource(R.string.context_usage_after_response)
                                    else -> stringResource(R.string.context_usage_previous_response, summary)
                                },
                                style = MiuixTheme.textStyles.footnote2.copy(fontSize = 11.5.sp),
                                color = colors.onSurfaceVariantSummary,
                                maxLines = 2,
                            )
                        }
                    }

                    // 连续绿→黄→橙→红渐变比例尺条
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(CircleShape)
                            .background(colors.onSurface.copy(alpha = 0.10f)),
                    ) {
                        val barFraction = if (usage.progress != null) animatedProgress.coerceIn(0.06f, 1f) else 0.08f
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(barFraction)
                                .height(6.dp)
                                .clip(CircleShape)
                                .background(
                                    Brush.horizontalGradient(
                                        listOf(ContextGreenStart, ringColor),
                                    ),
                                ),
                        )
                    }
                }

                if (canCompact && !isCompacting) {
                    AttachmentPopupOption(
                        title = stringResource(R.string.context_compact_action),
                        icon = ConversationActionIcons.CompactContext,
                        accent = ringColor,
                    ) {
                        showPopup = false
                        onCompact()
                    }
                }
                AttachmentPopupOption(
                    title = "上下文预算设置",
                    icon = Icons.Rounded.Tune,
                    accent = colors.primary,
                    hasChildren = true,
                ) {
                    showPopup = false
                    onConfigure()
                }
            }
        }
    }
}

@Composable
private fun ContextGradientRingCanvas(
    progress: Float,
    hasMeasuredTokens: Boolean,
    startColor: Color,
    endColor: Color,
    trackColor: Color,
    isCompacting: Boolean,
    ringSize: Dp,
    strokeWidth: Dp,
    showCenterDot: Boolean = true,
) {
    val spinAngle = if (isCompacting) {
        val transition = rememberInfiniteTransition(label = "context-compact-spin")
        val angle by transition.animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1050, easing = LinearEasing),
                repeatMode = RepeatMode.Restart,
            ),
            label = "compact-angle",
        )
        angle
    } else {
        0f
    }

    val criticalPulse = if (!isCompacting && progress >= 0.88f) {
        val transition = rememberInfiniteTransition(label = "context-critical-pulse")
        val alpha by transition.animateFloat(
            initialValue = 0.14f,
            targetValue = 0.36f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 900),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "critical-alpha",
        )
        alpha
    } else {
        0f
    }

    Canvas(modifier = Modifier.size(ringSize)) {
        val sw = strokeWidth.toPx()
        val diameter = (size.minDimension - sw * 1.35f).coerceAtLeast(2f)
        val radius = diameter * 0.5f
        val topLeft = Offset((size.width - diameter) * 0.5f, (size.height - diameter) * 0.5f)
        val arcSize = Size(diameter, diameter)

        if (criticalPulse > 0f) {
            drawCircle(
                color = endColor.copy(alpha = criticalPulse),
                radius = radius + sw * 0.9f,
                center = center,
            )
        }

        // 底轨圆环
        drawArc(
            color = trackColor,
            startAngle = 0f,
            sweepAngle = 360f,
            useCenter = false,
            topLeft = topLeft,
            size = arcSize,
            style = Stroke(width = sw, cap = StrokeCap.Round),
        )

        if (isCompacting) {
            drawArc(
                brush = Brush.linearGradient(listOf(ContextGreenStart, endColor)),
                startAngle = -90f + spinAngle,
                sweepAngle = 118f,
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = Stroke(width = sw, cap = StrokeCap.Round),
            )
        } else {
            // 新会话 0% 时保留 24° 翠绿起始弧，直观呈现「绿区起点」；随用量增长顺时针扫满至红区
            val sweep = if (!hasMeasuredTokens) {
                24f
            } else {
                (progress * 360f).coerceIn(18f, 360f)
            }
            val arcBrush = Brush.linearGradient(
                colors = listOf(startColor, endColor),
                start = Offset(topLeft.x, topLeft.y),
                end = Offset(topLeft.x + diameter, topLeft.y + diameter),
            )
            drawArc(
                brush = arcBrush,
                startAngle = -90f,
                sweepAngle = sweep,
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = Stroke(width = sw, cap = StrokeCap.Round),
            )
            // 弧线前端高光珠点
            val endRad = ((-90f + sweep) * PI / 180.0)
            val tip = Offset(
                x = center.x + (cos(endRad) * radius).toFloat(),
                y = center.y + (sin(endRad) * radius).toFloat(),
            )
            drawCircle(
                color = Color.White.copy(alpha = 0.85f),
                radius = (sw * 0.28f).coerceAtLeast(0.8f),
                center = tip,
            )
        }

        if (showCenterDot) {
            drawCircle(
                color = endColor.copy(alpha = 0.22f),
                radius = (radius * 0.36f).coerceAtLeast(2f),
                center = center,
            )
            drawCircle(
                color = endColor,
                radius = (radius * 0.20f).coerceAtLeast(1.4f),
                center = center,
            )
        }
    }
}
