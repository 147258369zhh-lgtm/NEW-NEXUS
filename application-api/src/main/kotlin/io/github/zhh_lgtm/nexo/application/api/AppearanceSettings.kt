package io.github.zhh_lgtm.nexo.application.api

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

const val MIN_INTERFACE_SCALE = 0.8f
const val MAX_INTERFACE_SCALE = 1.1f
const val DEFAULT_INTERFACE_SCALE = 1f

@Serializable
@SerialName("io.github.mangi.nexo.data.model.AppearanceSettings")
data class AppearanceSettings(
    val skin: AppearanceSkin = AppearanceSkin.CLASSIC,
    val themeMode: AppearanceThemeMode = AppearanceThemeMode.SYSTEM,
    val monetEnabled: Boolean = false,
    val paletteStyle: AppearancePaletteStyle = AppearancePaletteStyle.TONAL_SPOT,
    val accentColor: AppearanceAccentColor = AppearanceAccentColor.SYSTEM,
    val pureBlackEnabled: Boolean = false,
    val blurEnabled: Boolean = true,
    val topBarBlurStyle: AppearanceTopBarBlurStyle = AppearanceTopBarBlurStyle.GAUSSIAN,
    val swipeDismissEnabled: Boolean = true,
    val predictiveBackEnabled: Boolean = true,
    val interfaceScale: Float = DEFAULT_INTERFACE_SCALE,
    val fontFamily: AppearanceFontFamily = AppearanceFontFamily.OPPO_SANS,
    val messageTypography: MessageTypographySettings = MessageTypographySettings(),
    val glassStyle: AppearanceGlassStyle = AppearanceGlassStyle.CLEAR,
    val glassOpacityMultiplier: Float = 1f,
    val glassBlurMultiplier: Float = 1f,
    val glassRefractionEnabled: Boolean = true,
    val glassBorderIntensity: Float = 1f,
    val atmosphereIntensity: Float = 1f,
    val cornerRadiusScale: Float = 1f,
    val surfaceShadowEnabled: Boolean = true,
    val performanceMode: AppearancePerformanceMode = AppearancePerformanceMode.BALANCED,
    val pressFeedbackEnabled: Boolean = true,
    val homeModeSwipeEnabled: Boolean = true,
    val homeModeSwipeThresholdDp: Float = 56f,
    val customAccentEnabled: Boolean = false,
    val customAccentHue: Float = 215f,
    val customAccentSaturation: Float = 0.82f,
    val customAccentLightness: Float = 0.54f,
    val secondaryHueShift: Float = 0f,
    val canvasTintPreset: AppearanceCanvasTint = AppearanceCanvasTint.DEFAULT,
    val cardHorizontalMarginDp: Float = 16f,
    val rowVerticalPaddingDp: Float = 13f,
    val shadowIntensity: Float = 1f,
    val iconStyle: AppearanceIconStyle = AppearanceIconStyle.DUOTONE,
    val iconSizeDp: Float = 23f,
    val iconSecondaryAlpha: Float = 0.45f,
    val iconVibrancy: Float = 1.35f,
    val buttonCornerScale: Float = 1f,
    val buttonHeightScale: Float = 1f,
    val sliderTrackHeightDp: Float = 5.5f,
    val sliderThumbSizeDp: Float = 20f,
    val switchScale: Float = 1f,
    val inputCornerScale: Float = 1f,
    val inputBorderScale: Float = 1f,
    val cardSpacingScale: Float = 1f,
    val dividerAlphaScale: Float = 1f,
    val dividerThicknessDp: Float = 0.5f,
    val dividerInsetMode: AppearanceDividerInset = AppearanceDividerInset.ALIGN_TEXT,
    val dialogCornerRadiusDp: Float = 26f,
    val dialogOpacityMultiplier: Float = 1f,
    val dialogDimAmount: Float = 0.34f,
    val dialogBorderIntensity: Float = 1f,
    val fontWeightOffset: Int = 0,
    val globalLetterSpacingSp: Float = 0f,
    val globalLineHeightScale: Float = 1f,
    val titleScaleMultiplier: Float = 1f,
    val bounceIntensity: Float = 1f,
    val springDamping: Float = 0.48f,
    val springStiffness: Float = 450f,
    val animationSpeedScale: Float = 1f,
    val hapticStrength: AppearanceHapticStrength = AppearanceHapticStrength.CRISP_TICK,
    val hapticOnTap: Boolean = true,
    val hapticOnSwitch: Boolean = true,
    val hapticOnSliderStep: Boolean = true,
    val hapticOnLongPress: Boolean = true,
    val surfaceContrastDelta: Float = 0f,
    val chatBubbleStyle: String = "SOFT",
    val chatBubbleOpacity: Float = 1.0f,
    val chatFontScale: Float = 1.0f,
    val chatLineHeightMultiplier: Float = 1.0f,
    val chatCodeFontScale: Float = 1.0f,
    val chatDensity: String = "COMFORTABLE",
    val chatShowReplyMetrics: Boolean = true,
    val wallpaperKind: String = "NONE",
    val wallpaperUri: String = "",
    val wallpaperShaderPreset: String = "LIQUID_AURORA",
    val wallpaperBlurDp: Float = 0f,
    val wallpaperScrimAlpha: Float = 0.22f,
    val wallpaperClockEnabled: Boolean = false,
    val wallpaperClockStyle: String = "DIGITAL_MINIMAL",
    val wallpaperClockPosition: String = "EMPTY_CENTER",
    val wallpaperClockOpacity: Float = 0.85f,
    val wallpaperClockScale: Float = 1.0f,
    val petMascotEnabled: Boolean = true,
    val petInCapsule: Boolean = true,
    val petInVirtualDisplay: Boolean = true,
    val petInNotifications: Boolean = true,
    val petInDialogs: Boolean = true,
) {
    fun normalized(): AppearanceSettings {
        val normTypo = messageTypography.normalized()
        val alreadyNormalized =
            normTypo == messageTypography &&
            interfaceScale in MIN_INTERFACE_SCALE..MAX_INTERFACE_SCALE &&
            glassOpacityMultiplier in 0.20f..1.80f &&
            glassBlurMultiplier in 0f..2.20f &&
            glassBorderIntensity in 0f..2.00f &&
            atmosphereIntensity in 0f..1.80f &&
            cornerRadiusScale in 0.55f..1.50f &&
            homeModeSwipeThresholdDp in 32f..96f &&
            customAccentHue in 0f..360f &&
            customAccentSaturation in 0.15f..1f &&
            customAccentLightness in 0.25f..0.80f &&
            secondaryHueShift in -120f..120f &&
            cardHorizontalMarginDp in 8f..24f &&
            rowVerticalPaddingDp in 8f..20f &&
            shadowIntensity in 0f..1.80f &&
            iconSizeDp in 18f..30f &&
            iconSecondaryAlpha in 0.18f..0.85f &&
            iconVibrancy in 0.50f..2.50f &&
            buttonCornerScale in 0.40f..1.60f &&
            buttonHeightScale in 0.82f..1.22f &&
            sliderTrackHeightDp in 3f..14f &&
            sliderThumbSizeDp in 14f..26f &&
            switchScale in 0.82f..1.18f &&
            inputCornerScale in 0.50f..1.50f &&
            inputBorderScale in 0.30f..1.80f &&
            cardSpacingScale in 0.60f..1.60f &&
            dividerAlphaScale in 0f..1.80f &&
            dividerThicknessDp in 0.3f..1.5f &&
            dialogCornerRadiusDp in 14f..38f &&
            dialogOpacityMultiplier in 0.25f..1.45f &&
            dialogDimAmount in 0.08f..0.75f &&
            dialogBorderIntensity in 0f..1.80f &&
            fontWeightOffset in -150..250 &&
            globalLetterSpacingSp in -0.4f..1.8f &&
            globalLineHeightScale in 0.85f..1.28f &&
            titleScaleMultiplier in 0.88f..1.25f &&
            bounceIntensity in 0f..1.60f &&
            springDamping in 0.28f..0.88f &&
            springStiffness in 220f..850f &&
            animationSpeedScale in 0.50f..1.50f &&
            surfaceContrastDelta in -1f..1f &&
            (chatBubbleStyle == "SOFT" || chatBubbleStyle == "CARD" || chatBubbleStyle == "MINIMAL") &&
            chatBubbleOpacity in 0.35f..1.0f &&
            chatFontScale in 0.85f..1.25f &&
            chatLineHeightMultiplier in 0.90f..1.30f &&
            chatCodeFontScale in 0.85f..1.20f &&
            (chatDensity == "COMPACT" || chatDensity == "COMFORTABLE" || chatDensity == "AIRY") &&
            (wallpaperKind == "NONE" || wallpaperKind == "IMAGE" || wallpaperKind == "ANIMATED" || wallpaperKind == "SHADER") &&
            (wallpaperUri.isEmpty() || (!wallpaperUri[0].isWhitespace() && !wallpaperUri[wallpaperUri.lastIndex].isWhitespace())) &&
            (wallpaperShaderPreset == "LIQUID_AURORA" || wallpaperShaderPreset == "PEARL_GLASS" || wallpaperShaderPreset == "STARDUST_DRIFT" || wallpaperShaderPreset == "SOFT_RIPPLE") &&
            wallpaperBlurDp in 0f..24f &&
            wallpaperScrimAlpha in 0f..0.75f &&
            (wallpaperClockStyle == "DIGITAL_MINIMAL" || wallpaperClockStyle == "FLIP_CARD" || wallpaperClockStyle == "ANALOG_MINIMAL") &&
            (wallpaperClockPosition == "EMPTY_CENTER" || wallpaperClockPosition == "TOP_CENTER" || wallpaperClockPosition == "TOP_RIGHT") &&
            wallpaperClockOpacity in 0.25f..1.0f &&
            wallpaperClockScale in 0.75f..1.35f
        if (alreadyNormalized) return this
        return copy(
            interfaceScale = normalizeInterfaceScale(interfaceScale),
            messageTypography = normTypo,
        glassOpacityMultiplier = if (glassOpacityMultiplier.isFinite()) glassOpacityMultiplier.coerceIn(0.20f, 1.80f) else 1f,
        glassBlurMultiplier = if (glassBlurMultiplier.isFinite()) glassBlurMultiplier.coerceIn(0f, 2.20f) else 1f,
        glassBorderIntensity = if (glassBorderIntensity.isFinite()) glassBorderIntensity.coerceIn(0f, 2.00f) else 1f,
        atmosphereIntensity = if (atmosphereIntensity.isFinite()) atmosphereIntensity.coerceIn(0f, 1.80f) else 1f,
        cornerRadiusScale = if (cornerRadiusScale.isFinite()) cornerRadiusScale.coerceIn(0.55f, 1.50f) else 1f,
        homeModeSwipeThresholdDp = if (homeModeSwipeThresholdDp.isFinite()) homeModeSwipeThresholdDp.coerceIn(32f, 96f) else 56f,
        customAccentHue = if (customAccentHue.isFinite()) customAccentHue.coerceIn(0f, 360f) else 215f,
        customAccentSaturation = if (customAccentSaturation.isFinite()) customAccentSaturation.coerceIn(0.15f, 1f) else 0.82f,
        customAccentLightness = if (customAccentLightness.isFinite()) customAccentLightness.coerceIn(0.25f, 0.80f) else 0.54f,
        secondaryHueShift = if (secondaryHueShift.isFinite()) secondaryHueShift.coerceIn(-120f, 120f) else 0f,
        cardHorizontalMarginDp = if (cardHorizontalMarginDp.isFinite()) cardHorizontalMarginDp.coerceIn(8f, 24f) else 16f,
        rowVerticalPaddingDp = if (rowVerticalPaddingDp.isFinite()) rowVerticalPaddingDp.coerceIn(8f, 20f) else 13f,
        shadowIntensity = if (shadowIntensity.isFinite()) shadowIntensity.coerceIn(0f, 1.80f) else 1f,
        iconSizeDp = if (iconSizeDp.isFinite()) iconSizeDp.coerceIn(18f, 30f) else 23f,
        iconSecondaryAlpha = if (iconSecondaryAlpha.isFinite()) iconSecondaryAlpha.coerceIn(0.18f, 0.85f) else 0.45f,
        iconVibrancy = if (iconVibrancy.isFinite()) iconVibrancy.coerceIn(0.50f, 2.50f) else 1.35f,
        buttonCornerScale = if (buttonCornerScale.isFinite()) buttonCornerScale.coerceIn(0.40f, 1.60f) else 1f,
        buttonHeightScale = if (buttonHeightScale.isFinite()) buttonHeightScale.coerceIn(0.82f, 1.22f) else 1f,
        sliderTrackHeightDp = if (sliderTrackHeightDp.isFinite()) sliderTrackHeightDp.coerceIn(3f, 14f) else 5.5f,
        sliderThumbSizeDp = if (sliderThumbSizeDp.isFinite()) sliderThumbSizeDp.coerceIn(14f, 26f) else 20f,
        switchScale = if (switchScale.isFinite()) switchScale.coerceIn(0.82f, 1.18f) else 1f,
        inputCornerScale = if (inputCornerScale.isFinite()) inputCornerScale.coerceIn(0.50f, 1.50f) else 1f,
        inputBorderScale = if (inputBorderScale.isFinite()) inputBorderScale.coerceIn(0.30f, 1.80f) else 1f,
        cardSpacingScale = if (cardSpacingScale.isFinite()) cardSpacingScale.coerceIn(0.60f, 1.60f) else 1f,
        dividerAlphaScale = if (dividerAlphaScale.isFinite()) dividerAlphaScale.coerceIn(0f, 1.80f) else 1f,
        dividerThicknessDp = if (dividerThicknessDp.isFinite()) dividerThicknessDp.coerceIn(0.3f, 1.5f) else 0.5f,
        dialogCornerRadiusDp = if (dialogCornerRadiusDp.isFinite()) dialogCornerRadiusDp.coerceIn(14f, 38f) else 26f,
        dialogOpacityMultiplier = if (dialogOpacityMultiplier.isFinite()) dialogOpacityMultiplier.coerceIn(0.25f, 1.45f) else 1f,
        dialogDimAmount = if (dialogDimAmount.isFinite()) dialogDimAmount.coerceIn(0.08f, 0.75f) else 0.34f,
        dialogBorderIntensity = if (dialogBorderIntensity.isFinite()) dialogBorderIntensity.coerceIn(0f, 1.80f) else 1f,
        fontWeightOffset = fontWeightOffset.coerceIn(-150, 250),
        globalLetterSpacingSp = if (globalLetterSpacingSp.isFinite()) globalLetterSpacingSp.coerceIn(-0.4f, 1.8f) else 0f,
        globalLineHeightScale = if (globalLineHeightScale.isFinite()) globalLineHeightScale.coerceIn(0.85f, 1.28f) else 1f,
        titleScaleMultiplier = if (titleScaleMultiplier.isFinite()) titleScaleMultiplier.coerceIn(0.88f, 1.25f) else 1f,
        bounceIntensity = if (bounceIntensity.isFinite()) bounceIntensity.coerceIn(0f, 1.60f) else 1f,
        springDamping = if (springDamping.isFinite()) springDamping.coerceIn(0.28f, 0.88f) else 0.48f,
        springStiffness = if (springStiffness.isFinite()) springStiffness.coerceIn(220f, 850f) else 450f,
        animationSpeedScale = if (animationSpeedScale.isFinite()) animationSpeedScale.coerceIn(0.50f, 1.50f) else 1f,
        surfaceContrastDelta = if (surfaceContrastDelta.isFinite()) surfaceContrastDelta.coerceIn(-1f, 1f) else 0f,
        chatBubbleStyle = when (chatBubbleStyle.uppercase()) {
            "SOFT", "CARD", "MINIMAL" -> chatBubbleStyle.uppercase()
            else -> "SOFT"
        },
        chatBubbleOpacity = if (chatBubbleOpacity.isFinite()) chatBubbleOpacity.coerceIn(0.35f, 1.0f) else 1.0f,
        chatFontScale = if (chatFontScale.isFinite()) chatFontScale.coerceIn(0.85f, 1.25f) else 1.0f,
        chatLineHeightMultiplier = if (chatLineHeightMultiplier.isFinite()) chatLineHeightMultiplier.coerceIn(0.90f, 1.30f) else 1.0f,
        chatCodeFontScale = if (chatCodeFontScale.isFinite()) chatCodeFontScale.coerceIn(0.85f, 1.20f) else 1.0f,
        chatDensity = when (chatDensity.uppercase()) {
            "COMPACT", "COMFORTABLE", "AIRY" -> chatDensity.uppercase()
            else -> "COMFORTABLE"
        },
        wallpaperKind = when (wallpaperKind.uppercase()) {
            "NONE", "IMAGE", "ANIMATED", "SHADER" -> wallpaperKind.uppercase()
            else -> "NONE"
        },
        wallpaperUri = wallpaperUri.trim(),
        wallpaperShaderPreset = when (wallpaperShaderPreset.uppercase()) {
            "LIQUID_AURORA", "PEARL_GLASS", "STARDUST_DRIFT", "SOFT_RIPPLE" -> wallpaperShaderPreset.uppercase()
            else -> "LIQUID_AURORA"
        },
        wallpaperBlurDp = if (wallpaperBlurDp.isFinite()) wallpaperBlurDp.coerceIn(0f, 24f) else 0f,
        wallpaperScrimAlpha = if (wallpaperScrimAlpha.isFinite()) wallpaperScrimAlpha.coerceIn(0f, 0.75f) else 0.22f,
        wallpaperClockStyle = when (wallpaperClockStyle.uppercase()) {
            "DIGITAL_MINIMAL", "FLIP_CARD", "ANALOG_MINIMAL" -> wallpaperClockStyle.uppercase()
            else -> "DIGITAL_MINIMAL"
        },
        wallpaperClockPosition = when (wallpaperClockPosition.uppercase()) {
            "EMPTY_CENTER", "TOP_CENTER", "TOP_RIGHT" -> wallpaperClockPosition.uppercase()
            else -> "EMPTY_CENTER"
        },
        wallpaperClockOpacity = if (wallpaperClockOpacity.isFinite()) wallpaperClockOpacity.coerceIn(0.25f, 1.0f) else 0.85f,
        wallpaperClockScale = if (wallpaperClockScale.isFinite()) wallpaperClockScale.coerceIn(0.75f, 1.35f) else 1.0f,
    )
    }
}

