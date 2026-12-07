package io.github.mangi.nexo.agent.capability

import android.content.Context
import io.github.mangi.nexo.agent.connector.CloudDriveCapabilityBusAdapter
import io.github.mangi.nexo.agent.connector.MailCapabilityBusAdapter
import io.github.mangi.nexo.agent.connector.SavedConnectorConfig
import io.github.mangi.nexo.agent.plugin2.Plugin2Record
import io.github.mangi.nexo.agent.plugin2.Plugin2Store
import io.github.mangi.nexo.data.model.McpAuthorizationType
import io.github.mangi.nexo.data.model.McpServerSetting
import io.github.mangi.nexo.data.model.McpTransportType
import io.github.mangi.nexo.data.repository.McpServerRepository
import io.github.zhh_lgtm.nexo.kernel.api.CapabilityAuthMode
import io.github.zhh_lgtm.nexo.kernel.api.CapabilityBusKind
import io.github.zhh_lgtm.nexo.kernel.api.CliBridgeCommand
import io.github.zhh_lgtm.nexo.kernel.api.CliBridgeHandler
import io.github.zhh_lgtm.nexo.kernel.api.CliBridgeRequest
import io.github.zhh_lgtm.nexo.kernel.api.CliBridgeResponse
import io.github.zhh_lgtm.nexo.kernel.api.EffectClass
import io.github.zhh_lgtm.nexo.kernel.api.UnifiedCapabilityRegistration
import java.time.Instant
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/**
 * Single capability bus registry aggregating MCP (HTTP / Stdio / OAuth), OpenAPI connectors,
 * Mail presets, Cloud Drive accounts (115 / 123), Saved Connectors, and Plugin 2.0 (`HostKind.PLUGIN`)
 * into a uniform [List] of [UnifiedCapabilityRegistration].
 */
