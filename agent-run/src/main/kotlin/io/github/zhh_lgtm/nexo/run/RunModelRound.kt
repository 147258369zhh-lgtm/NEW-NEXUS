package io.github.zhh_lgtm.nexo.run

/** Owns the single safe context recovery available to a run before it has emitted output or started effects. */
class RunModelRound {
    data class Completion<out Response>(val response: Response, val inputTokens: Int?)

    class Observations @PublishedApi internal constructor() {
        @PublishedApi
        internal var hasModelOutput = false
            private set
        @PublishedApi
        internal var hasHostedTool = false
            private set
        @PublishedApi
        internal var inputTokens: Int? = null
            private set

        fun attemptStarted() { inputTokens = null }
        fun observeInputTokens(tokens: Int?) { if (tokens != null) inputTokens = tokens }
        fun modelOutputStarted() { hasModelOutput = true }
        fun hostedToolStarted() { hasHostedTool = true }
    }

    @PublishedApi
    internal var recoveredContextOverflow = false
    @PublishedApi
    internal var startedLocalEffect = false

    fun localEffectStarted() { startedLocalEffect = true }

    inline fun <Request, Response : Any> complete(
        initialRound: Int,
        allowsContextRecovery: Boolean,
        prepare: () -> Request,
        attempt: (round: Int, request: Request, observations: Observations) -> Response,
        isContextOverflow: (Exception) -> Boolean,
        discardAttemptReasoning: () -> Unit,
        compact: () -> Unit,
        discardTransientObservation: () -> Unit,
    ): Completion<Response> {
        var round = initialRound
        val observations = Observations()
        try {
            while (true) {
                val request = prepare()
                try {
                    return Completion(attempt(round, request, observations), observations.inputTokens)
                } catch (failure: Exception) {
                    if (!isContextOverflow(failure) || !allowsContextRecovery || recoveredContextOverflow ||
                        observations.hasModelOutput || observations.hasHostedTool
                    ) throw failure
                    recoveredContextOverflow = true
                    discardAttemptReasoning()
                    observations.attemptStarted()
                    compact()
                    round++
                }
            }
        } finally {
            // Every attempt in this round, including the compacted request, sees its original observation.
            discardTransientObservation()
        }
    }
}
