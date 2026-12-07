package io.github.zhh_lgtm.nexo.ui.foundation

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import top.yukonga.miuix.kmp.basic.Switch
import top.yukonga.miuix.kmp.basic.SwitchColors
import top.yukonga.miuix.kmp.basic.SwitchDefaults

/**
 * Inset hairline divider reading thickness and alpha-scaled color directly from [LocalNexoThemeTokens].
 * Skips drawing when the resolved color alpha is effectively zero.
 */
@Composable
fun NexoHairlineDivider(
    modifier: Modifier = Modifier,
    startInset: Dp = 0.dp,
    endInset: Dp = 0.dp,
    color: Color = LocalNexoThemeTokens.current.border.dividerColor,
    thickness: Dp = LocalNexoThemeTokens.current.border.dividerThickness,
) {
    if (color.alpha <= 0.002f) return
    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = startInset, end = endInset)
            .height(thickness)
            .background(color),
    )
}

/** Computes a concentric inner corner radius for a child nested by [inset] inside [outer]. */
fun concentricCornerRadius(outer: Dp, inset: Dp): Dp = (outer - inset).coerceAtLeast(6.dp)

/** Scales a base corner radius once by the global corner scale with a 4dp floor. */
fun resolveNexoCornerRadius(baseCornerRadius: Dp, cornerRadiusScale: Float): Dp =
    (baseCornerRadius * cornerRadiusScale.coerceIn(0.55f, 1.50f)).coerceAtLeast(4.dp)

/** Scales a button corner radius once by the global corner scale and button corner scale. */
fun resolveNexoButtonCornerRadius(
    baseCornerRadius: Dp,
    cornerRadiusScale: Float,
    buttonCornerScale: Float,
): Dp = (
    baseCornerRadius.value *
        cornerRadiusScale.coerceIn(0.55f, 1.50f) *
        buttonCornerScale.coerceIn(0.40f, 1.60f)
    ).dp.coerceAtLeast(4.dp)

/** Scales a button minimum height once by the user button height scale. */
fun resolveNexoButtonMinHeight(
    baseMinHeight: Dp,
    buttonHeightScale: Float,
): Dp = (baseMinHeight.value * buttonHeightScale.coerceIn(0.82f, 1.22f)).dp

/** Scales an input field corner radius once by global corner scale and input corner scale. */
fun resolveNexoFieldCornerRadius(
    baseCornerRadius: Dp,
    cornerRadiusScale: Float,
    inputCornerScale: Float,
): Dp = (
    baseCornerRadius.value *
        cornerRadiusScale.coerceIn(0.55f, 1.50f) *
        inputCornerScale.coerceIn(0.50f, 1.50f)
    ).dp.coerceAtLeast(4.dp)

/** Applies the user's `switchScale` strictly in draw phase without triggering layout churn. */
@Composable
fun Modifier.nexoSwitchScale(): Modifier {
    val scale = LocalAppearanceSettings.current.switchScale.coerceIn(0.82f, 1.18f)
    if (abs(scale - 1f) < 0.005f) return this
    return graphicsLayer {
        scaleX = scale
        scaleY = scale
    }
}

/** Theme-aware Miuix switch wrapper that honors [LocalAppearanceSettings.switchScale] in draw phase. */
@Composable
fun NexoTokenSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    colors: SwitchColors = SwitchDefaults.switchColors(),
) {
    Switch(
        checked = checked,
        onCheckedChange = onCheckedChange,
        modifier = modifier.nexoSwitchScale(),
        enabled = enabled,
        colors = colors,
    )
}

/**
 * Shared token-driven card surface for `ui-*` feature modules so cards automatically adopt Classic
 * and Liquid Glass fills, specular catchlights, hairlines, and scaled corner radii without depending on `:app`.
 */
