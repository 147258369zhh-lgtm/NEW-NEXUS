@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)

package io.github.mangi.nexo.ui.markdown

import android.graphics.Paint
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.runtime.DisposableEffect
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckBox
import androidx.compose.material.icons.rounded.CheckBoxOutlineBlank
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Feedback
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Lightbulb
import androidx.compose.material.icons.rounded.Report
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextMotion
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.ceil
import io.github.mangi.nexo.R
import io.github.mangi.nexo.ui.components.StatusSuccess
import io.github.mangi.nexo.ui.components.StatusWarning
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import io.github.mangi.nexo.ui.screens.artwork.NexoWebArtworkActivity
import io.github.mangi.nexo.ui.components.NexoCompactAction
import io.github.mangi.nexo.ui.components.smoothShape
import io.github.mangi.nexo.ui.screens.artwork.NexoWebArtworkStore
import top.yukonga.miuix.kmp.basic.Icon
import io.github.mangi.nexo.ui.components.NexoIconButton as IconButton
import top.yukonga.miuix.kmp.basic.Text
import io.github.mangi.nexo.ui.components.NexoTextButton as TextButton
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 绘制一份已解析的 [MarkdownDocument]。
 *
 * 每个块以源码偏移作为组合 key；未变化的块是同一个实例，组合期直接跳过。传入
 * [reveal] 时文本块接入逐字显现：排版仍然一次完成，帧间推进只让绘制失效。
 */
@Composable
internal fun MarkdownContent(
    document: MarkdownDocument,
    style: MarkdownStyle,
    modifier: Modifier = Modifier,
    reveal: SmoothTextRevealCoordinator? = null,
) {
    val scope = remember(style, reveal) { MarkdownRenderScope(style, reveal) }
    val navigation = remember(document) { FootnoteNavigation() }
    CompositionLocalProvider(LocalFootnoteNavigation provides navigation) {
        MarkdownBlockColumn(blocks = document.blocks, scope = scope, compact = false, modifier = modifier)
    }
}

@Immutable
private class MarkdownRenderScope(
    val style: MarkdownStyle,
    val reveal: SmoothTextRevealCoordinator?,
) {
    fun muted() = MarkdownRenderScope(style.muted(), reveal)
}

/** 嵌套列表的层级只影响 marker 字形，用 CompositionLocal 传递，块组件不必逐层转发。 */
private val LocalListDepth = compositionLocalOf { 0 }

@Composable
private fun MarkdownBlockColumn(
    blocks: List<MarkdownBlock>,
    scope: MarkdownRenderScope,
    compact: Boolean,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    Column(modifier) {
        blocks.forEachIndexed { index, block ->
            key(block.offset) {
                val previous = blocks.getOrNull(index - 1)
                val gap = if (compact) {
                    markdownCompactGap(previous, scope.style.tone)
                } else {
                    markdownBlockGap(previous, block, scope.style.tone)
                }
                if (gap.value > 0f) Spacer(Modifier.height(with(density) { (gap * (scope.style.paragraphGapScale * if (block is MarkdownHeading) scope.style.headingGapScale else 1f)).toDp() }))
                MarkdownBlockView(block, scope)
            }
        }
    }
}

@Composable
private fun MarkdownBlockView(block: MarkdownBlock, scope: MarkdownRenderScope) {
    when (block) {
        is MarkdownFlow -> MarkdownBlockColumn(block.blocks, scope, compact = true)
        is MarkdownMergedTable -> MarkdownMergedTableBlock(block, scope.style)
        is MarkdownParagraph -> MarkdownText(block, scope.style.body, scope)
        is MarkdownHeading -> MarkdownText(
            block = block,
            style = scope.style.heading(block.level),
            scope = scope,
            modifier = Modifier.semantics { heading() },
        )
        is MarkdownCode -> MarkdownCodeBlock(block, scope)
        is MarkdownMath -> MarkdownMathBlock(block, scope)
        is MarkdownImage -> MarkdownImageBlock(block)
        is MarkdownFootnote -> MarkdownFootnoteBlock(block, scope)
        is MarkdownQuote -> MarkdownQuoteBlock(block, scope)
        is MarkdownAlert -> MarkdownAlertBlock(block, scope)
        is MarkdownList -> MarkdownListBlock(block, scope)
        is MarkdownTable -> MarkdownTableBlock(block, scope)
        is MarkdownTableCell -> MarkdownText(block, scope.style.table, scope)
        is MarkdownRule -> Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 4.dp)
                .height(0.5.dp)
                .background(scope.style.dividerColor),
        )
    }
}

