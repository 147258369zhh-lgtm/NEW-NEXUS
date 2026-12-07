package io.github.mangi.nexo.agent.plugin2

import io.github.zhh_lgtm.nexo.application.api.AppearanceGlassStyle
import io.github.zhh_lgtm.nexo.application.api.AppearanceSkin
import io.github.zhh_lgtm.nexo.kernel.api.PluginThemeSkin
import io.github.zhh_lgtm.nexo.kernel.api.PluginThemeTokens
import io.github.zhh_lgtm.nexo.ui.foundation.resolveNexoThemeTokens
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PluginThemeCssInjectorTest {

    @Test
    fun rendersClassicAndLiquidGlassCssVariablesAndLiveUpdateScript() {
        val classic = PluginThemeTokens.defaultClassic(isDark = false)
        val classicCss = PluginThemeCssInjector.renderRootCss(classic)
        assertTrue(classicCss.contains("color-scheme: light;"))
        assertTrue(classicCss.contains("--nexo-skin: classic;"))
        assertTrue(classicCss.contains("--nexo-bg: #F6F7F9;"))
        assertTrue(classicCss.contains("--nexo-glass-blur: 0px;"))
        assertTrue(classicCss.contains("--nexo-hairline: 0.5px;"))
        assertTrue(classicCss.contains("--nexo-radius-sm:"))
        assertTrue(classicCss.contains("--nexo-radius-lg:"))
        assertFalse(classicCss.contains(":root:not([data-nexo-skin=\"classic\"])"))

        val glass = PluginThemeTokens.defaultLiquidGlass(isDark = true)
        val glassCss = PluginThemeCssInjector.renderRootCss(glass)
        assertTrue(glassCss.contains("color-scheme: dark;"))
        assertTrue(glassCss.contains("--nexo-skin: liquid_glass;"))
        assertTrue(glassCss.contains("--nexo-glass-blur: 22px;"))
        assertTrue(glassCss.contains("--nexo-glass-bg: rgba(22,27,38,0.56);"))
        assertTrue(glassCss.contains("--nexo-glass-border: rgba(255,255,255,0.18);"))
        assertTrue(glassCss.contains("--nexo-glass-opacity: 0.72;"))
        assertTrue(glassCss.contains("--nexo-glass-highlight: rgba(255,255,255,0.14);"))
        assertTrue(glassCss.contains("--nexo-glass-saturate: 1.45;"))
        assertTrue(glassCss.contains(":root:not([data-nexo-skin=\"classic\"]) .nexo-glass"))
        assertTrue(glassCss.contains("backdrop-filter: blur(var(--nexo-glass-blur))"))

        val js = PluginThemeCssInjector.liveUpdateScript(glass)
        assertTrue(js.contains("document.documentElement"))
        assertTrue(js.contains("dataset.nexoSkin=\"liquid_glass\""))
        assertTrue(js.contains("dataset.nexoDark=\"true\""))
        assertTrue(js.contains("nexo:theme-changed"))
        assertTrue(js.contains("--nexo-glass-blur"))
        assertFalse(js.contains("</script>"))
    }

    @Test
    fun argbColorBuilderProducesSafeHexAndRgbaTokens() {
        val tokens = PluginThemeCssInjector.fromArgbColors(
            skin = PluginThemeSkin.LIQUID_GLASS,
            isDark = true,
            bgArgb = 0xFF0E131F.toInt(),
            surfaceArgb = 0xFF182030.toInt(),
            surface2Argb = 0xFF222B3F.toInt(),
            borderArgb = 0x33FFFFFF,
            textArgb = 0xFFF4F7FC.toInt(),
            mutedArgb = 0xFF94A3B8.toInt(),
            primaryArgb = 0xFF4F8BFF.toInt(),
            primaryFgArgb = 0xFFFFFFFF.toInt(),
            radiusPx = 20,
            glassBlurPx = 28,
            glassBgArgb = 0x99121826.toInt(),
            glassBorderArgb = 0x44FFFFFF,
            glassOpacity = 0.65f,
        )
        val css = PluginThemeCssInjector.renderRootCss(tokens)
        assertTrue(css.contains("--nexo-bg: #0E131F;"))
        assertTrue(css.contains("--nexo-radius: 20px;"))
        assertTrue(css.contains("--nexo-glass-blur: 28px;"))
        assertTrue(css.contains("--nexo-glass-opacity: 0.65;"))
    }

    @Test
    fun nexoThemeTokensProjectionProducesTranslucentGlassCssAndLiveSwitchScripts() {
        val glassTokens = resolveNexoThemeTokens(
            skin = AppearanceSkin.LIQUID_GLASS,
            isDark = false,
            glassStyle = AppearanceGlassStyle.CLEAR,
        ).toPluginThemeTokens()
        val glassCss = PluginThemeCssInjector.renderRootCss(glassTokens)
        assertTrue(glassCss.contains("--nexo-glass-bg: rgba(255,255,255,0.44);"))
        assertTrue(glassCss.contains("--nexo-glass-highlight: rgba(255,255,255,0.86);"))
        assertTrue(glassCss.contains("box-shadow: inset 0 0.5px 0 var(--nexo-glass-highlight)"))

        val switchToClassicJs = PluginThemeCssInjector.liveUpdateScript(
            resolveNexoThemeTokens(skin = AppearanceSkin.CLASSIC, isDark = true).toPluginThemeTokens(),
            safeTopPx = 48,
            safeBottomPx = 16,
            accentHex = "#2563EB",
        )
        assertTrue(switchToClassicJs.contains("dataset.nexoSkin=\"classic\""))
        assertTrue(switchToClassicJs.contains("dataset.nexoDark=\"true\""))
        assertTrue(switchToClassicJs.contains("\"--nexo-glass-blur\":\"0px\""))
        assertTrue(switchToClassicJs.contains("\"--nexo-safe-top\":\"48px\""))
        assertTrue(switchToClassicJs.contains("\"--nexo-safe-bottom\":\"16px\""))
        assertTrue(switchToClassicJs.contains("\"--nexo-accent\":\"#2563EB\""))
    }
}