internal class UnifiedCapabilityBusRegistry(
    context: Context,
    private val custodian: UnifiedSecretCustodian = UnifiedSecretCustodian(context.applicationContext),
    private val mcpServersProvider: suspend () -> List<McpServerSetting> = {
        runCatching { McpServerRepository.servers() }.getOrDefault(emptyList())
    },
    private val apiConnectorsProvider: () -> List<ApiConnectorDefinition> = {
        runCatching { ApiConnectorStore(context.applicationContext).load() }.getOrDefault(emptyList())
    },
    private val savedConnectorsProvider: () -> List<SavedConnectorConfig> = {
        runCatching { custodian.connectorConfigStore().load() }.getOrDefault(emptyList())
    },
    private val pluginInventoryProvider: () -> Pair<List<Plugin2Record>, Boolean> = {
        runCatching {
            val store = Plugin2Store(context.applicationContext)
            store.listRecords() to store.isSafeMode()
        }.getOrDefault(emptyList<Plugin2Record>() to false)
    },
    private val now: () -> Instant = Instant::now,
) {

    fun registrations(): List<UnifiedCapabilityRegistration> {
        val mcpServers = runCatching {
            runBlocking(Dispatchers.IO) { mcpServersProvider() }
        }.getOrDefault(emptyList())
        return assembleRegistrations(mcpServers)
    }

    suspend fun registrationsSuspend(): List<UnifiedCapabilityRegistration> = withContext(Dispatchers.IO) {
        val mcpServers = runCatching { mcpServersProvider() }.getOrDefault(emptyList())
        assembleRegistrations(mcpServers)
    }

    private fun assembleRegistrations(
        mcpServers: List<McpServerSetting>,
    ): List<UnifiedCapabilityRegistration> = buildList {
        mcpServers.forEach { server -> add(projectMcp(server)) }
        runCatching { apiConnectorsProvider() }.getOrDefault(emptyList()).forEach { connector ->
            add(projectOpenApi(connector))
        }
        addAll(runCatching { MailCapabilityBusAdapter.registrations(custodian) }.getOrDefault(emptyList()))
        addAll(runCatching { CloudDriveCapabilityBusAdapter.registrations(custodian, now) }.getOrDefault(emptyList()))
        runCatching { savedConnectorsProvider() }.getOrDefault(emptyList()).forEach { config ->
            add(projectSavedConnector(config))
        }
        val (plugins, safeMode) = runCatching { pluginInventoryProvider() }
            .getOrDefault(emptyList<Plugin2Record>() to false)
        plugins.forEach { record -> add(projectPlugin2(record, safeMode)) }
    }.sortedWith(
        compareBy<UnifiedCapabilityRegistration> { it.kind.wireValue }
            .thenBy { it.namespace }
            .thenBy { it.registrationId },
    )

    private fun projectMcp(server: McpServerSetting): UnifiedCapabilityRegistration {
        val kind = if (server.transportType == McpTransportType.STDIO) {
            CapabilityBusKind.MCP_STDIO
        } else {
            CapabilityBusKind.MCP_HTTP
        }
        val authMode = when (server.authorizationType) {
            McpAuthorizationType.BEARER -> CapabilityAuthMode.BEARER
            McpAuthorizationType.HEADERS, McpAuthorizationType.URL_KEY -> CapabilityAuthMode.HEADER
            McpAuthorizationType.OAUTH -> CapabilityAuthMode.OAUTH2
            McpAuthorizationType.STDIO_ENV -> CapabilityAuthMode.STDIO_ENV
            else -> CapabilityAuthMode.NONE
        }
        val secretAlias = if (authMode == CapabilityAuthMode.OAUTH2) {
            UnifiedSecretCustodian.oauthAlias(server.id)
        } else {
            UnifiedSecretCustodian.mcpAlias(server.id)
        }
        val credentialConfigured = if (authMode == CapabilityAuthMode.NONE) {
            true
        } else {
            custodian.hasSecret(secretAlias)
        }
        val health = when {
            !server.enabled -> UnifiedCapabilityRegistration.HEALTH_DISABLED
            authMode.requiresSecretCustody && !credentialConfigured ->
                UnifiedCapabilityRegistration.HEALTH_NEEDS_AUTH
            !server.lastError.isNullOrBlank() -> UnifiedCapabilityRegistration.HEALTH_DEGRADED
            server.lastHealthyAt != null || server.activeTools.isNotEmpty() ->
                UnifiedCapabilityRegistration.HEALTH_READY
            else -> UnifiedCapabilityRegistration.HEALTH_UNKNOWN
        }
        val endpoint = if (server.transportType == McpTransportType.STDIO) {
            server.stdioCommand.ifBlank { server.launchCommand.ifBlank { "stdio" } }
        } else {
            server.url.ifBlank { "http" }
        }
        return UnifiedCapabilityRegistration(
            registrationId = "mcp:${server.id}",
            kind = kind,
            displayName = server.name.ifBlank { server.id },
            namespace = "mcp",
            authMode = authMode,
            enabled = server.enabled,
            credentialConfigured = credentialConfigured,
            healthStatus = health,
            toolIds = server.activeTools.mapNotNull { it.name.trim().takeIf(String::isNotEmpty) },
            endpointSummary = endpoint,
            metadata = buildMap {
                put("server_id", server.id)
                put("transport", server.transportType)
                put("execution_target", server.executionTarget)
                put("linux_backend", server.linuxBackend)
                put("total_tools", server.tools.size.toString())
                if (authMode != CapabilityAuthMode.NONE) {
                    put("secret_revision", custodian.secretRevision(secretAlias))
                }
            },
        )
    }

    private fun projectOpenApi(connector: ApiConnectorDefinition): UnifiedCapabilityRegistration {
        val authMode = when (connector.authType) {
            ApiConnectorAuthType.BEARER -> CapabilityAuthMode.BEARER
            ApiConnectorAuthType.HEADER -> CapabilityAuthMode.HEADER
            ApiConnectorAuthType.OAUTH2 -> CapabilityAuthMode.OAUTH2
            else -> CapabilityAuthMode.NONE
        }
        val alias = UnifiedSecretCustodian.openApiAlias(connector.id)
        val credentialConfigured = if (authMode == CapabilityAuthMode.NONE) {
            true
        } else {
            custodian.hasSecret(alias)
        }
        val health = when {
            !connector.enabled -> UnifiedCapabilityRegistration.HEALTH_DISABLED
            authMode.requiresSecretCustody && !credentialConfigured ->
                UnifiedCapabilityRegistration.HEALTH_NEEDS_AUTH
            else -> UnifiedCapabilityRegistration.HEALTH_READY
        }
        return UnifiedCapabilityRegistration(
            registrationId = "openapi:${connector.id}",
            kind = CapabilityBusKind.OPENAPI,
            displayName = connector.name.ifBlank { connector.id },
            namespace = "openapi",
            authMode = authMode,
            enabled = connector.enabled,
            credentialConfigured = credentialConfigured,
            healthStatus = health,
            toolIds = connector.activeActions.map { ApiConnectorSnapshot.modelToolName(connector.id, it.name) },
            endpointSummary = connector.baseUrl,
            metadata = buildMap {
                put("connector_id", connector.id)
                put("action_count", connector.actions.size.toString())
                if (authMode != CapabilityAuthMode.NONE) {
                    put("secret_revision", custodian.secretRevision(alias))
                }
            },
        )
    }

    private fun projectSavedConnector(config: SavedConnectorConfig): UnifiedCapabilityRegistration {
        val alias = UnifiedSecretCustodian.connectorAlias(config.id)
        val hasToken = custodian.hasSecret(alias)
        val authMode = if (hasToken) CapabilityAuthMode.BEARER else CapabilityAuthMode.NONE
        return UnifiedCapabilityRegistration(
            registrationId = "connector:${config.id}",
            kind = CapabilityBusKind.GENERIC_CONNECTOR,
            displayName = config.name.ifBlank { config.id },
            namespace = "connector",
            authMode = authMode,
            enabled = config.enabled,
            credentialConfigured = true,
            healthStatus = if (config.enabled) {
                UnifiedCapabilityRegistration.HEALTH_READY
            } else {
                UnifiedCapabilityRegistration.HEALTH_DISABLED
            },
            toolIds = listOf("connector_call"),
            endpointSummary = config.endpoint.ifBlank { config.socketPath }.ifBlank { config.protocol },
            metadata = buildMap {
                put("connector_id", config.id)
                put("protocol", config.protocol)
                if (hasToken) put("secret_revision", custodian.secretRevision(alias))
            },
        )
    }

    private fun projectPlugin2(record: Plugin2Record, safeMode: Boolean): UnifiedCapabilityRegistration {
        val operational = record.isOperational(safeMode)
        val health = when {
            safeMode -> UnifiedCapabilityRegistration.HEALTH_DISABLED
            record.trippedReason != null -> UnifiedCapabilityRegistration.HEALTH_DEGRADED
            !record.approved -> UnifiedCapabilityRegistration.HEALTH_NEEDS_AUTH
            !record.enabled -> UnifiedCapabilityRegistration.HEALTH_DISABLED
            else -> UnifiedCapabilityRegistration.HEALTH_READY
        }
        return UnifiedCapabilityRegistration(
            registrationId = "plugin2:${record.id}",
            kind = CapabilityBusKind.PLUGIN2,
            displayName = record.manifest.name.resolve().ifBlank { record.id },
            namespace = "plugin",
            authMode = CapabilityAuthMode.NONE,
            enabled = operational,
            credentialConfigured = true,
            healthStatus = health,
            toolIds = record.manifest.contributes.tools.map { tool ->
                Plugin2Store.qualifyToolName(record.id, tool.id)
            },
            endpointSummary = record.manifest.runtime?.type ?: "ui",
            metadata = mapOf(
                "plugin_id" to record.id,
                "version" to record.version,
                "source_kind" to record.sourceKind,
            ),
        )
    }

    companion object {
        fun registrations(
            context: Context,
            custodian: UnifiedSecretCustodian = UnifiedSecretCustodian(context.applicationContext),
        ): List<UnifiedCapabilityRegistration> =
            UnifiedCapabilityBusRegistry(context.applicationContext, custodian = custodian).registrations()

        suspend fun registrationsSuspend(
            context: Context,
            custodian: UnifiedSecretCustodian = UnifiedSecretCustodian(context.applicationContext),
        ): List<UnifiedCapabilityRegistration> =
            UnifiedCapabilityBusRegistry(context.applicationContext, custodian = custodian).registrationsSuspend()

        fun cliBridgeHandler(context: Context): CliBridgeHandler =
            McpCliBridgeHandler(UnifiedCapabilityBusRegistry(context.applicationContext))

        fun cliBridgeHandler(registry: UnifiedCapabilityBusRegistry): CliBridgeHandler =
            McpCliBridgeHandler(registry)

        fun toJson(registration: UnifiedCapabilityRegistration): JSONObject = JSONObject()
            .put("registration_id", registration.registrationId)
            .put("kind", registration.kind.wireValue)
            .put("host_kind", registration.hostKind.name)
            .put("display_name", registration.displayName)
            .put("namespace", registration.namespace)
            .put("auth_mode", registration.authMode.wireValue)
            .put("enabled", registration.enabled)
            .put("credential_configured", registration.credentialConfigured)
            .put("ready_for_dispatch", registration.readyForDispatch)
            .put("health_status", registration.healthStatus)
            .put("tool_ids", JSONArray(registration.toolIds))
            .put("endpoint_summary", registration.endpointSummary)
            .put("metadata", JSONObject(registration.metadata))

        fun listToJson(registrations: List<UnifiedCapabilityRegistration>): JSONArray = JSONArray().apply {
            registrations.forEach { put(toJson(it)) }
        }
    }
}

