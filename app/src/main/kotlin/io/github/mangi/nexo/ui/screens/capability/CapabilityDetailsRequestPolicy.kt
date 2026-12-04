package io.github.mangi.nexo.ui.screens.capability

/** Pure state transitions for the capability market detail request lifecycle. */
data class CapabilityDetailsRequestState<T>(
    val generation: Int = 0,
    val details: T? = null,
    val loading: Boolean = false,
)

internal object CapabilityDetailsRequestPolicy {
    fun <T> invalidate(state: CapabilityDetailsRequestState<T>) =
        state.copy(generation = state.generation + 1)

    fun <T> begin(state: CapabilityDetailsRequestState<T>, placeholder: T) =
        state.copy(details = placeholder, loading = true)

    fun <T> close(state: CapabilityDetailsRequestState<T>) =
        state.copy(details = null, loading = false)

    fun <T> isCurrent(state: CapabilityDetailsRequestState<T>, requestGeneration: Int) =
        requestGeneration == state.generation

    fun <T> complete(state: CapabilityDetailsRequestState<T>, requestGeneration: Int, details: T) =
        if (isCurrent(state, requestGeneration)) state.copy(details = details) else state

    fun <T> finish(state: CapabilityDetailsRequestState<T>, requestGeneration: Int) =
        if (isCurrent(state, requestGeneration)) state.copy(loading = false) else state
}
