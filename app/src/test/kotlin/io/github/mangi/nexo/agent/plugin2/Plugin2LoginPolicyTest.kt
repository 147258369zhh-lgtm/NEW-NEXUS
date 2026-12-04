package io.github.mangi.nexo.agent.plugin2

import android.app.Application
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
class Plugin2LoginPolicyTest {
    @Test fun declaredOriginsPermitOnlyExactHttpsAuthorities() {
        val policy = policy()
        assertTrue(policy.allowsNavigation("https://accounts.example.test/login?next=%2Fhome"))
        assertTrue(policy.allowsNavigation("https://accounts.example.test:443/login"))
        for (url in listOf(
            "http://accounts.example.test/login",
            "https://accounts.example.test:444/login",
            "https://accounts.example.test:/login",
            "https://accounts.example.test:0443/login",
            "https://evil.accounts.example.test/login",
            "https://accounts.example.test.evil.test/login",
            "https://accounts.example.test./login",
            "https://user:secret@accounts.example.test/login",
            "https://accounts.example.test%2e.evil.test/login",
            "https://accounts.example.test\\@evil.test/login",
            "file:///accounts.example.test/login",
            "javascript:alert(1)",
            "https://accöunts.example.test/login",
            " https://accounts.example.test/login",
            "https://accounts.example.test/login\n",
        )) assertFalse(url, policy.allowsNavigation(url))
    }

    @Test fun callbackUsesExactOriginAndRawPathWhileReturningCodeAndState() {
        val policy = policy(callback = "https://accounts.example.test/oauth/callback")
        assertTrue(policy.matchesSuccess("https://accounts.example.test/oauth/callback?code=fixture&state=s#fragment"))
        assertTrue(policy.mayComplete("https://accounts.example.test/oauth/callback?code=fixture"))
        assertFalse(policy.mayComplete("https://accounts.example.test/login"))
        for (url in listOf(
            "https://accounts.example.test/oauth/callback-evil",
            "https://accounts.example.test/oauth/callback/",
            "https://sub.accounts.example.test/oauth/callback",
            "http://accounts.example.test/oauth/callback",
            "https://accounts.example.test:444/oauth/callback",
            "https://accounts.example.test/oauth/%63allback",
            "https://accounts.example.test/oauth/../oauth/callback",
            "https://accounts.example.test/oauth/%2e%2e/oauth/callback",
            "https://accounts.example.test/oauth%2fcallback",
            "https://accounts.example.test/oauth%252fcallback",
        )) assertFalse(url, policy.matchesSuccess(url))
    }

    @Test fun aDeclaredSecondLoginOriginCanNavigateButCannotForgeCallback() {
        val declaration = Plugin2LoginDeclaration.parse(declarationJson().put("allowedOrigins",
            JSONArray().put("https://accounts.example.test").put("https://identity.example.test"))
            .put("callbackUrl", "https://accounts.example.test/callback"))
        val policy = Plugin2LoginPolicy.create(declaration, params())
        assertTrue(policy.allowsNavigation("https://identity.example.test/authorize"))
        assertFalse(policy.matchesSuccess("https://identity.example.test/callback"))
    }

    @Test fun declarationMustUseOriginsAndCookieAndCallbackScopesMustBeDeclared() {
        for (origin in listOf(
            "https://accounts.example.test/path", "https://accounts.example.test/?q=1",
            "https://accounts.example.test/#fragment", "https://*.example.test",
            "http://accounts.example.test", "https://accounts.example.test.",
        )) assertThrows(origin, IllegalArgumentException::class.java) {
            Plugin2LoginDeclaration.parse(declarationJson().put("allowedOrigins", JSONArray().put(origin)))
        }
        assertThrows(IllegalArgumentException::class.java) {
            Plugin2LoginDeclaration.parse(declarationJson().put("cookieUrl", "https://elsewhere.test/session"))
        }
        assertThrows(IllegalArgumentException::class.java) {
            Plugin2LoginDeclaration.parse(declarationJson().put("callbackUrl", "https://elsewhere.test/callback"))
        }
        assertThrows(IllegalArgumentException::class.java) {
            Plugin2LoginDeclaration.parse(declarationJson().put("cookieUrl", "https://accounts.example.test/?key=secret"))
        }
        assertThrows(IllegalArgumentException::class.java) {
            Plugin2LoginDeclaration.parse(declarationJson().put("callbackUrl", "https://accounts.example.test/callback#fragment"))
        }
    }

