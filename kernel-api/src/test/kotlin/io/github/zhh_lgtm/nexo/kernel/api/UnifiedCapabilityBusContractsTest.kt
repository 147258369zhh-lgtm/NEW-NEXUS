package io.github.zhh_lgtm.nexo.kernel.api

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UnifiedCapabilityBusContractsTest {

    @Test
    fun busKindsMapToCanonicalHostKinds() {
        assertEquals(HostKind.MCP, CapabilityBusKind.MCP_HTTP.hostKind)
        assertEquals(HostKind.MCP, CapabilityBusKind.MCP_STDIO.hostKind)
        assertEquals(HostKind.CONNECTOR, CapabilityBusKind.OPENAPI.hostKind)
        assertEquals(HostKind.CONNECTOR, CapabilityBusKind.MAIL.hostKind)
        assertEquals(HostKind.CONNECTOR, CapabilityBusKind.CLOUD_DRIVE.hostKind)
        assertEquals(HostKind.CONNECTOR, CapabilityBusKind.GENERIC_CONNECTOR.hostKind)
        assertEquals(HostKind.PLUGIN, CapabilityBusKind.PLUGIN2.hostKind)

        for (kind in CapabilityBusKind.entries) {
            assertEquals(kind, CapabilityBusKind.fromWireValue(kind.wireValue))
        }
    }

    @Test
    fun registrationComputesDispatchReadinessFromEnabledAndAuthMode() {
        val mailUnconfigured = UnifiedCapabilityRegistration(
            registrationId = "mail:primary",
            kind = CapabilityBusKind.MAIL,
            displayName = "Work Mail",
            namespace = "mail",
            authMode = CapabilityAuthMode.MAIL_CREDENTIAL,
            enabled = true,
            credentialConfigured = false,
            healthStatus = UnifiedCapabilityRegistration.HEALTH_NEEDS_AUTH,
            toolIds = listOf("mail_list_accounts", "mail_check_inbox", "mail_send"),
        )
        assertFalse(mailUnconfigured.readyForDispatch)
        assertEquals(HostKind.CONNECTOR, mailUnconfigured.hostKind)

        val mailReady = mailUnconfigured.copy(
            credentialConfigured = true,
            healthStatus = UnifiedCapabilityRegistration.HEALTH_READY,
        )
        assertTrue(mailReady.readyForDispatch)

        val stdioNoSecret = UnifiedCapabilityRegistration(
            registrationId = "mcp:local-fs",
            kind = CapabilityBusKind.MCP_STDIO,
            displayName = "Local MCP",
            namespace = "mcp.local_fs",
            authMode = CapabilityAuthMode.STDIO_ENV,
            enabled = true,
            credentialConfigured = false,
            healthStatus = UnifiedCapabilityRegistration.HEALTH_READY,
        )
        assertTrue(stdioNoSecret.readyForDispatch)
        assertFalse(stdioNoSecret.copy(enabled = false).readyForDispatch)
    }

    @Test(expected = IllegalArgumentException::class)
    fun registrationRejectsInvalidNamespace() {
        UnifiedCapabilityRegistration(
            registrationId = "bad",
            kind = CapabilityBusKind.OPENAPI,
            displayName = "Bad",
            namespace = "bad namespace/with spaces",
            authMode = CapabilityAuthMode.BEARER,
            enabled = true,
            credentialConfigured = true,
        )
    }
}
