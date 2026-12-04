package io.github.mangi.nexo.ui.pages.providers

import kotlinx.coroutines.CancellationException

internal sealed interface MagpieLoginModelSyncResult {
    data class Success(val message: String) : MagpieLoginModelSyncResult
    data class Failure(val error: Throwable) : MagpieLoginModelSyncResult
}

/** Session identity gates and completion ordering for Magpie sign-in reconciliation. */
internal object MagpieLoginLifecyclePolicy {
    fun matchesWebResult(activeSessionId: String?, resultSessionId: String?): Boolean =
        !activeSessionId.isNullOrBlank() &&
            !resultSessionId.isNullOrBlank() &&
            activeSessionId == resultSessionId

    fun matchesPollResult(activeSessionId: String?, requestedSessionId: String, returnedSessionId: String): Boolean =
        matchesWebResult(activeSessionId, requestedSessionId) &&
            matchesWebResult(requestedSessionId, returnedSessionId)

    suspend fun completeLogin(
        refreshDaemon: suspend () -> Unit,
        syncModels: suspend () -> String,
    ): MagpieLoginModelSyncResult {
        refreshDaemon()
        return syncModelsSafely(syncModels)
    }

    suspend fun syncModelsSafely(syncModels: suspend () -> String): MagpieLoginModelSyncResult = try {
        MagpieLoginModelSyncResult.Success(syncModels())
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (failure: Throwable) {
        MagpieLoginModelSyncResult.Failure(failure)
    }
}
