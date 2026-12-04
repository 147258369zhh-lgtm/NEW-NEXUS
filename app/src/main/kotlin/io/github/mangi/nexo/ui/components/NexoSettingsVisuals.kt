package io.github.mangi.nexo.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.sp
import io.github.mangi.nexo.data.model.AppearanceDividerInset
import io.github.mangi.nexo.ui.app.LocalAppearanceSettings
import io.github.mangi.nexo.ui.app.LocalNexoDesignTokens
import kotlin.math.abs
import kotlin.math.roundToInt
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.BasicComponentColors
import top.yukonga.miuix.kmp.basic.BasicComponentDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.CardColors
import top.yukonga.miuix.kmp.basic.CardDefaults
import top.yukonga.miuix.kmp.basic.DropdownArrowEndAction
import top.yukonga.miuix.kmp.basic.DropdownColors
import top.yukonga.miuix.kmp.basic.DropdownDefaults
import top.yukonga.miuix.kmp.basic.DropdownImpl
import top.yukonga.miuix.kmp.basic.DropdownItem
import top.yukonga.miuix.kmp.basic.ListPopupColumn
import top.yukonga.miuix.kmp.basic.PopupPositionProvider
import top.yukonga.miuix.kmp.basic.SliderColors
import top.yukonga.miuix.kmp.basic.SliderDefaults
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.SmallTitleDefaults
import top.yukonga.miuix.kmp.basic.SwitchColors
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.preference.SliderPreference
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.PressFeedbackType
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.unit.dp

/** Entry-local styling: a retained chat entry must never inherit settings colors during back. */
internal val LocalNexoSettingsVisuals = staticCompositionLocalOf { false }
private val LocalSettingsCard = staticCompositionLocalOf { false }

@Composable
internal fun NexoSettingsTheme(content: @Composable () -> Unit) {
    val base = MiuixTheme.colorScheme
    val text = MiuixTheme.textStyles
    val glass = LocalNexoDesignTokens.current.skin.isGlass
    val appearance = LocalAppearanceSettings.current
    val light = base.background.luminance() > 0.5f
    val defaultTint = appearance.canvasTintPreset == io.github.mangi.nexo.data.model.AppearanceCanvasTint.DEFAULT
    val colors = when {
        glass && !light -> base
        glass -> base.copy(
            onBackground = Color(0xFF16181D),
            onBackgroundVariant = Color(0xFF6E7380),
            onSurface = Color(0xFF16181D),
            onSurfaceContainer = Color(0xFF16181D),
            onSurfaceVariantSummary = Color(0xFF6E7380),
            onSurfaceVariantActions = Color(0xFF6E7380),
            outline = Color.White.copy(alpha = 0.65f),
        )
        !light -> base.copy(
            // 保留 AgentAppTheme 根据 canvasTintPreset 与 pureBlackEnabled 计算的画布底色
            background = if (appearance.pureBlackEnabled) Color.Black else if (defaultTint) Color(0xFF0B0C10) else base.background,
            surface = if (appearance.pureBlackEnabled) Color.Black else if (defaultTint) Color(0xFF0B0C10) else base.surface,
            surfaceContainer = if (defaultTint) Color(0xFF1C1C1E) else base.surfaceContainer,
            surfaceContainerHigh = Color(0xFF28282B),
            surfaceContainerHighest = Color(0xFF323236),
            onBackground = Color(0xF2FFFFFF),
            onBackgroundVariant = Color(0x80FFFFFF),
            onSurface = Color(0xF2FFFFFF),
            onSurfaceContainer = Color(0xF2FFFFFF),
            onSurfaceVariantSummary = Color(0x80FFFFFF),
            onSurfaceVariantActions = Color(0x66FFFFFF),
            dividerLine = Color(0x1FFFFFFF),
            outline = Color(0x1FFFFFFF),
        )
        else -> base.copy(
            // 保留 AgentAppTheme 根据 canvasTintPreset 计算的冷暖画布底色
            background = if (defaultTint) Color(0xFFF0F1F2) else base.background,
            surface = if (defaultTint) Color(0xFFF0F1F2) else base.surface,
            surfaceContainer = if (defaultTint) Color.White else base.surfaceContainer,
            surfaceContainerHigh = Color(0xFFF5F6F7),
            surfaceContainerHighest = Color(0xFFE6E8EC),
            onBackground = Color(0xE5000000),
            onBackgroundVariant = Color(0x8C000000),
            onSurface = Color(0xE5000000),
            onSurfaceContainer = Color(0xE5000000),
            onSurfaceVariantSummary = Color(0x8C000000),
            onSurfaceVariantActions = Color(0x66000000),
            secondaryVariant = Color(0xFFE6E8EC),
            dividerLine = Color(0x14000000),
            outline = Color(0x14000000),
        )
    }
    // 完整保留 AgentAppTheme 中已按用户 DIY 缩放的 fontSize、lineHeight、letterSpacing 与 fontWeight
    CompositionLocalProvider(LocalNexoSettingsVisuals provides true) {
        MiuixTheme(colors = colors, textStyles = text, content = content)
    }
}

