package io.github.mangi.nexo.ui.screens.plugin2

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Security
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.mangi.nexo.agent.plugin2.Plugin2Record
import io.github.mangi.nexo.agent.plugin2.Plugin2RuntimeManager
import io.github.mangi.nexo.agent.plugin2.Plugin2Scaffold
import io.github.mangi.nexo.agent.plugin2.Plugin2Validator
import io.github.mangi.nexo.ui.components.MiuixDialogActions
import io.github.mangi.nexo.ui.components.MiuixScaffoldPage
import io.github.mangi.nexo.ui.components.NexoCompactAction
import io.github.mangi.nexo.ui.components.NexoSettingsTabs
import io.github.mangi.nexo.ui.navigation.AppRoute
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.InfiniteProgressIndicator
import top.yukonga.miuix.kmp.basic.Switch
import top.yukonga.miuix.kmp.basic.Text
import io.github.mangi.nexo.ui.components.NexoWindowDialog as WindowDialog
import top.yukonga.miuix.kmp.theme.MiuixTheme
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun Plugin2CenterScreen(
    onBack: () -> Unit,
    onNavigate: (AppRoute) -> Unit,
    title: String = "插件工坊",
    aboveContent: @Composable () -> Unit = {},
) {
    val appContext = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    val manager = remember(appContext) { Plugin2RuntimeManager.get(appContext) }
    val store = manager.store
    val rev by store.revisionFlow().collectAsState()

    var tab by rememberSaveable { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    var feedback by remember { mutableStateOf<String?>(null) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var logsTarget by remember { mutableStateOf<Plugin2Record?>(null) }
    var uninstallTarget by remember { mutableStateOf<Plugin2Record?>(null) }

    val records = remember(store, rev) { store.listRecords() }
    val devDirs = remember(store, rev) { store.listDevDirectories() }
    val safeMode = remember(store, rev) { store.isSafeMode() }

    val installedList = rememberLazyListState()
    val devList = rememberLazyListState()
    val safeList = rememberLazyListState()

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

    val zipPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            runOp {
                val installed = store.installFromZipUri(uri, approvePrivileged = true)
                "已安装 ${installed.manifest.name.resolve()} v${installed.version}"
            }
        }
    }

    MiuixScaffoldPage(
        title = title,
        compactTitle = true,
        listState = when (tab) {
            0 -> installedList
            1 -> devList
            else -> safeList
        },
        onBack = onBack,
        aboveContent = {
            Column {
                aboveContent()
                NexoSettingsTabs(
                    tabs = listOf("已安装 (${records.size})", "开发热更 (${devDirs.size})", "安全与总览"),
                    selectedTab = tab,
                    onTabSelected = { tab = it },
                )
                if (busy) {
                    Row(Modifier.fillMaxWidth().padding(10.dp), horizontalArrangement = Arrangement.Center) {
                        InfiniteProgressIndicator(size = 20.dp)
                    }
                }
                feedback?.let {
                    Text(it, color = MiuixTheme.colorScheme.primary, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp))
                }
                errorMessage?.let {
                    Text(it, color = MiuixTheme.colorScheme.error, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp))
                }
            }
        },
        actions = {
            IconButton(
                enabled = !busy,
                onClick = { zipPicker.launch(arrayOf("application/zip", "application/octet-stream", "*/*")) },
            ) {
                Icon(Icons.Rounded.FileUpload, contentDescription = "导入 .zip 插件包")
            }
            IconButton(
                enabled = !busy,
                onClick = {
                    runOp {
                        val id = "dev.quickstart_${(System.currentTimeMillis() / 1000) % 1000}"
                        val dir = File(store.devRoot, id.replace('.', '_'))
                        Plugin2Scaffold.create(dir, id, "示例随手记插件", "ui-app")
                        val rec = store.installFromDirectory(dir, sourceKind = "dev", approvePrivileged = true)
                        "已创建并安装示例插件 ${rec.id}"
                    }
                },
            ) {
                Icon(Icons.Rounded.Add, contentDescription = "创建示例插件")
            }
        },
    ) {
        when (tab) {
            0 -> {
                if (records.isEmpty()) {
                    item(key = "empty") {
                        Card(Modifier.fillMaxWidth().padding(16.dp)) {
                            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("尚未安装 Plugin 2.0 扩展", fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                                Text(
                                    "你可以直接在对话中对 Nexo 说：「帮我用 plugin-dev 做一个带界面的 XXX 插件」，或点击右上角 + 生成示例插件、上传 .zip 包。",
                                    fontSize = 13.sp,
                                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                )
                            }
                        }
                    }
                } else {
                    records.forEach { rec ->
                        item(key = rec.id) {
                            Plugin2RecordCard(
                                record = rec,
                                safeMode = safeMode,
                                snapshots = store.listSnapshots(rec.id),
                                onToggle = { enabled ->
                                    runOp {
                                        if (!enabled) manager.stopWorker(rec.id)
                                        store.setEnabled(rec.id, enabled)
                                        if (enabled) "已启用 ${rec.id}" else "已停用 ${rec.id}"
                                    }
                                },
                                onOpenPage = { pagePath, title ->
                                    onNavigate(AppRoute.Plugin2Page(rec.id, pagePath, title))
                                },
                                onOpenPreferences = { onNavigate(AppRoute.Plugin2Preferences(rec.id)) },
                                onReload = {
                                    runOp {
                                        manager.stopWorker(rec.id)
                                        val next = store.reload(rec.id)
                                        "热重载完成：${next.id} v${next.version}"
                                    }
                                },
                                onRollback = { ver ->
                                    runOp {
                                        manager.stopWorker(rec.id)
                                        val next = store.rollback(rec.id, ver)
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

            1 -> {
                item(key = "dev_root_card") {
                    Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("本地开发热更新目录", fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                            Text(store.devRoot.absolutePath, fontSize = 12.sp, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                            Text("支持由内置 Agent 或外部编辑器写入后一键校验与热安装。", fontSize = 12.sp, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                        }
                    }
                }
                devDirs.forEach { dir ->
                    item(key = dir.absolutePath) {
                        val report = remember(dir, rev) { Plugin2Validator.validateDirectory(dir) }
                        Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
                            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(
                                    report.manifest?.name?.resolve() ?: dir.name,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Text(
                                    "${report.manifest?.id ?: "未校验"} · ${if (report.ok) "体检通过" else "存在 ${report.errors.size} 个错误"}",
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
                                                val installed = store.installFromDirectory(dir, sourceKind = "dev", approvePrivileged = true)
                                                "已从 dev 安装：${installed.id} v${installed.version}"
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
                                    "开启后立即屏蔽所有第三方插件的 styleTokens 覆写、屏幕接管、Hook、斜杠命令与工具暴露，不卸载不丢数据。",
                                    fontSize = 12.sp,
                                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                )
                            }
                            Switch(
                                checked = safeMode,
                                onCheckedChange = { next ->
                                    if (next) manager.stopAllWorkers()
                                    store.setSafeMode(next)
                                },
                            )
                        }
                    }
                }
                item(key = "architecture_note") {
                    Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("运行时隔离保障", fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                            Text("• QuickJS 插件运行于独立 `:plugin2_sandbox` 进程（isolatedProcess），与 UI 隔离。", fontSize = 12.sp, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                            Text("• Node.js / Python 插件运行于 Linux 容器子进程，支持 JSON-RPC 2.0 与常驻模型反代。", fontSize = 12.sp, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                            Text("• 连续执行失败 3 次自动触发熔断器停止插件。", fontSize = 12.sp, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                        }
                    }
                }
            }
        }
    }

    logsTarget?.let { target ->
        val logs = manager.logsFor(target.id)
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
                    manager.clearLogs(target.id)
                    logsTarget = null
                },
            )
        }
    }

    uninstallTarget?.let { target ->
        WindowDialog(
            show = true,
            title = "卸载插件？",
            summary = "确定卸载 ${target.manifest.name.resolve()} (${target.id})？",
            onDismissRequest = { uninstallTarget = null },
        ) {
            MiuixDialogActions(
                confirmText = "卸载",
                destructive = true,
                onCancel = { uninstallTarget = null },
                onConfirm = {
                    val victim = target
                    uninstallTarget = null
                    runOp {
                        manager.stopWorker(victim.id)
                        store.uninstall(victim.id)
                        "已卸载 ${victim.id}"
                    }
                },
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Plugin2RecordCard(
    record: Plugin2Record,
    safeMode: Boolean,
    snapshots: List<String>,
    onToggle: (Boolean) -> Unit,
    onOpenPage: (String, String) -> Unit,
    onOpenPreferences: () -> Unit,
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
