package io.github.mangi.nexo.ui.screens.plugin2

import io.github.mangi.nexo.agent.plugin2.Plugin2PageBridgePolicy

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Analytics
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.Engineering
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.mangi.nexo.agent.plugin2.CapabilityAuditRecord
import io.github.mangi.nexo.agent.plugin2.MiniAppPermissions
import io.github.mangi.nexo.agent.plugin2.MiniAppShowcaseCatalog
import io.github.mangi.nexo.agent.plugin2.NexusAppInspectReport
import io.github.mangi.nexo.agent.plugin2.Plugin2Record
import io.github.mangi.nexo.application.plugin2.MiniAppCenterFacade
import io.github.mangi.nexo.ui.components.MiuixDialogActions
import io.github.mangi.nexo.ui.components.MiuixScaffoldPage
import io.github.mangi.nexo.ui.components.NexoCompactAction
import io.github.mangi.nexo.ui.components.NexoSettingsTabs
import io.github.mangi.nexo.ui.components.StatusError
import io.github.mangi.nexo.ui.components.StatusRunning
import io.github.mangi.nexo.ui.components.StatusSuccess
import io.github.mangi.nexo.ui.components.StatusWarning
import io.github.mangi.nexo.ui.components.smoothShape
import io.github.mangi.nexo.ui.navigation.AppRoute
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.InfiniteProgressIndicator
import top.yukonga.miuix.kmp.basic.Switch
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import io.github.mangi.nexo.ui.components.NexoIconButton as IconButton
import io.github.mangi.nexo.ui.components.NexoSettingsCard as Card
import io.github.mangi.nexo.ui.components.NexoSettingsSmallTitle as SmallTitle
import io.github.mangi.nexo.ui.components.NexoTextField as TextField
import io.github.mangi.nexo.ui.components.NexoWindowDialog as WindowDialog

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun Plugin2CenterScreen(
    onBack: () -> Unit,
    onNavigate: (AppRoute) -> Unit,
    title: String = "应用工坊",
    initialPluginId: String? = null,
    initialApprovalPluginId: String? = null,
    onOpenReviewedPage: (() -> Unit)? = null,
    aboveContent: @Composable () -> Unit = {},
    onLaunchForgePrompt: ((String) -> Unit)? = null,
) {
    val appContext = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    val facade = remember(appContext) { MiniAppCenterFacade.get(appContext) }

    val rev by facade.revisionFlow().collectAsState()
    val permRev by facade.permissionRevisionFlow().collectAsState()
    val auditLogs by facade.auditLogFlow().collectAsState()

    var tab by rememberSaveable { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    var feedback by remember { mutableStateOf<String?>(null) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    var detailTarget by remember(facade, initialApprovalPluginId) {
        mutableStateOf(initialApprovalPluginId?.let { id -> facade.listAllRecords().firstOrNull { it.id == id } })
    }
    var blockedLaunchTarget by remember { mutableStateOf<Plugin2Record?>(null) }
    var approvalTarget by remember { mutableStateOf<Plugin2Record?>(null) }
    var logsTarget by remember { mutableStateOf<Plugin2Record?>(null) }
    var uninstallTarget by remember { mutableStateOf<Plugin2Record?>(null) }
    var exportTarget by remember { mutableStateOf<Plugin2Record?>(null) }
    var showCreateHub by remember { mutableStateOf(false) }
    var showForgeSheet by remember { mutableStateOf(false) }
    var blankTemplateKind by remember { mutableStateOf<String?>(null) }
    var pendingPackageUri by remember { mutableStateOf<Uri?>(null) }
    var pendingPackageReport by remember { mutableStateOf<NexusAppInspectReport?>(null) }

    val miniApps = remember(facade, rev) { facade.listMiniApps() }
    val toolPlugins = remember(facade, rev) { facade.listToolPlugins() }
    val devDirs = remember(facade, rev) { facade.listDevDirectories() }
    val safeMode = remember(facade, rev) { facade.isSafeMode() }

    val appsListState = rememberLazyListState(
        initialFirstVisibleItemIndex = miniApps.indexOfFirst { it.id == initialPluginId }.coerceAtLeast(0),
    )
    val toolsListState = rememberLazyListState()
    val forgeListState = rememberLazyListState()
    val securityListState = rememberLazyListState()

    fun runOp(action: suspend () -> String) {
        scope.launch {
            busy = true
            errorMessage = null
            try {
                feedback = withContext(Dispatchers.IO) { action() }
            } catch (t: Throwable) {
                errorMessage = t.message ?: "操作失败"
            } finally {
                busy = false
            }
        }
    }

    val packagePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            busy = true
            errorMessage = null
            try {
                val report = withContext(Dispatchers.IO) { facade.inspectZipUri(uri) }
                pendingPackageUri = uri
                pendingPackageReport = report
            } catch (t: Throwable) {
                errorMessage = t.message ?: "解析安装包失败"
            } finally {
                busy = false
            }
        }
    }

    val nexusAppExportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/zip"),
    ) { uri ->
        val rec = exportTarget ?: return@rememberLauncherForActivityResult
        exportTarget = null
        if (uri == null) return@rememberLauncherForActivityResult
        runOp {
            val bytes = facade.exportNexusAppToUri(rec, uri, includeData = true)
            "已导出 ${rec.manifest.name.resolve()} v${rec.version} (${bytes / 1024} KB)"
        }
    }

    fun launchMiniApp(record: Plugin2Record) {
        plugin2PageBlock(record, safeMode)?.let { block ->
            when (block) {
                Plugin2PageBlock.APPROVAL -> blockedLaunchTarget = record
                Plugin2PageBlock.SAFE_MODE -> errorMessage = block.message
                else -> {
                    errorMessage = block.message
                    detailTarget = record
                }
            }
            return
        }
        if (record.id == initialApprovalPluginId && onOpenReviewedPage != null) {
            onOpenReviewedPage()
            return
        }
        val entry = record.manifest.primaryEntryPage()
        if (entry == null) {
            errorMessage = "该 Mini App 未声明入口页面"
            return
        }
        onNavigate(AppRoute.Plugin2Page(record.id, entry, record.manifest.name.resolve()))
    }

    MiuixScaffoldPage(
        title = title,
        compactTitle = true,
        listState = when (tab) {
            0 -> appsListState
            1 -> toolsListState
            2 -> forgeListState
            else -> securityListState
        },
        onBack = onBack,
        aboveContent = {
            Column {
                aboveContent()
                NexoSettingsTabs(
                    tabs = listOf(
                        "我的应用 (${miniApps.size})",
                        "工具插件 (${toolPlugins.size})",
                        "开发工坊 (${devDirs.size})",
                        "安全与权限",
                    ),
                    selectedTab = tab,
                    onTabSelected = { tab = it },
                )
                if (busy) {
                    Row(Modifier.fillMaxWidth().padding(10.dp), horizontalArrangement = Arrangement.Center) {
                        InfiniteProgressIndicator(size = 20.dp)
                    }
                }
                feedback?.let {
                    Text(
                        it,
                        color = MiuixTheme.colorScheme.primary,
                        fontSize = 13.sp,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                    )
                }
                errorMessage?.let {
                    Text(
                        it,
                        color = MiuixTheme.colorScheme.error,
                        fontSize = 13.sp,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                    )
                }
            }
        },
        actions = {
            IconButton(
                enabled = !busy,
                onClick = { packagePicker.launch(arrayOf("application/zip", "application/octet-stream", "*/*")) },
            ) {
                Icon(Icons.Rounded.FileUpload, contentDescription = "导入 .nexusapp / .zip")
            }
            IconButton(
                enabled = !busy,
                onClick = { showCreateHub = true },
            ) {
                Icon(Icons.Rounded.Add, contentDescription = "创建或安装应用")
            }
        },
    ) {
        when (tab) {
            0 -> {
                item(key = "forge_hero") {
                    ForgeHeroCard(
                        hasShowcases = miniApps.any { it.id == MiniAppShowcaseCatalog.ID_FIELD_INSPECTION } &&
                            miniApps.any { it.id == MiniAppShowcaseCatalog.ID_DATA_STUDIO },
                        busy = busy,
                        onOpenForge = { showForgeSheet = true },
                        onInstallShowcases = {
                            runOp {
                                val installed = facade.installBothShowcases()
                                "已就绪双标杆应用：${installed.joinToString(" & ") { it.manifest.name.resolve() }}"
                            }
                        },
                    )
                }

                if (miniApps.isEmpty()) {
                    item(key = "empty_miniapps") {
                        Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
                            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("还没有独立 Mini App", fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                                Text(
                                    "Nexo 将独立全屏交互应用与无界面工具插件彻底分层：点击上方「体验双标杆应用」即可立即验证两款风格与 SQLite 数据完全隔离的应用，或点击右上角 + 用自然语言定制专属应用。",
                                    fontSize = 13.sp,
                                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                )
                            }
                        }
                    }
                } else {
                    item(key = "apps_grid_title") {
                        SmallTitle("已安装应用 (${miniApps.size})")
                    }
                    val rows = miniApps.chunked(2)
                    rows.forEachIndexed { rowIndex, pair ->
                        item(key = "grid_row_$rowIndex") {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 5.dp),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                pair.forEach { rec ->
                                    Box(Modifier.weight(1f)) {
                                        MiniAppLauncherTile(
                                            record = rec,
                                            safeMode = safeMode,
                                            onLaunch = { launchMiniApp(rec) },
                                            onInspect = { detailTarget = rec },
                                        )
                                    }
                                }
                                if (pair.size == 1) {
                                    Spacer(Modifier.weight(1f))
                                }
                            }
                        }
                    }
                }
            }

            1 -> {
                if (toolPlugins.isEmpty()) {
                    item(key = "empty_tools") {
                        Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) {
                            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("暂无无界面工具插件", fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                                Text(
                                    "数据转换、模型反代、/ 斜杠命令与运行时 Hook 会集中在此管理，不会再强塞冗余随手记页面。",
                                    fontSize = 13.sp,
                                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                )
                            }
                        }
                    }
                } else {
                    toolPlugins.forEach { rec ->
                        item(key = "tool_${rec.id}") {
                            ToolPluginRecordCard(
                                record = rec,
                                safeMode = safeMode,
                                snapshots = facade.listSnapshots(rec.id),
                                onToggle = { enabled ->
                                    runOp {
                                        facade.setEnabled(rec.id, enabled)
                                        if (enabled) "已启用 ${rec.id}" else "已停用 ${rec.id}"
                                    }
                                },
                                onOpenPage = { pagePath, pageTitle ->
                                    onNavigate(AppRoute.Plugin2Page(rec.id, pagePath, pageTitle))
                                },
                                onOpenPreferences = { onNavigate(AppRoute.Plugin2Preferences(rec.id)) },
                                onReviewApproval = { detailTarget = rec },
                                onReload = {
                                    runOp {
                                        val next = facade.reload(rec.id)
                                        "热重载完成：${next.id} v${next.version}"
                                    }
                                },
                                onRollback = { ver ->
                                    runOp {
                                        val next = facade.rollback(rec.id, ver)
                                        "已回滚至 ${next.id} v${next.version}"
                                    }
                                },
                                onLogs = { logsTarget = rec },
                                onUninstall = { uninstallTarget = rec },
                            )
                        }
                    }
                }
            }

            2 -> {
                item(key = "showcase_strip") {
                    Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Icon(Icons.Rounded.VerifiedUser, contentDescription = null, tint = MiuixTheme.colorScheme.primary)
                                Text("内置双标杆隔离验证套件", fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                            }
                            Text(
                                "无需连接大模型，直接验证两个界面风格、业务流程、WebView 域与 SQLite 文件彻底隔离的真实 Mini App：",
                                fontSize = 12.sp,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            )
                            MiniAppShowcaseCatalog.ITEMS.forEach { item ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(smoothShape(14.dp))
                                        .background(MiuixTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.5f))
                                        .padding(10.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column(Modifier.weight(1f).padding(end = 8.dp)) {
                                        Text("${item.title} · ${item.category}", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                                        Text(item.summary, fontSize = 11.sp, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                                    }
                                    val key = if (item.id == MiniAppShowcaseCatalog.ID_FIELD_INSPECTION) "field_inspection" else "data_studio"
                                    NexoCompactAction("安装", enabled = !busy, onClick = {
                                        runOp {
                                            val installed = facade.installShowcaseApp(key)
                                            "已安装 ${installed.manifest.name.resolve()} v${installed.version}"
                                        }
                                    })
                                }
                            }
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                NexoCompactAction("新建空白 Mini App", enabled = !busy, onClick = {
                                    blankTemplateKind = "mini-app"
                                })
                                NexoCompactAction("新建无界面工具插件", enabled = !busy, onClick = {
                                    blankTemplateKind = "tool-only"
                                })
                            }
                        }
                    }
                }

                item(key = "dev_root_card") {
                    Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("本地开发热更新目录", fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                            Text(facade.devRootPath(), fontSize = 12.sp, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                            Text("App Forge 或外部工具生成后可直接体检与热安装，绝不再伪造随手记内容。", fontSize = 12.sp, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                        }
                    }
                }

                devDirs.forEach { dir ->
                    item(key = dir.absolutePath) {
                        val report = remember(dir, rev) { facade.validateDevDirectory(dir) }
                        Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
                            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(
                                    report.manifest?.name?.resolve() ?: dir.name,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Text(
                                    "${report.manifest?.id ?: "未校验"} · ${if (report.ok) "体检通过 (${report.manifest?.appType})" else "存在 ${report.errors.size} 个错误"}",
                                    fontSize = 12.sp,
                                    color = if (report.ok) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.error,
                                )
                                if (!report.ok) {
                                    Text(report.errors.joinToString("\n"), fontSize = 11.sp, color = MiuixTheme.colorScheme.error)
                                }
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    NexoCompactAction(
                                        text = "安装 / 热更新",
                                        enabled = !busy && report.ok,
                                        onClick = {
                                            runOp {
                                                val installed = facade.installFromDevDir(dir)
                                                "已安装：${installed.id} v${installed.version}${if (installed.approved) "" else "，待在详情批准"}"
                                            }
                                        },
                                    )
                                }
                            }
                        }
                    }
                }
            }

            else -> {
                item(key = "safe_mode") {
                    Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(14.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f).padding(end = 12.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Icon(Icons.Rounded.Security, contentDescription = null, tint = MiuixTheme.colorScheme.primary)
                                    Text("全局安全模式（Safe Mode）", fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                                }
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    "开启后立即屏蔽所有 Mini App、Capability Broker、扩展工具与样式接管，不卸载不丢失任何应用数据。",
                                    fontSize = 12.sp,
                                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                )
                            }
                            Switch(
                                checked = safeMode,
                                onCheckedChange = { next -> facade.setSafeMode(next) },
                            )
                        }
                    }
                }
                item(key = "isolation_arch") {
                    Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("Mini App 沙盒隔离架构", fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                            Text("• 独立域隔离：每个 Mini App 分配专属 `*.miniapp.nexo.local` Origin，浏览器 IndexedDB/localStorage 零互通。", fontSize = 12.sp, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                            Text("• 物理库隔离：独立 `miniapp.db` 禁用 `ATTACH` 与跨表探针，卸载时随权限一并彻底清理。", fontSize = 12.sp, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                            Text("• 高危硬拦截：Root、Shell、ADB、无障碍及宿主私库对 Mini App 永远不可见、不可申请。", fontSize = 12.sp, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                        }
                    }
                }
                item(key = "audit_header") {
                    SmallTitle("实时能力审计日志 (${auditLogs.size})")
                }
                if (auditLogs.isEmpty()) {
                    item(key = "audit_empty") {
                        Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
                            Text(
                                "暂无 Broker 调用审计记录，打开任意 Mini App 后将实时呈现读写、导入导出及 AI 模型调用状态。",
                                modifier = Modifier.padding(14.dp),
                                fontSize = 12.sp,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            )
                        }
                    }
                } else {
                    auditLogs.take(40).forEach { entry ->
                        item(key = "audit_${entry.id}") {
                            AuditLogRowCard(entry)
                        }
                    }
                }
            }
        }
    }

    // ---- 1. Create Hub Sheet ----
    if (showCreateHub) {
        WindowDialog(
            show = true,
            title = "创造或导入扩展",
            summary = "告别固定示例随手记：选择你想构建或导入的形态。",
            onDismissRequest = { showCreateHub = false },
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                CreateOptionTile(
                    icon = Icons.Rounded.AutoAwesome,
                    title = "用自然语言创造（App Forge）",
                    subtitle = "描述业务需求，由 Nexo Agent 自动判断生成独立 Mini App 或无界面工具并验证运行",
                    onClick = {
                        showCreateHub = false
                        showForgeSheet = true
                    },
                )
                CreateOptionTile(
                    icon = Icons.Rounded.VerifiedUser,
                    title = "一键体验双标杆应用",
                    subtitle = "安装「工程巡检通」与「数析工作台」，直观对比独立界面、图表与 SQLite 隔离",
                    onClick = {
                        showCreateHub = false
                        runOp {
                            val installed = facade.installBothShowcases()
                            "已安装 ${installed.joinToString("、") { it.manifest.name.resolve() }}"
                        }
                    },
                )
                CreateOptionTile(
                    icon = Icons.Rounded.FileUpload,
                    title = "导入 .nexusapp / .zip 安装包",
                    subtitle = "导入前自动解析包内声明与所需权限并经你二次确认",
                    onClick = {
                        showCreateHub = false
                        packagePicker.launch(arrayOf("application/zip", "application/octet-stream", "*/*"))
                    },
                )
                CreateOptionTile(
                    icon = Icons.Rounded.Apps,
                    title = "新建空白 Mini App / 无界面工具骨架",
                    subtitle = "生成干净起步目录，不含任何随手记或 .nexo-card 样板代码",
                    onClick = {
                        showCreateHub = false
                        blankTemplateKind = "mini-app"
                    },
                )
            }
        }
    }

    // ---- 2. Natural-Language App Forge Sheet ----
    if (showForgeSheet) {
        var requirement by remember { mutableStateOf("") }
        var forgeMode by remember { mutableIntStateOf(0) } // 0: auto, 1: mini-app, 2: tool-only
        WindowDialog(
            show = true,
            title = "Nexo App Forge",
            summary = "告诉我你想打造什么工具或独立应用，我将生成结构化工程指令：",
            onDismissRequest = { showForgeSheet = false },
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                TextField(
                    value = requirement,
                    onValueChange = { requirement = it },
                    label = "例如：做一个本地账单分析看板，支持 CSV 导入、SVG 分类图和月度预算提醒",
                    minLines = 3,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                    listOf("智能判断", "独立 Mini App", "无界面工具").forEachIndexed { idx, label ->
                        NexoCompactAction(
                            text = label,
                            selected = forgeMode == idx,
                            onClick = { forgeMode = idx },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
                MiuixDialogActions(
                    confirmText = if (onLaunchForgePrompt != null) "前往对话开始创造" else "生成开发指令",
                    confirmEnabled = requirement.isNotBlank(),
                    onCancel = { showForgeSheet = false },
                    onConfirm = {
                        val modeHint = when (forgeMode) {
                            1 -> "请生成独立全屏 Mini App（scaffold 使用 template=\"mini-app\"），设计专属自由界面并使用 nexo.db / nexo.storage 持久化。"
                            2 -> "请生成无界面专业 Tool Plugin（scaffold 使用 template=\"tool-only\"），只做输入输出与未见样例实测，不要生成 HTML 页面。"
                            else -> "先判断需求属于独立 Mini App 还是无界面 Tool Plugin，分别使用 template=\"mini-app\" 或 \"tool-only\"，严禁套用随手记卡片模板。"
                        }
                        val prompt = buildString {
                            appendLine("请阅读内置技能 `nexo-plugin-dev`，按 Nexo App Forge 规范为我构建以下能力：")
                            appendLine("需求：${requirement.trim()}")
                            appendLine("形态约束：$modeHint")
                            appendLine("要求：完成校验、独立样例验证或真实持久化后安装，并分别如实报告校验、安装与实测结果。")
                        }
                        showForgeSheet = false
                        if (onLaunchForgePrompt != null) {
                            onLaunchForgePrompt.invoke(prompt)
                        } else {
                            feedback = "已就绪 Forge 指令（请切换至对话发给 Nexo）：${requirement.trim()}"
                        }
                    },
                )
            }
        }
    }

    // ---- 3. Clean Blank Project Dialog ----
    blankTemplateKind?.let { initialKind ->
        var kind by remember(initialKind) { mutableStateOf(initialKind) }
        var titleInput by remember { mutableStateOf("") }
        var idInput by remember { mutableStateOf("dev.my_${(System.currentTimeMillis() / 1000) % 10000}") }
        WindowDialog(
            show = true,
            title = "新建干净工程骨架",
            summary = "在 dev/ 下生成不含任何随手记模板的干净项目。",
            onDismissRequest = { blankTemplateKind = null },
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    NexoCompactAction("Mini App", selected = kind == "mini-app", onClick = { kind = "mini-app" })
                    NexoCompactAction("无界面工具", selected = kind == "tool-only", onClick = { kind = "tool-only" })
                }
                TextField(
                    value = titleInput,
                    onValueChange = { titleInput = it },
                    label = "显示名称（如：巡检清单）",
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                TextField(
                    value = idInput,
                    onValueChange = { idInput = it.trim() },
                    label = "唯一 ID（如：dev.inspection_list）",
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                MiuixDialogActions(
                    confirmText = "创建",
                    confirmEnabled = titleInput.isNotBlank() && idInput.contains('.'),
                    onCancel = { blankTemplateKind = null },
                    onConfirm = {
                        val chosenKind = kind
                        val cleanTitle = titleInput.trim()
                        val cleanId = idInput.trim()
                        blankTemplateKind = null
                        runOp {
                            val dir = facade.createCleanProject(cleanId, cleanTitle, chosenKind)
                            tab = 2
                            "已在 dev/${dir.name} 创建干净骨架（请补充真实业务后安装）"
                        }
                    },
                )
            }
        }
    }

    // ---- 4. Pre-Install .nexusapp / .zip Security Review Dialog ----
    val inspectUri = pendingPackageUri
    val inspectReport = pendingPackageReport
    if (inspectUri != null && inspectReport != null) {
        WindowDialog(
            show = true,
            title = if (inspectReport.ok) "确认安装：${inspectReport.name} v${inspectReport.version}" else "安装包校验未通过",
            summary = if (inspectReport.ok) {
                "ID: ${inspectReport.pluginId} · 类型: ${inspectReport.appType} · ${inspectReport.fileCount} 个文件"
            } else {
                inspectReport.errors.joinToString("\n")
            },
            onDismissRequest = {
                pendingPackageUri = null
                pendingPackageReport = null
            },
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (inspectReport.permissions.isNotEmpty()) {
                    Text("申请的能力权限：", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    inspectReport.permissions.forEach { perm ->
                        Text(
                            "• ${MiniAppPermissions.labelFor(perm)} ($perm)",
                            fontSize = 12.sp,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        )
                    }
                }
                if (inspectReport.hasDataExport) {
                    Text(
                        "含非密钥迁入数据 (`data_export.json`)，不会包含宿主凭据。",
                        fontSize = 12.sp,
                        color = StatusRunning,
                    )
                }
                MiuixDialogActions(
                    confirmText = "确认安装",
                    confirmEnabled = inspectReport.ok,
                    onCancel = {
                        pendingPackageUri = null
                        pendingPackageReport = null
                    },
                    onConfirm = {
                        val uri = inspectUri
                        pendingPackageUri = null
                        pendingPackageReport = null
                        runOp {
                            val installed = facade.installFromZipUri(uri)
                            "已安装 ${installed.manifest.name.resolve()} v${installed.version}"
                        }
                    },
                )
            }
        }
    }

    // ---- 5. Mini App Detail, Permissions, Upgrade/Rollback & Export Sheet ----
    detailTarget?.let { target ->
        val fresh = remember(target.id, rev) {
            facade.listAllRecords().firstOrNull { it.id == target.id } ?: target
        }
        val permStates = remember(fresh, permRev) { facade.permissionStates(fresh) }
        val storage = remember(fresh, rev) { facade.storageSummary(fresh.id) }
        val snapshots = remember(fresh, rev) { facade.listSnapshots(fresh.id) }
        val isolatedDomain = remember(fresh.id) {
            Plugin2PageBridgePolicy.originForApp(fresh.id).removePrefix("https://")
        }

        WindowDialog(
            show = true,
            title = "${fresh.manifest.name.resolve()} · v${fresh.version}",
            summary = "${fresh.id}\n独立域：$isolatedDomain\nSQLite：${String.format(Locale.US, "%.1f", storage.dbBytes / 1024.0)} KB · ${storage.kvCount} 个 KV 键",
            onDismissRequest = { detailTarget = null },
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("应用启用状态", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    Switch(
                        checked = fresh.enabled,
                        onCheckedChange = { next ->
                            runOp {
                                facade.setEnabled(fresh.id, next)
                                if (next) "已启用 ${fresh.id}" else "已停用 ${fresh.id}"
                            }
                        },
                    )
                }
                if (!fresh.approved) {
                    NexoCompactAction("批准高敏能力", icon = Icons.Rounded.VerifiedUser, enabled = !busy,
                        onClick = { approvalTarget = fresh })
                }
                if (permStates.isNotEmpty()) {
                    HorizontalDivider()
                    Text("颗粒度权限控制（可随时撤回）", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    permStates.forEach { st ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f).padding(end = 10.dp)) {
                                Text(st.label, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                                Text(
                                    st.description,
                                    fontSize = 11.sp,
                                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                )
                            }
                            Switch(
                                checked = st.granted,
                                onCheckedChange = { next ->
                                    facade.setPermissionGrant(fresh.id, st.capability, next)
                                },
                            )
                        }
                    }
                }
                HorizontalDivider()
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (fresh.id == MiniAppShowcaseCatalog.ID_FIELD_INSPECTION && fresh.version == "1.0.0") {
                        NexoCompactAction("无损升级至 v2.0.0", onClick = {
                            detailTarget = null
                            runOp {
                                val next = facade.installShowcaseApp("field_inspection_v2")
                                "已无损升级 ${next.manifest.name.resolve()} 至 v${next.version}（保留历史 SQLite 工单）"
                            }
                        })
                    }
                    if (snapshots.isNotEmpty()) {
                        NexoCompactAction("回滚至 v${snapshots.first()}", onClick = {
                            detailTarget = null
                            runOp {
                                val next = facade.rollback(fresh.id, snapshots.first())
                                "已回滚 ${next.manifest.name.resolve()} 至 v${next.version}"
                            }
                        })
                    }
                    NexoCompactAction("导出 .nexusapp", onClick = {
                        detailTarget = null
                        exportTarget = fresh
                        nexusAppExportLauncher.launch("${fresh.id}-v${fresh.version}.nexusapp")
                    })
                    NexoCompactAction("日志", onClick = {
                        detailTarget = null
                        logsTarget = fresh
                    })
                    if (fresh.manifest.contributes.preferences.isNotEmpty()) {
                        NexoCompactAction("偏好设置", onClick = {
                            detailTarget = null
                            onNavigate(AppRoute.Plugin2Preferences(fresh.id))
                        })
                    }
                    NexoCompactAction("卸载", onClick = {
                        detailTarget = null
                        uninstallTarget = fresh
                    })
                }
                MiuixDialogActions(
                    confirmText = "立即打开",
                    onCancel = { detailTarget = null },
                    onConfirm = {
                        detailTarget = null
                        launchMiniApp(fresh)
                    },
                )
            }
        }
    }

    blockedLaunchTarget?.let { target ->
        WindowDialog(
            show = true,
            title = target.manifest.name.resolve(),
            summary = PLUGIN2_APPROVAL_REQUIRED_MESSAGE,
            onDismissRequest = { blockedLaunchTarget = null },
        ) {
            MiuixDialogActions(
                confirmText = "去批准",
                onCancel = { blockedLaunchTarget = null },
                onConfirm = {
                    blockedLaunchTarget = null
                    detailTarget = target
                },
            )
        }
    }

    approvalTarget?.let { reviewed ->
        WindowDialog(
            show = true,
            title = "批准高敏能力",
            summary = "${reviewed.manifest.name.resolve()} · ${reviewed.id} · v${reviewed.version}",
            onDismissRequest = { approvalTarget = null },
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                plugin2ApprovalScopeLines(reviewed).forEach { line -> Text(line, fontSize = 13.sp) }
                Text("系统权限和应用内各项授权仍需分别确认。", fontSize = 12.sp,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                MiuixDialogActions(
                    confirmText = "确认批准",
                    confirmEnabled = !busy,
                    onCancel = { approvalTarget = null },
                    onConfirm = {
                        approvalTarget = null
                        runOp {
                            facade.approveInstallation(reviewed)
                            "已批准 ${reviewed.manifest.name.resolve()}"
                        }
                    },
                )
            }
        }
    }

    // ---- 6. Logs Dialog ----
    logsTarget?.let { target ->
        val logs = facade.logsFor(target.id)
        val fmt = remember { SimpleDateFormat("HH:mm:ss", Locale.getDefault()) }
        WindowDialog(
            show = true,
            title = "${target.manifest.name.resolve()} · 运行日志",
            summary = if (logs.isEmpty()) "暂无日志记录" else logs.takeLast(20).joinToString("\n") {
                "[${fmt.format(Date(it.timestamp))}] ${it.level}: ${it.message}"
            },
            onDismissRequest = { logsTarget = null },
        ) {
            MiuixDialogActions(
                confirmText = "清空日志",
                onCancel = { logsTarget = null },
                onConfirm = {
                    facade.clearLogs(target.id)
                    logsTarget = null
                },
            )
        }
    }

    // ---- 7. Uninstall Confirmation Dialog ----
    uninstallTarget?.let { target ->
        WindowDialog(
            show = true,
            title = "彻底卸载？",
            summary = "确定卸载 ${target.manifest.name.resolve()} (${target.id})？该应用专属 SQLite 数据库与授权记录将被同步清理。",
            onDismissRequest = { uninstallTarget = null },
        ) {
            MiuixDialogActions(
                confirmText = "彻底卸载",
                destructive = true,
                onCancel = { uninstallTarget = null },
                onConfirm = {
                    val victim = target
                    uninstallTarget = null
                    runOp {
                        facade.uninstallApp(victim.id)
                        "已卸载并清理 ${victim.id}"
                    }
                },
            )
        }
    }
}