@Serializable
@SerialName("io.github.mangi.nexo.data.model.AppearanceCanvasTint")
enum class AppearanceCanvasTint(val persistedValue: String) {
    DEFAULT("default"),
    WARM_PORCELAIN("warm_porcelain"),
    COOL_MIST("cool_mist"),
    EYE_CARE_CREAM("eye_care_cream"),
    DEEP_SLATE("deep_slate");

    companion object {
        fun fromPersistedValue(value: String?): AppearanceCanvasTint =
            entries.firstOrNull { it.persistedValue == value } ?: DEFAULT
    }
}

@Serializable
@SerialName("io.github.mangi.nexo.data.model.AppearanceIconStyle")
enum class AppearanceIconStyle(val persistedValue: String) {
    DUOTONE("duotone"),
    CLASSIC_WARM_HARMONY("classic_warm_harmony"),
    CLASSIC_CRYSTAL_RELIEF("classic_crystal_relief");

    companion object {
        fun fromPersistedValue(value: String?): AppearanceIconStyle = when (value) {
            "classic_warm_harmony", "dopamine_clash" -> CLASSIC_WARM_HARMONY
            "classic_crystal_relief", "neon_prism", "candy_pop" -> CLASSIC_CRYSTAL_RELIEF
            else -> DUOTONE
        }
    }
}

