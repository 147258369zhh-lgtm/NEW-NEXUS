package io.github.mangi.nexo.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Indication
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.captionBar
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.KeyboardActionHandler
import androidx.compose.foundation.text.input.OutputTransformation
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.mangi.nexo.data.model.AppearanceGlassStyle
import io.github.mangi.nexo.ui.app.LocalAppearanceSettings
import io.github.mangi.nexo.ui.app.LocalNexoDesignTokens
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonColors
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.DropdownColors
import top.yukonga.miuix.kmp.basic.DropdownDefaults
import top.yukonga.miuix.kmp.basic.IconButtonDefaults
import top.yukonga.miuix.kmp.basic.InputField
import top.yukonga.miuix.kmp.basic.ListPopupDefaults
import top.yukonga.miuix.kmp.basic.PopupPositionProvider
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TextButtonColors
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.basic.TextFieldColors
import top.yukonga.miuix.kmp.basic.TextFieldDefaults
import top.yukonga.miuix.kmp.layout.DialogDefaults
import top.yukonga.miuix.kmp.overlay.OverlayDialog
import top.yukonga.miuix.kmp.overlay.OverlayListPopup
import top.yukonga.miuix.kmp.theme.Colors
import top.yukonga.miuix.kmp.theme.LocalDismissState
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.TextStyles
import top.yukonga.miuix.kmp.utils.MiuixPopupUtils.Companion.DialogLayout
import top.yukonga.miuix.kmp.window.WindowBottomSheet
import top.yukonga.miuix.kmp.window.WindowDialog
import top.yukonga.miuix.kmp.window.WindowListPopup
import top.yukonga.miuix.kmp.layout.BottomSheetDefaults as MiuixBottomSheetDefaults
import kotlin.math.roundToInt

/**
 * 全软件统一弹窗、菜单与底部抽屉配色：
 * 在玻璃皮肤下降低不透明遮罩并减轻背景暗角，让背后实时模糊与景深色彩真正透出。
 */
@Composable
internal fun nexoOverlayColorScheme(): Colors {
    val base = MiuixTheme.colorScheme
    val tokens = LocalNexoDesignTokens.current
    val appearance = LocalAppearanceSettings.current
    val dark = base.surface.luminance() < 0.42f
    val dialogOp = appearance.dialogOpacityMultiplier.coerceIn(0.45f, 1.45f)
    val dimAlpha = appearance.dialogDimAmount.coerceIn(0.08f, 0.75f)
    val dimming = Color.Black.copy(alpha = if (dark) (dimAlpha * 1.25f).coerceIn(0.10f, 0.85f) else dimAlpha)
    if (!tokens.skin.isGlass) {
        val classicSurface = if (dark) Color(0xFF1E2028) else Color.White
        val classicAlpha = if (dialogOp >= 0.99f) 1f else dialogOp.coerceIn(0.45f, 1f)
        return base.copy(
            background = classicSurface.copy(alpha = classicAlpha),
            surface = classicSurface.copy(alpha = classicAlpha),
            surfaceContainer = classicSurface.copy(alpha = classicAlpha),
            surfaceContainerHigh = (if (dark) Color(0xFF282B36) else Color(0xFFF3F4F8)).copy(alpha = classicAlpha),
            secondaryContainer = (if (dark) Color(0xFF2B2F3C) else Color(0xFFE7EAF2)).copy(alpha = classicAlpha),
            windowDimming = dimming,
        )
    }
    val clear = tokens.glassStyle == AppearanceGlassStyle.CLEAR
    val container = if (dark) {
        Color(0xFF151A28).copy(alpha = ((if (clear) 0.64f else 0.84f) * dialogOp).coerceIn(0.24f, 0.96f))
    } else {
        Color(0xFFF8FAFF).copy(alpha = ((if (clear) 0.72f else 0.88f) * dialogOp).coerceIn(0.28f, 0.98f))
    }
    val containerHigh = if (dark) {
        Color(0xFF20273A).copy(alpha = ((if (clear) 0.72f else 0.88f) * dialogOp).coerceIn(0.30f, 0.98f))
    } else {
        Color(0xFFEEF3FC).copy(alpha = ((if (clear) 0.78f else 0.92f) * dialogOp).coerceIn(0.34f, 0.98f))
    }
    return base.copy(
        background = container,
        surface = container,
        surfaceContainer = container,
        surfaceContainerHigh = containerHigh,
        secondaryContainer = if (dark) Color(0xFF242B3E).copy(alpha = ((if (clear) 0.68f else 0.84f) * dialogOp).coerceIn(0.28f, 0.96f)) else Color(0xFFE3E9F6).copy(alpha = ((if (clear) 0.74f else 0.88f) * dialogOp).coerceIn(0.32f, 0.98f)),
        dividerLine = if (dark) Color.White.copy(alpha = 0.14f) else Color(0xFF94A3B8).copy(alpha = 0.18f),
        outline = if (dark) Color.White.copy(alpha = 0.18f) else Color(0xFF94A3B8).copy(alpha = 0.22f),
        windowDimming = dimming,
    )
}

/**
 * 玻璃菜单与下拉选项配色：透明选项底色（透出下方实时磨砂背景）搭配主题强调选中光晕。
 */
@Composable
internal fun nexoGlassDropdownColors(): DropdownColors {
    val colors = MiuixTheme.colorScheme
    val tokens = LocalNexoDesignTokens.current
    if (!tokens.skin.isGlass) return DropdownDefaults.dropdownColors()
    val dark = colors.surface.luminance() < 0.42f
    val clear = tokens.glassStyle == AppearanceGlassStyle.CLEAR
    return DropdownDefaults.dropdownColors(
        contentColor = colors.onSurface,
        summaryColor = colors.onSurfaceVariantSummary,
        containerColor = Color.Transparent,
        selectedContentColor = colors.primary,
        selectedSummaryColor = colors.primary.copy(alpha = 0.86f),
        selectedContainerColor = colors.primary.copy(
            alpha = if (dark) (if (clear) 0.22f else 0.18f) else (if (clear) 0.13f else 0.10f),
        ),
        selectedIndicatorColor = colors.primary,
    )
}

/**
 * 全软件统一浮层排版尺度：收紧弹窗/菜单标题与正文的字号字重比例，消除臃肿感。
 */
@Composable
internal fun nexoOverlayTextStyles(): TextStyles {
    val base = MiuixTheme.textStyles
    return base.copy(
        title3 = base.title3.copy(fontSize = 18.sp, lineHeight = 23.sp, fontWeight = FontWeight.SemiBold),
        title4 = base.title4.copy(fontSize = 17.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold),
        headline1 = base.headline1.copy(fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium),
        headline2 = base.headline2.copy(fontSize = 14.sp, lineHeight = 19.sp, fontWeight = FontWeight.Medium),
        main = base.main.copy(fontSize = 15.sp, lineHeight = 21.sp),
        body1 = base.body1.copy(fontSize = 14.5.sp, lineHeight = 20.sp),
        body2 = base.body2.copy(fontSize = 13.5.sp, lineHeight = 19.sp),
        subtitle = base.subtitle.copy(fontSize = 13.sp, lineHeight = 18.sp),
        button = base.button.copy(fontSize = 14.5.sp, lineHeight = 19.sp, fontWeight = FontWeight.Medium),
    )
}

/**
 * 全软件统一标准文本按钮原语：
 * 自动识别常规、主题强调（Primary）与破坏性操作（Error），
 * 注入双层光学边界、顶部镜面高光、物理弹簧缩放与微震手感。
 */