@Composable
private fun ForgeHeroCard(
    hasShowcases: Boolean,
    busy: Boolean,
    onOpenForge: () -> Unit,
    onInstallShowcases: () -> Unit,
) {
    val primary = MiuixTheme.colorScheme.primary
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.linearGradient(
                        listOf(
                            primary.copy(alpha = 0.14f),
                            primary.copy(alpha = 0.03f),
                        ),
                    ),
                )
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(Icons.Rounded.AutoAwesome, contentDescription = null, tint = primary, modifier = Modifier.size(16.dp))
                Text("NEXO APP FORGE", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = primary, letterSpacing = 1.sp)
            }
            Text(
                "用自然语言打造专属 Mini App",
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                color = MiuixTheme.colorScheme.onSurface,
            )
            Text(
                "每个应用拥有独立界面排版、物理隔离 SQLite 数据库、精细能力授权与 .nexusapp 打包迁移能力。",
                fontSize = 12.sp,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                NexoCompactAction("开始创造", icon = Icons.Rounded.AutoAwesome, selected = true, enabled = !busy, onClick = onOpenForge)
                if (!hasShowcases) {
                    NexoCompactAction("体验双标杆应用", icon = Icons.Rounded.VerifiedUser, enabled = !busy, onClick = onInstallShowcases)
                }
            }
        }
    }
}