@Serializable
@SerialName("io.github.mangi.nexo.data.model.AppearanceDividerInset")
enum class AppearanceDividerInset(val persistedValue: String) {
    ALIGN_TEXT("align_text"),
    FULL_BLEED("full_bleed"),
    HIDDEN("hidden");

    companion object {
        fun fromPersistedValue(value: String?): AppearanceDividerInset =
            entries.firstOrNull { it.persistedValue == value } ?: ALIGN_TEXT
    }
}

@Serializable
@SerialName("io.github.mangi.nexo.data.model.AppearanceHapticStrength")
enum class AppearanceHapticStrength(val persistedValue: String) {
    OFF("off"),
    LIGHT_TICK("light_tick"),
    CRISP_TICK("crisp_tick"),
    MECHANICAL_CLICK("mechanical_click"),
    HEAVY_IMPACT("heavy_impact");

    companion object {
        fun fromPersistedValue(value: String?): AppearanceHapticStrength =
            entries.firstOrNull { it.persistedValue == value } ?: CRISP_TICK
    }
}

@Serializable
@SerialName("io.github.mangi.nexo.data.model.AppearancePerformanceMode")
enum class AppearancePerformanceMode(val persistedValue: String) {
    ULTRA_SMOOTH("ultra_smooth"),
    BALANCED("balanced"),
    MAX_FIDELITY("max_fidelity");