@Composable
internal fun NexoTextButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    cornerRadius: Dp = 16.dp,
    minWidth: Dp = ButtonDefaults.MinWidth,
    minHeight: Dp = ButtonDefaults.MinHeight,
    colors: TextButtonColors = ButtonDefaults.textButtonColors(),
    insideMargin: PaddingValues = ButtonDefaults.InsideMargin,
    textStyle: TextStyle? = null,
    interactionSource: MutableInteractionSource? = null,
    indication: Indication? = null,
) {
    val scheme = MiuixTheme.colorScheme
    val tokens = LocalNexoDesignTokens.current
    val appearance = LocalAppearanceSettings.current
    val effectiveRadius = (cornerRadius.value * appearance.buttonCornerScale.coerceIn(0.4f, 1.6f)).dp
    val effectiveMinHeight = (minHeight.value * appearance.buttonHeightScale.coerceIn(0.82f, 1.22f)).dp
    val glass = tokens.skin.isGlass
    val clear = glass && tokens.glassStyle == AppearanceGlassStyle.CLEAR
    val interaction = interactionSource ?: remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val isAccentFill = colors.color == scheme.primary || colors.color == scheme.error
    val surfaceMod = if (isAccentFill) {
        Modifier.nexoAccentButtonSurface(
            accent = colors.color,
            cornerRadius = effectiveRadius,
            enabled = enabled,
            pressed = pressed,
        )
    } else {
        Modifier.nexoControlSurface(
            cornerRadius = effectiveRadius,
            accent = scheme.primary,
            elevated = glass,
            pressed = pressed && enabled,
            shadowElevation = if (glass) (if (clear) 1.dp else 1.5.dp) else 0.dp,
        )
    }
    val innerColors = colors.copy(
        color = Color.Transparent,
        disabledColor = Color.Transparent,
    )
    TextButton(
        text = text,
        onClick = onClick,
        modifier = modifier
            .nexoPressScale(interaction, enabled = enabled, pressedScale = 0.96f, label = "btn:$text")
            .then(surfaceMod),
        enabled = enabled,
        cornerRadius = effectiveRadius,
        minWidth = minWidth,
        minHeight = effectiveMinHeight,
        colors = innerColors,
        insideMargin = insideMargin,
        textStyle = textStyle,
        interactionSource = interaction,
        indication = indication,
    )
}

/**
 * 全软件统一自定义内容按钮原语。
 */
@Composable
internal fun NexoButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    cornerRadius: Dp = 16.dp,
    minWidth: Dp = ButtonDefaults.MinWidth,
    minHeight: Dp = ButtonDefaults.MinHeight,
    colors: ButtonColors = ButtonDefaults.buttonColors(),
    insideMargin: PaddingValues = ButtonDefaults.InsideMargin,
    interactionSource: MutableInteractionSource? = null,
    indication: Indication? = null,
    content: @Composable RowScope.() -> Unit,
) {
    val scheme = MiuixTheme.colorScheme
    val tokens = LocalNexoDesignTokens.current
    val glass = tokens.skin.isGlass
    val clear = glass && tokens.glassStyle == AppearanceGlassStyle.CLEAR
    val interaction = interactionSource ?: remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val isAccentFill = colors.color == scheme.primary || colors.color == scheme.error
    val surfaceMod = if (isAccentFill) {
        Modifier.nexoAccentButtonSurface(
            accent = colors.color,
            cornerRadius = cornerRadius,
            enabled = enabled,
            pressed = pressed,
        )
    } else {
        Modifier.nexoControlSurface(
            cornerRadius = cornerRadius,
            accent = scheme.primary,
            elevated = glass,
            pressed = pressed && enabled,
            shadowElevation = if (glass) (if (clear) 1.dp else 1.5.dp) else 0.dp,
        )
    }
    Button(
        onClick = onClick,
        modifier = modifier
            .nexoPressScale(interaction, enabled = enabled, pressedScale = 0.96f, label = "nexo-btn")
            .then(surfaceMod),
        enabled = enabled,
        cornerRadius = cornerRadius,
        minWidth = minWidth,
        minHeight = minHeight,
        colors = colors.copy(color = Color.Transparent, disabledColor = Color.Transparent),
        insideMargin = insideMargin,
        interactionSource = interaction,
        indication = indication,
        content = content,
    )
}

/**
 * 全软件统一光学图标按钮原语（与 Miuix IconButton 参数完全兼容）：
 * 常态下保持通透无框（避免在卡片、输入栏、列表行尾形成灰色凹坑），
 * 按下或显式着色时浮现柔和液态圆晕、弹簧压感与触觉微震。
 */
@Composable
internal fun NexoIconButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    holdDownState: Boolean = false,
    backgroundColor: Color = Color.Unspecified,
    cornerRadius: Dp = 19.dp,
    minHeight: Dp = IconButtonDefaults.MinHeight,
    minWidth: Dp = IconButtonDefaults.MinWidth,
    content: @Composable () -> Unit,
) {
    val scheme = MiuixTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val currentOnClick by rememberUpdatedState(onClick)
    val effectiveRadius = minOf(cornerRadius, minOf(minWidth, minHeight) / 2f)
    val hasExplicitTint = backgroundColor != Color.Unspecified && backgroundColor != Color.Transparent
    val accentTint = if (hasExplicitTint) backgroundColor else scheme.primary
    Box(
        modifier = modifier
            .defaultMinSize(minWidth = minWidth, minHeight = minHeight)
            .nexoPressScale(interaction, enabled = enabled, pressedScale = 0.92f, label = "nexo-icon-btn")
            .nexoEmbeddedIconSurface(
                cornerRadius = effectiveRadius,
                accent = accentTint,
                selected = hasExplicitTint || holdDownState,
                pressed = (pressed || holdDownState) && enabled,
            )
            .clickable(
                interactionSource = interaction,
                indication = null,
                enabled = enabled,
                role = Role.Button,
                onClick = { currentOnClick() },
            ),
        contentAlignment = Alignment.Center,
    ) {
        content()
    }
}

@Composable
private fun Modifier.nexoAccentButtonSurface(
    accent: Color,
    cornerRadius: Dp,
    enabled: Boolean,
    pressed: Boolean,
): Modifier {
    val dark = MiuixTheme.colorScheme.surface.luminance() < 0.42f
    val glass = LocalNexoDesignTokens.current.skin.isGlass
    val shape = remember(cornerRadius) { smoothShape(cornerRadius) }
    val top = if (enabled) accent.copy(alpha = if (glass) 0.94f else 0.90f) else accent.copy(alpha = 0.34f)
    val bot = if (enabled) accent else accent.copy(alpha = 0.26f)
    val rimTop = Color.White.copy(alpha = if (enabled) (if (pressed) 0.64f else 0.48f) else 0.14f)
    val rimMid = Color.White.copy(alpha = if (enabled) 0.16f else 0.04f)
    val rimBot = if (dark) Color.Black.copy(alpha = 0.28f) else accent.copy(alpha = 0.26f)
    return this
        .shadow(
            elevation = if (!enabled) 0.dp else if (pressed) 0.5.dp else if (glass) 3.dp else 2.dp,
            shape = shape,
            clip = false,
            ambientColor = accent.copy(alpha = 0.18f),
            spotColor = accent.copy(alpha = 0.24f),
        )
        .clip(shape)
        .background(Brush.verticalGradient(listOf(top, bot)), shape)
        .border(
            width = if (glass) 0.80.dp else 0.65.dp,
            brush = Brush.linearGradient(listOf(rimTop, rimMid, rimBot)),
            shape = shape,
        )
}

@Composable
internal fun nexoTextFieldColors(
    backgroundColor: Color = Color.Transparent,
    labelColor: Color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
    borderColor: Color = Color.Transparent,
): TextFieldColors = TextFieldDefaults.textFieldColors(
    backgroundColor = backgroundColor,
    labelColor = labelColor,
    borderColor = borderColor,
)