@Composable
private fun MiniAppLauncherTile(
    record: Plugin2Record,
    safeMode: Boolean,
    onLaunch: () -> Unit,
    onInspect: () -> Unit,
) {
    val m = record.manifest
    val accent = remember(m.miniApp?.accentColor, record.id) {
        resolveAccentColor(m.miniApp?.accentColor, record.id)
    }
    val squircleIcon = when (m.icon) {
        "engineering" -> Icons.Rounded.Engineering
        "analytics" -> Icons.Rounded.Analytics
        "build" -> Icons.Rounded.Build
        else -> Icons.Rounded.Apps
    }
    val statusColor = when {
        safeMode || record.trippedReason != null -> StatusError
        !record.approved -> StatusWarning
        !record.enabled -> MiuixTheme.colorScheme.onSurfaceVariantSummary
        else -> StatusSuccess
    }
    val statusText = when {
        safeMode -> "安全模式挂起"
        record.trippedReason != null -> "已熔断"
        !record.approved -> "待授权"
        !record.enabled -> "已停用"
        else -> "独立运行中"
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        onClick = onLaunch,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top,
            ) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(smoothShape(14.dp))
                        .background(
                            Brush.linearGradient(
                                listOf(accent, accent.copy(alpha = 0.72f)),
                            ),
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(squircleIcon, contentDescription = null, tint = Color.White, modifier = Modifier.size(22.dp))
                }
                Box(
                    modifier = Modifier
                        .clip(smoothShape(999.dp))
                        .clickable(onClick = onInspect)
                        .padding(4.dp),
                ) {
                    Icon(
                        Icons.Rounded.MoreHoriz,
                        contentDescription = "应用详情",
                        tint = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    m.name.resolve(),
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val cat = m.miniApp?.category?.takeIf { it.isNotBlank() } ?: "独立应用"
                Text(
                    "$cat · v${record.version}",
                    fontSize = 11.sp,
                    color = accent,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Text(
                m.description.resolve().ifBlank { record.id },
                fontSize = 12.sp,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Box(
                    Modifier
                        .size(7.dp)
                        .clip(smoothShape(999.dp))
                        .background(statusColor),
                )
                Text(statusText, fontSize = 11.sp, color = statusColor, fontWeight = FontWeight.Medium)
            }
        }
    }
}

@Composable
private fun CreateOptionTile(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(smoothShape(14.dp))
            .background(MiuixTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.5f))
            .border(0.6.dp, MiuixTheme.colorScheme.outline.copy(alpha = 0.25f), smoothShape(14.dp))
            .clickable(onClick = onClick)
            .padding(12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(smoothShape(10.dp))
                .background(MiuixTheme.colorScheme.primary.copy(alpha = 0.14f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, contentDescription = null, tint = MiuixTheme.colorScheme.primary, modifier = Modifier.size(19.dp))
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            Text(subtitle, fontSize = 11.sp, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ToolPluginRecordCard(
    record: Plugin2Record,
    safeMode: Boolean,
    snapshots: List<String>,
    onToggle: (Boolean) -> Unit,
    onOpenPage: (String, String) -> Unit,
    onOpenPreferences: () -> Unit,
    onReviewApproval: () -> Unit,
    onReload: () -> Unit,
    onRollback: (String?) -> Unit,
    onLogs: () -> Unit,
    onUninstall: () -> Unit,
) {
    val m = record.manifest
    val firstPage = m.contributes.configPage ?: m.contributes.uiEntries.firstNotNullOfOrNull { it.page }
    Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 5.dp)) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f).padding(end = 10.dp)) {
                    Text("${m.name.resolve()} v${record.version}", fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                    Text(
                        record.id + (if (safeMode) " · 安全模式挂起" else ""),
                        fontSize = 12.sp,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                }
                Switch(checked = record.enabled, onCheckedChange = onToggle)
            }
            record.trippedReason?.let { reason ->
                Text(reason, fontSize = 12.sp, color = MiuixTheme.colorScheme.error)
            }
            val desc = m.description.resolve()
            if (desc.isNotEmpty()) {
                Text(desc, fontSize = 13.sp, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
            }
            val summaryLines = m.permissionSummaryLines()
            if (summaryLines.isNotEmpty()) {
                Text(summaryLines.joinToString(" · "), fontSize = 11.sp, color = MiuixTheme.colorScheme.primary)
            }
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (!record.approved) {
                    NexoCompactAction("批准高敏能力", onClick = onReviewApproval)
                }
                if (firstPage != null) {
                    NexoCompactAction("打开界面", onClick = { onOpenPage(firstPage, m.name.resolve()) })
                }
                if (m.contributes.preferences.isNotEmpty()) {
                    NexoCompactAction("偏好设置", onClick = onOpenPreferences)
                }
                if (record.sourceKind == "dev") {
                    NexoCompactAction("热重载", onClick = onReload)
                }
                if (snapshots.isNotEmpty()) {
                    NexoCompactAction("回滚 v${snapshots.first()}", onClick = { onRollback(snapshots.first()) })
                }
                NexoCompactAction("日志", onClick = onLogs)
                NexoCompactAction("卸载", onClick = onUninstall)
            }
        }
    }
}

