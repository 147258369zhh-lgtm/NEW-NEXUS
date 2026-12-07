package io.github.mangi.nexo.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.sp
import io.github.mangi.nexo.data.model.AppearanceGlassStyle
import io.github.mangi.nexo.ui.app.LocalAppearanceSettings
import io.github.mangi.nexo.ui.app.LocalNexoDesignTokens
import top.yukonga.miuix.kmp.basic.DropdownColors
import top.yukonga.miuix.kmp.basic.DropdownDefaults
import top.yukonga.miuix.kmp.theme.Colors
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.TextStyles

/**
 * 全软件统一弹窗、菜单与底部抽屉配色：
 * 在玻璃皮肤下降低不透明遮罩并减轻背景暗角，让背后实时模糊与景深色彩真正透出。
 */
@Composable
internal fun nexoOverlayColorScheme(): Colors {
    val base = MiuixTheme.colorScheme
    val tokens = LocalNexoDesignTokens.current
    val appearance = LocalAppearanceSettings.current
    val isGlass = tokens.skin.isGlass
    val glassStyle = tokens.glassStyle
    val dialogOp = appearance.dialogOpacityMultiplier.coerceIn(0.25f, 1.45f)
    val dimAlpha = appearance.dialogDimAmount.coerceIn(0.08f, 0.75f)
    return remember(base, isGlass, glassStyle, dialogOp, dimAlpha) {
        val dark = base.surface.luminance() < 0.42f
        val dimming = Color.Black.copy(alpha = if (dark) (dimAlpha * 1.25f).coerceIn(0.10f, 0.85f) else dimAlpha)
        if (!isGlass) {
            val classicSurface = if (dark) Color(0xFF1E2028) else Color.White
            val classicAlpha = if (dialogOp >= 0.99f) 1f else dialogOp.coerceIn(0.25f, 1f)
            base.copy(
                background = classicSurface.copy(alpha = classicAlpha),
                surface = classicSurface.copy(alpha = classicAlpha),
                surfaceContainer = classicSurface.copy(alpha = classicAlpha),
                surfaceContainerHigh = (if (dark) Color(0xFF282B36) else Color(0xFFF3F4F8)).copy(alpha = classicAlpha),
                secondaryContainer = (if (dark) Color(0xFF2B2F3C) else Color(0xFFE7EAF2)).copy(alpha = classicAlpha),
                windowDimming = dimming,
            )
        } else {
            val clear = glassStyle == AppearanceGlassStyle.CLEAR
            val container = (if (dark) Color(0xFF151A28) else Color(0xFFF8FAFF))
                .copy(alpha = ((if (dark) (if (clear) 0.64f else 0.84f) else (if (clear) 0.72f else 0.88f)) * dialogOp).coerceIn(0.24f, 0.98f))
            val containerHigh = (if (dark) Color(0xFF20273A) else Color(0xFFEEF3FC))
                .copy(alpha = ((if (dark) (if (clear) 0.72f else 0.88f) else (if (clear) 0.78f else 0.92f)) * dialogOp).coerceIn(0.30f, 0.98f))
            base.copy(
                background = container,
                surface = container,
                surfaceContainer = container,
                surfaceContainerHigh = containerHigh,
                secondaryContainer = if (dark) Color(0xFF242B3E).copy(alpha = ((if (clear) 0.68f else 0.84f) * dialogOp).coerceIn(0.28f, 0.96f)) else Color(0xFFE3E9F6).copy(alpha = ((if (clear) 0.74f else 0.88f) * dialogOp).coerceIn(0.32f, 0.98f)),
                dividerLine = if (dark) Color.White.copy(alpha = 0.14f) else Color(0xFF94A3B8).copy(alpha = 0.18f),
                outline = if (dark) Color.White.copy(alpha = 0.18f) else Color(0xFF94A3B8).copy(alpha = 0.22f),
                windowDimming = dimming,
            )
        }
    }
}

/**
 * 玻璃菜单与下拉选项配色：透明选项底色（透出下方实时磨砂背景）搭配主题强调选中光晕。
 */
@Composable
internal fun nexoGlassDropdownColors(): DropdownColors {
    val colors = MiuixTheme.colorScheme
    val tokens = LocalNexoDesignTokens.current
    if (!tokens.skin.isGlass) return DropdownDefaults.dropdownColors()
    val dark = colors.surface.luminance() < 0.42f
    val clear = tokens.glassStyle == AppearanceGlassStyle.CLEAR
    return DropdownDefaults.dropdownColors(
        contentColor = colors.onSurface,
        summaryColor = colors.onSurfaceVariantSummary,
        containerColor = Color.Transparent,
        selectedContentColor = colors.primary,
        selectedSummaryColor = colors.primary.copy(alpha = 0.86f),
        selectedContainerColor = colors.primary.copy(
            alpha = if (dark) (if (clear) 0.22f else 0.18f) else (if (clear) 0.13f else 0.10f),
        ),
        selectedIndicatorColor = colors.primary,
    )
}

internal fun scaleOverlayTextStyle(style: TextStyle, sizeRatio: Float): TextStyle {
    val scaledFont = if (style.fontSize.isSp) (style.fontSize.value * sizeRatio).sp else style.fontSize
    val scaledLine = if (style.lineHeight.isSp) (style.lineHeight.value * sizeRatio).sp else style.lineHeight
    return style.copy(fontSize = scaledFont, lineHeight = scaledLine)
}

/** 浮层排版按比例相对当前主题字阶微调，完整保留用户的标题缩放、行高与字重偏移。 */
@Composable
internal fun nexoOverlayTextStyles(): TextStyles {
    val base = MiuixTheme.textStyles
    return remember(base) {
        base.copy(
            title3 = scaleOverlayTextStyle(base.title3, 1.04f),
            title4 = scaleOverlayTextStyle(base.title4, 1.06f),
            headline1 = scaleOverlayTextStyle(base.headline1, 0.97f),
            headline2 = scaleOverlayTextStyle(base.headline2, 0.97f),
            main = scaleOverlayTextStyle(base.main, 0.97f),
            body2 = scaleOverlayTextStyle(base.body2, 1.03f),
        )
    }
}