/**
 * 全软件统一光学输入域（String 重载，与 Miuix TextField 参数兼容）。
 */
@Composable
internal fun NexoTextField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    insideMargin: DpSize = TextFieldDefaults.InsideMargin,
    colors: TextFieldColors = nexoTextFieldColors(),
    cornerRadius: Dp = 14.dp,
    label: String = "",
    useLabelAsPlaceholder: Boolean = false,
    enabled: Boolean = true,
    readOnly: Boolean = false,
    textStyle: TextStyle = MiuixTheme.textStyles.main,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    leadingIcon: @Composable (() -> Unit)? = null,
    trailingIcon: @Composable (() -> Unit)? = null,
    singleLine: Boolean = false,
    maxLines: Int = if (singleLine) 1 else Int.MAX_VALUE,
    minLines: Int = 1,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    onTextLayout: (TextLayoutResult) -> Unit = {},
    interactionSource: MutableInteractionSource? = null,
    cursorBrush: Brush = SolidColor(MiuixTheme.colorScheme.primary),
) {
    val interaction = interactionSource ?: remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val glass = LocalNexoDesignTokens.current.skin.isGlass
    val innerColors = if (glass) colors.copy(backgroundColor = Color.Transparent, borderColor = Color.Transparent) else colors
    Box(modifier = modifier.nexoFieldSurface(cornerRadius = cornerRadius, focused = focused)) {
        TextField(
            value = value,
            onValueChange = onValueChange,
            modifier = Modifier,
            insideMargin = insideMargin,
            colors = innerColors,
            cornerRadius = cornerRadius,
            label = label,
            useLabelAsPlaceholder = useLabelAsPlaceholder,
            enabled = enabled,
            readOnly = readOnly,
            textStyle = textStyle,
            keyboardOptions = keyboardOptions,
            keyboardActions = keyboardActions,
            leadingIcon = leadingIcon,
            trailingIcon = trailingIcon,
            singleLine = singleLine,
            maxLines = maxLines,
            minLines = minLines,
            visualTransformation = visualTransformation,
            onTextLayout = onTextLayout,
            interactionSource = interaction,
            cursorBrush = cursorBrush,
        )
    }
}

/**
 * 全软件统一光学输入域（TextFieldValue 重载）。
 */
@Composable
internal fun NexoTextField(
    value: TextFieldValue,
    onValueChange: (TextFieldValue) -> Unit,
    modifier: Modifier = Modifier,
    insideMargin: DpSize = TextFieldDefaults.InsideMargin,
    colors: TextFieldColors = nexoTextFieldColors(),
    cornerRadius: Dp = 14.dp,
    label: String = "",
    useLabelAsPlaceholder: Boolean = false,
    enabled: Boolean = true,
    readOnly: Boolean = false,
    textStyle: TextStyle = MiuixTheme.textStyles.main,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    leadingIcon: @Composable (() -> Unit)? = null,
    trailingIcon: @Composable (() -> Unit)? = null,
    singleLine: Boolean = false,
    maxLines: Int = if (singleLine) 1 else Int.MAX_VALUE,
    minLines: Int = 1,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    onTextLayout: (TextLayoutResult) -> Unit = {},
    interactionSource: MutableInteractionSource? = null,
    cursorBrush: Brush = SolidColor(MiuixTheme.colorScheme.primary),
) {
    val interaction = interactionSource ?: remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val glass = LocalNexoDesignTokens.current.skin.isGlass
    val innerColors = if (glass) colors.copy(backgroundColor = Color.Transparent, borderColor = Color.Transparent) else colors
    Box(modifier = modifier.nexoFieldSurface(cornerRadius = cornerRadius, focused = focused)) {
        TextField(
            value = value,
            onValueChange = onValueChange,
            modifier = Modifier,
            insideMargin = insideMargin,
            colors = innerColors,
            cornerRadius = cornerRadius,
            label = label,
            useLabelAsPlaceholder = useLabelAsPlaceholder,
            enabled = enabled,
            readOnly = readOnly,
            textStyle = textStyle,
            keyboardOptions = keyboardOptions,
            keyboardActions = keyboardActions,
            leadingIcon = leadingIcon,
            trailingIcon = trailingIcon,
            singleLine = singleLine,
            maxLines = maxLines,
            minLines = minLines,
            visualTransformation = visualTransformation,
            onTextLayout = onTextLayout,
            interactionSource = interaction,
            cursorBrush = cursorBrush,
        )
    }
}

/**
 * 全软件统一光学输入域（TextFieldState 重载）。
 */
@Composable
internal fun NexoTextField(
    state: TextFieldState,
    modifier: Modifier = Modifier,
    insideMargin: DpSize = TextFieldDefaults.InsideMargin,
    colors: TextFieldColors = nexoTextFieldColors(),
    cornerRadius: Dp = 14.dp,
    label: String = "",
    useLabelAsPlaceholder: Boolean = false,
    enabled: Boolean = true,
    readOnly: Boolean = false,
    inputTransformation: InputTransformation? = null,
    textStyle: TextStyle = MiuixTheme.textStyles.main,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    onKeyboardAction: KeyboardActionHandler? = null,
    lineLimits: TextFieldLineLimits = TextFieldLineLimits.Default,
    leadingIcon: @Composable (() -> Unit)? = null,
    trailingIcon: @Composable (() -> Unit)? = null,
    onTextLayout: (Density.(getResult: () -> TextLayoutResult?) -> Unit)? = null,
    interactionSource: MutableInteractionSource? = null,
    cursorBrush: Brush = SolidColor(MiuixTheme.colorScheme.primary),
    outputTransformation: OutputTransformation? = null,
    scrollState: ScrollState = rememberScrollState(),
) {
    val interaction = interactionSource ?: remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val glass = LocalNexoDesignTokens.current.skin.isGlass
    val innerColors = if (glass) colors.copy(backgroundColor = Color.Transparent, borderColor = Color.Transparent) else colors
    Box(modifier = modifier.nexoFieldSurface(cornerRadius = cornerRadius, focused = focused)) {
        TextField(
            state = state,
            modifier = Modifier,
            insideMargin = insideMargin,
            colors = innerColors,
            cornerRadius = cornerRadius,
            label = label,
            useLabelAsPlaceholder = useLabelAsPlaceholder,
            enabled = enabled,
            readOnly = readOnly,
            inputTransformation = inputTransformation,
            textStyle = textStyle,
            keyboardOptions = keyboardOptions,
            onKeyboardAction = onKeyboardAction,
            lineLimits = lineLimits,
            leadingIcon = leadingIcon,
            trailingIcon = trailingIcon,
            onTextLayout = onTextLayout,
            interactionSource = interaction,
            cursorBrush = cursorBrush,
            outputTransformation = outputTransformation,
            scrollState = scrollState,
        )
    }
}

/**
 * 全软件统一窗口级对话框：
 * 当宿主树存在 `NexoGlassWindowHost` 时自动升级为同窗实时采样 `OverlayDialog`（兼顾 Z-order 与真实模糊）；
 * 在无宿主的独立测试场景回退为系统 `WindowDialog` 并附加 Android 13+ 原生 `FLAG_BLUR_BEHIND`。
 */
