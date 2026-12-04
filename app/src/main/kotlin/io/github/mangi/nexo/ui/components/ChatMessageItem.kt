package io.github.mangi.nexo.ui.components

import kotlinx.coroutines.launch
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.CallSplit
import androidx.compose.material.icons.automirrored.rounded.Notes
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.AddTask
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Compress
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.Lightbulb
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.mangi.nexo.R
import io.github.mangi.nexo.agent.model.AgentFileReferencePromptCodec
import io.github.mangi.nexo.data.model.AppearanceGlassStyle
import io.github.mangi.nexo.ui.app.LocalNexoDesignTokens
import io.github.mangi.nexo.ui.markdown.MarkdownTone
import io.github.mangi.nexo.ui.markdown.StaticMarkdown
import io.github.mangi.nexo.ui.markdown.StreamingMarkdown
import io.github.mangi.nexo.ui.markdown.StreamingMarkdownState
import io.github.mangi.nexo.ui.markdown.THINKING_LINE_HEIGHT_SP
import io.github.mangi.nexo.ui.model.AgentChatMessageUi
import io.github.mangi.nexo.ui.model.AgentMessageUi
import io.github.mangi.nexo.ui.model.RunTraceMessageUi
import io.github.mangi.nexo.ui.model.SuggestionChipsMessageUi
import io.github.mangi.nexo.ui.model.SystemNoticeCode
import io.github.mangi.nexo.ui.model.SystemNoticeMessageUi
import io.github.mangi.nexo.ui.model.ThinkingMessageUi
import io.github.mangi.nexo.ui.model.ToolActivityMessageUi
import io.github.mangi.nexo.ui.model.ToolSummaryMessageUi
import io.github.mangi.nexo.ui.model.UserMessageUi
import io.github.mangi.nexo.ui.voice.SpeechReadAloudButton
import kotlinx.coroutines.delay
import top.yukonga.miuix.kmp.basic.Icon
import io.github.mangi.nexo.ui.components.NexoIconButton as IconButton
import top.yukonga.miuix.kmp.basic.RichTooltip
import top.yukonga.miuix.kmp.basic.Text
import io.github.mangi.nexo.ui.components.NexoTextButton as TextButton
import top.yukonga.miuix.kmp.basic.TooltipAnchorPosition
import top.yukonga.miuix.kmp.basic.TooltipBox
import top.yukonga.miuix.kmp.basic.TooltipDefaults
import top.yukonga.miuix.kmp.basic.rememberTooltipState
import top.yukonga.miuix.kmp.squircle.squircleBorder
import top.yukonga.miuix.kmp.squircle.squircleSurface
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 等待首个文本片段时的轻量反馈。
 */
@Composable
fun AITypingIndicator(modifier: Modifier = Modifier) {
    val animate = rememberIsForegroundAnimationActive()
    val infiniteTransition = if (animate) rememberInfiniteTransition(label = "dots") else null
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        repeat(3) { index ->
            val delay = index * 150
            val alphaState = infiniteTransition?.animateFloat(
                initialValue = 0.3f,
                targetValue = 1f,
                animationSpec = infiniteRepeatable(
                    animation = tween(600, delayMillis = delay, easing = FastOutSlowInEasing),
                    repeatMode = RepeatMode.Reverse
                ),
                label = "alpha_$index"
            )
            Box(
                modifier = Modifier
                    .size(6.dp)
                    // 在绘制图层阶段读取动画值，避免每帧触发 Row/Box 重组
                    .graphicsLayer { alpha = alphaState?.value ?: (0.45f + index * 0.2f) }
                    .background(MiuixTheme.colorScheme.onSurfaceVariantSummary, CircleShape)
            )
        }
    }
}

/**
 * 只有正在执行的状态才持有无限动画。历史思考和工具条目保持静态，避免长会话里
 * 每个已完成节点都持续产生帧时钟与状态更新。
 */
