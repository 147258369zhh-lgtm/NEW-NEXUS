package io.github.mangi.nexo.ui

import io.github.mangi.nexo.ui.navigation.AppRoute
import io.github.mangi.nexo.ui.navigation.SettingsNavigationHints

internal sealed interface SettingsSearchTarget {
    data class Route(
        val route: AppRoute,
        val permissionsTab: Int? = null,
        val appearanceTab: Int? = null,
    ) : SettingsSearchTarget

    data object PendingApprovalInbox : SettingsSearchTarget
}

internal data class SettingsSearchEntry(
    val title: String,
    val group: String,
    val keywords: String,
    val target: SettingsSearchTarget,
)

private val SETTINGS_SEARCH_WHITESPACE = Regex("\\s+")

internal fun defaultSettingsSearchEntries(
    modelProvidersTitle: String = "云端模型与路由",
    memoryTitle: String = "记忆与自学习",
    taskCenterTitle: String = "自动任务与建议",
    metricsTitle: String = "运行统计与费用",
    skillsTitle: String = "Skills 技能",
    mcpTitle: String = "MCP 服务",
    a2aTitle: String = "A2A Agent",
    toolsTitle: String = "工具能力清单",
    linuxTitle: String = "Linux 环境与远程开发",
    permissionsTitle: String = "系统通道与授权",
    enhanceTitle: String = "Root 与系统增强",
    assistantTitle: String = "系统助理与手势",
    meetingTitle: String = "会议室设置",
    appearanceTitle: String = "外观与材质",
    typographyTitle: String = "消息排版",
    archiveTitle: String = "会话归档与清理",
    backupTitle: String = "备份、恢复与迁移",
    aboutTitle: String = "关于、更新与诊断",
): List<SettingsSearchEntry> = listOf(
    // 1. 模型与语音
    SettingsSearchEntry(
        title = modelProvidersTitle,
        group = "模型与语音",
        keywords = "模型 换模型 提供商 路由 接口 连接 api openai gemini claude deepseek model provider",
        target = SettingsSearchTarget.Route(AppRoute.ModelProviders),
    ),
    SettingsSearchEntry(
        title = "本地离线模型",
        group = "模型与语音",
        keywords = "本地 离线 推理 gguf mnn litert 向量 embedding 崩溃保护 单槽 local model",
        target = SettingsSearchTarget.Route(AppRoute.LocalModels),
    ),
    SettingsSearchEntry(
        title = "语音与多模态",
        group = "模型与语音",
        keywords = "语音 多模态 云工具 能力配置 ocr 文档 表格 翻译 生图 改图 图片 视频 音乐 向量 网页 搜索 抓取 听写 识别 朗读 播报 合成 tts asr capability cloud search fetch",
        target = SettingsSearchTarget.Route(AppRoute.CapabilitySettings),
    ),
    SettingsSearchEntry(
        title = "语音识别与朗读",
        group = "模型与语音 / 语音与多模态",
        keywords = "语音 听写 识别 朗读 播报 合成 麦克风 双工 tts asr stt speech voice",
        target = SettingsSearchTarget.Route(AppRoute.SpeechSettings),
    ),
    SettingsSearchEntry(
        title = "语音识别 (ASR)",
        group = "模型与语音 / 语音与多模态",
        keywords = "语音识别 听写 麦克风 asr stt speech recognition",
        target = SettingsSearchTarget.Route(AppRoute.SpeechRecognition),
    ),
    SettingsSearchEntry(
        title = "语音合成与朗读 (TTS)",
        group = "模型与语音 / 语音与多模态",
        keywords = "语音合成 朗读 播报 音色 tts speech synthesis",
        target = SettingsSearchTarget.Route(AppRoute.SpeechSynthesis),
    ),
    SettingsSearchEntry(
        title = "服务账户与凭据",
        group = "模型与语音 / 多模态与云工具",
        keywords = "服务账户 凭据 密钥 账号 阿里云 腾讯云 百度 火山 讯飞 oss 搜索 独立第三方 credentials service connections",
        target = SettingsSearchTarget.Route(AppRoute.ServiceConnections()),
    ),

    // 2. 智能体与扩展
    SettingsSearchEntry(
        title = memoryTitle,
        group = "智能体与扩展",
        keywords = "记忆 自学习 知识图谱 向量 冲突 小布 memory learning",
        target = SettingsSearchTarget.Route(AppRoute.Memory),
    ),
    SettingsSearchEntry(
        title = "角色库",
        group = "智能体与扩展",
        keywords = "角色 人设 角色卡 剧情 character roleplay",
        target = SettingsSearchTarget.Route(AppRoute.Characters),
    ),
    SettingsSearchEntry(
        title = "指令注入",
        group = "智能体与扩展",
        keywords = "指令 提示词 注入 模板 prompt injection",
        target = SettingsSearchTarget.Route(AppRoute.PromptInjection),
    ),
    SettingsSearchEntry(
        title = "子智能体",
        group = "智能体与扩展",
        keywords = "子智能体 委派 subagent agent",
        target = SettingsSearchTarget.Route(AppRoute.Subagents),
    ),
    SettingsSearchEntry(
        title = "扩展中心",
        group = "智能体与扩展",
        keywords = "扩展 能力中心 插件 市场 capabilities extension",
        target = SettingsSearchTarget.Route(AppRoute.CapabilityCenter),
    ),
    SettingsSearchEntry(
        title = "插件与微应用",
        group = "智能体与扩展 / 扩展中心",
        keywords = "插件 微应用 工坊 锻造 沙箱 热重载 扩展 plugin plugin2 miniapp forge",
        target = SettingsSearchTarget.Route(AppRoute.Plugin2Center),
    ),
    SettingsSearchEntry(
        title = skillsTitle,
        group = "智能体与扩展 / 扩展中心",
        keywords = "技能 演化 进化 发现 市场 skill skills",
        target = SettingsSearchTarget.Route(AppRoute.Skills),
    ),
    SettingsSearchEntry(
        title = mcpTitle,
        group = "智能体与扩展 / 扩展中心",
        keywords = "mcp 服务 工具 温会话 oauth server",
        target = SettingsSearchTarget.Route(AppRoute.McpServers),
    ),
    SettingsSearchEntry(
        title = "邮箱与网盘",
        group = "智能体与扩展 / 扩展中心",
        keywords = "连接 外部连接 协作 邮箱 网盘 mail 115 123 clouddrive oauth connector",
        target = SettingsSearchTarget.Route(AppRoute.ConnectorCenter),
    ),
    SettingsSearchEntry(
        title = "REST API 连接",
        group = "智能体与扩展 / 扩展中心",
        keywords = "api rest openapi 接口 连接 oauth connector",
        target = SettingsSearchTarget.Route(AppRoute.ApiConnectors),
    ),
    SettingsSearchEntry(
        title = a2aTitle,
        group = "智能体与扩展 / 扩展中心",
        keywords = "a2a 远程 智能体 配对 协作 remote agent",
        target = SettingsSearchTarget.Route(AppRoute.A2AAgents),
    ),
    SettingsSearchEntry(
        title = taskCenterTitle,
        group = "智能体与扩展",
        keywords = "自动任务 定时 触发 计划 工作流 建议 workflow automation task cron",
        target = SettingsSearchTarget.Route(AppRoute.TaskCenter),
    ),
    SettingsSearchEntry(
        title = "主动助手与早晚报",
        group = "智能体与扩展 / 主动助手",
        keywords = "主动助手 主动建议 早晚报 早报 晚报 简报 提案 proactive digest proposal",
        target = SettingsSearchTarget.Route(AppRoute.ProactiveAssistant),
    ),
    SettingsSearchEntry(
        title = meetingTitle,
        group = "会议室 / 右上角菜单",
        keywords = "会议室 会议 主持人 并行 主agent 协作 meeting",
        target = SettingsSearchTarget.Route(AppRoute.MeetingSettings),
    ),

    // 3. 安全、系统与环境
    SettingsSearchEntry(
        title = "权限与安全",
        group = "安全、系统与环境",
        keywords = "权限 安全 审批 策略 红线 受保护应用 支付 偏好 完全访问 智能审批 手动审批 approval policy redline permission",
        target = SettingsSearchTarget.Route(
            route = AppRoute.Permissions,
            permissionsTab = SettingsNavigationHints.PERMISSIONS_TAB_APPROVAL,
        ),
    ),
    SettingsSearchEntry(
        title = "待审批收件箱",
        group = "安全、系统与环境 / 权限与安全",
        keywords = "待审批 收件箱 挂起 批准 拒绝 a2a pending approval inbox",
        target = SettingsSearchTarget.PendingApprovalInbox,
    ),
    SettingsSearchEntry(
        title = permissionsTitle,
        group = "安全、系统与环境 / 权限与安全",
        keywords = "系统权限 授权 通道 3级 无障碍 悬浮窗 无线adb root permission channel accessibility overlay adb",
        target = SettingsSearchTarget.Route(
            route = AppRoute.Permissions,
            permissionsTab = SettingsNavigationHints.PERMISSIONS_TAB_SYSTEM,
        ),
    ),
    SettingsSearchEntry(
        title = "工具边界",
        group = "安全、系统与环境 / 权限与安全",
        keywords = "工具权限 边界 虚拟屏 设备直控 浏览器 tools boundary device",
        target = SettingsSearchTarget.Route(AppRoute.ToolsAndDevices),
    ),
    SettingsSearchEntry(
        title = toolsTitle,
        group = "安全、系统与环境 / 权限与安全",
        keywords = "工具 目录 清单 tools",
        target = SettingsSearchTarget.Route(AppRoute.Tools),
    ),
    SettingsSearchEntry(
        title = linuxTitle,
        group = "安全、系统与环境",
        keywords = "linux ubuntu chroot proot selinux 终端 环境 rootfs",
        target = SettingsSearchTarget.Route(AppRoute.LinuxEnvironment),
    ),
    SettingsSearchEntry(
        title = "远程开发 SSH / WebDAV",
        group = "安全、系统与环境 / Linux 环境与远程开发",
        keywords = "远程开发 ssh webdav sftp remote dev 端口 映射",
        target = SettingsSearchTarget.Route(AppRoute.LinuxEnvironment),
    ),
    SettingsSearchEntry(
        title = "内置终端",
        group = "安全、系统与环境 / Linux 环境与远程开发",
        keywords = "终端 命令行 shell bash terminal",
        target = SettingsSearchTarget.Route(AppRoute.Terminal),
    ),
    SettingsSearchEntry(
        title = assistantTitle,
        group = "安全、系统与环境 / Root 与系统增强",
        keywords = "默认助手 系统助理 唤醒 搜索手势 圈选 assistant",
        target = SettingsSearchTarget.Route(AppRoute.DigitalAssistantSettings),
    ),
    SettingsSearchEntry(
        title = enhanceTitle,
        group = "安全、系统与环境",
        keywords = "系统增强 root hook lsposed 熔断 软重启 systemizer reboot",
        target = SettingsSearchTarget.Route(AppRoute.SystemEnhance),
    ),

    // 4. 外观、数据与关于
    SettingsSearchEntry(
        title = appearanceTitle,
        group = "外观、数据与关于",
        keywords = "外观 显示 主题 皮肤 经典 玻璃 液态玻璃 字体 颜色 强调色 圆角 动效 触觉 appearance theme glass font diy",
        target = SettingsSearchTarget.Route(
            route = AppRoute.AppearanceSettings,
            appearanceTab = SettingsNavigationHints.APPEARANCE_TAB_COLOR_MATERIAL,
        ),
    ),
    SettingsSearchEntry(
        title = typographyTitle,
        group = "外观、数据与关于 / 外观与显示",
        keywords = "消息排版 排版 字号 行高 markdown 代码块 表格 引用 typography font",
        target = SettingsSearchTarget.Route(AppRoute.MessageTypography),
    ),
    SettingsSearchEntry(
        title = "语言与导航手势",
        group = "外观、数据与关于 / 外观与材质",
        keywords = "语言 中文 英文 导航 手势 右滑 返回 预测返回 language locale gesture swipe back",
        target = SettingsSearchTarget.Route(AppRoute.LanguageAndGestures),
    ),
    SettingsSearchEntry(
        title = "文件与归档",
        group = "外观、数据与关于",
        keywords = "文件 文件夹 工作区 artifact 总线 共享目录 归档 workspace files",
        target = SettingsSearchTarget.Route(AppRoute.Workspace),
    ),
    SettingsSearchEntry(
        title = archiveTitle,
        group = "外观、数据与关于 / 文件与归档",
        keywords = "会话 会议室 归档 清理 自动归档 语义归档 归档设置 archive cleanup",
        target = SettingsSearchTarget.Route(AppRoute.ConversationArchiveSettings),
    ),
    SettingsSearchEntry(
        title = backupTitle,
        group = "外观、数据与关于",
        keywords = "备份 恢复 换机 迁移 加密 自动备份 eta saf backup restore migration",
        target = SettingsSearchTarget.Route(AppRoute.DataBackup),
    ),
    SettingsSearchEntry(
        title = metricsTitle,
        group = "智能体与扩展",
        keywords = "运行统计 统计 费用 token 用量 价格 statistics metrics cost",
        target = SettingsSearchTarget.Route(AppRoute.AgentMetrics),
    ),
    SettingsSearchEntry(
        title = aboutTitle,
        group = "外观、数据与关于",
        keywords = "关于 版本 更新 反馈 问题 qq群 诊断 设备 运行环境 赞赏 about version update feedback diagnostics",
        target = SettingsSearchTarget.Route(AppRoute.About),
    ),
)

internal fun filterSettingsSearchEntries(
    entries: List<SettingsSearchEntry>,
    query: String,
): List<SettingsSearchEntry> {
    val searchTerms = query.trim().split(SETTINGS_SEARCH_WHITESPACE).filter(String::isNotBlank)
    if (searchTerms.isEmpty()) return emptyList()
    return entries.filter { entry ->
        searchTerms.all { term ->
            entry.title.contains(term, ignoreCase = true) ||
                entry.group.contains(term, ignoreCase = true) ||
                entry.keywords.contains(term, ignoreCase = true)
        }
    }
}