@Composable
internal fun NexoWindowDialog(
    show: Boolean,
    modifier: Modifier = Modifier,
    title: String? = null,
    titleColor: Color = DialogDefaults.titleColor(),
    summary: String? = null,
    summaryColor: Color = DialogDefaults.summaryColor(),
    backgroundColor: Color? = null,
    enableWindowDim: Boolean = true,
    onDismissRequest: (() -> Unit)? = null,
    onDismissFinished: (() -> Unit)? = null,
    outsideMargin: DpSize = DialogDefaults.outsideMargin,
    insideMargin: DpSize = DialogDefaults.insideMargin,
    defaultWindowInsetsPadding: Boolean = true,
    maxWidth: Dp = DialogDefaults.MaxWidth,
    largeScreen: Boolean? = null,
    cornerRadius: Dp? = 28.dp,
    content: @Composable () -> Unit,
) {
    NexoGlassDialogImpl(
        useOverlayHost = LocalNexoOverlayHostAvailable.current,
        renderInRootScaffold = !LocalNexoInDialogWindow.current,
        show = show,
        modifier = modifier,
        title = title,
        titleColor = titleColor,
        summary = summary,
        summaryColor = summaryColor,
        backgroundColor = backgroundColor,
        enableWindowDim = enableWindowDim,
        onDismissRequest = onDismissRequest,
        onDismissFinished = onDismissFinished,
        outsideMargin = outsideMargin,
        insideMargin = insideMargin,
        defaultWindowInsetsPadding = defaultWindowInsetsPadding,
        maxWidth = maxWidth,
        largeScreen = largeScreen,
        cornerRadius = cornerRadius,
        content = content,
    )
}

/**
 * 全软件统一浮层对话框（与 OverlayDialog 参数兼容）。
 */
@Composable
internal fun NexoOverlayDialog(
    show: Boolean,
    modifier: Modifier = Modifier,
    title: String? = null,
    titleColor: Color = DialogDefaults.titleColor(),
    summary: String? = null,
    summaryColor: Color = DialogDefaults.summaryColor(),
    backgroundColor: Color? = null,
    enableWindowDim: Boolean = true,
    onDismissRequest: (() -> Unit)? = null,
    onDismissFinished: (() -> Unit)? = null,
    outsideMargin: DpSize = DialogDefaults.outsideMargin,
    insideMargin: DpSize = DialogDefaults.insideMargin,
    defaultWindowInsetsPadding: Boolean = true,
    renderInRootScaffold: Boolean = true,
    maxWidth: Dp = DialogDefaults.MaxWidth,
    largeScreen: Boolean? = null,
    cornerRadius: Dp? = 28.dp,
    content: @Composable () -> Unit,
) {
    val hostAvailable = LocalNexoOverlayHostAvailable.current
    NexoGlassDialogImpl(
        useOverlayHost = hostAvailable || renderInRootScaffold,
        renderInRootScaffold = if (LocalNexoInDialogWindow.current) false else renderInRootScaffold,
        show = show,
        modifier = modifier,
        title = title,
        titleColor = titleColor,
        summary = summary,
        summaryColor = summaryColor,
        backgroundColor = backgroundColor,
        enableWindowDim = enableWindowDim,
        onDismissRequest = onDismissRequest,
        onDismissFinished = onDismissFinished,
        outsideMargin = outsideMargin,
        insideMargin = insideMargin,
        defaultWindowInsetsPadding = defaultWindowInsetsPadding,
        maxWidth = maxWidth,
        largeScreen = largeScreen,
        cornerRadius = cornerRadius,
        content = content,
    )
}

@Composable
private fun NexoGlassDialogImpl(
    useOverlayHost: Boolean,
    renderInRootScaffold: Boolean,
    show: Boolean,
    modifier: Modifier,
    title: String?,
    titleColor: Color,
    summary: String?,
    summaryColor: Color,
    backgroundColor: Color?,
    enableWindowDim: Boolean,
    onDismissRequest: (() -> Unit)?,
    onDismissFinished: (() -> Unit)?,
    outsideMargin: DpSize,
    insideMargin: DpSize,
    defaultWindowInsetsPadding: Boolean,
    maxWidth: Dp,
    largeScreen: Boolean?,
    cornerRadius: Dp?,
    content: @Composable () -> Unit,
) {
    val appearance = LocalAppearanceSettings.current
    val useGlassCard = backgroundColor == null
    if (useOverlayHost) {
        TrackNexoActiveOverlay(show)
    }
    val overlayColors = nexoOverlayColorScheme()
    val overlayTextStyles = nexoOverlayTextStyles()
    val resolvedCorner = if (cornerRadius == null || cornerRadius == 28.dp) {
        appearance.dialogCornerRadiusDp.coerceIn(14f, 38f).dp
    } else {
        cornerRadius
    }
    MiuixTheme(colors = overlayColors, textStyles = overlayTextStyles) {
        if (useOverlayHost) {
            OverlayDialog(
                show = show,
                modifier = modifier,
                title = if (useGlassCard) null else title,
                titleColor = titleColor,
                summary = if (useGlassCard) null else summary,
                summaryColor = summaryColor,
                backgroundColor = if (useGlassCard) Color.Transparent else (backgroundColor ?: overlayColors.surfaceContainer),
                enableWindowDim = enableWindowDim,
                onDismissRequest = onDismissRequest,
                onDismissFinished = onDismissFinished,
                outsideMargin = outsideMargin,
                insideMargin = if (useGlassCard) DpSize.Zero else insideMargin,
                defaultWindowInsetsPadding = defaultWindowInsetsPadding,
                renderInRootScaffold = renderInRootScaffold,
                maxWidth = maxWidth,
                largeScreen = largeScreen,
                cornerRadius = cornerRadius,
            ) {
                if (useGlassCard) {
                    NexoGlassDialogCard(
                        title = title,
                        titleColor = titleColor,
                        summary = summary,
                        summaryColor = summaryColor,
                        insideMargin = insideMargin,
                        cornerRadius = resolvedCorner,
                        content = content,
                    )
                } else {
                    content()
                }
            }
        } else {
            WindowDialog(
                show = show,
                modifier = modifier,
                title = if (useGlassCard) null else title,
                titleColor = titleColor,
                summary = if (useGlassCard) null else summary,
                summaryColor = summaryColor,
                backgroundColor = if (useGlassCard) Color.Transparent else (backgroundColor ?: overlayColors.surfaceContainer),
                enableWindowDim = enableWindowDim,
                onDismissRequest = onDismissRequest,
                onDismissFinished = onDismissFinished,
                outsideMargin = outsideMargin,
                insideMargin = if (useGlassCard) DpSize.Zero else insideMargin,
                defaultWindowInsetsPadding = defaultWindowInsetsPadding,
                maxWidth = maxWidth,
                largeScreen = largeScreen,
                cornerRadius = cornerRadius,
            ) {
                ApplyDialogWindowGlassBlur()
                CompositionLocalProvider(
                    LocalNexoOverlayHostAvailable provides false,
                    LocalNexoInDialogWindow provides true,
                    LocalNexoRootBackdrop provides null,
                    LocalNexoBackdrop provides null,
                ) {
                    if (useGlassCard) {
                        NexoGlassDialogCard(
                            title = title,
                            titleColor = titleColor,
                            summary = summary,
                            summaryColor = summaryColor,
                            insideMargin = insideMargin,
                            cornerRadius = resolvedCorner,
                            content = content,
                        )
                    } else {
                        content()
                    }
                }
            }
        }
    }
}

