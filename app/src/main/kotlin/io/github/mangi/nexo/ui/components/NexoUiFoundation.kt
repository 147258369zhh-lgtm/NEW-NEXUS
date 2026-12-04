package io.github.mangi.nexo.ui.components

import android.view.HapticFeedbackConstants
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.sp
import android.view.View
import io.github.mangi.nexo.data.model.AppearanceHapticStrength
import io.github.mangi.nexo.data.model.AppearanceIconStyle
import io.github.mangi.nexo.data.model.AppearanceSettings
import io.github.mangi.nexo.ui.app.LocalAppearanceSettings
import io.github.mangi.nexo.ui.app.LocalNexoDesignTokens
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme
import androidx.compose.animation.core.spring
import androidx.compose.ui.unit.dp

internal enum class NexoHapticEvent {
    TAP,
    SWITCH,
    SLIDER_STEP,
    LONG_PRESS,
}

internal fun performNexoHaptic(
    view: View,
    appearance: AppearanceSettings,
    event: NexoHapticEvent = NexoHapticEvent.TAP,
) {
    if (!appearance.pressFeedbackEnabled || appearance.hapticStrength == AppearanceHapticStrength.OFF) return
    val eventEnabled = when (event) {
        NexoHapticEvent.TAP -> appearance.hapticOnTap
        NexoHapticEvent.SWITCH -> appearance.hapticOnSwitch
        NexoHapticEvent.SLIDER_STEP -> appearance.hapticOnSliderStep
        NexoHapticEvent.LONG_PRESS -> appearance.hapticOnLongPress
    }
    if (!eventEnabled) return
    val code = when (appearance.hapticStrength) {
        AppearanceHapticStrength.OFF -> return
        AppearanceHapticStrength.LIGHT_TICK -> HapticFeedbackConstants.CLOCK_TICK
        AppearanceHapticStrength.CRISP_TICK -> when (event) {
            NexoHapticEvent.SLIDER_STEP -> HapticFeedbackConstants.CLOCK_TICK
            NexoHapticEvent.LONG_PRESS -> HapticFeedbackConstants.LONG_PRESS
            else -> HapticFeedbackConstants.KEYBOARD_TAP
        }
        AppearanceHapticStrength.MECHANICAL_CLICK -> when (event) {
            NexoHapticEvent.SLIDER_STEP -> HapticFeedbackConstants.KEYBOARD_TAP
            else -> HapticFeedbackConstants.CONTEXT_CLICK
        }
        AppearanceHapticStrength.HEAVY_IMPACT -> HapticFeedbackConstants.LONG_PRESS
    }
    runCatching { view.performHapticFeedback(code) }
}

/** Shared spacing and motion values for the unified Design System 2.0. */
internal object NexoUiMetrics {
    val pageHorizontal = 16.dp
    val cardPadding = 16.dp
    val groupGap = 12.dp
    val cardGap = 8.dp
    val rowMinHeight = 56.dp
    val iconTile = 32.dp
    val iconGlyph = 18.dp
    val iconCorner = 9.dp
    val statusMinHeight = 26.dp
}

/**
 * 全软件统一 6 级标准字阶体系（Unified 6-Level Typographic Scale）：
 * 1. PageTitle: 20sp / 26sp
 * 2. SectionHeadline: 17sp / 23sp
 * 3. RowTitle / CardTitle: 15.5sp / 21sp
 * 4. BodyPrimary / Value: 14.5sp / 20sp (Value 13.5sp / 19sp)
 * 5. GroupHeader / Secondary: 13sp / 18sp
 * 6. Supporting / Status / Footnote: 12sp / 17sp (Status Pill 11.5sp / 15.5sp)
 */
internal object NexoTypography {
    val pageTitleSize = 20.sp
    val pageTitleLineHeight = 26.sp
    val headlineSize = 17.sp
    val headlineLineHeight = 23.sp
    val sectionSize = 13.sp
    val sectionLineHeight = 18.sp
    val rowTitleSize = 15.5.sp
    val rowTitleLineHeight = 21.sp
    val bodySize = 14.5.sp
    val bodyLineHeight = 20.sp
    val valueSize = 13.5.sp
    val valueLineHeight = 19.sp
    val statusSize = 11.5.sp
    val statusLineHeight = 15.5.sp
    val supportingSize = 12.sp
    val supportingLineHeight = 17.sp
    val metricValueSize = 24.sp
    val metricValueLineHeight = 30.sp
}

internal object NexoMotion {
    const val press = 75
    const val state = 180
    const val content = 220
    const val card = 260
    const val chart = 420

