package io.github.mangi.nexo.ui

import kotlinx.coroutines.CancellationException

/** Preserves the preview/save lifecycle while the screen owns Compose state and presentation. */
internal object AppearancePreviewCommitCoordinator {
    suspend fun commit(
        save: suspend () -> Unit,
        clearPreview: () -> Unit,
        reportFailure: () -> Unit,
    ) {
        try {
            save()
            clearPreview()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            clearPreview()
            reportFailure()
        }
    }
}
