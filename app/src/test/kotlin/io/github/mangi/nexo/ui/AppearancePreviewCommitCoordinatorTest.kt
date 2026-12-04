package io.github.mangi.nexo.ui

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Test

class AppearancePreviewCommitCoordinatorTest {
    @Test
    fun successfulSaveClearsPreviewWithoutReportingFailure() = runBlocking {
        val events = mutableListOf<String>()

        AppearancePreviewCommitCoordinator.commit(
            save = { events += "save" },
            clearPreview = { events += "clear" },
            reportFailure = { events += "failure" },
        )

        assertEquals(listOf("save", "clear"), events)
    }

    @Test
    fun ordinarySaveFailureClearsPreviewThenReportsFailure() = runBlocking {
        val events = mutableListOf<String>()

        AppearancePreviewCommitCoordinator.commit(
            save = { events += "save"; error("save failed") },
            clearPreview = { events += "clear" },
            reportFailure = { events += "failure" },
        )

        assertEquals(listOf("save", "clear", "failure"), events)
    }

    @Test
    fun cancellationPropagatesWithoutClearingOrReporting() = runBlocking {
        val cancellation = CancellationException("screen closed")
        val events = mutableListOf<String>()

        val thrown = assertThrows(CancellationException::class.java) {
            runBlocking {
                AppearancePreviewCommitCoordinator.commit(
                    save = { events += "save"; throw cancellation },
                    clearPreview = { events += "clear" },
                    reportFailure = { events += "failure" },
                )
            }
        }

        assertSame(cancellation, thrown)
        assertEquals(listOf("save"), events)
    }
}
