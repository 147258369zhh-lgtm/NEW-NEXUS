package io.github.mangi.nexo.data.db

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey
import io.github.mangi.nexo.data.model.McpServerSetting
import io.github.mangi.nexo.data.model.McpToolDefinition
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.SetSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json

@Entity(tableName = "mcp_servers")
internal data class McpServerEntity(
    @PrimaryKey val id: String,
    val name: String,
    val url: String,
    val enabled: Boolean,
    @ColumnInfo(name = "transport_type", defaultValue = "'http'") val transportType: String = "http",
    @ColumnInfo(name = "protocol_mode") val protocolMode: String,
    @ColumnInfo(name = "authorization_type") val authorizationType: String,
    @ColumnInfo(name = "stdio_command", defaultValue = "''") val stdioCommand: String = "",
    @ColumnInfo(name = "stdio_arguments_json", defaultValue = "'[]'") val stdioArgumentsJson: String = "[]",
    @ColumnInfo(name = "launch_command", defaultValue = "''") val launchCommand: String = "",
    @ColumnInfo(name = "working_directory", defaultValue = "''") val workingDirectory: String = "",
    @ColumnInfo(name = "execution_target", defaultValue = "'android'") val executionTarget: String = "android",
    @ColumnInfo(name = "linux_backend", defaultValue = "'chroot'") val linuxBackend: String = "chroot",
    @ColumnInfo(name = "tools_json") val toolsJson: String,
    @ColumnInfo(name = "enabled_tool_names_json") val enabledToolNamesJson: String,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "sort_order") val sortOrder: Int,
    @ColumnInfo(name = "last_refreshed_at") val lastRefreshedAt: Long?,
    @ColumnInfo(name = "last_protocol_version") val lastProtocolVersion: String?,
    @ColumnInfo(name = "tools_expire_at") val toolsExpireAt: Long?,
    @ColumnInfo(name = "last_checked_at") val lastCheckedAt: Long? = null,
    @ColumnInfo(name = "last_healthy_at") val lastHealthyAt: Long? = null,
    @ColumnInfo(name = "last_error") val lastError: String? = null,
)

private val mcpJson = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
}

internal fun McpServerSetting.toEntity(): McpServerEntity = McpServerEntity(
    id = id,
    name = name,
    url = url,
    enabled = enabled,
    transportType = transportType,
    protocolMode = protocolMode,
    authorizationType = authorizationType,
    stdioCommand = stdioCommand,
    stdioArgumentsJson = mcpJson.encodeToString(ListSerializer(String.serializer()), stdioArguments),
    launchCommand = launchCommand,
    workingDirectory = workingDirectory,
    executionTarget = executionTarget,
    linuxBackend = linuxBackend,
    toolsJson = mcpJson.encodeToString(ListSerializer(McpToolDefinition.serializer()), tools),
    enabledToolNamesJson = mcpJson.encodeToString(SetSerializer(String.serializer()), enabledToolNames),
    createdAt = createdAt,
    sortOrder = sortOrder,
    lastRefreshedAt = lastRefreshedAt,
    lastProtocolVersion = lastProtocolVersion,
    toolsExpireAt = toolsExpireAt,
    lastCheckedAt = lastCheckedAt,
    lastHealthyAt = lastHealthyAt,
    lastError = lastError,
)

internal fun McpServerEntity.toDomain(): McpServerSetting = McpServerSetting(
    id = id,
    name = name,
    url = url,
    enabled = enabled,
    transportType = transportType,
    protocolMode = protocolMode,
    authorizationType = authorizationType,
    stdioCommand = stdioCommand,
    stdioArguments = runCatching {
        mcpJson.decodeFromString(ListSerializer(String.serializer()), stdioArgumentsJson)
    }.getOrDefault(emptyList()),
    launchCommand = launchCommand,
    workingDirectory = workingDirectory,
    executionTarget = executionTarget,
    linuxBackend = linuxBackend,
    tools = runCatching {
        mcpJson.decodeFromString(ListSerializer(McpToolDefinition.serializer()), toolsJson)
    }.getOrDefault(emptyList()),
    enabledToolNames = runCatching {
        mcpJson.decodeFromString(SetSerializer(String.serializer()), enabledToolNamesJson)
    }.getOrDefault(emptySet()),
    createdAt = createdAt,
    sortOrder = sortOrder,
    lastRefreshedAt = lastRefreshedAt,
    lastProtocolVersion = lastProtocolVersion,
    toolsExpireAt = toolsExpireAt,
    lastCheckedAt = lastCheckedAt,
    lastHealthyAt = lastHealthyAt,
    lastError = lastError,
)