@Composable
private fun NexoGlassDialogCard(
    title: String?,
    titleColor: Color,
    summary: String?,
    summaryColor: Color,
    insideMargin: DpSize,
    cornerRadius: Dp,
    content: @Composable () -> Unit,
) {
    TrackNexoActiveOverlay(LocalNexoOverlayHostAvailable.current)
    val colors = MiuixTheme.colorScheme
    val appearance = LocalAppearanceSettings.current
    val tokens = LocalNexoDesignTokens.current
    val glass = tokens.skin.isGlass
    val dark = colors.surface.luminance() < 0.42f
    val policy = rememberGlassRenderPolicy()
    val backdrop = LocalNexoRootBackdrop.current ?: LocalNexoBackdrop.current
    val shape = remember(cornerRadius) { smoothShape(cornerRadius) }
    val dialogOp = appearance.dialogOpacityMultiplier.coerceIn(0.45f, 1.45f)
    val dialogBorderMul = appearance.dialogBorderIntensity.coerceIn(0f, 1.8f)
    val shadowElev = (22f * appearance.shadowIntensity.coerceIn(0f, 1.8f)).dp
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (tokens.surfaceShadowEnabled && shadowElev > 0.dp) {
                    Modifier.shadow(
                        elevation = shadowElev,
                        shape = shape,
                        clip = false,
                        ambientColor = Color.Black.copy(alpha = if (dark) 0.44f else 0.14f),
                        spotColor = Color.Black.copy(alpha = if (dark) 0.50f else 0.20f),
                    )
                } else {
                    Modifier
                },
            )
            .clip(shape),
    ) {
        if (glass && backdrop != null && policy.sampleBackdrop) {
            NexoGlassBackdrop(
                modifier = Modifier.matchParentSize(),
                backdrop = backdrop,
                cornerRadius = cornerRadius,
                selected = true,
                refract = true,
                intensity = (0.94f * dialogOp).coerceIn(0.42f, 1.35f),
            )
        } else if (glass) {
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .nexoGlassSurface(
                        cornerRadius = cornerRadius,
                        elevated = true,
                        shadowElevation = 0.dp,
                    ),
            )
        } else {
            val baseFill = if (dark) Color(0xFF1C1E26) else Color.White
            val fillAlpha = if (dialogOp >= 0.99f) 1f else dialogOp.coerceIn(0.45f, 1f)
            val rimColor = if (dark) {
                Color.White.copy(alpha = (0.14f * dialogBorderMul).coerceIn(0f, 0.50f))
            } else {
                Color(0xFF0F172A).copy(alpha = (0.08f * dialogBorderMul).coerceIn(0f, 0.35f))
            }
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .background(baseFill.copy(alpha = fillAlpha), shape)
                    .drawBehind {
                        // 顶部柔和主题微光漫射，消除经典弹窗的苍白死板感
                        drawRect(
                            brush = Brush.verticalGradient(
                                colors = listOf(
                                    colors.primary.copy(alpha = if (dark) 0.08f else 0.045f),
                                    Color.Transparent,
                                ),
                                startY = 0f,
                                endY = size.height * 0.36f,
                            ),
                        )
                    }
                    .then(
                        if (dialogBorderMul > 0.02f) {
                            Modifier.border(
                                width = (0.65f * dialogBorderMul.coerceIn(0.5f, 1.6f)).dp,
                                color = rimColor,
                                shape = shape,
                            )
                        } else {
                            Modifier
                        },
                    ),
            )
        }
        val padH = maxOf(insideMargin.width, 20.dp)
        val padTop = maxOf(insideMargin.height, 20.dp)
        val padBot = maxOf(insideMargin.height, 22.dp)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = padH, top = padTop, end = padH, bottom = padBot),
        ) {
            title?.let {
                Text(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = if (summary != null) 6.dp else 12.dp),
                    text = it,
                    fontSize = MiuixTheme.textStyles.title3.fontSize,
                    lineHeight = MiuixTheme.textStyles.title3.lineHeight,
                    fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.Center,
                    color = titleColor,
                )
            }
            summary?.let {
                Text(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 14.dp),
                    text = it,
                    fontSize = MiuixTheme.textStyles.body2.fontSize,
                    lineHeight = MiuixTheme.textStyles.body2.lineHeight,
                    textAlign = TextAlign.Center,
                    color = summaryColor,
                )
            }
            content()
        }
    }
}

/**
 * 全软件统一窗口级底部滑出面板：
 * 当具备宿主 `NexoGlassWindowHost` 时自动升级为同窗实时采样 `NexoOverlayBottomSheet`。
 */
@Composable
internal fun NexoWindowBottomSheet(
    show: Boolean,
    modifier: Modifier = Modifier,
    title: String? = null,
    startAction: @Composable (() -> Unit)? = null,
    endAction: @Composable (() -> Unit)? = null,
    backgroundColor: Color? = null,
    enableWindowDim: Boolean = true,
    cornerRadius: Dp = 28.dp,
    sheetMaxWidth: Dp = MiuixBottomSheetDefaults.maxWidth,
    onDismissRequest: (() -> Unit)? = null,
    onDismissFinished: (() -> Unit)? = null,
    outsideMargin: DpSize = MiuixBottomSheetDefaults.outsideMargin,
    insideMargin: DpSize = MiuixBottomSheetDefaults.insideMargin,
    defaultWindowInsetsPadding: Boolean = true,
    dragHandleColor: Color? = null,
    allowDismiss: Boolean = true,
    enableNestedScroll: Boolean = true,
    opaqueSurface: Boolean = false,
    content: @Composable () -> Unit,
) {
    if (LocalNexoOverlayHostAvailable.current) {
        NexoOverlayBottomSheet(
            show = show,
            modifier = modifier,
            title = title,
            startAction = startAction,
            endAction = endAction,
            backgroundColor = backgroundColor,
            enableWindowDim = enableWindowDim,
            cornerRadius = cornerRadius,
            sheetMaxWidth = sheetMaxWidth,
            onDismissRequest = onDismissRequest,
            onDismissFinished = onDismissFinished,
            outsideMargin = outsideMargin,
            insideMargin = insideMargin,
            defaultWindowInsetsPadding = defaultWindowInsetsPadding,
            dragHandleColor = dragHandleColor,
            allowDismiss = allowDismiss,
            enableNestedScroll = enableNestedScroll,
            renderInRootScaffold = !LocalNexoInDialogWindow.current,
            opaqueSurface = opaqueSurface,
            content = content,
        )
        return
    }
    val overlayColors = nexoOverlayColorScheme()
    val overlayTextStyles = nexoOverlayTextStyles()
    MiuixTheme(colors = overlayColors, textStyles = overlayTextStyles) {
        WindowBottomSheet(
            show = show,
            modifier = modifier,
            title = title,
            startAction = startAction,
            endAction = endAction,
            backgroundColor = (backgroundColor ?: overlayColors.surfaceContainer).let {
                if (opaqueSurface) it.copy(alpha = 1f) else it
            },
            enableWindowDim = enableWindowDim,
            cornerRadius = cornerRadius,
            sheetMaxWidth = sheetMaxWidth,
            onDismissRequest = onDismissRequest,
            onDismissFinished = onDismissFinished,
            outsideMargin = outsideMargin,
            insideMargin = insideMargin,
            defaultWindowInsetsPadding = defaultWindowInsetsPadding,
            dragHandleColor = dragHandleColor ?: overlayColors.onSurface.copy(alpha = 0.24f),
            allowDismiss = allowDismiss,
            enableNestedScroll = enableNestedScroll,
        ) {
            if (!opaqueSurface) ApplyDialogWindowGlassBlur()
            CompositionLocalProvider(
                LocalNexoOverlayHostAvailable provides false,
                LocalNexoInDialogWindow provides true,
                LocalNexoRootBackdrop provides null,
                LocalNexoBackdrop provides null,
            ) {
                content()
            }
        }
    }
}

/**
 * 全软件统一浮层底部滑出面板：
 * 在玻璃皮肤且未显式覆盖底色时使用全幅同步光学材质宿主，覆盖抓手区、标题栏与内容区且支持软件画布安全降级。
 */
