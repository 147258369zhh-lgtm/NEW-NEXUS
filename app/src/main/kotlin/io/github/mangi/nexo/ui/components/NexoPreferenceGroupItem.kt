package io.github.mangi.nexo.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.dp
import io.github.mangi.nexo.data.model.AppearanceDividerInset
import io.github.mangi.nexo.data.model.AppearanceGlassStyle
import io.github.mangi.nexo.ui.app.LocalAppearanceSettings
import io.github.mangi.nexo.ui.app.LocalNexoDesignTokens
import top.yukonga.miuix.kmp.basic.CardDefaults
import top.yukonga.miuix.kmp.theme.LocalContentColor
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** 长列表保持逐项组合，仅对分组首尾绘制连续圆角；使用零 Shader 路径并同步支持全软件透度与圆角曲率。 */
@Composable
internal fun NexoPreferenceGroupItem(
    isFirst: Boolean,
    isLast: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    val settings = LocalNexoSettingsVisuals.current
    val tokens = LocalNexoDesignTokens.current
    val appearance = LocalAppearanceSettings.current.normalized()
    val opacityMul = appearance.glassOpacityMultiplier
    val glass = tokens.skin.isGlass
    val clear = glass && tokens.glassStyle == AppearanceGlassStyle.CLEAR
    val dark = colors.surface.luminance() < 0.42f
    val radius = (if (glass) 22.dp else 14.dp).scaledNexoCorner(tokens.cornerRadiusScale)
    val classicAlpha = if (opacityMul >= 0.99f) 1f else opacityMul.coerceIn(0.20f, 1f)
    val surfaceColor = when {
        glass -> if (dark) {
            Color(0xFF1A1C24).copy(alpha = ((if (clear) 0.34f else 0.62f) * opacityMul).coerceIn(0.06f, 0.94f))
        } else {
            Color.White.copy(alpha = ((if (clear) 0.44f else 0.72f) * opacityMul).coerceIn(0.08f, 0.95f))
        }
        settings -> settingsCardColor().copy(alpha = classicAlpha)
        else -> colors.surfaceContainer.copy(alpha = classicAlpha)
    }
    val edgeColor = when {
        !glass && tokens.borderIntensity <= 1.05f -> Color.Transparent
        tokens.borderIntensity <= 0.02f -> Color.Transparent
        dark -> Color.White.copy(alpha = ((if (glass) 0.14f else 0.08f) * tokens.borderIntensity).coerceIn(0f, 0.65f))
        else -> (if (glass) Color.White else Color(0xFF0F172A)).copy(
            alpha = ((if (glass) (if (clear) 0.68f else 0.56f) else 0.06f) * tokens.borderIntensity).coerceIn(0f, 0.95f),
        )
    }
    val dividerScale = appearance.dividerAlphaScale.coerceIn(0f, 1.8f)
    val baseDividerAlpha = when {
        glass && dark -> 0.08f
        glass -> 0.06f
        dark -> 0.10f
        else -> 0.07f
    }
    val dividerColor = (if (dark) Color.White else if (glass) Color(0xFF0F172A) else Color.Black)
        .copy(alpha = (baseDividerAlpha * dividerScale).coerceIn(0f, 0.38f))
    val dividerInsetMode = appearance.dividerInsetMode
    val dividerThickness = appearance.dividerThicknessDp.coerceIn(0.3f, 1.5f).dp
    val horizontalMargin = appearance.cardHorizontalMarginDp.coerceIn(8f, 24f).dp
    val shape = remember(isFirst, isLast, radius) {
        if (isFirst || isLast) {
            NexoSmoothShape(
                topStart = if (isFirst) radius else 0.dp,
                topEnd = if (isFirst) radius else 0.dp,
                bottomStart = if (isLast) radius else 0.dp,
                bottomEnd = if (isLast) radius else 0.dp,
            )
        } else {
            null
        }
    }
    val surface = if (shape != null) {
        Modifier
            .clip(shape)
            .background(surfaceColor, shape)
            .then(
                if (isFirst && isLast && edgeColor.alpha > 0.005f) {
                    Modifier.border(0.6.dp, edgeColor, shape)
                } else {
                    Modifier
                },
            )
    } else {
        Modifier.background(surfaceColor)
    }
    CompositionLocalProvider(LocalContentColor provides colors.onSurfaceContainer) {
        Column(
            modifier = modifier
                .fillMaxWidth()
                .padding(horizontal = horizontalMargin)
                .padding(bottom = if (isLast) ((if (settings) 8f else 12f) * appearance.cardSpacingScale).dp else 0.dp)
                .then(surface)
                .drawBehind {
                    val strokePx = 0.6.dp.toPx()
                    if (!(isFirst && isLast) && edgeColor.alpha > 0.005f) {
                        drawLine(edgeColor, Offset(strokePx * 0.5f, 0f), Offset(strokePx * 0.5f, size.height), strokePx)
                        drawLine(edgeColor, Offset(size.width - strokePx * 0.5f, 0f), Offset(size.width - strokePx * 0.5f, size.height), strokePx)
                        if (isFirst) {
                            drawLine(edgeColor, Offset(radius.toPx(), strokePx * 0.5f), Offset((size.width - radius.toPx()).coerceAtLeast(0f), strokePx * 0.5f), strokePx)
                        }
                        if (isLast) {
                            drawLine(edgeColor, Offset(radius.toPx(), size.height - strokePx * 0.5f), Offset((size.width - radius.toPx()).coerceAtLeast(0f), size.height - strokePx * 0.5f), strokePx)
                        }
                    }
                    if ((settings || glass) && !isFirst && dividerInsetMode != AppearanceDividerInset.HIDDEN && dividerColor.alpha > 0.004f) {
                        val startX = if (dividerInsetMode == AppearanceDividerInset.FULL_BLEED) 16.dp.toPx() else 54.dp.toPx()
                        drawLine(
                            dividerColor,
                            Offset(startX, 0f),
                            Offset((size.width - 16.dp.toPx()).coerceAtLeast(0f), 0f),
                            dividerThickness.toPx(),
                        )
                    }
                },
        ) {
            content()
        }
    }
}
