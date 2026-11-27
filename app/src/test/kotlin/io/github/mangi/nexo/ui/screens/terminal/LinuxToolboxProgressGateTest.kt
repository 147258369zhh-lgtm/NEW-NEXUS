package io.github.mangi.nexo.ui.screens.terminal

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LinuxToolboxProgressGateTest {
    @Test fun throttlesUpdatesAndSeparatesArtifactRetries() {
        var time = 0L
        val gate = LinuxToolboxProgressGate { time }
        assertTrue(gate.accept("download:a", 100))
        time += 15
        assertFalse(gate.accept("download:a", 150))
        time += 350
        assertTrue(gate.accept("download:a", 270))
        assertTrue(gate.accept("download:a", 30))
        assertTrue(gate.retrying)
        assertTrue(gate.accept("download:b", 10))
        assertFalse(gate.retrying)
        time += 1
        assertTrue(gate.accept("verifying", 0))
        gate.reset()
        assertTrue(gate.accept("verifying", 0))
    }
}