@Composable
internal fun settingsCardColor(): Color = when {
    LocalNexoDesignTokens.current.skin.isGlass -> Color.Transparent
    MiuixTheme.colorScheme.background.luminance() > 0.5f -> Color.White
    else -> MiuixTheme.colorScheme.surfaceContainer
}

@Composable
internal fun Modifier.nexoSettingsCardSurface(): Modifier {
    val glass = LocalNexoDesignTokens.current.skin.isGlass
    return if (glass) {
        nexoGlassSurface(
            cornerRadius = 22.dp,
            shadowElevation = 2.dp,
        )
    } else {
        this
    }
}

/** Row position is read only by drawing, so dividers do not add a composition per frame. */
@Composable
private fun Modifier.settingsRowDivider(hasIcon: Boolean): Modifier {
    if (!LocalNexoSettingsVisuals.current || !LocalSettingsCard.current) return this
    val appearance = LocalAppearanceSettings.current
    val insetMode = appearance.dividerInsetMode
    if (insetMode == AppearanceDividerInset.HIDDEN) return this
    val dividerScale = appearance.dividerAlphaScale.coerceIn(0f, 1.8f)
    if (dividerScale <= 0.02f) return this
    val thicknessDp = appearance.dividerThicknessDp.coerceIn(0.3f, 1.5f).dp
    val hasPreviousRow = remember { mutableStateOf(false) }
    val glass = LocalNexoDesignTokens.current.skin.isGlass
    val dark = MiuixTheme.colorScheme.background.luminance() < 0.5f
    val baseAlpha = when {
        glass && dark -> 0.08f
        glass -> 0.06f
        dark -> 0.10f
        else -> 0.07f
    }
    val lineColor = (if (dark) Color.White else if (glass) Color(0xFF0F172A) else Color.Black)
        .copy(alpha = (baseAlpha * dividerScale).coerceIn(0f, 0.38f))
    val startInset = when {
        insetMode == AppearanceDividerInset.FULL_BLEED -> 16.dp
        hasIcon -> 54.dp
        else -> 16.dp
    }
    return onPlaced { hasPreviousRow.value = it.positionInParent().y > 0.5f }
        .drawBehind {
            if (hasPreviousRow.value) drawLine(
                color = lineColor,
                start = Offset(startInset.toPx(), 0f),
                end = Offset((size.width - 16.dp.toPx()).coerceAtLeast(0f), 0f),
                strokeWidth = thicknessDp.toPx(),
            )
        }
}

@Composable
internal fun NexoSettingsCard(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = CardDefaults.CornerRadius,
    insideMargin: PaddingValues = CardDefaults.InsideMargin,
    colors: CardColors = CardDefaults.defaultColors(),
    content: @Composable ColumnScope.() -> Unit,
) {
    val settings = LocalNexoSettingsVisuals.current
    val tokens = LocalNexoDesignTokens.current
    val glass = tokens.skin.isGlass
    val baseRadius = if (glass) 22.dp else if (settings) 16.dp else cornerRadius
    val effectiveRadius = baseRadius.scaledNexoCorner(tokens.cornerRadiusScale)
    val cardModifier = modifier.nexoGlassSurface(
        cornerRadius = baseRadius,
        shadowElevation = if (glass) 2.5.dp else 1.5.dp,
    )
    val cardColors = colors.copy(
        color = Color.Transparent,
        contentColor = MiuixTheme.colorScheme.onSurface,
    )
    CompositionLocalProvider(LocalSettingsCard provides settings) {
        Card(cardModifier, effectiveRadius, insideMargin, cardColors, content)
    }
}

