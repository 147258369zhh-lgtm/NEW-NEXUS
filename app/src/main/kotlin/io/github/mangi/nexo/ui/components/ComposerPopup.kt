package io.github.mangi.nexo.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.Dp
import io.github.mangi.nexo.data.model.AppearanceGlassStyle
import io.github.mangi.nexo.ui.app.LocalNexoDesignTokens
import top.yukonga.miuix.kmp.basic.PopupPositionProvider
import top.yukonga.miuix.kmp.theme.MiuixTheme
import io.github.mangi.nexo.ui.components.NexoWindowListPopup as WindowListPopup
import androidx.compose.ui.unit.dp

/** One host and one continuous-curvature outline for attachment, nested choices and session controls. */
@Composable
internal fun ComposerPopup(
    show: Boolean,
    anchorTopPx: Int,
    maxHeight: Dp,
    onDismiss: () -> Unit,
    opaqueSurface: Boolean = false,
    content: @Composable () -> Unit,
) {
    val base = MiuixTheme.colorScheme
    val tokens = LocalNexoDesignTokens.current
    val glass = tokens.skin.isGlass
    val light = base.background.luminance() > 0.5f
    val opaqueFill = if (opaqueSurface) nexoOverlayColorScheme().surfaceContainer.copy(alpha = 1f) else null
    val containerFill = if (glass) {
        Color.Transparent
    } else if (light) {
        Color(0xFFF5F4F2)
    } else {
        Color(0xFF26272C)
    }
    val colors = base.copy(surfaceContainer = containerFill)
    val provider = remember(anchorTopPx) { InputPopupPositionProvider(anchorTopPx) }
    MiuixTheme(colors = colors, textStyles = MiuixTheme.textStyles) {
        WindowListPopup(
            show = show && anchorTopPx > 0,
            popupPositionProvider = provider,
            alignment = PopupPositionProvider.Align.TopStart,
            enableWindowDim = false,
            onDismissRequest = onDismiss,
            maxHeight = maxHeight,
            minWidth = ChatInputPopupWidth,
            cornerRadius = 16.dp,
            opaqueSurface = opaqueSurface,
        ) {
            if (opaqueFill != null) {
                val shape = remember { smoothShape(16.dp) }
                Box(Modifier.width(ChatInputPopupWidth).clip(shape).background(opaqueFill)) { content() }
            } else if (glass) {
                Box(modifier = Modifier.width(ChatInputPopupWidth)) {
                    content()
                }
            } else {
                val shape = remember { smoothShape(16.dp) }
                Box(
                    Modifier
                        .width(ChatInputPopupWidth)
                        .clip(shape)
                        .border(
                            0.5.dp,
                            if (light) Color(0xFFD6D5D1).copy(alpha = 0.60f) else Color.White.copy(alpha = 0.10f),
                            shape,
                        ),
                ) {
                    content()
                }
            }
        }
    }
}

@Composable
internal fun composerPopupItemColor(): Color {
    val tokens = LocalNexoDesignTokens.current
    val glass = tokens.skin.isGlass
    val clear = glass && tokens.glassStyle == AppearanceGlassStyle.CLEAR
    val light = MiuixTheme.colorScheme.background.luminance() > 0.5f
    return when {
        !glass -> if (light) Color.White else Color(0xFF32343B)
        light -> Color.White.copy(alpha = if (clear) 0.34f else 0.48f)
        else -> Color(0xFF202227).copy(alpha = if (clear) 0.34f else 0.50f)
    }
}