/**
 * CLI bridge handler for `nexo mcp list|status|bus` backed by [UnifiedCapabilityBusRegistry].
 */
internal class McpCliBridgeHandler(
    private val registry: UnifiedCapabilityBusRegistry,
) : CliBridgeHandler {
    override val namespace: String = "mcp"

    override fun commands(): List<CliBridgeCommand> = listOf(
        CliBridgeCommand("mcp", "list", "List configured MCP servers and active tools", EffectClass.READ),
        CliBridgeCommand("mcp", "status", "Inspect MCP server health, auth mode, and secret custody status", EffectClass.READ),
        CliBridgeCommand("mcp", "bus", "List all unified capability bus registrations (MCP, OpenAPI, Mail, Cloud Drive, Connectors, Plugins)", EffectClass.READ),
    )

    override suspend fun handle(request: CliBridgeRequest): CliBridgeResponse = when (request.action) {
        "list" -> handleList(request)
        "status" -> handleStatus(request)
        "bus" -> handleBus(request)
        else -> CliBridgeResponse.error(
            errorCode = "UNKNOWN_ACTION",
            message = "Unsupported mcp action: ${request.action}",
            exitCode = CliBridgeResponse.EXIT_NOT_FOUND,
        )
    }

    private suspend fun handleList(request: CliBridgeRequest): CliBridgeResponse {
        val enabledOnly = request.args["enabled_only"].equals("true", ignoreCase = true)
        val query = (request.args["query"] ?: request.positional.firstOrNull().orEmpty()).trim()
        val mcp = registry.registrationsSuspend()
            .filter { it.kind == CapabilityBusKind.MCP_HTTP || it.kind == CapabilityBusKind.MCP_STDIO }
            .filter { !enabledOnly || it.enabled }
            .filter { matchesQuery(it, query) }
        val payload = JSONObject()
            .put("count", mcp.size)
            .put("servers", UnifiedCapabilityBusRegistry.listToJson(mcp))
        return CliBridgeResponse.ok(payload.toString())
    }

    private suspend fun handleStatus(request: CliBridgeRequest): CliBridgeResponse {
        val targetId = (request.args["id"] ?: request.positional.firstOrNull().orEmpty()).trim()
        val mcp = registry.registrationsSuspend()
            .filter { it.kind == CapabilityBusKind.MCP_HTTP || it.kind == CapabilityBusKind.MCP_STDIO }
        if (targetId.isNotEmpty()) {
            val found = mcp.firstOrNull {
                it.registrationId == targetId ||
                    it.registrationId == "mcp:$targetId" ||
                    it.metadata["server_id"] == targetId
            } ?: return CliBridgeResponse.error(
                errorCode = "MCP_SERVER_NOT_FOUND",
                message = "MCP server not found: $targetId",
                exitCode = CliBridgeResponse.EXIT_NOT_FOUND,
            )
            return CliBridgeResponse.ok(UnifiedCapabilityBusRegistry.toJson(found).toString())
        }
        val payload = JSONObject()
            .put("total", mcp.size)
            .put("enabled", mcp.count { it.enabled })
            .put("ready", mcp.count { it.readyForDispatch && it.healthStatus == UnifiedCapabilityRegistration.HEALTH_READY })
            .put("needs_auth", mcp.count { it.healthStatus == UnifiedCapabilityRegistration.HEALTH_NEEDS_AUTH })
            .put("degraded", mcp.count { it.healthStatus == UnifiedCapabilityRegistration.HEALTH_DEGRADED })
            .put("servers", UnifiedCapabilityBusRegistry.listToJson(mcp))
        return CliBridgeResponse.ok(payload.toString())
    }

    private suspend fun handleBus(request: CliBridgeRequest): CliBridgeResponse {
        val kindRaw = request.args["kind"]?.trim().orEmpty()
        val kindFilter = if (kindRaw.isNotEmpty()) {
            CapabilityBusKind.fromWireValue(kindRaw) ?: return CliBridgeResponse.error(
                errorCode = "INVALID_BUS_KIND",
                message = "Unknown capability bus kind: $kindRaw",
            )
        } else null
        val nsFilter = request.args["namespace"]?.trim()?.takeIf(String::isNotEmpty)
        val readyOnly = request.args["ready_only"].equals("true", ignoreCase = true)
        val query = (request.args["query"] ?: request.positional.firstOrNull().orEmpty()).trim()
        val filtered = registry.registrationsSuspend()
            .filter { kindFilter == null || it.kind == kindFilter }
            .filter { nsFilter == null || it.namespace.equals(nsFilter, ignoreCase = true) }
            .filter { !readyOnly || it.readyForDispatch }
            .filter { matchesQuery(it, query) }
        val byKind = JSONObject()
        filtered.groupingBy { it.kind.wireValue }.eachCount().forEach { (k, count) -> byKind.put(k, count) }
        val payload = JSONObject()
            .put("count", filtered.size)
            .put("by_kind", byKind)
            .put("registrations", UnifiedCapabilityBusRegistry.listToJson(filtered))
        return CliBridgeResponse.ok(payload.toString())
    }

    private fun matchesQuery(reg: UnifiedCapabilityRegistration, query: String): Boolean {
        if (query.isEmpty()) return true
        return listOf(reg.registrationId, reg.displayName, reg.namespace, reg.kind.wireValue, reg.endpointSummary)
            .any { it.contains(query, ignoreCase = true) } ||
            reg.toolIds.any { it.contains(query, ignoreCase = true) }
    }
}