@Composable
internal fun NexoOverlayBottomSheet(
    show: Boolean,
    modifier: Modifier = Modifier,
    title: String? = null,
    startAction: @Composable (() -> Unit)? = null,
    endAction: @Composable (() -> Unit)? = null,
    backgroundColor: Color? = null,
    enableWindowDim: Boolean = true,
    cornerRadius: Dp = 28.dp,
    sheetMaxWidth: Dp = MiuixBottomSheetDefaults.maxWidth,
    onDismissRequest: (() -> Unit)? = null,
    onDismissFinished: (() -> Unit)? = null,
    outsideMargin: DpSize = MiuixBottomSheetDefaults.outsideMargin,
    insideMargin: DpSize = MiuixBottomSheetDefaults.insideMargin,
    defaultWindowInsetsPadding: Boolean = true,
    dragHandleColor: Color? = null,
    allowDismiss: Boolean = true,
    enableNestedScroll: Boolean = true,
    renderInRootScaffold: Boolean = true,
    opaqueSurface: Boolean = false,
    content: @Composable () -> Unit,
) {
    val overlayColors = nexoOverlayColorScheme()
    val overlayTextStyles = nexoOverlayTextStyles()
    val resolvedRenderInRoot = if (LocalNexoInDialogWindow.current) false else renderInRootScaffold
    MiuixTheme(colors = overlayColors, textStyles = overlayTextStyles) {
        if (LocalNexoOverlayHostAvailable.current && backgroundColor == null) {
            NexoGlassOverlayBottomSheetContent(
                show = show,
                modifier = modifier,
                title = title,
                startAction = startAction,
                endAction = endAction,
                enableWindowDim = enableWindowDim,
                cornerRadius = cornerRadius,
                sheetMaxWidth = sheetMaxWidth,
                onDismissRequest = onDismissRequest,
                onDismissFinished = onDismissFinished,
                outsideMargin = outsideMargin,
                insideMargin = insideMargin,
                defaultWindowInsetsPadding = defaultWindowInsetsPadding,
                dragHandleColor = dragHandleColor ?: overlayColors.onSurface.copy(alpha = 0.26f),
                allowDismiss = allowDismiss,
                enableNestedScroll = enableNestedScroll,
                renderInRootScaffold = resolvedRenderInRoot,
                opaqueSurface = opaqueSurface,
                content = content,
            )
        } else {
            top.yukonga.miuix.kmp.overlay.OverlayBottomSheet(
                show = show,
                modifier = modifier,
                title = title,
                startAction = startAction,
                endAction = endAction,
                backgroundColor = (backgroundColor ?: overlayColors.surfaceContainer).let {
                    if (opaqueSurface) it.copy(alpha = 1f) else it
                },
                enableWindowDim = enableWindowDim,
                cornerRadius = cornerRadius,
                sheetMaxWidth = sheetMaxWidth,
                onDismissRequest = onDismissRequest,
                onDismissFinished = onDismissFinished,
                outsideMargin = outsideMargin,
                insideMargin = insideMargin,
                defaultWindowInsetsPadding = defaultWindowInsetsPadding,
                dragHandleColor = dragHandleColor ?: overlayColors.onSurface.copy(alpha = 0.24f),
                allowDismiss = allowDismiss,
                enableNestedScroll = enableNestedScroll,
                renderInRootScaffold = resolvedRenderInRoot,
                content = content,
            )
        }
    }
}

