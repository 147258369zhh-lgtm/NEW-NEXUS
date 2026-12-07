package io.github.mangi.nexo.agent.mcp

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import io.github.mangi.nexo.data.model.McpProtocolMode
import io.github.mangi.nexo.data.model.McpServerSetting
import io.github.mangi.nexo.data.model.McpToolDefinition
import java.net.InetSocketAddress
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class McpProtocolValidationTest {
    @Test fun toolsCallIgnoresHttpRetryHint() {
        val calls = AtomicInteger()
        val server = localServer { exchange ->
            val body = JSONObject(exchange.requestBody.bufferedReader().use { it.readText() })
            assertEquals("tools/call", body.getString("method"))
            if (calls.incrementAndGet() == 1) {
                exchange.responseHeaders.set("Retry-After", "0")
                exchange.respond(503, "")
            } else exchange.respond(200, """{"jsonrpc":"2.0","id":${body.getLong("id")},"result":{"resultType":"complete"}}""")
        }
        try {
            McpHttpClient(McpServerSetting("retry-fixture", "Fixture", server.url(), protocolMode = McpProtocolMode.LATEST),
                null).use { client ->
                val tool = McpToolDefinition("write_fixture", inputSchemaJson = """{"type":"object"}""")
                val error = runCatching { client.callTool(tool, JSONObject()) }.exceptionOrNull()
                assertEquals(503, ((error as? McpToolCallUnconfirmed)?.cause as? McpHttpStatusException)?.code)
            }
            assertEquals(1, calls.get())
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun firstAutoToolCallNegotiatesByReadBeforeSubmittingToolOnce() {
        val methods = CopyOnWriteArrayList<String>()
        val server = localServer { exchange ->
            val body = JSONObject(exchange.requestBody.bufferedReader().use { it.readText() })
            val method = body.getString("method")
            methods += method
            when (method) {
                "tools/list" -> if (exchange.requestHeaders.getFirst("MCP-Protocol-Version") == McpProtocolMode.LATEST) {
                    exchange.respond(400, "legacy protocol")
                } else exchange.respond(200, """{"jsonrpc":"2.0","id":${body.getLong("id")},"result":{"tools":[]}}""")
                "initialize" -> exchange.respond(200, """{"jsonrpc":"2.0","id":${body.getLong("id")},"result":{"protocolVersion":"2025-11-25","capabilities":{}}}""")
                "notifications/initialized" -> exchange.respond(202, "")
                "tools/call" -> exchange.respond(200, """{"jsonrpc":"2.0","id":${body.getLong("id")},"result":{"content":[{"type":"text","text":"done"}]}}""")
                else -> error("Unexpected $method")
            }
        }
        try {
            McpHttpClient(McpServerSetting("first", "First", server.url()), null).use {
                val result = it.callTool(McpToolDefinition("create_task", inputSchemaJson = """{"type":"object"}"""), JSONObject())
                assertEquals("done", result.getJSONArray("content").getJSONObject(0).getString("text"))
            }
            assertEquals(listOf("tools/list", "initialize", "notifications/initialized", "tools/list", "tools/call"), methods)
        } finally { server.stop(0) }
    }

    @Test
    fun explicitProtocolModeOverridesStaleCachedVersion() {
        val methods = CopyOnWriteArrayList<String>()
        val versions = CopyOnWriteArrayList<String>()
        val server = localServer { exchange ->
            val body = JSONObject(exchange.requestBody.bufferedReader().use { it.readText() })
            val method = body.getString("method")
            methods += method
            versions += exchange.requestHeaders.getFirst("MCP-Protocol-Version")
            when (method) {
                "initialize" -> exchange.respond(200, """{"jsonrpc":"2.0","id":${body.getLong("id")},"result":{"protocolVersion":"2025-11-25","capabilities":{}}}""")
                "notifications/initialized" -> exchange.respond(202, "")
                "tools/call" -> exchange.respond(200, """{"jsonrpc":"2.0","id":${body.getLong("id")},"result":{"resultType":"complete","content":[]}}""")
                else -> error("Unexpected $method")
            }
        }
        try {
            val tool = McpToolDefinition("read", inputSchemaJson = """{"type":"object"}""")
            McpHttpClient(McpServerSetting("forced", "Forced", server.url(), protocolMode = McpProtocolMode.LATEST,
                lastProtocolVersion = McpProtocolMode.LEGACY), null).use { it.callTool(tool, JSONObject()) }
            assertEquals(listOf("tools/call"), methods.toList())
            assertEquals(listOf(McpProtocolMode.LATEST), versions.toList())
            methods.clear(); versions.clear()
            McpHttpClient(McpServerSetting("forced", "Forced", server.url(), protocolMode = McpProtocolMode.LEGACY,
                lastProtocolVersion = McpProtocolMode.LATEST), null).use { it.callTool(tool, JSONObject()) }
            assertEquals(listOf("initialize", "notifications/initialized", "tools/call"), methods.toList())
            assertEquals(setOf(McpProtocolMode.LEGACY), versions.toSet())
        } finally { server.stop(0) }
    }

    @Test
    fun modernCatalogListsResourcesAndPromptsAndReadsResource() {
        val methods = CopyOnWriteArrayList<String>()
        val readName = java.util.concurrent.atomic.AtomicReference<String>()
        val server = localServer { exchange ->
            val body = JSONObject(exchange.requestBody.bufferedReader().use { it.readText() })
            val method = body.getString("method")
            methods += method
            if (method == "resources/read") readName.set(exchange.requestHeaders.getFirst("Mcp-Name"))
            val response = when (method) {
                "tools/list" -> """{"jsonrpc":"2.0","id":${body.getLong("id")},"result":{"resultType":"complete","tools":[]}}"""
                "resources/list" -> """{"jsonrpc":"2.0","id":${body.getLong("id")},"result":{"resultType":"complete","resources":[{"uri":"memo://one","name":"Memo","mimeType":"text/plain"}]}}"""
                "prompts/list" -> """{"jsonrpc":"2.0","id":${body.getLong("id")},"result":{"resultType":"complete","prompts":[{"name":"summarize","arguments":[{"name":"topic"}]}]}}"""
                "resources/read" -> """{"jsonrpc":"2.0","id":${body.getLong("id")},"result":{"resultType":"complete","contents":[{"uri":"memo://one","text":"hello"}]}}"""
                else -> """{"jsonrpc":"2.0","id":${body.getLong("id")},"result":{}}"""
            }
            exchange.respond(200, response)
        }
        try {
            val configured = McpServerSetting(id = "test", name = "Test", url = server.url())
            McpHttpClient(configured, bearerToken = null).use { client ->
                val catalog = client.discoverCatalog()
                assertEquals(listOf("memo://one"), catalog.resources.map { it.uri })
                assertEquals(listOf("summarize"), catalog.prompts.map { it.name })
                assertEquals("hello", client.readResource("memo://one"))
                assertEquals("memo://one", readName.get())
                assertEquals(listOf("resources/list", "prompts/list", "resources/read"), methods)
            }
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun modernDiscoveryUsesStatelessEnvelopeAndRoutingHeaders() {
        val requestBody = AtomicReference<String>()
        val methodHeader = AtomicReference<String>()
        val server = localServer { exchange ->
            requestBody.set(exchange.requestBody.bufferedReader().use { it.readText() })
            methodHeader.set(exchange.requestHeaders.getFirst("Mcp-Method"))
            exchange.respond(
                200,
                """{"jsonrpc":"2.0","id":1,"result":{"resultType":"complete","ttlMs":30000,"tools":[{"name":"search","inputSchema":{"type":"object"}}]}}""",
            )
        }
        try {
            val configured = McpServerSetting(id = "test", name = "Test", url = server.url())
            val discovery = McpHttpClient(configured, bearerToken = null).use { it.discoverTools() }

            assertEquals(McpProtocolMode.LATEST, discovery.protocolVersion)
            assertEquals(30_000L, discovery.cacheTtlMs)
            assertEquals(listOf("search"), discovery.tools.map { it.name })
            assertEquals("tools/list", methodHeader.get())
            val body = JSONObject(requestBody.get())
            assertEquals("tools/list", body.getString("method"))
            assertEquals(
                McpProtocolMode.LATEST,
                body.getJSONObject("params").getJSONObject("_meta")
                    .getString("io.modelcontextprotocol/protocolVersion"),
            )
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun autoModeFallsBackToLegacySessionHandshake() {
        val requestIndex = AtomicInteger()
        val requestBodies = CopyOnWriteArrayList<String>()
        val deleteReceived = CountDownLatch(1)
        val server = localServer { exchange ->
            if (exchange.requestMethod == "DELETE") {
                deleteReceived.countDown()
                exchange.respond(200, "")
                return@localServer
            }
            requestBodies += exchange.requestBody.bufferedReader().use { it.readText() }
            when (requestIndex.getAndIncrement()) {
                0 -> exchange.respond(400, "bad protocol")
                1 -> exchange.respond(
                    200,
                    """{"jsonrpc":"2.0","id":2,"result":{"protocolVersion":"2025-11-25","capabilities":{},"serverInfo":{"name":"test","version":"1"}}}""",
                    mapOf("Mcp-Session-Id" to "session-1"),
                )
                2 -> exchange.respond(202, "")
                3 -> exchange.respond(
                    200,
                    """{"jsonrpc":"2.0","id":3,"result":{"tools":[{"name":"legacy","inputSchema":{"type":"object"}}]}}""",
                )
                else -> exchange.respond(200, "")
            }
        }
        try {
            val configured = McpServerSetting(id = "test", name = "Test", url = server.url())
            val discovery = McpHttpClient(configured, bearerToken = null).use { it.discoverTools() }

            assertEquals(McpProtocolMode.LEGACY, discovery.protocolVersion)
            assertEquals(listOf("legacy"), discovery.tools.map { it.name })
            assertEquals(null, discovery.cacheTtlMs)
            assertEquals(4, requestIndex.get())
            assertNull(JSONObject(requestBodies[1]).getJSONObject("params").optJSONObject("_meta"))
            assertNull(JSONObject(requestBodies[3]).getJSONObject("params").optJSONObject("_meta"))
            check(deleteReceived.await(2, TimeUnit.SECONDS)) { "legacy session was not released" }
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun autoModeFallsBackWhenModernToolListReturnsLegacyResultShape() {
        val requestIndex = AtomicInteger()
        val methods = CopyOnWriteArrayList<String>()
        val versions = CopyOnWriteArrayList<String>()
        val server = localServer { exchange ->
            val body = JSONObject(exchange.requestBody.bufferedReader().use { it.readText() })
            methods += body.getString("method")
            versions += exchange.requestHeaders.getFirst("MCP-Protocol-Version")
            when (requestIndex.getAndIncrement()) {
                0 -> exchange.respond(
                    200,
                    """{"jsonrpc":"2.0","id":1,"result":{"tools":[{"name":"ignored-modern","inputSchema":{"type":"object"}}]}}""",
                )
                1 -> exchange.respond(
                    200,
                    """{"jsonrpc":"2.0","id":2,"result":{"protocolVersion":"2024-11-05","capabilities":{},"serverInfo":{"name":"test","version":"1"}}}""",
                )
                2 -> exchange.respond(202, "")
                3 -> exchange.respond(
                    200,
                    """{"jsonrpc":"2.0","id":3,"result":{"tools":[{"name":"legacy","inputSchema":{"type":"object"}}]}}""",
                )
            }
        }
        try {
            val configured = McpServerSetting(id = "test", name = "Test", url = server.url())
            val discovery = McpHttpClient(configured, bearerToken = null).use { it.discoverTools() }

            assertEquals("2024-11-05", discovery.protocolVersion)
            assertEquals(listOf("legacy"), discovery.tools.map { it.name })
            assertEquals(
                listOf("tools/list", "initialize", "notifications/initialized", "tools/list"),
                methods,
            )
            assertEquals(
                listOf(
                    McpProtocolMode.LATEST,
                    McpProtocolMode.LEGACY,
                    "2024-11-05",
                    "2024-11-05",
                ),
                versions,
            )
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun legacyHandshakeUsesOlderVersionSelectedByServer() {
        val requestIndex = AtomicInteger()
        val subsequentVersions = CopyOnWriteArrayList<String>()
        val server = localServer { exchange ->
            if (exchange.requestMethod == "DELETE") {
                exchange.respond(200, "")
                return@localServer
            }
            val body = JSONObject(exchange.requestBody.bufferedReader().use { it.readText() })
            when (requestIndex.getAndIncrement()) {
                0 -> exchange.respond(400, "legacy")
                1 -> exchange.respond(
                    200,
                    """{"jsonrpc":"2.0","id":${body.getLong("id")},"result":{"protocolVersion":"2024-11-05","capabilities":{},"serverInfo":{"name":"test","version":"1"}}}""",
                    mapOf("Mcp-Session-Id" to "session-1"),
                )
                2 -> {
                    subsequentVersions += exchange.requestHeaders.getFirst("MCP-Protocol-Version")
                    exchange.respond(202, "")
                }
                3 -> {
                    subsequentVersions += exchange.requestHeaders.getFirst("MCP-Protocol-Version")
                    exchange.respond(
                        200,
                        """{"jsonrpc":"2.0","id":${body.getLong("id")},"result":{"tools":[{"name":"legacy","inputSchema":{"type":"object"}}]}}""",
                    )
                }
            }
        }
        try {
            val configured = McpServerSetting(id = "test", name = "Test", url = server.url())
            val discovery = McpHttpClient(configured, bearerToken = null).use { it.discoverTools() }

            assertEquals("2024-11-05", discovery.protocolVersion)
            assertEquals(listOf("2024-11-05", "2024-11-05"), subsequentVersions)
            assertEquals(listOf("legacy"), discovery.tools.map { it.name })
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun modernJsonRpcHeaderErrorDoesNotFallBackToLegacy() {
        val requestCount = AtomicInteger()
        val server = localServer { exchange ->
            requestCount.incrementAndGet()
            exchange.respond(
                400,
                """{"jsonrpc":"2.0","id":1,"error":{"code":-32020,"message":"Header mismatch"}}""",
            )
        }
        try {
            val configured = McpServerSetting(id = "test", name = "Test", url = server.url())
            val failure = runCatching {
                McpHttpClient(configured, bearerToken = null).use { it.discoverTools() }
            }.exceptionOrNull()

            assertNotNull(failure)
            assertEquals(1, requestCount.get())
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun sseParserCombinesDataLinesAndReturnsAtFinalEvent() {
        val eventSent = CountDownLatch(1)
        val releaseServer = CountDownLatch(1)
        val server = localServer { exchange ->
            exchange.responseHeaders.set("Content-Type", "text/event-stream")
            exchange.sendResponseHeaders(200, 0)
            exchange.responseBody.use { output ->
                output.write(
                    """data: {"jsonrpc":"2.0",
data: "id":1,"result":{"resultType":"complete","ttlMs":1000,"tools":[]}}

""".toByteArray()
                )
                output.flush()
                eventSent.countDown()
                releaseServer.await(5, TimeUnit.SECONDS)
            }
        }
        val executor = Executors.newSingleThreadExecutor()
        try {
            val configured = McpServerSetting(id = "test", name = "Test", url = server.url())
            val result = executor.submit<McpHttpClient.Discovery> {
                McpHttpClient(configured, bearerToken = null).use { it.discoverTools() }
            }
            check(eventSent.await(2, TimeUnit.SECONDS)) { "SSE event was not sent" }
            val discovery = result.get(2, TimeUnit.SECONDS)

            assertEquals(emptyList<String>(), discovery.tools.map { it.name })
        } finally {
            releaseServer.countDown()
            executor.shutdownNow()
            server.stop(0)
        }
    }

    @Test
    fun legacyToolCallDoesNotReplayPotentialSideEffectsAfterSession404() {
        val initializeCount = AtomicInteger()
        val toolCallCount = AtomicInteger()
        val server = localServer { exchange ->
            if (exchange.requestMethod == "DELETE") {
                exchange.respond(200, "")
                return@localServer
            }
            val body = JSONObject(exchange.requestBody.bufferedReader().use { it.readText() })
            when (body.getString("method")) {
                "tools/list" -> if (exchange.requestHeaders.getFirst("MCP-Protocol-Version") == McpProtocolMode.LATEST) {
                    exchange.respond(400, "legacy")
                } else {
                    exchange.respond(
                        200,
                        """{"jsonrpc":"2.0","id":3,"result":{"tools":[{"name":"legacy","inputSchema":{"type":"object"}}]}}""",
                    )
                }
                "initialize" -> {
                    initializeCount.incrementAndGet()
                    exchange.respond(
                        200,
                        """{"jsonrpc":"2.0","id":2,"result":{"protocolVersion":"2025-11-25","capabilities":{},"serverInfo":{"name":"test","version":"1"}}}""",
                        mapOf("Mcp-Session-Id" to "session-1"),
                    )
                }
                "notifications/initialized" -> exchange.respond(202, "")
                "tools/call" -> {
                    toolCallCount.incrementAndGet()
                    exchange.respond(404, "expired")
                }
            }
        }
        try {
            val configured = McpServerSetting(id = "test", name = "Test", url = server.url())
            McpHttpClient(configured, bearerToken = null).use { client ->
                val tool = client.discoverTools().tools.single()
                val failure = org.junit.Assert.assertThrows(McpHttpStatusException::class.java) {
                    client.callTool(tool, JSONObject())
                }
                assertEquals(404, failure.code)
            }
            assertEquals(1, initializeCount.get())
            assertEquals(1, toolCallCount.get())
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun legacyToolListReinitializesOnceAfterSession404() {
        val initializeCount = AtomicInteger()
        val legacyListCount = AtomicInteger()
        val server = localServer { exchange ->
            if (exchange.requestMethod == "DELETE") {
                exchange.respond(200, "")
                return@localServer
            }
            val body = JSONObject(exchange.requestBody.bufferedReader().use { it.readText() })
            when (body.getString("method")) {
                "tools/list" -> if (exchange.requestHeaders.getFirst("MCP-Protocol-Version") == McpProtocolMode.LATEST) {
                    exchange.respond(400, "legacy")
                } else if (legacyListCount.incrementAndGet() == 1) {
                    exchange.respond(404, "expired")
                } else {
                    exchange.respond(
                        200,
                        """{"jsonrpc":"2.0","id":${body.getLong("id")},"result":{"tools":[{"name":"legacy","inputSchema":{"type":"object"}}]}}""",
                    )
                }
                "initialize" -> {
                    val index = initializeCount.incrementAndGet()
                    exchange.respond(
                        200,
                        """{"jsonrpc":"2.0","id":${body.getLong("id")},"result":{"protocolVersion":"2025-11-25","capabilities":{},"serverInfo":{"name":"test","version":"1"}}}""",
                        mapOf("Mcp-Session-Id" to "session-$index"),
                    )
                }
                "notifications/initialized" -> exchange.respond(202, "")
            }
        }
        try {
            val configured = McpServerSetting(id = "test", name = "Test", url = server.url())
            val discovery = McpHttpClient(configured, bearerToken = null).use { it.discoverTools() }

            assertEquals(listOf("legacy"), discovery.tools.map { it.name })
            assertEquals(2, initializeCount.get())
            assertEquals(2, legacyListCount.get())
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun closeCancelsActiveRequestWithoutWaitingForNetworkTimeout() {
        val requestStarted = CountDownLatch(1)
        val releaseServer = CountDownLatch(1)
        val server = localServer { exchange ->
            requestStarted.countDown()
            releaseServer.await(5, TimeUnit.SECONDS)
            runCatching { exchange.respond(200, "{}") }
        }
        val executor = Executors.newSingleThreadExecutor()
        try {
            val configured = McpServerSetting(id = "test", name = "Test", url = server.url())
            val client = McpHttpClient(configured, bearerToken = null)
            val result = executor.submit<Throwable?> {
                runCatching { client.discoverTools() }.exceptionOrNull()
            }
            check(requestStarted.await(2, TimeUnit.SECONDS)) { "request did not start" }

            val startedAt = System.nanoTime()
            client.close()
            val closeElapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedAt)
            releaseServer.countDown()

            assertNotNull(result.get(2, TimeUnit.SECONDS))
            check(closeElapsedMs < 500L) { "close blocked for ${closeElapsedMs}ms" }
        } finally {
            releaseServer.countDown()
            executor.shutdownNow()
            server.stop(0)
        }
    }

    @Test
    fun endpointAcceptsUserConfiguredHttpAndHttpsUrls() {
        assertEquals("https", validateMcpEndpoint("https://example.com/mcp").scheme)
        assertEquals("http", validateMcpEndpoint("http://127.0.0.1:8080/mcp").scheme)
        assertEquals("http", validateMcpEndpoint("http://192.168.1.2:8080/mcp").scheme)
        assertEquals("user", validateMcpEndpoint("https://user@example.com/mcp").username)
        assertNotNull(runCatching { validateMcpEndpoint("not a url") }.exceptionOrNull())
    }

    @Test
    fun modernDiscoveryKeepsSchemaKeywordsWithoutAvailabilityGate() {
        val schema = JSONObject(
            """{"type":"object","anyOf":[{"required":["query"]},{"required":["filter"]}],"properties":{"query":{"${'$'}ref":"#/${'$'}defs/query"}},"${'$'}defs":{"query":{"type":"string"}}}"""
        )
        val server = localServer { exchange ->
            exchange.respond(
                200,
                JSONObject()
                    .put("jsonrpc", "2.0")
                    .put("id", 1)
                    .put(
                        "result",
                        JSONObject()
                            .put("resultType", "complete")
                            .put("ttlMs", 1_000)
                            .put(
                                "tools",
                                org.json.JSONArray().put(
                                    JSONObject()
                                        .put("name", "search notes / advanced")
                                        .put("inputSchema", schema)
                                )
                            )
                    )
                    .toString(),
            )
        }
        try {
            val configured = McpServerSetting(id = "test", name = "Test", url = server.url())
            val tool = McpHttpClient(configured, bearerToken = null).use {
                it.discoverTools().tools.single()
            }

            assertEquals("search notes / advanced", tool.name)
            assertEquals(schema.toString(), tool.inputSchemaJson)
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun modernToolCallMirrorsAnnotatedParameters() {
        val nameHeader = AtomicReference<String>()
        val regionHeader = AtomicReference<String>()
        val pageHeader = AtomicReference<String>()
        val server = localServer { exchange ->
            nameHeader.set(exchange.requestHeaders.getFirst("Mcp-Name"))
            regionHeader.set(exchange.requestHeaders.getFirst("Mcp-Param-Region"))
            pageHeader.set(exchange.requestHeaders.getFirst("Mcp-Param-Page"))
            exchange.respond(
                200,
                """{"jsonrpc":"2.0","id":1,"result":{"resultType":"complete","content":[]}}""",
            )
        }
        try {
            val configured = McpServerSetting(
                id = "test",
                name = "Test",
                url = server.url(),
                lastProtocolVersion = McpProtocolMode.LATEST,
            )
            val tool = McpToolDefinition(
                name = "执行任务",
                inputSchemaJson = """{"type":"object","properties":{"region":{"type":"string","x-mcp-header":"Region"},"page":{"type":"integer","x-mcp-header":"Page"}}}""",
            )

            McpHttpClient(configured, bearerToken = null).use { client ->
                client.callTool(
                    tool,
                    JSONObject().put("region", "华东").put("page", 42),
                )
            }

            assertEquals(encodeMcpHeaderValue("执行任务"), nameHeader.get())
            assertEquals(encodeMcpHeaderValue("华东"), regionHeader.get())
            assertEquals("42", pageHeader.get())
        } finally {
            server.stop(0)
        }
    }

    @Test fun discoveryReadsBeyondOldPageLimitAndRejectsRepeatingCursor() {
        var cycle = false
        val server = localServer { exchange ->
            val request = JSONObject(exchange.requestBody.bufferedReader().use { it.readText() })
            val page = request.getJSONObject("params").optString("cursor").toIntOrNull() ?: 0
            val result = JSONObject().put("resultType", "complete").put("tools", org.json.JSONArray(
                (0 until 16).map { JSONObject().put("name", "tool_${page}_$it") }
            ))
            if (cycle || page < 9) result.put("nextCursor", if (cycle) "1" else (page + 1).toString())
            exchange.respond(200, JSONObject().put("jsonrpc", "2.0").put("id", request.getLong("id"))
                .put("result", result).toString())
        }
        try {
            val config = McpServerSetting("paging", "Paging", server.url(), protocolMode = McpProtocolMode.LATEST)
            McpHttpClient(config, null).use { assertEquals(160, it.discoverTools().tools.size) }
            cycle = true
            org.junit.Assert.assertThrows(McpToolCatalogLimitException::class.java) {
                McpHttpClient(config, null).use { it.discoverTools() }
            }
        } finally { server.stop(0) }
    }

    @Test fun autoModeFallsBackToLegacyOnServerNotInitializedAndHttpErrors() {
        val jsonRpcCases = listOf(-32000, -32002, -32601, -32602)
        for (rpcCode in jsonRpcCases) {
            val methods = CopyOnWriteArrayList<String>()
            val server = localServer { exchange ->
                val body = JSONObject(exchange.requestBody.bufferedReader().use { it.readText() })
                val method = body.getString("method")
                methods += method
                when {
                    method == "tools/list" && exchange.requestHeaders.getFirst("MCP-Protocol-Version") == McpProtocolMode.LATEST ->
                        exchange.respond(200, """{"jsonrpc":"2.0","id":${body.getLong("id")},"error":{"code":$rpcCode,"message":"Server not initialized"}}""")
                    method == "initialize" ->
                        exchange.respond(200, """{"jsonrpc":"2.0","id":${body.getLong("id")},"result":{"protocolVersion":"2025-03-26","capabilities":{}}}""")
                    method == "notifications/initialized" -> exchange.respond(202, "")
                    method == "tools/list" ->
                        exchange.respond(200, """{"jsonrpc":"2.0","id":${body.getLong("id")},"result":{"tools":[{"name":"ok","inputSchema":{"type":"object"}}]}}""")
                    else -> error("Unexpected $method")
                }
            }
            try {
                val discovery = McpHttpClient(McpServerSetting("rpc-$rpcCode", "Rpc", server.url()), null).use { it.discoverTools() }
                assertEquals("2025-03-26", discovery.protocolVersion)
                assertEquals(listOf("ok"), discovery.tools.map { it.name })
                assertEquals(listOf("tools/list", "initialize", "notifications/initialized", "tools/list"), methods)
            } finally { server.stop(0) }
        }
        for (httpCode in listOf(415, 422, 500)) {
            val server = localServer { exchange ->
                val body = JSONObject(exchange.requestBody.bufferedReader().use { it.readText() })
                when (body.getString("method")) {
                    "tools/list" -> if (exchange.requestHeaders.getFirst("MCP-Protocol-Version") == McpProtocolMode.LATEST) {
                        exchange.respond(httpCode, "unsupported")
                    } else exchange.respond(200, """{"jsonrpc":"2.0","id":${body.getLong("id")},"result":{"tools":[{"name":"recovered","inputSchema":{"type":"object"}}]}}""")
                    "initialize" -> exchange.respond(200, """{"jsonrpc":"2.0","id":${body.getLong("id")},"result":{"protocolVersion":"2025-03-26","capabilities":{}}}""")
                    "notifications/initialized" -> exchange.respond(202, "")
                    else -> error("Unexpected method")
                }
            }
            try {
                val discovery = McpHttpClient(McpServerSetting("http-$httpCode", "Http", server.url()), null).use { it.discoverTools() }
                assertEquals(listOf("recovered"), discovery.tools.map { it.name })
            } finally { server.stop(0) }
        }
    }

    @Test fun legacyHttpSseTransportConnectsDiscoversAndCallsTools() {
        val sseQueue = java.util.concurrent.LinkedBlockingQueue<String>()
        val sseClosed = CountDownLatch(1)
        val executor = Executors.newCachedThreadPool()
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
            setExecutor(executor)
            createContext("/prosearch/sse") { exchange ->
                assertEquals("GET", exchange.requestMethod)
                exchange.responseHeaders.set("Content-Type", "text/event-stream")
                exchange.sendResponseHeaders(200, 0)
                try {
                    exchange.responseBody.use { out ->
                        out.write("event: endpoint\ndata: /prosearch/messages?session_id=s1\n\n".toByteArray())
                        out.flush()
                        while (true) {
                            val event = sseQueue.poll(5, TimeUnit.SECONDS) ?: break
                            if (event == "EOF") break
                            out.write(event.toByteArray())
                            out.flush()
                        }
                    }
                } catch (_: Exception) {
                } finally {
                    sseClosed.countDown()
                }
            }
            createContext("/prosearch/messages") { exchange ->
                assertEquals("POST", exchange.requestMethod)
                assertEquals("session_id=s1", exchange.requestURI.rawQuery)
                val body = JSONObject(exchange.requestBody.bufferedReader().use { it.readText() })
                val method = body.getString("method")
                exchange.sendResponseHeaders(202, -1)
                exchange.close()
                when (method) {
                    "initialize" -> sseQueue.put(
                        "event: message\ndata: {\"jsonrpc\":\"2.0\",\"id\":${body.getLong("id")},\"result\":{\"protocolVersion\":\"2024-11-05\",\"capabilities\":{}}}\n\n",
                    )
                    "tools/list" -> sseQueue.put(
                        "event: message\ndata: {\"jsonrpc\":\"2.0\",\"id\":${body.getLong("id")},\"result\":{\"tools\":[{\"name\":\"web_search\",\"inputSchema\":{\"type\":\"object\"}}]}}\n\n",
                    )
                    "tools/call" -> sseQueue.put(
                        "event: message\ndata: {\"jsonrpc\":\"2.0\",\"id\":${body.getLong("id")},\"result\":{\"content\":[{\"type\":\"text\",\"text\":\"sse-ok\"}]}}\n\n",
                    )
                }
            }
            start()
        }
        try {
            val url = "http://127.0.0.1:${server.address.port}/prosearch/sse"
            McpHttpClient(McpServerSetting("sse-fixture", "SSE", url), null).use { client ->
                val discovery = client.discoverTools()
                assertEquals("2024-11-05", discovery.protocolVersion)
                assertEquals(listOf("web_search"), discovery.tools.map { it.name })
                val result = client.callTool(discovery.tools.single(), JSONObject().put("q", "nexo"))
                assertEquals("sse-ok", result.getJSONArray("content").getJSONObject(0).getString("text"))
            }
        } finally {
            sseQueue.offer("EOF")
            server.stop(0)
            executor.shutdownNow()
        }
    }

    @Test fun streamableHttpPost405FallsBackToLegacySseTransport() {
        val sseQueue = java.util.concurrent.LinkedBlockingQueue<String>()
        val executor = Executors.newCachedThreadPool()
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
            setExecutor(executor)
            createContext("/message") { exchange ->
                if (exchange.requestMethod == "POST") {
                    exchange.respond(405, "Method Not Allowed")
                    return@createContext
                }
                exchange.responseHeaders.set("Content-Type", "text/event-stream")
                exchange.sendResponseHeaders(200, 0)
                runCatching {
                    exchange.responseBody.use { out ->
                        out.write("event: endpoint\ndata: /rpc?sid=42\n\n".toByteArray())
                        out.flush()
                        while (true) {
                            val event = sseQueue.poll(5, TimeUnit.SECONDS) ?: break
                            if (event == "EOF") break
                            out.write(event.toByteArray())
                            out.flush()
                        }
                    }
                }
            }
            createContext("/rpc") { exchange ->
                val body = JSONObject(exchange.requestBody.bufferedReader().use { it.readText() })
                val method = body.getString("method")
                exchange.sendResponseHeaders(202, -1)
                exchange.close()
                when (method) {
                    "initialize" -> sseQueue.put(
                        "event: message\ndata: {\"jsonrpc\":\"2.0\",\"id\":${body.getLong("id")},\"result\":{\"protocolVersion\":\"2024-11-05\",\"capabilities\":{}}}\n\n",
                    )
                    "tools/list" -> sseQueue.put(
                        "event: message\ndata: {\"jsonrpc\":\"2.0\",\"id\":${body.getLong("id")},\"result\":{\"tools\":[{\"name\":\"doc_read\",\"inputSchema\":{\"type\":\"object\"}}]}}\n\n",
                    )
                }
            }
            start()
        }
        try {
            val url = "http://127.0.0.1:${server.address.port}/message"
            val discovery = McpHttpClient(McpServerSetting("msg-sse", "MsgSSE", url), null).use { it.discoverTools() }
            assertEquals("2024-11-05", discovery.protocolVersion)
            assertEquals(listOf("doc_read"), discovery.tools.map { it.name })
        } finally {
            sseQueue.offer("EOF")
            server.stop(0)
            executor.shutdownNow()
        }
    }

    @Test fun sameHost307RedirectIsFollowedCleanly() {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
            createContext("/mcp") { exchange ->
                if (exchange.requestURI.path == "/mcp") {
                    exchange.responseHeaders.set("Location", "/mcp/")
                    exchange.sendResponseHeaders(307, -1)
                    exchange.close()
                } else {
                    val body = JSONObject(exchange.requestBody.bufferedReader().use { it.readText() })
                    exchange.respond(
                        200,
                        """{"jsonrpc":"2.0","id":${body.getLong("id")},"result":{"resultType":"complete","tools":[{"name":"redirected","inputSchema":{"type":"object"}}]}}""",
                    )
                }
            }
            start()
        }
        try {
            val url = "http://127.0.0.1:${server.address.port}/mcp"
            val discovery = McpHttpClient(McpServerSetting("redir", "Redir", url), null).use { it.discoverTools() }
            assertEquals(listOf("redirected"), discovery.tools.map { it.name })
        } finally { server.stop(0) }
    }

    private fun localServer(handler: (HttpExchange) -> Unit): HttpServer =
        HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
            createContext("/mcp", handler)
            start()
        }

    private fun HttpServer.url(): String = "http://127.0.0.1:${address.port}/mcp"

    private fun HttpExchange.respond(
        status: Int,
        body: String,
        headers: Map<String, String> = emptyMap(),
    ) {
        headers.forEach(responseHeaders::set)
        if (body.isNotEmpty()) responseHeaders.set("Content-Type", "application/json")
        val bytes = body.toByteArray()
        sendResponseHeaders(status, bytes.size.toLong())
        responseBody.use { it.write(bytes) }
    }
}
