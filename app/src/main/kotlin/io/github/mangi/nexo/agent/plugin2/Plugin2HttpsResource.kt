package io.github.mangi.nexo.agent.plugin2

import io.github.mangi.nexo.agent.runtime.RuntimeInvocationScope
import io.github.mangi.nexo.agent.web.WebHttpResponse
import io.github.mangi.nexo.agent.web.WebHttpTransport
import io.github.mangi.nexo.core.isPublicNetworkAddress
import io.github.mangi.nexo.data.repository.NexoArtifactMedia
import java.net.InetAddress
import java.net.Proxy
import java.net.UnknownHostException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import okhttp3.Dns
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient

internal data class Plugin2ResourceApprovalRequest(val id: String, val requesterId: String, val version: String, val url: String)

internal object Plugin2HttpsResource {
    private val permittedMimeTypes = setOf("image/png", "image/jpeg", "image/webp")
    private const val MAX_BYTES = 512 * 1024

    private val client by lazy {
        OkHttpClient.Builder()
            .proxy(Proxy.NO_PROXY)
            .dns(object : Dns {
                override fun lookup(hostname: String) = requirePublicAddresses(Dns.SYSTEM.lookup(hostname))
            })
            .build()
    }

    fun validate(raw: String): HttpUrl {
        val url = raw.takeIf { it.length <= 2048 && it.none { char -> char.isWhitespace() || char.isISOControl() || char == '\\' } }
            ?.toHttpUrlOrNull()
        if (url == null || !url.isHttps || url.port != 443 || url.username.isNotEmpty() ||
            url.password.isNotEmpty() || url.encodedFragment != null || url.encodedQuery != null ||
            url.host.endsWith('.') || url.host == "localhost" || url.host.endsWith(".localhost") ||
            ':' in url.host || url.host.all { it.isDigit() || it == '.' }) {
            throw Plugin2InvocationDenied("资源地址必须是无凭据的 HTTPS 域名地址", "PLUGIN2_RESOURCE_URL_DENIED")
        }
        return url
    }

    internal fun requirePublicAddresses(addresses: List<InetAddress>): List<InetAddress> {
        if (addresses.isEmpty() || addresses.any { !isPublicNetworkAddress(it) }) {
            throw UnknownHostException("Plugin resource must resolve to public addresses")
        }
        return addresses
    }

    suspend fun get(url: HttpUrl): WebHttpResponse =
        runInterruptible(Dispatchers.IO + RuntimeInvocationScope.coroutineContext()) {
            WebHttpTransport(client).use {
                it.request(
                    rawUrl = url.toString(),
                    headers = mapOf("Accept" to "image/png,image/jpeg,image/webp"),
                    maxBytes = MAX_BYTES,
                    followRedirects = false,
                )
            }
        }

    fun checkedMimeType(response: WebHttpResponse): String {
        if (response.status in 300..399) {
            throw Plugin2InvocationDenied("资源重定向超出本次授权", "PLUGIN2_RESOURCE_REDIRECT_DENIED")
        }
        if (response.status != 200) {
            throw Plugin2InvocationDenied("资源服务器返回 HTTP ${response.status}", "PLUGIN2_RESOURCE_HTTP_ERROR")
        }
        if (response.truncated || response.bytes.size > MAX_BYTES) {
            throw Plugin2InvocationDenied("资源超过 512 KiB", "PLUGIN2_RESOURCE_TOO_LARGE")
        }
        val type = response.contentType?.substringBefore(';')?.trim()?.lowercase()
        val header = response.bytes.copyOf(minOf(response.bytes.size, 12))
        if (type !in permittedMimeTypes || type != NexoArtifactMedia.detectedMimeType(null, "", header = header)) {
            throw Plugin2InvocationDenied("资源必须是 PNG、JPEG 或 WebP 图片", "PLUGIN2_RESOURCE_TYPE_DENIED")
        }
        return requireNotNull(type)
    }
}