@Composable
internal fun NexoSettingsCard(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = CardDefaults.CornerRadius,
    insideMargin: PaddingValues = CardDefaults.InsideMargin,
    colors: CardColors = CardDefaults.defaultColors(),
    pressFeedbackType: PressFeedbackType = PressFeedbackType.None,
    showIndication: Boolean = false,
    holdDownState: Boolean = false,
    onClick: (() -> Unit)? = null,
    onLongPress: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val settings = LocalNexoSettingsVisuals.current
    val tokens = LocalNexoDesignTokens.current
    val glass = tokens.skin.isGlass
    val baseRadius = if (glass) 22.dp else if (settings) 16.dp else cornerRadius
    val effectiveRadius = baseRadius.scaledNexoCorner(tokens.cornerRadiusScale)
    val cardModifier = modifier
        .then(if (onClick != null) Modifier.nexoTactileBounce(pressedScale = 0.978f, label = "settings-card") else Modifier)
        .nexoGlassSurface(
            cornerRadius = baseRadius,
            shadowElevation = if (glass) 2.5.dp else 1.5.dp,
        )
    val cardColors = colors.copy(
        color = Color.Transparent,
        contentColor = MiuixTheme.colorScheme.onSurface,
    )
    CompositionLocalProvider(LocalSettingsCard provides settings) {
        Card(modifier = cardModifier, cornerRadius = effectiveRadius,
            insideMargin = insideMargin, colors = cardColors, pressFeedbackType = pressFeedbackType,
            showIndication = showIndication, holdDownState = holdDownState,
            onClick = onClick, onLongPress = onLongPress, content = content)
    }
}

private val NexoSettingsRowPadding = PaddingValues(horizontal = 16.dp, vertical = 13.dp)

@Composable
internal fun NexoSettingsSmallTitle(
    text: String,
    modifier: Modifier = Modifier,
    textColor: Color = MiuixTheme.colorScheme.onBackgroundVariant,
    insideMargin: PaddingValues = SmallTitleDefaults.InsideMargin,
) {
    val glass = LocalNexoDesignTokens.current.skin.isGlass
    val spacingScale = LocalAppearanceSettings.current.cardSpacingScale.coerceIn(0.6f, 1.5f)
    val effectiveMargin = when {
        LocalNexoSettingsVisuals.current && !glass -> PaddingValues(
            start = 28.dp,
            top = (16f * spacingScale).dp,
            end = 20.dp,
            bottom = (7f * spacingScale).dp,
        )
        LocalNexoSettingsVisuals.current -> PaddingValues(
            start = 26.dp,
            top = (18f * spacingScale).dp,
            end = 20.dp,
            bottom = (7f * spacingScale).dp,
        )
        insideMargin == SmallTitleDefaults.InsideMargin -> PaddingValues(
            start = 24.dp,
            top = (16f * spacingScale).dp,
            end = 20.dp,
            bottom = (6f * spacingScale).dp,
        )
        else -> insideMargin
    }
    SmallTitle(text, modifier, textColor, effectiveMargin)
}

@Composable
internal fun NexoSettingsArrowPreference(
    title: String,
    modifier: Modifier = Modifier,
    titleColor: BasicComponentColors = BasicComponentDefaults.titleColor(),
    summary: String? = null,
    summaryColor: BasicComponentColors = BasicComponentDefaults.summaryColor(),
    startAction: @Composable (() -> Unit)? = null,
    endActions: @Composable RowScope.() -> Unit = {},
    bottomAction: (@Composable () -> Unit)? = null,
    insideMargin: PaddingValues = NexoSettingsRowPadding,
    onClick: (() -> Unit)? = null,
    holdDownState: Boolean = false,
    enabled: Boolean = true,
) {
    val appearance = LocalAppearanceSettings.current
    val resolvedPadding = if (insideMargin == NexoSettingsRowPadding) {
        PaddingValues(horizontal = 16.dp, vertical = appearance.rowVerticalPaddingDp.coerceIn(8f, 20f).dp)
    } else {
        insideMargin
    }
    ArrowPreference(
        title = title,
        modifier = modifier
            .settingsRowDivider(startAction != null)
            .nexoTactileBounce(enabled = enabled && onClick != null, pressedScale = 0.976f, label = "arrow:$title"),
        titleColor = titleColor,
        summary = summary,
        summaryColor = summaryColor,
        startAction = startAction,
        endActions = endActions,
        bottomAction = bottomAction,
        insideMargin = resolvedPadding,
        onClick = onClick,
        holdDownState = holdDownState,
        enabled = enabled,
    )
}

