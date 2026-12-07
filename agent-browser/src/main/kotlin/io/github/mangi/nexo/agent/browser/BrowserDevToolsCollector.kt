package io.github.mangi.nexo.agent.browser

import java.net.URI
import java.util.Locale
import org.json.JSONArray
import org.json.JSONObject

data class BrowserConsoleEntry(
    val level: String,
    val message: String,
    val source: String,
    val line: Int,
    val timestampMs: Long = 0L,
    val kind: String = "console",
) {
    constructor(level: String, message: String, source: String, line: Int) :
        this(level = level, message = message, source = source, line = line, timestampMs = 0L, kind = "console")

    fun toJson(): JSONObject = JSONObject()
        .put("level", level)
        .put("message", message)
        .put("source", source)
        .put("line", line)
        .put("kind", kind)
        .apply { if (timestampMs > 0L) put("timestamp_ms", timestampMs) }
}

data class BrowserNetworkEntry(
    val id: Long,
    val method: String,
    val url: String,
    val resourceType: String,
    val isMainFrame: Boolean,
    val status: Int?,
    val ok: Boolean,
    val errorCode: String?,
    val durationMs: Long?,
    val initiator: String,
    val timestampMs: Long,
    val contentType: String? = null,
    val responseBody: String? = null,
    val bodyTruncated: Boolean = false,
) {
    fun toJson(includeBody: Boolean = false): JSONObject = JSONObject()
        .put("id", id)
        .put("method", method)
        .put("url", url)
        .put("resource_type", resourceType)
        .put("is_main_frame", isMainFrame)
        .put("ok", ok)
        .put("initiator", initiator)
        .put("timestamp_ms", timestampMs)
        .apply {
            status?.let { put("status", it) }
            errorCode?.takeIf(String::isNotBlank)?.let { put("error_code", it) }
            durationMs?.let { put("duration_ms", it) }
            contentType?.takeIf(String::isNotBlank)?.let { put("content_type", it) }
            if (includeBody && responseBody != null) {
                put("response_body", responseBody)
                if (bodyTruncated) put("body_truncated", true)
            } else if (responseBody != null) {
                put("has_response_body", true)
            }
        }
}

/**
 * Per-tab bounded ring-buffer collector for console logs, JS runtime exceptions,
 * network requests/failures, and opt-in redacted response bodies from WebViewClient
 * callbacks and injected JS hooks.
 */