    companion object {
        fun fromPersistedValue(value: String?): AppearancePerformanceMode =
            entries.firstOrNull { it.persistedValue == value } ?: BALANCED
    }
}

@Serializable
@SerialName("io.github.mangi.nexo.data.model.AppearanceFontFamily")
enum class AppearanceFontFamily(val persistedValue: String) {
    OPPO_SANS("oppo_sans"),
    HARMONYOS_SANS("harmonyos_sans"),
    SYSTEM("system"),
    NOTO_SANS_SC("noto_sans_sc"),
    SANS_CLEAN_SQUARE("sans_clean_square"),
    SANS_GEOMETRIC_STD("sans_geometric_std"),
    DENGXIAN("dengxian"),
    MONOSPACE("monospace");

    companion object {
        fun fromPersistedValue(value: String?): AppearanceFontFamily = when (value) {
            "oppo_sans" -> OPPO_SANS
            "harmonyos_sans" -> HARMONYOS_SANS
            "system" -> SYSTEM
            "noto_sans_sc" -> NOTO_SANS_SC
            "sans_clean_square" -> OPPO_SANS
            "sans_geometric_std", "humanist", "sans_serif" -> HARMONYOS_SANS
            "dengxian" -> DENGXIAN
            "monospace", "jetbrains_mono" -> MONOSPACE
            else -> OPPO_SANS
        }
    }
}