/** Shared surfaces also host callers which do not use a Card composable. */
@Composable
internal fun NexoSettingsCardContent(content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalSettingsCard provides LocalNexoSettingsVisuals.current, content = content)
}

@Composable
internal fun NexoSettingsSwitchPreference(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    title: String,
    modifier: Modifier = Modifier,
    titleColor: BasicComponentColors = BasicComponentDefaults.titleColor(),
    summary: String? = null,
    summaryColor: BasicComponentColors = BasicComponentDefaults.summaryColor(),
    startAction: @Composable (() -> Unit)? = null,
    endActions: @Composable RowScope.() -> Unit = {},
    bottomAction: (@Composable () -> Unit)? = null,
    switchColors: SwitchColors = nexoGlassSwitchColors(),
    insideMargin: PaddingValues = NexoSettingsRowPadding,
    holdDownState: Boolean = false,
    enabled: Boolean = true,
) {
    val appearance = LocalAppearanceSettings.current
    val view = LocalView.current
    val resolvedPadding = if (insideMargin == NexoSettingsRowPadding) {
        PaddingValues(horizontal = 16.dp, vertical = appearance.rowVerticalPaddingDp.coerceIn(8f, 20f).dp)
    } else {
        insideMargin
    }
    SwitchPreference(
        checked = checked,
        onCheckedChange = { next ->
            performNexoHaptic(view, appearance, NexoHapticEvent.SWITCH)
            onCheckedChange(next)
        },
        title = title,
        modifier = modifier
            .settingsRowDivider(startAction != null)
            .nexoTactileBounce(enabled = enabled, pressedScale = 0.978f, label = "switch:$title"),
        titleColor = titleColor,
        summary = summary,
        summaryColor = summaryColor,
        startAction = startAction,
        endActions = endActions,
        bottomAction = bottomAction,
        switchColors = switchColors,
        insideMargin = resolvedPadding,
        holdDownState = holdDownState,
        enabled = enabled,
    )
}