@Composable
private fun MarkdownMathBlock(block: MarkdownMath, scope: MarkdownRenderScope) {
    val layout = rememberMathLayout(block.latex, display = true)
    val density = LocalDensity.current
    val body = scope.style.body
    val ink = body.color.takeIf { it != Color.Unspecified } ?: MiuixTheme.colorScheme.onSurface
    Column(Modifier.fillMaxWidth().clip(smoothShape(12.dp)).background(scope.style.codeBackground).padding(10.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("LaTeX", style = MiuixTheme.textStyles.footnote2, modifier = Modifier.weight(1f))
            CopyButton(block.rawSource, scope.style.secondaryColor)
        }
        Box(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
            val revealKey = RevealBlockKey(block.offset)
            val raw = block.rawSource.replace('\r', ' ').replace('\n', ' ')
            if (layout == null || raw.isBlank()) {
                RenderMarkdownText(AnnotatedString(block.rawSource), body, Modifier.padding(6.dp), false, revealKey, scope.reveal)
            } else {
                val pixels = with(density) { body.fontSize.toPx().coerceIn(8f, 96f) }
                val width = ceil(layout.width * pixels).toFloat().coerceAtLeast(1f)
                val height = ceil((layout.height + layout.depth) * pixels).toFloat() + 2f
                val text = remember(raw) { AnnotatedString.Builder().apply { appendInlineContent("block-formula", raw) }.toAnnotatedString() }
                val content = mapOf("block-formula" to InlineTextContent(
                    Placeholder(with(density) { width.toSp() }, with(density) { height.toSp() }, PlaceholderVerticalAlign.AboveBaseline),
                ) { NativeMathCanvas(layout, pixels, ink, Modifier.fillMaxSize()) })
                RenderMarkdownText(text, body.copy(fontSize = 1.sp, lineHeight = 1.sp), Modifier, false, revealKey, scope.reveal, content)
            }
        }
    }
}

@Composable
private fun MarkdownFootnoteBlock(block: MarkdownFootnote, scope: MarkdownRenderScope) {
    val navigation = LocalFootnoteNavigation.current
    val requester = remember(block.label) { BringIntoViewRequester() }
    val actions = rememberCoroutineScope()
    DisposableEffect(navigation, block.label, requester) {
        navigation.definitions[block.label] = requester
        onDispose { if (navigation.definitions[block.label] === requester) navigation.definitions.remove(block.label) }
    }
    Row(Modifier.fillMaxWidth().bringIntoViewRequester(requester).padding(vertical = 2.dp), verticalAlignment = Alignment.Top) {
        Text("[${block.label}]", style = scope.style.body.copy(fontWeight = FontWeight.SemiBold), color = scope.style.markerColor, modifier = Modifier.width(42.dp))
        MarkdownText(block, scope.style.body.copy(fontSize = scope.style.body.fontSize * .92f), scope, Modifier.weight(1f))
        TextButton(text = "↩", onClick = { actions.launch { navigation.references[block.label]?.bringIntoView() } })
    }
}