@Serializable
@SerialName("io.github.mangi.nexo.data.model.AppearanceSkin")
enum class AppearanceSkin(val persistedValue: String) {
    CLASSIC("classic"),
    OMNI("omni"),
    AURORA("aurora"),
    FROST_GLASS("frost_glass"),
    LIQUID_GLASS("liquid_glass");

    val isGlass: Boolean get() = this == FROST_GLASS || this == LIQUID_GLASS

    companion object {
        fun fromPersistedValue(value: String?): AppearanceSkin = when (value) {
            "omni", "aurora" -> CLASSIC
            "frost_glass" -> LIQUID_GLASS
            else -> entries.firstOrNull { it.persistedValue == value } ?: CLASSIC
        }
    }
}

@Serializable
@SerialName("io.github.mangi.nexo.data.model.AppearanceGlassStyle")
enum class AppearanceGlassStyle(val persistedValue: String) {
    CLEAR("clear"),
    FROSTED("frosted");

    companion object {
        fun fromPersistedValue(value: String?): AppearanceGlassStyle =
            entries.firstOrNull { it.persistedValue == value } ?: CLEAR
    }
}

@Serializable
@SerialName("io.github.mangi.nexo.data.model.AppearanceThemeMode")
enum class AppearanceThemeMode(val persistedValue: String) {
    SYSTEM("system"),
    LIGHT("light"),
    DARK("dark");

