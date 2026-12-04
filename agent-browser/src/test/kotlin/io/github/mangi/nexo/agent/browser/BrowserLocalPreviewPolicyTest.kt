package io.github.mangi.nexo.agent.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class BrowserLocalPreviewPolicyTest {
    @Test fun splitBaseAndEntryHandlesRelativeAndLinuxWorkspacePaths() {
        assertEquals("site" to "index.html", BrowserLocalPreviewPolicy.splitBaseAndEntry("site/index.html"))
        assertEquals("/workspace/app" to "main.html", BrowserLocalPreviewPolicy.splitBaseAndEntry("/workspace/app/main.html"))
        assertEquals("" to "index.html", BrowserLocalPreviewPolicy.splitBaseAndEntry("index.html"))
    }

    @Test fun splitBaseAndEntryRejectsTraversalAndControlCharacters() {
        assertNull(BrowserLocalPreviewPolicy.splitBaseAndEntry("../secret.html"))
        assertNull(BrowserLocalPreviewPolicy.splitBaseAndEntry("site/../../etc/passwd"))
        assertNull(BrowserLocalPreviewPolicy.splitBaseAndEntry("   "))
        assertNull(BrowserLocalPreviewPolicy.splitBaseAndEntry("site/index.html\u0000"))
    }

    @Test fun resolveRequestTargetRequiresMatchingTokenAndBlocksTraversal() {
        val token = "abc123"
        assertEquals(
            "/workspace/app/styles.css",
            BrowserLocalPreviewPolicy.resolveRequestTarget(
                "https://workspace.preview.nexo.local/$token/styles.css",
                token,
                "/workspace/app",
            ),
        )
        assertEquals(
            "demo/assets/app.js",
            BrowserLocalPreviewPolicy.resolveRequestTarget(
                "https://workspace.preview.nexo.local/$token/assets/app.js",
                token,
                "demo",
            ),
        )
        assertNull(
            BrowserLocalPreviewPolicy.resolveRequestTarget(
                "https://workspace.preview.nexo.local/wrong/$token/styles.css",
                token,
                "demo",
            ),
        )
        assertNull(
            BrowserLocalPreviewPolicy.resolveRequestTarget(
                "https://workspace.preview.nexo.local/$token/%2e%2e/secret.txt",
                token,
                "demo",
            ),
        )
        assertNull(
            BrowserLocalPreviewPolicy.resolveRequestTarget(
                "https://example.com/$token/styles.css",
                token,
                "demo",
            ),
        )
    }
}
