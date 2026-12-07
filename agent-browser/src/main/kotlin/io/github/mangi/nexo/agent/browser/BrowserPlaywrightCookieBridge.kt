package io.github.mangi.nexo.agent.browser

import java.io.File
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermission
import java.security.SecureRandom
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit
import org.json.JSONArray
import org.json.JSONObject

/** Redacted receipt for an authorized WebView -> Ubuntu Playwright cookie export (never embeds raw cookie values). */
data class BrowserCookieExportResult(
    val hostFile: File,
    val linuxPath: String,
    val format: String,
    val domains: List<String>,
    val cookieCount: Int,
    val ttlSeconds: Long,
    val expiresAtMs: Long,
) {
    fun toJson(): JSONObject = JSONObject()
        .put("file_path", hostFile.absolutePath)
        .put("linux_path", linuxPath)
        .put("format", format)
        .put("domains", JSONArray(domains))
        .put("cookie_count", cookieCount)
        .put("ttl_seconds", ttlSeconds)
        .put("expires_at_ms", expiresAtMs)
        .put("permissions", "0600")
}

/**
 * Authorized WebView -> Ubuntu Playwright / CLI Cookie Bridge.
 *
 * Security invariants:
 * - Callers MUST pass through RL4 explicit local user confirmation before reaching [exportCookies].
 * - Requires an explicit non-empty domain allowlist; rejects wildcards (`*`, `?`), paths, and `plugin.nexo.local`.
 * - Writes ONLY to a `0600` ephemeral file inside `<workspace>/.nexo_cookies/` with bounded TTL (max 1800s)
 *   and automatic expiry purge.
 * - Never surfaces raw cookie values in the returned [BrowserCookieExportResult] JSON.
 */
