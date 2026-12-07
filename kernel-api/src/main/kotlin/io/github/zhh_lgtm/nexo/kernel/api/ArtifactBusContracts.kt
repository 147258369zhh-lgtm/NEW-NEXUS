package io.github.zhh_lgtm.nexo.kernel.api

import kotlinx.coroutines.flow.Flow

/**
 * Runtime endpoint types bridged by Nexo's Cross-Runtime Artifact/Handle Bus.
 */
enum class ArtifactHandleKind(
    val wireValue: String,
    val defaultInspection: ArtifactInspectionMethod,
) {
    ANDROID_ATTACHMENT("android_attachment", ArtifactInspectionMethod.STRUCTURED_TEXT),
    WORKSPACE_FILE("workspace_file", ArtifactInspectionMethod.STRUCTURED_TEXT),
    LOCAL_PORT("local_port", ArtifactInspectionMethod.HTTP_PROBE),
    BROWSER_TAB("browser_tab", ArtifactInspectionMethod.DOM_AND_CONSOLE),
    PLUGIN_PAGE("plugin_page", ArtifactInspectionMethod.PLUGIN_INSPECTOR),
    VIRTUAL_DISPLAY("virtual_display", ArtifactInspectionMethod.ACCESSIBILITY_TREE),
    MEDIA_REF("media_ref", ArtifactInspectionMethod.SCREENSHOT_FALLBACK),
    ;

    companion object {
        fun fromWireValue(value: String?): ArtifactHandleKind? {
            val normalized = value?.trim()?.lowercase().orEmpty()
            if (normalized.isEmpty()) return null
            return entries.firstOrNull {
                it.wireValue == normalized || it.name.equals(normalized, ignoreCase = true)
            }
        }
    }
}

/**
 * Preferred inspection strategy for an artifact handle.
 * Structured inspection methods are always preferred before falling back to screenshots.
 */
enum class ArtifactInspectionMethod(
    val wireValue: String,
    val priorityOrder: Int,
) {
    STRUCTURED_TEXT("structured_text", 1),
    DOM_AND_CONSOLE("dom_and_console", 2),
    PLUGIN_INSPECTOR("plugin_inspector", 3),
    ACCESSIBILITY_TREE("accessibility_tree", 4),
    HTTP_PROBE("http_probe", 5),
    SCREENSHOT_FALLBACK("screenshot_fallback", 99),
    ;

    val isStructuredFirst: Boolean
        get() = this != SCREENSHOT_FALLBACK

    companion object {
        fun fromWireValue(value: String?): ArtifactInspectionMethod? {
            val normalized = value?.trim()?.lowercase().orEmpty()
            if (normalized.isEmpty()) return null
            return entries.firstOrNull {
                it.wireValue == normalized || it.name.equals(normalized, ignoreCase = true)
            }
        }
    }
}

/**
 * Stable URI format for cross-runtime artifact handles: `nexo-handle://<kind>/<id>`.
 */
object ArtifactHandleIds {
    const val SCHEME_PREFIX: String = "nexo-handle://"

    private val handleUriPattern = Regex("^nexo-handle://([a-z_]+)/([A-Za-z0-9._:-]{1,128})$")
    private val rawIdSanitizer = Regex("[^A-Za-z0-9._:-]+")

    fun format(kind: ArtifactHandleKind, rawId: String): String {
        val cleaned = rawId.trim()
            .replace(rawIdSanitizer, "-")
            .trim('-')
            .take(128)
        require(cleaned.isNotEmpty()) { "Artifact handle rawId must contain at least one valid character" }
        return "$SCHEME_PREFIX${kind.wireValue}/$cleaned"
    }

    fun isValid(id: String): Boolean = parseKind(id) != null

    fun parseKind(id: String): ArtifactHandleKind? {
        val match = handleUriPattern.matchEntire(id.trim()) ?: return null
        return ArtifactHandleKind.fromWireValue(match.groupValues[1])
    }

    fun parseRawId(id: String): String? {
        val match = handleUriPattern.matchEntire(id.trim()) ?: return null
        ArtifactHandleKind.fromWireValue(match.groupValues[1]) ?: return null
        return match.groupValues[2]
    }
}

/**
 * Unified handle representing an attachment, workspace file, loopback dev server port,
 * browser tab, plugin page, virtual display session, or media artifact across runtimes.
 */
