package io.github.mangi.nexo.ui.screens.capability

import org.junit.Assert.assertEquals
import org.junit.Test

class CapabilityDetailsRequestPolicyTest {
    @Test
    fun olderRequestCannotOverwriteNewerRequestWhenResponsesCompleteInReverseOrder() {
        var state = CapabilityDetailsRequestState<String>()
        state = CapabilityDetailsRequestPolicy.invalidate(state)
        val requestA = state.generation
        state = CapabilityDetailsRequestPolicy.begin(state, "A loading")

        state = CapabilityDetailsRequestPolicy.invalidate(state)
        val requestB = state.generation
        state = CapabilityDetailsRequestPolicy.begin(state, "B loading")

        state = CapabilityDetailsRequestPolicy.complete(state, requestB, "B result")
        state = CapabilityDetailsRequestPolicy.finish(state, requestB)
        state = CapabilityDetailsRequestPolicy.complete(state, requestA, "A result")
        state = CapabilityDetailsRequestPolicy.finish(state, requestA)

        assertEquals("B result", state.details)
        assertEquals(false, state.loading)
        assertEquals(requestB, state.generation)
    }

    @Test
    fun completionAfterCloseCannotReopenDetailsOrClearCurrentLoadingState() {
        var state = CapabilityDetailsRequestState<String>()
        state = CapabilityDetailsRequestPolicy.invalidate(state)
        val request = state.generation
        state = CapabilityDetailsRequestPolicy.begin(state, "loading")
        state = CapabilityDetailsRequestPolicy.invalidate(state)
        state = CapabilityDetailsRequestPolicy.close(state)

        state = CapabilityDetailsRequestPolicy.complete(state, request, "late result")
        state = CapabilityDetailsRequestPolicy.finish(state, request)

        assertEquals(null, state.details)
        assertEquals(false, state.loading)
        assertEquals(request + 1, state.generation)
    }
}