@Composable
fun Modifier.nexoTokenCardSurface(
    cornerRadius: Dp = Dp.Unspecified,
    elevated: Boolean = false,
): Modifier {
    val tokens = LocalNexoThemeTokens.current
    val resolvedRadius = if (cornerRadius == Dp.Unspecified) {
        tokens.radius.card
    } else {
        cornerRadius.coerceAtLeast(4.dp)
    }
    val shape = remember(resolvedRadius) { RoundedCornerShape(resolvedRadius) }
    val fillColor = if (elevated) tokens.surface.cardElevated else tokens.surface.card
    val borderColor = tokens.border.hairlineColor
    val borderWidth = tokens.border.hairlineWidth
    val isGlass = tokens.isGlass
    val specularTop = tokens.border.specularTop
    val specularMid = tokens.border.specularMid
    val specularBottom = tokens.border.specularBottom
    val specularWidth = tokens.glass.specularWidth
    val topSheenAlpha = tokens.border.topSheenAlpha
    return this
        .clip(shape)
        .drawWithCache {
            val safeW = size.width.coerceAtLeast(1f)
            val safeH = size.height.coerceAtLeast(1f)
            val radiusPx = resolvedRadius.toPx().coerceAtMost(size.minDimension * 0.5f)
            val cr = CornerRadius(radiusPx)
            val outerPx = borderWidth.toPx()
            val innerPx = specularWidth.toPx()
            val insetPx = outerPx + innerPx * 0.5f
            val innerCr = CornerRadius((radiusPx - insetPx).coerceAtLeast(0f))
            val topSheen = if (isGlass) {
                Brush.verticalGradient(
                    listOf(Color.White.copy(alpha = topSheenAlpha), Color.Transparent),
                    startY = 0f,
                    endY = (safeH * 0.36f).coerceAtLeast(1f),
                )
            } else {
                null
            }
            val specularBrush = if (isGlass) {
                Brush.linearGradient(
                    listOf(specularTop, specularMid, specularBottom),
                    start = Offset.Zero,
                    end = Offset(safeW, safeH),
                )
            } else {
                null
            }
            val outerTopLeft = Offset(outerPx * 0.5f, outerPx * 0.5f)
            val outerSize = Size((size.width - outerPx).coerceAtLeast(0f), (size.height - outerPx).coerceAtLeast(0f))
            val outerStroke = Stroke(width = outerPx)
            val innerTopLeft = Offset(insetPx, insetPx)
            val innerSize = Size((size.width - insetPx * 2f).coerceAtLeast(0f), (size.height - insetPx * 2f).coerceAtLeast(0f))
            val innerStroke = Stroke(width = innerPx)
            onDrawWithContent {
                drawRoundRect(color = fillColor, cornerRadius = cr)
                if (topSheen != null) {
                    drawRoundRect(brush = topSheen, cornerRadius = cr)
                }
                drawContent()
                if (borderColor.alpha > 0.004f) {
                    drawRoundRect(
                        color = borderColor,
                        topLeft = outerTopLeft,
                        size = outerSize,
                        cornerRadius = cr,
                        style = outerStroke,
                    )
                }
                if (specularBrush != null && specularTop.alpha > 0.004f) {
                    drawRoundRect(
                        brush = specularBrush,
                        topLeft = innerTopLeft,
                        size = innerSize,
                        cornerRadius = innerCr,
                        style = innerStroke,
                    )
                }
            }
        }
}

/** Shared nested well / inset tile surface reading directly from [LocalNexoThemeTokens]. */
@Composable
fun Modifier.nexoTokenWellSurface(
    cornerRadius: Dp = Dp.Unspecified,
    fillColor: Color = Color.Unspecified,
): Modifier {
    val tokens = LocalNexoThemeTokens.current
    val resolvedRadius = if (cornerRadius == Dp.Unspecified) {
        tokens.radius.sm
    } else {
        cornerRadius.coerceAtLeast(4.dp)
    }
    val resolvedFill = if (fillColor != Color.Unspecified) fillColor else tokens.surface.nestedWell
    val shape = remember(resolvedRadius) { RoundedCornerShape(resolvedRadius) }
    return this
        .clip(shape)
        .background(resolvedFill, shape)
        .border(tokens.border.hairlineWidth, tokens.border.hairlineColor, shape)
}
