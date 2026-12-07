package io.github.mangi.nexo.ui.screens.plugin2

import io.github.mangi.nexo.agent.plugin2.PLUGIN2_PAGE_ORIGIN
import io.github.mangi.nexo.agent.plugin2.Plugin2PageBridgePolicy
import io.github.mangi.nexo.agent.plugin2.Plugin2PageRequest
import io.github.mangi.nexo.agent.plugin2.Plugin2PageRequestSequence

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Plugin2PageBridgePolicyTest {
    private val policy = Plugin2PageBridgePolicy("demo")
    private val origin = PLUGIN2_PAGE_ORIGIN
    private val page = "$origin/plugin/demo/pages/index.html"

    @Test fun onlyTopFrameAtItsOwnPluginPathCanCallHost() {
        assertTrue(policy.acceptsSender(origin, true, page))
        assertTrue(policy.acceptsSender(origin, true, "$origin/plugin/demo/pages/preferences.html?mode=local#account"))
        assertFalse(policy.acceptsSender(origin, false, page))
        assertFalse(policy.acceptsSender("https://outside.example", true, page))
        assertFalse(policy.acceptsSender(origin, true, "$origin/plugin/another/pages/index.html"))
        assertFalse(policy.acceptsSender(origin, true, "$origin/__nexo/nexo.js"))
        assertFalse(policy.acceptsSender(origin, true, null))
    }

    @Test fun onlyScopedLocalFilesAndKnownSdkAssetsResolve() {
        assertEquals("pages/index.html", policy.pluginFile(page))
        assertEquals("pages/account settings.html", policy.pluginFile("$origin/plugin/demo/pages/account%20settings.html"))
        assertEquals("nexo.js", policy.sdkAsset("$origin/__aicode/aicode.js"))
        assertEquals("theme.css", policy.sdkAsset("$origin/__nexo/theme.css?v=1"))
        assertNull(policy.sdkAsset("$origin/__nexo/other.js"))
        assertNull(policy.pluginFile("$origin/plugin/demo/"))
        assertNull(policy.pluginFile("$origin/plugin/demo/pages/../index.html"))
        assertNull(policy.pluginFile("$origin/plugin/demo/pages%2Findex.html"))
        assertNull(policy.pluginFile(page.replace("https://", "http://")))
        assertNull(policy.pluginFile(page.replace(".net/", ".net:444/")))
    }

    @Test fun payloadRequiresBoundedKnownMethodAndStructuredParams() {
        val valid = Plugin2PageRequest.parse(envelope(1))
        assertNotNull(valid)
        assertEquals("account", valid?.params?.optString("key"))
        assertNull(Plugin2PageRequest.parse(envelope(1, "not.an.api")))
        assertNull(Plugin2PageRequest.parse(envelope(0)))
        assertNull(Plugin2PageRequest.parse(envelope(1, params = "account")))
        assertNull(Plugin2PageRequest.parse(envelope(1, params = JSONObject().put("key", "a".repeat(4_200_000)))))
    }

    @Test fun aDocumentRejectsDuplicateOrStaleSequenceNumbers() {
        val sequence = Plugin2PageRequestSequence()
        val first = requireNotNull(Plugin2PageRequest.parse(envelope(1)))
        val second = requireNotNull(Plugin2PageRequest.parse(envelope(2)))
        assertTrue(sequence.accept(first))
        assertTrue(sequence.accept(second))
        assertFalse(sequence.accept(second))
        assertFalse(sequence.accept(first))
        assertTrue(Plugin2PageRequestSequence().accept(first))
    }

    @Test fun bridgePolicyAcceptsScreenshotMediaClipboardNotificationAndResultMethods() {
        for (method in listOf(
            "media.pickImage",
            "media.readLatestScreenshot",
            "screen.capture",
            "clipboard.read",
            "clipboard.write",
            "notifications.notify",
            "workspace.readBinary",
            "ui.setResult",
        )) {
            assertNotNull("Expected bridge method allowed: $method", Plugin2PageRequest.parse(envelope(1, method = method)))
        }
    }

    private fun envelope(sequence: Int, method: String = "preferences.get", params: Any = JSONObject().put("key", "account")) =
        JSONObject().put("id", "req_${sequence}_12345").put("method", method).put("params", params).toString()
}
