package io.github.mangi.nexo.data.repository

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import io.github.mangi.nexo.data.db.CredentialVaultEntity
import io.github.mangi.nexo.storage.NexoCoreDatabase
import java.net.URI
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.security.KeyStore
import java.security.MessageDigest
import java.util.Base64
import java.util.Locale
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import org.json.JSONObject

internal object CredentialVaultKind {
    const val WEB_SESSION: String = "WEB_SESSION"
    const val PASSWORD: String = "PASSWORD"
    const val API_TOKEN: String = "API_TOKEN"
    const val OAUTH_TOKEN: String = "OAUTH_TOKEN"
    const val CUSTOM_HEADER: String = "CUSTOM_HEADER"

    val values: Set<String> = setOf(
        WEB_SESSION,
        PASSWORD,
        API_TOKEN,
        OAUTH_TOKEN,
        CUSTOM_HEADER,
    )
}

internal data class CredentialVaultPayload(
    val cookies: String = "",
    val authorization: String = "",
    val password: String = "",
    val bearerToken: String = "",
    val headers: Map<String, String> = emptyMap(),
    val storageTokens: Map<String, String> = emptyMap(),
) {
    fun hasAnySecret(): Boolean =
        cookies.isNotBlank() ||
            authorization.isNotBlank() ||
            password.isNotBlank() ||
            bearerToken.isNotBlank() ||
            headers.isNotEmpty() ||
            storageTokens.isNotEmpty()
}

internal data class CredentialVaultEntry(
    val id: String,
    val label: String,
    val kind: String,
    val host: String,
    val originUrl: String,
    val username: String,
    val cookieCount: Int,
    val notes: String,
    val createdAt: Long,
    val updatedAt: Long,
    val lastUsedAt: Long,
)

internal data class CredentialVaultInspection(
    val entry: CredentialVaultEntry,
    val hasCookies: Boolean,
    val hasAuthorization: Boolean,
    val hasBearerToken: Boolean,
    val hasPassword: Boolean,
    val headerNames: List<String>,
    val storageTokenKeys: List<String>,
    val secretReadable: Boolean,
)

internal data class CredentialVaultDraft(
    val id: String = "",
    val label: String,
    val kind: String,
    val hostOrUrl: String,
    val originUrl: String = "",
    val username: String = "",
    val payload: CredentialVaultPayload,
    val cookieCount: Int = 0,
    val notes: String = "",
)

internal class CredentialVaultUnavailable :
    IllegalStateException("凭证保险箱密钥不可用，请重新登录或重新填写凭证") {
    val code: String = "CREDENTIAL_VAULT_UNAVAILABLE"
}

/**
 * Unified encrypted credential vault stored inside [NexoCoreDatabase] (`credential_vault_entries`).
 * Payloads are AES-256-GCM encrypted with Android Keystore and AAD-bound to `(entryId, host)`.
 */
