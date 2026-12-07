package io.github.zhh_lgtm.nexo.ui.foundation

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NexoPressIndicationTest {
    @Test
    fun `light and dark specs provide crisp visible wash and radial ripple`() {
        val lightClassic = resolveNexoPressIndicationSpec(
            isDark = false,
            isGlass = false,
            onSurface = Color(0xFF111827),
        )
        val lightGlass = resolveNexoPressIndicationSpec(
            isDark = false,
            isGlass = true,
            onSurface = Color(0xFF111827),
        )
        val darkClassic = resolveNexoPressIndicationSpec(
            isDark = true,
            isGlass = false,
            onSurface = Color(0xFFF3F4F6),
        )
        val darkGlass = resolveNexoPressIndicationSpec(
            isDark = true,
            isGlass = true,
            onSurface = Color(0xFFF3F4F6),
        )

        assertEquals(Color(0xFF111827), lightClassic.color)
        assertEquals(Color.White, darkClassic.color)
        assertTrue(lightClassic.attackDurationMs <= 60)
        assertTrue(lightClassic.washAlpha >= 0.10f)
        assertTrue(lightClassic.rippleAlpha > lightClassic.washAlpha)
        assertTrue(lightGlass.rippleAlpha >= lightClassic.rippleAlpha)
        assertTrue(darkClassic.rippleAlpha > lightClassic.rippleAlpha)
        assertTrue(darkGlass.rippleAlpha >= darkClassic.rippleAlpha)
    }
}
