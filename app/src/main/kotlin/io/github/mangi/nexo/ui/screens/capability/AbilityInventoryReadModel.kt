package io.github.mangi.nexo.ui.screens.capability

import io.github.mangi.nexo.agent.capability.ApiConnectorAuthType
import io.github.mangi.nexo.agent.capability.ApiConnectorDefinition
import io.github.mangi.nexo.agent.capability.ApiConnectorSnapshot
import io.github.mangi.nexo.agent.capability.ToolPlatformSnapshot
import io.github.mangi.nexo.agent.connector.SavedConnectorConfig
import io.github.mangi.nexo.agent.mcp.McpToolGovernance
import io.github.mangi.nexo.agent.packages.CapabilityPackage
import io.github.mangi.nexo.agent.packages.PackageExtensionKinds
import io.github.mangi.nexo.agent.packages.PackageRunSnapshot
import io.github.mangi.nexo.agent.plugin2.Plugin2InventorySnapshot
import io.github.mangi.nexo.agent.plugin2.Plugin2Store
import io.github.mangi.nexo.agent.skill.SkillIndexEntry
import io.github.mangi.nexo.agent.skill.SkillPrerequisiteReport
import io.github.mangi.nexo.agent.skill.SkillPrerequisiteStatus
import io.github.mangi.nexo.agent.tool.ToolCapabilityDenial
import io.github.mangi.nexo.data.model.McpAuthorizationType
import io.github.mangi.nexo.data.model.McpServerSetting
import io.github.mangi.nexo.data.repository.McpCredentialStatus
import io.github.mangi.nexo.fork.a2a.A2AAgentEntity
import io.github.zhh_lgtm.nexo.toolpermissions.AgentToolPolicy

internal enum class InventoryGroup(val title: String) {
    SKILL("Skill"), PLUGIN("插件"), CONNECTION("连接"), BUILTIN("内置工具"), LINUX("Linux 能力包"),
}

internal enum class InventoryOwner {
    SKILL, PACKAGE, PLUGIN2, MCP, API, A2A, DSH, OTHER_CONNECTION, BUILTIN, LINUX,
}

internal enum class InventoryStatus(val label: String) {
    READY("条件具备"), INSTALLED("已安装"), ENABLED("已启用"), OFF("已停用"),
    CONFIGURED("已配置"), CHECK("待验证"), ISSUE("待处理"), BLOCKED("不可用"),
}

internal data class InventoryEntry(
    val group: InventoryGroup,
    val owner: InventoryOwner,
    val id: String,
    val title: String,
    val origin: String,
    val status: InventoryStatus,
    val summary: String,
    val detail: String? = null,
) {
    val key: String get() = "inventory:${owner.name}:$id"
    fun matches(query: String): Boolean = query.isBlank() || listOfNotNull(title, id, origin, summary, group.title,
        detail.takeIf { group == InventoryGroup.BUILTIN }).any { it.contains(query, ignoreCase = true) }
}

internal data class InventoryInputs(
    val skills: List<SkillIndexEntry>? = null,
    val skillChecks: Map<String, List<SkillPrerequisiteReport>> = emptyMap(),
    val packages: List<CapabilityPackage>? = null,
    val plugin2: Plugin2InventorySnapshot? = null,
    val mcp: List<McpServerSetting>? = null,
    val mcpCredentials: Map<String, McpCredentialStatus> = emptyMap(),
    val mcpAcceptedNames: Map<String, Set<String>> = emptyMap(),
    val apis: List<ApiConnectorDefinition>? = null,
    val apiCredentials: Map<String, Boolean> = emptyMap(),
    val a2a: List<A2AAgentEntity>? = null,
    val connections: List<SavedConnectorConfig>? = null,
    val dshCatalogSizes: Map<String, Int> = emptyMap(),
    val platform: ToolPlatformSnapshot? = null,
    val boundary: AgentToolPolicy? = null,
    val discoveryNames: Set<String> = emptySet(),
    val cloudAvailability: Map<String, Boolean?> = emptyMap(),
    val builtinTitles: Map<String, String> = emptyMap(),
)