@Composable
private fun MarkdownText(
    block: MarkdownTextBlock,
    style: TextStyle,
    scope: MarkdownRenderScope,
    modifier: Modifier = Modifier,
    softWrap: Boolean = true,
) {
    val navigation = LocalFootnoteNavigation.current
    val requester = remember(block.offset) { BringIntoViewRequester() }
    val actions = rememberCoroutineScope()
    val annotated = remember(block.text, navigation, requester, scope.style.markerColor) {
        val result = AnnotatedString.Builder(block.text)
        block.text.getStringAnnotations("NEXO_FOOTNOTE", 0, block.text.length).forEach { reference ->
            result.addLink(LinkAnnotation.Clickable("footnote:${reference.item}", TextLinkStyles(SpanStyle(color = scope.style.markerColor)),
                linkInteractionListener = {
                    navigation.references[reference.item] = requester
                    actions.launch { navigation.definitions[reference.item]?.bringIntoView() }
                }), reference.start, reference.end)
        }
        result.toAnnotatedString()
    }
    val targetModifier = modifier.bringIntoViewRequester(requester)
    val formulas = annotated.getStringAnnotations("NEXO_LATEX", 0, annotated.length)
    if (formulas.isEmpty()) {
        RenderMarkdownText(annotated, style, targetModifier, softWrap, block.revealKey, scope.reveal)
        return
    }
    BoxWithConstraints(targetModifier) {
        val density = LocalDensity.current
        val basePixels = with(density) { style.fontSize.toPx().coerceIn(8f, 96f) }
        val maxWidthPx = with(density) { minOf(maxWidth, 400.dp).toPx().coerceAtLeast(1f) }
        val ink = style.color.takeIf { it != Color.Unspecified } ?: MiuixTheme.colorScheme.onSurface
        val lineFont = remember(basePixels) { Paint().apply { textSize = basePixels }.fontMetrics }
        val rich = AnnotatedString.Builder(annotated)
        val contents = mutableMapOf<String, InlineTextContent>()
        formulas.forEach { formula ->
            val layout = key(formula.start, formula.item) { rememberMathLayout(formula.item, display = false) }
                ?: return@forEach
            // Keep the original source and all annotation offsets stable when async layout finishes.
            val left = if (annotated.text.getOrNull(formula.start - 1)?.let { Character.isIdeographic(it.code) } == true) basePixels * .12f else 0f
            val right = if (annotated.text.getOrNull(formula.end)?.let { Character.isIdeographic(it.code) } == true) basePixels * .12f else 0f
            val fitWidth = (maxWidthPx - left - right - 1f).coerceAtLeast(1f)
            val pixels = minOf(basePixels, (fitWidth / layout.width.coerceAtLeast(0.1)).toFloat()).coerceAtLeast(basePixels * 0.8f)
            val drawWidth = ceil(layout.width * pixels + left + right).toFloat().coerceAtLeast(1f)
            val boxWidth = minOf(drawWidth, maxWidthPx)
            val baseline = inlineMathBaseline(layout.height, layout.depth, pixels, lineFont.ascent, lineFont.descent)
            val height = baseline.boxHeightPx
            val id = "formula-${formula.start}"
            rich.addStringAnnotation(NATIVE_INLINE_CONTENT_TAG, id, formula.start, formula.end)
            val spanInk = annotated.spanStyles.lastOrNull {
                it.start <= formula.start && it.end >= formula.end && it.item.color != Color.Unspecified
            }?.item?.color ?: ink
            contents[id] = InlineTextContent(
                Placeholder(with(density) { boxWidth.toSp() }, with(density) { height.toSp() }, PlaceholderVerticalAlign.TextCenter),
            ) {
                if (drawWidth > boxWidth) {
                    Box(Modifier.fillMaxSize().horizontalScroll(rememberScrollState())) {
                        NativeMathCanvas(layout, pixels, spanInk, Modifier.size(with(density) { drawWidth.toDp() }, with(density) { height.toDp() }), left, baseline.drawTopPx)
                    }
                } else NativeMathCanvas(layout, pixels, spanInk, Modifier.fillMaxSize(), left, baseline.drawTopPx)
            }
        }
        RenderMarkdownText(rich.toAnnotatedString(), style.copy(color = ink), Modifier, softWrap, block.revealKey, scope.reveal, contents)
    }
}

// Compose uses this key for appendInlineContent. Tag an existing range so links/styles and copy
// offsets survive replacing its drawing with the formula placeholder.
private val NATIVE_INLINE_CONTENT_TAG = AnnotatedString.Builder().apply { appendInlineContent("math", "x") }
    .toAnnotatedString().getStringAnnotations(0, 1).single().tag

