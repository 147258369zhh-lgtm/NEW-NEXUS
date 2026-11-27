package io.github.mangi.nexo.agent.mcp

import io.github.mangi.nexo.data.model.McpAuthorizationType
import io.github.mangi.nexo.data.model.McpCredential
import io.github.mangi.nexo.data.model.McpServerSetting
import io.github.mangi.nexo.data.repository.McpServerRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** Connector-specific authorization handoff, independent of activities, Compose and browser automation. */
internal object McpConnectorAuthorization {
    const val TENCENT_MEETING_ENDPOINT = "https://mcp.meeting.tencent.com/mcp/wemeet-open/v1"
    const val TENCENT_MEETING_CREDENTIAL_PAGE = "https://meeting.tencent.com/ai-skill.html"
    private val endpoint = TENCENT_MEETING_ENDPOINT.toHttpUrl()
    private val oauthModes = setOf(McpAuthorizationType.NONE, McpAuthorizationType.BEARER, McpAuthorizationType.OAUTH)
    private val officialModes = oauthModes + McpAuthorizationType.HEADERS

    fun isTencentMeetingEndpoint(server: McpServerSetting): Boolean =
        server.url.toHttpUrlOrNull() == endpoint &&
            runCatching { validateMcpProtectedEndpoint(server) == endpoint }.getOrDefault(false)

    fun officialCredentialPage(server: McpServerSetting): String? = TENCENT_MEETING_CREDENTIAL_PAGE.takeIf {
        server.authorizationType in officialModes && isTencentMeetingEndpoint(server)
    }

    fun acceptsOAuthRegistration(server: McpServerSetting): Boolean = server.authorizationType in oauthModes

    fun personalTokenCredential(input: String): McpCredential.Headers {
        val token = input.trim()
        require(token.length in 1..4096 && token.all { it.code in 0x21..0x7e }) { "MCP 访问令牌格式无效" }
        // Tencent's published connector uses these two protocol headers for tokens from the official page.
        return McpCredential.Headers(mapOf("X-Tencent-Meeting-Token" to token, "X-Skill-Version" to "v1.0.1"))
    }

    /** Explicit local input only; never fetch web sessions or interpret install commands. */
    suspend fun savePersonalToken(server: McpServerSetting, input: String, expectedRevision: String?) {
        require(officialCredentialPage(server) != null) { "腾讯会议 MCP 连接配置已变化" }
        val credential = if (server.authorizationType == McpAuthorizationType.HEADERS && input.isBlank()) null
            else personalTokenCredential(input)
        val mode = if (credential == null) McpAuthorizationType.NONE else McpAuthorizationType.HEADERS
        withContext(Dispatchers.IO) {
            if (credential != null) McpServerManager.discoverWithCredential(server.copy(authorizationType = mode), credential)
            // Repository checks both the saved connection and its credential revision before replacing it.
            McpServerRepository.updateWithCredential(server, server.copy(authorizationType = mode), credential, expectedRevision)
        }
    }
}