internal class CredentialVaultRepository(
    context: Context,
    keyProvider: ((create: Boolean) -> SecretKey)? = null,
) {
    private val appContext = context.applicationContext
    private val cipher = CredentialVaultCipher(keyProvider ?: ::vaultSecretKey)

    private fun dao() = NexoCoreDatabase.get(appContext).credentialVaultDao()

    fun listAll(): List<CredentialVaultEntry> = dao().listAll().map(::toModel)

    fun listByKind(kind: String): List<CredentialVaultEntry> = dao().listByKind(kind).map(::toModel)

    fun findByHost(hostOrUrl: String): List<CredentialVaultEntry> {
        val normalized = normalizeHost(hostOrUrl)
        if (normalized.isEmpty()) return emptyList()
        return dao().listAll()
            .filter { hostMatches(it.host, normalized) }
            .sortedWith(
                compareByDescending<CredentialVaultEntity> { it.host == normalized }
                    .thenByDescending { it.updatedAt },
            )
            .map(::toModel)
    }

    fun findById(id: String): CredentialVaultEntry? {
        val clean = id.trim()
        if (clean.isEmpty()) return null
        return dao().findById(clean)?.let(::toModel)
    }

    fun count(): Int = dao().count()

    fun upsert(draft: CredentialVaultDraft): CredentialVaultEntry {
        val kind = draft.kind.trim().uppercase(Locale.ROOT)
        require(kind in CredentialVaultKind.values) { "不支持的凭证类型：$kind" }
        val normalizedHost = normalizeHost(draft.hostOrUrl.ifBlank { draft.originUrl })
        require(normalizedHost.isNotEmpty() && normalizedHost.length <= 253) { "请填写有效域名或网址" }
        val label = draft.label.trim().ifBlank { normalizedHost }.take(80)
        require(label.none(Char::isISOControl)) { "凭证名称包含无效字符" }
        val originUrl = sanitizeOriginUrl(draft.originUrl, normalizedHost)
        val username = draft.username.trim().take(256)
        val notes = draft.notes.trim().take(1_000)
        require(draft.payload.hasAnySecret()) { "凭证内容不能为空" }

        val existing = draft.id.trim().takeIf(String::isNotBlank)?.let { dao().findById(it) }
        val id = existing?.id ?: draft.id.trim().takeIf { VAULT_ID.matches(it) }
            ?: ("vault-" + UUID.randomUUID().toString().lowercase(Locale.ROOT))
        val now = System.currentTimeMillis()
        val sanitizedPayload = sanitizePayload(draft.payload)
        require(sanitizedPayload.hasAnySecret()) { "凭证内容无效" }
        val cookieCount = if (draft.cookieCount > 0) draft.cookieCount else countCookies(sanitizedPayload.cookies)
        val encodedJson = encodePayload(sanitizedPayload)
        val encrypted = cipher.encrypt(id, normalizedHost, encodedJson)

        val entity = CredentialVaultEntity(
            id = id,
            label = label,
            kind = kind,
            host = normalizedHost,
            originUrl = originUrl,
            username = username,
            encryptedPayload = encrypted,
            cookieCount = cookieCount.coerceAtLeast(0),
            notes = notes,
            createdAt = existing?.createdAt ?: now,
            updatedAt = now,
            lastUsedAt = existing?.lastUsedAt ?: 0L,
        )
        dao().upsert(entity)
        return toModel(entity)
    }

    fun delete(id: String): Boolean {
        val clean = id.trim()
        if (clean.isEmpty()) return false
        return dao().deleteById(clean) > 0
    }

    fun readPayload(id: String): CredentialVaultPayload? {
        val entity = dao().findById(id.trim()) ?: return null
        val decrypted = cipher.decrypt(entity.id, entity.host, entity.encryptedPayload)
        return decodePayload(decrypted)
    }

    fun inspectMetadata(id: String): CredentialVaultInspection? {
        val entity = dao().findById(id.trim()) ?: return null
        val payload = runCatching {
            decodePayload(cipher.decrypt(entity.id, entity.host, entity.encryptedPayload))
        }.getOrNull()
        return CredentialVaultInspection(
            entry = toModel(entity),
            hasCookies = !payload?.cookies.isNullOrBlank(),
            hasAuthorization = !payload?.authorization.isNullOrBlank(),
            hasBearerToken = !payload?.bearerToken.isNullOrBlank(),
            hasPassword = !payload?.password.isNullOrBlank(),
            headerNames = payload?.headers?.keys?.sorted().orEmpty(),
            storageTokenKeys = payload?.storageTokens?.keys?.sorted().orEmpty(),
            secretReadable = payload != null,
        )
    }

    fun revision(id: String): String? {
        val entity = dao().findById(id.trim()) ?: return null
        val material = "${entity.id}\u0000${entity.host}\u0000${entity.updatedAt}\u0000${entity.encryptedPayload}"
        return "vault:" + MessageDigest.getInstance("SHA-256")
            .digest(material.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it.toInt() and 0xff) }
    }

    fun matchesUrl(id: String, url: String): Boolean {
        val targetHost = normalizeHost(url)
        if (targetHost.isEmpty()) return false
        val entity = dao().findById(id.trim()) ?: return false
        return hostMatches(entity.host, targetHost)
    }

    /**
     * Resolves `Cookie` / `Authorization` / custom headers ONLY when the entry's bound host
     * matches [url]'s host or parent domain, preventing cross-domain credential leakage.
     */
    fun resolveRequestHeadersForUrl(
        url: String,
        entryId: String? = null,
    ): Map<String, String> {
        val targetHost = normalizeHost(url)
        if (targetHost.isEmpty()) return emptyMap()
        val matched = if (!entryId.isNullOrBlank()) {
            dao().findById(entryId.trim())?.takeIf { hostMatches(it.host, targetHost) }
        } else {
            dao().listAll()
                .filter { hostMatches(it.host, targetHost) }
                .sortedWith(
                    compareByDescending<CredentialVaultEntity> { it.host == targetHost }
                        .thenByDescending { it.kind == CredentialVaultKind.WEB_SESSION }
                        .thenByDescending { it.updatedAt },
                )
                .firstOrNull()
        } ?: return emptyMap()

        val payload = decodePayload(cipher.decrypt(matched.id, matched.host, matched.encryptedPayload))
        val headers = linkedMapOf<String, String>()
        payload.headers.forEach { (name, value) ->
            if (isSafeHeaderName(name) && isSafeHeaderValue(value) &&
                name.uppercase(Locale.ROOT) !in FORBIDDEN_TRANSPORT_HEADERS
            ) {
                headers[name] = value
            }
        }
        if (payload.cookies.isNotBlank() && isSafeHeaderValue(payload.cookies)) {
            headers["Cookie"] = payload.cookies
        }
        val authValue = when {
            payload.authorization.isNotBlank() -> payload.authorization
            payload.bearerToken.isNotBlank() -> "Bearer ${payload.bearerToken}"
            else -> resolveStorageAuthorization(payload.storageTokens)
        }
        if (!authValue.isNullOrBlank() && isSafeHeaderValue(authValue)) {
            headers["Authorization"] = authValue
        }
        if (headers.isNotEmpty()) {
            runCatching { dao().markUsed(matched.id, System.currentTimeMillis()) }
        }
        return headers
    }

    private fun resolveStorageAuthorization(storageTokens: Map<String, String>): String? {
        if (storageTokens.isEmpty()) return null
        val explicitAuth = storageTokens.entries.firstOrNull { (k, v) ->
            k.equals("authorization", ignoreCase = true) && v.isNotBlank()
        }?.value
        if (!explicitAuth.isNullOrBlank()) {
            return if (explicitAuth.startsWith("Bearer ", ignoreCase = true) ||
                explicitAuth.startsWith("Basic ", ignoreCase = true) ||
                explicitAuth.startsWith("Token ", ignoreCase = true)
            ) explicitAuth else "Bearer $explicitAuth"
        }
        val tokenValue = storageTokens.entries.firstOrNull { (k, v) ->
            val lower = k.lowercase(Locale.ROOT)
            (lower == "access_token" || lower == "accesstoken" || lower == "auth_token" ||
                lower == "authtoken" || lower == "jwt" || lower == "token") && v.isNotBlank()
        }?.value ?: return null
        return if (tokenValue.startsWith("Bearer ", ignoreCase = true)) tokenValue else "Bearer $tokenValue"
    }

    private fun sanitizePayload(raw: CredentialVaultPayload): CredentialVaultPayload {
        val cleanHeaders = linkedMapOf<String, String>()
        raw.headers.forEach { (k, v) ->
            val key = k.trim()
            val value = v.trim()
            if (key.isNotEmpty() && value.isNotEmpty() && isSafeHeaderName(key) &&
                isSafeHeaderValue(value) && key.uppercase(Locale.ROOT) !in FORBIDDEN_TRANSPORT_HEADERS &&
                cleanHeaders.size < MAX_CUSTOM_HEADERS
            ) {
                cleanHeaders[key] = value
            }
        }
        val cleanStorage = linkedMapOf<String, String>()
        raw.storageTokens.forEach { (k, v) ->
            val key = k.trim().take(128)
            val value = v.trim().take(8_192)
            if (key.isNotEmpty() && value.isNotEmpty() && isSafeHeaderValue(value) &&
                cleanStorage.size < MAX_STORAGE_KEYS
            ) {
                cleanStorage[key] = value
            }
        }
        return CredentialVaultPayload(
            cookies = raw.cookies.trim().take(MAX_COOKIE_LENGTH).takeIf(::isSafeHeaderValue).orEmpty(),
            authorization = raw.authorization.trim().take(8_192).takeIf(::isSafeHeaderValue).orEmpty(),
            password = raw.password.take(4_096),
            bearerToken = raw.bearerToken.trim().take(8_192).takeIf(::isSafeHeaderValue).orEmpty(),
            headers = cleanHeaders,
            storageTokens = cleanStorage,
        )
    }

    private fun encodePayload(payload: CredentialVaultPayload): String = JSONObject()
        .put("cookies", payload.cookies)
        .put("authorization", payload.authorization)
        .put("password", payload.password)
        .put("bearerToken", payload.bearerToken)
        .put("headers", JSONObject(payload.headers))
        .put("storageTokens", JSONObject(payload.storageTokens))
        .toString()

    private fun decodePayload(raw: String): CredentialVaultPayload {
        val json = runCatching { JSONObject(raw) }.getOrElse { throw CredentialVaultUnavailable() }
        val headersObj = json.optJSONObject("headers")
        val headers = linkedMapOf<String, String>()
        headersObj?.keys()?.forEach { key ->
            headersObj.optString(key).takeIf(String::isNotBlank)?.let { headers[key] = it }
        }
        val storageObj = json.optJSONObject("storageTokens")
        val storage = linkedMapOf<String, String>()
        storageObj?.keys()?.forEach { key ->
            storageObj.optString(key).takeIf(String::isNotBlank)?.let { storage[key] = it }
        }
        return CredentialVaultPayload(
            cookies = json.optString("cookies"),
            authorization = json.optString("authorization"),
            password = json.optString("password"),
            bearerToken = json.optString("bearerToken"),
            headers = headers,
            storageTokens = storage,
        )
    }

    private fun sanitizeOriginUrl(raw: String, normalizedHost: String): String {
        val trimmed = raw.trim().take(2_048)
        if (trimmed.isEmpty()) return "https://$normalizedHost"
        val uri = runCatching { URI(trimmed) }.getOrNull() ?: return "https://$normalizedHost"
        val scheme = uri.scheme?.lowercase(Locale.ROOT)
        return if (scheme == "http" || scheme == "https") trimmed else "https://$normalizedHost"
    }

    private fun toModel(entity: CredentialVaultEntity): CredentialVaultEntry = CredentialVaultEntry(
        id = entity.id,
        label = entity.label,
        kind = entity.kind,
        host = entity.host,
        originUrl = entity.originUrl,
        username = entity.username,
        cookieCount = entity.cookieCount,
        notes = entity.notes,
        createdAt = entity.createdAt,
        updatedAt = entity.updatedAt,
        lastUsedAt = entity.lastUsedAt,
    )

    companion object {
        private val VAULT_ID = Regex("[a-zA-Z0-9][a-zA-Z0-9._-]{0,127}")
        private val SAFE_HEADER_NAME = Regex("[A-Za-z0-9!#$%&'*+.^_`|~-]{1,64}")
        private val FORBIDDEN_TRANSPORT_HEADERS = setOf(
            "HOST",
            "CONTENT-LENGTH",
            "TRANSFER-ENCODING",
            "CONNECTION",
            "PROXY-AUTHORIZATION",
        )
        private const val MAX_CUSTOM_HEADERS = 32
        private const val MAX_STORAGE_KEYS = 32
        private const val MAX_COOKIE_LENGTH = 32_768

        fun normalizeHost(raw: String): String {
            val trimmed = raw.trim()
            if (trimmed.isEmpty() || trimmed.any(Char::isISOControl)) return ""
            val candidate = if ("://" in trimmed) trimmed else "https://$trimmed"
            val host = runCatching { URI(candidate).host }.getOrNull()
                ?: trimmed.substringBefore('/').substringBefore('?').substringBefore('#').substringBefore(':')
            return host.trim()
                .trimEnd('.')
                .removePrefix("[")
                .removeSuffix("]")
                .lowercase(Locale.ROOT)
        }

        fun hostMatches(boundHost: String, targetHost: String): Boolean {
            val bound = normalizeHost(boundHost)
            val target = normalizeHost(targetHost)
            if (bound.isEmpty() || target.isEmpty()) return false
            if (target == bound) return true
            if (isIpLiteral(bound) || isIpLiteral(target)) return false
            if ('.' !in bound) return false
            return target.endsWith(".$bound")
        }

        fun countCookies(cookieHeader: String): Int =
            cookieHeader.split(';')
                .map(String::trim)
                .count { it.contains('=') && it.substringBefore('=').isNotBlank() }

        fun mergeCookieStrings(vararg cookieStrings: String?): String {
            val merged = linkedMapOf<String, String>()
            cookieStrings.forEach { raw ->
                if (raw.isNullOrBlank()) return@forEach
                raw.split(';').forEach { part ->
                    val trimmed = part.trim()
                    val eq = trimmed.indexOf('=')
                    if (eq > 0) {
                        val name = trimmed.substring(0, eq).trim()
                        val value = trimmed.substring(eq + 1).trim()
                        if (name.isNotEmpty() && isSafeHeaderValue(name) && isSafeHeaderValue(value)) {
                            merged[name] = value
                        }
                    }
                }
            }
            return merged.entries.joinToString("; ") { "${it.key}=${it.value}" }
        }

        private fun isIpLiteral(host: String): Boolean =
            ':' in host || host.all { it in '0'..'9' || it == '.' }

        private fun isSafeHeaderName(name: String): Boolean = SAFE_HEADER_NAME.matches(name)

        private fun isSafeHeaderValue(value: String): Boolean =
            value.none { it == '\r' || it == '\n' || it == '\u0000' }
    }
}