@Composable
private fun RenderMarkdownText(
    text: AnnotatedString,
    style: TextStyle,
    modifier: Modifier,
    softWrap: Boolean,
    key: RevealBlockKey,
    reveal: SmoothTextRevealCoordinator?,
    inline: Map<String, InlineTextContent> = emptyMap(),
) {
    if (reveal == null || text.isEmpty()) {
        if (inline.isEmpty()) Text(text = text, style = style, modifier = modifier, softWrap = softWrap)
        else BasicText(text, modifier, style = style, softWrap = softWrap, inlineContent = inline)
        return
    }
    val revealState = rememberSmoothTextRevealState(key, reveal)
    val animatedStyle = remember(style) { style.copy(textMotion = TextMotion.Animated) }
    if (inline.isEmpty()) Text(text = text, style = animatedStyle, softWrap = softWrap,
        modifier = modifier.smoothTextReveal(revealState),
        onTextLayout = { revealState.onTextLayout(text.text, it) })
    else BasicText(text, modifier.smoothTextReveal(revealState), style = animatedStyle, softWrap = softWrap,
        inlineContent = inline, onTextLayout = { revealState.onTextLayout(text.text, it) })
}

// ── 代码块 ──────────────────────────────────────────────────────────────

@Composable
private fun MarkdownCodeBlock(block: MarkdownCode, scope: MarkdownRenderScope) {
    val context = LocalContext.current
    val actions = rememberCoroutineScope()
    var previewOpening by remember { mutableStateOf(false) }
    val style = scope.style
    val colors = MiuixTheme.colorScheme
    val palette = remember(style, colors) {
        CodeHighlightPalette(
            keyword = colors.primary,
            string = StatusSuccess,
            number = StatusWarning,
            comment = style.secondaryColor.copy(alpha = .78f),
            function = colors.secondary,
            type = colors.primary.copy(alpha = .82f),
        )
    }
    val highlighted = remember(block.text, block.language, palette) {
        highlightCode(block.text.text, block.language, palette)
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(smoothShape(style.codeCornerRadiusDp.dp))
            .background(style.codeBackground),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 14.dp * style.codePaddingScale, end = 4.dp * style.codePaddingScale, top = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = block.language ?: stringResource(R.string.markdown_code_block),
                style = MiuixTheme.textStyles.footnote2,
                color = style.secondaryColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (NexoWebArtworkStore.accepts(block.language, block.text.text)) {
                NexoCompactAction(text = if (previewOpening) "正在打开" else "预览", enabled = !previewOpening, onClick = {
                    actions.launch {
                        previewOpening = true
                        try { NexoWebArtworkActivity.openSource(context, block.text.text, block.language) }
                        catch (failure: Exception) { if (failure is kotlinx.coroutines.CancellationException) throw failure; android.widget.Toast.makeText(context, "作品暂不可预览", android.widget.Toast.LENGTH_SHORT).show() }
                        finally { previewOpening = false }
                    }
                })
            }
            CopyButton(text = block.text.text, tint = style.secondaryColor)
        }
        // 代码不折行，长行横向滚动，保留缩进与对齐。
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .then(if (style.codeWrap) Modifier else Modifier.horizontalScroll(rememberScrollState()))
                .padding(start = 14.dp * style.codePaddingScale, end = 14.dp * style.codePaddingScale, bottom = 12.dp * style.codePaddingScale),
        ) {
            HighlightedCodeText(block, highlighted, style.code, scope)
        }
    }
}

@Composable
private fun HighlightedCodeText(
    block: MarkdownCode,
    text: AnnotatedString,
    style: TextStyle,
    scope: MarkdownRenderScope,
) {
    val reveal = scope.reveal
    if (reveal == null || text.isEmpty()) {
        Text(text = text, style = style, softWrap = scope.style.codeWrap)
        return
    }
    val revealState = rememberSmoothTextRevealState(block.revealKey, reveal)
    val animatedStyle = remember(style) { style.copy(textMotion = TextMotion.Animated) }
    Text(
        text = text,
        style = animatedStyle,
        softWrap = scope.style.codeWrap,
        modifier = Modifier.smoothTextReveal(revealState),
        onTextLayout = { layout -> revealState.onTextLayout(text.text, layout) },
    )
}

