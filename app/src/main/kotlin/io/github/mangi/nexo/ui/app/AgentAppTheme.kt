package io.github.mangi.nexo.ui.app

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import io.github.mangi.nexo.data.model.AppearanceAccentColor
import io.github.mangi.nexo.data.model.AppearanceFontFamily
import io.github.mangi.nexo.data.model.AppearanceGlassStyle
import io.github.mangi.nexo.data.model.AppearancePaletteStyle
import io.github.mangi.nexo.data.model.AppearanceSettings
import io.github.mangi.nexo.data.model.AppearanceSkin
import io.github.mangi.nexo.data.model.AppearanceThemeMode
import io.github.mangi.nexo.ui.components.NexoEditorial
import io.github.mangi.nexo.ui.components.NexoHumanist
import io.github.zhh_lgtm.nexo.application.api.PresentationProfileResolver
import top.yukonga.miuix.kmp.squircle.LocalSquircleEnabled
import top.yukonga.miuix.kmp.theme.ColorSchemeMode
import top.yukonga.miuix.kmp.theme.LocalContentColor
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.ThemeColorSpec
import top.yukonga.miuix.kmp.theme.ThemeController
import top.yukonga.miuix.kmp.theme.ThemePaletteStyle
import top.yukonga.miuix.kmp.theme.TextStyles
import top.yukonga.miuix.kmp.theme.platformDynamicColors