@Composable
internal fun NexoSettingsDropdownPreference(
    items: List<String>,
    selectedIndex: Int,
    title: String,
    modifier: Modifier = Modifier,
    titleColor: BasicComponentColors = BasicComponentDefaults.titleColor(),
    summary: String? = null,
    summaryColor: BasicComponentColors = BasicComponentDefaults.summaryColor(),
    dropdownColors: DropdownColors = nexoGlassDropdownColors(),
    startAction: @Composable (() -> Unit)? = null,
    bottomAction: (@Composable () -> Unit)? = null,
    insideMargin: PaddingValues = NexoSettingsRowPadding,
    maxHeight: Dp? = null,
    enabled: Boolean = true,
    showValue: Boolean = true,
    renderInRootScaffold: Boolean = true,
    onExpandedChange: ((Boolean) -> Unit)? = null,
    onSelectedIndexChange: ((Int) -> Unit)? = null,
) {
    val interactionSource = remember { MutableInteractionSource() }
    var isDropdownExpanded by remember { mutableStateOf(false) }
    var isHoldDown by remember { mutableStateOf(false) }
    val hapticFeedback = LocalHapticFeedback.current
    val currentOnExpandedChange by rememberUpdatedState(onExpandedChange)
    val currentOnSelectedIndexChange by rememberUpdatedState(onSelectedIndexChange)
    val itemsNotEmpty = items.isNotEmpty()
    val actualEnabled = enabled && itemsNotEmpty
    val actionColor = if (actualEnabled) {
        MiuixTheme.colorScheme.onSurfaceVariantActions
    } else {
        MiuixTheme.colorScheme.disabledOnSecondaryVariant
    }
    val setExpanded: (Boolean) -> Unit = { next ->
        if (isDropdownExpanded != next) {
            isDropdownExpanded = next
            currentOnExpandedChange?.invoke(next)
        }
    }
    val hostAvailable = LocalNexoOverlayHostAvailable.current
    val resolvedRenderInRoot = if (LocalNexoInDialogWindow.current) false else renderInRootScaffold

    BasicComponent(
        modifier = modifier
            .settingsRowDivider(startAction != null)
            .nexoPressScale(
                interactionSource = interactionSource,
                enabled = actualEnabled,
                pressedScale = 0.976f,
                label = "dropdown:$title",
            ),
        interactionSource = interactionSource,
        insideMargin = insideMargin,
        title = title,
        titleColor = titleColor,
        summary = summary,
        summaryColor = summaryColor,
        startAction = startAction,
        endActions = {
            if (showValue && itemsNotEmpty) {
                val text = items.getOrNull(selectedIndex)
                if (!text.isNullOrEmpty()) {
                    Text(
                        text = text,
                        modifier = Modifier
                            .padding(end = 8.dp)
                            .align(Alignment.CenterVertically)
                            .weight(1f, fill = false),
                        fontSize = MiuixTheme.textStyles.body2.fontSize,
                        color = actionColor,
                        textAlign = TextAlign.End,
                    )
                }
            }
            DropdownArrowEndAction(actionColor = actionColor)
            if (itemsNotEmpty) {
                Box(modifier = Modifier.align(Alignment.CenterVertically)) {
                    val popupContent: @Composable () -> Unit = {
                        ListPopupColumn {
                            items.forEachIndexed { index, option ->
                                DropdownImpl(
                                    item = DropdownItem(text = option, selected = index == selectedIndex),
                                    optionSize = items.size,
                                    isSelected = index == selectedIndex,
                                    index = index,
                                    dropdownColors = dropdownColors,
                                    onSelectedIndexChange = { picked ->
                                        hapticFeedback.performHapticFeedback(HapticFeedbackType.Confirm)
                                        currentOnSelectedIndexChange?.invoke(picked)
                                        setExpanded(false)
                                    },
                                )
                            }
                        }
                    }
                    if (hostAvailable) {
                        NexoOverlayListPopup(
                            show = isDropdownExpanded,
                            alignment = PopupPositionProvider.Align.End,
                            enableWindowDim = false,
                            onDismissRequest = { setExpanded(false) },
                            onDismissFinished = { isHoldDown = false },
                            maxHeight = maxHeight,
                            renderInRootScaffold = resolvedRenderInRoot,
                            content = popupContent,
                        )
                    } else {
                        NexoWindowListPopup(
                            show = isDropdownExpanded,
                            alignment = PopupPositionProvider.Align.End,
                            enableWindowDim = false,
                            onDismissRequest = { setExpanded(false) },
                            onDismissFinished = { isHoldDown = false },
                            maxHeight = maxHeight,
                            content = popupContent,
                        )
                    }
                }
            }
        },
        bottomAction = bottomAction,
        onClick = {
            if (actualEnabled) {
                val next = !isDropdownExpanded
                setExpanded(next)
                if (next) {
                    isHoldDown = true
                    hapticFeedback.performHapticFeedback(HapticFeedbackType.ContextClick)
                }
            }
        },
        role = Role.DropdownList,
        holdDownState = isHoldDown,
        enabled = actualEnabled,
    )
}

