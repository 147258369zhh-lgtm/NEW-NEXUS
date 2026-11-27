package io.github.mangi.nexo.agent.mcp

import io.github.mangi.nexo.data.model.McpServerSetting
import io.github.mangi.nexo.data.model.McpCredential
import io.github.mangi.nexo.data.model.McpAuthorizationType
import io.github.mangi.nexo.data.model.McpToolDefinition
import org.json.JSONObject
import org.json.JSONArray

internal interface McpClient : AutoCloseable {
    val protocolVersion: String?
    fun discoverTools(): McpHttpClient.Discovery
    fun callTool(tool: McpToolDefinition, arguments: JSONObject): JSONObject
    /** Only a previously returned opaque MRTR state may reach this entry; no original-call replay. */
    fun resumeRequest(method: String, params: JSONObject): JSONObject = error("MCP_CONTINUATION_UNSUPPORTED")
    fun discoverCatalog(): McpHttpClient.Catalog
    fun readResource(uri: String): String
    fun readResourceContents(uri: String): JSONArray = error("MCP_RESOURCE_READ_UNSUPPORTED")
    fun readResourcePreview(uri: String): McpHttpClient.ContentPreview
    fun getPrompt(
        prompt: McpHttpClient.PromptSummary,
        arguments: Map<String, String>,
    ): McpHttpClient.ContentPreview
}

internal object McpClientFactory {
    fun create(
        server: McpServerSetting,
        bearerToken: String?,
        elicitation: ((JSONObject) -> JSONObject)? = null,
        recovery: McpRecoveryContext? = null,
        credential: McpCredential? = null,
    ): McpClient = when (server.transportType) {
        io.github.mangi.nexo.data.model.McpTransportType.STDIO -> {
            val local = if (server.authorizationType == McpAuthorizationType.STDIO_ENV) {
                (credential as? McpCredential.StdioEnvironment)?.also { validateMcpStdioEnvironment(server, it) }
                    ?: error("请配置本地 MCP 环境变量")
            } else {
                require(server.authorizationType == McpAuthorizationType.NONE && credential == null && bearerToken == null) {
                    "认证方式不适用于本地 MCP"
                }
                null
            }
            McpStdioClient(server, elicitation, recovery, environment = local)
        }
        else -> McpHttpClient(server, bearerToken, elicitation, recovery, credential)
    }
}
