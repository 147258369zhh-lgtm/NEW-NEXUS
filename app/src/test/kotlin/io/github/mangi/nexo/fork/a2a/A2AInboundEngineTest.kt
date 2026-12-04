package io.github.mangi.nexo.fork.a2a

import java.net.ServerSocket
import java.net.Socket
import java.net.HttpURLConnection
import java.net.URI
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.first
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class A2AInboundEngineTest {
    @Test
    fun `self reported peer headers cannot borrow another nodes authority`() {
        val port = ServerSocket(0).use { it.localPort }
        val token = "identity-fixture"
        val observed = mutableListOf<String>()
        val engine = A2AInboundEngine(
            port = port,
            bearerTokenProvider = { token },
            tasks = LegacyA2AInboundMessageHandler { _, _ -> "done" },
            bindAddress = "127.0.0.1",
            accessProvider = { peer -> observed += peer; A2AToolAccess.readOnly(peer) },
        )
        engine.start()
        try {
            val connection = URI("http://127.0.0.1:$port/a2a").toURL().openConnection() as HttpURLConnection
            connection.requestMethod = "POST"
            connection.doOutput = true
            connection.setRequestProperty("Authorization", "Bearer $token")
            connection.setRequestProperty("X-A2A-Peer-Id", "privileged-node")
            connection.setRequestProperty("X-A2A-Client-Id", "another-privileged-node")
            connection.outputStream.use { it.write("""{"jsonrpc":"2.0","id":"identity","method":"SendMessage","params":{"message":{"messageId":"identity-message","role":"ROLE_USER","parts":[{"text":"hello"}]}}}""".toByteArray()) }
            assertEquals(200, connection.responseCode)
            connection.inputStream.use { it.readBytes() }
            connection.disconnect()
            assertEquals(listOf(A2AAccessPolicyStore.tokenPeerId(token)), observed)
        } finally { engine.stop() }
    }

    @Test
    fun `agent card can advertise the transport endpoint while binding locally`() = runBlocking {
        val port = ServerSocket(0).use { it.localPort }
        val advertisedEndpoint = "https://paired.example.test:43121/a2a"
        val engine = A2AInboundEngine(
            port = port,
            bearerTokenProvider = { "test-token" },
            tasks = LegacyA2AInboundMessageHandler { prompt, _ -> "reply: $prompt" },
            bindAddress = "127.0.0.1",
            advertisedEndpointProvider = { advertisedEndpoint },
        )
        engine.start()
        try {
            val client = A2AHttpClient(a2aPeerPolicyForManualEndpoint("http://127.0.0.1:$port/a2a"))
            val card = client.discoverAgentCard("http://127.0.0.1:$port/.well-known/agent-card.json")
            assertEquals(advertisedEndpoint, card.supportedInterfaces.single().url)
        } finally {
            engine.stop()
        }
    }

    @Test
    fun `agent card discovery and authenticated send message work end to end`() = runBlocking {
        val port = ServerSocket(0).use { it.localPort }
        val token = "test-token"
        val receivedHistory = mutableListOf<Int>()
        val engine = A2AInboundEngine(
            port = port,
            bearerTokenProvider = { token },
            complete = { prompt, history ->
                receivedHistory += history.size
                "reply: $prompt"
            },
        )
        engine.start()
        try {
            val policy = a2aPeerPolicyForManualEndpoint("http://127.0.0.1:$port/a2a")
            val client = A2AHttpClient(policy)
            val card = client.discoverAgentCard("http://127.0.0.1:$port/.well-known/agent-card.json")
            assertEquals("Nexo on this device", card.name)
            assertTrue(card.supportedInterfaces.any { it.protocolVersion == A2A_PROTOCOL_VERSION })

            val first = client.sendMessage(
                endpointUrl = "http://127.0.0.1:$port/a2a",
                request = A2ASendMessageRequest(
                    message = A2AMessage(
                        messageId = "message-1",
                        role = A2ARole.USER,
                        contextId = "context-1",
                        parts = listOf(A2APart(text = "hello")),
                    ),
                ),
                bearerToken = token,
            )
            assertEquals("reply: hello", first.message?.parts?.single()?.text)

            val second = client.sendMessage(
                endpointUrl = "http://127.0.0.1:$port/a2a",
                request = A2ASendMessageRequest(
                    message = A2AMessage(
                        messageId = "message-2",
                        role = A2ARole.USER,
                        contextId = "context-1",
                        parts = listOf(A2APart(text = "continue")),
                    ),
                ),
                bearerToken = token,
            )
            assertEquals("reply: continue", second.message?.parts?.single()?.text)
            assertEquals(listOf(0, 2), receivedHistory)
        } finally {
            engine.stop()
        }
    }

    @Test
    fun `declared unsupported protocol version is rejected before execution`() = runBlocking {
        val port = ServerSocket(0).use { it.localPort }
        val token = "version-test-token"
        val engine = A2AInboundEngine(
            port = port,
            bearerTokenProvider = { token },
            complete = { _, _ -> error("must not execute") },
        )
        engine.start()
        try {
            val connection = URI("http://127.0.0.1:$port/a2a").toURL().openConnection() as HttpURLConnection
            connection.requestMethod = "POST"
            connection.doOutput = true
            connection.setRequestProperty("Authorization", "Bearer $token")
            connection.setRequestProperty("Content-Type", A2A_JSONRPC_CONTENT_TYPE)
            connection.setRequestProperty("A2A-Version", "0.3.0")
            connection.outputStream.use { output ->
                output.write(
                    """{"jsonrpc":"2.0","id":"version-test","method":"SendMessage","params":{}}"""
                        .toByteArray(),
                )
            }
            assertEquals(400, connection.responseCode)
            val body = connection.errorStream.bufferedReader().use { it.readText() }
            assertTrue(body.contains("Unsupported A2A version"))
            connection.disconnect()
        } finally {
            engine.stop()
        }
    }

    @Test
    fun `streaming message uses server sent events`() = runBlocking {
        val port = ServerSocket(0).use { it.localPort }
        val token = "stream-token"
        val engine = A2AInboundEngine(
            port = port,
            bearerTokenProvider = { token },
            complete = { prompt, _ -> "stream: $prompt" },
        )
        engine.start()
        try {
            val client = A2AHttpClient(a2aPeerPolicyForManualEndpoint("http://127.0.0.1:$port/a2a"))
            val event = client.sendStreamingMessage(
                endpointUrl = "http://127.0.0.1:$port/a2a",
                request = A2ASendMessageRequest(
                    message = A2AMessage(
                        messageId = "stream-message",
                        role = A2ARole.USER,
                        parts = listOf(A2APart(text = "hello")),
                    ),
                ),
                bearerToken = token,
            ).first()
            assertEquals("stream: hello", event.message?.parts?.single()?.text)
        } finally {
            engine.stop()
        }
    }

    @Test
    fun `client disconnect does not stop following requests`() = runBlocking {
        val port = ServerSocket(0).use { it.localPort }
        val token = "disconnect-token"
        val engine = A2AInboundEngine(
            port = port,
            bearerTokenProvider = { token },
            complete = { prompt, _ -> "reply: $prompt" },
        )
        engine.start()
        try {
            Socket("127.0.0.1", port).use { socket ->
                socket.getOutputStream().write("POST /a2a HTTP/1.1\r\nHost: localhost\r\n".toByteArray())
            }
            val client = A2AHttpClient(a2aPeerPolicyForManualEndpoint("http://127.0.0.1:$port/a2a"))
            val response = client.sendMessage(
                endpointUrl = "http://127.0.0.1:$port/a2a",
                request = A2ASendMessageRequest(
                    message = A2AMessage(
                        messageId = "after-disconnect",
                        role = A2ARole.USER,
                        parts = listOf(A2APart(text = "still alive")),
                    ),
                ),
                bearerToken = token,
            )
            assertEquals("reply: still alive", response.message?.parts?.single()?.text)
        } finally {
            engine.stop()
        }
    }

    @Test
    fun `standard message send alias remains compatible`() = runBlocking {
        val port = ServerSocket(0).use { it.localPort }
        val token = "alias-token"
        val engine = A2AInboundEngine(
            port = port,
            bearerTokenProvider = { token },
            complete = { prompt, _ -> "alias: $prompt" },
        )
        engine.start()
        try {
            val connection = URI("http://127.0.0.1:$port/a2a").toURL().openConnection() as HttpURLConnection
            connection.requestMethod = "POST"
            connection.doOutput = true
            connection.setRequestProperty("Authorization", "Bearer $token")
            connection.setRequestProperty("Content-Type", A2A_JSONRPC_CONTENT_TYPE)
            val body = """{"jsonrpc":"2.0","id":"alias-1","method":"message/send","params":{"message":{"messageId":"alias-message","role":"ROLE_USER","parts":[{"text":"hello"}]}}}"""
            connection.outputStream.use { it.write(body.toByteArray()) }
            assertEquals(200, connection.responseCode)
            val response = connection.inputStream.bufferedReader().readText()
            assertTrue(response.contains("alias: hello"))
            connection.disconnect()
        } finally {
            engine.stop()
        }
    }

    @Test
    fun `agent card does not use request host as advertised endpoint`() = runBlocking {
        val port = ServerSocket(0).use { it.localPort }
        val engine = A2AInboundEngine(
            port = port,
            bearerTokenProvider = { "host-token" },
            complete = { _, _ -> "unused" },
        )
        engine.start()
        try {
            Socket("127.0.0.1", port).use { socket ->
                val request = "GET /.well-known/agent-card.json HTTP/1.1\r\n" +
                    "Host: 100.104.248.80:43121\r\nConnection: close\r\n\r\n"
                socket.getOutputStream().write(request.toByteArray())
                socket.getOutputStream().flush()
                val response = socket.getInputStream().bufferedReader().readText()
                assertTrue(response.contains("http://127.0.0.1:$port/a2a"))
                assertTrue(!response.contains("100.104.248.80"))
            }
        } finally {
            engine.stop()
        }
    }

    @Test
    fun `rotated token no longer authenticates and a new token can connect`() {
        val port = ServerSocket(0).use { it.localPort }
        val token = java.util.concurrent.atomic.AtomicReference("old-fixture-token")
        val engine = A2AInboundEngine(port = port, bearerTokenProvider = token::get, complete = { _, _ -> "unused" })
        fun status(credential: String?): Int {
            val connection = URI("http://127.0.0.1:$port/a2a").toURL().openConnection() as HttpURLConnection
            return try {
                connection.requestMethod = "POST"
                connection.doOutput = true
                credential?.let { connection.setRequestProperty("Authorization", "Bearer $it") }
                connection.outputStream.use { it.write("{}".toByteArray()) }
                connection.responseCode
            } finally { connection.disconnect() }
        }
        engine.start()
        try {
            assertEquals(401, status(null))
            assertEquals(200, status("old-fixture-token"))
            token.set("new-fixture-token")
            assertEquals(401, status("old-fixture-token"))
            assertEquals(200, status("new-fixture-token"))
        } finally { engine.stop() }
    }

    @Test
    fun `rotating the token stops an open task stream before its next task read`() = runBlocking {
        val port = ServerSocket(0).use { it.localPort }
        val endpoint = "http://127.0.0.1:$port/a2a"
        val token = java.util.concurrent.atomic.AtomicReference("stream-fixture-token")
        val reads = java.util.concurrent.atomic.AtomicInteger()
        val task = A2ATask("working-fixture", A2ATaskStatus(A2ATaskState.WORKING))
        val handler = object : A2AInboundTaskHandler {
            override val persistentTasks = true
            override suspend fun sendMessage(request: A2ASendMessageRequest, access: A2AToolAccess) = error("unexpected send")
            override suspend fun cancelTask(taskId: String) = error("unexpected cancellation")
            override suspend fun getTask(taskId: String, historyLength: Int?): A2ATask {
                reads.incrementAndGet()
                return task
            }
        }
        val engine = A2AInboundEngine(port, token::get, handler)
        engine.start()
        try {
            A2AHttpClient(a2aPeerPolicyForManualEndpoint(endpoint)).use { client ->
                val received = mutableListOf<A2AStreamResponse>()
                val outcome = runCatching {
                    kotlinx.coroutines.withTimeout(5_000) {
                        client.subscribeToTask(endpoint, A2AGetTaskRequest(task.id), token.get()).collect { event ->
                            token.set("new-stream-fixture-token")
                            received += event
                        }
                    }
                }
                assertTrue(outcome.exceptionOrNull()?.message.orEmpty().contains("A2A credential revoked"))
                assertEquals(listOf(task.id), received.map { it.task?.id })
                assertEquals(1, reads.get())
            }
        } finally { engine.stop() }
    }
}
