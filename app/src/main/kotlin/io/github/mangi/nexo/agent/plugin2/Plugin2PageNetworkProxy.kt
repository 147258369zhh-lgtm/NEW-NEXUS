package io.github.mangi.nexo.agent.plugin2

import android.util.Base64
import android.webkit.WebResourceResponse
import io.github.mangi.nexo.agent.network.NexoNetworkProxyProvider
import io.github.mangi.nexo.agent.network.TailscaleTrafficScope
import io.github.mangi.nexo.agent.runtime.RuntimeInvocationScope
import io.github.mangi.nexo.agent.web.WebHttpResponse
import io.github.mangi.nexo.agent.web.WebHttpTransport
import io.github.zhh_lgtm.nexo.kernel.api.PluginRuntimeFence
import io.github.zhh_lgtm.nexo.kernel.api.PluginTrustTier
import java.io.ByteArrayInputStream
import java.net.Proxy
import java.net.URI
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.CookieJar
import okhttp3.Dns
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import org.json.JSONObject

internal data class BlockedExternalResourceNotice(
    val host: String,
    val reasonCode: String,
    val count: Int = 1,
)

internal sealed interface SubresourceProxyDecision {
    data class Allowed(val uri: URI) : SubresourceProxyDecision
    data class Blocked(
        val host: String,
        val reasonCode: String,
        val response: WebResourceResponse,
    ) : SubresourceProxyDecision
}

/**
 * Controlled allowed-domain HTTP/HTTPS proxy shared by:
 * 1. WebView `shouldInterceptRequest` (non-main-frame GET for map tiles, styles, images, APIs)
 * 2. `MiniAppCapabilityBroker` (`network.fetch` with `responseType: "base64"` + bounded 3-hop redirects)
 *
 * Always enforces [Plugin2RuntimeFenceEnforcer.enforceNetworkUrl], strict public-IP DNS SSRF checks,
 * zero cookies, bounded redirects with per-hop re-validation, and strict timeouts/byte limits.
 */
internal object Plugin2PageNetworkProxy {
    const val MAX_REDIRECT_HOPS: Int = 3
    private const val MAX_SUBRESOURCE_BYTES: Int = 2 * 1024 * 1024
    private const val MAX_NETWORK_FETCH_BYTES: Int = 1024 * 1024
    private val REDIRECT_STATUS = setOf(301, 302, 303, 307, 308)
    private val SENSITIVE_HEADERS = setOf("authorization", "proxy-authorization", "cookie", "x-api-key", "api-key")

    private val strictSubresourceClient: OkHttpClient by lazy {
        buildStrictClient(enforcePublicDns = true)
    }

    internal fun buildStrictClient(
        enforcePublicDns: Boolean,
        allowLoopbackDns: Boolean = false,
    ): OkHttpClient {
        val baseProxySelector = NexoNetworkProxyProvider.proxySelector(TailscaleTrafficScope.CONNECTORS)
        val effectiveProxySelector = if (allowLoopbackDns) {
            object : java.net.ProxySelector() {
                override fun select(uri: URI?): MutableList<Proxy> =
                    if (Plugin2RuntimeFenceEnforcer.isLoopbackHost(uri?.host)) {
                        mutableListOf(Proxy.NO_PROXY)
                    } else {
                        baseProxySelector.select(uri)
                    }

                override fun connectFailed(uri: URI?, sa: java.net.SocketAddress?, ioe: java.io.IOException?) {
                    baseProxySelector.connectFailed(uri, sa, ioe)
                }
            }
        } else {
            baseProxySelector
        }
        return OkHttpClient.Builder()
            .proxySelector(effectiveProxySelector)
            .cookieJar(CookieJar.NO_COOKIES)
            .followRedirects(false)
            .followSslRedirects(false)
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(12, TimeUnit.SECONDS)
            .callTimeout(15, TimeUnit.SECONDS)
            .apply {
                if (enforcePublicDns) {
                    dns(object : Dns {
                        override fun lookup(hostname: String) =
                            if (allowLoopbackDns && Plugin2RuntimeFenceEnforcer.isLoopbackHost(hostname)) {
                                Dns.SYSTEM.lookup(hostname)
                            } else if (NexoNetworkProxyProvider.shouldBypassLocalDns(hostname, TailscaleTrafficScope.CONNECTORS)) {
                                NexoNetworkProxyProvider.tailnetDeferredAddresses(hostname)
                            } else {
                                Plugin2HttpsResource.requirePublicAddresses(Dns.SYSTEM.lookup(hostname))
                            }
                    })
                }
            }
            .build()
    }