@Composable
fun AgentAppTheme(
    appearance: AppearanceSettings,
    applyInterfaceScale: Boolean,
    onResolvedDarkModeChange: (Boolean) -> Unit = {},
    content: @Composable () -> Unit,
) {
    val systemDark = isSystemInDarkTheme()
    val isDark = when (appearance.themeMode) {
        AppearanceThemeMode.SYSTEM -> systemDark
        AppearanceThemeMode.LIGHT -> false
        AppearanceThemeMode.DARK -> true
    }
    val colorSchemeMode = when {
        !appearance.monetEnabled && appearance.themeMode == AppearanceThemeMode.LIGHT -> ColorSchemeMode.Light
        !appearance.monetEnabled && appearance.themeMode == AppearanceThemeMode.DARK -> ColorSchemeMode.Dark
        !appearance.monetEnabled -> ColorSchemeMode.System
        appearance.themeMode == AppearanceThemeMode.LIGHT -> ColorSchemeMode.MonetLight
        appearance.themeMode == AppearanceThemeMode.DARK -> ColorSchemeMode.MonetDark
        else -> ColorSchemeMode.MonetSystem
    }
    val systemSeedColor = if (
        appearance.monetEnabled &&
        appearance.accentColor == AppearanceAccentColor.SYSTEM &&
        appearance.paletteStyle != AppearancePaletteStyle.TONAL_SPOT
    ) {
        platformDynamicColors(isDark).primary
    } else {
        null
    }
    val keyColor = when {
        !appearance.monetEnabled -> null
        appearance.accentColor == AppearanceAccentColor.SYSTEM -> systemSeedColor
        else -> appearance.accentColor.seedColor()
    }
    val controller = remember(colorSchemeMode, keyColor, appearance.paletteStyle, isDark) {
        ThemeController(
            colorSchemeMode = colorSchemeMode,
            keyColor = keyColor,
            colorSpec = ThemeColorSpec.Spec2025,
            paletteStyle = appearance.paletteStyle.toMiuixPaletteStyle(),
            isDark = isDark,
        )
    }

    LaunchedEffect(isDark) { onResolvedDarkModeChange(isDark) }

    MiuixTheme(controller = controller) {
        val baseColors = MiuixTheme.colorScheme
        val pureBlack = appearance.pureBlackEnabled && isDark
        // Miuix updates Colors in place; a remembered copy keyed by its identity would
        // retain old dark-theme values after the upstream palette changes.
        val themedColors = run {
            val palette = if (pureBlack) {
                baseColors.copy(
                    background = Color.Black,
                    surface = Color.Black,
                )
            } else {
                baseColors
            }
            val skinPalette = when (appearance.skin) {
                AppearanceSkin.CLASSIC -> if (isDark) palette else palette.copy(
                    // 珍珠石膏底衬托纯净亮白内容卡，边界明快不平淡。
                    background = Color(0xFFECEEF2),
                    surface = Color.White,
                    surfaceContainer = Color.White,
                    surfaceContainerHigh = Color(0xFFF9FAFC),
                    surfaceContainerHighest = Color(0xFFE3E5EB),
                    secondaryContainer = Color(0xFFE2E4EC),
                )
                AppearanceSkin.OMNI, AppearanceSkin.AURORA -> palette
                AppearanceSkin.FROST_GLASS, AppearanceSkin.LIQUID_GLASS -> {
                    val clear = appearance.glassStyle == AppearanceGlassStyle.CLEAR
                    if (isDark) {
                        val darkBase = if (pureBlack) palette.background else Color(0xFF0B0C10)
                        palette.copy(
                            background = darkBase,
                            surface = darkBase,
                            surfaceContainer = Color(0xFF171920).copy(alpha = if (clear) 0.50f else 0.72f),
                            surfaceContainerHigh = Color(0xFF20232C).copy(alpha = if (clear) 0.58f else 0.78f),
                            surfaceContainerHighest = Color(0xFF282C37).copy(alpha = if (clear) 0.66f else 0.84f),
                            secondaryContainer = Color(0xFF22252F).copy(alpha = if (clear) 0.50f else 0.70f),
                        )
                    } else {
                        // 纯净中性银白/象牙白基底：消除蓝色底色，衬托高通透玻璃与柔和投影
                        val lightBase = if (clear) Color(0xFFF5F6F8) else Color(0xFFF3F3F6)
                        palette.copy(
                            background = lightBase,
                            surface = lightBase,
                            surfaceContainer = Color.White.copy(alpha = if (clear) 0.54f else 0.74f),
                            surfaceContainerHigh = Color(0xFFFAFAFC).copy(alpha = if (clear) 0.66f else 0.82f),
                            surfaceContainerHighest = Color(0xFFEEEFF3).copy(alpha = if (clear) 0.72f else 0.84f),
                            secondaryContainer = Color(0xFFEAECEF).copy(alpha = if (clear) 0.60f else 0.76f),
                        )
                    }
                }
            }
            if (isDark) {
                skinPalette
            } else {
                // Miuix uses secondaryVariant for ordinary button fills. Keep the pearl
                // canvas and white cards intact, while separating plain actions as brighter
                // controls instead of letting them disappear into the surrounding surface.
                val controlSurface = when (appearance.skin) {
                    AppearanceSkin.FROST_GLASS -> Color.White.copy(alpha = 0.98f)
                    AppearanceSkin.LIQUID_GLASS -> Color.White.copy(alpha = 0.94f)
                    else -> Color.White
                }
                skinPalette.copy(
                    secondaryVariant = controlSurface,
                    disabledSecondaryVariant = controlSurface.copy(alpha = 0.68f),
                )
            }
        }
        val baseTextStyles = MiuixTheme.textStyles
        val themedTextStyles = remember(baseTextStyles, appearance.fontFamily, appearance.skin) {
            baseTextStyles.withFontPreset(appearance.fontFamily).withWeightForSkin(appearance.skin)
        }
        MiuixTheme(colors = themedColors, textStyles = themedTextStyles) {
            val designTokens = remember(
                appearance.skin,
                appearance.glassStyle,
                appearance.glassOpacityMultiplier,
                appearance.glassBlurMultiplier,
                isDark,
                themedColors.primary,
                themedColors.surface,
                themedColors.surfaceContainer,
                themedColors.onSurface,
                themedColors.onSurfaceVariantSummary,
                themedColors.outline,
            ) {
                val accent = themedColors.primary
                when (appearance.skin) {
                    AppearanceSkin.CLASSIC -> classicDesignTokens(
                        surface = themedColors.surface,
                        surfaceElevated = themedColors.surfaceContainer,
                        onSurface = themedColors.onSurface,
                        onSurfaceVariant = themedColors.onSurfaceVariantSummary,
                        accent = accent,
                        glassTint = themedColors.surface.copy(alpha = 0.72f),
                        glassBorder = themedColors.outline.copy(alpha = 0.36f),
                    )
                    AppearanceSkin.OMNI -> omniDesignTokens(
                        surface = themedColors.surface,
                        surfaceElevated = themedColors.surfaceContainer,
                        onSurface = themedColors.onSurface,
                        onSurfaceVariant = themedColors.onSurfaceVariantSummary,
                        accent = accent,
                        glassTint = accent.copy(alpha = 0.10f),
                        glassBorder = accent.copy(alpha = 0.24f),
                    )
                    AppearanceSkin.AURORA -> auroraDesignTokens(
                        surface = themedColors.surface,
                        surfaceElevated = themedColors.surfaceContainerHigh,
                        onSurface = themedColors.onSurface,
                        onSurfaceVariant = themedColors.onSurfaceVariantSummary,
                        accent = accent,
                        glassTint = themedColors.surfaceContainer.copy(alpha = 0.82f),
                        glassBorder = themedColors.outline.copy(alpha = 0.30f),
                    )
                    AppearanceSkin.FROST_GLASS, AppearanceSkin.LIQUID_GLASS -> {
                        val clear = appearance.glassStyle == AppearanceGlassStyle.CLEAR
                        glassDesignTokens(
                            skin = appearance.skin,
                            surface = themedColors.surface,
                            surfaceElevated = themedColors.surfaceContainer,
                            onSurface = themedColors.onSurface,
                            onSurfaceVariant = themedColors.onSurfaceVariantSummary,
                            accent = accent,
                            glassTint = if (isDark) {
                                if (clear) Color(0xFF16181F) else Color(0xFF191C24)
                            } else {
                                Color(0xFFFCFCFE)
                            },
                            glassBorder = Color.White.copy(
                                alpha = if (isDark) {
                                    if (clear) 0.24f else 0.16f
                                } else {
                                    if (clear) 0.90f else 0.76f
                                },
                            ),
                            glassStyle = appearance.glassStyle,
                            isDark = isDark,
                        ).let { tokens ->
                            val normalized = appearance.normalized()
                            tokens.copy(
                                glassAlpha = (tokens.glassAlpha * normalized.glassOpacityMultiplier).coerceIn(0.10f, 0.92f),
                                blurRadius = (tokens.blurRadius.value * normalized.glassBlurMultiplier).coerceIn(6f, 34f).dp,
                            )
                        }
                    }
                }
            }
            val platformDensity = LocalDensity.current
            val appDensity = remember(platformDensity, appearance.interfaceScale, applyInterfaceScale) {
                if (applyInterfaceScale) {
                    Density(
                        density = platformDensity.density * appearance.interfaceScale,
                        fontScale = platformDensity.fontScale,
                    )
                } else {
                    platformDensity
                }
            }
            val presentationProfile = remember(appearance.skin) {
                PresentationProfileResolver.forSkin(appearance.skin.persistedValue)
            }
            CompositionLocalProvider(
                LocalSquircleEnabled provides false,
                LocalContentColor provides themedColors.onBackground,
                LocalAppearanceSettings provides appearance,
                LocalNexoDesignTokens provides designTokens,
                LocalBlurEnabled provides appearance.blurEnabled,
                LocalTopBarBlurStyle provides appearance.topBarBlurStyle,
                LocalPlatformDensity provides platformDensity,
                LocalDensity provides appDensity,
                LocalNexoPresentationProfile provides presentationProfile,
            ) {
                content()
            }
        }
    }
}

