package io.github.mangi.nexo.fork.a2a

import okhttp3.Dns
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.net.InetAddress

/** Enforces the user's manual endpoint allowlist and protects the client from SSRF/DNS rebinding. */
internal data class A2APeerPolicy(
    val allowedHosts: Set<String>,
    val allowHttpForDebug: Boolean = false,
    val allowPrivateNetwork: Boolean = false,
    val approvedA2AOrigin: HttpUrl? = null,
) {
    init {
        require(allowedHosts.all(::isValidAllowlistEntry)) {
            "A2A allowlists may only contain exact host names or *.suffix entries"
        }
    }

    fun validateUrl(rawUrl: String): HttpUrl {
        val url = rawUrl.toHttpUrlOrNull()
            ?: throw A2AProtocolException("Invalid A2A URL")
        if (!allowHttpForDebug && url.scheme != "https") {
            throw A2AProtocolException("A2A endpoints must use HTTPS")
        }
        if (url.username.isNotEmpty() || url.password.isNotEmpty()) {
            throw A2AProtocolException("Credentials must not be embedded in A2A URLs")
        }
        requireAllowedHost(url.host)
        return url
    }

    fun validateA2AUrl(rawUrl: String): HttpUrl {
        val origin = approvedA2AOrigin ?: throw A2AProtocolException("A2A connection has no approved origin")
        val url = rawUrl.toHttpUrlOrNull() ?: throw A2AProtocolException("Invalid A2A URL")
        if (url.username.isNotEmpty() || url.password.isNotEmpty() || url.fragment != null) {
            throw A2AProtocolException("A2A URLs must not contain credentials or fragments")
        }
        if (!url.hasSameA2AOrigin(origin)) throw A2AProtocolException("A2A URL does not match the approved origin")
        if (url.scheme != "https" && !url.host.isNumericA2ALoopback()) {
            throw A2AProtocolException("Remote A2A endpoints must use HTTPS")
        }
        // OkHttp may handle numeric hosts without invoking the configured DNS resolver.
        url.host.numericAddress()?.let { requireA2AAddressScope(url.host, listOf(it)) }
        return url
    }

    fun a2aDns(delegate: Dns = Dns.SYSTEM): Dns = object : Dns {
        override fun lookup(hostname: String): List<InetAddress> {
            val origin = approvedA2AOrigin ?: throw A2AProtocolException("A2A connection has no approved origin")
            if (hostname != origin.host) throw A2AProtocolException("A2A DNS host does not match the approved origin")
            val addresses = hostname.numericAddress()?.let(::listOf) ?: delegate.lookup(hostname)
            requireA2AAddressScope(hostname, addresses)
            return addresses
        }
    }

    fun requireAllowedHost(host: String) {
        val normalized = host.trimEnd('.').lowercase()
        val allowed = allowedHosts.any { entry ->
            when {
                entry.startsWith("*.") -> normalized != entry.removePrefix("*.") &&
                    normalized.endsWith(entry.removePrefix("*"))
                else -> normalized == entry
            }
        }
        if (!allowed) throw A2AProtocolException("A2A host is not on the manual allowlist")
    }

    fun secureDns(delegate: Dns = Dns.SYSTEM): Dns = object : Dns {
        override fun lookup(hostname: String): List<InetAddress> {
            requireAllowedHost(hostname)
            val addresses = delegate.lookup(hostname)
            if (!allowPrivateNetwork && addresses.any(::isForbiddenAddress)) {
                throw A2AProtocolException("A2A host resolved to a private, loopback, link-local or metadata address")
            }
            return addresses
        }
    }

    private fun isValidAllowlistEntry(value: String): Boolean {
        val normalized = value.trim().lowercase()
        if (normalized.isBlank() || normalized.contains('/')) return false
        if (normalized.contains(':')) return normalized.numericAddress() != null
        if (normalized.startsWith("*.")) {
            val suffix = normalized.removePrefix("*.")
            return suffix.isNotEmpty() && suffix.split('.').all(::isValidLabel)
        }
        return normalized.split('.').all(::isValidLabel)
    }

    private fun isValidLabel(label: String): Boolean =
        label.length in 1..63 && label.first().isLetterOrDigit() && label.last().isLetterOrDigit() &&
            label.all { it.isLetterOrDigit() || it == '-' }
}

internal fun HttpUrl.hasSameA2AOrigin(other: HttpUrl): Boolean =
    scheme == other.scheme && host == other.host && port == other.port

