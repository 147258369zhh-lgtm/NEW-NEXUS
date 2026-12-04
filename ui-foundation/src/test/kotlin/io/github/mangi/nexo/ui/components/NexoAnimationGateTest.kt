package io.github.mangi.nexo.ui.components

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NexoAnimationGateTest {
    @Test
    fun animationsRunOnlyWhileForegroundAndSystemAnimationsAreEnabled() {
        assertTrue(foregroundAnimationActive(resumed = true, animatorEnabled = true))
        assertFalse(foregroundAnimationActive(resumed = false, animatorEnabled = true))
        assertFalse(foregroundAnimationActive(resumed = true, animatorEnabled = false))
        assertFalse(foregroundAnimationActive(resumed = false, animatorEnabled = false))
    }
}