    fun evaluateSubresource(
        record: Plugin2Record?,
        permissions: MiniAppPermissionStore?,
        rawUrl: String,
        isForMainFrame: Boolean,
        method: String,
    ): SubresourceProxyDecision {
        val parsed = runCatching { URI(rawUrl.trim()) }.getOrNull()
        val host = parsed?.host?.lowercase(Locale.ROOT).orEmpty()
        if (isForMainFrame) {
            return blockedDecision(host, Plugin2PageAssetServer.RequestFailure.RESOURCE_NOT_ALLOWED.name)
        }
        if (!method.equals("GET", ignoreCase = true)) {
            return blockedDecision(host, Plugin2PageAssetServer.RequestFailure.METHOD_NOT_ALLOWED.name)
        }
        if (record == null || permissions == null || parsed == null || host.isBlank()) {
            return blockedDecision(host, Plugin2PageAssetServer.RequestFailure.RESOURCE_NOT_ALLOWED.name)
        }
        if (!parsed.scheme.equals("https", ignoreCase = true)) {
            return blockedDecision(host, "PLUGIN2_HTTPS_REQUIRED")
        }
        if (record.manifest.network.allowedDomains.isEmpty()) {
            return blockedDecision(host, "PLUGIN2_DOMAIN_NOT_DECLARED")
        }
        // WebView subresource proxying ALWAYS requires an explicit declared public domain match (SSRF-safe).
        val strictDomainFence = PluginRuntimeFence(
            trustTier = PluginTrustTier.THIRD_PARTY_IMPORTED,
            allowedDomains = record.manifest.network.allowedDomains.toSet(),
        )
        if (!strictDomainFence.isDomainAllowed(host)) {
            return blockedDecision(host, "PLUGIN2_DOMAIN_NOT_DECLARED")
        }
        val uri = try {
            Plugin2RuntimeFenceEnforcer.enforceNetworkUrl(record, rawUrl, permissions)
        } catch (denied: Plugin2InvocationDenied) {
            return blockedDecision(host, denied.code)
        } catch (_: Throwable) {
            return blockedDecision(host, Plugin2PageAssetServer.RequestFailure.RESOURCE_NOT_ALLOWED.name)
        }
        return SubresourceProxyDecision.Allowed(uri)
    }

