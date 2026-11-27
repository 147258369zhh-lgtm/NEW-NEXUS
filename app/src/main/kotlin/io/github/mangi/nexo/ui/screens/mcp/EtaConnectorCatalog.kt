package io.github.mangi.nexo.ui.screens.mcp

import android.content.Context
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

@Serializable
internal enum class EtaConnectorCategory(val label: String) {
    OFFICE("办公与文档"),
    COLLAB("项目与协作"),
    DEV("开发与代码"),
    DATA("搜索、地图与数据"),
    DESIGN("设计与内容"),
    COMMERCE("商业与支付"),
    CLOUD("网盘"),
    EMAIL("邮箱"),
    LOCAL("本地工具"),
}

/** Describes the catalog entry, not a credential or an assertion that Nexo can log in. */
@Serializable
internal enum class EtaConnectorAuth(val label: String) {
    OAUTH("浏览器授权"),
    HEADERS("专用请求头"),
    BEARER("访问令牌"),
    URL_KEY("URL Key"),
    PUBLIC("无需凭证"),
    COMMAND("本地套件"),
    CLOUD_DRIVE("网盘账号"),
    EMAIL("邮箱账号"),
    MANUAL("手动配置"),
    CUSTOM("手动添加"),
}

@Serializable
internal data class EtaConnectorCatalogEntry(
    val id: String,
    val name: String,
    val summary: String,
    val category: EtaConnectorCategory,
    val auth: EtaConnectorAuth,
    val mark: String,
    val tint: String,
    val endpoint: String? = null,
    val domestic: Boolean = false,
) {
    val isNonMcp: Boolean get() = auth == EtaConnectorAuth.EMAIL || auth == EtaConnectorAuth.CLOUD_DRIVE

    fun toRemotePreset(): McpWorkshopPreset? {
        if (isNonMcp || auth == EtaConnectorAuth.COMMAND || auth == EtaConnectorAuth.CUSTOM) return null
        val reviewed = EtaMcpWorkshopPresets.byId[id]
        if (auth != EtaConnectorAuth.OAUTH && reviewed != null) return reviewed
        // The historical catalog asset is preserved; its Tencent OAuth hint does not select DCR.
        if (id == "tencent_meeting" && reviewed != null && reviewed.endpoint == endpoint) return reviewed
        val url = endpoint?.takeIf(EtaConnectorCatalog::isPlainProviderEndpoint) ?: return null
        val mode = when (auth) {
            EtaConnectorAuth.OAUTH -> McpPresetAuth.BROWSER_OAUTH
            EtaConnectorAuth.BEARER -> McpPresetAuth.BEARER
            EtaConnectorAuth.PUBLIC -> McpPresetAuth.PUBLIC
            else -> return null // Unreviewed header/query requirements need explicit setup.
        }
        val group = when (category) {
            EtaConnectorCategory.OFFICE, EtaConnectorCategory.COLLAB -> McpPresetGroup.OFFICE
            EtaConnectorCategory.DEV, EtaConnectorCategory.DESIGN -> McpPresetGroup.DEVELOPER
            else -> McpPresetGroup.DATA
        }
        return McpWorkshopPreset(id, name, summary, group, url, mode)
    }
}

@Serializable
private data class EtaConnectorCatalogDocument(val schemaVersion: Int, val entries: List<EtaConnectorCatalogEntry>)

internal object EtaConnectorCatalog {
    const val assetPath = "catalog/eta-connectors-v1.json"
    private val idPattern = Regex("[a-z0-9_]{1,64}")
    private val tintPattern = Regex("#[A-F0-9]{6}")
    private val domainPattern = Regex("(?:[a-z0-9](?:[a-z0-9-]*[a-z0-9])?\\.)+[a-z]{2,63}")
    private val endpointPathPattern = Regex("/[a-zA-Z0-9._/-]*")
    private val querySeparator = Regex("\\s+")
    private val cloudDriveIds = setOf("pan115", "pan123")
    private val reservedSuffixes = setOf("local", "localhost", "test", "invalid", "example", "onion")

    @Volatile private var cached: List<EtaConnectorCatalogEntry>? = null

    fun read(context: Context): List<EtaConnectorCatalogEntry> = cached ?: parse(
        context.assets.open(assetPath).bufferedReader(Charsets.UTF_8).use { it.readText() },
    ).also { cached = it }

