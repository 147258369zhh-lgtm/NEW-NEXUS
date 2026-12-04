package io.github.mangi.nexo.ui.screens.tasks

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LocationPickRequestPolicyTest {
    @Test
    fun deniedLocationPermissionStartsNoRequestAndInvalidatesEarlierWork() {
        val earlier = LocationPickRequestPolicy.begin(LocationPickRequestState())
        val denied = LocationPickRequestPolicy.begin(
            earlier.state,
            locationPermissionGranted = false,
        )

        assertNull(denied.requestGeneration)
        assertFalse(LocationPickRequestPolicy.canApply(denied.state, earlier.requestGeneration!!))
    }

    @Test
    fun addressSearchReturningAfterManualMapSelectionCannotOverwriteIt() {
        val search = LocationPickRequestPolicy.begin(LocationPickRequestState())
        val afterManualPick = LocationPickRequestPolicy.userSelected(search.state)

        assertFalse(LocationPickRequestPolicy.canApply(afterManualPick, search.requestGeneration!!))
        assertTrue(LocationPickRequestPolicy.canApply(afterManualPick, afterManualPick.generation))
    }

    @Test
    fun completionAfterDismissalIsIgnored() {
        val pending = LocationPickRequestPolicy.begin(LocationPickRequestState())
        val dismissed = LocationPickRequestPolicy.dismiss(pending.state)

        assertFalse(LocationPickRequestPolicy.canApply(dismissed, pending.requestGeneration!!))
        assertTrue(dismissed.dismissed)
        assertEquals(pending.state.generation + 1, dismissed.generation)
    }
}
