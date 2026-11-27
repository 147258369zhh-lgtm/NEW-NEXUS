package io.github.mangi.nexo.agent.mcp

import io.github.mangi.nexo.data.model.McpAuthorizationType
import io.github.mangi.nexo.data.model.McpCredential
import io.github.mangi.nexo.data.model.McpServerSetting
import okhttp3.Request
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class McpHttpAuthorizationTest {
    private val server = McpServerSetting("fixture", "Fixture", "https://example.com/mcp")

    @Test fun urlKeyIsEncodedAsOneQueryValueAndNotStoredInConfiguration() {
        val key = McpCredential.UrlKey("api_key", "x&mode=other #雪")
        val configured = server.copy(authorizationType = key.authorizationType)
        val request = McpHttpAuthorization.create(configured, null, key).applyTo(Request.Builder()).build()
        assertEquals(setOf("api_key"), request.url.queryParameterNames)
        assertEquals(key.value, request.url.queryParameter("api_key"))
        assertFalse(configured.url.contains("?"))
        assertFalse(key.toString().contains("mode="))
    }

    @Test fun headerAuthorizationRejectsReservedNamesDuplicatesAndNewlines() {
        val configured = server.copy(authorizationType = McpAuthorizationType.HEADERS)
        val fixture = McpCredential.Headers(mapOf("X-API-Key" to "fixture"))
        val request = McpHttpAuthorization.create(configured, null, fixture).applyTo(Request.Builder()).build()
        assertEquals("fixture", request.header("X-API-Key"))
        assertNull(request.header("Authorization"))
        for (headers in listOf(mapOf("Authorization" to "fixture"), mapOf("MCP-Method" to "fixture"),
            mapOf("X-Key" to "one", "x-key" to "two"), mapOf("X-Key" to "fixture\r\nInjected: test"))) {
            assertThrows(IllegalArgumentException::class.java) {
                McpHttpAuthorization.create(configured, null, McpCredential.Headers(headers))
            }
        }
    }

    @Test fun oauthRequiresHttpsAndRejectsNonPublicLiteralAddresses() {
        val configured = server.copy(authorizationType = McpAuthorizationType.OAUTH)
        val request = McpHttpAuthorization.create(configured, "fixture-access", null).applyTo(Request.Builder()).build()
        assertEquals("Bearer fixture-access", request.header("Authorization"))
        assertThrows(IllegalArgumentException::class.java) { McpHttpAuthorization.create(configured, null, null) }
        assertThrows(IllegalArgumentException::class.java) {
            McpHttpAuthorization.create(configured.copy(url = "http://example.com/mcp"), "fixture-access", null)
        }
        assertThrows(McpOAuthException::class.java) {
            McpHttpAuthorization.create(configured.copy(url = "https://127.0.0.1/mcp"), "fixture-access", null)
        }
    }
}
