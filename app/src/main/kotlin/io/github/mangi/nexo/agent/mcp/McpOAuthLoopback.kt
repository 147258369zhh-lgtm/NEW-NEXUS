package io.github.mangi.nexo.agent.mcp

import java.io.InputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.SocketTimeoutException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/** Per-attempt RFC 8252 listener; never exposed through a device or LAN address. */
internal class McpOAuthLoopback : AutoCloseable {
    private val socket = ServerSocket(0, 4, InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1)))
    private val authority = "127.0.0.1:${socket.localPort}"
    private val path = "/oauth/mcp/${oauthBase64(java.security.SecureRandom().generateSeed(16))}"
    val redirectUri = "http://$authority$path"

    suspend fun await(accept: suspend (String) -> Boolean) {
        val context = currentCoroutineContext()
        while (!socket.isClosed) {
            context.ensureActive()
            val peer = try { socket.accept() } catch (e: java.net.SocketException) {
                if (socket.isClosed) return else throw e
            }
            peer.use {
                it.soTimeout = 2_000
                val target = try { readTarget(it.getInputStream()) } catch (_: SocketTimeoutException) { null }
                    catch (_: java.io.IOException) { null }
                val valid = target != null && accept("http://$authority$target")
                val body = if (valid) "Return to Nexo to check authorization." else "Invalid callback."
                runCatching {
                    val status = if (valid) "200 OK" else "400 Bad Request"
                    it.getOutputStream().apply {
                        write(("HTTP/1.1 $status\r\nContent-Type: text/plain; charset=utf-8\r\n" +
                            "Cache-Control: no-store\r\nReferrer-Policy: no-referrer\r\nConnection: close\r\n" +
                            "Content-Length: ${body.length}\r\n\r\n$body").toByteArray(Charsets.US_ASCII))
                        flush()
                    }
                }
                if (valid) return
            }
        }
    }

    private fun readTarget(input: InputStream): String? {
        val reader = input.buffered()
        val deadline = System.nanoTime() + 2_000_000_000L
        fun line(max: Int): String? {
            val text = StringBuilder()
            while (text.length <= max && System.nanoTime() < deadline) {
                when (val byte = reader.read()) {
                    -1 -> return null
                    10 -> return text.toString().removeSuffix("\r")
                    13 -> text.append('\r')
                    in 32..126 -> text.append(byte.toChar())
                    else -> return null
                }
            }
            return null
        }
        val parts = line(14_000)?.split(' ') ?: return null
        if (parts.size != 3 || parts[0] != "GET" || parts[2] !in setOf("HTTP/1.0", "HTTP/1.1") ||
            parts[1].substringBefore('?') != path || '#' in parts[1]) return null
        var host: String? = null
        repeat(50) {
            val header = line(2048) ?: return null
            if (header.isEmpty()) return parts[1].takeIf { host == authority }
            val name = header.substringBefore(':')
            if (name.equals("Host", ignoreCase = true)) {
                if (host != null) return null
                host = header.substringAfter(':', "").trim()
            }
        }
        return null
    }

    override fun close() { socket.close() }
}
