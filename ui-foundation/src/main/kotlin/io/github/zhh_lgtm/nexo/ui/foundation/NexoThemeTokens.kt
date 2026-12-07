package io.github.zhh_lgtm.nexo.ui.foundation

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.zhh_lgtm.nexo.application.api.AppearanceGlassStyle
import io.github.zhh_lgtm.nexo.application.api.AppearanceSkin
import io.github.zhh_lgtm.nexo.kernel.api.PluginThemeSkin
import io.github.zhh_lgtm.nexo.kernel.api.PluginThemeTokens
import java.util.Locale
import kotlin.math.roundToInt

/** Fixed chat/meeting composer corner radius (~77% of 26dp baseline), permanently decoupled from card radius DIY slider. */
const val NEXO_COMPOSER_FIXED_CORNER_RADIUS_DP: Float = 20f

/** Canonical surface palette resolved for Classic or Apple Liquid Glass. */
@Immutable
data class NexoSurfaceTokens(
    val canvas: Color,
    val card: Color,
    val cardElevated: Color,
    val nestedWell: Color,
    val control: Color,
    val overlay: Color,
    val scrim: Color,
)

/** Calibrated hairline, divider, and directional specular catchlight tokens. */
@Immutable
data class NexoBorderTokens(
    val hairlineWidth: Dp = 0.5.dp,
    val hairlineColor: Color,
    val dividerColor: Color,
    val specularTop: Color,
    val specularMid: Color,
    val specularBottom: Color,
    val topSheenAlpha: Float,
    val dividerThickness: Dp = hairlineWidth,
)

/** Concentric corner radii so nested elements maintain mathematically aligned arcs. */
@Immutable
data class NexoRadiusTokens(
    val xs: Dp,
    val sm: Dp,
    val md: Dp,
    val card: Dp,
    val lg: Dp,
    val composer: Dp,
    val sheet: Dp,
) {
    fun innerFor(outer: Dp, inset: Dp): Dp = (outer - inset).coerceAtLeast(6.dp)
}

/** Optical spacing rhythm shared across pages, grouped cards, rows, and chips. */
@Immutable
data class NexoSpacingTokens(
    val pageHorizontal: Dp = 16.dp,
    val cardHorizontal: Dp = 16.dp,
    val cardVertical: Dp = 14.dp,
    val rowHorizontal: Dp = 16.dp,
    val rowVertical: Dp = 13.dp,
    val sectionGap: Dp = 18.dp,
    val groupGap: Dp = 10.dp,
    val chipHorizontal: Dp = 12.dp,
    val chipVertical: Dp = 6.dp,
)

/** Soft calibrated ambient/spot shadow depth (Apple-grade low-contrast shadows). */
@Immutable
data class NexoElevationTokens(
    val cardShadow: Dp,
    val ambientAlpha: Float,
    val spotAlpha: Float,
)

/** Real translucent glass optical material tokens with pre-multiplied alpha fill. */
@Immutable
data class NexoGlassTokens(
    val fillColor: Color,
    val blurRadius: Dp,
    val specularWidth: Dp = 0.55.dp,
    val refractionEnabled: Boolean,
    val noiseCoefficient: Float,
) {
    val fillAlpha: Float get() = fillColor.alpha
}

/** Typography micro-tracking and muted hierarchy tokens. */
@Immutable
data class NexoTypographyTokens(
    val titleLetterSpacing: TextUnit = (-0.2).sp,
    val labelLetterSpacing: TextUnit = 0.1.sp,
    val mutedAlpha: Float = 0.62f,
)

/**
 * Single canonical visual token tree for Nexo UI and Plugin 2.0 WebViews.
 * Legacy skins normalize deterministically to [AppearanceSkin.CLASSIC] or [AppearanceSkin.LIQUID_GLASS].
 */