    @Test fun manifestRoundTripCanonicalizesHostAndDoesNotWidenScopes() {
        val input = declarationJson().put("allowedOrigins", JSONArray().put("https://ACCOUNTS.example.test:443/"))
        val declaration = Plugin2LoginDeclaration.parse(input)
        assertEquals(setOf("https://accounts.example.test"), declaration.allowedOrigins)
        assertEquals(declaration, Plugin2LoginDeclaration.parse(declaration.toJson()))
    }

    @Test fun noManifestLoginDeclarationCannotOpenAnyLoginPage() {
        val error = assertThrows(IllegalArgumentException::class.java) {
            Plugin2LoginPolicy.create(null, params().put("url", "https://secret.test/login?token=private"))
        }
        assertFalse(error.message.orEmpty().contains("secret.test"))
        assertFalse(error.message.orEmpty().contains("private"))
    }

    @Test fun startUrlAndRequestedCookiesCannotExpandInstalledScope() {
        val declaration = Plugin2LoginDeclaration.parse(declarationJson())
        assertThrows(IllegalArgumentException::class.java) {
            Plugin2LoginPolicy.create(declaration, params().put("url", "https://elsewhere.test/login"))
        }
        assertThrows(IllegalArgumentException::class.java) {
            Plugin2LoginPolicy.create(declaration, params().put("extractCookieNames", JSONArray().put("other_session")))
        }
        assertThrows(IllegalArgumentException::class.java) {
            Plugin2LoginPolicy.create(declaration, params().put("extractCookieNames", JSONArray().put("session").put("session")))
        }
        assertThrows(IllegalArgumentException::class.java) {
            Plugin2LoginPolicy.create(declaration, params().put("extractCookieNames", JSONArray().put("session\r\n")))
        }
    }

    @Test fun noCookieNamesMeansNoCookieReadAndNoCookiesReturned() {
        val policy = Plugin2LoginPolicy.create(Plugin2LoginDeclaration.parse(declarationJson()), params())
        assertNull(policy.cookieUrl)
        assertEquals(0, policy.extractCookies("session=secret; unrelated=private").length())
        assertTrue(policy.mayComplete("https://accounts.example.test/done"))
        assertFalse(policy.matchesSuccess("https://accounts.example.test/done"))
    }

    @Test fun cookieReadUsesManifestUrlAndReturnsOnlyRequestedValuesUnmodified() {
        val policy = policy(cookies = listOf("session"))
        assertEquals("https://accounts.example.test/session", policy.cookieUrl)
        val cookies = policy.extractCookies("session=a=b==; csrf=unrequested; ignored=private")
        assertEquals(1, cookies.length())
        assertEquals("a=b==", cookies.getString("session"))
    }

    @Test fun duplicateCookiesControlCharactersAndExcessiveDataFailClosed() {
        val policy = policy(cookies = listOf("session"))
        for (raw in listOf(
            "session=first; session=second", "session=value\r\nAuthorization: secret",
            "session=\u0000", "session=" + "a".repeat(4_097),
            "session=" + "a".repeat(32_769),
            (0..128).joinToString(";") { "name$it=value" },
        )) {
            val error = assertThrows(IllegalArgumentException::class.java) { policy.extractCookies(raw) }
            assertFalse(error.message.orEmpty().contains("secret"))
        }
    }

