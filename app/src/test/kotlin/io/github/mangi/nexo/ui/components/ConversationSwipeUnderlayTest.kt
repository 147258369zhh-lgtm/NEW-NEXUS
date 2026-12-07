package io.github.mangi.nexo.ui.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ConversationSwipeUnderlayTest {
    @Test
    fun `at rest produces zero width and zero alpha`() {
        val rest = computeSwipeUnderlayReveal(swipeOffsetPx = 0f, thresholdPx = 120f)
        assertEquals(0f, rest.widthPx, 0.001f)
        assertEquals(0f, rest.revealRatio, 0.001f)
        assertEquals(0f, rest.containerAlpha, 0.001f)
        assertEquals(0f, rest.contentAlpha, 0.001f)
    }

    @Test
    fun `small slow swipe keeps strip strictly bounded and delays content reveal`() {
        val tiny = computeSwipeUnderlayReveal(swipeOffsetPx = 12f, thresholdPx = 120f)
        assertEquals(12f, tiny.widthPx, 0.001f)
        assertEquals(0.10f, tiny.revealRatio, 0.001f)
        assertEquals(0f, tiny.contentAlpha, 0.001f)

        val mid = computeSwipeUnderlayReveal(swipeOffsetPx = -60f, thresholdPx = 120f)
        assertEquals(60f, mid.widthPx, 0.001f)
        assertEquals(0.50f, mid.revealRatio, 0.001f)
        assertTrue(mid.contentAlpha in 0.40f..0.60f)

        val full = computeSwipeUnderlayReveal(swipeOffsetPx = 140f, thresholdPx = 120f)
        assertEquals(140f, full.widthPx, 0.001f)
        assertEquals(1f, full.revealRatio, 0.001f)
        assertEquals(1f, full.containerAlpha, 0.001f)
        assertEquals(1f, full.contentAlpha, 0.001f)
    }
}