@Composable
internal fun rememberActivePulse(
    active: Boolean,
    label: String,
): Float {
    if (!active || !rememberIsForegroundAnimationActive()) return 1f
    val transition = rememberInfiniteTransition(label = label)
    val alpha by transition.animateFloat(
        initialValue = 0.58f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(820, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "${label}_alpha",
    )
    return alpha
}

@Composable
internal fun ChatMessageItem(
    message: AgentChatMessageUi,
    onSuggestionClick: (String) -> Unit,
    onRunTraceClick: () -> Unit,
    onOpenBrowser: () -> Unit,
    showBrowserShortcut: Boolean,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
    assistantOverlay: Boolean = false,
    retainedStreamingState: StreamingMarkdownState? = null,
    showCopyAction: Boolean = true,
    showMessageActions: Boolean = false,
    messageActionsEnabled: Boolean = true,
    isEditing: Boolean = false,
    onEditMessage: (String) -> Unit = {},
    onDeleteMessage: (String) -> Unit = {},
    onRegenerateMessage: (String) -> Unit = {},
    onForkMessage: ((String) -> Unit)? = null,
    onCreateTaskFromMessage: ((String) -> Unit)? = null,
    onOpenPermissions: (() -> Unit)? = null,
    onStopWaiting: (() -> Unit)? = null,
    onSelectReplyCandidate: (String, Int) -> Unit = { _, _ -> },
    allowMessageChanges: Boolean = true,
    identity: ConversationMessageIdentity? = null,
) {
    val content: @Composable (Modifier) -> Unit = { contentModifier ->
        when (message) {
            is UserMessageUi -> UserMessageBubble(
                message = message,
                assistantOverlay = assistantOverlay,
                actionsEnabled = messageActionsEnabled || !allowMessageChanges,
                allowChanges = allowMessageChanges,
                isEditing = isEditing,
                onEdit = { onEditMessage(message.id) },
                onDelete = { onDeleteMessage(message.id) },
                onFork = onForkMessage?.let { callback -> { callback(message.id) } },
                onCreateTask = onCreateTaskFromMessage?.let { callback -> { callback(message.id) } },
                modifier = contentModifier,
            )
            is AgentMessageUi -> AgentMessageBlock(
                message = message,
                allowSpeech = true,
                assistantOverlay = assistantOverlay,
                retainedStreamingState = retainedStreamingState,
                showCopyAction = showCopyAction,
                showMessageActions = showMessageActions && allowMessageChanges,
                showCharacterIdentity = identity == null,
                previewLines = identity?.previewLines,
                messageActionsEnabled = messageActionsEnabled,
                onDelete = { onDeleteMessage(message.id) },
                onRegenerate = { onRegenerateMessage(message.id) },
                onFork = onForkMessage?.let { callback -> { callback(message.id) } },
                onEdit = { onEditMessage(message.id) },
                onSelectCandidate = { onSelectReplyCandidate(message.id, it) },
                modifier = contentModifier,
            )
            is SystemNoticeMessageUi -> if (message.code == SystemNoticeCode.AccessibilityWaiting) {
                AccessibilityWaitCard(message, onOpenPermissions, onStopWaiting, contentModifier)
            } else if (message.code == SystemNoticeCode.ContextCompaction) {
                ContextCompactionMarker(message = message, modifier = contentModifier)
            } else {
                AgentMessageBlock(
                    message = AgentMessageUi(
                        id = message.id,
                        content = buildString {
                            append(
                                stringResource(
                                    when (message.code) {
                                        SystemNoticeCode.Stopped -> R.string.system_notice_stopped
                                        SystemNoticeCode.EmptyResult -> R.string.system_notice_empty_result
                                        SystemNoticeCode.ContextCompaction -> R.string.context_compaction
                                        SystemNoticeCode.AccessibilityWaiting -> R.string.accessibility_wait_title
                                        SystemNoticeCode.ModelRetry -> R.string.system_notice_model_retry
                                        SystemNoticeCode.RuntimeFailed -> R.string.system_notice_runtime_failed
                                        SystemNoticeCode.Interrupted -> R.string.system_notice_interrupted
                                    },
                                ),
                            )
                            message.detail?.takeIf(String::isNotBlank)?.let { detail ->
                                append("\n\n")
                                append(detail)
                            }
                        },
                        renderMarkdown = false,
                    ),
                    assistantOverlay = false,
                    retainedStreamingState = null,
                    showCopyAction = showCopyAction,
                    showMessageActions = showMessageActions && allowMessageChanges,
                    showCharacterIdentity = identity == null,
                    messageActionsEnabled = messageActionsEnabled,
                    onDelete = { onDeleteMessage(message.id) },
                    onRegenerate = { onRegenerateMessage(message.id) },
                    modifier = contentModifier,
                )
            }
            is ThinkingMessageUi -> ThinkingRow(
                message = message,
                retainedStreamingState = retainedStreamingState,
                modifier = contentModifier,
                compact = compact,
            )
            is RunTraceMessageUi -> RunTraceRow(message = message, onClick = onRunTraceClick, modifier = contentModifier)
            is ToolActivityMessageUi -> ToolActivityInline(
                message = message,
                onOpenBrowser = onOpenBrowser,
                showBrowserShortcut = showBrowserShortcut,
                modifier = contentModifier,
                compact = compact,
            )
            is ToolSummaryMessageUi -> ToolSummaryInline(message = message, modifier = contentModifier, compact = compact)
            is SuggestionChipsMessageUi -> SuggestionChipsRow(message = message, onSuggestionClick = onSuggestionClick, modifier = contentModifier)
        }
    }
    if (identity == null) {
        content(modifier)
    } else {
        Column(modifier = modifier.fillMaxWidth()) {
            ConversationAuthorHeader(identity)
            content(Modifier)
        }
    }
}

// ── 用户消息：轻盈美观气泡 ──────────────────────────────────────────────

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun UserMessageBubble(
    message: UserMessageUi,
    assistantOverlay: Boolean,
    actionsEnabled: Boolean,
    allowChanges: Boolean,
    isEditing: Boolean,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onFork: (() -> Unit)? = null,
    onCreateTask: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    @Suppress("DEPRECATION")
    val clipboardManager = LocalClipboardManager.current
    val tooltipState = rememberTooltipState(isPersistent = true)
    val haptic = LocalHapticFeedback.current
    LaunchedEffect(actionsEnabled) {
        if (!actionsEnabled) tooltipState.dismiss()
    }
    LaunchedEffect(tooltipState) {
        snapshotFlow { tooltipState.isVisible }.collect { visible ->
            if (visible) haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        }
    }
    val visiblePrompt = remember(message.content) {
        AgentFileReferencePromptCodec.parse(message.content)
    }
    val messageBodyStyle = io.github.mangi.nexo.ui.markdown.messageBodyTextStyle()
    val overlayBubbleColor = if (MiuixTheme.colorScheme.background.luminance() < 0.5f) {
        Color(0xFF37393D)
    } else {
        Color(0xFFE5E7EA)
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(
                horizontal = if (assistantOverlay) 16.dp else if (io.github.mangi.nexo.ui.app.LocalNexoPresentationProfile.current.id in setOf("omni", "aurora")) 16.dp else 20.dp,
                vertical = if (assistantOverlay) 4.dp else 8.dp,
            ),
        horizontalAlignment = Alignment.End,
    ) {
        val msgTokens = LocalNexoDesignTokens.current
        val msgGlass = msgTokens.skin.isGlass
        TooltipBox(
            positionProvider = TooltipDefaults.rememberTooltipPositionProvider(
                positioning = TooltipAnchorPosition.Below,
            ),
            tooltip = {
                RichTooltip(
                    colors = if (msgGlass) TooltipDefaults.richTooltipColors(containerColor = Color.Transparent) else TooltipDefaults.richTooltipColors(),
                    insideMargin = if (msgGlass) PaddingValues(0.dp) else PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                ) {
                    val actionContent: @Composable () -> Unit = {
                        FlowRow(modifier = Modifier.widthIn(max = 280.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                            MessageTooltipAction(
                                icon = Icons.Rounded.ContentCopy,
                                label = stringResource(R.string.ui_copy_4edd1d),
                                onClick = {
                                    @Suppress("DEPRECATION")
                                    clipboardManager.setText(invocationReferenceText(message.content, false))
                                    haptic.performHapticFeedback(HapticFeedbackType.Confirm)
                                    tooltipState.dismiss()
                                },
                            )
                            if (allowChanges) {
                                MessageTooltipAction(
                                    icon = Icons.Rounded.Edit,
                                    label = stringResource(R.string.ui_edit_a7f814),
                                    onClick = {
                                        tooltipState.dismiss()
                                        onEdit()
                                    },
                                )
                                MessageTooltipAction(
                                    icon = Icons.Rounded.Delete,
                                    label = stringResource(R.string.ui_delete_3755f5),
                                    onClick = {
                                        tooltipState.dismiss()
                                        onDelete()
                                    },
                                )
                                onFork?.let { fork ->
                                    MessageTooltipAction(icon = Icons.AutoMirrored.Rounded.CallSplit, label = stringResource(R.string.branch_create),
                                        onClick = { tooltipState.dismiss(); fork() })
                                }
                                onCreateTask?.let { create ->
                                    MessageTooltipAction(icon = Icons.Rounded.AddTask, label = stringResource(R.string.chat_create_automation),
                                        onClick = { tooltipState.dismiss(); create() })
                                }
                            }
                        }
                    }
                    if (msgGlass) {
                        NexoGlassPopupSurface(
                            cornerRadius = 16.dp,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                        ) {
                            actionContent()
                        }
                    } else {
                        actionContent()
                    }
                }
            },
            state = tooltipState,
            focusable = true,
            enableUserInput = actionsEnabled,
        ) {
            val tokens = LocalNexoDesignTokens.current
            val p2Style = io.github.mangi.nexo.ui.screens.plugin2.LocalPlugin2UiStyle.current
            val glass = tokens.skin.isGlass
            val clear = glass && tokens.glassStyle == AppearanceGlassStyle.CLEAR
            val dark = MiuixTheme.colorScheme.background.luminance() < 0.5f
            val bubbleShape = remember(isEditing) {
                NexoSmoothShape(
                    topStart = 20.dp,
                    topEnd = 20.dp,
                    bottomEnd = if (isEditing) 20.dp else 7.dp,
                    bottomStart = 20.dp,
                )
            }
            val opacityMul = io.github.mangi.nexo.ui.app.LocalAppearanceSettings.current.normalized().glassOpacityMultiplier
            val borderMul = tokens.borderIntensity
            val scaledBubbleShape = remember(bubbleShape, tokens.cornerRadiusScale, p2Style?.bubbleRadius) {
                val p2Rad = p2Style?.bubbleRadius
                if (p2Rad != null) {
                    smoothShape(p2Rad.dp)
                } else if (kotlin.math.abs(tokens.cornerRadiusScale - 1f) < 0.01f) {
                    bubbleShape
                } else {
                    smoothShape(20.dp.scaledNexoCorner(tokens.cornerRadiusScale))
                }
            }
            val customBubbleBg = io.github.mangi.nexo.ui.screens.plugin2.parsePlugin2Color(
                p2Style?.bubbleUserColor,
                MiuixTheme.colorScheme.primary,
                MiuixTheme.colorScheme.surfaceContainerHigh,
                MiuixTheme.colorScheme.onSurface,
            )
            Column(
                modifier = Modifier
                    .widthIn(max = 320.dp)
                    .then(
                        if (assistantOverlay) {
                            Modifier
                                .clip(smoothShape(14.dp.scaledNexoCorner(tokens.cornerRadiusScale)))
                                .background(overlayBubbleColor)
                        } else if (customBubbleBg != null) {
                            Modifier
                                .clip(scaledBubbleShape)
                                .background(customBubbleBg, scaledBubbleShape)
                        } else if (glass) {
                            val bubbleBrush = if (dark) {
                                androidx.compose.ui.graphics.Brush.linearGradient(
                                    listOf(
                                        Color(0xFF202227).copy(alpha = ((if (clear) 0.40f else 0.64f) * opacityMul).coerceIn(0.08f, 0.94f)),
                                        MiuixTheme.colorScheme.primary.copy(alpha = ((if (clear) 0.16f else 0.22f) * opacityMul).coerceIn(0.06f, 0.45f)),
                                    ),
                                )
                            } else {
                                androidx.compose.ui.graphics.Brush.linearGradient(
                                    listOf(
                                        Color.White.copy(alpha = ((if (clear) 0.54f else 0.76f) * opacityMul).coerceIn(0.10f, 0.96f)),
                                        Color(0xFFF6F6F9).copy(alpha = ((if (clear) 0.40f else 0.66f) * opacityMul).coerceIn(0.08f, 0.94f)),
                                    ),
                                )
                            }
                            val bubbleRim = if (dark) {
                                Color.White.copy(alpha = ((if (clear) 0.22f else 0.14f) * borderMul).coerceIn(0f, 0.7f))
                            } else {
                                Color.White.copy(alpha = ((if (clear) 0.78f else 0.68f) * borderMul).coerceIn(0f, 1f))
                            }
                            Modifier
                                .clip(scaledBubbleShape)
                                .background(bubbleBrush, scaledBubbleShape)
                                .then(if (borderMul > 0.02f) Modifier.border(0.6.dp, bubbleRim, scaledBubbleShape) else Modifier)
                        } else {
                            val classicAlpha = if (opacityMul >= 0.99f) 1f else opacityMul.coerceIn(0.24f, 1f)
                            val classicRim = if (dark) {
                                Color.White.copy(alpha = (0.08f * borderMul).coerceIn(0f, 0.4f))
                            } else {
                                Color(0xFF0F172A).copy(alpha = (0.06f * borderMul).coerceIn(0f, 0.3f))
                            }
                            Modifier
                                .clip(scaledBubbleShape)
                                .background(MiuixTheme.colorScheme.surfaceContainerHigh.copy(alpha = classicAlpha), scaledBubbleShape)
                                .then(if (borderMul > 0.02f) Modifier.border(0.5.dp, classicRim, scaledBubbleShape) else Modifier)
                        }
                    )
                    .then(
                        if (isEditing) {
                            Modifier.border(
                                width = 1.dp,
                                color = MiuixTheme.colorScheme.primary,
                                shape = scaledBubbleShape,
                            )
                        } else {
                            Modifier
                        }
                    )
                    .padding(
                        horizontal = if (assistantOverlay) 12.dp else 16.dp,
                        vertical = if (assistantOverlay) 8.dp else 12.dp,
                    ),
            ) {
                var selectedImagePreview by remember(message.images) { mutableStateOf<String?>(null) }
                if (message.images.isNotEmpty()) {
                    @OptIn(ExperimentalLayoutApi::class)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.padding(bottom = 8.dp)
                    ) {
                        message.images.forEach { dataUrl ->
                            NexoAttachmentContent(
                                source = NexoAttachmentSource(dataUrl, stringResource(R.string.chat_image_attachment),
                                    dataUrl.substringAfter("data:", "image/jpeg").substringBefore(';').takeIf { it.startsWith("image/") } ?: "image/jpeg"),
                                modifier = Modifier.fillMaxWidth(),
                                onOpenImage = { selectedImagePreview = dataUrl },
                            )
                        }
                    }
                }
                selectedImagePreview?.let { uri ->
                    NexoImagePreview(uri, stringResource(R.string.chat_image_attachment), true,
                        onDismiss = { selectedImagePreview = null })
                }
                if (visiblePrompt.references.isNotEmpty()) {
                    SentMediaAttachments(
                        references = visiblePrompt.references,
                        modifier = Modifier.padding(
                            bottom = if (visiblePrompt.request.isNotBlank()) 8.dp else 0.dp
                        ),
                    )
                }
                if (visiblePrompt.request.isNotBlank()) {
                    SelectionContainer {
                        Text(
                            text = invocationReferenceText(visiblePrompt.request, MiuixTheme.colorScheme.background.luminance() < .5f),
                            style = messageBodyStyle,
                            color = MiuixTheme.colorScheme.onSurface,
                        )
                    }
                }
                if (message.isEdited) {
                    Text(
                        text = stringResource(R.string.ui_edited_c36776),
                        style = MiuixTheme.textStyles.body2,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
            }
        }
        val optimizedPrompt = message.sentOptimizedPrompt?.takeIf { !assistantOverlay && it.isNotBlank() }
        if (optimizedPrompt != null) {
            var expanded by remember(message.id, message.content, optimizedPrompt) { mutableStateOf(false) }
            IconButton(
                onClick = { expanded = !expanded },
                minWidth = AnswerActionSize,
                minHeight = AnswerActionSize,
            ) {
                Icon(
                    imageVector = Icons.Rounded.ExpandMore,
                    contentDescription = stringResource(
                        if (expanded) R.string.conversation_optimized_prompt_collapse
                        else R.string.conversation_optimized_prompt_expand,
                    ),
                    modifier = Modifier.size(16.dp).graphicsLayer { rotationZ = if (expanded) 180f else 0f },
                    tint = MiuixTheme.colorScheme.onSurfaceVariantSummary.copy(alpha = 0.75f),
                )
            }
            if (expanded) {
                SelectionContainer(
                    modifier = Modifier.widthIn(max = 320.dp).padding(horizontal = 16.dp, vertical = 4.dp),
                ) {
                    Text(
                        text = optimizedPrompt,
                        style = messageBodyStyle,
                        color = MiuixTheme.colorScheme.onSurface,
                    )
                }
            }
        }
    }
}

@Composable
private fun MessageTooltipAction(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
) {
    Column(
        modifier = Modifier
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Icon(
            imageVector = icon,
            // 下方文字已经命名该操作，图标不再重复朗读。
            contentDescription = null,
            modifier = Modifier.size(16.dp),
            tint = MiuixTheme.colorScheme.onSurface,
        )
        Text(
            text = label,
            style = MiuixTheme.textStyles.body2,
            color = MiuixTheme.colorScheme.onSurface,
        )
    }
}

// ── 上下文压缩：时间线中的轻量胶囊标记 ─────────────────────────────────

/**
 * 压缩不是一轮对话结果，而是上下文维护事件；用居中胶囊标记与助手正文区分，
 * 进行中通过图标脉冲反馈，结束后保留压缩前后的 token 信息。
 */
@Composable
private fun ContextCompactionMarker(
    message: SystemNoticeMessageUi,
    modifier: Modifier = Modifier,
) {
    val pulseAlpha = rememberActivePulse(active = message.running, label = "compaction_pulse")
    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(percent = 50))
                .background(MiuixTheme.colorScheme.surface)
                .border(
                    0.5.dp,
                    MiuixTheme.colorScheme.outline.copy(alpha = 0.5f),
                    RoundedCornerShape(percent = 50),
                )
                .padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = Icons.Rounded.Compress,
                contentDescription = null,
                modifier = Modifier
                    .size(12.dp)
                    .graphicsLayer(alpha = if (message.running) pulseAlpha else 1f),
                tint = if (message.running) {
                    MiuixTheme.colorScheme.primary
                } else {
                    MiuixTheme.colorScheme.onSurfaceVariantSummary
                },
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = message.detail?.takeIf(String::isNotBlank)
                    ?: stringResource(R.string.context_compaction),
                style = MiuixTheme.textStyles.footnote1,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

// ── Agent 结果 ───────────────────────────────────────────────────────

@Composable
private fun AgentMessageBlock(
    message: AgentMessageUi,
    allowSpeech: Boolean = false,
    assistantOverlay: Boolean = false,
    retainedStreamingState: StreamingMarkdownState?,
    showCopyAction: Boolean,
    showMessageActions: Boolean,
    messageActionsEnabled: Boolean,
    onDelete: () -> Unit,
    onRegenerate: () -> Unit,
    onFork: (() -> Unit)? = null,
    onEdit: () -> Unit = {},
    onSelectCandidate: (Int) -> Unit = {},
    showCharacterIdentity: Boolean = true,
    previewLines: Int? = null,
    modifier: Modifier = Modifier,
) {
    @Suppress("DEPRECATION")
    val clipboardManager = LocalClipboardManager.current
    val haptic = LocalHapticFeedback.current
    var copied by remember(message.id) { mutableStateOf(false) }
    val keepStreamingMarkdown = remember(message.id) { message.isStreaming }
    DisposableEffect(retainedStreamingState) {
        retainedStreamingState?.attachContent()
        onDispose { retainedStreamingState?.detachContent() }
    }
    var streamingRevealComplete by remember(message.id) {
        mutableStateOf(!keepStreamingMarkdown)
    }
    // 渲染会话由列表层按 message.id 持有，item 滚出视口被销毁后滑回时复用同一
    // 会话；没有外部持有者时（如嵌套条目）退回组合内 remember，行为与之前一致。
    val streamingState = if (keepStreamingMarkdown) {
        retainedStreamingState ?: remember(message.id) { StreamingMarkdownState() }
    } else {
        null
    }
    val completedDocument = (streamingState ?: retainedStreamingState)
        ?.snapshot?.completedDocumentFor(message.content)
    val revealComplete = streamingRevealComplete && !message.isStreaming &&
        (streamingState == null || completedDocument != null)
    LaunchedEffect(retainedStreamingState, revealComplete, message.content) {
        retainedStreamingState?.revealedContent = message.content.takeIf { revealComplete }
    }
    LaunchedEffect(copied) {
        if (copied) {
            kotlinx.coroutines.delay(1_400)
            copied = false
        }
    }

    val character = LocalRoleplayChat.current.takeIf { showCharacterIdentity && !assistantOverlay }
    var expanded by rememberSaveable(message.id) { mutableStateOf(false) }
    val collapsedPreview = previewLines != null && !expanded && !message.isStreaming
    val artifactContext = androidx.compose.ui.platform.LocalContext.current
    val artifactAccess = remember(artifactContext) { io.github.mangi.nexo.data.repository.NexoArtifactAccess(artifactContext) }
    val artifactActionScope = androidx.compose.runtime.rememberCoroutineScope()
    var imagePreview by remember { mutableStateOf<Triple<String, String, String>?>(null) }
    val isGreeting = character != null && message.id.startsWith(GreetingMessagePrefix)
    val messageTypography = io.github.mangi.nexo.ui.app.LocalAppearanceSettings.current.messageTypography
    val messageBodyStyle = io.github.mangi.nexo.ui.markdown.messageBodyTextStyle()
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(
                horizontal = if (assistantOverlay) 16.dp else 20.dp,
                vertical = 8.dp,
            ),
    ) {
        if (character != null) {
            CharacterReplyHeader(character = character, isGreeting = isGreeting)
        }
        when {
            !messageTypography.renderMarkdown && message.content.isNotBlank() -> {
                SelectionContainer { Text(text = message.content, style = messageBodyStyle,
                    color = MiuixTheme.colorScheme.onSurface) }
            }
            message.contentParts.isNotEmpty() && !message.isStreaming && !collapsedPreview &&
                (streamingState == null || revealComplete) -> {
                SelectionContainer {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    message.contentParts.forEach { part ->
                        NexoContentPartRenderer(
                            part = part,
                            resolveArtifact = NexoArtifactUriResolver { null },
                            onOpenFile = { artifact -> artifactActionScope.launch {
                                runCatching { artifactAccess.launch(artifact.value) }.onFailure {
                                    android.widget.Toast.makeText(artifactContext, "文件暂不可打开", android.widget.Toast.LENGTH_SHORT).show()
                                }
                            } },
                            onOpenImage = { uri, label -> imagePreview = Triple(uri, label, partArtifactId(part).orEmpty()) },
                        )
                    }
                }
                }
            }
            collapsedPreview -> {
                if (previewLines > 0) {
                    SelectionContainer {
                    Text(
                        text = message.content,
                        style = MiuixTheme.textStyles.body1,
                        color = MiuixTheme.colorScheme.onSurface,
                        maxLines = previewLines,
                        overflow = TextOverflow.Ellipsis,
                    )
                    }
                }
            }
            message.content.isBlank() && message.isStreaming -> {
                AITypingIndicator(
                    modifier = Modifier.padding(top = 4.dp)
                )
            }
            streamingState != null && !revealComplete -> {
                StreamingMarkdown(
                    state = streamingState,
                    content = message.content,
                    isStreaming = message.isStreaming,
                    tone = MarkdownTone.Answer,
                    onRevealCompleteChange = { streamingRevealComplete = it },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            message.renderMarkdown && io.github.mangi.nexo.ui.screens.artwork.NexoWebArtworkStore.accepts(null, message.content) -> {
                NexoContentPartRenderer(
                    part = io.github.zhh_lgtm.nexo.kernel.api.MarkdownPart("${message.id}:web", message.content),
                    resolveArtifact = NexoArtifactUriResolver { null },
                )
            }
            message.renderMarkdown -> {
                SelectionContainer {
                    StaticMarkdown(
                        content = message.content,
                        tone = MarkdownTone.Answer,
                        parsed = completedDocument,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
            message.content.isNotBlank() -> {
                SelectionContainer {
                    Text(
                        text = message.content,
                        style = MiuixTheme.textStyles.body1,
                        color = MiuixTheme.colorScheme.onSurface,
                    )
                }
            }
        }

        if (previewLines != null && !message.isStreaming) {
            val summaryActions = LocalMeetingSummaryActions.current
            FlowRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                TextButton(
                    text = stringResource(if (expanded) R.string.conversation_message_collapse else R.string.conversation_message_expand),
                    onClick = { expanded = !expanded },
                    modifier = Modifier.heightIn(min = 38.dp),
                )
                if (summaryActions != null && message.content.isNotBlank()) {
                    NexoCompactAction(
                        text = "存入记事本",
                        icon = androidx.compose.material.icons.Icons.AutoMirrored.Rounded.Notes,
                        onClick = { summaryActions.onSaveToNotebook(message.id, message.content) },
                    )
                    summaryActions.onExtractTask?.let { extract ->
                        NexoCompactAction(
                            text = "提取为自动任务",
                            icon = Icons.Rounded.AddTask,
                            onClick = { extract(message.id, message.content) },
                        )
                    }
                }
            }
        }

        message.searchSuggestionsHtml.forEach { html ->
            SearchSuggestionsView(html = html, modifier = Modifier.padding(top = 8.dp))
        }
        imagePreview?.let { (uri, label, artifactId) ->
            NexoImagePreview(uri = uri, label = label, show = true,
                artifactId = artifactId.takeIf(String::isNotBlank), onDismiss = { imagePreview = null })
        }

        // 回答显现完成后才出现操作行；淡入展开避免贴底滚动时整页突然跳动一行高度。
        AnimatedVisibility(
            visible = showCopyAction &&
                !message.isStreaming &&
                message.content.isNotBlank() &&
                revealComplete,
            enter = fadeIn(tween(160)) + expandVertically(tween(160)),
            exit = fadeOut(tween(120)) + shrinkVertically(tween(120)),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    // 抵消按钮的居中留白，与工作过程标题图标共用左侧中心线。
                    .offset(x = -AnswerActionCenterOffset)
                    .padding(top = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AnswerActionButton(
                    icon = if (copied) Icons.Rounded.Check else Icons.Rounded.ContentCopy,
                    contentDescription = stringResource(
                        if (copied) R.string.copy_copied else R.string.copy_answer,
                    ),
                    onClick = {
                        @Suppress("DEPRECATION")
                        clipboardManager.setText(AnnotatedString(message.content))
                        haptic.performHapticFeedback(HapticFeedbackType.Confirm)
                        copied = true
                    },
                    tint = if (copied) MiuixTheme.colorScheme.primary else null,
                )
                if (allowSpeech) SpeechReadAloudButton(message.id, message.content)
                io.github.mangi.nexo.ui.screens.capability.ConversationPluginMessageButton(message.id, message.content)
                if (showMessageActions) {
                    onFork?.let { fork ->
                        TooltipBox(text = stringResource(R.string.branch_create), enabled = messageActionsEnabled) {
                            AnswerActionButton(icon = Icons.AutoMirrored.Rounded.CallSplit, contentDescription = stringResource(R.string.branch_create),
                                onClick = fork, enabled = messageActionsEnabled)
                        }
                    }
                    if (message.characterEditable) {
                        AnswerActionButton(
                            icon = Icons.Rounded.Edit,
                            contentDescription = stringResource(R.string.chat_edit_character_reply),
                            onClick = onEdit,
                            enabled = messageActionsEnabled,
                        )
                    }
                    TooltipBox(text = stringResource(R.string.ui_regenerate_2e1905), enabled = messageActionsEnabled) {
                        AnswerActionButton(
                            icon = Icons.Rounded.Refresh,
                            contentDescription = stringResource(R.string.ui_regenerate_reply_84a7d9),
                            onClick = onRegenerate,
                            enabled = messageActionsEnabled,
                        )
                    }
                    TooltipBox(text = stringResource(R.string.ui_delete_3755f5), enabled = messageActionsEnabled) {
                        AnswerActionButton(
                            icon = Icons.Rounded.Delete,
                            contentDescription = stringResource(R.string.ui_delete_this_conversation_3f351b),
                            onClick = onDelete,
                            enabled = messageActionsEnabled,
                        )
                    }
                    if (message.characterEditable && message.candidateCount > 1) {
                        Spacer(Modifier.weight(1f))
                        CandidateSwitcher(
                            selected = message.selectedCandidate,
                            count = message.candidateCount,
                            enabled = messageActionsEnabled,
                            onSelect = onSelectCandidate,
                        )
                    }
                }
            }
        }
        if (!message.isStreaming && revealComplete) io.github.mangi.nexo.ui.screens.capability.DshReplyNotes(message.id)
    }
}

/** 开场白消息由开始对话时写入，标识前缀与写入方保持一致。 */
private const val GreetingMessagePrefix = "greeting-"

internal data class MeetingSummaryActions(
    val onSaveToNotebook: (messageId: String, content: String) -> Unit,
    val onExtractTask: ((messageId: String, content: String) -> Unit)? = null,
)

internal val LocalMeetingSummaryActions = staticCompositionLocalOf<MeetingSummaryActions?> { null }

/**
 * 角色回复的署名行：小头像加角色名，开场白额外标注“故事开始”。
 * 正文保持与普通回答同宽，避免为头像缩进后长段落在窄屏上过于拥挤。
 */
@Composable
private fun CharacterReplyHeader(character: RoleplayChatUi, isGreeting: Boolean) {
    Row(
        modifier = Modifier.padding(bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CharacterAvatar(
            name = character.characterName,
            avatarPath = character.avatarPath,
            size = 28.dp,
            shape = CircleShape,
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = character.characterName,
            style = MiuixTheme.textStyles.body2,
            fontWeight = FontWeight.Medium,
            color = MiuixTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false),
        )
        if (isGreeting) {
            Spacer(Modifier.width(8.dp))
            Text(
                text = stringResource(R.string.chat_character_story_start),
                style = MiuixTheme.textStyles.footnote2,
                color = MiuixTheme.colorScheme.primary,
                modifier = Modifier
                    .clip(RoundedCornerShape(percent = 50))
                    .background(MiuixTheme.colorScheme.primary.copy(alpha = 0.1f))
                    .padding(horizontal = 8.dp, vertical = 2.dp),
            )
        }
    }
}

/** 思考卡片与运行记录等全宽描边卡片共用的圆角与描边强度，相邻时轮廓一致。 */
private val ChatCardCorner = 12.dp
private const val ChatCardOutlineAlpha = 0.5f

/** 回答操作按钮的触控尺寸；行整体左移半个尺寸减去图标半宽，使图标落在工作过程图标的中心线上。 */
internal val AnswerActionSize = 36.dp
private val AnswerActionCenterOffset = 11.dp

/** 回答下方的轻量操作：图标显式着色，因此禁用态需要自己换成禁用色，否则看起来仍可点。 */
@Composable
internal fun AnswerActionButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
    tint: Color? = null,
) {
    IconButton(
        onClick = onClick,
        enabled = enabled,
        minWidth = AnswerActionSize,
        minHeight = AnswerActionSize,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            modifier = Modifier.size(16.dp),
            tint = when {
                !enabled -> MiuixTheme.colorScheme.disabledOnSurface
                tint != null -> tint
                else -> MiuixTheme.colorScheme.onSurfaceVariantSummary.copy(alpha = 0.75f)
            },
        )
    }
}

@Composable
private fun CandidateSwitcher(
    selected: Int,
    count: Int,
    enabled: Boolean,
    onSelect: (Int) -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .clip(RoundedCornerShape(percent = 50))
            .background(MiuixTheme.colorScheme.surfaceContainerHigh)
            .padding(horizontal = 2.dp),
    ) {
        AnswerActionButton(
            icon = Icons.Rounded.ChevronLeft,
            contentDescription = stringResource(R.string.chat_previous_candidate),
            onClick = { onSelect(selected - 1) },
            enabled = enabled && selected > 0,
            tint = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        )
        Text(
            text = "${selected + 1}/$count",
            style = MiuixTheme.textStyles.footnote1,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            textAlign = TextAlign.Center,
            modifier = Modifier.widthIn(min = 28.dp),
        )
        AnswerActionButton(
            icon = Icons.Rounded.ChevronRight,
            contentDescription = stringResource(R.string.chat_next_candidate),
            onClick = { onSelect(selected + 1) },
            enabled = enabled && selected < count - 1,
            tint = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        )
    }
}

// ── 思考过程 ─────────────────────────────────────────────────────────

@Composable
internal fun ThinkingRow(
    message: ThinkingMessageUi,
    retainedStreamingState: StreamingMarkdownState?,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
) {
    DisposableEffect(retainedStreamingState) {
        retainedStreamingState?.attachContent()
        onDispose { retainedStreamingState?.detachContent() }
    }
    // null 表示跟随思考生命周期；用户点过之后只认手动选择。
    var manualExpanded by rememberSaveable(message.id) { mutableStateOf<Boolean?>(null) }
    val keepStreamingMarkdown = remember(message.id) { message.isStreaming }
    val streamingState = if (keepStreamingMarkdown) {
        retainedStreamingState ?: remember(message.id) { StreamingMarkdownState() }
    } else {
        null
    }
    val completedDocument = (streamingState ?: retainedStreamingState)
        ?.snapshot?.completedDocumentFor(message.content)
    // 展开态必须在组合期同步推导：若经 LaunchedEffect 晚一帧收起，思考结束的那一帧尾部窗口
    // 已解除而正文仍展开，会以全文高度闪现一帧，再从该高度执行收起动画。
    val expanded = manualExpanded ?: message.isStreaming
    // 自动模式下高度上限覆盖到收起动画结束，退出过程不会先撑开再收拢。
    val tailWindow = manualExpanded == null

    val pulseAlpha = rememberActivePulse(
        active = message.isStreaming,
        label = "thinking_pulse",
    )

    // compact 模式渲染在工作过程时间线内，节点徽章已承担图标，这里只保留文字与展开控制。
    val containerModifier = if (compact) {
        modifier.fillMaxWidth()
    } else {
        modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 4.dp)
            .squircleSurface(
                color = MiuixTheme.colorScheme.surface,
                cornerRadius = ChatCardCorner,
            )
            .squircleBorder(
                width = 0.5.dp,
                color = MiuixTheme.colorScheme.outline.copy(alpha = ChatCardOutlineAlpha),
                cornerRadius = ChatCardCorner,
            )
    }

    Column(modifier = containerModifier) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .clickable {
                    // 尾部窗口下点击视为要看全文，保持展开并放开高度限制。
                    manualExpanded = (tailWindow && expanded) || !expanded
                }
                .then(
                    if (compact) {
                        Modifier.heightIn(min = WorkRowHeight)
                    } else {
                        Modifier.padding(horizontal = 12.dp, vertical = 12.dp)
                    },
                ),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (!compact) {
                Icon(
                    imageVector = Icons.Rounded.Lightbulb,
                    contentDescription = null,
                    modifier = Modifier
                        .size(15.dp)
                        .graphicsLayer(alpha = if (message.isStreaming) pulseAlpha else 1f),
                    tint = if (message.isStreaming) {
                        MiuixTheme.colorScheme.primary
                    } else {
                        MiuixTheme.colorScheme.onSurfaceVariantSummary
                    },
                )
                Spacer(modifier = Modifier.width(8.dp))
            }
            ShimmerText(
                active = message.isStreaming,
                text = if (message.isStreaming) {
                    stringResource(R.string.reasoning_in_progress)
                } else {
                    message.elapsedSeconds?.takeIf { it > 0 }?.let { seconds ->
                        pluralStringResource(
                            R.plurals.reasoning_completed_seconds,
                            seconds,
                            seconds,
                        )
                    } ?: stringResource(R.string.reasoning_completed)
                },
                style = MiuixTheme.textStyles.body2,
                color = if (message.isStreaming) {
                    MiuixTheme.colorScheme.onSurface
                } else {
                    MiuixTheme.colorScheme.onSurfaceVariantSummary
                },
                modifier = Modifier.weight(1f, fill = !compact),
            )
            ExpandChevron(
                expanded = expanded,
                contentDescription = stringResource(
                    if (expanded) R.string.reasoning_collapse else R.string.reasoning_expand,
                ),
                modifier = Modifier.padding(start = 4.dp, end = if (compact) 8.dp else 0.dp),
            )
        }

        AnimatedVisibility(visible = expanded && message.content.isNotBlank()) {
            Column {
                if (!compact) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp)
                            .height(0.5.dp)
                            .background(MiuixTheme.colorScheme.outline.copy(alpha = 0.45f)),
                    )
                }
                val contentModifier = Modifier
                    .fillMaxWidth()
                    .padding(
                        start = if (compact) 0.dp else 12.dp,
                        end = if (compact) 8.dp else 12.dp,
                        top = if (compact) 0.dp else 8.dp,
                        bottom = if (compact) 8.dp else 12.dp,
                    )
                if (streamingState != null &&
                    (message.isStreaming || completedDocument == null || tailWindow)
                ) {
                    ThinkingTailWindow(
                        enabled = tailWindow,
                        modifier = contentModifier,
                    ) {
                        StreamingMarkdown(
                            state = streamingState,
                            content = message.content,
                            isStreaming = message.isStreaming,
                            tone = MarkdownTone.Thinking,
                        )
                    }
                } else {
                    StaticMarkdown(
                        content = message.content,
                        tone = MarkdownTone.Thinking,
                        parsed = completedDocument,
                        modifier = contentModifier,
                    )
                }
            }
        }
    }
}