    @Test fun legacySuccessParametersCanOnlyConfirmManifestCallback() {
        val declaration = Plugin2LoginDeclaration.parse(declarationJson().put("callbackUrl", "https://accounts.example.test/callback"))
        val valid = params().put("successHost", "accounts.example.test").put("successPath", "/callback")
        assertTrue(Plugin2LoginPolicy.create(declaration, valid).matchesSuccess("https://accounts.example.test/callback?code=x"))
        for (invalid in listOf(
            params().put("successHost", "example.test"),
            params().put("successPath", "/call"),
            params().put("successHost", "*.example.test"),
        )) assertThrows(IllegalArgumentException::class.java) { Plugin2LoginPolicy.create(declaration, invalid) }
        assertThrows(IllegalArgumentException::class.java) {
            Plugin2LoginPolicy.create(Plugin2LoginDeclaration.parse(declarationJson()), valid)
        }
    }

    @Test fun policyIntentRoundTripKeepsStartScopeAndRequestedNames() {
        val original = policy(cookies = listOf("session"), callback = "https://accounts.example.test/callback")
        val restored = Plugin2LoginPolicy.fromJson(JSONObject(original.toJson().toString()))
        assertEquals(original.startUrl, restored.startUrl)
        assertEquals(original.declaration, restored.declaration)
        assertEquals(original.requestedCookieNames, restored.requestedCookieNames)
        assertEquals(original.cookieUrl, restored.cookieUrl)
        assertFalse(restored.allowsNavigation("https://untrusted.test"))
    }

    @Test fun malformedJsonAndOversizedUrlsDoNotLeakInput() {
        for (invalid in listOf(
            params().put("url", 42),
            params().put("url", "https://accounts.example.test/" + "x".repeat(8_192)),
            params().put("extractCookieNames", "session"),
        )) assertThrows(IllegalArgumentException::class.java) {
            Plugin2LoginPolicy.create(Plugin2LoginDeclaration.parse(declarationJson()), invalid)
        }
        assertThrows(IllegalArgumentException::class.java) {
            Plugin2LoginDeclaration.parse(declarationJson().put("allowedOrigins", JSONArray().put(42)))
        }
        assertThrows(IllegalArgumentException::class.java) { Plugin2LoginPolicy.fromJson(JSONObject()) }
    }

    @Test fun hostValidatesResultScopeBeforeCredentialDelivery() {
        val policy = policy(cookies = listOf("session"), callback = "https://accounts.example.test/callback")
        val finalUrl = "https://accounts.example.test/callback?code=ok"
        val valid = policy.validateResult(finalUrl, JSONObject().put("session", "opaque=value").toString())
        assertEquals("opaque=value", valid.getJSONObject("cookies").getString("session"))
        assertEquals(finalUrl, valid.getString("finalUrl"))
        for (cookies in listOf(JSONObject().put("csrf", "wrong"), JSONObject().put("session", 42),
            JSONObject().put("session", "\n"), JSONObject().put("session", "x".repeat(4_097)))) {
            assertThrows(IllegalArgumentException::class.java) { policy.validateResult(finalUrl, cookies.toString()) }
        }
        assertThrows(IllegalArgumentException::class.java) {
            policy.validateResult("https://accounts.example.test/callback/other", "{}")
        }
        assertThrows(IllegalArgumentException::class.java) {
            policy().validateResult(finalUrl, JSONObject().put("session", "not-requested").toString())
        }
    }

    private fun declarationJson() = JSONObject()
        .put("allowedOrigins", JSONArray().put("https://accounts.example.test"))
        .put("cookieUrl", "https://accounts.example.test/session")
        .put("cookieNames", JSONArray().put("session").put("csrf"))

    private fun params() = JSONObject().put("url", "https://accounts.example.test/login")

    private fun policy(cookies: List<String> = emptyList(), callback: String? = null): Plugin2LoginPolicy {
        val declaration = declarationJson().apply { callback?.let { put("callbackUrl", it) } }
        return Plugin2LoginPolicy.create(Plugin2LoginDeclaration.parse(declaration), params().put("extractCookieNames", JSONArray(cookies)))
    }
}