data class ArtifactHandle(
    val id: String,
    val kind: ArtifactHandleKind,
    val label: String,
    val runId: String? = null,
    val subjectType: String? = null,
    val subjectId: String? = null,
    val uriOrPath: String,
    val hostPath: String? = null,
    val guestPath: String? = null,
    val mimeType: String? = null,
    val sizeBytes: Long? = null,
    val preferredInspection: ArtifactInspectionMethod = kind.defaultInspection,
    val metadata: Map<String, String> = emptyMap(),
    val createdAtMs: Long = 0L,
) {
    init {
        val parsedKind = ArtifactHandleIds.parseKind(id)
        require(parsedKind != null) { "ArtifactHandle id must match nexo-handle://<kind>/<id>: $id" }
        require(parsedKind == kind) { "ArtifactHandle id kind ($parsedKind) must match kind ($kind)" }
        require(label.isNotBlank()) { "ArtifactHandle label must not be blank" }
        require(uriOrPath.isNotBlank()) { "ArtifactHandle uriOrPath must not be blank" }
        require(sizeBytes == null || sizeBytes >= 0L) { "ArtifactHandle sizeBytes must be non-negative" }
        require(createdAtMs >= 0L) { "ArtifactHandle createdAtMs must be non-negative" }
    }
}

/**
 * Filter criteria for querying registered artifact handles.
 */
data class ArtifactFilter(
    val kind: ArtifactHandleKind? = null,
    val runId: String? = null,
    val subjectType: String? = null,
    val subjectId: String? = null,
    val query: String? = null,
    val limit: Int = DEFAULT_LIMIT,
) {
    init {
        require(limit in 1..MAX_LIMIT) { "ArtifactFilter limit must be in 1..$MAX_LIMIT" }
    }

    fun matches(handle: ArtifactHandle): Boolean {
        if (kind != null && handle.kind != kind) return false
        if (!runId.isNullOrBlank() && handle.runId != runId) return false
        if (!subjectType.isNullOrBlank() && !handle.subjectType.equals(subjectType, ignoreCase = true)) {
            return false
        }
        if (!subjectId.isNullOrBlank() && handle.subjectId != subjectId) return false
        val needle = query?.trim().orEmpty()
        if (needle.isNotEmpty()) {
            val haystack = buildList {
                add(handle.id)
                add(handle.label)
                add(handle.uriOrPath)
                handle.hostPath?.let(::add)
                handle.guestPath?.let(::add)
                handle.mimeType?.let(::add)
                addAll(handle.metadata.values)
            }
            if (haystack.none { it.contains(needle, ignoreCase = true) }) {
                return false
            }
        }
        return true
    }

    companion object {
        const val DEFAULT_LIMIT: Int = 50
        const val MAX_LIMIT: Int = 512
    }
}

/**
 * Resolved cross-runtime transfer or inspection route between an [ArtifactHandle] and a target runtime.
 */
data class ArtifactTransferRoute(
    val sourceHandleId: String,
    val targetKind: ArtifactHandleKind,
    val targetUriOrPath: String,
    val zeroCopy: Boolean,
    val actionHint: String,
) {
    init {
        require(ArtifactHandleIds.isValid(sourceHandleId)) {
            "ArtifactTransferRoute sourceHandleId must be a valid nexo-handle URI: $sourceHandleId"
        }
        require(targetUriOrPath.isNotBlank()) { "ArtifactTransferRoute targetUriOrPath must not be blank" }
        require(actionHint.isNotBlank()) { "ArtifactTransferRoute actionHint must not be blank" }
    }
}

/**
 * Pure-Kotlin seam for Nexo's Cross-Runtime Artifact/Handle Bus.
 * Connects Android attachments, Ubuntu `/workspace`, `terminal_daemon` local ports,
 * built-in browser tabs, plugin pages, and virtual displays.
 */
interface ArtifactBus {
    fun register(handle: ArtifactHandle): ArtifactHandle

    fun get(handleId: String): ArtifactHandle?

    fun list(filter: ArtifactFilter = ArtifactFilter()): List<ArtifactHandle>

    fun remove(handleId: String): Boolean

    fun resolveForTarget(
        handleId: String,
        targetKind: ArtifactHandleKind,
    ): ArtifactTransferRoute?

    fun observeChanges(): Flow<Long>
}
