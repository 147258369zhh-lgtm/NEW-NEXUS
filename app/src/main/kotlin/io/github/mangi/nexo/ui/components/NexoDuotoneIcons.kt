package io.github.mangi.nexo.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.mangi.nexo.data.model.AppearanceIconStyle
import io.github.mangi.nexo.ui.app.LocalNexoThemeTokens
import top.yukonga.miuix.kmp.basic.Icon

@Immutable
internal data class DuotoneDrawColors(
    val topAccent: Color,
    val midStopAccent: Color,
    val bottomAccent: Color,
    val mid: Color,
    val secondary: Color,
    val shadow: Color,
    val cutout: Color,
    val rimHighlightAlpha: Float,
)

internal fun buildSmoothFourPointStar(cx: Float, cy: Float, r: Float, waistRatio: Float = 0.24f): Path = Path().apply {
    val k = r * waistRatio
    moveTo(cx, cy - r)
    cubicTo(cx + k * 0.45f, cy - k, cx + k, cy - k * 0.45f, cx + r, cy)
    cubicTo(cx + k, cy + k * 0.45f, cx + k * 0.45f, cy + k, cx, cy + r)
    cubicTo(cx - k * 0.45f, cy + k, cx - k, cy + k * 0.45f, cx - r, cy)
    cubicTo(cx - k, cy - k * 0.45f, cx - k * 0.45f, cy - k, cx, cy - r)
    close()
}

/**
 * OPPO ColorOS 16-grade crisp flat vector icon renderer:
 * - Renders official Material Rounded `ImageVector` glyphs directly on a razor-sharp 24dp optical grid
 *   with zero crude hand-drawn Canvas blobs, zero muddy drop shadows, and zero fake white rim strokes.
 * - Applies a restrained 2-stop vertical/diagonal ColorOS micro-gradient via offscreen `BlendMode.SrcIn`
 *   so anti-aliased Bezier edges stay crystal-clear at 20–24dp.
 */
@Suppress("UNUSED_PARAMETER")
@Composable
internal fun NexoDuotoneCanvasIcon(
    icon: ImageVector,
    accent: Color,
    size: Dp,
    secondaryAlpha: Float = 0.45f,
    cutoutColor: Color = Color.White,
    enabled: Boolean = true,
    style: AppearanceIconStyle = AppearanceIconStyle.DUOTONE,
    vibrancy: Float = 1.35f,
    modifier: Modifier = Modifier,
) {
    val isDark = LocalNexoThemeTokens.current.isDark
    val paintSpec = remember(accent, isDark, enabled, style, vibrancy, secondaryAlpha) {
        resolveColorOsIconPaintSpec(
            accent = accent,
            isDark = isDark,
            enabled = enabled,
            style = style,
            vibrancy = vibrancy,
            secondaryAlpha = secondaryAlpha,
        )
    }

    if (paintSpec.badgeFillAlpha > 0.005f) {
        val badgeCorner = (size * 0.30f).coerceIn(7.dp, 12.dp)
        val glyphSize = (size * 0.72f).coerceIn(15.dp, size)
        val badgeShape = remember(badgeCorner) { RoundedCornerShape(badgeCorner) }
        Box(
            modifier = modifier
                .size(size)
                .clip(badgeShape)
                .background(paintSpec.softTintColor, badgeShape),
            contentAlignment = Alignment.Center,
        ) {
            ColorOsVectorGlyph(
                icon = icon,
                size = glyphSize,
                paintSpec = paintSpec,
            )
        }
    } else {
        ColorOsVectorGlyph(
            icon = icon,
            size = size,
            paintSpec = paintSpec,
            modifier = modifier,
        )
    }
}

@Composable
private fun ColorOsVectorGlyph(
    icon: ImageVector,
    size: Dp,
    paintSpec: ColorOsIconPaintSpec,
    modifier: Modifier = Modifier,
) {
    if (paintSpec.topColor == paintSpec.bottomColor) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = paintSpec.bottomColor,
            modifier = modifier.size(size),
        )
        return
    }
    val gradientMod = remember(paintSpec) {
        Modifier
            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
            .drawWithCache {
                val safeW = this.size.width.coerceAtLeast(1f)
                val safeH = this.size.height.coerceAtLeast(1f)
                val brush = if (paintSpec.diagonalGradient) {
                    Brush.linearGradient(
                        colors = listOf(paintSpec.topColor, paintSpec.bottomColor),
                        start = Offset(safeW * 0.14f, 0f),
                        end = Offset(safeW * 0.86f, safeH),
                    )
                } else {
                    Brush.verticalGradient(
                        colors = listOf(paintSpec.topColor, paintSpec.bottomColor),
                        startY = 0f,
                        endY = safeH,
                    )
                }
                onDrawWithContent {
                    drawContent()
                    drawRect(brush = brush, blendMode = BlendMode.SrcIn)
                }
            }
    }
    Icon(
        imageVector = icon,
        contentDescription = null,
        tint = Color.White,
        modifier = modifier
            .size(size)
            .then(gradientMod),
    )
}