/** Never equate an installed file, saved credentials, or a cached directory with a successful run. */
internal fun inventoryEntries(data: InventoryInputs, now: Long): List<InventoryEntry> = buildList {
    val skills = data.skills.orEmpty().filter(SkillIndexEntry::installed)
    val skillsById = skills.associateBy { it.id }
    skills.forEach { skill ->
        val checks = data.skillChecks[skill.id]
        val incompatible = skill.declaration.compatibilityProblems
        val missingSkills = skill.skillDependencies.filter { skillsById[it.id]?.enabled != true }
        val blocked = checks.orEmpty().filter { it.status == SkillPrerequisiteStatus.BLOCKED }
        val (status, summary) = when {
            !skill.enabled -> InventoryStatus.OFF to "已安装，当前不会启用"
            incompatible.isNotEmpty() -> InventoryStatus.BLOCKED to "有不兼容的声明"
            missingSkills.isNotEmpty() -> InventoryStatus.BLOCKED to "缺少已启用的依赖 Skill"
            blocked.isNotEmpty() -> InventoryStatus.BLOCKED to "运行依赖未满足"
            skill.skillDependencies.isNotEmpty() -> InventoryStatus.CHECK to "依赖 Skill 已存在，版本与来源由使用时校验"
            skill.dependencies.isNotEmpty() && checks == null -> InventoryStatus.CHECK to "未能读取依赖状态"
            checks.orEmpty().any { it.status == SkillPrerequisiteStatus.UNVERIFIED } -> InventoryStatus.CHECK to "部分运行依赖尚未确认"
            else -> InventoryStatus.ENABLED to "已安装并启用，实际采用取决于会话与任务"
        }
        val details = (incompatible + missingSkills.map { "缺少依赖：${it.requirement}" } +
            checks.orEmpty().map { "${it.requirement}：${it.detail}" }).take(8)
        add(InventoryEntry(InventoryGroup.SKILL, InventoryOwner.SKILL, skill.id, skill.name.ifBlank { skill.id },
            if (skill.source == "builtin") "内置 Skill" else "Skill", status, summary,
            (listOf(skill.description.take(500)) + details).filter(String::isNotBlank).joinToString("\n").ifBlank { null }))
    }
    data.packages.orEmpty().forEach { extension ->
        val tools = extension.tools.filter { tool ->
            tool.callbackKey?.substringBefore('/') !in PackageExtensionKinds.automatic + PackageExtensionKinds.ui
        }
        val allowed = tools.count { data.boundary?.isAllowed(PackageRunSnapshot.toolName(extension.id, it)) == true }
        val (status, summary) = when {
            !extension.enabled && extension.issues.isNotEmpty() -> InventoryStatus.ISSUE to "已停用，包声明含待检查项"
            !extension.enabled -> InventoryStatus.OFF to "扩展包已安装，当前未启用"
            !extension.allowedTools.containsAll(extension.workshopHostTools) -> InventoryStatus.BLOCKED to "流程所需的宿主工具尚未授权"
            extension.issues.isNotEmpty() -> InventoryStatus.ISSUE to "包声明含待检查项，详见扩展包信息"
            tools.isNotEmpty() && data.boundary != null && allowed == 0 -> InventoryStatus.BLOCKED to "声明的工具被全局工具边界关闭"
            tools.isEmpty() -> InventoryStatus.ENABLED to "已启用；没有直接注册的调用工具"
            data.boundary == null -> InventoryStatus.CHECK to "未能读取全局工具边界"
            else -> InventoryStatus.ENABLED to "已启用 · ${tools.size} 个直接调用工具声明，运行时仍会核验"
        }
        val type = when (extension.kind) {
            "workshop" -> "Nexo 流程插件"
            "sandbox" -> "沙盒包"
            else -> "旧扩展包"
        }
        add(InventoryEntry(InventoryGroup.PLUGIN, InventoryOwner.PACKAGE, extension.id, extension.title.ifBlank { extension.id },
            type, status, summary, buildString {
                append("版本：${extension.version}")
                extension.description.takeIf(String::isNotBlank)?.let { append("\n${it.take(500)}") }
                if (extension.issues.isNotEmpty()) append("\n${extension.issues.take(6).joinToString("\n")}")
            }))
    }
    data.plugin2?.let { snapshot -> snapshot.records.forEach { record ->
        val tools = record.manifest.contributes.tools
        val (status, summary) = when {
            record.trippedReason != null -> InventoryStatus.BLOCKED to "连续失败，插件已熔断"
            !record.enabled -> InventoryStatus.OFF to "已停用"
            !record.isOperational(snapshot.safeMode) -> InventoryStatus.BLOCKED to "安全模式已挂起此插件"
            record.consecutiveFailures > 0 -> InventoryStatus.ISSUE to "最近连续失败 ${record.consecutiveFailures} 次"
            tools.isNotEmpty() && data.boundary == null -> InventoryStatus.CHECK to "未能读取全局工具边界"
            tools.isNotEmpty() && tools.none { data.boundary?.isAllowed(Plugin2Store.qualifyToolName(record.id, it.id)) == true } ->
                InventoryStatus.BLOCKED to "声明的工具被全局工具边界关闭"
            else -> InventoryStatus.ENABLED to "配置已启用，运行时仍会核验"
        }
        add(InventoryEntry(InventoryGroup.PLUGIN, InventoryOwner.PLUGIN2, record.id, record.manifest.name.resolve().ifBlank { record.id },
            "Plugin2", status, summary, listOfNotNull("版本：${record.version}", record.trippedReason).joinToString("\n")))
    } }
    data.mcp.orEmpty().forEach { server ->
        val acceptedNames = data.mcpAcceptedNames[server.id].orEmpty()
        val selected = server.activeTools.size
        val acceptedCount = acceptedNames.size
        val credential = data.mcpCredentials[server.id]
        val (status, summary) = when {
            !server.enabled -> InventoryStatus.OFF to "配置已保留，当前未启用"
            server.authorizationType != McpAuthorizationType.NONE && credential == null -> InventoryStatus.CHECK to "未能检查本地凭据"
            server.authorizationType != McpAuthorizationType.NONE && credential != McpCredentialStatus.AVAILABLE -> InventoryStatus.BLOCKED to "访问凭据不可用"
            !server.lastError.isNullOrBlank() -> InventoryStatus.ISSUE to "上次目录刷新或检查失败"
            server.toolsExpired(now) ->
                InventoryStatus.ISSUE to "工具目录需要刷新"
            server.lastProtocolVersion == null -> InventoryStatus.CHECK to "尚无已确认的工具目录"
            selected == 0 -> InventoryStatus.CONFIGURED to "目录已保存，未启用普通工具"
            server.id !in data.mcpAcceptedNames -> InventoryStatus.CHECK to "尚未完成本地目录校验"
            acceptedCount == 0 -> InventoryStatus.ISSUE to "选中的工具声明未通过本地校验"
            else -> InventoryStatus.ENABLED to "目录中 $acceptedCount/$selected 个已选工具通过本地校验"
        }
        add(InventoryEntry(InventoryGroup.CONNECTION, InventoryOwner.MCP, server.id, server.name.ifBlank { server.id },
            "MCP", status, summary, "这是本地保存的目录与检查状态，不代表服务器此刻在线。"))
    }
    data.apis.orEmpty().forEach { connector ->
        val credential = data.apiCredentials[connector.id]
        val selected = connector.activeActions
        val allowed = selected.count { data.boundary?.isAllowed(ApiConnectorSnapshot.modelToolName(connector.id, it.name)) == true }
        val (status, summary) = when {
            !connector.enabled -> InventoryStatus.OFF to "接口定义已保留，当前未启用"
            connector.authType != ApiConnectorAuthType.NONE && credential == false -> InventoryStatus.BLOCKED to "访问凭据不可用"
            connector.authType != ApiConnectorAuthType.NONE && credential == null -> InventoryStatus.CHECK to "未能检查本地凭据"
            selected.isEmpty() -> InventoryStatus.ISSUE to "已导入定义，尚无启用的操作"
            data.boundary != null && allowed == 0 -> InventoryStatus.BLOCKED to "已启用操作被全局工具边界关闭"
            else -> InventoryStatus.ENABLED to "${selected.size} 个操作已启用，远端响应需实际验证"
        }
        add(InventoryEntry(InventoryGroup.CONNECTION, InventoryOwner.API, connector.id, connector.name.ifBlank { connector.id },
            "REST API", status, summary, abilityNamesPreview(selected.asSequence().map { it.name })))
    }
    data.a2a.orEmpty().forEach { agent ->
        add(InventoryEntry(InventoryGroup.CONNECTION, InventoryOwner.A2A, agent.id, agent.displayName.ifBlank { agent.id }, "A2A",
            if (agent.enabled) InventoryStatus.CONFIGURED else InventoryStatus.OFF,
            if (agent.enabled) "已登记并启用，远端可达性请查看实际任务回执" else "已登记，当前未启用"))
    }
    data.connections.orEmpty().forEach { connection ->
        val dsh = connection.protocol == "dsh"
        val catalogSize = data.dshCatalogSizes[connection.id]
        add(InventoryEntry(InventoryGroup.CONNECTION, if (dsh) InventoryOwner.DSH else InventoryOwner.OTHER_CONNECTION,
            connection.id, connection.name, connectorProtocolLabel(connection.protocol),
            if (connection.enabled) InventoryStatus.CONFIGURED else InventoryStatus.OFF,
            when {
                !connection.enabled -> "配置已保留，当前未启用"
                dsh && catalogSize != null -> "已启用 · 最近缓存含 $catalogSize 个插件，在线状态未验证"
                else -> "已启用 · 可到连接详情测试，未在此执行连接"
            }))
    }
    data.platform?.let { platform ->
        platform.tools.forEach { tool ->
            val descriptor = tool.descriptor
            val code = tool.unavailable
            val cloudAvailable = data.cloudAvailability[descriptor.id]
            val denial = code?.let(ToolCapabilityDenial::from)?.guidance?.removeSuffix("本次未执行。")?.trimEnd('；', ' ')
            val (status, summary) = when {
                data.boundary?.allowsPublished(descriptor.id, data.discoveryNames) == false ->
                    InventoryStatus.BLOCKED to "已被全局工具边界关闭"
                code != null -> InventoryStatus.BLOCKED to (denial ?: "设备条件不满足")
                cloudAvailable == false -> InventoryStatus.BLOCKED to "当前没有符合条件的云端服务配置"
                descriptor.id in data.cloudAvailability && cloudAvailable == null -> InventoryStatus.CHECK to "未能读取云端服务配置"
                data.boundary == null -> InventoryStatus.CHECK to "未能读取全局工具边界"
                else -> InventoryStatus.READY to "当前设备条件具备，实际调用还需运行时检查"
            }
            val title = data.builtinTitles[descriptor.id]?.takeIf(String::isNotBlank)
                ?: descriptor.id.replace('_', ' ')
            add(InventoryEntry(InventoryGroup.BUILTIN, InventoryOwner.BUILTIN, descriptor.id,
                title, "内置工具", status, summary, "${descriptor.modelDescription}\n工具标识：${descriptor.id}\n" +
                    "操作类型：${platformEffect(descriptor.effectClass)} · 恢复：${platformReplay(descriptor.replayPolicy.name)}"))
        }
        if (platform.linuxReady) {
            platform.linuxPackages.filter { it.installed }.forEach { pkg ->
                add(InventoryEntry(InventoryGroup.LINUX, InventoryOwner.LINUX, pkg.id, pkg.title,
                    platform.linuxName, InventoryStatus.INSTALLED, "在当前 Linux 环境检测到；通过终端使用",
                    pkg.commands.joinToString(" · ").takeIf(String::isNotBlank)))
            }
        }
    }
}

// Remote names never become evidence on their own; use the runtime's schema validation on IO.
internal fun acceptedMcpNames(servers: List<McpServerSetting>): Map<String, Set<String>> = servers.associate { server ->
    server.id to server.activeTools.filter { McpToolGovernance.assess(it).accepted }.mapTo(mutableSetOf()) { it.name }
}

private fun connectorProtocolLabel(protocol: String): String = when (protocol) {
    "dsh" -> "DSH 主机"
    "websocket" -> "WebSocket"
    "graphql" -> "GraphQL"
    "jsonrpc" -> "JSON-RPC"
    "sqlite" -> "SQLite"
    "mediastore" -> "MediaStore"
    "unix_socket" -> "Unix Socket"
    "intent" -> "Android Intent"
    "broadcast" -> "Android 广播"
    else -> protocol.uppercase()
}