@Immutable
data class NexoThemeTokens(
    val skin: AppearanceSkin,
    val isDark: Boolean,
    val glassStyle: AppearanceGlassStyle,
    val accent: Color,
    val onAccent: Color,
    val onSurface: Color,
    val onSurfaceMuted: Color,
    val surface: NexoSurfaceTokens,
    val border: NexoBorderTokens,
    val radius: NexoRadiusTokens,
    val spacing: NexoSpacingTokens,
    val elevation: NexoElevationTokens,
    val glass: NexoGlassTokens,
    val typography: NexoTypographyTokens = NexoTypographyTokens(),
    val canvasUnderlay: Color = Color.Transparent,
) {
    val isGlass: Boolean get() = skin.isGlass

    /** Deterministic pure-Kotlin projection for zero-FOUC Plugin 2.0 WebView CSS injection. */
    fun toPluginThemeTokens(): PluginThemeTokens {
        val pluginSkin = if (isGlass) PluginThemeSkin.LIQUID_GLASS else PluginThemeSkin.CLASSIC
        val radiusPx = radius.card.value.roundToInt().coerceIn(0, 64)
        val blurPx = if (isGlass) glass.blurRadius.value.roundToInt().coerceIn(0, 80) else 0
        val glassOpacity = if (isGlass) glass.fillColor.alpha.coerceIn(0.05f, 0.96f) else 1.0f
        val glassBgColor = if (isGlass) glass.fillColor else surface.card
        val glassBorderColor = if (isGlass) {
            if (isDark) Color.White.copy(alpha = 0.16f) else Color.White.copy(alpha = 0.68f)
        } else {
            border.hairlineColor
        }
        return PluginThemeTokens(
            skin = pluginSkin,
            isDark = isDark,
            bgHex = surface.canvas.toCssHex(),
            surfaceHex = surface.card.toCssHex(),
            surface2Hex = surface.nestedWell.toCssHex(),
            borderRgba = border.hairlineColor.toCssRgba(),
            textHex = onSurface.toCssHex(),
            mutedHex = onSurfaceMuted.toCssHex(),
            primaryHex = accent.toCssHex(),
            primaryFgHex = onAccent.toCssHex(),
            radiusPx = radiusPx,
            glassBlurPx = blurPx,
            glassBgRgba = glassBgColor.toCssRgba(),
            glassBorderRgba = glassBorderColor.toCssRgba(),
            glassOpacity = glassOpacity,
            glassHighlightRgba = border.specularTop.toCssRgba(),
        )
    }
}

/** Canonicalizes legacy persisted skins into the dual Classic / Liquid Glass system. */
fun canonicalAppearanceSkin(skin: AppearanceSkin): AppearanceSkin =
    if (skin.isGlass) AppearanceSkin.LIQUID_GLASS else AppearanceSkin.CLASSIC