class BrowserDevToolsCollector(
    private val maxConsoleEntries: Int = MAX_ENTRIES,
    private val maxNetworkEntries: Int = MAX_ENTRIES,
) {
    init {
        require(maxConsoleEntries > 0) { "maxConsoleEntries must be positive" }
        require(maxNetworkEntries > 0) { "maxNetworkEntries must be positive" }
    }

    private val lock = Any()
    private val consoleBuffer = ArrayDeque<BrowserConsoleEntry>()
    private val networkBuffer = ArrayDeque<BrowserNetworkEntry>()
    private val seenJsFingerprints = LinkedHashSet<String>()
    private var nextNetworkId = 1L
    private var consoleErrors = 0
    private var networkErrors = 0

    @Volatile var captureBodiesEnabled: Boolean = false
        private set
    @Volatile var captureUrlPattern: String? = null
        private set
    @Volatile var captureMaxBodyChars: Int = MAX_BODY_CHARS
        private set

    val consoleErrorCount: Int get() = synchronized(lock) { consoleErrors }
    val networkErrorCount: Int get() = synchronized(lock) { networkErrors }
    val latestNetworkId: Long get() = synchronized(lock) { nextNetworkId - 1L }

    fun configureBodyCapture(enabled: Boolean, urlPattern: String? = null, maxBodyChars: Int = MAX_BODY_CHARS) {
        synchronized(lock) {
            captureBodiesEnabled = enabled
            captureUrlPattern = urlPattern?.trim()?.takeIf(String::isNotBlank)?.take(240)
            captureMaxBodyChars = maxBodyChars.coerceIn(512, MAX_BODY_CHARS)
        }
    }

    fun recordConsole(
        level: String,
        message: String,
        source: String = "",
        line: Int = 0,
        timestampMs: Long = System.currentTimeMillis(),
        kind: String = "console",
    ) {
        val cleanMsg = sanitizeText(message, MAX_MESSAGE_CHARS)
        if (cleanMsg.isEmpty()) return
        val entry = BrowserConsoleEntry(
            level = normalizeLevel(level),
            message = cleanMsg,
            source = sanitizeSource(source),
            line = line.coerceAtLeast(0),
            timestampMs = timestampMs,
            kind = sanitizeText(kind, 32).ifEmpty { "console" },
        )
        synchronized(lock) { appendConsoleLocked(entry) }
    }

    fun recordJsError(
        message: String,
        source: String = "",
        line: Int = 0,
        unhandledRejection: Boolean = false,
        timestampMs: Long = System.currentTimeMillis(),
    ) = recordConsole(
        level = "ERROR",
        message = message,
        source = source,
        line = line,
        timestampMs = timestampMs,
        kind = if (unhandledRejection) "unhandledrejection" else "onerror",
    )

    fun recordNetwork(
        method: String,
        url: String,
        resourceType: String,
        isMainFrame: Boolean,
        status: Int? = null,
        ok: Boolean = (status == null || status in 200..399),
        errorCode: String? = null,
        durationMs: Long? = null,
        initiator: String = "webview",
        timestampMs: Long = System.currentTimeMillis(),
        contentType: String? = null,
        responseBody: String? = null,
        bodyTruncated: Boolean = false,
    ): BrowserNetworkEntry? {
        val cleanUrl = sanitizeUrl(url)
        if (cleanUrl.isEmpty()) return null
        val cleanErr = errorCode?.let { sanitizeText(it, 80) }?.takeIf(String::isNotEmpty)
        val effectiveOk = ok && cleanErr == null && (status == null || status < 400)
        val cleanCt = contentType?.let { sanitizeText(it, 100) }?.takeIf(String::isNotEmpty)
        val redactedBody = responseBody?.let { redactNetworkBody(it, captureMaxBodyChars) }
        val effectiveTruncated = bodyTruncated || (responseBody != null && responseBody.length > captureMaxBodyChars)
        return synchronized(lock) {
            BrowserNetworkEntry(
                id = nextNetworkId++,
                method = sanitizeText(method, 16).uppercase(Locale.ROOT).ifEmpty { "GET" },
                url = cleanUrl,
                resourceType = sanitizeText(resourceType, 32).lowercase(Locale.ROOT).ifEmpty { "other" },
                isMainFrame = isMainFrame,
                status = status,
                ok = effectiveOk,
                errorCode = cleanErr,
                durationMs = durationMs?.coerceAtLeast(0L),
                initiator = sanitizeText(initiator, 32).lowercase(Locale.ROOT).ifEmpty { "webview" },
                timestampMs = timestampMs,
                contentType = cleanCt,
                responseBody = redactedBody,
                bodyTruncated = effectiveTruncated,
            ).also(::appendNetworkLocked)
        }
    }

    fun recordWebViewHttpError(
        method: String,
        url: String,
        isMainFrame: Boolean,
        status: Int,
        resourceType: String = if (isMainFrame) "document" else "subresource",
        timestampMs: Long = System.currentTimeMillis(),
    ) {
        recordNetwork(
            method = method, url = url, resourceType = resourceType, isMainFrame = isMainFrame,
            status = status, ok = status < 400, errorCode = if (status >= 400) "HTTP_$status" else null,
            initiator = "webview", timestampMs = timestampMs,
        )
        if (status >= 400) recordConsole("ERROR", "HTTP $status", url, 0, timestampMs, "network")
    }

    fun recordWebViewResourceError(
        method: String,
        url: String,
        isMainFrame: Boolean,
        errorCode: Int,
        description: String,
        timestampMs: Long = System.currentTimeMillis(),
    ) {
        val cleanDesc = sanitizeText(description, 160)
        recordNetwork(
            method = method, url = url,
            resourceType = if (isMainFrame) "document" else "subresource",
            isMainFrame = isMainFrame, status = null, ok = false,
            errorCode = "ERR_$errorCode${if (cleanDesc.isNotEmpty()) ":$cleanDesc" else ""}",
            initiator = "webview", timestampMs = timestampMs,
        )
        recordConsole("ERROR", "Resource error $errorCode: $cleanDesc", url, 0, timestampMs, "network")
    }

    /** Merges a JSON payload drained from `window.__nexoDevTools.drain()` without duplicates. */
    fun drainJsEvents(json: String?): Int {
        val raw = json?.trim().orEmpty()
        if (raw.isEmpty() || raw == "null") return 0
        return drainJsEvents(runCatching { JSONObject(raw) }.getOrNull() ?: return 0)
    }

    fun drainJsEvents(payload: JSONObject): Int {
        var merged = 0
        payload.optJSONArray("console")?.let { jsConsole ->
            for (index in 0 until jsConsole.length()) {
                val item = jsConsole.optJSONObject(index) ?: continue
                val seq = item.optLong("seq", -1L)
                val kind = sanitizeText(item.optString("kind", "console"), 32).ifEmpty { "console" }
                val level = normalizeLevel(item.optString("level", "ERROR"))
                val message = sanitizeText(item.optString("message"), MAX_MESSAGE_CHARS)
                if (message.isEmpty()) continue
                val source = sanitizeSource(item.optString("source"))
                val line = item.optInt("line", 0).coerceAtLeast(0)
                val ts = item.optLong("ts", System.currentTimeMillis())
                val fp = if (seq > 0L) "c#$seq" else "c:$kind|$level|$source|$line|$message|${ts / 1000L}"
                synchronized(lock) {
                    if (markJsFingerprintLocked(fp)) {
                        appendConsoleLocked(BrowserConsoleEntry(level, message, source, line, ts, kind))
                        merged++
                    }
                }
            }
        }
        payload.optJSONArray("network")?.let { jsNetwork ->
            for (index in 0 until jsNetwork.length()) {
                val item = jsNetwork.optJSONObject(index) ?: continue
                val seq = item.optLong("seq", -1L)
                val method = sanitizeText(item.optString("method", "GET"), 16).uppercase(Locale.ROOT).ifEmpty { "GET" }
                val url = sanitizeUrl(item.optString("url"))
                if (url.isEmpty()) continue
                val resourceType = sanitizeText(item.optString("resourceType", "fetch"), 32).lowercase(Locale.ROOT)
                val status = if (item.has("status") && !item.isNull("status")) item.optInt("status") else null
                val errorCode = item.optString("errorCode").takeIf(String::isNotBlank)?.let { sanitizeText(it, 80) }
                val ok = item.optBoolean("ok", status != null && status in 200..399 && errorCode == null) &&
                    errorCode == null && (status == null || status < 400)
                val durationMs = if (item.has("durationMs") && !item.isNull("durationMs")) {
                    item.optLong("durationMs").coerceAtLeast(0L)
                } else null
                val initiator = sanitizeText(item.optString("initiator", resourceType), 32).lowercase(Locale.ROOT)
                val ts = item.optLong("ts", System.currentTimeMillis())
                val contentType = item.optString("contentType").takeIf(String::isNotBlank)?.let { sanitizeText(it, 100) }
                val rawBody = if (item.has("responseBody") && !item.isNull("responseBody")) item.optString("responseBody") else null
                val bodyTrunc = item.optBoolean("bodyTruncated", false) || (rawBody != null && rawBody.length > captureMaxBodyChars)
                val redactedBody = rawBody?.let { redactNetworkBody(it, captureMaxBodyChars) }
                val fp = if (seq > 0L) "n#$seq" else "n:$method|$url|$status|$errorCode|${ts / 1000L}"
                synchronized(lock) {
                    if (markJsFingerprintLocked(fp)) {
                        appendNetworkLocked(
                            BrowserNetworkEntry(
                                id = nextNetworkId++, method = method, url = url,
                                resourceType = resourceType.ifEmpty { "fetch" }, isMainFrame = false,
                                status = status, ok = ok, errorCode = errorCode, durationMs = durationMs,
                                initiator = initiator.ifEmpty { "fetch" }, timestampMs = ts,
                                contentType = contentType, responseBody = redactedBody, bodyTruncated = bodyTrunc,
                            ),
                        )
                        merged++
                    }
                }
            }
        }
        return merged
    }

    fun snapshotConsole(errorsOnly: Boolean = false, limit: Int = maxConsoleEntries): List<BrowserConsoleEntry> =
        synchronized(lock) {
            val filtered = if (errorsOnly) consoleBuffer.filter { it.level == "ERROR" } else consoleBuffer.toList()
            val bounded = limit.coerceIn(1, maxConsoleEntries)
            if (filtered.size > bounded) filtered.takeLast(bounded) else filtered
        }

    fun snapshotNetwork(
        errorsOnly: Boolean = false,
        limit: Int = maxNetworkEntries,
        urlPattern: String? = null,
    ): List<BrowserNetworkEntry> = synchronized(lock) {
        val matcher = buildUrlMatcher(urlPattern)
        val filtered = networkBuffer.filter { entry ->
            (!errorsOnly || !entry.ok) && (matcher == null || matcher(entry.url))
        }
        val bounded = limit.coerceIn(1, maxNetworkEntries)
        if (filtered.size > bounded) filtered.takeLast(bounded) else filtered
    }

    fun findMatchingResponse(urlPattern: String, sinceId: Long = 0L): BrowserNetworkEntry? = synchronized(lock) {
        val matcher = buildUrlMatcher(urlPattern) ?: return null
        networkBuffer.lastOrNull { it.id > sinceId && matcher(it.url) && (it.status != null || it.errorCode != null) }
    }

    fun consoleToJson(errorsOnly: Boolean = false, limit: Int = maxConsoleEntries): JSONArray =
        JSONArray().apply { snapshotConsole(errorsOnly, limit).forEach { put(it.toJson()) } }

    fun networkToJson(
        errorsOnly: Boolean = false,
        limit: Int = maxNetworkEntries,
        includeBodies: Boolean = false,
        urlPattern: String? = null,
    ): JSONArray = JSONArray().apply {
        snapshotNetwork(errorsOnly, limit, urlPattern).forEach { put(it.toJson(includeBody = includeBodies)) }
    }

    fun consoleSummaryJson(errorsOnly: Boolean = false, limit: Int = 20): JSONObject {
        val entries = consoleToJson(errorsOnly, limit)
        return JSONObject().put("total", entries.length()).put("error_count", consoleErrorCount).put("entries", entries)
    }

    fun networkSummaryJson(
        errorsOnly: Boolean = false,
        limit: Int = 20,
        includeBodies: Boolean = false,
        urlPattern: String? = null,
    ): JSONObject {
        val entries = networkToJson(errorsOnly, limit, includeBodies, urlPattern)
        return JSONObject()
            .put("total", entries.length())
            .put("error_count", networkErrorCount)
            .put("capture_bodies_enabled", captureBodiesEnabled)
            .put("entries", entries)
    }

    fun clear() = synchronized(lock) {
        consoleBuffer.clear()
        networkBuffer.clear()
        seenJsFingerprints.clear()
        consoleErrors = 0
        networkErrors = 0
    }

    private fun appendConsoleLocked(entry: BrowserConsoleEntry) {
        if (consoleBuffer.size >= maxConsoleEntries) {
            val evicted = consoleBuffer.removeFirst()
            if (evicted.level == "ERROR") consoleErrors = (consoleErrors - 1).coerceAtLeast(0)
        }
        consoleBuffer.addLast(entry)
        if (entry.level == "ERROR") consoleErrors++
    }

    private fun appendNetworkLocked(entry: BrowserNetworkEntry) {
        if (networkBuffer.size >= maxNetworkEntries) {
            val evicted = networkBuffer.removeFirst()
            if (!evicted.ok) networkErrors = (networkErrors - 1).coerceAtLeast(0)
        }
        networkBuffer.addLast(entry)
        if (!entry.ok) networkErrors++
    }

    private fun markJsFingerprintLocked(fingerprint: String): Boolean {
        if (!seenJsFingerprints.add(fingerprint)) return false
        while (seenJsFingerprints.size > MAX_SEEN_FINGERPRINTS) {
            val it = seenJsFingerprints.iterator()
            if (it.hasNext()) { it.next(); it.remove() } else break
        }
        return true
    }

    private fun normalizeLevel(raw: String): String = when (raw.trim().uppercase(Locale.ROOT)) {
        "ERROR", "ERR" -> "ERROR"
        "WARN", "WARNING" -> "WARN"
        "INFO", "TIP" -> "INFO"
        "DEBUG" -> "DEBUG"
        else -> "LOG"
    }

    private fun sanitizeText(value: String?, limit: Int): String =
        value.orEmpty().filterNot(Char::isISOControl).trim().take(limit)

    private fun sanitizeSource(source: String?): String {
        val raw = sanitizeText(source, 320)
        if (raw.isEmpty()) return ""
        val parsed = runCatching { URI(raw) }.getOrNull()
        val segment = parsed?.path?.trimEnd('/')?.substringAfterLast('/')?.takeIf(String::isNotBlank)
        return (segment ?: parsed?.host?.takeIf(String::isNotBlank) ?: raw).take(MAX_SOURCE_CHARS)
    }

    private fun sanitizeUrl(url: String?): String {
        val raw = sanitizeText(url, MAX_URL_CHARS)
        if (raw.isEmpty()) return ""
        val parsed = runCatching { URI(raw) }.getOrNull() ?: return raw
        return if (parsed.userInfo != null) {
            runCatching {
                URI(parsed.scheme, null, parsed.host, parsed.port, parsed.path, parsed.query, parsed.fragment).toString()
            }.getOrDefault(raw).take(MAX_URL_CHARS)
        } else raw
    }

    companion object {
        const val MAX_ENTRIES = 200
        const val MAX_BODY_CHARS = 8_192
        private const val MAX_SEEN_FINGERPRINTS = 512
        private const val MAX_MESSAGE_CHARS = 400
        private const val MAX_SOURCE_CHARS = 120
        private const val MAX_URL_CHARS = 320

        private val BEARER_OR_BASIC_REGEX = Regex("""\b(Bearer|Basic)\s+[A-Za-z0-9\-._~+/]+=*""", RegexOption.IGNORE_CASE)
        private val JWT_REGEX = Regex("""\beyJ[A-Za-z0-9_-]{8,}\.[A-Za-z0-9_-]{8,}\.[A-Za-z0-9_-]{8,}\b""")
        private val JSON_SECRET_FIELD_REGEX = Regex(
            """("(?:password|passwd|pwd|access_token|refresh_token|id_token|api_key|apikey|secret|client_secret|private_key|session_token|auth_token|authorization|set-cookie|cookie|token)"\s*:\s*")([^"\\]*(?:\\.[^"\\]*)*)(")""",
            RegexOption.IGNORE_CASE,
        )
        private val KV_SECRET_REGEX = Regex(
            """(\b(?:password|passwd|access_token|refresh_token|api_key|client_secret|session_token)=)([^&\s;"']+)""",
            RegexOption.IGNORE_CASE,
        )

        /** Redacts Bearer/Basic headers, JWT tokens, and JSON/KV password/secret fields from captured network bodies. */
        fun redactNetworkBody(rawBody: String, maxChars: Int = MAX_BODY_CHARS): String {
            val bounded = rawBody.take(maxChars.coerceIn(256, MAX_BODY_CHARS))
            var redacted = BEARER_OR_BASIC_REGEX.replace(bounded) { m -> "${m.groupValues[1]} [REDACTED]" }
            redacted = JWT_REGEX.replace(redacted, "[REDACTED_JWT]")
            redacted = JSON_SECRET_FIELD_REGEX.replace(redacted) { m -> "${m.groupValues[1]}[REDACTED]${m.groupValues[3]}" }
            redacted = KV_SECRET_REGEX.replace(redacted) { m -> "${m.groupValues[1]}[REDACTED]" }
            return redacted.take(maxChars.coerceIn(256, MAX_BODY_CHARS))
        }

        internal fun buildUrlMatcher(pattern: String?): ((String) -> Boolean)? {
            val clean = pattern?.trim()?.takeIf(String::isNotBlank) ?: return null
            val regex = runCatching { Regex(clean, RegexOption.IGNORE_CASE) }.getOrNull()
            return { url -> regex?.containsMatchIn(url) ?: url.contains(clean, ignoreCase = true) }
        }

        internal fun trimInspectEnvelope(envelope: JSONObject, maxBytes: Int = BrowserPayloadLimiter.MAX_BYTES - 512) {
            fun size() = envelope.toString().toByteArray(Charsets.UTF_8).size
            if (size() <= maxBytes) return
            // 1. Drop large response bodies from network summary first (use get_network for bodies).
            envelope.optJSONObject("network")?.optJSONArray("entries")?.let { arr ->
                for (i in 0 until arr.length()) {
                    arr.optJSONObject(i)?.remove("response_body")
                }
            }
            if (size() <= maxBytes) return
            // 2. Paginate interactive_elements down to 15 items while preserving pagination metadata.
            envelope.optJSONObject("interactive_elements")?.let { inter ->
                val arr = inter.optJSONArray("elements")
                if (arr != null) {
                    val originalLen = arr.length()
                    while (arr.length() > 15 && size() > maxBytes) arr.remove(arr.length() - 1)
                    if (arr.length() < originalLen) {
                        val offset = inter.optInt("offset", 0)
                        inter.put("count", arr.length())
                        inter.put("truncated", true)
                        inter.put("has_more", true)
                        inter.put("next_offset", offset + arr.length())
                    }
                }
            }
            if (size() <= maxBytes) return
            // 3. Trim older network/console log entries down to 5.
            listOf("network", "console").forEach { key ->
                envelope.optJSONObject(key)?.optJSONArray("entries")?.let { arr ->
                    while (arr.length() > 5 && size() > maxBytes) arr.remove(0)
                }
            }
            if (size() <= maxBytes) return
            // 4. Trim deep dom_tree children progressively before ever falling back to summary-only.
            envelope.optJSONObject("dom_tree")?.optJSONObject("root")?.let { root ->
                for (targetDepth in listOf(4, 3, 2)) {
                    if (size() <= maxBytes) break
                    pruneDomDepth(root, 0, targetDepth)
                    envelope.optJSONObject("dom_tree")?.put("truncated", true)
                }
            }
            if (size() > maxBytes) {
                val nodeCount = envelope.optJSONObject("dom_tree")?.optInt("node_count", 0) ?: 0
                envelope.put("dom_tree", JSONObject().put("truncated", true).put("node_count", nodeCount))
            }
        }

        private fun pruneDomDepth(node: JSONObject, depth: Int, maxDepth: Int) {
            val children = node.optJSONArray("children") ?: return
            if (depth >= maxDepth) {
                if (children.length() > 0) {
                    node.put("children_truncated", children.length())
                    node.put("children", JSONArray())
                }
                return
            }
            for (i in 0 until children.length()) {
                children.optJSONObject(i)?.let { pruneDomDepth(it, depth + 1, maxDepth) }
            }
        }
    }
}