private fun partArtifactId(part: io.github.zhh_lgtm.nexo.kernel.api.ContentPart): String? = when (part) {
    is io.github.zhh_lgtm.nexo.kernel.api.ImagePart -> part.artifactId.value
    is io.github.zhh_lgtm.nexo.kernel.api.AudioPart -> part.artifactId.value
    is io.github.zhh_lgtm.nexo.kernel.api.VideoPart -> part.artifactId.value
    is io.github.zhh_lgtm.nexo.kernel.api.FilePart -> part.artifactId.value
    else -> null
}

/**
 * 进行中的思考只露出最近几行：内容按底部对齐超出部分向上裁掉，顶部渐隐提示还有更早内容。
 * 高度封顶后增量不再推高工作过程卡片，列表也不必随每次思考快照重新跟底。
 */
@Composable
private fun ThinkingTailWindow(
    enabled: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    if (!enabled) {
        Box(modifier) { content() }
        return
    }
    val maxHeight = with(LocalDensity.current) {
        (THINKING_TAIL_WINDOW_LINES * THINKING_LINE_HEIGHT_SP).sp.toDp()
    }
    Box(
        modifier = modifier
            .heightIn(max = maxHeight)
            .clipToBounds()
            // 离屏合成只覆盖这块有界区域，用于让渐隐遮罩作用在文字 alpha 上。
            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
            .drawWithContent {
                drawContent()
                if (size.height >= maxHeight.toPx() - 1f) {
                    drawRect(
                        brush = Brush.verticalGradient(
                            0f to Color.Transparent,
                            0.35f to Color.Black,
                        ),
                        blendMode = BlendMode.DstIn,
                    )
                }
            },
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .wrapContentHeight(align = Alignment.Bottom, unbounded = true),
        ) {
            content()
        }
    }
}

