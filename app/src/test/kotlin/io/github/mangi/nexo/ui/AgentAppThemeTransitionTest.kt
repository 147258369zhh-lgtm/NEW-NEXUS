package io.github.mangi.nexo.ui

import android.app.Application
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import io.github.mangi.nexo.data.model.AppearanceSettings
import io.github.mangi.nexo.data.model.AppearanceThemeMode
import io.github.mangi.nexo.ui.app.AgentAppTheme
import io.github.mangi.nexo.ui.screens.memory.MemoryLearningPresentationTest.Panel
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import top.yukonga.miuix.kmp.theme.MiuixTheme

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class, qualifiers = "zh-rCN-w320dp-h720dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AgentAppThemeTransitionTest {
    @Test fun classicPaletteTracksDarkLightAndSystemChanges() {
        var mode by mutableStateOf(AppearanceThemeMode.LIGHT)
        var isDark = false
        var surface: Color? = null
        var background: Color? = null
        val lightCanvas = Color(0xFFF5F6F8)
        val darkCanvas = Color(0xFF0F1115)
        Panel {
            AgentAppTheme(AppearanceSettings(themeMode = mode, blurEnabled = false), applyInterfaceScale = false,
                onResolvedDarkModeChange = { isDark = it }) {
                val colors = MiuixTheme.colorScheme
                val currentSurface = colors.surface
                val currentBackground = colors.background
                SideEffect { surface = currentSurface; background = currentBackground }
            }
        }.use { panel ->
            panel.await { !isDark && surface == Color.White && background == lightCanvas }
            mode = AppearanceThemeMode.DARK
            panel.await { isDark && surface == darkCanvas && background == darkCanvas }
            mode = AppearanceThemeMode.LIGHT
            panel.await { !isDark && surface == Color.White && background == lightCanvas }
            mode = AppearanceThemeMode.SYSTEM
            panel.await { !isDark && surface == Color.White }
            assertEquals(lightCanvas, background)
        }
    }
}