private fun String.numericAddress(): InetAddress? {
    if (!contains(':') && !all { it.isDigit() || it == '.' }) return null
    if (!contains(':') && count { it == '.' } != 3) return null
    if (contains('%')) return null
    return runCatching { InetAddress.getByName(this) }.getOrNull()
}

private fun String.isNumericA2ALoopback(): Boolean = this in setOf("127.0.0.1", "::1")

private fun requireA2AAddressScope(host: String, addresses: List<InetAddress>) {
    val expected = host.removeSuffix(".")
    val literal = expected.numericAddress()
    val matches: (InetAddress) -> Boolean = when {
        expected.isNumericA2ALoopback() -> { address -> address == literal }
        expected.endsWith(".ts.net") || literal?.isA2ATailnetAddress() == true -> InetAddress::isA2ATailnetAddress
        expected.endsWith(".local") || literal?.isA2ALanAddress() == true -> InetAddress::isA2ALanAddress
        else -> { address -> !isForbiddenAddress(address) }
    }
    if (addresses.isEmpty() || addresses.any { !matches(it) || (literal != null && it != literal) }) {
        throw A2AProtocolException("A2A host resolved outside its approved address scope")
    }
}

private fun InetAddress.isA2ATailnetAddress(): Boolean {
    val bytes = address
    return when (bytes.size) {
        4 -> bytes[0].toInt() and 0xff == 100 && (bytes[1].toInt() and 0xff) in 64..127
        16 -> bytes.copyOfRange(0, 6).contentEquals(byteArrayOf(0xfd.toByte(), 0x7a, 0x11, 0x5c, 0xa1.toByte(), 0xe0.toByte()))
        else -> false
    }
}

private fun InetAddress.isA2ALanAddress(): Boolean = !isA2ATailnetAddress() &&
    (isSiteLocalAddress || (address.size == 16 && address[0].toInt() and 0xfe == 0xfc))

internal fun isForbiddenAddress(address: InetAddress): Boolean {
    if (
        address.isAnyLocalAddress || address.isLoopbackAddress || address.isLinkLocalAddress ||
        address.isSiteLocalAddress || address.isMulticastAddress
    ) return true
    val bytes = address.address
    if (bytes.size == 4) {
        val first = bytes[0].toInt() and 0xff
        val second = bytes[1].toInt() and 0xff
        return first == 0 || first == 10 || first == 127 ||
            (first == 100 && second in 64..127) ||
            (first == 169 && second == 254) ||
            (first == 172 && second in 16..31) ||
            (first == 192 && second == 0) ||
            (first == 192 && second == 168) ||
            (first == 198 && second in 18..19) ||
            first >= 224
    }
    if (bytes.size == 16) {
        val first = bytes[0].toInt() and 0xff
        // ::/128, ::1/128, fc00::/7, fe80::/10 and ff00::/8.
        return (first == 0xfc || (first and 0xfe) == 0xfc) ||
            (first == 0xfe && (bytes[1].toInt() and 0xc0) == 0x80) ||
            (first == 0xff) || address.isLoopbackAddress
    }
    return true
}

/** Historical URL/DNS checks are also used by DSH. A2A calls use the bound-origin methods. */
internal fun a2aPeerPolicyForManualEndpoint(rawUrl: String): A2APeerPolicy {
    val url = rawUrl.toHttpUrlOrNull() ?: throw A2AProtocolException("Invalid A2A URL")
    val localHttp = url.scheme == "http" && isLocalEndpointHost(url.host)
    if (url.scheme != "https" && !localHttp) {
        throw A2AProtocolException("Only HTTPS or an exact private-network HTTP endpoint may be used")
    }
    return A2APeerPolicy(
        allowedHosts = setOf(url.host),
        allowHttpForDebug = localHttp,
        allowPrivateNetwork = localHttp,
        approvedA2AOrigin = url,
    )
}

internal fun isLocalEndpointHost(host: String): Boolean {
    val normalized = host.trim().trimEnd('.').lowercase()
    if (normalized == "localhost" || normalized.endsWith(".local")) return true
    return runCatching { InetAddress.getAllByName(normalized).toList() }
        .getOrNull()
        ?.takeIf(List<InetAddress>::isNotEmpty)
        ?.all(::isPrivateLanAddress) == true
}

private fun isPrivateLanAddress(address: InetAddress): Boolean {
    if (address.isLoopbackAddress || address.isSiteLocalAddress) return true
    val bytes = address.address
    if (bytes.size == 4 && (bytes[0].toInt() and 0xff) == 100 && (bytes[1].toInt() and 0xff) in 64..127) return true
    return bytes.size == 16 && (bytes[0].toInt() and 0xfe) == 0xfc
}
