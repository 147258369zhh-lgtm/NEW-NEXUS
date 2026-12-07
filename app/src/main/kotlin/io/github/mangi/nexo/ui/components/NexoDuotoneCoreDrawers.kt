package io.github.mangi.nexo.ui.components

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import io.github.mangi.nexo.data.model.AppearanceIconStyle
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Restrained OPPO ColorOS 16 semantic icon palette (Light & Dark calibrated, zero neon overdrive).
 */
internal object ColorOsIconPalette {
    val CobaltBlueLight = Color(0xFF2E6BFF)
    val CobaltBlueDark = Color(0xFF5388FF)

    val LeafGreenLight = Color(0xFF4CC43B)
    val LeafGreenDark = Color(0xFF62D450)

    val WarmCoralLight = Color(0xFFF2763B)
    val WarmCoralDark = Color(0xFFFF8D57)

    val SoftAmberLight = Color(0xFFF0B429)
    val SoftAmberDark = Color(0xFFF7C64A)

    val CrimsonLight = Color(0xFFE52B50)
    val CrimsonDark = Color(0xFFFF5272)
}

@Immutable
internal data class ColorOsIconPaintSpec(
    val baseColor: Color,
    val topColor: Color,
    val bottomColor: Color,
    val softTintColor: Color,
    val badgeFillAlpha: Float,
    val diagonalGradient: Boolean,
)

private data class IconHsv(val h: Float, val s: Float, val v: Float)

private fun Color.toIconHsv(): IconHsv {
    val r = red.coerceIn(0f, 1f)
    val g = green.coerceIn(0f, 1f)
    val b = blue.coerceIn(0f, 1f)
    val cMax = max(r, max(g, b))
    val cMin = min(r, min(g, b))
    val delta = cMax - cMin
    val hRaw = when {
        delta < 0.0001f -> 0f
        cMax == r -> 60f * (((g - b) / delta) % 6f)
        cMax == g -> 60f * (((b - r) / delta) + 2f)
        else -> 60f * (((r - g) / delta) + 4f)
    }
    val h = ((hRaw % 360f) + 360f) % 360f
    val s = if (cMax < 0.0001f) 0f else (delta / cMax).coerceIn(0f, 1f)
    return IconHsv(h, s, cMax.coerceIn(0f, 1f))
}

private fun IconHsv.toComposeColor(alpha: Float = 1f): Color {
    val hue = ((h % 360f) + 360f) % 360f
    val sat = s.coerceIn(0f, 1f)
    val value = v.coerceIn(0f, 1f)
    val c = value * sat
    val x = c * (1f - abs(((hue / 60f) % 2f) - 1f))
    val m = value - c
    val (r1, g1, b1) = when {
        hue < 60f -> Triple(c, x, 0f)
        hue < 120f -> Triple(x, c, 0f)
        hue < 180f -> Triple(0f, c, x)
        hue < 240f -> Triple(0f, x, c)
        hue < 300f -> Triple(x, 0f, c)
        else -> Triple(c, 0f, x)
    }
    return Color(
        red = (r1 + m).coerceIn(0f, 1f),
        green = (g1 + m).coerceIn(0f, 1f),
        blue = (b1 + m).coerceIn(0f, 1f),
        alpha = alpha.coerceIn(0f, 1f),
    )
}

/**
 * Calibrates canonical ColorOS icon tones (and tames any legacy neon tint) for Light & Dark modes.
 */
internal fun resolveColorOsIconTint(rawAccent: Color, isDark: Boolean): Color {
    val rgb = rawAccent.toArgb() and 0x00FFFFFF
    return when (rgb) {
        0x2E6BFF, 0x5388FF, 0x3B7BF6, 0x1D7AFC, 0x00B4D8 ->
            if (isDark) ColorOsIconPalette.CobaltBlueDark else ColorOsIconPalette.CobaltBlueLight
        0x4CC43B, 0x62D450, 0x00C853, 0x22BE7A ->
            if (isDark) ColorOsIconPalette.LeafGreenDark else ColorOsIconPalette.LeafGreenLight
        0xF2763B, 0xFF8D57, 0xFF9500 ->
            if (isDark) ColorOsIconPalette.WarmCoralDark else ColorOsIconPalette.WarmCoralLight
        0xF0B429, 0xF7C64A, 0xFFAC2B ->
            if (isDark) ColorOsIconPalette.SoftAmberDark else ColorOsIconPalette.SoftAmberLight
        0xE52B50, 0xFF5272, 0xFF3B30, 0xFF2D78 ->
            if (isDark) ColorOsIconPalette.CrimsonDark else ColorOsIconPalette.CrimsonLight
        else -> {
            val hsv = rawAccent.toIconHsv()
            if (hsv.s < 0.06f) {
                rawAccent
            } else if (isDark) {
                IconHsv(
                    h = hsv.h,
                    s = hsv.s.coerceIn(0.24f, 0.72f),
                    v = hsv.v.coerceIn(0.84f, 0.98f),
                ).toComposeColor(alpha = rawAccent.alpha)
            } else {
                IconHsv(
                    h = hsv.h,
                    s = hsv.s.coerceIn(0.24f, 0.82f),
                    v = hsv.v.coerceIn(0.68f, 0.94f),
                ).toComposeColor(alpha = rawAccent.alpha)
            }
        }
    }
}

