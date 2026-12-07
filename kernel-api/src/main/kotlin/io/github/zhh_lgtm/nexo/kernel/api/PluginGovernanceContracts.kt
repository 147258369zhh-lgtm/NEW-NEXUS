package io.github.zhh_lgtm.nexo.kernel.api

/**
 * Trust tier governing how a Nexo Plugin 2.0 package is audited and fenced at runtime.
 *
 * A `THIRD_PARTY_IMPORTED` plugin can never self-promote to `PERSONAL_TRUSTED`.
 */
enum class PluginTrustTier(val wireValue: String) {
    PERSONAL_TRUSTED("personal_trusted"),
    THIRD_PARTY_IMPORTED("third_party_imported"),
    ;

    val isThirdParty: Boolean
        get() = this == THIRD_PARTY_IMPORTED

    companion object {
        private val PERSONAL_SOURCE_KINDS: Set<String> = setOf(
            "dev",
            "self_built",
            "self-built",
            "showcase",
            "local_dev",
            "author",
        )

        fun fromWireValue(value: String?): PluginTrustTier {
            val normalized = value?.trim()?.lowercase().orEmpty()
            return when (normalized) {
                PERSONAL_TRUSTED.wireValue, "personal", "trusted" -> PERSONAL_TRUSTED
                else -> THIRD_PARTY_IMPORTED
            }
        }

        fun resolveFromSourceKind(sourceKind: String?): PluginTrustTier {
            val normalized = sourceKind?.trim()?.lowercase().orEmpty()
            return if (normalized in PERSONAL_SOURCE_KINDS) {
                PERSONAL_TRUSTED
            } else {
                THIRD_PARTY_IMPORTED
            }
        }

        fun canTransition(from: PluginTrustTier, to: PluginTrustTier): Boolean = when {
            from == to -> true
            from == PERSONAL_TRUSTED && to == THIRD_PARTY_IMPORTED -> true
            else -> false
        }
    }
}

enum class PluginAuditSeverity(
    val wireValue: String,
    val riskWeight: Int,
) {
    INFO("info", 0),
    WARN("warn", 10),
    HIGH("high", 30),
    CRITICAL("critical", 50),
    ;

    companion object {
        fun fromWireValue(value: String?): PluginAuditSeverity {
            val normalized = value?.trim()?.lowercase().orEmpty()
            return entries.firstOrNull { it.wireValue == normalized || it.name.equals(normalized, ignoreCase = true) }
                ?: INFO
        }
    }
}

data class PluginAuditFinding(
    val code: String,
    val severity: PluginAuditSeverity,
    val file: String,
    val line: Int? = null,
    val summary: String,
    val detail: String = "",
) {
    init {
        require(code.isNotBlank()) { "PluginAuditFinding code must not be blank" }
        require(summary.isNotBlank()) { "PluginAuditFinding summary must not be blank" }
        require(line == null || line >= 1) { "PluginAuditFinding line must be >= 1 when present" }
    }
}

data class PluginSecurityAuditReport(
    val pluginId: String,
    val version: String,
    val trustTier: PluginTrustTier,
    val declaredPermissions: List<String> = emptyList(),
    val declaredDomains: List<String> = emptyList(),
    val findings: List<PluginAuditFinding> = emptyList(),
    val riskScore: Int = 0,
    val requiresExplicitConfirmation: Boolean = trustTier.isThirdParty,
    val aiReviewSummary: String? = null,
) {
    init {
        require(pluginId.isNotBlank()) { "PluginSecurityAuditReport pluginId must not be blank" }
        require(riskScore in 0..100) { "PluginSecurityAuditReport riskScore must be in 0..100: $riskScore" }
    }

    val highOrCriticalCount: Int
        get() = findings.count { it.severity == PluginAuditSeverity.HIGH || it.severity == PluginAuditSeverity.CRITICAL }

    val hasBlockingFindings: Boolean
        get() = findings.any { it.severity == PluginAuditSeverity.CRITICAL }

    val maxSeverity: PluginAuditSeverity
        get() = findings.maxByOrNull { it.severity.ordinal }?.severity ?: PluginAuditSeverity.INFO
}

/**
 * Runtime network, capability, and Cookie isolation fence for a Plugin 2.0 installation.
 */
