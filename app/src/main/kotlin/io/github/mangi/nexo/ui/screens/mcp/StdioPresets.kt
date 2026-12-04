package io.github.mangi.nexo.ui.screens.mcp

import android.content.Context
import io.github.mangi.nexo.agent.terminal.LinuxPlaywrightProfile
import io.github.mangi.nexo.agent.mcp.isAllowedMcpEnvironmentName
import io.github.mangi.nexo.data.model.McpAuthorizationType
import io.github.mangi.nexo.data.model.McpServerSetting
import io.github.mangi.nexo.data.model.McpTransportType
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
internal data class StdioPreset(
    val runner: String,
    val arguments: List<String>,
    val required: List<String>,
    val optional: List<String>,
    val defaults: Map<String, String>,
) {
    val environmentNames: List<String> get() = required + optional + defaults.keys
    val needsProjectId: Boolean get() = "--project-id=PROJECT_ID" in arguments

    fun draft(entry: ConnectorCatalogEntry, target: String, projectId: String): McpServerSetting {
        require(entry.auth == ConnectorAuth.COMMAND)
        require(!needsProjectId || projectId.matches(Regex("[A-Za-z0-9_-]{1,80}")))
        if (entry.id == "playwright") {
            require(target == "debian")
            return McpServerSetting(id = McpPresetServerIds.newId(entry.id), name = entry.name, url = "", enabled = false,
                transportType = McpTransportType.STDIO, executionTarget = "debian", linuxBackend = "proot",
                stdioCommand = LinuxPlaywrightProfile.COMMAND)
        }
        return McpServerSetting(id = McpPresetServerIds.newId(entry.id), name = entry.name, url = "", enabled = false,
            transportType = McpTransportType.STDIO,
            authorizationType = if (environmentNames.isEmpty()) McpAuthorizationType.NONE else McpAuthorizationType.STDIO_ENV,
            executionTarget = target, linuxBackend = "proot", stdioCommand = runner,
            stdioArguments = arguments.map { if (it == "--project-id=PROJECT_ID") "--project-id=$projectId" else it })
    }
}

internal object StdioPresets {
    const val assetPath = "catalog/nexo-stdio-v1.json"
    private val safeArgument = Regex("[a-zA-Z0-9_@./:=,<>\\[\\]-]{1,220}")
    private val id = Regex("[a-z0-9_]{1,64}")
    @Volatile private var cached: Map<String, StdioPreset>? = null

    fun read(context: Context): Map<String, StdioPreset> = cached ?: parse(
        context.assets.open(assetPath).bufferedReader(Charsets.UTF_8).use { it.readText() },
    ).also { cached = it }

    fun parse(raw: String): Map<String, StdioPreset> {
        require(raw.length <= 80_000)
        return Json.decodeFromString<Map<String, StdioPreset>>(raw).also { all ->
            require(all.size == 82 && all.keys.all { it.matches(id) })
            all.values.forEach { row ->
                val prefix = when (row.runner) {
                    "npx" -> listOf("--offline", "--no", "--")
                    "uvx" -> listOf("--offline")
                    else -> error("Unknown local MCP runner")
                }
                require(row.arguments.size in (prefix.size + 1)..16 && row.arguments.take(prefix.size) == prefix &&
                    row.arguments.all { it.matches(safeArgument) })
                require(row.environmentNames.size <= 16 && row.environmentNames.distinct().size == row.environmentNames.size &&
                    row.environmentNames.all(::isAllowedMcpEnvironmentName) && row.defaults.values.all { it.matches(safeArgument) })
            }
        }
    }
}


