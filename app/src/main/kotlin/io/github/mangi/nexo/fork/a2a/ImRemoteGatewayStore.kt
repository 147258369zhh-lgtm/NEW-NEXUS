package io.github.mangi.nexo.fork.a2a

import android.content.Context
import android.content.SharedPreferences
import java.net.URI
import java.security.SecureRandom
import java.util.Base64
import kotlin.math.abs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map

internal enum class ImGatewayChannel(val wireValue: String, val labelZh: String) {
    FEISHU("feishu", "飞书"),
    TELEGRAM("telegram", "Telegram"),
    WEBHOOK("webhook", "Webhook"),
    ;

    val secretAlias: String get() = "im-gw-secret-$wireValue"

    companion object {
        fun fromWireValue(value: String?): ImGatewayChannel? =
            if (value.isNullOrBlank()) null
            else entries.firstOrNull {
                it.wireValue.equals(value.trim(), ignoreCase = true) ||
                    it.name.equals(value.trim(), ignoreCase = true)
            }
    }
}

internal data class ImGatewayConfigSnapshot(
    val enabled: Boolean = false,
    val activeChannel: ImGatewayChannel = ImGatewayChannel.WEBHOOK,
    val enabledChannels: Set<ImGatewayChannel> = emptySet(),
    val allowedSendersByChannel: Map<ImGatewayChannel, Set<String>> = emptyMap(),
    val allowedChatsByChannel: Map<ImGatewayChannel, Set<String>> = emptyMap(),
    val outboundWebhookUrl: String? = null,
    val artifactRelayEnabled: Boolean = false,
    val configuredSecretChannels: Set<ImGatewayChannel> = emptySet(),
) {
    val totalAllowlistedSenders: Int get() = allowedSendersByChannel.values.sumOf { it.size }
    fun allowedSenders(channel: ImGatewayChannel): Set<String> = allowedSendersByChannel[channel].orEmpty()
    fun allowedChats(channel: ImGatewayChannel): Set<String> = allowedChatsByChannel[channel].orEmpty()
    fun isChannelEnabled(channel: ImGatewayChannel): Boolean = enabled && channel in enabledChannels
    fun hasVerificationSecret(channel: ImGatewayChannel): Boolean = channel in configuredSecretChannels

    /** Fail-closed allowlist: sender must match; if chats are configured, chat must also match. */
    fun isSenderAllowed(channel: ImGatewayChannel, senderId: String, chatId: String? = null): Boolean {
        val cleanSender = senderId.trim()
        if (cleanSender.isEmpty()) return false
        val senders = allowedSendersByChannel[channel].orEmpty()
        if (senders.isEmpty() || cleanSender !in senders) return false
        val chats = allowedChatsByChannel[channel].orEmpty()
        if (chats.isEmpty()) return true
        val cleanChat = chatId?.trim().orEmpty()
        return cleanChat.isNotEmpty() && cleanChat in chats
    }
}

internal sealed interface ImReplayCheckResult {
    data object Accepted : ImReplayCheckResult
    data class Rejected(val code: String, val message: String) : ImReplayCheckResult
}