data class PluginRuntimeFence(
    val trustTier: PluginTrustTier,
    val declaredCapabilities: Set<String> = emptySet(),
    val grantedCapabilities: Set<String> = emptySet(),
    val allowedDomains: Set<String> = emptySet(),
    val isolatedCookieJarRequired: Boolean = trustTier.isThirdParty,
) {
    private val normalizedDeclared: Set<String> = declaredCapabilities.mapNotNull(::normalizeToken).toSet()
    private val normalizedGranted: Set<String> = grantedCapabilities.mapNotNull(::normalizeToken).toSet()
    private val normalizedDomains: Set<String> = allowedDomains.mapNotNull(::normalizeDomainPattern).toSet()

    fun isCapabilityAllowed(capability: String): Boolean {
        val token = normalizeToken(capability) ?: return false
        if (token !in normalizedGranted) return false
        if (trustTier.isThirdParty && normalizedDeclared.isNotEmpty() && token !in normalizedDeclared) {
            return false
        }
        return true
    }

    fun isDomainAllowed(host: String): Boolean {
        val normalizedHost = normalizeHost(host) ?: return false
        if (isPrivateOrLoopbackHost(normalizedHost)) {
            if (trustTier.isThirdParty) return false
            if (normalizedDomains.isEmpty()) return true
            return matchesAnyAllowedPattern(normalizedHost)
        }
        if (trustTier == PluginTrustTier.PERSONAL_TRUSTED && normalizedDomains.isEmpty()) {
            return true
        }
        if (normalizedDomains.isEmpty()) return false
        return matchesAnyAllowedPattern(normalizedHost)
    }

    private fun matchesAnyAllowedPattern(normalizedHost: String): Boolean {
        return normalizedDomains.any { pattern ->
            if (pattern.startsWith("*.")) {
                val suffix = pattern.removePrefix("*.")
                suffix.contains('.') &&
                    normalizedHost.length > suffix.length + 1 &&
                    normalizedHost.endsWith(".$suffix")
            } else {
                normalizedHost == pattern
            }
        }
    }

    companion object {
        private val IPV4_PATTERN = Regex("^(\\d{1,3})\\.(\\d{1,3})\\.(\\d{1,3})\\.(\\d{1,3})$")
        private val HOST_CHARS = Regex("^[a-z0-9._:-]+$")

        fun normalizeHost(raw: String): String? {
            val cleaned = raw.trim()
                .lowercase()
                .removePrefix("[")
                .removeSuffix("]")
                .trimEnd('.')
            if (cleaned.isEmpty() || !cleaned.matches(HOST_CHARS)) return null
            if (cleaned.contains("..")) return null
            return cleaned
        }

        fun normalizeDomainPattern(raw: String): String? {
            val trimmed = raw.trim().lowercase().trimEnd('.')
            if (trimmed.isEmpty()) return null
            return if (trimmed.startsWith("*.")) {
                val suffix = normalizeHost(trimmed.removePrefix("*.")) ?: return null
                if (!suffix.contains('.')) null else "*.$suffix"
            } else {
                normalizeHost(trimmed)
            }
        }

        fun isPrivateOrLoopbackHost(host: String): Boolean {
            val normalized = normalizeHost(host) ?: return true
            if (normalized == "localhost" ||
                normalized == "ip6-localhost" ||
                normalized == "::1" ||
                normalized == "::" ||
                normalized == "0.0.0.0" ||
                normalized.endsWith(".localhost") ||
                normalized.endsWith(".local") ||
                normalized.endsWith(".internal")
            ) {
                return true
            }
            if (normalized.contains(':')) {
                val lower = normalized.lowercase()
                if (lower.startsWith("fe80:") || lower.startsWith("fc") || lower.startsWith("fd") ||
                    lower.startsWith("::ffff:127.") || lower.startsWith("::ffff:10.") ||
                    lower.startsWith("::ffff:192.168.") || lower.startsWith("::ffff:169.254.")
                ) {
                    return true
                }
                return false
            }
            val ipv4 = IPV4_PATTERN.matchEntire(normalized) ?: return false
            val octets = ipv4.groupValues.drop(1).map { it.toIntOrNull() ?: return true }
            if (octets.any { it !in 0..255 }) return true
            val (a, b) = octets[0] to octets[1]
            return a == 0 ||
                a == 10 ||
                a == 127 ||
                (a == 100 && b in 64..127) ||
                (a == 169 && b == 254) ||
                (a == 172 && b in 16..31) ||
                (a == 192 && b == 168)
        }

        private fun normalizeToken(raw: String): String? =
            raw.trim().lowercase().takeIf { it.isNotEmpty() }
    }
}

enum class PluginThemeSkin(val wireValue: String) {
    CLASSIC("classic"),
    LIQUID_GLASS("liquid_glass"),
    ;

    companion object {
        fun fromWireValue(value: String?): PluginThemeSkin {
            val normalized = value?.trim()?.lowercase().orEmpty()
            return entries.firstOrNull { it.wireValue == normalized || it.name.equals(normalized, ignoreCase = true) }
                ?: CLASSIC
        }
    }
}

/**
 * Shared theme CSS variable contract rendered into Plugin 2.0 WebViews (Classic + Stage 7 Liquid Glass).
 */