private fun AppearancePaletteStyle.toMiuixPaletteStyle(): ThemePaletteStyle = when (this) {
    AppearancePaletteStyle.TONAL_SPOT -> ThemePaletteStyle.TonalSpot
    AppearancePaletteStyle.NEUTRAL -> ThemePaletteStyle.Neutral
    AppearancePaletteStyle.VIBRANT -> ThemePaletteStyle.Vibrant
    AppearancePaletteStyle.EXPRESSIVE -> ThemePaletteStyle.Expressive
    AppearancePaletteStyle.RAINBOW -> ThemePaletteStyle.Rainbow
    AppearancePaletteStyle.FRUIT_SALAD -> ThemePaletteStyle.FruitSalad
    AppearancePaletteStyle.MONOCHROME -> ThemePaletteStyle.Monochrome
    AppearancePaletteStyle.FIDELITY -> ThemePaletteStyle.Fidelity
    AppearancePaletteStyle.CONTENT -> ThemePaletteStyle.Content
}

private fun AppearanceAccentColor.seedColor(): Color = when (this) {
    AppearanceAccentColor.SYSTEM, AppearanceAccentColor.BLUE -> Color(0xFF4285F4)
    AppearanceAccentColor.PURPLE -> Color(0xFF7C4DFF)
    AppearanceAccentColor.PINK -> Color(0xFFE91E63)
    AppearanceAccentColor.RED -> Color(0xFFEA4335)
    AppearanceAccentColor.ORANGE -> Color(0xFFFF5722)
    AppearanceAccentColor.YELLOW -> Color(0xFFFBBC04)
    AppearanceAccentColor.GREEN -> Color(0xFF34A853)
    AppearanceAccentColor.TEAL -> Color(0xFF00BCD4)
}

private fun TextStyles.withFontPreset(preset: AppearanceFontFamily): TextStyles {
    val bodyFamily = when (preset) {
        AppearanceFontFamily.SYSTEM -> FontFamily.Default
        AppearanceFontFamily.HUMANIST -> NexoHumanist
        AppearanceFontFamily.EDITORIAL -> FontFamily.SansSerif
    }
    val displayFamily = if (preset == AppearanceFontFamily.EDITORIAL) NexoEditorial else bodyFamily
    return copy(
        main = main.copy(fontFamily = displayFamily),
        paragraph = paragraph.copy(fontFamily = bodyFamily),
        body1 = body1.copy(fontFamily = bodyFamily),
        body2 = body2.copy(fontFamily = bodyFamily),
        button = button.copy(fontFamily = bodyFamily),
        footnote1 = footnote1.copy(fontFamily = bodyFamily),
        footnote2 = footnote2.copy(fontFamily = bodyFamily),
        headline1 = headline1.copy(fontFamily = displayFamily),
        headline2 = headline2.copy(fontFamily = displayFamily),
        subtitle = subtitle.copy(fontFamily = displayFamily),
        title1 = title1.copy(fontFamily = displayFamily),
        title2 = title2.copy(fontFamily = displayFamily),
        title3 = title3.copy(fontFamily = displayFamily),
        title4 = title4.copy(fontFamily = displayFamily),
    )
}

private fun TextStyles.withWeightForSkin(skin: AppearanceSkin): TextStyles {
    if (skin != AppearanceSkin.AURORA && !skin.isGlass) return this
    return copy(
        main = main.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold),
        paragraph = paragraph.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.Normal),
        body1 = body1.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.Normal),
        body2 = body2.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.Normal),
        headline1 = headline1.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold),
        headline2 = headline2.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold),
        title1 = title1.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.Medium),
        title2 = title2.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold),
        title3 = title3.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold),
        title4 = title4.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.Medium),
    )
}