    fun proxySubresource(
        record: Plugin2Record?,
        permissions: MiniAppPermissionStore?,
        rawUrl: String,
        isForMainFrame: Boolean,
        method: String,
        isolatedOrigin: String,
        requestHeaders: Map<String, String> = emptyMap(),
        onBlocked: ((host: String, reasonCode: String) -> Unit)? = null,
        httpFetcher: ((url: String, headers: Map<String, String>) -> WebHttpResponse)? = null,
    ): WebResourceResponse {
        val initial = evaluateSubresource(record, permissions, rawUrl, isForMainFrame, method)
        if (initial is SubresourceProxyDecision.Blocked) {
            if (initial.host.isNotBlank()) onBlocked?.invoke(initial.host, initial.reasonCode)
            return initial.response
        }
        val safeHeaders = linkedMapOf<String, String>()
        requestHeaders.forEach { (k, v) ->
            val lower = k.lowercase(Locale.ROOT)
            if (lower in setOf("accept", "accept-language", "if-none-match", "if-modified-since")) {
                safeHeaders[k] = v
            }
        }
        var currentUrl = (initial as SubresourceProxyDecision.Allowed).uri.toString()
        val visited = hashSetOf<String>()
        return runCatching {
            for (hop in 0..MAX_REDIRECT_HOPS) {
                if (!visited.add(currentUrl)) {
                    return@runCatching blockedResponse("PLUGIN2_NETWORK_REDIRECT_LOOP")
                }
                val resp = if (httpFetcher != null) {
                    httpFetcher(currentUrl, safeHeaders)
                } else {
                    WebHttpTransport(strictSubresourceClient).use { transport ->
                        transport.request(
                            rawUrl = currentUrl,
                            method = "GET",
                            headers = safeHeaders,
                            maxBytes = MAX_SUBRESOURCE_BYTES,
                            followRedirects = false,
                            includeErrorBody = true,
                        )
                    }
                }
                if (resp.status in REDIRECT_STATUS) {
                    if (hop >= MAX_REDIRECT_HOPS) {
                        return@runCatching blockedResponse("PLUGIN2_NETWORK_REDIRECT_LIMIT")
                    }
                    val location = headerIgnoreCase(resp.headers, "location")
                        ?: return@runCatching blockedResponse("PLUGIN2_NETWORK_REDIRECT_INVALID")
                    val resolved = currentUrl.toHttpUrlOrNull()?.resolve(location)?.toString()
                        ?: return@runCatching blockedResponse("PLUGIN2_NETWORK_REDIRECT_INVALID")
                    val nextDecision = evaluateSubresource(record, permissions, resolved, isForMainFrame = false, method = "GET")
                    if (nextDecision is SubresourceProxyDecision.Blocked) {
                        if (nextDecision.host.isNotBlank()) onBlocked?.invoke(nextDecision.host, nextDecision.reasonCode)
                        return@runCatching nextDecision.response
                    }
                    currentUrl = (nextDecision as SubresourceProxyDecision.Allowed).uri.toString()
                    continue
                }
                val rawCt = resp.contentType?.trim().orEmpty()
                val mime = rawCt.substringBefore(';').trim().ifBlank {
                    Plugin2PageAssetServer.mimeTypeForName(currentUrl.substringBefore('?').substringAfterLast('/'))
                }
                val charset = rawCt.substringAfter("charset=", "").substringBefore(';').trim().ifBlank { "utf-8" }
                val outHeaders = linkedMapOf(
                    "Access-Control-Allow-Origin" to isolatedOrigin,
                    "X-Content-Type-Options" to "nosniff",
                    "Cache-Control" to (headerIgnoreCase(resp.headers, "cache-control") ?: "public, max-age=300"),
                )
                headerIgnoreCase(resp.headers, "etag")?.let { outHeaders["ETag"] = it }
                headerIgnoreCase(resp.headers, "last-modified")?.let { outHeaders["Last-Modified"] = it }
                val status = resp.status.coerceIn(100, 599)
                val reason = if (status in 200..299) "OK" else "HTTP $status"
                return@runCatching WebResourceResponse(
                    mime,
                    charset,
                    status,
                    reason,
                    outHeaders,
                    ByteArrayInputStream(resp.bytes),
                )
            }
            blockedResponse("PLUGIN2_NETWORK_REDIRECT_LIMIT")
        }.getOrElse {
            Plugin2PageAssetServer.blockedPageRequest(Plugin2PageAssetServer.RequestFailure.RESOURCE_UNAVAILABLE)
        }
    }

