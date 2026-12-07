package io.github.zhh_lgtm.nexo.ui.foundation

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.zhh_lgtm.nexo.application.api.AppearanceGlassStyle
import io.github.zhh_lgtm.nexo.application.api.AppearanceSkin

/** Shared visual constants; business state is independent of the selected skin. */
@Immutable
data class NexoDesignTokens(
    val skin: AppearanceSkin,
    val surface: Color,
    val surfaceElevated: Color,
    val onSurface: Color,
    val onSurfaceVariant: Color,
    val accent: Color,
    val glassTint: Color,
    val glassBorder: Color,
    val cornerSmall: Dp,
    val cornerMedium: Dp,
    val cornerLarge: Dp,
    val floatingCorner: Dp,
    val glassAlpha: Float,
    val blurRadius: Dp,
    val densityMultiplier: Float,
    val contentSpacing: Dp,
    val sectionSpacing: Dp,
    val titleWeight: FontWeight,
    val bodyWeight: FontWeight,
    // 统一设计标尺：全软件页面边距、卡片内边距与光学质感参数均由此下发。
    val settingsHorizontalInset: Dp = 16.dp,
    val chatHorizontalInset: Dp = 16.dp,
    val pageHorizontalInset: Dp = 16.dp,
    val cardContentPadding: Dp = 16.dp,
    val stateContentPadding: Dp = 24.dp,
    val stateItemSpacing: Dp = 8.dp,
    val minimumTouchTarget: Dp = 48.dp,
    val dialogActionSpacing: Dp = 12.dp,
    val glassStyle: AppearanceGlassStyle = AppearanceGlassStyle.CLEAR,
    val specularRimAlpha: Float = 0.45f,
    val glassNoiseCoefficient: Float = 0.018f,
    val borderIntensity: Float = 1f,
    val atmosphereIntensity: Float = 1f,
    val cornerRadiusScale: Float = 1f,
    val surfaceShadowEnabled: Boolean = true,
)

val LocalNexoDesignTokens = staticCompositionLocalOf {
    resolveNexoThemeTokens(
        skin = AppearanceSkin.CLASSIC,
        isDark = false,
    ).toDesignTokens()
}

/**
 * Derives legacy [NexoDesignTokens] directly from canonical [NexoThemeTokens] so both token trees
 * stay strictly synchronized in alpha, blur radius, corner geometry, spacing, and page margins.
 */
fun NexoThemeTokens.toDesignTokens(
    atmosphereIntensity: Float = 1f,
    borderIntensity: Float = 1f,
    cornerRadiusScale: Float = 1f,
    surfaceShadowEnabled: Boolean = elevation.cardShadow > 0.dp,
): NexoDesignTokens = NexoDesignTokens(
    skin = skin,
    surface = surface.canvas,
    surfaceElevated = surface.card,
    onSurface = onSurface,
    onSurfaceVariant = onSurfaceMuted,
    accent = accent,
    glassTint = if (isGlass) glass.fillColor.copy(alpha = 1f) else surface.card,
    glassBorder = if (isGlass) border.specularTop else border.hairlineColor,
    cornerSmall = radius.sm,
    cornerMedium = radius.md,
    cornerLarge = radius.card,
    floatingCorner = radius.sheet,
    glassAlpha = glass.fillAlpha,
    blurRadius = glass.blurRadius,
    densityMultiplier = 1f,
    contentSpacing = spacing.groupGap,
    sectionSpacing = spacing.sectionGap,
    titleWeight = FontWeight.SemiBold,
    bodyWeight = FontWeight.Normal,
    settingsHorizontalInset = spacing.pageHorizontal,
    chatHorizontalInset = spacing.pageHorizontal,
    pageHorizontalInset = spacing.pageHorizontal,
    cardContentPadding = spacing.cardHorizontal,
    stateContentPadding = 24.dp,
    stateItemSpacing = 8.dp,
    minimumTouchTarget = 48.dp,
    dialogActionSpacing = 12.dp,
    glassStyle = glassStyle,
    specularRimAlpha = border.specularTop.alpha,
    glassNoiseCoefficient = glass.noiseCoefficient,
    borderIntensity = borderIntensity.coerceIn(0f, 2.00f),
    atmosphereIntensity = atmosphereIntensity.coerceIn(0f, 1.80f),
    cornerRadiusScale = cornerRadiusScale.coerceIn(0.55f, 1.50f),
    surfaceShadowEnabled = surfaceShadowEnabled,
)

internal fun classicDesignTokens(
    surface: Color,
    surfaceElevated: Color,
    onSurface: Color,
    onSurfaceVariant: Color,
    accent: Color,
    glassTint: Color,
    glassBorder: Color,
): NexoDesignTokens = NexoDesignTokens(
    skin = AppearanceSkin.CLASSIC,
    surface = surface,
    surfaceElevated = surfaceElevated,
    onSurface = onSurface,
    onSurfaceVariant = onSurfaceVariant,
    accent = accent,
    glassTint = glassTint,
    glassBorder = glassBorder,
    cornerSmall = 10.dp,
    cornerMedium = 16.dp,
    cornerLarge = 22.dp,
    floatingCorner = 28.dp,
    glassAlpha = 0.72f,
    blurRadius = 24.dp,
    densityMultiplier = 1f,
    contentSpacing = 12.dp,
    sectionSpacing = 20.dp,
    titleWeight = FontWeight.SemiBold,
    bodyWeight = FontWeight.Normal,
)

