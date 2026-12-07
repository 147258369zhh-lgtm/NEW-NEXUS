package io.github.mangi.nexo.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import io.github.mangi.nexo.data.model.AppearanceGlassStyle
import io.github.mangi.nexo.ui.app.LocalNexoDesignTokens
import io.github.mangi.nexo.ui.app.LocalNexoThemeTokens
import top.yukonga.miuix.kmp.blur.LayerBackdrop
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 为玻璃皮肤下的顶栏分配实时采样画布；经典皮肤直接走零 FBO 纯色表层，
 * 禁用模糊、低内存或软件画布环境自动安全关闭，消除全屏离屏拷屏开销。
 */
@Composable
internal fun rememberTopBarBackdrop(skipCapture: Boolean = false): LayerBackdrop? {
    if (skipCapture) return null
    val tokens = LocalNexoDesignTokens.current
    if (!tokens.skin.isGlass) return null
    val glassPolicy = rememberGlassRenderPolicy()
    return if (glassPolicy.sampleBackdrop) rememberLayerBackdrop() else null
}

@Composable
internal fun TopBarBackdrop(
    backdrop: LayerBackdrop?,
    scrolled: Boolean = true,
    transparentWallpaperMode: Boolean = false,
    content: @Composable () -> Unit,
) {
    TopBarBackdrop(
        backdrop = backdrop,
        scrolledProvider = { scrolled },
        transparentWallpaperMode = transparentWallpaperMode,
        content = content,
    )
}

/**
 * 延迟在绘制阶段读取滚动状态：经典皮肤下列表跨越顶部边界时仅重绘 0.5dp 底线，零重组开销。
 */
@Composable
internal fun TopBarBackdrop(
    backdrop: LayerBackdrop?,
    scrolledProvider: () -> Boolean,
    transparentWallpaperMode: Boolean = false,
    content: @Composable () -> Unit,
) {
    val tokens = LocalNexoDesignTokens.current
    val themeTokens = LocalNexoThemeTokens.current
    if (transparentWallpaperMode) {
        val dark = themeTokens.isDark
        val isGlass = tokens.skin.isGlass
        if (isGlass) {
            val clear = tokens.glassStyle == AppearanceGlassStyle.CLEAR
            val divider = if (dark) {
                Color.White.copy(alpha = if (clear) 0.12f else 0.08f)
            } else {
                Color(0xFF94A3B8).copy(alpha = if (clear) 0.16f else 0.12f)
            }
            Box {
                NexoGlassBackdrop(
                    modifier = Modifier.matchParentSize(),
                    backdrop = backdrop,
                    cornerRadius = 0.dp,
                    refract = false,
                    progressive = false,
                    intensity = 0.92f,
                    scaleCorner = false,
                )
                CompositionLocalProvider(LocalNexoBackdrop provides backdrop) { content() }
                Box(
                    Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .height(themeTokens.border.hairlineWidth)
                        .background(divider),
                )
            }
            return
        }
        // Classic skin over wallpaper: pure crisp solid header bar (zero fake hybrid transparency).
        val surfaceColor = MiuixTheme.colorScheme.surface
        val dividerColor = themeTokens.border.dividerColor
        val hairlineWidth = themeTokens.border.hairlineWidth
        Box(
            modifier = Modifier.drawBehind {
                drawRect(surfaceColor)
                if (dividerColor.alpha > 0.002f) {
                    val h = hairlineWidth.toPx()
                    drawRect(
                        color = dividerColor,
                        topLeft = Offset(0f, (size.height - h).coerceAtLeast(0f)),
                        size = Size(size.width, h),
                    )
                }
            },
        ) {
            content()
        }
        return
    }
    if (tokens.skin.isGlass) {
        val scrolled by remember(scrolledProvider) { derivedStateOf(scrolledProvider) }
        val dark = themeTokens.isDark
        val clear = tokens.glassStyle == AppearanceGlassStyle.CLEAR
        val divider = when {
            !scrolled && backdrop == null -> Color.Transparent
            dark -> Color.White.copy(alpha = if (clear) 0.12f else 0.08f)
            else -> Color(0xFF94A3B8).copy(alpha = if (clear) 0.16f else 0.12f)
        }
        Box {
            if (backdrop == null && scrolled) {
                // Live blur unavailable while content is scrolled beneath the header: use an opaque canvas scrim to prevent text bleed-through.
                Box(
                    Modifier
                        .matchParentSize()
                        .background(themeTokens.surface.canvas.copy(alpha = 0.97f)),
                )
            } else {
                NexoGlassBackdrop(
                    modifier = Modifier.matchParentSize(),
                    backdrop = backdrop,
                    cornerRadius = 0.dp,
                    refract = false,
                    progressive = false,
                    intensity = 1.0f,
                    scaleCorner = false,
                )
            }
            CompositionLocalProvider(LocalNexoBackdrop provides backdrop) { content() }
            if (divider.alpha > 0.002f) {
                Box(
                    Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .height(themeTokens.border.hairlineWidth)
                        .background(divider),
                )
            }
        }
        return
    }
    val surfaceColor = if (LocalNexoSettingsVisuals.current) {
        themeTokens.surface.canvas
    } else {
        MiuixTheme.colorScheme.surface
    }
    val dividerColor = themeTokens.border.dividerColor
    val hairlineWidth = themeTokens.border.hairlineWidth
    Box(
        modifier = Modifier.drawBehind {
            drawRect(surfaceColor)
            if (dividerColor.alpha > 0.002f && scrolledProvider()) {
                val h = hairlineWidth.toPx()
                drawRect(
                    color = dividerColor,
                    topLeft = Offset(0f, (size.height - h).coerceAtLeast(0f)),
                    size = Size(size.width, h),
                )
            }
        },
    ) {
        content()
    }
}

internal fun Modifier.captureForTopBar(backdrop: LayerBackdrop?): Modifier =
    if (backdrop == null) this else layerBackdrop(backdrop)

@Composable
internal fun topBarContainerColor(
    backdrop: LayerBackdrop?,
    transparentWallpaperMode: Boolean = false,
): Color = when {
    transparentWallpaperMode -> Color.Transparent
    LocalNexoDesignTokens.current.skin.isGlass -> Color.Transparent
    LocalNexoSettingsVisuals.current -> LocalNexoThemeTokens.current.surface.canvas
    backdrop == null -> MiuixTheme.colorScheme.surface
    else -> Color.Transparent
}