/** Bounded thread-safe replay-nonce cache enforcing a ±300s (5-minute) timestamp window. */
internal class ImReplayNonceCache(
    private val maxSkewSeconds: Long = DEFAULT_WINDOW_SECONDS,
    private val maxEntries: Int = DEFAULT_MAX_ENTRIES,
    private val clockSeconds: () -> Long = { System.currentTimeMillis() / 1_000L },
) {
    init {
        require(maxSkewSeconds in 1L..3_600L) { "maxSkewSeconds must be in 1..3600" }
        require(maxEntries in 16..65_536) { "maxEntries must be in 16..65536" }
    }

    private val lock = Any()
    private val seen = LinkedHashMap<String, Long>(minOf(maxEntries, 256))

    fun checkAndRecord(channel: ImGatewayChannel, timestampSeconds: Long, nonce: String): ImReplayCheckResult {
        val cleanNonce = nonce.trim()
        if (cleanNonce.length !in MIN_NONCE_LENGTH..MAX_NONCE_LENGTH) {
            return ImReplayCheckResult.Rejected(CODE_INVALID_NONCE, "Invalid replay nonce length")
        }
        val nowSeconds = clockSeconds()
        if (timestampSeconds <= 0L || abs(nowSeconds - timestampSeconds) > maxSkewSeconds) {
            return ImReplayCheckResult.Rejected(
                CODE_TIMESTAMP_OUT_OF_WINDOW,
                "Request timestamp outside allowed ±${maxSkewSeconds}s window",
            )
        }
        val key = "${channel.wireValue}\u0000$cleanNonce"
        val expiresAt = timestampSeconds + maxSkewSeconds
        synchronized(lock) {
            val existing = seen[key]
            if (existing != null) {
                if (existing >= nowSeconds) {
                    return ImReplayCheckResult.Rejected(CODE_REPLAY_DETECTED, "Duplicate IM message/nonce rejected")
                }
                seen.remove(key)
            }
            if (seen.size >= maxEntries) {
                val it = seen.entries.iterator()
                while (it.hasNext()) if (it.next().value < nowSeconds) it.remove()
            }
            while (seen.size >= maxEntries) {
                val eldest = seen.keys.firstOrNull() ?: break
                seen.remove(eldest)
            }
            seen[key] = expiresAt
        }
        return ImReplayCheckResult.Accepted
    }

    fun size(): Int = synchronized(lock) { seen.size }
    fun clear() = synchronized(lock) { seen.clear() }

    companion object {
        const val DEFAULT_WINDOW_SECONDS: Long = 300L
        const val DEFAULT_MAX_ENTRIES: Int = 4_096
        const val MIN_NONCE_LENGTH: Int = 4
        const val MAX_NONCE_LENGTH: Int = 160
        const val CODE_INVALID_NONCE: String = "IM_REPLAY_INVALID_NONCE"
        const val CODE_TIMESTAMP_OUT_OF_WINDOW: String = "IM_TIMESTAMP_OUT_OF_WINDOW"
        const val CODE_REPLAY_DETECTED: String = "IM_REPLAY_DETECTED"
    }
}

internal interface ImGatewayConfigProvider {
    fun snapshot(): ImGatewayConfigSnapshot
    fun loadVerificationSecret(channel: ImGatewayChannel): String?
    fun checkAndRecordReplay(channel: ImGatewayChannel, timestampSeconds: Long, nonce: String): ImReplayCheckResult
}

internal class InMemoryImGatewayConfigProvider(
    initialSnapshot: ImGatewayConfigSnapshot = ImGatewayConfigSnapshot(),
    initialSecrets: Map<ImGatewayChannel, String> = emptyMap(),
    private val replayCache: ImReplayNonceCache = ImReplayNonceCache(),
) : ImGatewayConfigProvider {
    @Volatile private var currentSnapshot: ImGatewayConfigSnapshot = initialSnapshot
    private val secrets = LinkedHashMap<ImGatewayChannel, String>(initialSecrets)

    @Synchronized
    fun update(snapshot: ImGatewayConfigSnapshot) {
        currentSnapshot = snapshot.copy(configuredSecretChannels = secrets.keys.toSet())
    }

    @Synchronized
    fun setSecret(channel: ImGatewayChannel, secret: String?) {
        val clean = secret?.trim().orEmpty()
        if (clean.isEmpty()) secrets.remove(channel) else secrets[channel] = clean
        currentSnapshot = currentSnapshot.copy(configuredSecretChannels = secrets.keys.toSet())
    }

    @Synchronized
    override fun snapshot(): ImGatewayConfigSnapshot =
        currentSnapshot.copy(configuredSecretChannels = secrets.keys.toSet())

    @Synchronized
    override fun loadVerificationSecret(channel: ImGatewayChannel): String? =
        secrets[channel]?.takeIf(String::isNotBlank)

    override fun checkAndRecordReplay(channel: ImGatewayChannel, timestampSeconds: Long, nonce: String) =
        replayCache.checkAndRecord(channel, timestampSeconds, nonce)
}

/**
 * Cross-process config & Keystore-backed secret store for Remote IM Gateway.
 * Mirrors [A2AInboundConfigStore] so the UI process and isolated `:a2a` process stay synchronized
 * without referencing main-process repositories, DataStore, or Room databases.
 */
