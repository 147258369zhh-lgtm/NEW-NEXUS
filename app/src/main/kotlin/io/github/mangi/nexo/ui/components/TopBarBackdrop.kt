package io.github.mangi.nexo.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import io.github.mangi.nexo.data.model.AppearanceGlassStyle
import io.github.mangi.nexo.data.model.AppearanceTopBarBlurStyle
import io.github.mangi.nexo.ui.app.LocalBlurEnabled
import io.github.mangi.nexo.ui.app.LocalNexoDesignTokens
import io.github.mangi.nexo.ui.app.LocalTopBarBlurStyle
import top.yukonga.miuix.kmp.blur.BlendColorEntry
import top.yukonga.miuix.kmp.blur.BlurColors
import top.yukonga.miuix.kmp.blur.LayerBackdrop
import top.yukonga.miuix.kmp.blur.ProgressiveBlur
import top.yukonga.miuix.kmp.blur.isRuntimeShaderSupported
import top.yukonga.miuix.kmp.blur.progressiveTextureBlur
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import top.yukonga.miuix.kmp.blur.textureBlur
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.blur.layerBackdrop

/**
 * 为顶栏与上方悬浮控件分配实时采样画布；在禁用模糊、低内存或软件画布环境自动安全关闭，
 * 避免软渲染快照崩溃并保持零冗余图层录制。
 */
@Composable
internal fun rememberTopBarBackdrop(skipCapture: Boolean = false): LayerBackdrop? {
    if (skipCapture) return null
    val tokens = LocalNexoDesignTokens.current
    val glassPolicy = rememberGlassRenderPolicy()
    val shouldSample = if (tokens.skin.isGlass) {
        glassPolicy.sampleBackdrop
    } else {
        LocalBlurEnabled.current && isRuntimeShaderSupported() && LocalView.current.isHardwareAccelerated
    }
    return if (shouldSample) rememberLayerBackdrop() else null
}

@Composable
internal fun TopBarBackdrop(
    backdrop: LayerBackdrop?,
    content: @Composable () -> Unit,
) {
    val tokens = LocalNexoDesignTokens.current
    if (tokens.skin.isGlass) {
        val dark = MiuixTheme.colorScheme.surface.luminance() < 0.42f
        val clear = tokens.glassStyle == AppearanceGlassStyle.CLEAR
        val divider = when {
            dark -> Color.White.copy(alpha = if (clear) 0.12f else 0.08f)
            else -> Color(0xFF94A3B8).copy(alpha = if (clear) 0.16f else 0.12f)
        }
        Box {
            NexoGlassBackdrop(
                modifier = Modifier.matchParentSize(),
                backdrop = backdrop,
                cornerRadius = 0.dp,
                refract = false,
                progressive = false,
                intensity = 1.0f,
            )
            CompositionLocalProvider(LocalNexoBackdrop provides backdrop) { content() }
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(0.5.dp)
                    .background(divider),
            )
        }
        return
    }
    val surfaceColor = MiuixTheme.colorScheme.surface
    val blurModifier = when {
        backdrop == null -> Modifier.background(surfaceColor)
        LocalTopBarBlurStyle.current == AppearanceTopBarBlurStyle.PROGRESSIVE -> {
            Modifier
                .drawWithContent {
                    if (drawContext.canvas.nativeCanvas.isHardwareAccelerated) {
                        drawContent()
                    } else {
                        drawRect(surfaceColor)
                    }
                }
                .progressiveTextureBlur(
                    backdrop = backdrop,
                    shape = RectangleShape,
                    gradient = ProgressiveBlur.Top.copy(curve = 2.2f),
                    blurRadius = ProgressiveTopBarBlurRadius,
                    colors = BlurColors(
                        blendColors = listOf(
                            BlendColorEntry(surfaceColor.copy(alpha = ProgressiveTopBarSurfaceAlpha)),
                        ),
                    ),
                )
        }
        else -> {
            Modifier
                .drawWithContent {
                    if (drawContext.canvas.nativeCanvas.isHardwareAccelerated) {
                        drawContent()
                    } else {
                        drawRect(surfaceColor)
                    }
                }
                .textureBlur(
                    backdrop = backdrop,
                    shape = RectangleShape,
                    blurRadius = TopBarBlurRadius,
                    colors = BlurColors(
                        blendColors = listOf(
                            BlendColorEntry(surfaceColor.copy(alpha = TopBarSurfaceAlpha)),
                        ),
                    ),
                )
        }
    }
    Box {
        Box(Modifier.matchParentSize().then(blurModifier))
        content()
    }
}

internal fun Modifier.captureForTopBar(backdrop: LayerBackdrop?): Modifier =
    if (backdrop == null) this else layerBackdrop(backdrop)

@Composable
internal fun topBarContainerColor(backdrop: LayerBackdrop?): Color =
    if (LocalNexoSettingsVisuals.current && !LocalNexoDesignTokens.current.skin.isGlass) MiuixTheme.colorScheme.background
    else if (backdrop == null && !LocalNexoDesignTokens.current.skin.isGlass) MiuixTheme.colorScheme.surface else Color.Transparent

private const val TopBarBlurRadius = 25f
private const val TopBarSurfaceAlpha = 0.8f
private const val ProgressiveTopBarBlurRadius = 10f
private const val ProgressiveTopBarSurfaceAlpha = 0.3f
