package io.github.mangi.nexo.ui

import android.app.Application
import io.github.mangi.nexo.data.model.AppearanceSettings
import io.github.mangi.nexo.data.model.AppearanceSkin
import io.github.mangi.nexo.data.model.AppearanceThemeMode
import io.github.mangi.nexo.ui.app.AgentAppTheme
import io.github.mangi.nexo.ui.screens.memory.MemoryLearningPresentationTest.Panel
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class, qualifiers = "zh-rCN-w320dp-h720dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class NexoGroupedGlassPresentationTest {
    @Test
    fun narrowLargeTextAppearanceKeepsFontAndEffectControlsReachableInBothGlassSkins() {
        for (skin in listOf(AppearanceSkin.FROST_GLASS, AppearanceSkin.LIQUID_GLASS)) {
            val appearance = AppearanceSettings(
                skin = skin,
                themeMode = if (skin == AppearanceSkin.FROST_GLASS) AppearanceThemeMode.LIGHT else AppearanceThemeMode.DARK,
                blurEnabled = false,
            )
            Panel(fontScale = 1.3f) {
                AgentAppTheme(appearance, applyInterfaceScale = true) { AppearanceSettingsScreen(onBack = {}) }
            }.use { panel ->
                panel.await { panel.texts().contains("界面皮肤") }
                panel.capture("${skin.persistedValue}-appearance-theme")
                panel.scrollUntil("界面缩放", requireVisible = true)
                panel.capture("${skin.persistedValue}-appearance-display")
                panel.scrollUntil("语言与导航手势", requireVisible = true)
                panel.scrollUntil("预测性返回手势", requireVisible = true)
                assertTrue(panel.texts().contains("预测性返回手势"))
                panel.capture("${skin.persistedValue}-appearance-effects")
            }
            Panel(fontScale = 1.3f) {
                AgentAppTheme(appearance, applyInterfaceScale = true) { AppearanceSettingsScreen(onBack = {}) }
            }.use { panel ->
                panel.await { panel.texts().contains("高自由度 DIY") }
                panel.click("高自由度 DIY")
                panel.scrollUntil("玻璃材质、圆角、切边与投影", requireVisible = true)
                panel.click("玻璃材质、圆角、切边与投影")
                panel.scrollUntil("模糊效果", requireVisible = true)
                assertTrue(panel.texts().contains("模糊效果"))
            }
        }
    }
}