data class PluginThemeTokens(
    val skin: PluginThemeSkin = PluginThemeSkin.CLASSIC,
    val isDark: Boolean = false,
    val bgHex: String,
    val surfaceHex: String,
    val surface2Hex: String,
    val borderRgba: String,
    val textHex: String,
    val mutedHex: String,
    val primaryHex: String,
    val primaryFgHex: String,
    val radiusPx: Int = 14,
    val glassBlurPx: Int = if (skin == PluginThemeSkin.LIQUID_GLASS) 20 else 0,
    val glassBgRgba: String = if (isDark) "rgba(24,28,36,0.58)" else "rgba(255,255,255,0.68)",
    val glassBorderRgba: String = if (isDark) "rgba(255,255,255,0.16)" else "rgba(255,255,255,0.55)",
    val glassOpacity: Float = if (skin == PluginThemeSkin.LIQUID_GLASS) 0.72f else 1.0f,
    val glassHighlightRgba: String = if (isDark) "rgba(255,255,255,0.12)" else "rgba(255,255,255,0.42)",
) {
    init {
        listOf(bgHex, surfaceHex, surface2Hex, textHex, mutedHex, primaryHex, primaryFgHex).forEach { hex ->
            require(HEX_COLOR_PATTERN.matches(hex)) { "Invalid hex color token: $hex" }
        }
        listOf(borderRgba, glassBgRgba, glassBorderRgba, glassHighlightRgba).forEach { color ->
            require(SAFE_CSS_COLOR_PATTERN.matches(color)) { "Unsafe CSS color token: $color" }
        }
        require(radiusPx in 0..64) { "radiusPx must be in 0..64: $radiusPx" }
        require(glassBlurPx in 0..80) { "glassBlurPx must be in 0..80: $glassBlurPx" }
        require(glassOpacity in 0.0f..1.0f) { "glassOpacity must be in 0..1: $glassOpacity" }
    }

    companion object {
        private val HEX_COLOR_PATTERN = Regex("^#[0-9A-Fa-f]{6}([0-9A-Fa-f]{2})?$")
        private val SAFE_CSS_COLOR_PATTERN = Regex("^[#(),.%A-Za-z0-9\\s+-]{3,64}$")

        fun defaultClassic(isDark: Boolean): PluginThemeTokens = if (isDark) {
            PluginThemeTokens(
                skin = PluginThemeSkin.CLASSIC,
                isDark = true,
                bgHex = "#0B0E14",
                surfaceHex = "#141923",
                surface2Hex = "#1D2432",
                borderRgba = "rgba(255,255,255,0.10)",
                textHex = "#F2F5FA",
                mutedHex = "#9AA4B2",
                primaryHex = "#5B8CFF",
                primaryFgHex = "#FFFFFF",
                radiusPx = 14,
                glassBlurPx = 0,
                glassOpacity = 1.0f,
            )
        } else {
            PluginThemeTokens(
                skin = PluginThemeSkin.CLASSIC,
                isDark = false,
                bgHex = "#F6F7F9",
                surfaceHex = "#FFFFFF",
                surface2Hex = "#EEF1F5",
                borderRgba = "rgba(15,23,42,0.10)",
                textHex = "#111827",
                mutedHex = "#64748B",
                primaryHex = "#2563EB",
                primaryFgHex = "#FFFFFF",
                radiusPx = 14,
                glassBlurPx = 0,
                glassOpacity = 1.0f,
            )
        }

        fun defaultLiquidGlass(isDark: Boolean): PluginThemeTokens = defaultClassic(isDark).copy(
            skin = PluginThemeSkin.LIQUID_GLASS,
            radiusPx = 18,
            glassBlurPx = 22,
            glassOpacity = 0.72f,
            glassBgRgba = if (isDark) "rgba(22,27,38,0.56)" else "rgba(255,255,255,0.64)",
            glassBorderRgba = if (isDark) "rgba(255,255,255,0.18)" else "rgba(255,255,255,0.62)",
            glassHighlightRgba = if (isDark) "rgba(255,255,255,0.14)" else "rgba(255,255,255,0.48)",
        )
    }
}

/**
 * The 5 first-class invocation paths supported by Nexo Plugin 2.0.
 */
enum class PluginInvocationPath(val wireValue: String) {
    UI_DIRECT("ui_direct"),
    AGENT_TOOL_OR_CLI("agent_tool_or_cli"),
    PLUGIN_UI_BRIDGE("plugin_ui_bridge"),
    PLUGIN_TO_PLUGIN_EXPORT("plugin_to_plugin_export"),
    SYSTEM_EVENT_OR_SCHEDULE("system_event_or_schedule"),
    ;

    companion object {
        fun fromWireValue(value: String?): PluginInvocationPath? {
            val normalized = value?.trim()?.lowercase().orEmpty()
            return entries.firstOrNull { it.wireValue == normalized || it.name.equals(normalized, ignoreCase = true) }
        }
    }
}
