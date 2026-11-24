package io.github.mangi.nexo.ui.components

import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.mangi.nexo.ui.app.LocalAppearanceSettings
import io.github.mangi.nexo.ui.app.LocalNexoDesignTokens
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** Shared spacing and motion values for the unified Design System 2.0. */
internal object NexoUiMetrics {
    val pageHorizontal = 16.dp
    val cardPadding = 16.dp
    val groupGap = 12.dp
    val cardGap = 8.dp
    val rowMinHeight = 56.dp
    val iconTile = 32.dp
    val iconGlyph = 18.dp
    val iconCorner = 10.dp
    val statusMinHeight = 28.dp
}

internal object NexoTypography {
    val sectionSize = 13.sp
    val sectionLineHeight = 18.sp
    val rowTitleSize = 16.sp
    val rowTitleLineHeight = 22.sp
    val valueSize = 14.sp
    val valueLineHeight = 20.sp
    val statusSize = 12.sp
    val statusLineHeight = 16.sp
    val supportingSize = 12.sp
    val supportingLineHeight = 18.sp
    val metricValueSize = 24.sp
    val metricValueLineHeight = 30.sp
}

internal object NexoMotion {
    const val press = 90
    const val state = 180
    const val content = 220
    const val card = 260
    const val chart = 420

    fun <T> standard(duration: Int = state) = tween<T>(
        durationMillis = duration,
        easing = FastOutSlowInEasing,
    )

    fun <T> pressSpring() = spring<T>(
        dampingRatio = 0.76f,
        stiffness = 540f,
    )

    /** 液态玻璃水滴弹性弹簧（轻盈Q弹、微幅回弹）。 */
    fun <T> liquidSpring() = spring<T>(
        dampingRatio = 0.66f,
        stiffness = 460f,
    )

    /** 柔雾毛玻璃拟态触感弹簧（稳润扎实、贴合按压）。 */
    fun <T> frostedSpring() = spring<T>(
        dampingRatio = 0.84f,
        stiffness = 440f,
    )

    fun <T> fluidSpring() = spring<T>(
        dampingRatio = 0.80f,
        stiffness = 420f,
    )

    fun <T> overlaySpring() = spring<T>(
        dampingRatio = 0.86f,
        stiffness = 480f,
    )

    fun <T> layoutSpring() = spring<T>(
        dampingRatio = 0.88f,
        stiffness = 380f,
    )
}

internal enum class NexoIconTone(val accent: Color) {
    MODEL(Color(0xFF3C8CFF)),
    MEMORY(Color(0xFFFFB13B)),
    AUTOMATION(Color(0xFF8B6CFF)),
    TOOL(Color(0xFF24BFD4)),
    SYSTEM(Color(0xFF27C47B)),
    DATA(Color(0xFFFF60A8)),
    RISK(Color(0xFFFF5C72)),
}

