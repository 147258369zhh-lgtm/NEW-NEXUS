package io.github.mangi.nexo.agent.mcp

import java.net.URI
import java.net.Socket
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class McpOAuthLoopbackTest {
    @Test fun refusesWrongHostAndPathBeforeAcceptingTheCurrentAttempt() = runBlocking {
        McpOAuthLoopback().use { listener ->
            val url = URI(listener.redirectUri)
            assertEquals("127.0.0.1", url.host)
            var submitted = emptyList<String>()
            val job = launch(Dispatchers.IO) {
                listener.await { uri ->
                    submitted = submitted + uri
                    uri.endsWith("state=right")
                }
            }
            try {
                fun request(host: String, path: String): String = Socket(url.host, url.port).use { socket ->
                    socket.soTimeout = 4_000
                    socket.getOutputStream().write("GET $path HTTP/1.1\r\nHost: $host\r\n\r\n".toByteArray())
                    socket.getInputStream().bufferedReader().readText()
                }
                assertTrue(request("example.org", "${url.path}?state=right").startsWith("HTTP/1.1 400"))
                assertTrue(request(url.authority, "/other?state=right").startsWith("HTTP/1.1 400"))
                assertTrue(request(url.authority, "${url.path}?state=wrong").startsWith("HTTP/1.1 400"))
                assertTrue(request(url.authority, "${url.path}?state=right").startsWith("HTTP/1.1 200"))
                job.join()
                assertEquals(listOf("${listener.redirectUri}?state=wrong", "${listener.redirectUri}?state=right"), submitted)
            } finally { listener.close() }
        }
    }
}