    fun parse(raw: String): List<EtaConnectorCatalogEntry> {
        require(raw.length <= 120_000 && '\uFFFD' !in raw && !raw.contains("\\uFFFD", ignoreCase = true))
        val document = Json.decodeFromString<EtaConnectorCatalogDocument>(raw)
        require(document.schemaVersion == 1 && document.entries.size in 1..500)
        require(document.entries.map { it.id }.toSet().size == document.entries.size)
        return document.entries.onEach { row ->
            require(row.id.matches(idPattern) && row.tint.matches(tintPattern))
            require(validText(row.name, 100) && validText(row.summary, 240) && validText(row.mark, 6))
            require((row.category == EtaConnectorCategory.EMAIL) == (row.auth == EtaConnectorAuth.EMAIL))
            require(row.auth != EtaConnectorAuth.CLOUD_DRIVE || (row.category == EtaConnectorCategory.CLOUD && row.id in cloudDriveIds))
            row.endpoint?.let { endpoint ->
                require(!row.isNonMcp && row.auth !in setOf(EtaConnectorAuth.CUSTOM, EtaConnectorAuth.COMMAND))
                require(isPlainProviderEndpoint(endpoint))
            }
        }
    }

    fun browse(
        entries: List<EtaConnectorCatalogEntry>,
        query: String,
        category: EtaConnectorCategory?,
        remoteDrafts: Map<String, McpWorkshopPreset>,
        remoteOnly: Boolean,
        domesticOnly: Boolean = false,
    ): List<EtaConnectorCatalogEntry> {
        val terms = query.trim().split(querySeparator).filter(String::isNotEmpty)
        return entries.filter { row ->
            val preset = remoteDrafts[row.id]
            if ((category != null && row.category != category) || (remoteOnly && preset == null) || (domesticOnly && !row.domestic)) return@filter false
            if (terms.isEmpty()) return@filter true
            val fields = listOfNotNull(row.id, row.name, row.summary, row.category.label, row.auth.label,
                preset?.auth?.label, preset?.group?.label, row.endpoint, preset?.endpoint)
            terms.all { term -> fields.any { it.contains(term, ignoreCase = true) } }
        }
    }

    fun fallback(): List<EtaConnectorCatalogEntry> = EtaMcpWorkshopPresets.all.map { preset ->
        EtaConnectorCatalogEntry(
            id = preset.id,
            name = preset.name,
            summary = preset.summary,
            category = when (preset.group) {
                McpPresetGroup.OFFICE -> EtaConnectorCategory.OFFICE
                McpPresetGroup.SEARCH, McpPresetGroup.DATA -> EtaConnectorCategory.DATA
                McpPresetGroup.DEVELOPER -> EtaConnectorCategory.DEV
            },
            auth = when (preset.auth) {
                McpPresetAuth.PUBLIC -> EtaConnectorAuth.PUBLIC
                McpPresetAuth.BEARER -> EtaConnectorAuth.BEARER
                McpPresetAuth.HEADERS -> EtaConnectorAuth.HEADERS
                McpPresetAuth.URL_KEY -> EtaConnectorAuth.URL_KEY
                McpPresetAuth.BROWSER_OAUTH -> EtaConnectorAuth.OAUTH
            },
            mark = preset.name.take(2),
            tint = "#447AC3",
            endpoint = preset.endpoint,
        )
    }

    private fun validText(text: String, max: Int): Boolean = text.isNotBlank() && text.length <= max &&
        text.none { it == '\uFFFD' || it.isISOControl() }

    fun isPlainProviderEndpoint(raw: String): Boolean {
        if (!raw.startsWith("https://") || raw.length > 260 || raw.any { it.isWhitespace() || it == '\\' }) return false
        val url = raw.toHttpUrlOrNull() ?: return false
        val authority = raw.substringAfter("://").substringBefore('/')
        val rawPath = raw.substringAfter("://").substringAfter('/', "").let { "/$it" }
        return (authority.equals(url.host, ignoreCase = true) || authority.equals("${url.host}:443", ignoreCase = true)) &&
            url.isHttps && url.port == 443 && url.host.matches(domainPattern) &&
            url.host.substringAfterLast('.') !in reservedSuffixes && url.host != "localhost.localdomain" &&
            url.username.isEmpty() && url.password.isEmpty() && url.query == null && url.fragment == null &&
            url.encodedPath == rawPath && rawPath.matches(endpointPathPattern)
    }
}
