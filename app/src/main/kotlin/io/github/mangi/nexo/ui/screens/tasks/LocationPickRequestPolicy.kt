package io.github.mangi.nexo.ui.screens.tasks

/** Pure request-generation gate for asynchronous location picks. */
internal data class LocationPickRequestState(
    val generation: Int = 0,
    val dismissed: Boolean = false,
)

internal data class LocationPickRequestStart(
    val state: LocationPickRequestState,
    val requestGeneration: Int?,
)

internal object LocationPickRequestPolicy {
    /** A denied location request still supersedes older work, but starts no protected request. */
    fun begin(state: LocationPickRequestState, locationPermissionGranted: Boolean = true): LocationPickRequestStart {
        val next = LocationPickRequestState(
            generation = state.generation + 1,
            dismissed = false,
        )
        return LocationPickRequestStart(
            state = next,
            requestGeneration = next.generation.takeIf { locationPermissionGranted },
        )
    }

    /** Manual choices supersede any outstanding search or device-location result. */
    fun userSelected(state: LocationPickRequestState) =
        state.copy(generation = state.generation + 1, dismissed = false)

    fun dismiss(state: LocationPickRequestState) =
        state.copy(generation = state.generation + 1, dismissed = true)

    fun canApply(state: LocationPickRequestState, requestGeneration: Int): Boolean =
        !state.dismissed && state.generation == requestGeneration
}