@Composable
internal fun NexoIconTile(
    icon: ImageVector,
    modifier: Modifier = Modifier,
    tone: NexoIconTone = NexoIconTone.MODEL,
    accentColor: Color? = null,
    enabled: Boolean = true,
    size: Dp = if (LocalNexoSettingsVisuals.current) 26.dp else 40.dp,
    glyphSize: Dp = if (LocalNexoSettingsVisuals.current) 21.dp else 21.dp,
) {
    val colors = MiuixTheme.colorScheme
    val inSettings = LocalNexoSettingsVisuals.current
    val dark = colors.surface.luminance() < 0.42f
    val glass = LocalNexoDesignTokens.current.skin.isGlass
    val accent = accentColor ?: tone.accent
    val tint = if (enabled) accent else colors.disabledOnSecondaryVariant

    // 设置项内部去掉方形底座与背景块，只保留居中清晰的轻立体图标，排布更通透高级。
    if (inSettings) {
        Box(
            modifier = modifier.size(size),
            contentAlignment = Alignment.Center,
        ) {
            NexoSculptedIcon(
                icon = icon,
                contentDescription = null,
                tint = tint,
                size = glyphSize,
                shadowAlpha = if (enabled) 0.14f else 0f,
            )
        }
        return
    }

    val backingFill = if (dark) {
        Color(0xFF232631).copy(alpha = if (glass) 0.84f else 0.94f)
    } else {
        Color.White.copy(alpha = if (glass) 0.88f else 0.98f)
    }
    val gradientColors = if (enabled) {
        listOf(
            accent.copy(alpha = if (dark) 0.28f else 0.18f),
            accent.copy(alpha = if (dark) 0.10f else 0.05f),
        )
    } else {
        listOf(
            colors.onSurface.copy(alpha = 0.06f),
            colors.onSurface.copy(alpha = 0.02f),
        )
    }
    val rimBrush = Brush.linearGradient(
        listOf(
            Color.White.copy(alpha = if (dark) 0.30f else 0.90f),
            accent.copy(alpha = if (enabled) (if (dark) 0.32f else 0.26f) else 0.08f),
        ),
    )
    Box(
        modifier = modifier
            .size(size)
            .shadow(
                elevation = if (enabled) 1.5.dp else 0.dp,
                shape = CircleShape,
                clip = false,
                ambientColor = accent.copy(alpha = if (dark) 0.18f else 0.10f),
                spotColor = accent.copy(alpha = if (dark) 0.22f else 0.14f),
            )
            .clip(CircleShape)
            .background(backingFill, CircleShape)
            .background(Brush.linearGradient(gradientColors), CircleShape)
            .border(width = 0.75.dp, brush = rimBrush, shape = CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        NexoSculptedIcon(
            icon = icon,
            contentDescription = null,
            tint = tint,
            size = glyphSize,
            shadowAlpha = if (enabled) 0.20f else 0f,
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
 * 轻量级按钮与卡片物理压感引擎：
 * 液态玻璃使用微弹水滴弹簧，柔雾毛玻璃使用沉稳拟态压感；动画状态仅在图层阶段解包读取，零重组消耗。
 */
@Composable
internal fun Modifier.nexoPressScale(
    interactionSource: MutableInteractionSource,
    enabled: Boolean,
    pressedScale: Float,
    label: String,
): Modifier {
    val feedbackEnabled = LocalAppearanceSettings.current.pressFeedbackEnabled
    if (!feedbackEnabled || !enabled) return this
    val tokens = LocalNexoDesignTokens.current
    val isClear = tokens.skin.isGlass && tokens.glassStyle == io.github.mangi.nexo.data.model.AppearanceGlassStyle.CLEAR
    val pressed by interactionSource.collectIsPressedAsState()
    val haptic = LocalHapticFeedback.current
    var wasPressed by remember(interactionSource) { mutableStateOf(false) }
    LaunchedEffect(pressed) {
        if (pressed && !wasPressed) {
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        }
        wasPressed = pressed
    }
    val scaleState = animateFloatAsState(
        targetValue = if (pressed) {
            if (isClear) (pressedScale * 0.99f).coerceAtLeast(0.88f) else pressedScale
        } else {
            1f
        },
        animationSpec = if (isClear) NexoMotion.liquidSpring() else NexoMotion.pressSpring(),
        label = label,
    )
    return graphicsLayer {
        val currentScale = scaleState.value
        scaleX = currentScale
        scaleY = currentScale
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
    val glass = tokens.skin.isGlass
    if (LocalNexoSettingsVisuals.current && !glass) return background(colors.background)
    val appearance = LocalAppearanceSettings.current
    val dark = colors.surface.luminance() < 0.42f
    val clear = glass && tokens.glassStyle == io.github.mangi.nexo.data.model.AppearanceGlassStyle.CLEAR
    val primary = colors.primary
    val secondary = colors.secondary
    return drawWithCache {
        val base = Brush.verticalGradient(
            listOf(
                when {
                    glass && clear && !dark -> Color(0xFFF5F6F8)
                    glass && !dark -> Color(0xFFF3F3F6)
                    glass && dark -> Color(0xFF0A0B0E)
                    else -> colors.surface
                },
                when {
                    glass && clear && !dark -> Color(0xFFFFFFFF)
                    glass && !dark -> Color(0xFFF8F8FA)
                    glass && dark -> Color(0xFF111318)
                    else -> colors.surfaceContainer.copy(alpha = if (dark) 0.24f else 0.35f)
                },
                when {
                    glass && clear && !dark -> Color(0xFFF1F3F6)
                    glass && !dark -> Color(0xFFEEEEF2)
                    glass && dark -> Color(0xFF090A0D)
                    else -> colors.surface
                },
            ),
        )
        val safeW = size.width.coerceAtLeast(1f)
        val safeH = size.height.coerceAtLeast(1f)
        val safeMin = size.minDimension.coerceAtLeast(1f)
        // 纯净中性丝绸流光带 & 柔雾暖珠漫射光源（彻底去除高饱和度蓝底）
        val ribbonBrush = Brush.linearGradient(
            listOf(
                Color.Transparent,
                if (clear) {
                    Color.White.copy(alpha = if (dark) 0.045f else 0.36f)
                } else {
                    Color(0xFFF3AA78).copy(alpha = if (dark) 0.065f else 0.060f)
                },
                if (clear) {
                    primary.copy(alpha = if (dark) 0.065f else 0.032f)
                } else {
                    Color.White.copy(alpha = if (dark) 0.035f else 0.22f)
                },
                Color.Transparent,
            ),
            start = Offset(0f, safeH * 0.18f),
            end = Offset(safeW, safeH * 0.78f),
        )
        val firstCenter = Offset(safeW * 0.86f, safeH * 0.16f)
        val firstRadius = (safeMin * 0.76f).coerceAtLeast(1f)
        val firstGlow = Brush.radialGradient(
            listOf(
                when {
                    !glass -> primary.copy(alpha = if (dark) 0.04f else 0.02f)
                    clear -> primary.copy(alpha = if (dark) 0.09f else 0.045f)
                    else -> primary.copy(alpha = if (dark) 0.08f else 0.038f)
                },
                Color.Transparent,
            ),
            center = firstCenter,
            radius = firstRadius,
        )
        val secondCenter = Offset(safeW * 0.14f, safeH * 0.78f)
        val secondRadius = (safeMin * 0.74f).coerceAtLeast(1f)
        val secondGlow = Brush.radialGradient(
            listOf(
                when {
                    !glass -> secondary.copy(alpha = if (dark) 0.03f else 0.015f)
                    clear -> secondary.copy(alpha = if (dark) 0.07f else 0.035f)
                    else -> Color(0xFFF5A974).copy(alpha = if (dark) 0.07f else 0.075f)
                },
                Color.Transparent,
            ),
            center = secondCenter,
            radius = secondRadius,
        )
        val zenithCenter = Offset(safeW * 0.24f, safeH * 0.04f)
        val zenithRadius = (safeMin * 0.68f).coerceAtLeast(1f)
        val zenithGlow = Brush.radialGradient(
            listOf(
                Color.White.copy(alpha = if (dark) 0.045f else (if (clear) 0.38f else 0.28f)),
                Color.Transparent,
            ),
            center = zenithCenter,
            radius = zenithRadius,
        )
        onDrawWithContent {
            if (glass) {
                if (dark && appearance.monetEnabled && appearance.pureBlackEnabled) {
                    drawRect(colors.surface)
                } else {
                    drawRect(base)
                    drawRect(ribbonBrush)
                    drawCircle(firstGlow, radius = firstRadius, center = firstCenter)
                    drawCircle(secondGlow, radius = secondRadius, center = secondCenter)
                    drawCircle(zenithGlow, radius = zenithRadius, center = zenithCenter)
                }
            } else {
                drawRect(base)
                drawRect(ribbonBrush)
                drawCircle(firstGlow, radius = firstRadius, center = firstCenter)
                drawCircle(secondGlow, radius = secondRadius, center = secondCenter)
            }
            drawContent()
        }
    }
}