internal class ImRemoteGatewayStore(
    context: Context,
    private val secrets: A2ASecretStore = A2ASecretStore(context.applicationContext ?: context),
    private val replayCache: ImReplayNonceCache = ImReplayNonceCache(),
    private val clock: () -> Long = System::currentTimeMillis,
) : ImGatewayConfigProvider {
    private val appContext = context.applicationContext ?: context
    private val store = A2ACrossProcessPrefs(appContext, PREFERENCES_NAME)

    fun observe(): Flow<ImGatewayConfigSnapshot> = callbackFlow {
        val preferences = store.freshPreferences()
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> trySend(Unit) }
        preferences.registerOnSharedPreferenceChangeListener(listener)
        trySend(Unit)
        awaitClose { preferences.unregisterOnSharedPreferenceChangeListener(listener) }
    }.conflate().map { snapshot() }.flowOn(Dispatchers.IO)

    override fun snapshot(): ImGatewayConfigSnapshot {
        val values = store.readAll()
        val activeChannel = ImGatewayChannel.fromWireValue(values[KEY_ACTIVE_CHANNEL] as? String)
            ?: ImGatewayChannel.WEBHOOK
        val enabledChannels = parseChannelCsv(values[KEY_ENABLED_CHANNELS] as? String)
            .mapNotNull(ImGatewayChannel::fromWireValue).toSet()
        val sendersByChannel = LinkedHashMap<ImGatewayChannel, Set<String>>()
        val chatsByChannel = LinkedHashMap<ImGatewayChannel, Set<String>>()
        val secretChannels = LinkedHashSet<ImGatewayChannel>()
        for (channel in ImGatewayChannel.entries) {
            @Suppress("UNCHECKED_CAST")
            val senders = (values[sendersKey(channel)] as? Set<String>).orEmpty()
                .map(String::trim).filter(String::isNotEmpty).toSet()
            if (senders.isNotEmpty()) sendersByChannel[channel] = senders
            @Suppress("UNCHECKED_CAST")
            val chats = (values[chatsKey(channel)] as? Set<String>).orEmpty()
                .map(String::trim).filter(String::isNotEmpty).toSet()
            if (chats.isNotEmpty()) chatsByChannel[channel] = chats
            if (!secrets.encryptedSnapshot(channel.secretAlias).isNullOrBlank()) secretChannels += channel
        }
        return ImGatewayConfigSnapshot(
            enabled = values[KEY_ENABLED] as? Boolean ?: false,
            activeChannel = activeChannel,
            enabledChannels = enabledChannels,
            allowedSendersByChannel = sendersByChannel,
            allowedChatsByChannel = chatsByChannel,
            outboundWebhookUrl = (values[KEY_OUTBOUND_WEBHOOK_URL] as? String)?.takeIf(::isValidOutboundWebhookUrl),
            artifactRelayEnabled = values[KEY_ARTIFACT_RELAY_ENABLED] as? Boolean ?: false,
            configuredSecretChannels = secretChannels,
        )
    }

    fun setEnabled(enabled: Boolean) = commit {
        putBoolean(KEY_ENABLED, enabled)
        if (enabled && parseChannelCsv(getString(KEY_ENABLED_CHANNELS)).isEmpty()) {
            val active = ImGatewayChannel.fromWireValue(getString(KEY_ACTIVE_CHANNEL)) ?: ImGatewayChannel.WEBHOOK
            putString(KEY_ENABLED_CHANNELS, active.wireValue)
        }
    }

    fun setActiveChannel(channel: ImGatewayChannel) = commit { putString(KEY_ACTIVE_CHANNEL, channel.wireValue) }

    fun setChannelEnabled(channel: ImGatewayChannel, enabled: Boolean) = commit {
        val current = parseChannelCsv(getString(KEY_ENABLED_CHANNELS)).toMutableSet()
        if (enabled) current += channel.wireValue else current -= channel.wireValue
        putString(KEY_ENABLED_CHANNELS, current.sorted().joinToString(","))
    }

    fun setAllowedSenders(channel: ImGatewayChannel, senderIds: Set<String>) =
        commit { putStringSet(sendersKey(channel), sanitizeIds(senderIds)) }

    fun addAllowedSender(channel: ImGatewayChannel, senderId: String) {
        val clean = sanitizeSingleId(senderId) ?: return
        setAllowedSenders(channel, snapshot().allowedSenders(channel) + clean)
    }

    fun removeAllowedSender(channel: ImGatewayChannel, senderId: String) {
        setAllowedSenders(channel, snapshot().allowedSenders(channel) - senderId.trim())
    }

    fun setAllowedChats(channel: ImGatewayChannel, chatIds: Set<String>) =
        commit { putStringSet(chatsKey(channel), sanitizeIds(chatIds)) }

    fun setOutboundWebhookUrl(url: String?) {
        val trimmed = url?.trim().takeIf { !it.isNullOrEmpty() }
        require(trimmed == null || isValidOutboundWebhookUrl(trimmed)) { "Outbound webhook URL must be valid HTTPS" }
        commit {
            if (trimmed == null) remove(KEY_OUTBOUND_WEBHOOK_URL) else putString(KEY_OUTBOUND_WEBHOOK_URL, trimmed)
        }
    }

    fun setArtifactRelayEnabled(enabled: Boolean) = commit { putBoolean(KEY_ARTIFACT_RELAY_ENABLED, enabled) }

    fun setVerificationSecret(channel: ImGatewayChannel, secret: String?) {
        val trimmed = secret?.trim().orEmpty()
        if (trimmed.isEmpty()) {
            secrets.delete(channel.secretAlias)
        } else {
            require(trimmed.length in MIN_SECRET_LENGTH..MAX_SECRET_LENGTH) {
                "Verification secret length must be in $MIN_SECRET_LENGTH..$MAX_SECRET_LENGTH"
            }
            secrets.save(channel.secretAlias, trimmed)
        }
        commit { putLong(KEY_SECRETS_UPDATED_AT, clock()) }
    }

    fun rotateVerificationSecret(channel: ImGatewayChannel): String {
        val generated = Base64.getUrlEncoder().withoutPadding()
            .encodeToString(ByteArray(32).also(SecureRandom()::nextBytes))
        setVerificationSecret(channel, generated)
        return generated
    }

    override fun loadVerificationSecret(channel: ImGatewayChannel): String? =
        runCatching { secrets.load(channel.secretAlias) }.getOrNull()?.takeIf(String::isNotBlank)

    override fun checkAndRecordReplay(channel: ImGatewayChannel, timestampSeconds: Long, nonce: String) =
        replayCache.checkAndRecord(channel, timestampSeconds, nonce)

    private fun commit(edit: A2ACrossProcessPrefs.MutableSnapshot.() -> Unit) {
        check(store.mutate(edit)) { "IM gateway settings were not saved" }
    }

    companion object {
        internal const val PREFERENCES_NAME: String = "nexo_im_remote_gateway"
        private const val KEY_ENABLED = "enabled"
        private const val KEY_ACTIVE_CHANNEL = "active_channel"
        private const val KEY_ENABLED_CHANNELS = "enabled_channels"
        private const val KEY_OUTBOUND_WEBHOOK_URL = "outbound_webhook_url"
        private const val KEY_ARTIFACT_RELAY_ENABLED = "artifact_relay_enabled"
        private const val KEY_SECRETS_UPDATED_AT = "secrets_updated_at"
        private const val MIN_SECRET_LENGTH = 8
        private const val MAX_SECRET_LENGTH = 256
        private const val MAX_ALLOWLIST_ENTRIES = 64

        private fun sendersKey(channel: ImGatewayChannel): String = "senders_${channel.wireValue}"
        private fun chatsKey(channel: ImGatewayChannel): String = "chats_${channel.wireValue}"

        private fun parseChannelCsv(raw: String?): Set<String> =
            raw.orEmpty().split(',').map(String::trim).filter(String::isNotEmpty).toCollection(LinkedHashSet())

        private fun sanitizeSingleId(raw: String): String? =
            raw.trim().take(128).takeIf { it.isNotEmpty() && !it.any(Char::isISOControl) }

        private fun sanitizeIds(raw: Set<String>): Set<String> =
            raw.asSequence().mapNotNull(::sanitizeSingleId).take(MAX_ALLOWLIST_ENTRIES).toCollection(LinkedHashSet())

        internal fun isValidOutboundWebhookUrl(url: String): Boolean = runCatching {
            val uri = URI(url)
            val host = uri.host?.trim().orEmpty()
            val schemeOk = uri.scheme == "https" ||
                (uri.scheme == "http" && (host == "127.0.0.1" || host.equals("localhost", ignoreCase = true)))
            schemeOk && host.isNotEmpty() && uri.userInfo == null && uri.fragment == null
        }.getOrDefault(false)
    }
}
