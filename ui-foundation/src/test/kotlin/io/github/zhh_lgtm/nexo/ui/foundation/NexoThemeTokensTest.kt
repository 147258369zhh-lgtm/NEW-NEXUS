package io.github.zhh_lgtm.nexo.ui.foundation

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.dp
import io.github.zhh_lgtm.nexo.application.api.AppearanceGlassStyle
import io.github.zhh_lgtm.nexo.application.api.AppearanceSkin
import io.github.zhh_lgtm.nexo.kernel.api.PluginThemeSkin
import kotlin.math.max
import kotlin.math.min
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NexoThemeTokensTest {

    @Test
    fun canonicalizesLegacySkinsIntoClassicAndLiquidGlass() {
        assertEquals(AppearanceSkin.CLASSIC, canonicalAppearanceSkin(AppearanceSkin.CLASSIC))
        assertEquals(AppearanceSkin.CLASSIC, canonicalAppearanceSkin(AppearanceSkin.OMNI))
        assertEquals(AppearanceSkin.CLASSIC, canonicalAppearanceSkin(AppearanceSkin.AURORA))
        assertEquals(AppearanceSkin.LIQUID_GLASS, canonicalAppearanceSkin(AppearanceSkin.LIQUID_GLASS))
        assertEquals(AppearanceSkin.LIQUID_GLASS, canonicalAppearanceSkin(AppearanceSkin.FROST_GLASS))

        val fromOmni = resolveNexoThemeTokens(skin = AppearanceSkin.OMNI, isDark = false)
        assertEquals(AppearanceSkin.CLASSIC, fromOmni.skin)
        assertFalse(fromOmni.isGlass)

        val fromFrost = resolveNexoThemeTokens(skin = AppearanceSkin.FROST_GLASS, isDark = true)
        assertEquals(AppearanceSkin.LIQUID_GLASS, fromFrost.skin)
        assertTrue(fromFrost.isGlass)
    }

    @Test
    fun concentricCornerRadiiAndHairlineWidthHoldAcrossAllModes() {
        val variants = listOf(
            resolveNexoThemeTokens(AppearanceSkin.CLASSIC, isDark = false),
            resolveNexoThemeTokens(AppearanceSkin.CLASSIC, isDark = true),
            resolveNexoThemeTokens(AppearanceSkin.LIQUID_GLASS, isDark = false, glassStyle = AppearanceGlassStyle.CLEAR),
            resolveNexoThemeTokens(AppearanceSkin.LIQUID_GLASS, isDark = true, glassStyle = AppearanceGlassStyle.FROSTED),
        )
        variants.forEach { tokens ->
            assertEquals(0.5.dp, tokens.border.hairlineWidth)
            assertTrue(tokens.radius.xs < tokens.radius.sm)
            assertTrue(tokens.radius.sm < tokens.radius.md)
            assertTrue(tokens.radius.md < tokens.radius.card)
            assertTrue(tokens.radius.card < tokens.radius.lg)
            val inner = tokens.radius.innerFor(tokens.radius.card, 6.dp)
            assertTrue("Expected concentric inner $inner < outer ${tokens.radius.card}", inner < tokens.radius.card)
            assertEquals(inner, concentricCornerRadius(tokens.radius.card, 6.dp))
        }
    }

    @Test
    fun liquidGlassUsesRealTranslucentFillAlphaAndNonZeroBlur() {
        val lightClear = resolveNexoThemeTokens(
            skin = AppearanceSkin.LIQUID_GLASS,
            isDark = false,
            glassStyle = AppearanceGlassStyle.CLEAR,
        )
        val lightFrosted = resolveNexoThemeTokens(
            skin = AppearanceSkin.LIQUID_GLASS,
            isDark = false,
            glassStyle = AppearanceGlassStyle.FROSTED,
        )
        val darkClear = resolveNexoThemeTokens(
            skin = AppearanceSkin.LIQUID_GLASS,
            isDark = true,
            glassStyle = AppearanceGlassStyle.CLEAR,
        )
        val classic = resolveNexoThemeTokens(
            skin = AppearanceSkin.CLASSIC,
            isDark = false,
        )

        assertTrue(lightClear.glass.fillAlpha in 0.20f..0.85f)
        assertTrue(lightFrosted.glass.fillAlpha > lightClear.glass.fillAlpha)
        assertTrue(lightFrosted.glass.fillAlpha < 0.95f)
        assertTrue(darkClear.glass.fillAlpha in 0.20f..0.85f)
        assertTrue(lightClear.glass.blurRadius >= 12.dp)
        assertTrue(lightFrosted.glass.blurRadius > lightClear.glass.blurRadius)

        assertEquals(1.0f, classic.glass.fillAlpha, 0.001f)
        assertEquals(0.dp, classic.glass.blurRadius)
        assertEquals(Color(0xFFF5F6F8), classic.surface.canvas)
        assertEquals(Color.White, classic.surface.card)
        assertEquals(22.dp, classic.radius.card)

        val classicDark = resolveNexoThemeTokens(
            skin = AppearanceSkin.CLASSIC,
            isDark = true,
        )
        assertEquals(Color(0xFF0F1115), classicDark.surface.canvas)
        assertEquals(Color(0xFF1A1D24), classicDark.surface.card)
        assertEquals(22.dp, classicDark.radius.card)
    }

    @Test
    fun toPluginThemeTokensPreservesRealTranslucentGlassAndHighlightParity() {
        val classicDark = resolveNexoThemeTokens(
            skin = AppearanceSkin.CLASSIC,
            isDark = true,
            pureBlack = true,
        )
        val classicPlugin = classicDark.toPluginThemeTokens()
        assertEquals(PluginThemeSkin.CLASSIC, classicPlugin.skin)
        assertTrue(classicPlugin.isDark)
        assertEquals("#000000", classicPlugin.bgHex)
        assertEquals(0, classicPlugin.glassBlurPx)
        assertEquals(1.0f, classicPlugin.glassOpacity, 0.001f)
        assertEquals(22, classicPlugin.radiusPx)

        val glassLight = resolveNexoThemeTokens(
            skin = AppearanceSkin.LIQUID_GLASS,
            isDark = false,
            glassStyle = AppearanceGlassStyle.CLEAR,
        )
        val glassPlugin = glassLight.toPluginThemeTokens()
        assertEquals(PluginThemeSkin.LIQUID_GLASS, glassPlugin.skin)
        assertFalse(glassPlugin.isDark)
        assertEquals(22, glassPlugin.radiusPx)
        assertEquals(16, glassPlugin.glassBlurPx)
        assertTrue(glassPlugin.glassOpacity < 0.90f)
        assertFalse("Glass fill must not be opaque 1.00: ${glassPlugin.glassBgRgba}", glassPlugin.glassBgRgba.endsWith(",1.00)"))
        assertEquals(glassLight.border.specularTop.toCssRgba(), glassPlugin.glassHighlightRgba)
        assertNotEquals(classicPlugin.skin, glassPlugin.skin)
    }

    @Test
    fun toDesignTokensStaysSynchronizedWithThemeTokensWithoutDrift() {
        val configs = listOf(
            Triple(AppearanceSkin.CLASSIC, false, AppearanceGlassStyle.CLEAR),
            Triple(AppearanceSkin.CLASSIC, true, AppearanceGlassStyle.CLEAR),
            Triple(AppearanceSkin.LIQUID_GLASS, false, AppearanceGlassStyle.CLEAR),
            Triple(AppearanceSkin.LIQUID_GLASS, true, AppearanceGlassStyle.FROSTED),
        )
        configs.forEach { (skin, isDark, style) ->
            val themeTokens = resolveNexoThemeTokens(
                skin = skin,
                isDark = isDark,
                glassStyle = style,
                cornerRadiusScale = 1.25f,
                pageHorizontalMargin = 20.dp,
                glassOpacityMultiplier = 1.2f,
                glassBlurMultiplier = 1.3f,
                borderIntensity = 1.4f,
            )
            val designTokens = themeTokens.toDesignTokens(
                atmosphereIntensity = 0.8f,
                borderIntensity = 1.4f,
                cornerRadiusScale = 1.25f,
            )
            assertEquals(themeTokens.skin, designTokens.skin)
            assertEquals(themeTokens.glass.fillAlpha, designTokens.glassAlpha, 0.0001f)
            assertEquals(themeTokens.glass.blurRadius, designTokens.blurRadius)
            assertEquals(themeTokens.radius.sm, designTokens.cornerSmall)
            assertEquals(themeTokens.radius.md, designTokens.cornerMedium)
            assertEquals(themeTokens.radius.card, designTokens.cornerLarge)
            assertEquals(themeTokens.radius.sheet, designTokens.floatingCorner)
            assertEquals(themeTokens.spacing.pageHorizontal, designTokens.pageHorizontalInset)
            assertEquals(themeTokens.spacing.pageHorizontal, designTokens.settingsHorizontalInset)
            assertEquals(themeTokens.spacing.groupGap, designTokens.contentSpacing)
            assertEquals(themeTokens.spacing.sectionGap, designTokens.sectionSpacing)
            assertEquals(1.25f, designTokens.cornerRadiusScale, 0.0001f)
        }
    }

    @Test
    fun dividerThicknessAndAlphaScaleWireIntoBorderTokensWithoutMutatingHairlineWidth() {
        val zeroAlpha = resolveNexoThemeTokens(
            skin = AppearanceSkin.CLASSIC,
            isDark = false,
            dividerThickness = 1.2.dp,
            dividerAlphaScale = 0f,
        )
        assertEquals(0.5.dp, zeroAlpha.border.hairlineWidth)
        assertEquals(1.2.dp, zeroAlpha.border.dividerThickness)
        assertEquals(0f, zeroAlpha.border.dividerColor.alpha, 0.0001f)

        val boldDark = resolveNexoThemeTokens(
            skin = AppearanceSkin.LIQUID_GLASS,
            isDark = true,
            dividerThickness = 1.5.dp,
            dividerAlphaScale = 1.8f,
        )
        assertEquals(0.5.dp, boldDark.border.hairlineWidth)
        assertEquals(1.5.dp, boldDark.border.dividerThickness)
        assertEquals(0.08f * 1.8f, boldDark.border.dividerColor.alpha, 0.003f)
    }

    @Test
    fun scaleOnceGeometryHelpersApplyEachScaleExactlyOnce() {
        val corner = resolveNexoButtonCornerRadius(
            baseCornerRadius = 16.dp,
            cornerRadiusScale = 1.25f,
            buttonCornerScale = 1.2f,
        )
        assertEquals(24f, corner.value, 0.01f)

        val height = resolveNexoButtonMinHeight(
            baseMinHeight = 48.dp,
            buttonHeightScale = 1.15f,
        )
        assertEquals(55.2f, height.value, 0.01f)

        val fieldCorner = resolveNexoFieldCornerRadius(
            baseCornerRadius = 14.dp,
            cornerRadiusScale = 1.2f,
            inputCornerScale = 0.5f,
        )
        assertEquals(8.4f, fieldCorner.value, 0.01f)

        val floorCorner = resolveNexoFieldCornerRadius(
            baseCornerRadius = 6.dp,
            cornerRadiusScale = 0.55f,
            inputCornerScale = 0.5f,
        )
        assertEquals(4f, floorCorner.value, 0.01f)
    }

    @Test
    fun defaultMutedTextContrastMeetsWcagAaAcrossLightAndDarkSurfaces() {
        val light = resolveNexoThemeTokens(AppearanceSkin.CLASSIC, isDark = false)
        val dark = resolveNexoThemeTokens(AppearanceSkin.CLASSIC, isDark = true)
        assertTrue(
            "Light muted contrast on card must be >= 4.5",
            contrastRatio(light.onSurfaceMuted, light.surface.card) >= 4.5,
        )
        assertTrue(
            "Light muted contrast on canvas must be >= 4.5",
            contrastRatio(light.onSurfaceMuted, light.surface.canvas) >= 4.5,
        )
        assertTrue(
            "Dark muted contrast on card must be >= 4.5",
            contrastRatio(dark.onSurfaceMuted, dark.surface.card) >= 4.5,
        )
        assertTrue(
            "Dark muted contrast on elevated card must be >= 4.5",
            contrastRatio(dark.onSurfaceMuted, dark.surface.cardElevated) >= 4.5,
        )
    }

    @Test
    fun contrastAdjustsThePageWhileKeepingCardsControlsAndMaterialAtTheirOriginalColor() {
        val configs = listOf(
            Pair(AppearanceSkin.CLASSIC, false),
            Pair(AppearanceSkin.CLASSIC, true),
            Pair(AppearanceSkin.LIQUID_GLASS, false),
            Pair(AppearanceSkin.LIQUID_GLASS, true),
        )
        configs.forEach { (skin, isDark) ->
            val neutral = resolveNexoThemeTokens(skin = skin, isDark = isDark, surfaceContrastDelta = 0f)
            val higher = resolveNexoThemeTokens(skin = skin, isDark = isDark, surfaceContrastDelta = 0.85f)
            val lower = resolveNexoThemeTokens(skin = skin, isDark = isDark, surfaceContrastDelta = -0.85f)

            val neutralSep = contrastRatio(neutral.surface.card.copy(alpha = 1f), neutral.surface.canvas)
            val higherSep = contrastRatio(higher.surface.card.copy(alpha = 1f), higher.surface.canvas)
            val lowerSep = contrastRatio(lower.surface.card.copy(alpha = 1f), lower.surface.canvas)

            assertTrue(
                "Expected positive contrast delta to increase card/canvas separation for skin=$skin isDark=$isDark ($higherSep > $neutralSep)",
                higherSep > neutralSep,
            )
            assertTrue(
                "Expected negative contrast delta to soften card/canvas separation for skin=$skin isDark=$isDark ($lowerSep < $neutralSep)",
                lowerSep < neutralSep,
            )
            assertEquals(Color.Transparent, neutral.canvasUnderlay)
            for (adjusted in listOf(higher, lower)) {
                assertEquals(neutral.surface, adjusted.surface.copy(canvas = neutral.surface.canvas))
                assertEquals(neutral.border, adjusted.border)
                assertEquals(neutral.glass, adjusted.glass)
                val actual = adjusted.surface.card.compositeOver(adjusted.canvasUnderlay).compositeOver(adjusted.surface.canvas)
                val expected = neutral.surface.card.compositeOver(neutral.surface.canvas)
                assertEquals(expected.red, actual.red, 2f / 255f)
                assertEquals(expected.green, actual.green, 2f / 255f)
                assertEquals(expected.blue, actual.blue, 2f / 255f)
            }
        }
    }

    private fun contrastRatio(foreground: Color, background: Color): Double {
        val l1 = foreground.luminance().toDouble()
        val l2 = background.luminance().toDouble()
        return (max(l1, l2) + 0.05) / (min(l1, l2) + 0.05)
    }
}
