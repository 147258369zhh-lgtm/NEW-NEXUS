package io.github.mangi.nexo.agent.browser

import java.io.File
import java.util.concurrent.atomic.AtomicLong
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class BrowserPlaywrightCookieBridgeTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private class FakeCookieAdapter(
        private val data: Map<String, List<BrowserCookieEntry>>,
    ) : BrowserCookieStoreAdapter {
        override fun getCookiesForDomain(domain: String): List<BrowserCookieEntry> = data[domain].orEmpty()
        override fun setCookiesForDomain(domain: String, cookies: List<BrowserCookieEntry>) = Unit
        override fun clearAllCookies() = Unit
        override fun flush() = Unit
    }

    @Test
    fun exportsDomainScopedPlaywrightStorageStateWithoutLeakingValuesInReceipt() {
        val clock = AtomicLong(1_700_000_000_000L)
        val adapter = FakeCookieAdapter(
            mapOf(
                "example.com" to listOf(
                    BrowserCookieEntry("example.com", "sid", "secret-example-sid", "/", secure = true, httpOnly = true, sameSite = "Strict"),
                ),
                "other.org" to listOf(
                    BrowserCookieEntry("other.org", "other_tok", "must-not-be-exported", "/", secure = true),
                ),
            ),
        )
        val bridge = BrowserPlaywrightCookieBridge(
            workspaceRootProvider = { tempFolder.root },
            cookieAdapter = adapter,
            clock = clock::get,
            scheduler = null,
        )

        val result = bridge.exportCookies(
            rawDomains = listOf("example.com"),
            format = BrowserPlaywrightCookieBridge.FORMAT_PLAYWRIGHT,
            ttlSeconds = 300L,
        )

        assertTrue(result.hostFile.isFile)
        assertTrue(result.linuxPath.startsWith("/workspace/.nexo_cookies/pw_"))
        assertTrue(result.linuxPath.endsWith(".json"))
        assertEquals(1, result.cookieCount)
        assertEquals(listOf("example.com"), result.domains)

        // Receipt JSON must NEVER expose raw cookie values.
        val receiptJson = result.toJson().toString()
        assertFalse(receiptJson.contains("secret-example-sid"))
        assertFalse(receiptJson.contains("must-not-be-exported"))

        // Exported file must be valid Playwright storageState JSON containing ONLY scoped domain cookies.
        val storageState = JSONObject(result.hostFile.readText(Charsets.UTF_8))
        val cookies = storageState.getJSONArray("cookies")
        assertEquals(1, cookies.length())
        val first = cookies.getJSONObject(0)
        assertEquals("sid", first.getString("name"))
        assertEquals("secret-example-sid", first.getString("value"))
        assertEquals("example.com", first.getString("domain"))
        assertEquals("Strict", first.getString("sameSite"))
        assertTrue(first.getBoolean("httpOnly"))
        assertTrue(first.getBoolean("secure"))
        assertEquals(0, storageState.getJSONArray("origins").length())
    }

    @Test
    fun exportsNetscapeFormatAndPurgesExpiredFilesByTtl() {
        val clock = AtomicLong(2_000_000_000_000L)
        val adapter = FakeCookieAdapter(
            mapOf(
                "api.dev.local" to listOf(
                    BrowserCookieEntry("api.dev.local", "csrf", "tok123", "/api", secure = true, expiresEpochSec = 2_100_000_000L),
                ),
            ),
        )
        val bridge = BrowserPlaywrightCookieBridge(
            workspaceRootProvider = { tempFolder.root },
            cookieAdapter = adapter,
            clock = clock::get,
            scheduler = null,
        )

        val first = bridge.exportCookies(listOf("api.dev.local"), format = "netscape", ttlSeconds = 60L)
        val lines = first.hostFile.readLines(Charsets.UTF_8)
        assertTrue(lines.first().startsWith("# Netscape HTTP Cookie File"))
        val dataLine = lines.first { !it.startsWith("#") && it.isNotBlank() }
        val cols = dataLine.split('\t')
        assertEquals(7, cols.size)
        assertEquals("api.dev.local", cols[0])
        assertEquals("FALSE", cols[1])
        assertEquals("/api", cols[2])
        assertEquals("TRUE", cols[3])
        assertEquals("2100000000", cols[4])
        assertEquals("csrf", cols[5])
        assertEquals("tok123", cols[6])

        // Advance clock by 30s -> file must still exist.
        clock.addAndGet(30_000L)
        assertEquals(0, bridge.purgeExpired())
        assertTrue(first.hostFile.exists())

        // Advance past 60s TTL -> purgeExpired deletes it.
        clock.addAndGet(31_000L)
        val removed = bridge.purgeExpired()
        assertEquals(1, removed)
        assertFalse(first.hostFile.exists())
    }

    @Test
    fun rejectsEmptyDomainsWildcardsForbiddenHostsAndOutOfRangeTtl() {
        val bridge = BrowserPlaywrightCookieBridge(
            workspaceRootProvider = { tempFolder.root },
            cookieAdapter = FakeCookieAdapter(emptyMap()),
            scheduler = null,
        )

        assertEquals(
            "INVALID_ARGUMENT",
            assertThrows(BrowserSessionFailure::class.java) {
                bridge.exportCookies(emptyList())
            }.code,
        )

        listOf("*", "*.example.com", "*.*", "ex?mple.com").forEach { wildcard ->
            val err = assertThrows(BrowserSessionFailure::class.java) {
                bridge.exportCookies(listOf(wildcard))
            }
            assertEquals("WILDCARD_DOMAIN_FORBIDDEN", err.code)
        }

        assertEquals(
            "DOMAIN_FORBIDDEN",
            assertThrows(BrowserSessionFailure::class.java) {
                bridge.exportCookies(listOf("login.plugin.nexo.local"))
            }.code,
        )

        listOf(0L, -10L, 1_801L).forEach { badTtl ->
            val err = assertThrows(BrowserSessionFailure::class.java) {
                bridge.exportCookies(listOf("example.com"), ttlSeconds = badTtl)
            }
            assertEquals("INVALID_ARGUMENT", err.code)
        }
    }
}
