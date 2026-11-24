package io.github.mangi.nexo.agent.mcp

import io.github.mangi.nexo.agent.model.AgentModelClient
import io.github.mangi.nexo.data.model.McpAuthorizationType
import io.github.mangi.nexo.data.model.McpServerSetting
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Optional host/client integration. CI stays offline unless a real scratch DSH host is supplied. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class DshBridgeClientSmokeTest {
    @Test fun realDshPluginIsDiscoverableAndCallableThroughNexoMcpExecutor() {
        val endpoint = System.getenv("NEXO_TEST_DSH_ENDPOINT")
        val token = System.getenv("NEXO_TEST_DSH_TOKEN")
        assumeTrue(!endpoint.isNullOrBlank() && !token.isNullOrBlank())
        val server = McpServerSetting("dsh-smoke", "DSH ModSearch", requireNotNull(endpoint), authorizationType = McpAuthorizationType.BEARER)
        val discovery = McpHttpClient(server, token).use { it.discoverTools() }
        val definition = discovery.tools.single()
        assertEquals("dsh_modsearch_read_page", definition.name)
        val enabled = server.copy(tools = discovery.tools, enabledToolNames = setOf(definition.name), lastProtocolVersion = discovery.protocolVersion)
        val localName = "mcp_dsh_read_page"
        val tool = McpRunTool(localName, enabled, definition, token)
        val result = McpToolExecutor(McpRunSnapshot(listOf(tool)), available = { true }).use { executor ->
            executor.execute(AgentModelClient.ToolCall("dsh-call", localName, """{"url":"https://example.com/","query":"page title"}"""))
        }
        val payload = JSONObject(result.content)
        assertTrue(payload.toString().take(250), payload.optBoolean("ok"))
        assertTrue(payload.toString().contains("Example Domain"))
    }
}