fun resolveNexoThemeTokens(
    skin: AppearanceSkin,
    isDark: Boolean,
    glassStyle: AppearanceGlassStyle = AppearanceGlassStyle.CLEAR,
    pureBlack: Boolean = false,
    accent: Color = if (isDark) Color(0xFF5388FF) else Color(0xFF2E6BFF),
    onSurface: Color = if (isDark) Color(0xFFF2F5FA) else Color(0xFF111827),
    onSurfaceMuted: Color = if (isDark) Color(0xFFA8B0BE) else Color(0xFF5B6270),
    canvasOverride: Color? = null,
    cornerRadiusScale: Float = 1f,
    spacingScale: Float = 1f,
    pageHorizontalMargin: Dp = 16.dp,
    rowVerticalPadding: Dp = 13.dp,
    glassOpacityMultiplier: Float = 1f,
    glassBlurMultiplier: Float = 1f,
    borderIntensity: Float = 1f,
    refractionEnabled: Boolean = true,
    surfaceShadowEnabled: Boolean = true,
    dividerThickness: Dp = 0.5.dp,
    dividerAlphaScale: Float = 1f,
    surfaceContrastDelta: Float = 0f,
    referenceCanvas: Color? = null,
): NexoThemeTokens {
    val canonicalSkin = canonicalAppearanceSkin(skin)
    val isGlass = canonicalSkin.isGlass
    val clear = glassStyle == AppearanceGlassStyle.CLEAR
    val rScale = cornerRadiusScale.coerceIn(0.55f, 1.50f)
    val sScale = spacingScale.coerceIn(0.60f, 1.60f)
    val opMul = glassOpacityMultiplier.coerceIn(0.20f, 1.80f)
    val blurMul = glassBlurMultiplier.coerceIn(0f, 2.20f)
    val contrastDelta = if (surfaceContrastDelta.isFinite()) surfaceContrastDelta.coerceIn(-1f, 1f) else 0f
    val bScale = borderIntensity.coerceIn(0f, 2f)
    val dScale = dividerAlphaScale.coerceIn(0f, 1.80f)
    val dThickness = dividerThickness.value.coerceIn(0.3f, 1.5f).dp
    val darkDividerAlpha = (0.08f * dScale).coerceIn(0f, 0.36f)
    val lightDividerAlpha = (0.06f * dScale).coerceIn(0f, 0.36f)
    val classicLightDividerAlpha = (0.063f * dScale).coerceIn(0f, 0.36f)

    val onAccent = if (accent.luminance() > 0.58f) Color(0xFF0F172A) else Color.White

    val rawGlassFillAlpha = when {
        !isGlass -> 1.0f
        isDark && clear -> (0.38f * opMul).coerceIn(0.14f, 0.90f)
        isDark -> (0.62f * opMul).coerceIn(0.20f, 0.94f)
        clear -> (0.44f * opMul).coerceIn(0.16f, 0.92f)
        else -> (0.68f * opMul).coerceIn(0.24f, 0.96f)
    }
    val glassFillAlpha = rawGlassFillAlpha
    val glassFillBase = when {
        !isGlass && isDark -> Color(0xFF1A1D24)
        !isGlass -> Color.White
        isDark && clear -> Color(0xFF161A24)
        isDark -> Color(0xFF191D28)
        else -> Color.White
    }
    val glassFillColor = glassFillBase.copy(alpha = glassFillAlpha)

    val defaultCanvas = when {
        pureBlack && isDark -> Color.Black
        isGlass && isDark -> Color(0xFF0B0E14)
        isGlass -> Color(0xFFF4F6FA)
        isDark -> Color(0xFF0F1115)
        else -> Color(0xFFF5F6F8)
    }
    val canvas = canvasOverride ?: adjustCanvasSurfaceForContrast(
        base = defaultCanvas,
        isDark = isDark,
        delta = contrastDelta,
        pureBlack = pureBlack,
    )

    val surface = when {
        isGlass && isDark -> NexoSurfaceTokens(
            canvas = canvas,
            card = glassFillColor,
            cardElevated = Color(0xFF202533).copy(alpha = (glassFillAlpha + 0.08f).coerceIn(0.18f, 0.95f)),
            nestedWell = Color(0xFF222735).copy(alpha = (glassFillAlpha + 0.04f).coerceIn(0.16f, 0.92f)),
            control = Color(0xFF252B3A).copy(alpha = (glassFillAlpha + 0.10f).coerceIn(0.20f, 0.94f)),
            overlay = Color(0xFF1A1E29).copy(alpha = (glassFillAlpha + 0.16f).coerceIn(0.30f, 0.96f)),
            scrim = Color.Black.copy(alpha = 0.44f),
        )
        isGlass -> NexoSurfaceTokens(
            canvas = canvas,
            card = glassFillColor,
            cardElevated = Color(0xFFFAFAFD).copy(alpha = (glassFillAlpha + 0.12f).coerceIn(0.26f, 0.96f)),
            nestedWell = Color(0xFFEEF1F6).copy(alpha = (glassFillAlpha + 0.06f).coerceIn(0.22f, 0.94f)),
            control = Color.White.copy(alpha = (glassFillAlpha + 0.18f).coerceIn(0.32f, 0.96f)),
            overlay = Color(0xFFFCFDFE).copy(alpha = (glassFillAlpha + 0.20f).coerceIn(0.42f, 0.96f)),
            scrim = Color(0xFF0F172A).copy(alpha = 0.24f),
        )
        isDark -> NexoSurfaceTokens(
            canvas = canvas,
            card = Color(0xFF1A1D24),
            cardElevated = Color(0xFF222630),
            nestedWell = Color(0xFF242833),
            control = Color(0xFF2A2F3C),
            overlay = Color(0xFF1F232C),
            scrim = Color.Black.copy(alpha = 0.54f),
        )
        else -> NexoSurfaceTokens(
            canvas = canvas,
            card = Color.White,
            cardElevated = Color(0xFFFAFBFD),
            nestedWell = Color(0xFFF1F2F6),
            control = Color.White,
            overlay = Color.White,
            scrim = Color(0xFF0F172A).copy(alpha = 0.26f),
        )
    }

    val border = when {
        isGlass && isDark -> NexoBorderTokens(
            hairlineWidth = 0.5.dp,
            hairlineColor = Color.White.copy(alpha = (0.11f * bScale).coerceIn(0f, 0.42f)),
            dividerColor = Color.White.copy(alpha = darkDividerAlpha),
            specularTop = Color.White.copy(alpha = (0.34f * bScale).coerceIn(0f, 0.75f)),
            specularMid = Color.White.copy(alpha = (0.04f * bScale).coerceIn(0f, 0.22f)),
            specularBottom = Color.White.copy(alpha = (0.12f * bScale).coerceIn(0f, 0.38f)),
            topSheenAlpha = 0.065f,
            dividerThickness = dThickness,
        )
        isGlass -> NexoBorderTokens(
            hairlineWidth = 0.5.dp,
            hairlineColor = Color(0xFF0F172A).copy(alpha = (0.075f * bScale).coerceIn(0f, 0.32f)),
            dividerColor = Color(0xFF0F172A).copy(alpha = lightDividerAlpha),
            specularTop = Color.White.copy(alpha = (0.86f * bScale).coerceIn(0f, 0.98f)),
            specularMid = Color.White.copy(alpha = (0.10f * bScale).coerceIn(0f, 0.35f)),
            specularBottom = Color.White.copy(alpha = (0.30f * bScale).coerceIn(0f, 0.62f)),
            topSheenAlpha = 0.14f,
            dividerThickness = dThickness,
        )
        isDark -> NexoBorderTokens(
            hairlineWidth = 0.5.dp,
            hairlineColor = Color.White.copy(alpha = (0.06f * bScale).coerceIn(0f, 0.32f)),
            // Composited on #1A1D24 at default dScale=1f -> ColorOS dark hairline #272B35.
            dividerColor = Color(0xFFB8C7F2).copy(alpha = darkDividerAlpha),
            specularTop = Color.White.copy(alpha = (0.045f * bScale).coerceIn(0f, 0.22f)),
            specularMid = Color.Transparent,
            specularBottom = Color.White.copy(alpha = (0.02f * bScale).coerceIn(0f, 0.12f)),
            topSheenAlpha = 0.015f,
            dividerThickness = dThickness,
        )
        else -> NexoBorderTokens(
            hairlineWidth = 0.5.dp,
            hairlineColor = Color(0xFF0F172A).copy(alpha = (0.045f * bScale).coerceIn(0f, 0.28f)),
            // Composited on #FFFFFF at default dScale=1f -> ColorOS light hairline #EFEFF2.
            dividerColor = Color(0xFF000030).copy(alpha = classicLightDividerAlpha),
            specularTop = Color.White.copy(alpha = (0.48f * bScale).coerceIn(0f, 0.80f)),
            specularMid = Color.Transparent,
            specularBottom = Color.White.copy(alpha = (0.12f * bScale).coerceIn(0f, 0.30f)),
            topSheenAlpha = 0.02f,
            dividerThickness = dThickness,
        )
    }

    val radius = NexoRadiusTokens(
        xs = (10f * rScale).dp,
        sm = (14f * rScale).dp,
        md = (18f * rScale).dp,
        card = (22f * rScale).dp,
        lg = (26f * rScale).dp,
        // 对话/会议室输入框固定为基线 26dp 的约 77%（20dp），不再随全局卡片圆角曲率滑块变形。
        composer = NEXO_COMPOSER_FIXED_CORNER_RADIUS_DP.dp,
        sheet = (30f * rScale).dp,
    )

    val spacing = NexoSpacingTokens(
        pageHorizontal = pageHorizontalMargin,
        cardHorizontal = 16.dp,
        cardVertical = 14.dp,
        rowHorizontal = 16.dp,
        rowVertical = rowVerticalPadding,
        sectionGap = (18f * sScale).dp,
        groupGap = (10f * sScale).dp,
        chipHorizontal = 12.dp,
        chipVertical = 6.dp,
    )

    val elevation = NexoElevationTokens(
        cardShadow = if (!surfaceShadowEnabled) 0.dp else if (isGlass) 2.5.dp else 0.75.dp,
        ambientAlpha = if (isDark) 0.18f else if (isGlass) 0.028f else 0.014f,
        spotAlpha = if (isDark) 0.24f else if (isGlass) 0.042f else 0.020f,
    )

    val glass = NexoGlassTokens(
        fillColor = glassFillColor,
        blurRadius = if (isGlass) ((if (clear) 16f else 24f) * blurMul).coerceIn(0f, 38f).dp else 0.dp,
        specularWidth = 0.55.dp,
        refractionEnabled = isGlass && refractionEnabled,
        noiseCoefficient = if (!isGlass) 0f else if (clear) 0.005f else 0.014f,
    )

    return NexoThemeTokens(
        skin = canonicalSkin,
        isDark = isDark,
        glassStyle = glassStyle,
        accent = accent,
        onAccent = onAccent,
        onSurface = onSurface,
        onSurfaceMuted = onSurfaceMuted,
        surface = surface,
        border = border,
        radius = radius,
        spacing = spacing,
        elevation = elevation,
        glass = glass,
        canvasUnderlay = canvasRestorationColor(canvas, referenceCanvas ?: canvasOverride ?: defaultCanvas),
    )
}