    fun <T> standard(duration: Int = state) = tween<T>(
        durationMillis = duration,
        easing = FastOutSlowInEasing,
    )

    /** 按下瞬间：高刚度机械微动下沉，30ms 内跟手触底。 */
    fun <T> downPressSpring() = spring<T>(
        dampingRatio = 0.78f,
        stiffness = 920f,
    )

    /** 松手回弹：Q 弹果冻过冲弹簧（自然回跃约 3.5%~4.5% 后丝滑归位）。 */
    fun <T> releaseBounceSpring() = spring<T>(
        dampingRatio = 0.48f,
        stiffness = 450f,
    )

    /** 主行动球与图标形变专用高活性果冻弹簧。 */
    fun <T> jellyBounceSpring() = spring<T>(
        dampingRatio = 0.44f,
        stiffness = 410f,
    )

    fun <T> pressSpring() = releaseBounceSpring<T>()

    /** 液态玻璃水滴弹性弹簧（轻盈Q弹、灵动回跃）。 */
    fun <T> liquidSpring() = spring<T>(
        dampingRatio = 0.56f,
        stiffness = 440f,
    )

    /** 柔雾毛玻璃拟态触感弹簧（温润微弹、扎实贴手）。 */
    fun <T> frostedSpring() = spring<T>(
        dampingRatio = 0.66f,
        stiffness = 430f,
    )

    fun <T> fluidSpring() = spring<T>(
        dampingRatio = 0.68f,
        stiffness = 420f,
    )

    fun <T> overlaySpring() = spring<T>(
        dampingRatio = 0.66f,
        stiffness = 480f,
    )

    fun <T> layoutSpring() = spring<T>(
        dampingRatio = 0.80f,
        stiffness = 380f,
    )
}

internal enum class NexoIconTone(val accent: Color) {
    MODEL(Color(0xFF1D7AFC)),
    MEMORY(Color(0xFFFF9500)),
    AUTOMATION(Color(0xFF7C3AED)),
    TOOL(Color(0xFF00B4D8)),
    SYSTEM(Color(0xFF00C853)),
    DATA(Color(0xFFFF2D78)),
    RISK(Color(0xFFFF3B30)),
}

@Composable
internal fun NexoIconTile(
    icon: ImageVector,
    modifier: Modifier = Modifier,
    tone: NexoIconTone = NexoIconTone.MODEL,
    accentColor: Color? = null,
    enabled: Boolean = true,
    size: Dp = if (LocalNexoSettingsVisuals.current) 24.dp else 38.dp,
    glyphSize: Dp = if (LocalNexoSettingsVisuals.current) 22.dp else 22.dp,
) {
    val colors = MiuixTheme.colorScheme
    val inSettings = LocalNexoSettingsVisuals.current
    val appearance = LocalAppearanceSettings.current
    val dark = colors.surface.luminance() < 0.42f
    val rawAccent = accentColor ?: tone.accent

    val userIconSize = appearance.iconSizeDp.coerceIn(18f, 30f).dp
    val effectiveCanvasSize = if (inSettings) {
        userIconSize
    } else {
        (userIconSize.value * (size.value / 30f).coerceIn(0.85f, 1.35f)).dp
    }
    val cutoutColor = if (dark) Color(0xFF171A22) else Color.White
    val containerSize = if (inSettings) maxOf(26.dp, userIconSize + 2.dp) else maxOf(34.dp, effectiveCanvasSize + 4.dp)

    Box(
        modifier = modifier.size(containerSize),
        contentAlignment = Alignment.Center,
    ) {
        NexoDuotoneCanvasIcon(
            icon = icon,
            accent = rawAccent,
            size = effectiveCanvasSize,
            secondaryAlpha = appearance.iconSecondaryAlpha,
            cutoutColor = cutoutColor,
            enabled = enabled,
            style = appearance.iconStyle,
            vibrancy = appearance.iconVibrancy,
        )
    }
}

/**
 * 高清矢量图标原语：单层硬件加速渲染，避免双层重影发虚与多余离屏图层开销。
 */
@Composable
internal fun NexoSculptedIcon(
    icon: ImageVector,
    contentDescription: String?,
    tint: Color,
    size: Dp,
    modifier: Modifier = Modifier,
    shadowAlpha: Float = 0f,
) {
    Icon(
        imageVector = icon,
        contentDescription = contentDescription,
        tint = tint,
        modifier = modifier.size(size),
    )
}

internal enum class NexoStatusTone { Neutral, Positive, Warning, Danger }