/**
 * Resolves the flat ColorOS 2-stop micro-gradient and optional soft squircle tint for an icon.
 * Treats the persisted default `vibrancy = 1.35f` as the pure neutral ColorOS baseline (zero neon overdrive).
 */
internal fun resolveColorOsIconPaintSpec(
    accent: Color,
    isDark: Boolean,
    enabled: Boolean,
    style: AppearanceIconStyle,
    vibrancy: Float,
    secondaryAlpha: Float,
): ColorOsIconPaintSpec {
    val calibrated = resolveColorOsIconTint(accent, isDark)
    val vib = vibrancy.coerceIn(0.50f, 2.50f)
    val adjustedBase = when {
        vib < 1.0f -> {
            val mute = ((1.0f - vib) / 0.50f).coerceIn(0f, 1f)
            val hsv = calibrated.toIconHsv()
            IconHsv(
                h = hsv.h,
                s = (hsv.s * (1f - mute * 0.30f)).coerceIn(0.16f, 0.86f),
                v = hsv.v,
            ).toComposeColor()
        }
        vib > 1.45f -> {
            val mildLift = ((vib - 1.45f) / 1.05f).coerceIn(0f, 1f)
            val hsv = calibrated.toIconHsv()
            IconHsv(
                h = hsv.h,
                s = (hsv.s + (0.88f - hsv.s).coerceAtLeast(0f) * mildLift * 0.35f).coerceIn(0.20f, 0.88f),
                v = (hsv.v + (0.98f - hsv.v).coerceAtLeast(0f) * mildLift * 0.25f).coerceIn(0.65f, 0.98f),
            ).toComposeColor()
        }
        else -> calibrated
    }

    val fgAlpha = if (enabled) 1f else 0.38f
    val softTintAlpha = (if (isDark) 0.16f else 0.12f) * if (enabled) 1f else 0.55f
    val softTintColor = adjustedBase.copy(alpha = softTintAlpha)

    return when (style) {
        AppearanceIconStyle.DUOTONE -> {
            // Pure ColorOS flat clean micro-gradient: whisper ~6-8% luminance lift at top, pure ColorOS tone at bottom.
            val topLift = if (isDark) 0.10f else 0.07f
            ColorOsIconPaintSpec(
                baseColor = adjustedBase.copy(alpha = fgAlpha),
                topColor = lerp(adjustedBase, Color.White, topLift).copy(alpha = fgAlpha),
                bottomColor = adjustedBase.copy(alpha = fgAlpha),
                softTintColor = softTintColor,
                badgeFillAlpha = 0f,
                diagonalGradient = false,
            )
        }
        AppearanceIconStyle.CLASSIC_WARM_HARMONY -> {
            // Gentle analogous ColorOS 2-tone diagonal gradient on the same crisp vector glyph.
            val hsv = adjustedBase.toIconHsv()
            val topTone = IconHsv(
                h = hsv.h - 10f,
                s = (hsv.s * 0.92f).coerceIn(0.20f, 0.84f),
                v = (hsv.v + (1f - hsv.v) * (if (isDark) 0.24f else 0.16f)).coerceIn(0.72f, 0.98f),
            ).toComposeColor(alpha = fgAlpha)
            val bottomTone = IconHsv(
                h = hsv.h + 5f,
                s = (hsv.s * 1.03f).coerceIn(0.24f, 0.86f),
                v = (hsv.v * 0.96f).coerceIn(0.62f, 0.96f),
            ).toComposeColor(alpha = fgAlpha)
            ColorOsIconPaintSpec(
                baseColor = adjustedBase.copy(alpha = fgAlpha),
                topColor = topTone,
                bottomColor = bottomTone,
                softTintColor = softTintColor,
                badgeFillAlpha = 0f,
                diagonalGradient = true,
            )
        }
        AppearanceIconStyle.CLASSIC_CRYSTAL_RELIEF -> {
            // ColorOS soft-tinted rounded squircle badge with crisp inset vector glyph.
            val alphaMul = (secondaryAlpha.coerceIn(0.18f, 0.85f) / 0.45f).coerceIn(0.65f, 1.35f)
            val badgeAlpha = ((if (isDark) 0.16f else 0.12f) * alphaMul).coerceIn(0.08f, 0.22f) *
                if (enabled) 1f else 0.55f
            val topLift = if (isDark) 0.11f else 0.08f
            ColorOsIconPaintSpec(
                baseColor = adjustedBase.copy(alpha = fgAlpha),
                topColor = lerp(adjustedBase, Color.White, topLift).copy(alpha = fgAlpha),
                bottomColor = adjustedBase.copy(alpha = fgAlpha),
                softTintColor = adjustedBase.copy(alpha = badgeAlpha),
                badgeFillAlpha = badgeAlpha,
                diagonalGradient = false,
            )
        }
    }
}
