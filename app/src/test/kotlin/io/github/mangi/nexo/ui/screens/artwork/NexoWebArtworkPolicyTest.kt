package io.github.mangi.nexo.ui.screens.artwork

import org.junit.Assert.*
import org.junit.Test

class NexoWebArtworkPolicyTest {
    @Test fun localDependenciesResolveFromTheirOwningDocument() {
        assertEquals("images/pelican ride.png", NexoWebArtworkStore.resourcePath("css/main.css", "../images/pelican%20ride.png?v=3#icon"))
        assertEquals("modules/wing.js", NexoWebArtworkStore.resourcePath("index.html", "./modules/wing.js"))
    }

    @Test fun privatePathsAndNetworkAddressesCannotBecomeBundledFiles() {
        listOf("../private.json", "a/../../private.json", "%2e%2e%2fprivate.json", "file:///data/private", "content://private", "https://example.com/main.js", "//example.com/main.js", "a\\b.js", "bad%00name.js", "/private.json").forEach {
            assertNull(it, NexoWebArtworkStore.resourcePath("index.html", it))
        }
    }

    @Test fun onlyWebDocumentsOfferAnExecutablePreview() {
        assertTrue(NexoWebArtworkStore.accepts("html", "<canvas id='pelican'></canvas>"))
        assertTrue(NexoWebArtworkStore.accepts(null, "  <!DOCTYPE html><html></html>"))
        assertTrue(NexoWebArtworkStore.accepts("svg", "<svg></svg>"))
        assertFalse(NexoWebArtworkStore.accepts("kotlin", "fun main() {}"))
        assertFalse(NexoWebArtworkStore.accepts("javascript", "alert('not a document')"))
    }
}
