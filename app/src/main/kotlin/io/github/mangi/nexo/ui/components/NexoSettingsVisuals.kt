package io.github.mangi.nexo.ui.components

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.mangi.nexo.ui.app.LocalNexoDesignTokens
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

/** Entry-local styling: a retained chat entry must never inherit settings colors during back. */
internal val LocalNexoSettingsVisuals = staticCompositionLocalOf { false }
private val LocalSettingsCard = staticCompositionLocalOf { false }

@Composable
internal fun NexoSettingsTheme(content: @Composable () -> Unit) {
    val base = MiuixTheme.colorScheme
    val text = MiuixTheme.textStyles
    val glass = LocalNexoDesignTokens.current.skin.isGlass
    val light = base.background.luminance() > 0.5f
    val colors = when {
        !light -> base
        glass -> base.copy(
            onBackground = Color(0xFF16181D),
            onBackgroundVariant = Color(0xFF6E7380),
            onSurface = Color(0xFF16181D),
            onSurfaceContainer = Color(0xFF16181D),
            onSurfaceVariantSummary = Color(0xFF6E7380),
            onSurfaceVariantActions = Color(0xFF6E7380),
            outline = Color.White.copy(alpha = 0.65f),
        )
        else -> base.copy(
            background = Color(0xFFECEEF2),
            surface = Color(0xFFECEEF2),
            surfaceContainer = Color.White,
            surfaceContainerHigh = Color(0xFFF9FAFC),
            surfaceContainerHighest = Color(0xFFE3E5EC),
            onBackground = Color(0xFF181A20),
            onBackgroundVariant = Color(0xFF6B6F79),
            onSurface = Color(0xFF181A20),
            onSurfaceContainer = Color(0xFF181A20),
            onSurfaceVariantSummary = Color(0xFF6E727D),
            onSurfaceVariantActions = Color(0xFF6E727D),
            secondaryVariant = Color(0xFFE2E4EC),
            outline = Color(0xFFE1E3EA),
        )
    }
    val styles = text.copy(
            main = text.main.copy(fontSize = 15.sp, lineHeight = 20.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.Medium),
            title1 = text.title1.copy(fontSize = 16.sp, lineHeight = 22.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold),
            title2 = text.title2.copy(fontSize = 15.sp, lineHeight = 20.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.Medium),
            headline1 = text.headline1.copy(fontSize = 15.sp, lineHeight = 20.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.Medium),
            body2 = text.body2.copy(fontSize = 12.5.sp, lineHeight = 17.5.sp),
            subtitle = text.subtitle.copy(fontSize = 13.sp, lineHeight = 18.sp,
                fontWeight = androidx.compose.ui.text.font.FontWeight.Normal),
        )
    CompositionLocalProvider(LocalNexoSettingsVisuals provides true) {
        MiuixTheme(colors = colors, textStyles = styles, content = content)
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
    if (LocalNexoDesignTokens.current.skin.isGlass) {
        return nexoGlassSurface(cornerRadius = 18.dp, shadowElevation = 2.dp)
    }
    val shape = smoothShape(16.dp)
    val light = MiuixTheme.colorScheme.background.luminance() > 0.5f
    return shadow(2.dp, shape, clip = false,
        ambientColor = Color.Black.copy(alpha = if (light) 0.025f else 0.12f),
        spotColor = Color.Black.copy(alpha = if (light) 0.025f else 0.12f))
        .clip(shape)
}

/** Row position is read only by drawing, so dividers do not add a composition per frame. */
@Composable
private fun Modifier.settingsRowDivider(hasIcon: Boolean): Modifier {
    if (!LocalNexoSettingsVisuals.current || !LocalSettingsCard.current) return this
    val hasPreviousRow = remember { mutableStateOf(false) }
    val glass = LocalNexoDesignTokens.current.skin.isGlass
    val dark = MiuixTheme.colorScheme.background.luminance() < 0.5f
    val lineColor = when {
        glass && dark -> Color.White.copy(alpha = 0.08f)
        glass -> Color(0xFF0F172A).copy(alpha = 0.065f)
        dark -> Color.White.copy(alpha = 0.08f)
        else -> Color(0xFF0F172A).copy(alpha = 0.065f)
    }
    return onPlaced { hasPreviousRow.value = it.positionInParent().y > 0.5f }
        .drawBehind {
            if (hasPreviousRow.value) drawLine(
                color = lineColor,
                start = Offset((if (hasIcon) 50.dp else 16.dp).toPx(), 0f),
                end = Offset((size.width - 16.dp.toPx()).coerceAtLeast(0f), 0f),
                strokeWidth = 0.5.dp.toPx(),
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
    val glass = LocalNexoDesignTokens.current.skin.isGlass
    val cardModifier = when {
        settings -> modifier.nexoSettingsCardSurface()
        glass -> modifier.nexoGlassSurface(cornerRadius = 18.dp, shadowElevation = 2.dp)
        else -> modifier
    }
    val cardColors = when {
        glass -> colors.copy(color = Color.Transparent)
        settings -> colors.copy(color = settingsCardColor())
        else -> colors
    }
    val effectiveRadius = when {
        glass -> 18.dp
        settings -> 16.dp
        else -> cornerRadius
    }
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
    val glass = LocalNexoDesignTokens.current.skin.isGlass
    val cardModifier = when {
        settings -> modifier.nexoSettingsCardSurface()
        glass -> modifier.nexoGlassSurface(cornerRadius = 18.dp, shadowElevation = 2.dp)
        else -> modifier
    }
    val cardColors = when {
        glass -> colors.copy(color = Color.Transparent)
        settings -> colors.copy(color = settingsCardColor())
        else -> colors
    }
    val effectiveRadius = when {
        glass -> 18.dp
        settings -> 16.dp
        else -> cornerRadius
    }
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
    val effectiveMargin = when {
        LocalNexoSettingsVisuals.current -> PaddingValues(start = 20.dp, top = 20.dp, end = 20.dp, bottom = 7.dp)
        insideMargin == SmallTitleDefaults.InsideMargin -> PaddingValues(start = 20.dp, top = 16.dp, end = 20.dp, bottom = 6.dp)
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
    ArrowPreference(title = title, modifier = modifier.settingsRowDivider(startAction != null),
        titleColor = titleColor, summary = summary, summaryColor = summaryColor,
        startAction = startAction, endActions = endActions, bottomAction = bottomAction,
        insideMargin = insideMargin, onClick = onClick, holdDownState = holdDownState, enabled = enabled)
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
    SwitchPreference(checked = checked, onCheckedChange = onCheckedChange, title = title,
        modifier = modifier.settingsRowDivider(startAction != null), titleColor = titleColor,
        summary = summary, summaryColor = summaryColor, startAction = startAction,
        endActions = endActions, bottomAction = bottomAction, switchColors = switchColors,
        insideMargin = insideMargin, holdDownState = holdDownState, enabled = enabled)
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
        modifier = modifier.settingsRowDivider(startAction != null),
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
    SliderPreference(
        title = title,
        value = value,
        onValueChange = onValueChange,
        modifier = modifier.settingsRowDivider(false),
        titleColor = titleColor,
        summary = summary,
        summaryColor = summaryColor,
        valueRange = valueRange,
        steps = steps,
        onValueChangeFinished = onValueChangeFinished,
        valueText = valueText,
        sliderColors = sliderColors,
        showKeyPoints = showKeyPoints,
        keyPoints = keyPoints,
        magnetThreshold = magnetThreshold,
        hapticEffect = hapticEffect,
        insideMargin = insideMargin,
        onClick = onClick,
        holdDownState = holdDownState,
        enabled = enabled,
    )
}