@Suppress("UNUSED_PARAMETER")
@Composable
internal fun NexoSettingsSliderPreference(
    title: String,
    value: Float,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    titleColor: BasicComponentColors = BasicComponentDefaults.titleColor(),
    summary: String? = null,
    summaryColor: BasicComponentColors = BasicComponentDefaults.summaryColor(),
    valueRange: ClosedFloatingPointRange<Float> = 0f..1f,
    steps: Int = 0,
    onValueChangeFinished: (() -> Unit)? = null,
    valueText: String? = null,
    sliderColors: SliderColors = nexoGlassSliderColors(),
    showKeyPoints: Boolean = false,
    keyPoints: List<Float>? = null,
    magnetThreshold: Float = 0.02f,
    hapticEffect: SliderDefaults.SliderHapticEffect = SliderDefaults.SliderHapticEffect.None,
    insideMargin: PaddingValues = NexoSettingsRowPadding,
    onClick: (() -> Unit)? = null,
    holdDownState: Boolean = false,
    enabled: Boolean = true,
) {
    val appearance = LocalAppearanceSettings.current
    val colors = MiuixTheme.colorScheme
    val dark = colors.surface.luminance() < 0.42f
    val view = LocalView.current
    val currentOnValueChange by rememberUpdatedState(onValueChange)
    val currentOnValueChangeFinished by rememberUpdatedState(onValueChangeFinished)
    val minVal = valueRange.start
    val maxVal = valueRange.endInclusive
    val span = (maxVal - minVal).takeIf { it > 0.00001f } ?: 1f
    val coercedValue = value.coerceIn(minVal, maxVal)
    val fraction = ((coercedValue - minVal) / span).coerceIn(0f, 1f)

    var isDragging by remember { mutableStateOf(false) }
    var lastHapticBucket by remember { mutableIntStateOf((fraction * 20f).roundToInt()) }
    val thumbScale by animateFloatAsState(
        targetValue = if (isDragging) 1.15f else 1f,
        label = "slider-thumb-scale",
    )

    val trackHeightDp = appearance.sliderTrackHeightDp.coerceIn(3f, 14f).dp
    val thumbSizeDp = appearance.sliderThumbSizeDp.coerceIn(14f, 26f).dp
    val vPad = (appearance.rowVerticalPaddingDp.coerceIn(8f, 20f) * 0.85f).dp

    fun resolveValueFromFraction(rawFraction: Float): Float {
        val clamped = rawFraction.coerceIn(0f, 1f)
        var candidate = minVal + clamped * span
        if (!keyPoints.isNullOrEmpty()) {
            val magnetSpan = span * magnetThreshold.coerceIn(0.005f, 0.08f)
            val nearest = keyPoints.minByOrNull { abs(it - candidate) }
            if (nearest != null && abs(nearest - candidate) <= magnetSpan) {
                candidate = nearest
            }
        }
        if (steps > 0) {
            val stepCount = steps + 1
            val stepIndex = (((candidate - minVal) / span) * stepCount).roundToInt().coerceIn(0, stepCount)
            candidate = minVal + (stepIndex.toFloat() / stepCount.toFloat()) * span
        }
        return candidate.coerceIn(minVal, maxVal)
    }

    val primary = colors.primary
    val primaryTop = remember(primary) { lerp(primary, Color.White, 0.18f) }
    val inactiveTrackColor = if (dark) Color.White.copy(alpha = 0.14f) else Color(0xFF64748B).copy(alpha = 0.16f)
    val activeTrackAlpha = if (enabled) 1f else 0.42f

    Column(
        modifier = modifier
            .fillMaxWidth()
            .settingsRowDivider(false)
            .padding(horizontal = 16.dp, vertical = vPad)
            .semantics {
                progressBarRangeInfo = ProgressBarRangeInfo(coercedValue, valueRange, steps)
                if (enabled) {
                    setProgress { target ->
                        val next = target.coerceIn(minVal, maxVal)
                        currentOnValueChange(next)
                        currentOnValueChangeFinished?.invoke()
                        true
                    }
                }
            },
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .then(
                    if (onClick != null && enabled) {
                        Modifier.clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = onClick,
                        )
                    } else {
                        Modifier
                    },
                ),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = title,
                    style = MiuixTheme.textStyles.main,
                    color = if (enabled) colors.onSurface else colors.disabledOnSecondaryVariant,
                )
                if (!summary.isNullOrBlank()) {
                    Text(
                        text = summary,
                        style = MiuixTheme.textStyles.footnote1,
                        color = colors.onSurfaceVariantSummary,
                    )
                }
            }
            if (!valueText.isNullOrBlank()) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(primary.copy(alpha = if (dark) 0.16f else 0.10f))
                        .padding(horizontal = 8.dp, vertical = 3.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = valueText,
                        style = MiuixTheme.textStyles.footnote1.copy(
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 12.sp,
                        ),
                        color = if (enabled) primary else colors.disabledOnSecondaryVariant,
                    )
                }
            }
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(maxOf(28.dp, thumbSizeDp + 8.dp))
                .pointerInput(enabled, minVal, maxVal, steps, keyPoints, magnetThreshold) {
                    if (!enabled) return@pointerInput
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        isDragging = true
                        val thumbRadiusPx = (thumbSizeDp.toPx() * 0.5f).coerceAtLeast(1f)
                        val usableWidth = (size.width - thumbRadiusPx * 2f).coerceAtLeast(1f)

                        fun updateAtX(x: Float) {
                            val rawFrac = ((x - thumbRadiusPx) / usableWidth).coerceIn(0f, 1f)
                            val nextVal = resolveValueFromFraction(rawFrac)
                            val nextBucket = (((nextVal - minVal) / span) * 20f).roundToInt()
                            if (nextBucket != lastHapticBucket) {
                                lastHapticBucket = nextBucket
                                performNexoHaptic(view, appearance, NexoHapticEvent.SLIDER_STEP)
                            }
                            currentOnValueChange(nextVal)
                        }

                        updateAtX(down.position.x)
                        try {
                            while (true) {
                                val event = awaitPointerEvent()
                                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                if (!change.pressed) {
                                    change.consume()
                                    break
                                }
                                val dx = abs(change.position.x - down.position.x)
                                val dy = abs(change.position.y - down.position.y)
                                if (dx > 2f || dx >= dy) {
                                    change.consume()
                                    updateAtX(change.position.x)
                                }
                            }
                        } finally {
                            isDragging = false
                            currentOnValueChangeFinished?.invoke()
                        }
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            Canvas(modifier = Modifier.fillMaxWidth().height(maxOf(26.dp, thumbSizeDp + 6.dp))) {
                val trackH = trackHeightDp.toPx().coerceIn(3.dp.toPx(), size.height * 0.65f)
                val thumbR = (thumbSizeDp.toPx() * 0.5f * thumbScale).coerceAtLeast(trackH * 0.6f)
                val baseThumbR = (thumbSizeDp.toPx() * 0.5f).coerceAtLeast(trackH * 0.6f)
                val startX = baseThumbR
                val endX = (size.width - baseThumbR).coerceAtLeast(startX + 1f)
                val usableW = endX - startX
                val cy = size.height * 0.5f
                val activeX = startX + usableW * fraction
                val trackCorner = CornerRadius(trackH * 0.5f)

                // 1. 纤细底轨（Recessed Inactive Track）
                drawRoundRect(
                    color = inactiveTrackColor,
                    topLeft = Offset(startX, cy - trackH * 0.5f),
                    size = Size(usableW, trackH),
                    cornerRadius = trackCorner,
                )

                // 2. 渐变高亮填充轨（Active Gradient Fill Track）
                val activeW = (activeX - startX).coerceAtLeast(trackH * 0.5f)
                if (fraction > 0.002f) {
                    drawRoundRect(
                        brush = Brush.horizontalGradient(
                            colors = listOf(
                                primaryTop.copy(alpha = activeTrackAlpha),
                                primary.copy(alpha = activeTrackAlpha),
                            ),
                            startX = startX,
                            endX = activeX.coerceAtLeast(startX + 1f),
                        ),
                        topLeft = Offset(startX, cy - trackH * 0.5f),
                        size = Size(activeW, trackH),
                        cornerRadius = trackCorner,
                    )
                }

                // 3. 磁吸关键刻度点（KeyPoints）
                if (showKeyPoints && !keyPoints.isNullOrEmpty()) {
                    val dotR = (trackH * 0.24f).coerceIn(1.2.dp.toPx(), 2.6.dp.toPx())
                    keyPoints.forEach { kp ->
                        val kpFrac = ((kp - minVal) / span).coerceIn(0f, 1f)
                        val kpX = startX + usableW * kpFrac
                        val covered = kpFrac <= fraction
                        drawCircle(
                            color = if (covered) Color.White.copy(alpha = 0.78f) else colors.onSurfaceVariantActions.copy(alpha = 0.38f),
                            radius = dotR,
                            center = Offset(kpX, cy),
                        )
                    }
                }

                // 4. 立体悬浮圆滑块（Sculpted Floating Thumb）
                val thumbCenter = Offset(activeX, cy)
                drawCircle(
                    color = Color.Black.copy(alpha = if (dark) 0.36f else 0.14f),
                    radius = thumbR + 1.2.dp.toPx(),
                    center = Offset(thumbCenter.x, thumbCenter.y + 1.dp.toPx()),
                )
                drawCircle(
                    color = Color.White.copy(alpha = if (enabled) 1f else 0.65f),
                    radius = thumbR,
                    center = thumbCenter,
                )
                drawCircle(
                    color = primary.copy(alpha = if (enabled) (if (isDragging) 0.95f else 0.72f) else 0.30f),
                    radius = thumbR,
                    center = thumbCenter,
                    style = Stroke(width = (if (isDragging) 1.8.dp else 1.3.dp).toPx()),
                )
                drawCircle(
                    color = primary.copy(alpha = if (enabled) 0.88f else 0.35f),
                    radius = (thumbR * 0.32f).coerceAtLeast(2.dp.toPx()),
                    center = thumbCenter,
                )
            }
        }
    }
}
