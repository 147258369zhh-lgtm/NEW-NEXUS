package io.github.zhh_lgtm.nexo.kernel.api

/**
 * Capability bus provider kinds unified under Nexo's single capability plane.
 */
enum class CapabilityBusKind(
    val wireValue: String,
    val hostKind: HostKind,
) {
    MCP_HTTP("mcp_http", HostKind.MCP),
    MCP_STDIO("mcp_stdio", HostKind.MCP),
    OPENAPI("openapi", HostKind.CONNECTOR),
    MAIL("mail", HostKind.CONNECTOR),
    CLOUD_DRIVE("cloud_drive", HostKind.CONNECTOR),
    GENERIC_CONNECTOR("generic_connector", HostKind.CONNECTOR),
    PLUGIN2("plugin2", HostKind.PLUGIN),
    ;

    companion object {
        fun fromWireValue(value: String?): CapabilityBusKind? {
            val normalized = value?.trim()?.lowercase().orEmpty()
            if (normalized.isEmpty()) return null
            return entries.firstOrNull {
                it.wireValue == normalized || it.name.equals(normalized, ignoreCase = true)
            }
        }
    }
}

/**
 * Authentication / secret custody modes across MCP, OpenAPI, Mail, Cloud Drive, and connectors.
 */
enum class CapabilityAuthMode(
    val wireValue: String,
    val requiresSecretCustody: Boolean,
) {
    NONE("none", false),
    BEARER("bearer", true),
    HEADER("header", true),
    OAUTH2("oauth2", true),
    MAIL_CREDENTIAL("mail_credential", true),
    CLOUD_TOKEN("cloud_token", true),
    STDIO_ENV("stdio_env", false),
    ;

    companion object {
        fun fromWireValue(value: String?): CapabilityAuthMode {
            val normalized = value?.trim()?.lowercase().orEmpty()
            return entries.firstOrNull {
                it.wireValue == normalized || it.name.equals(normalized, ignoreCase = true)
            } ?: NONE
        }
    }
}

/**
 * Unified registration entry projected into Nexo's capability directory, CLI bridge, and policy plane.
 */
data class UnifiedCapabilityRegistration(
    val registrationId: String,
    val kind: CapabilityBusKind,
    val displayName: String,
    val namespace: String,
    val authMode: CapabilityAuthMode,
    val enabled: Boolean,
    val credentialConfigured: Boolean,
    val healthStatus: String = HEALTH_UNKNOWN,
    val toolIds: List<String> = emptyList(),
    val endpointSummary: String = "",
    val metadata: Map<String, String> = emptyMap(),
) {
    init {
        require(registrationId.isNotBlank()) { "UnifiedCapabilityRegistration registrationId must not be blank" }
        require(displayName.isNotBlank()) { "UnifiedCapabilityRegistration displayName must not be blank" }
        require(NAMESPACE_PATTERN.matches(namespace)) {
            "UnifiedCapabilityRegistration namespace must match $NAMESPACE_PATTERN: $namespace"
        }
        require(healthStatus.isNotBlank()) { "UnifiedCapabilityRegistration healthStatus must not be blank" }
        require(toolIds.all { it.isNotBlank() }) { "UnifiedCapabilityRegistration toolIds must not contain blanks" }
    }

    val hostKind: HostKind
        get() = kind.hostKind

    val readyForDispatch: Boolean
        get() = enabled && (!authMode.requiresSecretCustody || credentialConfigured)

    companion object {
        const val HEALTH_READY: String = "ready"
        const val HEALTH_NEEDS_AUTH: String = "needs_auth"
        const val HEALTH_DEGRADED: String = "degraded"
        const val HEALTH_DISABLED: String = "disabled"
        const val HEALTH_UNKNOWN: String = "unknown"

        val NAMESPACE_PATTERN: Regex = Regex("^[A-Za-z0-9_.-]{1,64}$")
    }
}

/**
 * Pure-Kotlin secret custody seam unifying MCP, OAuth2, OpenAPI, Mail, Cloud Drive, and connector secrets.
 */
interface CapabilitySecretCustodian {
    fun hasSecret(alias: String): Boolean

    fun secretRevision(alias: String): String

    fun readSecret(alias: String): String?

    fun writeSecret(alias: String, secret: String)

    fun deleteSecret(alias: String): Boolean
}