    suspend fun executeNetworkFetch(
        record: Plugin2Record,
        permissions: MiniAppPermissionStore,
        initialUrl: String,
        initialMethod: String,
        initialHeaders: Map<String, String>,
        initialBody: String?,
        responseType: String = "text",
        transportOverride: (suspend (url: String, method: String, headers: Map<String, String>, body: ByteArray?, contentType: String?) -> WebHttpResponse)? = null,
    ): JSONObject = withContext(Dispatchers.IO + RuntimeInvocationScope.coroutineContext()) {
        val allowLoopbackDns = Plugin2RuntimeFenceEnforcer.allowsLoopbackForPersonalTrusted(record)
        val enforcePublicDns = record.trustTier.isThirdParty || record.manifest.network.allowedDomains.isNotEmpty()
        val client = if (transportOverride == null) buildStrictClient(enforcePublicDns, allowLoopbackDns) else null
        var currentUrl = initialUrl
        var currentMethod = initialMethod
        var currentBody: ByteArray? = initialBody?.toByteArray(Charsets.UTF_8)
        var currentHeaders = LinkedHashMap(initialHeaders)
        val initialOrigin = originKey(initialUrl)
        val visited = hashSetOf<String>()

        for (hop in 0..MAX_REDIRECT_HOPS) {
            if (!visited.add("$currentMethod:$currentUrl")) {
                throw Plugin2InvocationDenied("网络请求重定向形成循环", "PLUGIN2_NETWORK_REDIRECT_LOOP")
            }
            val contentType = currentHeaders.entries.firstOrNull { it.key.equals("content-type", ignoreCase = true) }?.value
            val resp = if (transportOverride != null) {
                transportOverride(currentUrl, currentMethod, currentHeaders, currentBody, contentType)
            } else {
                WebHttpTransport(requireNotNull(client)).use { transport ->
                    transport.request(
                        rawUrl = currentUrl,
                        method = currentMethod,
                        headers = currentHeaders,
                        body = currentBody,
                        contentType = contentType,
                        maxBytes = MAX_NETWORK_FETCH_BYTES,
                        followRedirects = false,
                        includeErrorBody = true,
                    )
                }
            }
            if (resp.status in REDIRECT_STATUS) {
                if (hop >= MAX_REDIRECT_HOPS) {
                    throw Plugin2InvocationDenied("网络请求重定向次数超过上限（$MAX_REDIRECT_HOPS 次）", "PLUGIN2_NETWORK_REDIRECT_LIMIT")
                }
                val location = headerIgnoreCase(resp.headers, "location")
                    ?: throw Plugin2InvocationDenied("重定向响应缺少 Location 目标地址", "PLUGIN2_NETWORK_REDIRECT_INVALID")
                val resolved = currentUrl.toHttpUrlOrNull()?.resolve(location)?.toString()
                    ?: throw Plugin2InvocationDenied("重定向目标地址无效：$location", "PLUGIN2_NETWORK_REDIRECT_INVALID")
                val validated = Plugin2RuntimeFenceEnforcer.enforceNetworkUrl(record, resolved, permissions)
                if (originKey(validated.toString()) != initialOrigin) {
                    currentHeaders = LinkedHashMap(
                        currentHeaders.filterKeys { it.lowercase(Locale.ROOT) !in SENSITIVE_HEADERS },
                    )
                }
                if (resp.status == 303 && currentMethod != "HEAD" ||
                    resp.status in setOf(301, 302) && currentMethod == "POST"
                ) {
                    currentMethod = "GET"
                    currentBody = null
                }
                currentUrl = validated.toString()
                continue
            }
            val out = JSONObject()
                .put("ok", resp.status in 200..299)
                .put("status", resp.status)
                .put("contentType", resp.contentType.orEmpty())
                .put("finalUrl", resp.finalUrl.ifBlank { currentUrl })
                .put("truncated", resp.truncated)
            if (responseType.equals("base64", ignoreCase = true)) {
                out.put("bodyBase64", Base64.encodeToString(resp.bytes, Base64.NO_WRAP))
            } else {
                out.put("body", String(resp.bytes, Charsets.UTF_8))
            }
            return@withContext out
        }
        throw Plugin2InvocationDenied("网络请求重定向次数超过上限（$MAX_REDIRECT_HOPS 次）", "PLUGIN2_NETWORK_REDIRECT_LIMIT")
    }

    private fun blockedDecision(host: String, code: String): SubresourceProxyDecision.Blocked =
        SubresourceProxyDecision.Blocked(host, code, blockedResponse(code))

    private fun blockedResponse(code: String): WebResourceResponse = WebResourceResponse(
        "text/plain",
        "utf-8",
        403,
        "Forbidden",
        mapOf(Plugin2PageAssetServer.ERROR_CODE_HEADER to code, "Cache-Control" to "no-store"),
        ByteArrayInputStream(ByteArray(0)),
    )

    private fun headerIgnoreCase(headers: Map<String, String>, name: String): String? =
        headers.entries.firstOrNull { it.key.equals(name, ignoreCase = true) }?.value?.takeIf(String::isNotBlank)

    private fun originKey(rawUrl: String): String {
        val u = rawUrl.toHttpUrlOrNull() ?: return ""
        return "${u.scheme}://${u.host}:${u.port}"
    }
}
