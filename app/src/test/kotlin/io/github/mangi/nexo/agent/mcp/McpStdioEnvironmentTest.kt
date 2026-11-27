package io.github.mangi.nexo.agent.mcp

import io.github.mangi.nexo.data.model.McpAuthorizationType
import io.github.mangi.nexo.data.model.McpCredential
import io.github.mangi.nexo.data.model.McpServerSetting
import io.github.mangi.nexo.data.model.McpTransportType
import java.io.ByteArrayOutputStream
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class McpStdioEnvironmentTest {
    private val local = McpServerSetting("fixture", "test", "", transportType = McpTransportType.STDIO,
        stdioCommand = "test-runner", authorizationType = McpAuthorizationType.STDIO_ENV)

    @Test fun secretsArePassedAsDataBeforeMcpInputNotInArguments() {
        val data = " secret with spaces; \$(not-shell) \\token "
        val variables = linkedMapOf("API_TOKEN" to data, "WORKSPACE_ID" to "123")
        validateMcpStdioEnvironment(local, McpCredential.StdioEnvironment(variables))
        val script = mcpStdioLaunchScript(variables.keys, "test-runner")
        assertFalse(script.contains(data))
        assertTrue(script.indexOf("read -r API_TOKEN") < script.indexOf("read -r WORKSPACE_ID"))
        assertTrue(script.endsWith("exec test-runner"))
        val wire = ByteArrayOutputStream()
        writeMcpStdioEnvironment(wire, variables)
        wire.write("{\"jsonrpc\":\"2.0\"}\n".toByteArray())
        assertEquals("$data\n123\n{\"jsonrpc\":\"2.0\"}\n", wire.toString(Charsets.UTF_8.name()))
    }

    @Test fun bindingChangesOnCommandOrRuntimeAndRejectsShellEnvironmentOverrides() {
        val binding = mcpStdioCredentialBinding(local)
        assertNotEquals(binding, mcpStdioCredentialBinding(local.copy(stdioArguments = listOf("other"))))
        assertNotEquals(binding, mcpStdioCredentialBinding(local.copy(executionTarget = "debian")))
        assertThrows(IllegalArgumentException::class.java) {
            validateMcpStdioEnvironment(local, McpCredential.StdioEnvironment(mapOf("NODE_OPTIONS" to "value")))
        }
        assertThrows(IllegalArgumentException::class.java) {
            validateMcpStdioEnvironment(local, McpCredential.StdioEnvironment(mapOf("API_KEY" to "a\nb")))
        }
        assertThrows(IllegalArgumentException::class.java) { mcpStdioCredentialBinding(local.copy(url = "https://example.com/mcp")) }
    }
}