class BrowserPlaywrightCookieBridge(
    private val workspaceRootProvider: () -> File?,
    private val cookieAdapter: BrowserCookieStoreAdapter = WebViewCookieStoreAdapter(),
    private val clock: () -> Long = System::currentTimeMillis,
    private val scheduler: ScheduledExecutorService? = defaultScheduler(),
) {
    private val random = SecureRandom()

    fun exportCookies(
        rawDomains: List<String>,
        format: String = FORMAT_PLAYWRIGHT,
        ttlSeconds: Long = DEFAULT_TTL_SECONDS,
    ): BrowserCookieExportResult {
        val domains = validateDomains(rawDomains)
        val normalizedFormat = normalizeFormat(format)
        if (ttlSeconds !in MIN_TTL_SECONDS..MAX_TTL_SECONDS) {
            throw BrowserSessionFailure(
                "INVALID_ARGUMENT",
                "ttl_seconds 必须在 $MIN_TTL_SECONDS..$MAX_TTL_SECONDS 秒之间",
            )
        }
        val workspaceRoot = workspaceRootProvider()?.canonicalFile
            ?: throw BrowserSessionFailure("WORKSPACE_UNAVAILABLE", "工作区目录尚未配置，无法导出 Cookie")
        val exportDir = File(workspaceRoot, COOKIES_SUBDIR)
        if (!exportDir.exists()) exportDir.mkdirs()
        applyDirectoryPermissions0700(exportDir)

        val now = clock()
        purgeExpired(now)

        val entries = mutableListOf<BrowserCookieEntry>()
        domains.forEach { domain ->
            entries += cookieAdapter.getCookiesForDomain(domain)
        }

        val expiresAtMs = now + ttlSeconds * 1_000L
        val payload = when (normalizedFormat) {
            FORMAT_PLAYWRIGHT -> formatPlaywrightStorageState(entries)
            FORMAT_NETSCAPE -> formatNetscapeCookieFile(entries, expiresAtMs)
            else -> throw BrowserSessionFailure("INVALID_ARGUMENT", "不支持的导出格式：$normalizedFormat")
        }

        val ext = if (normalizedFormat == FORMAT_PLAYWRIGHT) "json" else "txt"
        val prefix = if (normalizedFormat == FORMAT_PLAYWRIGHT) "pw" else "ns"
        val token = randomHex(8)
        val fileName = "${prefix}_${expiresAtMs}_$token.$ext"
        val target = File(exportDir, fileName)
        val tmp = File(exportDir, "$fileName.tmp")
        tmp.writeText(payload, Charsets.UTF_8)
        applyFilePermissions0600(tmp)
        if (!tmp.renameTo(target)) {
            target.writeText(payload, Charsets.UTF_8)
            runCatching { tmp.delete() }
        }
        applyFilePermissions0600(target)

        scheduleDeletion(target, ttlSeconds)

        return BrowserCookieExportResult(
            hostFile = target,
            linuxPath = "/workspace/$COOKIES_SUBDIR/$fileName",
            format = normalizedFormat,
            domains = domains,
            cookieCount = entries.size,
            ttlSeconds = ttlSeconds,
            expiresAtMs = expiresAtMs,
        )
    }

    /** Deletes any expired ephemeral cookie files inside `<workspace>/.nexo_cookies/`. */
    fun purgeExpired(nowMs: Long = clock()): Int {
        val workspaceRoot = workspaceRootProvider()?.canonicalFile ?: return 0
        val exportDir = File(workspaceRoot, COOKIES_SUBDIR)
        if (!exportDir.isDirectory) return 0
        var removed = 0
        exportDir.listFiles().orEmpty().forEach { file ->
            if (!file.isFile) return@forEach
            val expiresAt = parseExpiryFromFileName(file.name)
            val expired = if (expiresAt != null) nowMs >= expiresAt else (nowMs - file.lastModified() >= MAX_TTL_SECONDS * 1_000L)
            if (expired && runCatching { file.delete() }.getOrDefault(false)) {
                removed++
            }
        }
        return removed
    }

    private fun scheduleDeletion(file: File, ttlSeconds: Long) {
        val exec = scheduler ?: return
        runCatching {
            exec.schedule(
                { runCatching { if (file.exists()) file.delete() } },
                ttlSeconds,
                TimeUnit.SECONDS,
            )
        }
    }

    private fun randomHex(bytes: Int): String {
        val buf = ByteArray(bytes).also(random::nextBytes)
        return buf.joinToString("") { "%02x".format(it) }
    }

    companion object {
        const val COOKIES_SUBDIR = ".nexo_cookies"
        const val FORMAT_PLAYWRIGHT = "playwright"
        const val FORMAT_NETSCAPE = "netscape"
        const val DEFAULT_TTL_SECONDS = 300L
        const val MIN_TTL_SECONDS = 1L
        const val MAX_TTL_SECONDS = 1_800L
        private const val MAX_DOMAINS = 20

        private val FILE_EXPIRY_PATTERN = Regex("^(?:pw|ns)_(\\d+)_[a-f0-9]+\\.(?:json|txt)$")

        fun validateDomains(rawDomains: List<String>): List<String> {
            if (rawDomains.isEmpty()) {
                throw BrowserSessionFailure("INVALID_ARGUMENT", "export_cookies 需要非空的 domains 域名列表")
            }
            val cleaned = LinkedHashSet<String>()
            for (raw in rawDomains) {
                val trimmed = raw.trim().lowercase(Locale.ROOT)
                if (trimmed.isEmpty()) {
                    throw BrowserSessionFailure("INVALID_ARGUMENT", "domains 包含空域名")
                }
                if ('*' in trimmed || '?' in trimmed) {
                    throw BrowserSessionFailure("WILDCARD_DOMAIN_FORBIDDEN", "export_cookies 禁止使用通配符域名：$raw")
                }
                if ("://" in trimmed || '/' in trimmed || trimmed.any(Char::isWhitespace)) {
                    throw BrowserSessionFailure("INVALID_ARGUMENT", "domains 应为纯主机名而非 URL：$raw")
                }
                val normalized = WebViewCookieStoreAdapter.normalizeDomain(trimmed)
                    ?: throw BrowserSessionFailure("INVALID_ARGUMENT", "域名格式无效：$raw")
                if (BrowserCookieIsolation.isForbiddenMainBrowserHost(normalized)) {
                    throw BrowserSessionFailure("DOMAIN_FORBIDDEN", "禁止导出隔离登录域 Cookie：$normalized")
                }
                cleaned += normalized
                if (cleaned.size > MAX_DOMAINS) {
                    throw BrowserSessionFailure("INVALID_ARGUMENT", "单次最多导出 $MAX_DOMAINS 个域名")
                }
            }
            return cleaned.toList()
        }

        fun normalizeFormat(raw: String): String = when (val lower = raw.trim().lowercase(Locale.ROOT).ifEmpty { FORMAT_PLAYWRIGHT }) {
            FORMAT_PLAYWRIGHT, FORMAT_NETSCAPE -> lower
            else -> throw BrowserSessionFailure("INVALID_ARGUMENT", "format 仅支持 playwright 或 netscape")
        }

        fun formatPlaywrightStorageState(entries: List<BrowserCookieEntry>): String {
            val cookies = JSONArray()
            entries.forEach { c ->
                val sameSite = when (c.sameSite?.trim()?.lowercase(Locale.ROOT)) {
                    "strict" -> "Strict"
                    "none" -> "None"
                    else -> "Lax"
                }
                cookies.put(
                    JSONObject()
                        .put("name", c.name)
                        .put("value", c.value)
                        .put("domain", c.domain)
                        .put("path", c.path.ifBlank { "/" })
                        .put("expires", c.expiresEpochSec ?: -1L)
                        .put("httpOnly", c.httpOnly)
                        .put("secure", c.secure)
                        .put("sameSite", sameSite),
                )
            }
            return JSONObject()
                .put("cookies", cookies)
                .put("origins", JSONArray())
                .toString(2)
        }

        fun formatNetscapeCookieFile(entries: List<BrowserCookieEntry>, expiresAtMs: Long): String = buildString {
            appendLine("# Netscape HTTP Cookie File")
            appendLine("# Generated by Nexo BrowserPlaywrightCookieBridge (expires_at_ms=$expiresAtMs)")
            entries.forEach { c ->
                val includeSubdomains = if (c.domain.startsWith(".")) "TRUE" else "FALSE"
                val path = c.path.ifBlank { "/" }.replace('\t', ' ').replace('\n', ' ').replace('\r', ' ')
                val secure = if (c.secure) "TRUE" else "FALSE"
                val expiry = (c.expiresEpochSec ?: 0L).coerceAtLeast(0L)
                val safeName = c.name.replace('\t', ' ').replace('\n', ' ').replace('\r', ' ')
                val safeVal = c.value.replace('\t', ' ').replace('\n', ' ').replace('\r', ' ')
                append(c.domain).append('\t')
                    .append(includeSubdomains).append('\t')
                    .append(path).append('\t')
                    .append(secure).append('\t')
                    .append(expiry).append('\t')
                    .append(safeName).append('\t')
                    .appendLine(safeVal)
            }
        }

        internal fun parseExpiryFromFileName(fileName: String): Long? =
            FILE_EXPIRY_PATTERN.matchEntire(fileName)?.groupValues?.getOrNull(1)?.toLongOrNull()

        private fun applyFilePermissions0600(file: File) {
            val appliedPosix = runCatching {
                Files.setPosixFilePermissions(
                    file.toPath(),
                    setOf(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE),
                )
                true
            }.getOrDefault(false)
            if (!appliedPosix) {
                runCatching {
                    file.setReadable(false, false)
                    file.setWritable(false, false)
                    file.setExecutable(false, false)
                    file.setReadable(true, true)
                    file.setWritable(true, true)
                }
            }
        }

        private fun applyDirectoryPermissions0700(dir: File) {
            val appliedPosix = runCatching {
                Files.setPosixFilePermissions(
                    dir.toPath(),
                    setOf(
                        PosixFilePermission.OWNER_READ,
                        PosixFilePermission.OWNER_WRITE,
                        PosixFilePermission.OWNER_EXECUTE,
                    ),
                )
                true
            }.getOrDefault(false)
            if (!appliedPosix) {
                runCatching {
                    dir.setReadable(false, false)
                    dir.setWritable(false, false)
                    dir.setExecutable(false, false)
                    dir.setReadable(true, true)
                    dir.setWritable(true, true)
                    dir.setExecutable(true, true)
                }
            }
        }

        private fun defaultScheduler(): ScheduledExecutorService =
            Executors.newSingleThreadScheduledExecutor { r ->
                Thread(r, "nexo-cookie-bridge-ttl").apply { isDaemon = true }
            }
    }
}