internal fun omniDesignTokens(
    surface: Color,
    surfaceElevated: Color,
    onSurface: Color,
    onSurfaceVariant: Color,
    accent: Color,
    glassTint: Color,
    glassBorder: Color,
): NexoDesignTokens = NexoDesignTokens(
    skin = AppearanceSkin.OMNI,
    surface = surface,
    surfaceElevated = surfaceElevated,
    onSurface = onSurface,
    onSurfaceVariant = onSurfaceVariant,
    accent = accent,
    glassTint = glassTint,
    glassBorder = glassBorder,
    cornerSmall = 10.dp,
    cornerMedium = 14.dp,
    cornerLarge = 22.dp,
    floatingCorner = 32.dp,
    glassAlpha = 0.58f,
    blurRadius = 32.dp,
    densityMultiplier = 0.96f,
    contentSpacing = 10.dp,
    sectionSpacing = 16.dp,
    titleWeight = FontWeight.Bold,
    bodyWeight = FontWeight.Medium,
)

/** Compact Material-inspired typography and surface metrics; the palette remains Miuix-owned. */
internal fun auroraDesignTokens(
    surface: Color,
    surfaceElevated: Color,
    onSurface: Color,
    onSurfaceVariant: Color,
    accent: Color,
    glassTint: Color,
    glassBorder: Color,
): NexoDesignTokens = NexoDesignTokens(
    skin = AppearanceSkin.AURORA,
    surface = surface,
    surfaceElevated = surfaceElevated,
    onSurface = onSurface,
    onSurfaceVariant = onSurfaceVariant,
    accent = accent,
    glassTint = glassTint,
    glassBorder = glassBorder,
    cornerSmall = 8.dp,
    cornerMedium = 12.dp,
    cornerLarge = 18.dp,
    floatingCorner = 20.dp,
    glassAlpha = 0.82f,
    blurRadius = 16.dp,
    densityMultiplier = 0.94f,
    contentSpacing = 8.dp,
    sectionSpacing = 14.dp,
    titleWeight = FontWeight.SemiBold,
    bodyWeight = FontWeight.Normal,
    settingsHorizontalInset = 12.dp,
    chatHorizontalInset = 16.dp,
    cardContentPadding = 12.dp,
    stateContentPadding = 20.dp,
    stateItemSpacing = 8.dp,
    minimumTouchTarget = 48.dp,
    dialogActionSpacing = 8.dp,
)

/** 玻璃皮肤仅调整材质透光率、模糊深度与高光边缘，保持字号与触控区稳定。 */
internal fun glassDesignTokens(
    skin: AppearanceSkin,
    surface: Color,
    surfaceElevated: Color,
    onSurface: Color,
    onSurfaceVariant: Color,
    accent: Color,
    glassTint: Color,
    glassBorder: Color,
    glassStyle: AppearanceGlassStyle = AppearanceGlassStyle.CLEAR,
    isDark: Boolean = false,
): NexoDesignTokens {
    require(skin.isGlass)
    val clear = glassStyle == AppearanceGlassStyle.CLEAR
    return NexoDesignTokens(
        skin = skin,
        surface = surface,
        surfaceElevated = surfaceElevated,
        onSurface = onSurface,
        onSurfaceVariant = onSurfaceVariant,
        accent = accent,
        glassTint = glassTint,
        glassBorder = glassBorder,
        cornerSmall = 12.dp,
        cornerMedium = 18.dp,
        cornerLarge = 26.dp,
        floatingCorner = 30.dp,
        glassAlpha = when {
            // CLEAR 复刻图 1 液态玻璃：极低中心遮罩、靠边缘折射与双峰边缘光线塑造通透立体感
            clear -> if (isDark) 0.18f else 0.10f
            // FROSTED 复刻图 2/3 微拟态柔雾毛玻璃：细腻半透漫射雾面、透出背面光晕与层次
            else -> if (isDark) 0.48f else 0.36f
        },
        blurRadius = if (clear) 12.dp else 24.dp,
        densityMultiplier = 1f,
        contentSpacing = 12.dp,
        sectionSpacing = 20.dp,
        titleWeight = FontWeight.SemiBold,
        bodyWeight = FontWeight.Normal,
        settingsHorizontalInset = 16.dp,
        chatHorizontalInset = 16.dp,
        pageHorizontalInset = 16.dp,
        dialogActionSpacing = 12.dp,
        glassStyle = glassStyle,
        specularRimAlpha = when {
            clear -> if (isDark) 0.72f else 0.96f
            else -> if (isDark) 0.38f else 0.86f
        },
        glassNoiseCoefficient = if (clear) 0.004f else 0.014f,
    )
}
