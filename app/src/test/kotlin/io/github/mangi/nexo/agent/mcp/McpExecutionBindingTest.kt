package io.github.mangi.nexo.agent.mcp

import io.github.mangi.nexo.agent.capability.McpPortableCodec
import io.github.mangi.nexo.agent.capability.McpPortableConfigException
import io.github.mangi.nexo.data.model.McpServerSetting
import io.github.mangi.nexo.data.model.McpTransportType
import org.junit.Assert.*
import org.junit.Test

class McpExecutionBindingTest {
    @Test fun distributionAndProtocolRevisionsDetermineReadiness() {
        val latest = server.copy(lastProtocolVersion = io.github.mangi.nexo.data.model.McpProtocolMode.LATEST)
        assertTrue(latest.toolsExpired(100))
        assertFalse(latest.copy(toolsExpireAt = 101).toolsExpired(100))
        assertTrue(latest.copy(toolsExpireAt = 100).toolsExpired(100))
        assertFalse(server.copy(lastProtocolVersion = "legacy", toolsExpireAt = null).toolsExpired(100))
    }

    private val server = McpServerSetting("test", "test", "", transportType = McpTransportType.STDIO, stdioCommand = "node")
    @Test fun legacyPortableConnectionRemainsAndroid() {
        val result = McpPortableCodec.decode("""{"schema":"${McpPortableCodec.SCHEMA}","connections":[{"name":"old","transportType":"stdio","stdioCommand":"node"}]}""")
        assertEquals("android", result.connections.single().executionTarget)
        assertEquals("chroot", result.connections.single().linuxBackend)
    }
    @Test fun linuxBindingRoundTripsAndChangesConnectionIdentity() {
        val linux = server.copy(executionTarget = "debian", linuxBackend = "proot", workingDirectory = "/workspace/project")
        assertFalse(server.sameConnectionAs(linux))
        val portable = McpPortableCodec.decode(McpPortableCodec.encode(listOf(linux))).connections.single()
        assertEquals("debian", portable.executionTarget)
        assertEquals("proot", portable.linuxBackend)
        assertEquals("/workspace/project", portable.workingDirectory)
    }
    @Test fun invalidBindingsNeverFallBackToAndroid() {
        assertThrows(IllegalArgumentException::class.java) { validateMcpExecutionBinding(server.copy(executionTarget = "unknown")) }
        assertThrows(IllegalArgumentException::class.java) { validateMcpExecutionBinding(server.copy(executionTarget = "debian", linuxBackend = "auto")) }
        assertThrows(IllegalArgumentException::class.java) { validateMcpExecutionBinding(server.copy(executionTarget = "alpine", workingDirectory = "relative")) }
        assertThrows(McpPortableConfigException::class.java) {
            McpPortableCodec.decode("""{"schema":"${McpPortableCodec.SCHEMA}","connections":[{"name":"bad","transportType":"stdio","stdioCommand":"node","executionTarget":"unknown"}]}""")
        }
    }
    @Test fun guestDirectoryIsQuotedAndFailureStopsCommand() {
        val command = mcpGuestCommand("/workspace/a' b", "exec node server.js")
        assertTrue(command.startsWith("cd '/workspace/a'\\'' b'"))
        assertTrue(command.contains("exit 72"))
        assertTrue(command.endsWith("exec node server.js"))
    }
}