private const val THINKING_TAIL_WINDOW_LINES = 4

// ── Run trace：轻量入口行 ─────────────────────────────────────────────

@Composable
private fun RunTraceRow(
    message: RunTraceMessageUi,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 4.dp)
            .squircleSurface(color = MiuixTheme.colorScheme.surface, cornerRadius = ChatCardCorner)
            .squircleBorder(
                width = 0.5.dp,
                color = MiuixTheme.colorScheme.outline.copy(alpha = ChatCardOutlineAlpha),
                cornerRadius = ChatCardCorner,
            )
            .clickable(onClick = onClick)
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = Icons.Rounded.Check,
            contentDescription = null,
            modifier = Modifier.size(15.dp),
            tint = MiuixTheme.colorScheme.primary,
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = stringResource(R.string.ui_available_capacity_743337),
            style = MiuixTheme.textStyles.body2,
            color = MiuixTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
        )
        Icon(
            imageVector = Icons.Rounded.ChevronRight,
            contentDescription = null,
            modifier = Modifier.size(14.dp),
            tint = MiuixTheme.colorScheme.onSurfaceVariantSummary.copy(alpha = 0.7f),
        )
    }
}

// ── 工具摘要 ──────────────────────────────────────────────────────────

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ToolSummaryInline(
    message: ToolSummaryMessageUi,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
) {
    FlowRow(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = if (compact) 10.dp else 20.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        message.tools.forEach { tool ->
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(MiuixTheme.colorScheme.surface)
                    .border(
                        0.5.dp,
                        MiuixTheme.colorScheme.outline.copy(alpha = 0.5f),
                        RoundedCornerShape(10.dp),
                    )
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = iconForTool(tool),
                    contentDescription = null,
                    modifier = Modifier.size(12.dp),
                    tint = MiuixTheme.colorScheme.primary
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = toolDisplayName(tool),
                    style = MiuixTheme.textStyles.footnote2,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                )
            }
        }
    }
}

// ── 建议语 ────────────────────────────────────────────────────────────

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SuggestionChipsRow(
    message: SuggestionChipsMessageUi,
    onSuggestionClick: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    FlowRow(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        message.prompts.forEach { prompt ->
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(MiuixTheme.colorScheme.surface)
                    .border(
                        0.5.dp,
                        MiuixTheme.colorScheme.outline.copy(alpha = 0.55f),
                        RoundedCornerShape(10.dp),
                    )
                    .clickable { onSuggestionClick(prompt) }
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Rounded.AutoAwesome,
                    contentDescription = null,
                    modifier = Modifier.size(12.dp),
                    tint = MiuixTheme.colorScheme.primary
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = prompt,
                    style = MiuixTheme.textStyles.footnote1,
                    color = MiuixTheme.colorScheme.onSurface,
                )
            }
        }
    }
}