@Composable
private fun NexoGlassOverlayBottomSheetContent(
    show: Boolean,
    modifier: Modifier,
    title: String?,
    startAction: @Composable (() -> Unit)?,
    endAction: @Composable (() -> Unit)?,
    enableWindowDim: Boolean,
    cornerRadius: Dp,
    sheetMaxWidth: Dp,
    onDismissRequest: (() -> Unit)?,
    onDismissFinished: (() -> Unit)?,
    outsideMargin: DpSize,
    insideMargin: DpSize,
    defaultWindowInsetsPadding: Boolean,
    dragHandleColor: Color,
    allowDismiss: Boolean,
    enableNestedScroll: Boolean,
    renderInRootScaffold: Boolean,
    opaqueSurface: Boolean,
    content: @Composable () -> Unit,
) {
    val internalVisible = remember { mutableStateOf(show) }
    val slideProgress = remember { Animatable(if (show) 1f else 0f) }
    val dragOffsetY = remember { Animatable(0f) }
    val sheetHeightPx = remember { mutableIntStateOf(0) }
    val dimAlpha = remember { mutableFloatStateOf(1f) }
    val currentOnDismiss by rememberUpdatedState(onDismissRequest)
    val currentOnDismissFinished by rememberUpdatedState(onDismissFinished)
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val tokens = LocalNexoDesignTokens.current
    val clearSheet = tokens.skin.isGlass && tokens.glassStyle == AppearanceGlassStyle.CLEAR
    TrackNexoActiveOverlay(internalVisible.value && !opaqueSurface)

    LaunchedEffect(show) {
        if (show) {
            internalVisible.value = true
            dragOffsetY.snapTo(0f)
            dimAlpha.floatValue = 1f
            slideProgress.animateTo(
                targetValue = 1f,
                animationSpec = if (clearSheet) NexoMotion.liquidSpring() else NexoMotion.frostedSpring(),
            )
        } else if (internalVisible.value) {
            slideProgress.animateTo(
                targetValue = 0f,
                animationSpec = tween(durationMillis = 220, easing = FastOutSlowInEasing),
            )
            internalVisible.value = false
            dragOffsetY.snapTo(0f)
            currentOnDismissFinished?.invoke()
        }
    }

    DialogLayout(
        visible = internalVisible,
        enableWindowDim = false,
        enterTransition = EnterTransition.None,
        exitTransition = ExitTransition.None,
        onDismissFinished = onDismissFinished,
        renderInRootScaffold = renderInRootScaffold,
    ) {
        BackHandler(enabled = show) {
            if (allowDismiss) currentOnDismiss?.invoke()
        }

        val colors = MiuixTheme.colorScheme
        val glass = LocalNexoDesignTokens.current.skin.isGlass
        val policy = rememberGlassRenderPolicy()
        val backdrop = LocalNexoRootBackdrop.current ?: LocalNexoBackdrop.current
        val dark = colors.surface.luminance() < 0.42f
        val windowHeight = LocalWindowInfo.current.containerDpSize.height
        val statusTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
        val captionTop = WindowInsets.captionBar.asPaddingValues().calculateTopPadding()
        val cutoutTop = WindowInsets.displayCutout.asPaddingValues().calculateTopPadding()
        val topInset = maxOf(statusTop, captionTop, cutoutTop) + 8.dp
        val imeBottom = WindowInsets.ime.getBottom(density)
        val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
        val sheetShape = remember(cornerRadius) {
            NexoSmoothShape(
                topStart = cornerRadius,
                topEnd = cornerRadius,
                bottomStart = if (outsideMargin.height > 0.dp) cornerRadius else 0.dp,
                bottomEnd = if (outsideMargin.height > 0.dp) cornerRadius else 0.dp,
            )
        }

        val requestDismiss: () -> Unit = {
            if (allowDismiss) currentOnDismiss?.invoke()
        }

        val settleDrag: (Float) -> Unit = { velocity ->
            scope.launch {
                val dismissThresholdPx = with(density) { 120.dp.toPx() }
                val totalHeight = sheetHeightPx.intValue.toFloat().coerceAtLeast(320f)
                if (allowDismiss && (dragOffsetY.value > dismissThresholdPx || velocity > 1100f)) {
                    currentOnDismiss?.invoke()
                } else {
                    dragOffsetY.animateTo(
                        targetValue = 0f,
                        animationSpec = spring(dampingRatio = 0.85f, stiffness = Spring.StiffnessMediumLow),
                    ) {
                        dimAlpha.floatValue = 1f - (value / totalHeight).coerceIn(0f, 1f)
                    }
                }
            }
        }

        val nestedScrollConnection = remember(allowDismiss) {
            object : NestedScrollConnection {
                override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                    if (dragOffsetY.value > 0f && available.y < 0f) {
                        val delta = available.y
                        val next = (dragOffsetY.value + delta).coerceAtLeast(0f)
                        val consumed = next - dragOffsetY.value
                        scope.launch {
                            dragOffsetY.snapTo(next)
                            val maxH = sheetHeightPx.intValue.toFloat().coerceAtLeast(400f)
                            dimAlpha.floatValue = 1f - (next / maxH).coerceIn(0f, 1f)
                        }
                        return Offset(0f, consumed)
                    }
                    return Offset.Zero
                }

                override fun onPostScroll(
                    consumed: Offset,
                    available: Offset,
                    source: NestedScrollSource,
                ): Offset {
                    if (source == NestedScrollSource.UserInput && available.y > 0f) {
                        val factor = if (allowDismiss) 1f else 0.15f
                        val next = (dragOffsetY.value + available.y * factor).coerceAtLeast(0f)
                        scope.launch {
                            dragOffsetY.snapTo(next)
                            val maxH = sheetHeightPx.intValue.toFloat().coerceAtLeast(400f)
                            if (allowDismiss) dimAlpha.floatValue = 1f - (next / maxH).coerceIn(0f, 1f)
                        }
                        return Offset(0f, available.y)
                    }
                    return Offset.Zero
                }

                override suspend fun onPreFling(available: Velocity): Velocity {
                    if (dragOffsetY.value > 0f) {
                        settleDrag(available.y)
                        return available
                    }
                    return Velocity.Zero
                }
            }
        }

        Box(modifier = Modifier.fillMaxSize()) {
            if (enableWindowDim) {
                val baseDim = colors.windowDimming
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .drawBehind {
                            val a = baseDim.alpha * slideProgress.value * dimAlpha.floatValue
                            drawRect(baseDim.copy(alpha = a.coerceIn(0f, 1f)))
                        }
                        .pointerInput(allowDismiss) {
                            detectTapGestures { if (allowDismiss) currentOnDismiss?.invoke() }
                        },
                )
            } else if (allowDismiss) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .pointerInput(Unit) {
                            detectTapGestures { currentOnDismiss?.invoke() }
                        },
                )
            }

            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .graphicsLayer {
                        val h = sheetHeightPx.intValue.toFloat().coerceAtLeast(size.height)
                        val hiddenY = (1f - slideProgress.value) * h
                        translationY = hiddenY + dragOffsetY.value
                        alpha = if (glass && !opaqueSurface) slideProgress.value.coerceIn(0f, 1f) else 1f
                    },
                contentAlignment = Alignment.BottomCenter,
            ) {
                Box(
                    modifier = modifier
                        .pointerInput(Unit) { detectTapGestures { /* 拦截底层误触 */ } }
                        .then(if (enableNestedScroll) Modifier.nestedScroll(nestedScrollConnection) else Modifier)
                        .widthIn(max = sheetMaxWidth)
                        .fillMaxWidth()
                        .wrapContentHeight()
                        .heightIn(max = (windowHeight - topInset).coerceAtLeast(240.dp))
                        .onGloballyPositioned { coords ->
                            if (imeBottom == 0) sheetHeightPx.intValue = coords.size.height
                        }
                        .then(if (defaultWindowInsetsPadding) Modifier.imePadding() else Modifier)
                        .padding(
                            start = outsideMargin.width,
                            top = outsideMargin.height,
                            end = outsideMargin.width,
                            bottom = if (outsideMargin.height > 0.dp) {
                                outsideMargin.height + navBottom + 6.dp
                            } else {
                                0.dp
                            },
                        )
                        .shadow(
                            elevation = if (glass) 22.dp else 14.dp,
                            shape = sheetShape,
                            clip = false,
                            ambientColor = Color.Black.copy(alpha = if (dark) 0.44f else 0.14f),
                            spotColor = Color.Black.copy(alpha = if (dark) 0.50f else 0.18f),
                        )
                        .clip(sheetShape),
                ) {
                    if (opaqueSurface) {
                        // An instruction or edit form must not pick up glyphs from the chat below it.
                        // Keep the same outline and static finish; no live backdrop record/sample.
                        Box(
                            Modifier.matchParentSize()
                                .background(colors.surfaceContainer.copy(alpha = 1f))
                                .nexoGlassSurface(cornerRadius = cornerRadius, elevated = true, shadowElevation = 0.dp),
                        )
                    } else if (glass && backdrop != null && policy.sampleBackdrop) {
                        NexoGlassBackdrop(
                            modifier = Modifier.matchParentSize(),
                            backdrop = backdrop,
                            cornerRadius = cornerRadius,
                            selected = true,
                            refract = true,
                            intensity = 0.96f,
                        )
                    } else {
                        Box(
                            modifier = Modifier
                                .matchParentSize()
                                .nexoGlassSurface(
                                    cornerRadius = cornerRadius,
                                    elevated = true,
                                    shadowElevation = 0.dp,
                                ),
                        )
                    }
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(
                                bottom = if (outsideMargin.height == 0.dp) navBottom else 0.dp,
                            ),
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(24.dp)
                                .draggable(
                                    orientation = Orientation.Vertical,
                                    state = rememberDraggableState { delta ->
                                        val factor = when {
                                            dragOffsetY.value + delta < 0f -> 0.12f
                                            !allowDismiss && delta > 0f -> 0.15f
                                            else -> 1f
                                        }
                                        val next = (dragOffsetY.value + delta * factor).coerceAtLeast(-24f)
                                        scope.launch {
                                            dragOffsetY.snapTo(next)
                                            val maxH = sheetHeightPx.intValue.toFloat().coerceAtLeast(400f)
                                            if (allowDismiss) {
                                                dimAlpha.floatValue = 1f - (next.coerceAtLeast(0f) / maxH).coerceIn(0f, 1f)
                                            }
                                        }
                                    },
                                    onDragStopped = { velocity -> settleDrag(velocity) },
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(40.dp)
                                    .height(4.dp)
                                    .clip(CircleShape)
                                    .background(dragHandleColor),
                            )
                        }

                        if (title != null || startAction != null || endAction != null) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = insideMargin.width)
                                    .padding(top = 4.dp, bottom = 12.dp),
                            ) {
                                Box(modifier = Modifier.align(Alignment.CenterStart)) {
                                    startAction?.invoke()
                                }
                                title?.let {
                                    Text(
                                        text = it,
                                        modifier = Modifier.align(Alignment.Center),
                                        fontSize = MiuixTheme.textStyles.title4.fontSize,
                                        fontWeight = FontWeight.SemiBold,
                                        textAlign = TextAlign.Center,
                                        color = colors.onSurface,
                                    )
                                }
                                Box(modifier = Modifier.align(Alignment.CenterEnd)) {
                                    endAction?.invoke()
                                }
                            }
                        }

                        val resolvedContentBottomPad = maxOf(insideMargin.height, 22.dp)
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = maxOf(insideMargin.width, 18.dp))
                                .padding(bottom = resolvedContentBottomPad),
                        ) {
                            CompositionLocalProvider(LocalDismissState provides requestDismiss) {
                                content()
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * 全软件统一胶囊搜索框（与 Miuix InputField 参数完全兼容）：
 * 在液态玻璃皮肤下自动叠加内凹槽位背景与聚焦高光边缘。
 */
@Composable
internal fun NexoInputField(
    query: String,
    onQueryChange: (String) -> Unit,
    onSearch: (String) -> Unit,
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    label: String = "",
    enabled: Boolean = true,
    textStyle: TextStyle? = null,
    color: Color = Color.Unspecified,
    leadingIcon: @Composable (() -> Unit)? = null,
    trailingIcon: @Composable (() -> Unit)? = null,
    interactionSource: MutableInteractionSource? = null,
) {
    val actualInteraction = interactionSource ?: remember { MutableInteractionSource() }
    val focused by actualInteraction.collectIsFocusedAsState()
    val glass = LocalNexoDesignTokens.current.skin.isGlass
    val fieldColor = when {
        glass -> Color.Transparent
        color != Color.Unspecified -> color
        else -> MiuixTheme.colorScheme.surfaceContainerHigh
    }
    InputField(
        query = query,
        onQueryChange = onQueryChange,
        onSearch = onSearch,
        expanded = expanded,
        onExpandedChange = onExpandedChange,
        modifier = if (glass) modifier.nexoFieldSurface(focused = focused, cornerRadius = 28.dp) else modifier,
        label = label,
        enabled = enabled,
        textStyle = textStyle,
        color = fieldColor,
        leadingIcon = leadingIcon,
        trailingIcon = trailingIcon,
        interactionSource = actualInteraction,
    )
}

/**
 * 全软件统一悬浮下拉菜单弹窗：
 * 在宿主 `NexoGlassWindowHost` 内自动升级为同窗 `OverlayListPopup` 并透出实时 `LayerBackdrop` 磨砂/液态玻璃质感；
 * 玻璃模式下自动透明化 Miuix 实心背景并由 `NexoGlassPopupSurface` 承载光学高光描边与透镜折射。
 */
@Composable
internal fun NexoWindowListPopup(
    show: Boolean,
    popupModifier: Modifier = Modifier,
    popupPositionProvider: PopupPositionProvider = ListPopupDefaults.DropdownPositionProvider,
    alignment: PopupPositionProvider.Align = PopupPositionProvider.Align.Start,
    enableWindowDim: Boolean = true,
    onDismissRequest: (() -> Unit)? = null,
    onDismissFinished: (() -> Unit)? = null,
    maxHeight: Dp? = null,
    minWidth: Dp = ListPopupDefaults.MinWidth,
    cornerRadius: Dp = 16.dp,
    opaqueSurface: Boolean = false,
    content: @Composable () -> Unit,
) {
    NexoListPopupImpl(
        useOverlayHost = LocalNexoOverlayHostAvailable.current,
        renderInRootScaffold = !LocalNexoInDialogWindow.current,
        show = show,
        popupModifier = popupModifier,
        popupPositionProvider = popupPositionProvider,
        alignment = alignment,
        enableWindowDim = enableWindowDim,
        onDismissRequest = onDismissRequest,
        onDismissFinished = onDismissFinished,
        maxHeight = maxHeight,
        minWidth = minWidth,
        cornerRadius = cornerRadius,
        opaqueSurface = opaqueSurface,
        content = content,
    )
}

/**
 * 同窗浮层下拉列表（供所有二级/三级页面菜单与设置项使用）。
 */
@Composable
internal fun NexoOverlayListPopup(
    show: Boolean,
    popupModifier: Modifier = Modifier,
    popupPositionProvider: PopupPositionProvider = ListPopupDefaults.DropdownPositionProvider,
    alignment: PopupPositionProvider.Align = PopupPositionProvider.Align.Start,
    enableWindowDim: Boolean = true,
    onDismissRequest: (() -> Unit)? = null,
    onDismissFinished: (() -> Unit)? = null,
    maxHeight: Dp? = null,
    minWidth: Dp = ListPopupDefaults.MinWidth,
    renderInRootScaffold: Boolean = true,
    cornerRadius: Dp = 16.dp,
    content: @Composable () -> Unit,
) {
    val resolvedInRoot = if (LocalNexoInDialogWindow.current) false else renderInRootScaffold
    NexoListPopupImpl(
        useOverlayHost = LocalNexoOverlayHostAvailable.current || renderInRootScaffold,
        renderInRootScaffold = resolvedInRoot,
        show = show,
        popupModifier = popupModifier,
        popupPositionProvider = popupPositionProvider,
        alignment = alignment,
        enableWindowDim = enableWindowDim,
        onDismissRequest = onDismissRequest,
        onDismissFinished = onDismissFinished,
        maxHeight = maxHeight,
        minWidth = minWidth,
        cornerRadius = cornerRadius,
        content = content,
    )
}

@Composable
private fun NexoListPopupImpl(
    useOverlayHost: Boolean,
    renderInRootScaffold: Boolean,
    show: Boolean,
    popupModifier: Modifier,
    popupPositionProvider: PopupPositionProvider,
    alignment: PopupPositionProvider.Align,
    enableWindowDim: Boolean,
    onDismissRequest: (() -> Unit)?,
    onDismissFinished: (() -> Unit)?,
    maxHeight: Dp?,
    minWidth: Dp,
    cornerRadius: Dp,
    opaqueSurface: Boolean = false,
    content: @Composable () -> Unit,
) {
    val appearance = LocalAppearanceSettings.current
    val resolvedPopupRadius = (cornerRadius.value * (appearance.dialogCornerRadiusDp.coerceIn(14f, 38f) / 26f)).dp
    val glass = LocalNexoDesignTokens.current.skin.isGlass && !opaqueSurface
    val resolvedWindowDim = if (glass) false else enableWindowDim
    if (useOverlayHost && !opaqueSurface) {
        TrackNexoActiveOverlay(show)
    }
    val overlayColors = nexoOverlayColorScheme()
    val effectiveColors = when {
        opaqueSurface -> overlayColors.copy(surfaceContainer = overlayColors.surfaceContainer.copy(alpha = 1f))
        glass -> overlayColors.copy(surfaceContainer = Color.Transparent)
        else -> overlayColors
    }
    val overlayTextStyles = nexoOverlayTextStyles()
    val popupBody: @Composable () -> Unit = {
        if (useOverlayHost && !opaqueSurface) {
            TrackNexoActiveOverlay(true)
        }
        if (glass) {
            NexoGlassPopupSurface(
                cornerRadius = resolvedPopupRadius,
                shadowElevation = 0.dp,
                contentPadding = PaddingValues(0.dp),
            ) {
                content()
            }
        } else {
            content()
        }
    }
    MiuixTheme(colors = effectiveColors, textStyles = overlayTextStyles) {
        if (useOverlayHost) {
            OverlayListPopup(
                show = show,
                popupModifier = popupModifier,
                popupPositionProvider = popupPositionProvider,
                alignment = alignment,
                enableWindowDim = resolvedWindowDim,
                onDismissRequest = onDismissRequest,
                onDismissFinished = onDismissFinished,
                maxHeight = maxHeight,
                minWidth = minWidth,
                renderInRootScaffold = renderInRootScaffold,
                content = popupBody,
            )
        } else {
            WindowListPopup(
                show = show,
                popupModifier = popupModifier,
                popupPositionProvider = popupPositionProvider,
                alignment = alignment,
                enableWindowDim = resolvedWindowDim,
                onDismissRequest = onDismissRequest,
                onDismissFinished = onDismissFinished,
                maxHeight = maxHeight,
                minWidth = minWidth,
            ) {
                ApplyDialogWindowGlassBlur(blurRadius = 18.dp)
                CompositionLocalProvider(
                    LocalNexoOverlayHostAvailable provides false,
                    LocalNexoInDialogWindow provides true,
                    LocalNexoRootBackdrop provides null,
                    LocalNexoBackdrop provides null,
                ) {
                    popupBody()
                }
            }
        }
    }
}
