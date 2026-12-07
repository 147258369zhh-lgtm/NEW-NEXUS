package io.github.mangi.nexo.ui.screens.mcp

import io.github.mangi.nexo.agent.mcp.McpOAuthError
import io.github.mangi.nexo.data.model.McpAuthorizationType
import io.github.mangi.nexo.data.model.McpServerSetting
import io.github.mangi.nexo.data.model.McpTransportType
import io.github.mangi.nexo.data.repository.McpCredentialStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class McpOAuthAndStdioPresentationTest {
    @Test
    fun browserAuthorizationIsShownRegardlessOfWorkshopFlag() {
        val oauthServer = McpServerSetting(
            id = "notion",
            name = "Notion",
            url = "https://mcp.notion.com/mcp",
            transportType = McpTransportType.HTTP,
            authorizationType = McpAuthorizationType.OAUTH,
        )
        assertTrue(mcpShouldShowBrowserAuthorization(oauthServer, officialCredentialPage = null))
        assertTrue(mcpOAuthNeedsReauthorization(McpAuthorizationType.OAUTH, McpCredentialStatus.MISSING))
        assertEquals(
            "重新浏览器授权",
            mcpOAuthActionTitle(null, McpAuthorizationType.OAUTH, McpCredentialStatus.MISSING),
        )
        assertEquals(
            "授权已失效，请重新授权",
            mcpOAuthActionSummary(null, McpAuthorizationType.OAUTH, McpCredentialStatus.MISSING),
        )
        assertEquals(
            "已授权 · 可重新授权",
            mcpOAuthActionSummary(null, McpAuthorizationType.OAUTH, McpCredentialStatus.AVAILABLE),
        )
        assertFalse(mcpOAuthNeedsReauthorization(McpAuthorizationType.OAUTH, McpCredentialStatus.AVAILABLE))
    }

    @Test
    fun oauthReauthorizationErrorMessageIsExplicit() {
        val text = mcpOAuthFailureText(McpOAuthError.REAUTHORIZATION_REQUIRED)
        assertTrue(text.contains("重新"))
        assertTrue(text.contains("授权"))
    }

    @Test
    fun executionLabelsUseUbuntu2404InsteadOfDebian() {
        assertEquals("Android", mcpExecutionLabel("android", "proot"))
        assertEquals("Ubuntu 24.04 · PRoot", mcpExecutionLabel("debian", "proot"))
        assertEquals("Ubuntu 24.04 · Root", mcpExecutionLabel("debian", "chroot"))
    }
}