    companion object {
        fun fromPersistedValue(value: String?): AppearanceThemeMode =
            entries.firstOrNull { it.persistedValue == value } ?: SYSTEM
    }
}

@Serializable
@SerialName("io.github.mangi.nexo.data.model.AppearancePaletteStyle")
enum class AppearancePaletteStyle(val persistedValue: String) {
    TONAL_SPOT("tonal_spot"),
    NEUTRAL("neutral"),
    VIBRANT("vibrant"),
    EXPRESSIVE("expressive"),
    RAINBOW("rainbow"),
    FRUIT_SALAD("fruit_salad"),
    MONOCHROME("monochrome"),
    FIDELITY("fidelity"),
    CONTENT("content");

    companion object {
        fun fromPersistedValue(value: String?): AppearancePaletteStyle =
            entries.firstOrNull { it.persistedValue == value } ?: TONAL_SPOT
    }
}

@Serializable
@SerialName("io.github.mangi.nexo.data.model.AppearanceAccentColor")
enum class AppearanceAccentColor(val persistedValue: String) {
    SYSTEM("system"),
    BLUE("blue"),
    PURPLE("purple"),
    PINK("pink"),
    RED("red"),
    ORANGE("orange"),
    YELLOW("yellow"),
    GREEN("green"),
    TEAL("teal");

    companion object {
        fun fromPersistedValue(value: String?): AppearanceAccentColor =
            entries.firstOrNull { it.persistedValue == value } ?: SYSTEM
    }
}

@Serializable
@SerialName("io.github.mangi.nexo.data.model.AppearanceTopBarBlurStyle")
enum class AppearanceTopBarBlurStyle(val persistedValue: String) {
    GAUSSIAN("gaussian"),
    PROGRESSIVE("progressive");

    companion object {
        fun fromPersistedValue(value: String?): AppearanceTopBarBlurStyle =
            entries.firstOrNull { it.persistedValue == value } ?: GAUSSIAN
    }
}

fun normalizeInterfaceScale(value: Float): Float =
    if (value.isFinite()) {
        value.coerceIn(MIN_INTERFACE_SCALE, MAX_INTERFACE_SCALE)
    } else {
        DEFAULT_INTERFACE_SCALE
    }
