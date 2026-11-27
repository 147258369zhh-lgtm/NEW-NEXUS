package io.github.mangi.nexo.agent.mcp

import java.io.IOException
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.net.Proxy
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Authenticator
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Challenge
import okhttp3.Dns
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response

internal fun interface McpOAuthTransport {
    suspend fun execute(request: Request): McpOAuthResponse
}

internal object McpOAuthProbe
internal object McpOAuthRegistrationRequest

internal class McpOAuthResponse(val status: Int, val body: String? = null, val challenges: List<Challenge> = emptyList())

/** Dedicated HTTPS client: never use MCP/browser cookies, proxy auth, interceptors or redirects. */
internal class McpOAuthHttpsTransport : McpOAuthTransport {
    override suspend fun execute(request: Request): McpOAuthResponse = suspendCancellableCoroutine { continuation ->
        request.url.requirePublicOAuthHost()
        val call = client.newCall(request.newBuilder().tag(AtomicBoolean::class.java, AtomicBoolean()).build())
        continuation.invokeOnCancellation { call.cancel() }
        try {
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    continuation.resumeWith(Result.failure(McpOAuthException(
                        if (e is UnsafeOAuthDestination) McpOAuthError.UNSAFE_DESTINATION else McpOAuthError.NETWORK,
                    )))
                }

                override fun onResponse(call: Call, response: Response) {
                    val result = try {
                        response.use {
                            when {
                                request.tag(McpOAuthProbe::class.java) != null -> McpOAuthResponse(it.code, challenges = it.challenges())
                                it.code == 200 || it.code == 400 || (it.code == 201 && request.tag(McpOAuthRegistrationRequest::class.java) != null) -> McpOAuthResponse(it.code, it.boundedJsonBody())
                                else -> McpOAuthResponse(it.code)
                            }
                        }.let { Result.success(it) }
                    } catch (_: Exception) {
                        Result.failure(McpOAuthException(McpOAuthError.NETWORK))
                    }
                    continuation.resumeWith(result)
                }
            })
        } catch (_: Exception) {
            continuation.resumeWith(Result.failure(McpOAuthException(McpOAuthError.NETWORK)))
        }
    }

    private fun Response.boundedJsonBody(): String? {
        val payload = body
        val source = payload.source()
        if (payload.contentLength() > MAX_RESPONSE_BYTES || source.request(MAX_RESPONSE_BYTES + 1)) {
            throw IOException("MCP OAuth response exceeds size limit")
        }
        return source.readUtf8()
    }

    private companion object {
        const val MAX_RESPONSE_BYTES = 128L * 1024
        val client = OkHttpClient.Builder()
            .followRedirects(false)
            .followSslRedirects(false)
            .retryOnConnectionFailure(false)
            .authenticator(Authenticator.NONE)
            .proxy(Proxy.NO_PROXY)
            .callTimeout(20, TimeUnit.SECONDS)
            .dns(Dns { host ->
                if (host.equals("localhost", true) || host.endsWith(".localhost", true)) throw UnsafeOAuthDestination()
                Dns.SYSTEM.lookup(host).also { if (it.isEmpty() || it.any { address -> !isPublicOAuthAddress(address) }) throw UnsafeOAuthDestination() }
            })
            .addNetworkInterceptor { chain ->
                // Prevent any HTTP follow-up from replaying an authorization code or rotating refresh token.
                val request = chain.request()
                val address = chain.connection()?.route()?.socketAddress?.address
                if (!request.url.isHttps || address == null || !isPublicOAuthAddress(address)) throw UnsafeOAuthDestination()
                if (request.tag(AtomicBoolean::class.java)?.compareAndSet(false, true) != true) throw IOException("MCP OAuth request repeated")
                chain.proceed(request)
            }
            .build()
    }
}

internal fun HttpUrl.requirePublicOAuthHost() {
    val hostname = host.trimEnd('.')
    oauthCheck(isHttps && hostname != "localhost" && !hostname.endsWith(".localhost"), McpOAuthError.UNSAFE_DESTINATION)
    // OkHttp bypasses custom DNS for literal addresses; reject them before connecting if nonpublic.
    if (':' in hostname || hostname.all { it in '0'..'9' || it == '.' }) {
        val literal = runCatching { InetAddress.getByName(hostname) }.getOrNull()
        oauthCheck(literal != null && isPublicOAuthAddress(literal), McpOAuthError.UNSAFE_DESTINATION)
    }
}

private class UnsafeOAuthDestination : UnknownHostException("MCP OAuth destination is not public")

/** Check resolved addresses, not a hostname string or a separate unpinned DNS lookup. */
internal fun isPublicOAuthAddress(address: InetAddress): Boolean {
    if (address.isAnyLocalAddress || address.isLoopbackAddress || address.isLinkLocalAddress ||
        address.isSiteLocalAddress || address.isMulticastAddress) return false
    val bytes = address.address.map { it.toInt() and 255 }
    val (a, b, c) = bytes
    return when (address) {
        is Inet4Address -> a in 1..223 && !(a == 100 && b in 64..127) &&
            !(a == 192 && b == 0 && c in listOf(0, 2)) && !(a == 192 && b == 88 && c == 99) &&
            !(a == 198 && (b in 18..19 || b == 51 && c == 100)) && !(a == 203 && b == 0 && c == 113)
        is Inet6Address -> a in 0x20..0x3f && !(a == 0x20 && b == 0x02) &&
            !(a == 0x20 && b == 0x01 && (c < 2 || c == 0x0d && bytes[3] == 0xb8))
        else -> false
    }
}