@Composable
private fun CopyButton(text: String, tint: Color) {
    @Suppress("DEPRECATION")
    val clipboard = LocalClipboardManager.current
    var copied by remember { mutableStateOf(false) }
    LaunchedEffect(copied) {
        if (copied) {
            delay(1_400)
            copied = false
        }
    }
    IconButton(
        onClick = {
            @Suppress("DEPRECATION")
            clipboard.setText(AnnotatedString(text))
            copied = true
        },
        minWidth = 32.dp,
        minHeight = 32.dp,
    ) {
        Icon(
            imageVector = if (copied) Icons.Rounded.Check else Icons.Rounded.ContentCopy,
            contentDescription = stringResource(if (copied) R.string.copy_copied else R.string.copy_code),
            modifier = Modifier.size(14.dp),
            tint = if (copied) MiuixTheme.colorScheme.primary else tint,
        )
    }
}

// ── 引用与提示 ──────────────────────────────────────────────────────────

@Composable
private fun MarkdownQuoteBlock(block: MarkdownQuote, scope: MarkdownRenderScope) {
    val barColor = scope.style.dividerColor
    val barWidthDp = scope.style.quoteBarWidthDp.dp
    val bgAlpha = scope.style.quoteBgAlpha
    val quoteBg = MiuixTheme.colorScheme.onSurface.copy(alpha = bgAlpha)
    val mutedScope = remember(scope) { scope.muted() }
    MarkdownBlockColumn(
        blocks = block.blocks,
        scope = mutedScope,
        compact = false,
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (bgAlpha > 0.005f) {
                    Modifier
                        .clip(smoothShape(10.dp))
                        .background(quoteBg)
                } else {
                    Modifier
                },
            )
            .drawBehind {
                val width = barWidthDp.toPx()
                drawLine(
                    color = barColor,
                    start = Offset(width / 2, width / 2),
                    end = Offset(width / 2, (size.height - width / 2).coerceAtLeast(width / 2)),
                    strokeWidth = width,
                    cap = StrokeCap.Round,
                )
            }
            .padding(
                start = 14.dp * scope.style.quotePaddingScale,
                top = if (bgAlpha > 0.005f) (6.dp * scope.style.quotePaddingScale) else 0.dp,
                end = if (bgAlpha > 0.005f) (10.dp * scope.style.quotePaddingScale) else 0.dp,
                bottom = if (bgAlpha > 0.005f) (6.dp * scope.style.quotePaddingScale) else 0.dp,
            ),
    )
}

@Composable
private fun MarkdownAlertBlock(block: MarkdownAlert, scope: MarkdownRenderScope) {
    val accent = block.kind.accentColor()
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(smoothShape(12.dp))
            .background(accent.copy(alpha = 0.08f))
            .padding(horizontal = 14.dp, vertical = 12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = block.kind.icon,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
                tint = accent,
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = stringResource(block.kind.label),
                style = MiuixTheme.textStyles.body2.copy(fontWeight = FontWeight.SemiBold),
                color = accent,
            )
        }
        if (block.blocks.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            MarkdownBlockColumn(blocks = block.blocks, scope = scope, compact = false)
        }
    }
}

private val MarkdownAlertKind.icon: ImageVector
    get() = when (this) {
        MarkdownAlertKind.Note -> Icons.Rounded.Info
        MarkdownAlertKind.Tip -> Icons.Rounded.Lightbulb
        MarkdownAlertKind.Important -> Icons.Rounded.Feedback
        MarkdownAlertKind.Warning -> Icons.Rounded.Warning
        MarkdownAlertKind.Caution -> Icons.Rounded.Report
    }

