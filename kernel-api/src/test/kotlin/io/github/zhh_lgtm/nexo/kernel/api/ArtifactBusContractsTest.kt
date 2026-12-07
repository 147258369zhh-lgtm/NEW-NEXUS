package io.github.zhh_lgtm.nexo.kernel.api

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ArtifactBusContractsTest {

    @Test
    fun handleIdsFormatValidateAndParseRoundTrip() {
        for (kind in ArtifactHandleKind.entries) {
            val formatted = ArtifactHandleIds.format(kind, "item_01:v2")
            assertEquals("nexo-handle://${kind.wireValue}/item_01:v2", formatted)
            assertTrue(ArtifactHandleIds.isValid(formatted))
            assertEquals(kind, ArtifactHandleIds.parseKind(formatted))
            assertEquals("item_01:v2", ArtifactHandleIds.parseRawId(formatted))
            assertEquals(kind, ArtifactHandleKind.fromWireValue(kind.wireValue))
        }
        assertFalse(ArtifactHandleIds.isValid("http://example.com/file"))
        assertFalse(ArtifactHandleIds.isValid("nexo-handle://unknown_kind/abc"))
        assertFalse(ArtifactHandleIds.isValid("nexo-handle://workspace_file/has space"))
        assertNull(ArtifactHandleIds.parseKind("invalid"))
        assertNull(ArtifactHandleIds.parseRawId("nexo-handle://workspace_file/"))
    }

    @Test
    fun defaultInspectionPrefersStructuredMethodsOverScreenshotFallback() {
        assertEquals(ArtifactInspectionMethod.STRUCTURED_TEXT, ArtifactHandleKind.ANDROID_ATTACHMENT.defaultInspection)
        assertEquals(ArtifactInspectionMethod.STRUCTURED_TEXT, ArtifactHandleKind.WORKSPACE_FILE.defaultInspection)
        assertEquals(ArtifactInspectionMethod.HTTP_PROBE, ArtifactHandleKind.LOCAL_PORT.defaultInspection)
        assertEquals(ArtifactInspectionMethod.DOM_AND_CONSOLE, ArtifactHandleKind.BROWSER_TAB.defaultInspection)
        assertEquals(ArtifactInspectionMethod.PLUGIN_INSPECTOR, ArtifactHandleKind.PLUGIN_PAGE.defaultInspection)
        assertEquals(ArtifactInspectionMethod.ACCESSIBILITY_TREE, ArtifactHandleKind.VIRTUAL_DISPLAY.defaultInspection)
        assertEquals(ArtifactInspectionMethod.SCREENSHOT_FALLBACK, ArtifactHandleKind.MEDIA_REF.defaultInspection)

        assertTrue(ArtifactInspectionMethod.DOM_AND_CONSOLE.isStructuredFirst)
        assertTrue(ArtifactInspectionMethod.PLUGIN_INSPECTOR.isStructuredFirst)
        assertTrue(ArtifactInspectionMethod.ACCESSIBILITY_TREE.isStructuredFirst)
        assertFalse(ArtifactInspectionMethod.SCREENSHOT_FALLBACK.isStructuredFirst)
        assertTrue(
            ArtifactInspectionMethod.DOM_AND_CONSOLE.priorityOrder <
                ArtifactInspectionMethod.SCREENSHOT_FALLBACK.priorityOrder,
        )
    }

    @Test
    fun artifactHandleValidatesKindConsistencyAndFilterMatching() {
        val handle = ArtifactHandle(
            id = ArtifactHandleIds.format(ArtifactHandleKind.WORKSPACE_FILE, "report.html"),
            kind = ArtifactHandleKind.WORKSPACE_FILE,
            label = "Monthly Report",
            runId = "run-42",
            subjectType = "conversation",
            subjectId = "conv-7",
            uriOrPath = "/workspace/report.html",
            hostPath = "/data/user/0/io.github.zhh_lgtm.nexo/files/terminal-user/workspace/report.html",
            guestPath = "/workspace/report.html",
            mimeType = "text/html",
            sizeBytes = 4096L,
            metadata = mapOf("source" to "ubuntu"),
            createdAtMs = 1_700_000_000_000L,
        )

        assertTrue(ArtifactFilter(kind = ArtifactHandleKind.WORKSPACE_FILE, runId = "run-42").matches(handle))
        assertTrue(ArtifactFilter(query = "monthly").matches(handle))
        assertTrue(ArtifactFilter(query = "ubuntu").matches(handle))
        assertFalse(ArtifactFilter(kind = ArtifactHandleKind.LOCAL_PORT).matches(handle))
        assertFalse(ArtifactFilter(runId = "run-99").matches(handle))
    }

    @Test(expected = IllegalArgumentException::class)
    fun artifactHandleRejectsMismatchedUriKind() {
        ArtifactHandle(
            id = ArtifactHandleIds.format(ArtifactHandleKind.LOCAL_PORT, "8080"),
            kind = ArtifactHandleKind.BROWSER_TAB,
            label = "Mismatch",
            uriOrPath = "http://127.0.0.1:8080",
        )
    }

    @Test
    fun transferRouteValidatesSourceHandleAndFields() {
        val route = ArtifactTransferRoute(
            sourceHandleId = ArtifactHandleIds.format(ArtifactHandleKind.LOCAL_PORT, "3000"),
            targetKind = ArtifactHandleKind.BROWSER_TAB,
            targetUriOrPath = "http://127.0.0.1:3000",
            zeroCopy = true,
            actionHint = "browser.navigate",
        )
        assertTrue(route.zeroCopy)
        assertEquals("browser.navigate", route.actionHint)
    }
}
