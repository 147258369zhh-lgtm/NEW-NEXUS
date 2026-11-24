package io.github.mangi.nexo.ui.components

import org.junit.Assert.assertEquals
import org.junit.Test

class NexoMediaControlsTest {
    @Test fun clampsTimeAndPointerToSeekableRange() {
        assertEquals(0f, seekFraction(-10f, 200f, 6f))
        assertEquals(.5f, seekFraction(100f, 200f, 6f))
        assertEquals(1f, seekFraction(250f, 200f, 6f))
        assertEquals(0L, mediaPosition(Float.NaN, 12_000L))
        assertEquals(0L, mediaPosition(.5f, -1L))
        assertEquals(36_000L, mediaPosition(.6f, 60_000L))
        assertEquals(1f, mediaFraction(90_000L, 60_000L))
        assertEquals(0f, mediaFraction(-500L, 60_000L))
    }

    @Test fun labelsZeroAndHourLongMediaClearly() {
        assertEquals("0:00", mediaTime(-1))
        assertEquals("3:09", mediaTime(189_000L))
        assertEquals("1:01:01", mediaTime(3_661_000L))
    }
}