private val MarkdownAlertKind.label: Int
    get() = when (this) {
        MarkdownAlertKind.Note -> R.string.markdown_alert_note
        MarkdownAlertKind.Tip -> R.string.markdown_alert_tip
        MarkdownAlertKind.Important -> R.string.markdown_alert_important
        MarkdownAlertKind.Warning -> R.string.markdown_alert_warning
        MarkdownAlertKind.Caution -> R.string.markdown_alert_caution
    }

@Composable
private fun MarkdownAlertKind.accentColor(): Color = when (this) {
    MarkdownAlertKind.Note -> MiuixTheme.colorScheme.primary
    MarkdownAlertKind.Tip -> StatusSuccess
    MarkdownAlertKind.Important -> AlertImportantColor
    MarkdownAlertKind.Warning -> StatusWarning
    MarkdownAlertKind.Caution -> MiuixTheme.colorScheme.error
}

private val AlertImportantColor = Color(0xFF8B5CF6)

// ── 列表 ────────────────────────────────────────────────────────────────

@Composable
private fun MarkdownListBlock(block: MarkdownList, scope: MarkdownRenderScope) {
    val depth = LocalListDepth.current
    val answer = scope.style.tone == MarkdownTone.Answer
    val baseItemGap = when {
        block.loose -> if (answer) 10.dp else 8.dp
        else -> if (answer) 4.dp else 2.dp
    }
    val itemGap = baseItemGap * scope.style.listItemGapScale
    // 序号按本列表最长的数字预留宽度，各项正文左边缘对齐。
    val markerWidth = if (block.ordered) {
        val digits = (block.items.lastOrNull()?.number ?: 1).toString().length
        (digits * 9 + 8).dp
    } else {
        14.dp
    }
    Column(Modifier.fillMaxWidth()) {
        block.items.forEachIndexed { index, item ->
            key(item.offset) {
                if (index > 0) Spacer(Modifier.height(itemGap))
                Row(Modifier.fillMaxWidth()) {
                    ListMarker(item = item, ordered = block.ordered, depth = depth, width = markerWidth * scope.style.listIndentScale, scope = scope)
                    CompositionLocalProvider(LocalListDepth provides depth + 1) {
                        MarkdownBlockColumn(
                            blocks = item.blocks,
                            scope = scope,
                            compact = !block.loose,
                            modifier = Modifier
                                .weight(1f)
                                .alignByBaseline(),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun RowScope.ListMarker(
    item: MarkdownListItem,
    ordered: Boolean,
    depth: Int,
    width: Dp,
    scope: MarkdownRenderScope,
) {
    val style = scope.style
    val reveal = scope.reveal
    // 在 graphicsLayer 内读取显现进度：块开始显现只让 marker 图层更新，不触发重组。
    val visibility = Modifier.graphicsLayer {
        alpha = if (listMarkerVisible(reveal != null, item.markerRevealKey, reveal?.started?.value)) 1f else 0f
    }
    val markerModifier = visibility
        .padding(end = 8.dp)
        .widthIn(min = width)
    when {
        item.checked != null -> {
            val lineHeight = with(LocalDensity.current) { style.body.lineHeight.toDp() }
            Box(markerModifier.height(lineHeight), contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = if (item.checked) Icons.Rounded.CheckBox else Icons.Rounded.CheckBoxOutlineBlank,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                    tint = if (item.checked) MiuixTheme.colorScheme.primary else style.markerColor,
                )
            }
        }
        ordered -> Text(
            text = "${item.number}.",
            style = style.body,
            color = style.markerColor,
            textAlign = TextAlign.End,
            modifier = markerModifier.alignByBaseline(),
        )
        else -> Text(
            text = BULLETS[depth % BULLETS.size],
            style = style.body,
            color = style.markerColor,
            textAlign = TextAlign.Center,
            modifier = markerModifier.alignByBaseline(),
        )
    }
}

/**
 * 流式正文里 marker 与该项第一段文字同时出现；没有文字的空项在显现期间保持隐藏，
 * 避免先冒出孤立的圆点。
 */
internal fun listMarkerVisible(
    revealActive: Boolean,
    markerKey: RevealBlockKey?,
    started: Set<RevealBlockKey>?,
): Boolean = !revealActive || (markerKey != null && started?.contains(markerKey) == true)

private val BULLETS = listOf("•", "◦", "▪")

// ── 表格 ────────────────────────────────────────────────────────────────

/**
 * 列宽按内容自适应：每列取最宽单元格的自然宽度并限制在合理区间；总宽不足时按比例
 * 撑满可用宽度，超出时整体横向滚动。网格线与表头底色在绘制阶段按测量结果画出。
 */
@Composable
private fun MarkdownTableBlock(block: MarkdownTable, scope: MarkdownRenderScope) {
    val style = scope.style
    val bodyStyles = remember(style, block.alignments) {
        block.alignments.map { align -> style.table.copy(textAlign = align.textAlign) }
    }
    val headerStyles = remember(bodyStyles) {
        bodyStyles.map { it.copy(fontWeight = FontWeight.SemiBold) }
    }
    var grid by remember { mutableStateOf(TableGrid.Empty) }
    val lineColor = style.dividerColor
    val headerColor = style.tableHeaderBackground
    val columns = block.header.size
    val rows = remember(block) { listOf(block.header) + block.rows }

    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val availableWidth = constraints.maxWidth
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
        ) {
            Layout(
                modifier = Modifier
                    .clip(smoothShape(style.tableCornerRadiusDp.dp))
                    .border(width = 0.5.dp, color = lineColor, shape = smoothShape(style.tableCornerRadiusDp.dp))
                    .drawBehind {
                        val current = grid
                        val headerHeight = current.rowHeights.firstOrNull() ?: return@drawBehind
                        drawRect(headerColor, size = Size(size.width, headerHeight.toFloat()))
                        val stroke = 0.5.dp.toPx()
                        var y = 0f
                        current.rowHeights.dropLast(1).forEach { height ->
                            y += height
                            drawLine(lineColor, Offset(0f, y), Offset(size.width, y), stroke)
                        }
                        var x = 0f
                        current.columnWidths.dropLast(1).forEach { width ->
                            x += width
                            drawLine(lineColor, Offset(x, 0f), Offset(x, size.height), stroke)
                        }
                    },
                content = {
                    rows.forEachIndexed { rowIndex, row ->
                        row.forEachIndexed { column, cell ->
                            MarkdownText(
                                block = cell,
                                style = if (rowIndex == 0) headerStyles[column] else bodyStyles[column],
                                scope = scope,
                                // 单元格以固定宽度测量，不需要 fill；fill 会干扰列宽的固有尺寸查询。
                                modifier = Modifier.padding(horizontal = 12.dp * (style.tableDensity * style.tableColumnPaddingScale), vertical = 8.dp * style.tableDensity),
                            )
                        }
                    }
                },
            ) { measurables, _ ->
                val rowCount = measurables.size / columns
                val minWidth = TableMinColumnWidth.roundToPx()
                val maxWidth = TableMaxColumnWidth.roundToPx()
                val widths = IntArray(columns) { column ->
                    (0 until rowCount).maxOf { row ->
                        measurables[row * columns + column].maxIntrinsicWidth(Constraints.Infinity)
                    }.coerceIn(minWidth, maxWidth)
                }
                val natural = widths.sum()
                if (natural in 1 until availableWidth) {
                    val extra = availableWidth - natural
                    var assigned = 0
                    for (column in 0 until columns) {
                        val share = if (column == columns - 1) {
                            extra - assigned
                        } else {
                            (extra.toLong() * widths[column] / natural).toInt()
                        }
                        widths[column] += share
                        assigned += share
                    }
                }
                val placeables = measurables.mapIndexed { index, measurable ->
                    measurable.measure(Constraints.fixedWidth(widths[index % columns]))
                }
                val heights = IntArray(rowCount) { row ->
                    (0 until columns).maxOf { column -> placeables[row * columns + column].height }
                }
                val next = TableGrid(widths.toList(), heights.toList())
                if (next != grid) grid = next
                layout(widths.sum(), heights.sum()) {
                    var y = 0
                    for (row in 0 until rowCount) {
                        var x = 0
                        for (column in 0 until columns) {
                            placeables[row * columns + column].place(x, y)
                            x += widths[column]
                        }
                        y += heights[row]
                    }
                }
            }
        }
    }
}

/** 测量结果供绘制阶段画网格；只在绘制中读取，写入不会引起重组。 */
@Immutable
private data class TableGrid(val columnWidths: List<Int>, val rowHeights: List<Int>) {
    companion object {
        val Empty = TableGrid(emptyList(), emptyList())
    }
}

private val MarkdownColumnAlign.textAlign: TextAlign
    get() = when (this) {
        MarkdownColumnAlign.Start -> TextAlign.Start
        MarkdownColumnAlign.Center -> TextAlign.Center
        MarkdownColumnAlign.End -> TextAlign.End
    }

private val TableMinColumnWidth = 72.dp
private val TableMaxColumnWidth = 260.dp

private class FootnoteNavigation {
    val definitions = mutableMapOf<String, BringIntoViewRequester>()
    val references = mutableMapOf<String, BringIntoViewRequester>()
}
private val LocalFootnoteNavigation = compositionLocalOf { FootnoteNavigation() }

/** Safe HTML table cells are measured natively; no scripts, style sheets or browser are involved. */
@Composable
private fun MarkdownMergedTableBlock(block: MarkdownMergedTable, style: MarkdownStyle) {
    val border = style.dividerColor
    var rectangles by remember(block) { mutableStateOf<List<androidx.compose.ui.geometry.Rect>>(emptyList()) }
    Box(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
        Layout(modifier = Modifier.drawBehind {
            rectangles.forEach { rect -> drawRect(border, rect.topLeft, rect.size, style = androidx.compose.ui.graphics.drawscope.Stroke(.5.dp.toPx())) }
        }, content = {
            block.cells.forEach { cell -> Text(cell.text, Modifier.padding(horizontal = 8.dp * (style.tableDensity * style.tableColumnPaddingScale), vertical = 8.dp * style.tableDensity),
                style = style.table.copy(fontWeight = if (cell.header) FontWeight.SemiBold else FontWeight.Normal)) }
        }) { measurables, _ ->
            val columnWidth = 144.dp.roundToPx()
            val heights = IntArray(block.rows) { (36.dp * style.tableDensity).roundToPx() }
            val placeables = measurables.mapIndexed { index, measurable ->
                measurable.measure(Constraints.fixedWidth(columnWidth * block.cells[index].columnSpan))
            }
            block.cells.forEachIndexed { index, cell ->
                val allocated = (cell.row until cell.row + cell.rowSpan).sumOf { heights[it] }
                if (placeables[index].height > allocated) heights[cell.row + cell.rowSpan - 1] += placeables[index].height - allocated
            }
            val boxes = block.cells.map { cell ->
                val top = heights.take(cell.row).sum()
                androidx.compose.ui.geometry.Rect((cell.column * columnWidth).toFloat(), top.toFloat(), ((cell.column + cell.columnSpan) * columnWidth).toFloat(), (top + heights.sliceArray(cell.row until cell.row + cell.rowSpan).sum()).toFloat())
            }
            if (rectangles != boxes) rectangles = boxes
            layout(columnWidth * block.columns, heights.sum()) {
                placeables.forEachIndexed { index, placeable -> placeable.place(boxes[index].left.toInt(), boxes[index].top.toInt()) }
            }
        }
    }
}

/** Kernel CodePart shares typography without reparsing code as a Markdown fence. */
@Composable
internal fun NexoCodePartContent(code: String, language: String?, modifier: Modifier = Modifier) {
    val style = rememberMarkdownStyle(MarkdownTone.Answer)
    val block = remember(code, language) { MarkdownCode(0, language, AnnotatedString(code)) }
    androidx.compose.foundation.text.selection.SelectionContainer(modifier) {
        MarkdownCodeBlock(block, MarkdownRenderScope(style, null))
    }
}
