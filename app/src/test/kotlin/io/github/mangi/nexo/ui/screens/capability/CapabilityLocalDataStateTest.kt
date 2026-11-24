package io.github.mangi.nexo.ui.screens.capability

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CapabilityLocalDataStateTest {
    @Test
    fun emptyLocalCollectionsAreAuthoritativeOnlyAfterSnapshotLoads() {
        assertFalse(hasCapabilitySnapshot(CapabilityLocalDataState.Loading))
        assertFalse(hasCapabilitySnapshot(CapabilityLocalDataState.Failed))
        assertTrue(hasCapabilitySnapshot(CapabilityLocalDataState.Loaded))
    }
}