@Composable
private fun AuditLogRowCard(entry: CapabilityAuditRecord) {
    val fmt = remember { SimpleDateFormat("HH:mm:ss", Locale.getDefault()) }
    val statusColor = if (entry.allowed) StatusSuccess else StatusError
    Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 3.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f).padding(end = 8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    "${entry.appName} · ${entry.method}",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    "${fmt.format(Date(entry.timestamp))} · ${entry.capability} · ${entry.durationMs}ms · ${entry.detail}",
                    fontSize = 11.sp,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                if (entry.allowed) "允许" else "拦截",
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                color = statusColor,
                modifier = Modifier
                    .clip(smoothShape(999.dp))
                    .background(statusColor.copy(alpha = 0.14f))
                    .padding(horizontal = 9.dp, vertical = 4.dp),
            )
        }
    }
}

private fun resolveAccentColor(hex: String?, pluginId: String): Color {
    if (!hex.isNullOrBlank()) {
        runCatching { return Color(android.graphics.Color.parseColor(hex.trim())) }
    }
    val palette = listOf(
        Color(0xFF2563EB),
        Color(0xFF0D9488),
        Color(0xFF7C3AED),
        Color(0xFFDB2777),
        Color(0xFFEA580C),
        Color(0xFF059669),
    )
    return palette[abs(pluginId.hashCode()) % palette.size]
}
