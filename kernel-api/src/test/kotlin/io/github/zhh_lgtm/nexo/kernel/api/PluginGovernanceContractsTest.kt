package io.github.zhh_lgtm.nexo.kernel.api

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PluginGovernanceContractsTest {

    @Test
    fun trustTierMapsSourcesAndForbidsSelfPromotion() {
        assertEquals(PluginTrustTier.PERSONAL_TRUSTED, PluginTrustTier.resolveFromSourceKind("dev"))
        assertEquals(PluginTrustTier.PERSONAL_TRUSTED, PluginTrustTier.resolveFromSourceKind("self_built"))
        assertEquals(PluginTrustTier.PERSONAL_TRUSTED, PluginTrustTier.resolveFromSourceKind("showcase"))
        assertEquals(PluginTrustTier.THIRD_PARTY_IMPORTED, PluginTrustTier.resolveFromSourceKind("zip"))
        assertEquals(PluginTrustTier.THIRD_PARTY_IMPORTED, PluginTrustTier.resolveFromSourceKind("github"))
        assertEquals(PluginTrustTier.THIRD_PARTY_IMPORTED, PluginTrustTier.resolveFromSourceKind("nexusapp"))
        assertEquals(PluginTrustTier.THIRD_PARTY_IMPORTED, PluginTrustTier.resolveFromSourceKind("imported"))
        assertEquals(PluginTrustTier.THIRD_PARTY_IMPORTED, PluginTrustTier.resolveFromSourceKind(null))
        assertEquals(PluginTrustTier.THIRD_PARTY_IMPORTED, PluginTrustTier.fromWireValue("unknown"))

        assertTrue(PluginTrustTier.canTransition(PluginTrustTier.PERSONAL_TRUSTED, PluginTrustTier.PERSONAL_TRUSTED))
        assertTrue(PluginTrustTier.canTransition(PluginTrustTier.PERSONAL_TRUSTED, PluginTrustTier.THIRD_PARTY_IMPORTED))
        assertTrue(PluginTrustTier.canTransition(PluginTrustTier.THIRD_PARTY_IMPORTED, PluginTrustTier.THIRD_PARTY_IMPORTED))
        assertFalse(PluginTrustTier.canTransition(PluginTrustTier.THIRD_PARTY_IMPORTED, PluginTrustTier.PERSONAL_TRUSTED))
    }

    @Test
    fun runtimeFenceMatchesExactAndWildcardDomainsAndBlocksSsrfForThirdParty() {
        val thirdPartyFence = PluginRuntimeFence(
            trustTier = PluginTrustTier.THIRD_PARTY_IMPORTED,
            declaredCapabilities = setOf("network.fetch", "storage.kv"),
            grantedCapabilities = setOf("network.fetch"),
            allowedDomains = setOf("api.example.com", "*.github.com", "*.com", "127.0.0.1"),
        )

        assertTrue(thirdPartyFence.isolatedCookieJarRequired)
        assertTrue(thirdPartyFence.isCapabilityAllowed("network.fetch"))
        assertFalse(thirdPartyFence.isCapabilityAllowed("storage.kv"))
        assertFalse(thirdPartyFence.isCapabilityAllowed("models.chat"))

        assertTrue(thirdPartyFence.isDomainAllowed("api.example.com"))
        assertTrue(thirdPartyFence.isDomainAllowed("API.EXAMPLE.COM."))
        assertTrue(thirdPartyFence.isDomainAllowed("raw.github.com"))
        assertFalse(thirdPartyFence.isDomainAllowed("github.com"))
        assertFalse(thirdPartyFence.isDomainAllowed("evilgithub.com"))
        assertFalse(thirdPartyFence.isDomainAllowed("evil.com"))

        // SSRF private/loopback/RFC1918/link-local hosts must ALWAYS be blocked for third-party plugins.
        listOf(
            "127.0.0.1",
            "localhost",
            "sub.localhost",
            "0.0.0.0",
            "::1",
            "10.0.0.1",
            "172.16.0.1",
            "172.31.255.254",
            "192.168.1.10",
            "169.254.169.254",
            "printer.local",
            "meta.internal",
            "fe80::1",
        ).forEach { ssrfHost ->
            assertFalse("Expected SSRF block for $ssrfHost", thirdPartyFence.isDomainAllowed(ssrfHost))
        }

        val personalFence = PluginRuntimeFence(
            trustTier = PluginTrustTier.PERSONAL_TRUSTED,
            declaredCapabilities = setOf("network.fetch"),
            grantedCapabilities = setOf("network.fetch"),
            allowedDomains = emptySet(),
        )
        assertFalse(personalFence.isolatedCookieJarRequired)
        assertTrue(personalFence.isDomainAllowed("127.0.0.1"))
        assertTrue(personalFence.isDomainAllowed("api.openai.com"))
    }

    @Test
    fun auditReportComputesBlockingAndCounts() {
        val report = PluginSecurityAuditReport(
            pluginId = "demo.plugin",
            version = "1.0.0",
            trustTier = PluginTrustTier.THIRD_PARTY_IMPORTED,
            declaredPermissions = listOf("network.fetch"),
            declaredDomains = listOf("api.example.com"),
            findings = listOf(
                PluginAuditFinding(
                    code = "UNDECLARED_EXTERNAL_DOMAIN",
                    severity = PluginAuditSeverity.HIGH,
                    file = "backend/index.js",
                    line = 12,
                    summary = "Undeclared host evil.test",
                ),
                PluginAuditFinding(
                    code = "HOST_ESCAPE_PATTERN",
                    severity = PluginAuditSeverity.CRITICAL,
                    file = "backend/index.js",
                    line = 20,
                    summary = "Shell root invocation",
                ),
            ),
            riskScore = 80,
            requiresExplicitConfirmation = true,
        )
        assertEquals(2, report.highOrCriticalCount)
        assertTrue(report.hasBlockingFindings)
        assertEquals(PluginAuditSeverity.CRITICAL, report.maxSeverity)
    }

    @Test
    fun themeTokensEnforceClassicAndLiquidGlassInvariants() {
        val classic = PluginThemeTokens.defaultClassic(isDark = false)
        assertEquals(PluginThemeSkin.CLASSIC, classic.skin)
        assertEquals(0, classic.glassBlurPx)
        assertEquals(1.0f, classic.glassOpacity, 0.001f)

        val glass = PluginThemeTokens.defaultLiquidGlass(isDark = true)
        assertEquals(PluginThemeSkin.LIQUID_GLASS, glass.skin)
        assertTrue(glass.isDark)
        assertTrue(glass.glassBlurPx > 0)
        assertTrue(glass.glassOpacity < 1.0f)
    }

    @Test(expected = IllegalArgumentException::class)
    fun themeTokensRejectCssInjectionCharacters() {
        PluginThemeTokens.defaultClassic(isDark = false).copy(
            borderRgba = "rgba(0,0,0,0.1); } body { display:none",
        )
    }

    @Test
    fun invocationPathsCoverAllFiveFirstClassPaths() {
        assertEquals(5, PluginInvocationPath.entries.size)
        for (path in PluginInvocationPath.entries) {
            assertEquals(path, PluginInvocationPath.fromWireValue(path.wireValue))
        }
    }
}
