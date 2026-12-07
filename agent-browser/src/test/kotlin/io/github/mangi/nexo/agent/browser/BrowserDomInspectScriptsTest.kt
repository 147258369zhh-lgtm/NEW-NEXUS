package io.github.mangi.nexo.agent.browser

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BrowserDomInspectScriptsTest {
    @Test
    fun devToolsBootstrapIsIdempotentAndHooksRuntimeErrorAndNetworkApis() {
        val script = BrowserDomInspectScripts.devToolsBootstrap(maxEntries = 200)
        assertTrue(script.contains("window.__nexoDevTools && window.__nexoDevTools.installed"))
        assertTrue(script.contains("var MAX = 200;"))
        assertTrue(script.contains("addEventListener('error'"))
        assertTrue(script.contains("addEventListener('unhandledrejection'"))
        assertTrue(script.contains("window.fetch = function"))
        assertTrue(script.contains("XMLHttpRequest.prototype.open = function"))
        assertTrue(script.contains("XMLHttpRequest.prototype.send = function"))
        assertTrue(script.contains("drain: function()"))
    }

    @Test
    fun domTreeScriptClampsBoundsMasksPasswordsAndIncludesStructuredFields() {
        val script = BrowserDomScripts.wrap(
            BrowserDomInspectScripts.domTree(selector = "#app", maxDepth = 99, maxNodes = 9999),
        )
        assertTrue(script.contains("var maxDepth = 10;"))
        assertTrue(script.contains("var maxNodes = 300;"))
        assertTrue(script.contains("var selector = \"#app\";"))
        assertTrue(script.contains("t === 'password'"))
        assertTrue(script.contains("[REDACTED]"))
        assertTrue(script.contains("ariaLabel:"))
        assertTrue(script.contains("interactive:"))
        assertTrue(script.contains("bounds:"))
        assertTrue(script.contains("children: []"))
    }

    @Test
    fun interactiveElementsScriptIncludesViewportGeometryAndMasksPasswords() {
        val script = BrowserDomScripts.wrap(BrowserDomInspectScripts.interactiveElements(limit = 40))
        assertTrue(script.contains("var limit = 40;"))
        assertTrue(script.contains("centerX:"))
        assertTrue(script.contains("centerY:"))
        assertTrue(script.contains("inViewport:"))
        assertTrue(script.contains("inputType === 'password'"))
        assertTrue(script.contains("[REDACTED]"))
    }

    @Test
    fun storageSnapshotScriptAndKotlinRedactionMaskAllSecretKeyPatterns() {
        val script = BrowserDomScripts.wrap(BrowserDomInspectScripts.storageSnapshot())
        assertTrue(script.contains("window.localStorage"))
        assertTrue(script.contains("window.sessionStorage"))
        assertTrue(script.contains("key_count"))
        assertTrue(script.contains("total_bytes"))
        assertTrue(script.contains("[REDACTED]"))
        assertTrue(script.contains("token|secret|password"))

        val sensitiveKeys = listOf(
            "access_token",
            "apiSecret",
            "user_password",
            "authHeader",
            "session_id",
            "openai_api_key",
            "refreshToken",
        )
        sensitiveKeys.forEach { key ->
            assertTrue("Expected sensitive key: $key", BrowserDomInspectScripts.isSensitiveStorageKey(key))
            val (redacted, preview) = BrowserDomInspectScripts.redactStoragePreview(key, "super-secret-value")
            assertTrue(redacted)
            assertEquals("[REDACTED]", preview)
        }

        // JWT-like values are redacted even under benign key names.
        val (jwtRedacted, jwtPreview) = BrowserDomInspectScripts.redactStoragePreview("prefs", "eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiIxIn0.sig")
        assertTrue(jwtRedacted)
        assertEquals("[REDACTED]", jwtPreview)

        val (normalRedacted, normalPreview) = BrowserDomInspectScripts.redactStoragePreview("theme", "dark")
        assertFalse(normalRedacted)
        assertEquals("dark", normalPreview)
    }

    @Test
    fun decodeScriptEnvelopeHandlesValidPayloadsAndFriendlyErrors() {
        val okRaw = JSONObject.quote("""{"ok":true,"value":{"count":3,"items":[1,2,3]}}""")
        val decoded = BrowserDomInspectScripts.decodeScriptEnvelope(okRaw).getOrThrow()
        assertEquals(3, decoded.getInt("count"))

        val errRaw = JSONObject.quote("""{"ok":false,"error":"TARGET_NOT_FILE_INPUT"}""")
        val failure = BrowserDomInspectScripts.decodeScriptEnvelope(errRaw).exceptionOrNull()
        assertTrue(failure?.message.orEmpty().contains("文件上传"))
    }
}
