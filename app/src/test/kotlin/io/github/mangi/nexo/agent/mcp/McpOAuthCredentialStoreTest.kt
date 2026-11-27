package io.github.mangi.nexo.agent.mcp

import android.app.Application
import javax.crypto.KeyGenerator
import kotlinx.coroutines.runBlocking
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
class McpOAuthCredentialStoreTest {
    @get:Rule val files = TemporaryFolder()
    private val resource = "https://mcp.example/service"
    private val binding = McpOAuthBinding(resource, "https://as.example", "nexo-client", NEXO_MCP_OAUTH_REDIRECT_URI,
        "https://as.example/token".toHttpUrl())

    @Test fun encryptedRoundTripIsScopedToServerAndWholeBinding() = runBlocking {
        val folder = files.newFolder()
        val key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        val provider = provider(binding)
        val store = McpOAuthCredentialStore(folder) { key }
        val credential = credential("fixture-access", "fixture-refresh")
        store.save("server-one", provider, credential)
        val encrypted = folder.listFiles()!!.single()
        assertFalse(encrypted.readBytes().toString(Charsets.ISO_8859_1).contains("fixture-access"))
        assertFalse(encrypted.readBytes().toString(Charsets.ISO_8859_1).contains("fixture-refresh"))
        val reopened = McpOAuthCredentialStore(folder) { create -> assertFalse(create); key }
        assertEquals("Bearer fixture-access", reopened.load("server-one", provider)?.bearerAuthorization(resource, 10L))
        assertEquals("fixture-refresh", reopened.load("server-one", provider)?.refreshToken)
        assertNull(reopened.load("server-two", provider))
        for (changed in listOf(binding.copy(resource = "$resource/other"), binding.copy(issuer = "https://else.example"),
            binding.copy(clientId = "other-id"), binding.copy(redirectUri = "https://app.example/callback"),
            binding.copy(tokenEndpoint = "https://as.example/different-token".toHttpUrl()))) {
            assertNull(reopened.load("server-one", provider(changed)))
        }
        encrypted.writeBytes(encrypted.readBytes().apply { this[lastIndex] = (this[lastIndex].toInt() xor 1).toByte() })
        val failure = runCatching { reopened.load("server-one", provider) }.exceptionOrNull() as McpOAuthException
        assertEquals(McpOAuthError.STORE_UNAVAILABLE, failure.reason)
    }

    @Test fun staleRefreshCannotOverwriteSignInOrRestoreDeletedCredential() {
        val key = KeyGenerator.getInstance("AES").generateKey()
        val folder = files.newFolder()
        val store = McpOAuthCredentialStore(folder) { key }
        val provider = provider(binding)
        val initial = credential("initial", "old-refresh")
        val rotated = credential("rotated", "new-refresh")
        val laterLogin = credential("new-login", "login-refresh")
        store.save("server", provider, initial)
        val revision = store.revision("server")
        assertTrue(store.replaceIfCurrent("server", provider, initial, rotated))
        assertNotEquals(revision, store.revision("server"))
        val reopened = McpOAuthCredentialStore(folder) { key }
        assertEquals("new-refresh", reopened.load("server", provider)?.refreshToken)
        assertEquals("bin", folder.listFiles()!!.single().extension)
        store.save("server", provider, laterLogin)
        val loginRevision = store.revision("server")
        assertFalse(store.replaceIfCurrent("server", provider, initial, rotated))
        assertFalse(store.removeIfCurrent("server", provider, initial))
        assertEquals(loginRevision, reopened.revision("server"))
        assertEquals("new-login", reopened.load("server", provider)?.accessToken)
        assertTrue(store.removeIfCurrent("server", provider, laterLogin))
        assertFalse(store.replaceIfCurrent("server", provider, laterLogin, rotated))
        assertNull(reopened.load("server", provider))
        assertNull(reopened.revision("server"))
        assertTrue(folder.listFiles()!!.isEmpty())
        store.save("server", provider, initial)
        store.remove("server")
        assertNull(store.load("server", provider))
    }

    private fun provider(binding: McpOAuthBinding) = McpOAuthProvider(binding, "https://as.example/auth".toHttpUrl(), emptyList(), true)
    private fun credential(access: String, refresh: String) = oauthCredential(binding, access, refresh, 1000L, listOf("tools:read"))
}
