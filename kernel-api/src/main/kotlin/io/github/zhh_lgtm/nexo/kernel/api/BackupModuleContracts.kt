package io.github.zhh_lgtm.nexo.kernel.api

/**
 * Selectable logical backup modules for Nexo 2.0 switch-phone migration.
 *
 * All modules serialize as logical JSON plus referenced user resource files — never raw SQLite
 * `.db`/`-wal`/`-shm` files, Linux rootfs trees, or downloaded local LLM weight binaries.
 */
enum class BackupModuleId(
    val wireId: String,
    val title: String,
    val summary: String,
    val containsPotentialSecrets: Boolean,
) {
    MODELS_AND_CREDENTIALS(
        wireId = "models_and_credentials",
        title = "模型与 API 凭据",
        summary = "模型服务商、模型清单、角色路由、本地模型索引（不含大体积权重文件）与凭据",
        containsPotentialSecrets = true,
    ),
    CONVERSATIONS_AND_BRANCHES(
        wireId = "conversations_and_branches",
        title = "聊天记录与分支",
        summary = "会话、消息、上下文检查点、分支、文件夹、项目绑定、角色与独立记事本",
        containsPotentialSecrets = false,
    ),
    MEMORY_AND_PERSONA(
        wireId = "memory_and_persona",
        title = "记忆与人格人设",
        summary = "分层记忆文档、结构化记忆条目、向量索引与学习规则",
        containsPotentialSecrets = false,
    ),
    NEXO_PLUGINS(
        wireId = "nexo_plugins",
        title = "Nexo Plugin",
        summary = "已安装插件代码、私有数据、配置、Mini App 逻辑数据库与插件密钥",
        containsPotentialSecrets = true,
    ),
    TASKS_AND_AUTOMATION(
        wireId = "tasks_and_automation",
        title = "定时任务与自动化",
        summary = "定时任务、触发器、会议室记录与自动化产物",
        containsPotentialSecrets = false,
    ),
    SKILLS_AND_MCP(
        wireId = "skills_and_mcp",
        title = "Skill、MCP 与外部连接",
        summary = "Skill 配方、MCP 与 OAuth 授权、已保存连接器、邮箱、115/123 网盘授权与 A2A 配置及凭据",
        containsPotentialSecrets = true,
    ),
    APP_SETTINGS(
        wireId = "app_settings",
        title = "应用设置",
        summary = "外观与偏好设置、审批历史证据、Linux 环境配置清单（不含系统镜像）",
        containsPotentialSecrets = false,
    ),
    WORKSPACE_FILES(
        wireId = "workspace_files",
        title = "工作区文件",
        summary = "/workspace 用户文件与工作区产物清单",
        containsPotentialSecrets = false,
    );

    companion object {
        val ALL: Set<BackupModuleId> = entries.toSet()

        fun fromWireId(raw: String): BackupModuleId? =
            entries.firstOrNull { it.wireId == raw || it.name == raw }
    }
}

/**
 * Scan statistics for one selectable switch-phone backup module.
 */
data class BackupModuleScanItem(
    val id: BackupModuleId,
    val itemCount: Int,
    val estimatedBytes: Long,
    val hasSecrets: Boolean,
    val detail: String = "",
) {
    init {
        require(itemCount >= 0) { "itemCount must be >= 0" }
        require(estimatedBytes >= 0L) { "estimatedBytes must be >= 0" }
    }
}

/**
 * Heavy or ephemeral artifacts deliberately excluded from switch-phone backups.
 */
data class ExcludedArtifactSummary(
    val linuxRootfsBytes: Long = 0L,
    val localModelWeightsBytes: Long = 0L,
    val linuxRootfsFileCount: Int = 0,
    val localModelWeightFileCount: Int = 0,
) {
    init {
        require(linuxRootfsBytes >= 0L) { "linuxRootfsBytes must be >= 0" }
        require(localModelWeightsBytes >= 0L) { "localModelWeightsBytes must be >= 0" }
        require(linuxRootfsFileCount >= 0) { "linuxRootfsFileCount must be >= 0" }
        require(localModelWeightFileCount >= 0) { "localModelWeightFileCount must be >= 0" }
    }

    val totalExcludedBytes: Long
        get() = linuxRootfsBytes + localModelWeightsBytes
}

/**
 * Fast pre-backup inventory shown to the user before selecting modules and encryption mode.
 */
data class BackupScanReport(
    val modules: List<BackupModuleScanItem>,
    val excludedLinuxBytes: Long = 0L,
    val excludedLocalModelBytes: Long = 0L,
    val scannedAt: Long,
    val excluded: ExcludedArtifactSummary = ExcludedArtifactSummary(
        linuxRootfsBytes = excludedLinuxBytes,
        localModelWeightsBytes = excludedLocalModelBytes,
    ),
) {
    init {
        require(excludedLinuxBytes >= 0L) { "excludedLinuxBytes must be >= 0" }
        require(excludedLocalModelBytes >= 0L) { "excludedLocalModelBytes must be >= 0" }
        require(scannedAt >= 0L) { "scannedAt must be >= 0" }
        require(modules.map(BackupModuleScanItem::id).toSet().size == modules.size) {
            "Duplicate BackupModuleId in scan report"
        }
    }

    val totalExcludedBytes: Long
        get() = excludedLinuxBytes + excludedLocalModelBytes

    fun module(id: BackupModuleId): BackupModuleScanItem? = modules.firstOrNull { it.id == id }

    fun requiresPassword(selected: Set<BackupModuleId>): Boolean =
        modules.any { it.id in selected && it.hasSecrets }

    fun estimatedBytes(selected: Set<BackupModuleId>): Long =
        modules.filter { it.id in selected }.sumOf { it.estimatedBytes }

    fun totalItemCount(selected: Set<BackupModuleId>): Int =
        modules.filter { it.id in selected }.sumOf { it.itemCount }
}
