package io.github.mangi.nexo.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.dp
import io.github.mangi.nexo.data.model.AppearanceGlassStyle
import io.github.mangi.nexo.ui.app.LocalNexoDesignTokens
import top.yukonga.miuix.kmp.basic.CardDefaults
import top.yukonga.miuix.kmp.squircle.squircleSurface
import top.yukonga.miuix.kmp.theme.LocalContentColor
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** 长列表保持逐项组合，仅对分组首尾绘制连续圆角；自动继承全软件玻璃透明材质与 16dp 边距标尺。 */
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
    val glass = tokens.skin.isGlass
    val clear = glass && tokens.glassStyle == AppearanceGlassStyle.CLEAR
    val dark = colors.surface.luminance() < 0.42f
    val radius = if (glass) 18.dp else CardDefaults.CornerRadius
    val surfaceColor = when {
        glass -> if (dark) {
            Color(0xFF1A1C24).copy(alpha = if (clear) 0.56f else 0.78f)
        } else {
            Color.White.copy(alpha = if (clear) 0.62f else 0.80f)
        }
        settings -> settingsCardColor()
        else -> colors.surfaceContainer
    }
    val dividerColor = when {
        glass && dark -> Color.White.copy(alpha = 0.08f)
        glass -> Color.Black.copy(alpha = 0.055f)
        else -> colors.outline
    }
    val surface = if (isFirst || isLast) {
        Modifier.squircleSurface(
            color = surfaceColor,
            topStart = if (isFirst) radius else 0.dp,
            topEnd = if (isFirst) radius else 0.dp,
            bottomStart = if (isLast) radius else 0.dp,
            bottomEnd = if (isLast) radius else 0.dp,
        )
    } else {
        Modifier.background(surfaceColor)
    }
    CompositionLocalProvider(LocalContentColor provides colors.onSurfaceContainer) {
        Column(
            modifier = modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(bottom = if (isLast) { if (settings) 8.dp else 12.dp } else 0.dp)
                .then(surface)
                .drawBehind {
                    if ((settings || glass) && !isFirst) drawLine(dividerColor,
                        Offset(48.dp.toPx(), 0f), Offset(size.width - 16.dp.toPx(), 0f), 0.5.dp.toPx())
                },
        ) {
            content()
        }
    }
}