@Composable
internal fun NexoStatusPill(
    text: String,
    modifier: Modifier = Modifier,
    tone: NexoStatusTone = NexoStatusTone.Neutral,
) {
    val color = when (tone) {
        NexoStatusTone.Neutral -> MiuixTheme.colorScheme.onSurfaceVariantSummary
        NexoStatusTone.Positive -> NexoIconTone.SYSTEM.accent
        NexoStatusTone.Warning -> NexoIconTone.MEMORY.accent
        NexoStatusTone.Danger -> MiuixTheme.colorScheme.error
    }
    val container by animateColorAsState(color.copy(alpha = 0.14f), tween(NexoMotion.state, easing = FastOutSlowInEasing), label = "nexo-status-container")
    val border by animateColorAsState(color.copy(alpha = 0.18f), tween(NexoMotion.state, easing = FastOutSlowInEasing), label = "nexo-status-border")
    Box(
        modifier = modifier
            .defaultMinSize(minHeight = NexoUiMetrics.statusMinHeight)
            .clip(RoundedCornerShape(50))
            .background(
                Brush.linearGradient(
                    listOf(container, Color.White.copy(alpha = 0.045f), container.copy(alpha = container.alpha * 0.62f)),
                ),
            )
            .border(0.7.dp, border, RoundedCornerShape(50))
            .padding(horizontal = 9.dp, vertical = 5.dp)
            .semantics { contentDescription = text },
        contentAlignment = Alignment.Center,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Box(
                Modifier
                    .size(5.dp)
                    .clip(RoundedCornerShape(50))
                    .background(color),
            )
            Crossfade(
                targetState = text,
                animationSpec = NexoMotion.standard(),
                label = "nexo-status-content",
            ) { current ->
                Text(
                    text = current,
                    fontSize = NexoTypography.statusSize,
                    lineHeight = NexoTypography.statusLineHeight,
                    fontWeight = FontWeight.Medium,
                    color = color,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
internal fun NexoInteractiveRow(
    interactionSource: MutableInteractionSource,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable RowScope.() -> Unit,
) {
    Row(
        modifier = modifier
            .defaultMinSize(minHeight = NexoUiMetrics.rowMinHeight)
            .nexoPressScale(
                interactionSource = interactionSource,
                enabled = enabled,
                pressedScale = 0.982f,
                label = "nexo-row-press",
            ),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        content = content,
    )
}

/**
 * 全软件统一「物理按键下沉 + Q 弹果冻回跃」压感引擎：
 * 1. 按下瞬间触发高刚度下沉（纵向压缩略大于横向，产生真实硅胶/液态微键果冻形变与 1~1.6dp 键程位移）及清脆触觉微震；
 * 2. 极快轻点（< 65ms）自动补足短促下压冲量再释放，保证快点同样具备肉眼可见的 Q 弹回跃；
 * 3. 松手走低阻尼弹簧自然过冲（~1.035x）后归位，静止态完全卸载 `graphicsLayer`，保持长列表 120Hz 满帧。
 */
@Composable
internal fun Modifier.nexoPressScale(
    interactionSource: MutableInteractionSource,
    enabled: Boolean,
    pressedScale: Float,
    label: String,
): Modifier {
    val appearance = LocalAppearanceSettings.current
    if (!appearance.pressFeedbackEnabled || !enabled) return this
    val tokens = LocalNexoDesignTokens.current
    val isClear = tokens.skin.isGlass && tokens.glassStyle == io.github.mangi.nexo.data.model.AppearanceGlassStyle.CLEAR
    val pressed by interactionSource.collectIsPressedAsState()
    return nexoApplyJellyTransform(
        pressed = pressed,
        pressedScale = if (isClear) (pressedScale * 0.985f).coerceAtLeast(0.84f) else pressedScale,
        extraBouncy = isClear,
        label = label,
    )
}

/**
 * 面向自管点击组件（如设置页 ArrowPreference / SwitchPreference / 列表卡片）的无侵入式 Q 弹触感修饰器：
 * 在 `Initial` 通道旁路观测触摸事件（绝不消费事件），一旦手指滑动超出阈值即刻平滑撤回，不干扰列表滚动；
 * 有效点按或长按则呈现完整的物理按键下沉与 Q 弹过冲回跃。
 */
@Composable
internal fun Modifier.nexoTactileBounce(
    enabled: Boolean = true,
    pressedScale: Float = 0.972f,
    scrollSafe: Boolean = true,
    label: String = "tactile-bounce",
): Modifier {
    val appearance = LocalAppearanceSettings.current
    if (!appearance.pressFeedbackEnabled || !enabled) return this
    var pointerPressed by remember { mutableStateOf(false) }
    val detector = Modifier.pointerInput(enabled, scrollSafe) {
        awaitEachGesture {
            val downEvent = awaitPointerEvent(PointerEventPass.Initial)
            val firstDown = downEvent.changes.firstOrNull { it.pressed } ?: return@awaitEachGesture
            val startPos = firstDown.position
            val slop = viewConfiguration.touchSlop * if (scrollSafe) 0.65f else 1.35f
            pointerPressed = true
            try {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val tracked = event.changes.firstOrNull { it.id == firstDown.id }
                    if (tracked == null || !tracked.pressed) {
                        break
                    }
                    if ((tracked.position - startPos).getDistance() > slop) {
                        pointerPressed = false
                        break
                    }
                }
            } finally {
                pointerPressed = false
            }
        }
    }
    val isClear = LocalNexoDesignTokens.current.let {
        it.skin.isGlass && it.glassStyle == io.github.mangi.nexo.data.model.AppearanceGlassStyle.CLEAR
    }
    return this
        .then(detector)
        .nexoApplyJellyTransform(
            pressed = pointerPressed,
            pressedScale = pressedScale,
            extraBouncy = isClear,
            label = label,
        )
}

@Suppress("UNUSED_PARAMETER")
@Composable
private fun Modifier.nexoApplyJellyTransform(
    pressed: Boolean,
    pressedScale: Float,
    extraBouncy: Boolean,
    label: String,
): Modifier {
    val view = LocalView.current
    val appearance = LocalAppearanceSettings.current
    val progress = remember { Animatable(0f) }
    var everPressed by remember { mutableStateOf(false) }
    var pressDownTimeMs by remember { mutableStateOf(0L) }

    if (pressed || everPressed || progress.isRunning || kotlin.math.abs(progress.value) > 0.0008f) {
        LaunchedEffect(pressed) {
            if (pressed) {
                everPressed = true
                pressDownTimeMs = android.os.SystemClock.uptimeMillis()
                performNexoHaptic(view, appearance, NexoHapticEvent.TAP)
                progress.animateTo(
                    targetValue = 1f,
                    animationSpec = NexoMotion.downPressSpring(),
                )
            } else if (everPressed) {
                val heldMs = android.os.SystemClock.uptimeMillis() - pressDownTimeMs
                val speedScale = appearance.animationSpeedScale.coerceIn(0.5f, 1.5f)
                // 极速轻点时若压缩尚未到位，先补一拍干脆下沉冲量，再释放进自定义阻尼与刚度回跃弹簧
                if (heldMs in 0L..85L && progress.value < 0.72f) {
                    progress.animateTo(
                        targetValue = 0.82f,
                        animationSpec = tween(durationMillis = (42f / speedScale).toInt().coerceIn(22, 75), easing = FastOutSlowInEasing),
                    )
                } else if (heldMs > 160L) {
                    performNexoHaptic(view, appearance, NexoHapticEvent.LONG_PRESS)
                }
                val customDamping = (appearance.springDamping * if (extraBouncy) 0.92f else 1f).coerceIn(0.24f, 0.92f)
                val customStiffness = (appearance.springStiffness * speedScale).coerceIn(180f, 1100f)
                progress.animateTo(
                    targetValue = 0f,
                    animationSpec = spring(
                        dampingRatio = customDamping,
                        stiffness = customStiffness,
                    ),
                )
                everPressed = false
            }
        }
    }

    // 静止态完全卸载 graphicsLayer，杜绝常驻离屏节点损耗
    val bounceMul = LocalAppearanceSettings.current.bounceIntensity.coerceIn(0f, 1.6f)
    if (bounceMul <= 0.02f || (!pressed && !progress.isRunning && kotlin.math.abs(progress.value) < 0.0008f)) {
        return this
    }

    val squish = ((1f - pressedScale) * bounceMul).coerceIn(0.006f, 0.24f)
    return graphicsLayer {
        val p = progress.value
        // 非对称果冻弹性：下压时纵向深压、横向略微饱满，过冲（p < 0）时向上轻盈跃起
        val sx = 1f - p * (squish * 0.76f)
        val sy = 1f - p * (squish * 1.12f)
        val travelPx = (squish * 18f).dp.toPx().coerceIn(0.5.dp.toPx(), 2.2.dp.toPx())
        scaleX = sx.coerceIn(0.76f, 1.12f)
        scaleY = sy.coerceIn(0.74f, 1.14f)
        translationY = (p.coerceIn(-0.40f, 1f)) * travelPx
    }
}

@Composable
internal fun rememberNexoInteractionSource(): MutableInteractionSource = remember { MutableInteractionSource() }

@Composable
internal fun nexoRippleIndication(): androidx.compose.foundation.Indication = LocalIndication.current

/**
 * Shared card finish: delegates to the unified Design System 2.0 optical surface.
 * Works consistently across both chat, tools, capability, and settings surfaces.
 */
@Composable
internal fun Modifier.nexoCardSurface(
    accent: Color = MiuixTheme.colorScheme.primary,
    cornerRadius: Dp = 18.dp,
): Modifier {
    if (LocalNexoSettingsVisuals.current && !LocalNexoDesignTokens.current.skin.isGlass) return this
    return nexoGlassSurface(cornerRadius = cornerRadius, accent = accent)
}

/**
 * 光学画布氛围底色：
 * - 全透晶玻：在单次 `drawWithCache` 内绘制柔和流体光带与清澈明暗梯度，让透镜边缘产生真实折光感；
 * - 柔雾毛玻璃：在单次 `drawWithCache` 内布置温暖/主题柔光晕源，令前景磨砂卡片与弹窗真实透出背后漫射色彩。
 */
@Composable
internal fun Modifier.nexoPageAtmosphere(): Modifier {
    val colors = MiuixTheme.colorScheme
    val tokens = LocalNexoDesignTokens.current
    val appearance = LocalAppearanceSettings.current
    val glass = tokens.skin.isGlass
    val atmosphereStrength = tokens.atmosphereIntensity
    val dark = colors.surface.luminance() < 0.42f
    if (dark && appearance.pureBlackEnabled) {
        return background(Color.Black)
    }
    if (atmosphereStrength <= 0.02f ||
        appearance.performanceMode == io.github.mangi.nexo.data.model.AppearancePerformanceMode.ULTRA_SMOOTH
    ) {
        return background(colors.background)
    }
    if (LocalNexoSettingsVisuals.current && !glass && kotlin.math.abs(appearance.glassOpacityMultiplier - 1f) < 0.03f && atmosphereStrength <= 1.01f) {
        return background(colors.background)
    }
    val clear = glass && tokens.glassStyle == io.github.mangi.nexo.data.model.AppearanceGlassStyle.CLEAR
    val primary = colors.primary
    val secondary = colors.secondary
    val baseBg = colors.background
    return drawWithCache {
        val topBg = if (dark) lerp(baseBg, Color.Black, 0.14f) else lerp(baseBg, Color.White, if (clear) 0.35f else 0.18f)
        val midBg = if (dark) lerp(baseBg, Color(0xFF1A202C), 0.16f) else lerp(baseBg, Color.White, if (clear) 0.72f else 0.50f)
        val botBg = if (dark) lerp(baseBg, Color.Black, 0.22f) else lerp(baseBg, Color(0xFFE2E8F0), 0.16f)
        val base = Brush.verticalGradient(listOf(topBg, midBg, botBg))
        val safeW = size.width.coerceAtLeast(1f)
        val safeH = size.height.coerceAtLeast(1f)
        val safeMin = size.minDimension.coerceAtLeast(1f)
        val firstCenter = Offset(safeW * 0.84f, safeH * 0.14f)
        val firstRadius = (safeMin * 0.72f).coerceAtLeast(1f)
        val firstAlpha = when {
            !glass -> (if (dark) 0.065f else 0.045f) * atmosphereStrength
            clear -> (if (dark) 0.105f else 0.068f) * atmosphereStrength
            else -> (if (dark) 0.095f else 0.060f) * atmosphereStrength
        }.coerceIn(0f, 0.26f)
        val firstGlow = Brush.radialGradient(
            listOf(primary.copy(alpha = firstAlpha), Color.Transparent),
            center = firstCenter,
            radius = firstRadius,
        )
        val secondCenter = Offset(safeW * 0.16f, safeH * 0.80f)
        val secondRadius = (safeMin * 0.70f).coerceAtLeast(1f)
        val secondColor = secondary
        val secondAlpha = when {
            !glass -> (if (dark) 0.055f else 0.038f) * atmosphereStrength
            clear -> (if (dark) 0.085f else 0.054f) * atmosphereStrength
            else -> (if (dark) 0.075f else 0.064f) * atmosphereStrength
        }.coerceIn(0f, 0.24f)
        val secondGlow = Brush.radialGradient(
            listOf(secondColor.copy(alpha = secondAlpha), Color.Transparent),
            center = secondCenter,
            radius = secondRadius,
        )
        onDrawWithContent {
            drawRect(base)
            if (firstAlpha > 0.004f) {
                drawCircle(firstGlow, radius = firstRadius, center = firstCenter)
            }
            if (secondAlpha > 0.004f) {
                drawCircle(secondGlow, radius = secondRadius, center = secondCenter)
            }
            drawContent()
        }
    }
}