val LocalNexoThemeTokens = staticCompositionLocalOf {
    resolveNexoThemeTokens(
        skin = AppearanceSkin.CLASSIC,
        isDark = false,
    )
}

internal fun adjustCanvasSurfaceForContrast(
    base: Color,
    isDark: Boolean,
    delta: Float,
    pureBlack: Boolean = false,
): Color {
    val d = if (delta.isFinite()) delta.coerceIn(-1f, 1f) else 0f
    if (d == 0f || (isDark && pureBlack && d >= 0f)) return base
    return if (isDark) {
        if (d > 0f) {
            lerp(base, Color.Black, d * 0.96f)
        } else {
            val target = if (pureBlack) Color(0xFF151820) else Color(0xFF191C23)
            lerp(base, target, (-d) * 0.92f)
        }
    } else {
        if (d > 0f) {
            lerp(base, Color(0xFFCDCDCD), d)
        } else {
            lerp(base, Color.White, (-d) * 0.96f)
        }
    }
}

/** Least opaque source-over tint that restores the reference canvas beneath a translucent material. */
private fun canvasRestorationColor(actual: Color, reference: Color): Color {
    if (actual == reference) return Color.Transparent

    fun requiredAlpha(from: Float, to: Float): Float = when {
        to > from -> (to - from) / (1f - from)
        to < from -> (from - to) / from
        else -> 0f
    }
    val alpha = maxOf(
        requiredAlpha(actual.red, reference.red),
        requiredAlpha(actual.green, reference.green),
        requiredAlpha(actual.blue, reference.blue),
    )
    if (alpha <= 0f) return Color.Transparent
    fun channel(from: Float, to: Float) = (from + (to - from) / alpha).coerceIn(0f, 1f)
    return Color(
        channel(actual.red, reference.red),
        channel(actual.green, reference.green),
        channel(actual.blue, reference.blue),
        alpha,
    )
}

internal fun Color.toCssHex(): String {
    val argb = toArgb()
    val r = (argb ushr 16) and 0xFF
    val g = (argb ushr 8) and 0xFF
    val b = argb and 0xFF
    return String.format(Locale.US, "#%02X%02X%02X", r, g, b)
}

internal fun Color.toCssRgba(): String {
    val argb = toArgb()
    val r = (argb ushr 16) and 0xFF
    val g = (argb ushr 8) and 0xFF
    val b = argb and 0xFF
    val a = ((argb ushr 24) and 0xFF) / 255f
    return String.format(Locale.US, "rgba(%d,%d,%d,%.2f)", r, g, b, a)
}
