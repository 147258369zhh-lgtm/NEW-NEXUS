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
import io.github.mangi.nexo.ui.app.LocalNexoThemeTokens
import top.yukonga.miuix.kmp.theme.LocalContentColor
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** 长列表保持逐项组合，仅对分组首尾绘制连续圆角；使用零 Shader 路径并同步支持全软件透度与圆角曲率。 */
@Composable
internal fun NexoPreferenceGroupItem(
    isFirst: Boolean,
    isLast: Boolean,
    modifier: Modifier = Modifier,
    hasLeadingIcon: Boolean = false,
    content: @Composable () -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    val settings = LocalNexoSettingsVisuals.current
    val tokens = LocalNexoDesignTokens.current
    val themeTokens = LocalNexoThemeTokens.current
    val appearance = LocalAppearanceSettings.current
    val opacityMul = appearance.glassOpacityMultiplier
    val glass = themeTokens.isGlass
    val clear = glass && themeTokens.glassStyle == AppearanceGlassStyle.CLEAR
    val dark = themeTokens.isDark
    val radius = themeTokens.radius.card
    val classicAlpha = if (opacityMul >= 0.99f) 1f else opacityMul.coerceIn(0.20f, 1f)
    val surfaceColor = when {
        glass -> themeTokens.surface.card
        dark && appearance.pureBlackEnabled -> Color(0xFF14161D).copy(alpha = classicAlpha)
        settings -> settingsCardColor().copy(alpha = classicAlpha)
        else -> themeTokens.surface.card.copy(alpha = classicAlpha)
    }
    val edgeColor = when {
        !glass && tokens.borderIntensity <= 1.05f -> Color.Transparent
        tokens.borderIntensity <= 0.02f -> Color.Transparent
        dark -> Color.White.copy(alpha = ((if (glass) 0.14f else 0.08f) * tokens.borderIntensity).coerceIn(0f, 0.65f))
        else -> (if (glass) Color.White else Color(0xFF0F172A)).copy(
            alpha = ((if (glass) (if (clear) 0.68f else 0.56f) else 0.06f) * tokens.borderIntensity).coerceIn(0f, 0.95f),
        )
    }
    val dividerColor = themeTokens.border.dividerColor
    val dividerInsetMode = appearance.dividerInsetMode
    val dividerThickness = themeTokens.border.dividerThickness
    val horizontalMargin = themeTokens.spacing.pageHorizontal
    val dividerStartInset = resolveSettingsDividerStartInset(
        insetMode = dividerInsetMode,
        hasIcon = hasLeadingIcon,
        iconSizeDp = appearance.iconSizeDp,
    )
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
                    if ((settings || glass) && !isFirst && dividerInsetMode != AppearanceDividerInset.HIDDEN && dividerColor.alpha > 0.002f) {
                        val startX = dividerStartInset.toPx()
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