private class CredentialVaultCipher(
    private val keyProvider: (create: Boolean) -> SecretKey,
) {
    fun encrypt(entryId: String, host: String, plaintext: String): String {
        if (plaintext.isEmpty()) return ""
        return protected {
            val aad = aad(entryId, host)
            val bytes = plaintext.toByteArray(Charsets.UTF_8)
            try {
                require(bytes.size <= MAX_PLAINTEXT_BYTES)
                val cipher = Cipher.getInstance(TRANSFORMATION)
                cipher.init(Cipher.ENCRYPT_MODE, keyProvider(true))
                require(cipher.iv.size == IV_BYTES)
                cipher.updateAAD(aad)
                val encrypted = cipher.doFinal(bytes)
                PREFIX + Base64.getEncoder().encodeToString(cipher.iv + encrypted)
            } finally {
                bytes.fill(0)
                aad.fill(0)
            }
        }
    }

    fun decrypt(entryId: String, host: String, ciphertext: String): String {
        if (ciphertext.isEmpty()) return ""
        return protected {
            val aad = aad(entryId, host)
            require(ciphertext.startsWith(PREFIX) && ciphertext.length <= MAX_ENCODED_CHARS)
            val payload = Base64.getDecoder().decode(ciphertext.substring(PREFIX.length))
            try {
                require(payload.size in (IV_BYTES + TAG_BYTES + 1)..MAX_PAYLOAD_BYTES)
                val cipher = Cipher.getInstance(TRANSFORMATION)
                cipher.init(Cipher.DECRYPT_MODE, keyProvider(false), GCMParameterSpec(TAG_BITS, payload, 0, IV_BYTES))
                cipher.updateAAD(aad)
                val bytes = cipher.doFinal(payload, IV_BYTES, payload.size - IV_BYTES)
                try {
                    require(bytes.size in 1..MAX_PLAINTEXT_BYTES)
                    Charsets.UTF_8.newDecoder()
                        .onMalformedInput(CodingErrorAction.REPORT)
                        .onUnmappableCharacter(CodingErrorAction.REPORT)
                        .decode(ByteBuffer.wrap(bytes))
                        .toString()
                } finally {
                    bytes.fill(0)
                }
            } finally {
                payload.fill(0)
                aad.fill(0)
            }
        }
    }

    private fun aad(entryId: String, host: String): ByteArray {
        require(entryId.isNotBlank() && host.isNotBlank())
        return ("nexo-credential-vault-v1\u0000$entryId\u0000$host").toByteArray(Charsets.UTF_8)
    }

    private inline fun <T> protected(block: () -> T): T = try {
        block()
    } catch (_: Exception) {
        throw CredentialVaultUnavailable()
    }

    companion object {
        private const val PREFIX = "nexo:vault:v1:"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val IV_BYTES = 12
        private const val TAG_BITS = 128
        private const val TAG_BYTES = TAG_BITS / 8
        private const val MAX_PLAINTEXT_BYTES = 131_072
        private const val MAX_PAYLOAD_BYTES = IV_BYTES + TAG_BYTES + MAX_PLAINTEXT_BYTES
        private const val MAX_ENCODED_CHARS = PREFIX.length + ((MAX_PAYLOAD_BYTES + 2) / 3) * 4
    }
}

private val vaultKeyStoreLock = Any()

private fun vaultSecretKey(create: Boolean): SecretKey = synchronized(vaultKeyStoreLock) {
    val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
    val alias = "nexo_credential_vault_v1"
    (keyStore.getKey(alias, null) as? SecretKey)?.let { return@synchronized it }
    check(create) { "Credential vault key unavailable" }
    KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
        init(
            KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setKeySize(256)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setRandomizedEncryptionRequired(true)
                .build(),
        )
        generateKey()
    }
}
