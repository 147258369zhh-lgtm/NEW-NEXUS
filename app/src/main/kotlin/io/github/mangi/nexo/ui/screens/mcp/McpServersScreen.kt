package io.github.mangi.nexo.ui.screens.mcp

import android.content.Context
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Science
import androidx.compose.material.icons.rounded.Upload
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.mangi.nexo.R
import io.github.mangi.nexo.agent.mcp.McpConnectorAuthorization
import io.github.mangi.nexo.agent.mcp.McpServerManager
import io.github.mangi.nexo.agent.mcp.McpServerLifecycleService
import io.github.mangi.nexo.agent.mcp.validateMcpEndpoint
import io.github.mangi.nexo.agent.capability.McpPortableCodec
import io.github.mangi.nexo.agent.capability.McpPortableConfigService
import io.github.mangi.nexo.data.model.McpAuthorizationType
import io.github.mangi.nexo.data.model.McpCredential
import io.github.mangi.nexo.data.model.McpProtocolMode
import io.github.mangi.nexo.data.model.McpTransportType
import io.github.mangi.nexo.data.model.McpServerSetting
import io.github.mangi.nexo.data.model.McpToolDefinition
import io.github.mangi.nexo.data.repository.McpServerRepository
import io.github.mangi.nexo.data.repository.McpCredentialStatus
import io.github.mangi.nexo.ui.components.ListEmptyState
import io.github.mangi.nexo.ui.components.DetailListRow
import io.github.mangi.nexo.ui.components.NexoIconTile
import io.github.mangi.nexo.ui.components.NexoIconTone
import io.github.mangi.nexo.ui.components.NexoStatusPill
import io.github.mangi.nexo.ui.components.NexoStatusTone
import io.github.mangi.nexo.ui.components.NexoUiMetrics
import io.github.mangi.nexo.ui.components.MiuixDialogActions
import io.github.mangi.nexo.ui.components.MiuixScaffoldPage
import io.github.mangi.nexo.ui.components.NexoSettingsTabs
import io.github.mangi.nexo.ui.components.nexoCardSurface
import io.github.mangi.nexo.ui.navigation.AppRoute
import io.github.mangi.nexo.ui.navigation.EntryBackHandler
import io.github.mangi.nexo.ui.pages.providers.TagChip
import io.github.mangi.nexo.ui.pages.providers.TagChipTone
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.util.UUID
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.BasicComponentDefaults
import io.github.mangi.nexo.ui.components.NexoSettingsCard as Card
import top.yukonga.miuix.kmp.basic.Icon
import io.github.mangi.nexo.ui.components.NexoIconButton as IconButton
import top.yukonga.miuix.kmp.basic.InfiniteProgressIndicator
import io.github.mangi.nexo.ui.components.NexoSettingsSmallTitle as SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import io.github.mangi.nexo.ui.components.NexoTextButton as TextButton
import io.github.mangi.nexo.ui.components.NexoTextField as TextField
import io.github.mangi.nexo.ui.components.NexoSettingsArrowPreference as ArrowPreference
import io.github.mangi.nexo.ui.components.NexoSettingsSwitchPreference as SwitchPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme
import io.github.mangi.nexo.ui.components.NexoWindowDialog as WindowDialog
import org.json.JSONObject

@Composable
internal fun McpServersScreen(
    onNavigate: (AppRoute) -> Unit,
    onBack: () -> Unit,
) = McpServersContent(
    onOpenServer = { onNavigate(AppRoute.McpServerDetail(it)) },
    onBack = onBack,
)

/** Owns a single page scaffold. The host's tab bar is shown on the installed list only. */
@Composable
internal fun McpWorkshopScreen(
    onBack: () -> Unit,
    onOpenCatalog: (String) -> Unit,
    embedded: Boolean = false,
    onNonMcpPreset: (String) -> Unit = {},
    aboveContent: @Composable () -> Unit = {},
) {
    var serverId by rememberSaveable { mutableStateOf<String?>(null) }
    val selectedServer = serverId
    var automaticAuthorization by rememberSaveable { mutableStateOf(false) }
    val stateHolder = rememberSaveableStateHolder()
    EntryBackHandler(enabled = selectedServer != null) { serverId = null }
    if (selectedServer == null) {
        stateHolder.SaveableStateProvider("mcp-workshop-list") {
            McpServersContent(
                onOpenServer = { automaticAuthorization = false; serverId = it },
                onAuthorizePreset = { automaticAuthorization = true; serverId = it },
                onBack = onBack,
                workshop = true,
                compactTitle = embedded,
                onNonMcpPreset = onNonMcpPreset,
                aboveContent = aboveContent,
            )
        }
    } else {
        McpServerDetailScreen(
            serverId = selectedServer,
            onBack = { serverId = null },
            onOpenCatalog = { onOpenCatalog(selectedServer) },
            workshop = true,
            startAuthorization = automaticAuthorization,
            onAuthorizationPresented = { automaticAuthorization = false },
        )
    }
}

@Composable
private fun McpServersContent(
    onOpenServer: (String) -> Unit,
    onBack: () -> Unit,
    workshop: Boolean = false,
    compactTitle: Boolean = false,
    onAuthorizePreset: (String) -> Unit = onOpenServer,
    onNonMcpPreset: (String) -> Unit = {},
    aboveContent: @Composable () -> Unit = {},
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val scope = rememberCoroutineScope()
    var refreshServersKey by remember { mutableIntStateOf(0) }
    val serversLoad = rememberMcpServersLoadState(refreshServersKey)
    val servers = (serversLoad as? McpServersLoadState.Loaded)?.servers.orEmpty()
    val directoryById by produceState<Map<String, EtaConnectorCatalogEntry>>(emptyMap(), workshop, context.applicationContext) {
        if (workshop) value = withContext(Dispatchers.IO) {
            runCatchingPreservingCancellation { EtaConnectorCatalog.read(context.applicationContext).associateBy { "eta-mcp-${it.id}" } }
                .getOrDefault(emptyMap())
        }
    }
    var showAdd by remember { mutableStateOf(false) }
    var showPresets by rememberSaveable { mutableStateOf(false) }
    var localSetup by remember { mutableStateOf<EtaConnectorCatalogEntry?>(null) }
    var addingPreset by remember { mutableStateOf<String?>(null) }
    var name by remember { mutableStateOf("") }
    var url by remember { mutableStateOf("") }
    var token by remember { mutableStateOf("") }
    var transportType by remember { mutableStateOf(McpTransportType.HTTP) }
    var stdioCommand by remember { mutableStateOf("") }
    var stdioArguments by remember { mutableStateOf("") }
    var launchCommand by remember { mutableStateOf("") }
    var workingDirectory by remember { mutableStateOf("") }
    var executionTarget by remember { mutableStateOf("android") }
    var linuxBackend by remember { mutableStateOf("proot") }
    var working by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val portableService = remember(context.applicationContext) {
        McpPortableConfigService(context.applicationContext)
    }
    var batchWorking by remember { mutableStateOf(false) }
    var selectedTab by rememberSaveable { mutableStateOf(0) }
    val connectionsListState = rememberLazyListState()
    val transferListState = rememberLazyListState()

    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null || batchWorking) return@rememberLauncherForActivityResult
        scope.launch {
            batchWorking = true
            val result = withContext(Dispatchers.IO) {
                runCatchingPreservingCancellation {
                    portableService.importJson(readBoundedMcpConfig(context, uri))
                }
            }
            batchWorking = false
            result.onSuccess { imported ->
                val credentialHint = if (imported.credentialRequired > 0) {
                    "；${imported.credentialRequired} 个连接需要配置令牌后才能使用"
                } else ""
                val duplicateHint = if (imported.skippedDuplicates > 0) {
                    "；跳过 ${imported.skippedDuplicates} 个重复地址"
                } else ""
                Toast.makeText(
                    context,
                    "已导入 ${imported.imported} 个 MCP 连接$credentialHint$duplicateHint",
                    Toast.LENGTH_LONG,
                ).show()
            }.onFailure {
                Toast.makeText(context, it.message ?: "MCP 连接导入失败", Toast.LENGTH_LONG).show()
            }
        }
    }

    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri == null || batchWorking) return@rememberLauncherForActivityResult
        scope.launch {
            batchWorking = true
            val result = withContext(Dispatchers.IO) {
                runCatchingPreservingCancellation {
                    val json = portableService.exportJson()
                    val output = context.contentResolver.openOutputStream(uri)
                        ?: error("无法写入所选文件")
                    output.bufferedWriter(Charsets.UTF_8).use { it.write(json) }
                    servers.size
                }
            }
            batchWorking = false
            Toast.makeText(
                context,
                result.fold(
                    onSuccess = { "已导出 $it 个 MCP 连接，未包含任何令牌" },
                    onFailure = { it.message ?: "MCP 连接导出失败" },
                ),
                Toast.LENGTH_LONG,
            ).show()
        }
    }

    val catalogOpen = workshop && showPresets
    val showConnections = workshop || selectedTab == 0
    fun openAdd() {
        if (workshop) showPresets = true else showAdd = true
    }
    fun selectPreset(preset: McpWorkshopPreset) {
        if (addingPreset != null || batchWorking || serversLoad !is McpServersLoadState.Loaded) return
        addingPreset = preset.id
        scope.launch {
            val result = try {
                withContext(Dispatchers.IO) {
                    runCatchingPreservingCancellation {
                        // Recheck current storage; the deterministic ID also protects concurrent preset adds.
                        preset.installedIn(McpServerRepository.servers()) ?: try {
                            McpServerRepository.addUnconfigured(preset.draft())
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (failure: Exception) {
                            preset.installedIn(McpServerRepository.servers()) ?: throw failure
                        }
                    }
                }
            } finally {
                addingPreset = null
            }
            result.onSuccess {
                showPresets = false
                if (preset.opensAuthorization && (McpConnectorAuthorization.acceptsOAuthRegistration(it) ||
                    McpConnectorAuthorization.officialCredentialPage(it) != null)) {
                    val existingCredential = withContext(Dispatchers.IO) {
                        runCatchingPreservingCancellation { McpServerRepository.credentialStatus(it.id) }
                            .getOrDefault(McpCredentialStatus.UNAVAILABLE)
                    }
                    if (existingCredential == McpCredentialStatus.MISSING) onAuthorizePreset(it.id)
                    else onOpenServer(it.id)
                } else onOpenServer(it.id)
            }.onFailure {
                Toast.makeText(context, "未能添加预设，请重试", Toast.LENGTH_SHORT).show()
            }
        }
    }

    EntryBackHandler(enabled = catalogOpen) {
        if (addingPreset == null && !batchWorking) showPresets = false
    }
    if (catalogOpen) {
        McpWorkshopPresetCatalog(
            serversLoad = serversLoad,
            addingPreset = addingPreset,
            transferRunning = batchWorking,
            onBack = { if (addingPreset == null && !batchWorking) showPresets = false },
            onPreset = ::selectPreset,
            onManual = { entry ->
                name = entry?.name.orEmpty()
                url = if (entry?.id == "lexiang") entry.endpoint.orEmpty() + "?company_from=" else entry?.endpoint.orEmpty()
                token = ""
                transportType = McpTransportType.HTTP
                stdioCommand = ""
                stdioArguments = ""
                launchCommand = ""
                workingDirectory = ""
                executionTarget = "android"
                linuxBackend = "proot"
                error = null
                showAdd = true
            },
            onLocalSetup = { localSetup = it },
            onNonMcpPreset = { id ->
                showPresets = false
                onNonMcpPreset(id)
            },
            onImport = { importLauncher.launch(arrayOf("application/json", "text/plain", "application/octet-stream")) },
            onExport = { exportLauncher.launch("nexo-mcp-connections.json") },
            onRetry = { refreshServersKey++ },
        )
    } else MiuixScaffoldPage(
        title = if (workshop) "MCP 工坊" else stringResource(R.string.route_mcp_servers),
        onBack = onBack,
        compactTitle = compactTitle,
        listState = if (showConnections) connectionsListState else transferListState,
        aboveContent = {
            Column {
                if (workshop) aboveContent() else NexoSettingsTabs(
                    tabs = listOf(stringResource(R.string.settings_tab_connections), stringResource(R.string.settings_tab_transfer)),
                    selectedTab = selectedTab,
                    onTabSelected = { selectedTab = it },
                )
                if (batchWorking) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        InfiniteProgressIndicator(size = 18.dp)
                        Text("正在迁移 MCP 连接…", style = MiuixTheme.textStyles.footnote1)
                    }
                }
                if (serversLoad is McpServersLoadState.Failed) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(R.string.mcp_servers_load_failed), modifier = Modifier.weight(1f), color = MiuixTheme.colorScheme.error)
                        TextButton(text = stringResource(R.string.action_retry), onClick = { refreshServersKey++ })
                    }
                }
            }
        },
        actions = {
            if (workshop) {
                TextButton(
                    text = "添加",
                    enabled = !batchWorking,
                    modifier = Modifier.padding(end = 8.dp),
                    onClick = ::openAdd,
                )
            } else {
                IconButton(enabled = !batchWorking, onClick = ::openAdd) {
                    Icon(Icons.Rounded.Add, contentDescription = stringResource(R.string.mcp_add_server))
                }
            }
        },
    ) {
        if (!workshop && showConnections) item(key = "mcp_overview") {
            if (serversLoad is McpServersLoadState.Loaded) McpConnectionOverviewCard(servers)
        }
        if (showConnections) {
            when (serversLoad) {
                McpServersLoadState.Loading -> item(key = "servers_loading") { Text(
                    text = stringResource(R.string.mcp_servers_loading),
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 18.dp),
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                ) }
                McpServersLoadState.Failed -> Unit
                is McpServersLoadState.Loaded -> {
                    item(key = "servers_heading") { SmallTitle(
                        stringResource(R.string.mcp_configured_servers, servers.size),
                        modifier = Modifier.padding(start = 4.dp, bottom = 2.dp),
                    ) }
                    if (shouldShowMcpServersEmptyState(serversLoad)) {
                        item(key = "servers_empty") { Card(Modifier.padding(horizontal = 16.dp).padding(bottom = NexoUiMetrics.groupGap)) {
                            ListEmptyState(
                                title = stringResource(R.string.mcp_empty_title),
                                summary = stringResource(R.string.mcp_empty_summary),
                                icon = Icons.Rounded.Hub,
                                action = {
                                    TextButton(text = stringResource(R.string.mcp_add_server), onClick = ::openAdd)
                                },
                            )
                        } }
                    } else {
                        servers.forEach { server ->
                            item(key = "server:${server.id}") {
                                if (workshop) McpWorkshopServerRow(server, directoryById[server.id]) { onOpenServer(server.id) }
                                else McpServerListCard(server) { onOpenServer(server.id) }
                            }
                        }
                    }
                }
            }
        }
        if (!workshop && selectedTab == 1) item(key = "portable") {
            SmallTitle("批量迁移", modifier = Modifier.padding(start = 4.dp, bottom = 2.dp))
            Card(
                modifier = Modifier
                    .padding(horizontal = 16.dp)
                    .padding(bottom = NexoUiMetrics.groupGap),
            ) {
                DetailListRow(
                    title = "导入 MCP 连接",
                    subtitle = "读取 ${io.github.mangi.nexo.agent.capability.McpPortableCodec.SCHEMA} JSON；令牌和本机凭据不会随文件导入",
                    icon = Icons.Rounded.Upload,
                    value = if (batchWorking) "处理中" else "选择 JSON",
                    enabled = !batchWorking,
                    onClick = {
                        importLauncher.launch(
                            arrayOf("application/json", "text/plain", "application/octet-stream"),
                        )
                    },
                )
                DetailListRow(
                    title = "导出 MCP 连接",
                    subtitle = "仅导出名称、地址、协议、认证类型和工具偏好，不导出 Bearer Token",
                    icon = Icons.Rounded.Download,
                    value = when (serversLoad) {
                        McpServersLoadState.Loading -> stringResource(R.string.mcp_servers_loading)
                        McpServersLoadState.Failed -> stringResource(R.string.mcp_servers_load_failed)
                        is McpServersLoadState.Loaded -> if (servers.isEmpty()) "暂无连接" else "${servers.size} 个连接"
                    },
                    enabled = serversLoad is McpServersLoadState.Loaded && servers.isNotEmpty() && !batchWorking,
                    onClick = { exportLauncher.launch("nexo-mcp-connections.json") },
                )
            }
        }
    }

    localSetup?.let { entry ->
        EtaStdioSetupDialog(
            entry = entry,
            onDismiss = { localSetup = null },
            onSaved = { id ->
                localSetup = null
                showPresets = false
                onOpenServer(id)
            },
        )
    }

    WindowDialog(
        show = showAdd,
        title = stringResource(R.string.mcp_add_server),
        onDismissRequest = { if (!working) { showAdd = false; token = ""; error = null } },
    ) {
        // 只有表单滚动，按钮固定在底部：输入法弹出或错误较长时确认操作仍然可达。
        Column(modifier = Modifier.fillMaxWidth().heightIn(max = 520.dp)) {
            Column(
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState()),
            ) {
                TextField(
                    value = name,
                    onValueChange = { name = it },
                    label = stringResource(R.string.mcp_server_name),
                    singleLine = true,
                    enabled = !working,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(
                        text = "HTTP",
                        onClick = { transportType = McpTransportType.HTTP },
                        enabled = !working,
                    )
                    TextButton(
                        text = "STDIO",
                        onClick = { transportType = McpTransportType.STDIO },
                        enabled = !working,
                    )
                    Text(
                        text = if (transportType == McpTransportType.HTTP) "远程或本机 HTTP" else "启动本地子进程",
                        style = MiuixTheme.textStyles.footnote2,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        modifier = Modifier.align(Alignment.CenterVertically),
                    )
                }
                if (transportType == McpTransportType.HTTP) {
                    TextField(
                        value = url,
                        onValueChange = { url = it },
                        label = stringResource(R.string.mcp_server_url),
                        singleLine = true,
                        enabled = !working,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    TextField(
                        value = token,
                        onValueChange = { token = it },
                        label = stringResource(R.string.mcp_bearer_optional),
                        singleLine = true,
                        enabled = !working,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    TextField(
                        value = launchCommand,
                        onValueChange = { launchCommand = it },
                        label = "本机服务启动命令（可选）",
                        singleLine = true,
                        enabled = !working,
                        modifier = Modifier.fillMaxWidth(),
                    )
                } else {
                    TextField(
                        value = stdioCommand,
                        onValueChange = { stdioCommand = it },
                        label = "stdio 命令或可执行文件",
                        singleLine = true,
                        enabled = !working,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    TextField(
                        value = stdioArguments,
                        onValueChange = { stdioArguments = it },
                        label = "参数（每行一个）",
                        enabled = !working,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                if (transportType == McpTransportType.STDIO || launchCommand.isNotBlank()) {
                    McpExecutionBindingPicker(executionTarget, linuxBackend, !working,
                        onTarget = { executionTarget = it }, onBackend = { linuxBackend = it })
                }
                TextField(
                    value = workingDirectory,
                    onValueChange = { workingDirectory = it },
                    label = "工作目录（可选）",
                    singleLine = true,
                    enabled = !working,
                    modifier = Modifier.fillMaxWidth(),
                )
                error?.let {
                    Text(
                        text = it,
                        style = MiuixTheme.textStyles.body2,
                        color = MiuixTheme.colorScheme.error,
                    )
                }
            }
            MiuixDialogActions(
                modifier = Modifier.padding(top = 16.dp),
                confirmText = if (working) {
                    stringResource(R.string.mcp_connecting)
                } else {
                    stringResource(R.string.mcp_add_server)
                },
                confirmEnabled = !working,
                cancelEnabled = !working,
                onCancel = { showAdd = false; token = ""; error = null },
                onConfirm = {
                    val normalizedName = name.trim()
                    val normalizedUrl = url.trim()
                    error = when {
                        normalizedName.isBlank() -> resources.getString(R.string.mcp_name_required)
                        transportType == McpTransportType.HTTP -> runCatching { validateMcpEndpoint(normalizedUrl) }
                            .exceptionOrNull()?.message
                        stdioCommand.isBlank() -> "请填写 MCP stdio 启动命令"
                        else -> null
                    }
                    if (error == null) scope.launch {
                        working = true
                        val result = withContext(Dispatchers.IO) {
                            runCatchingPreservingCancellation {
                                val draft = McpServerSetting(
                                    id = UUID.randomUUID().toString(),
                                    name = normalizedName,
                                    url = normalizedUrl,
                                    transportType = transportType,
                                    protocolMode = McpProtocolMode.AUTO,
                                    authorizationType = if (token.isBlank()) {
                                        McpAuthorizationType.NONE
                                    } else {
                                        McpAuthorizationType.BEARER
                                    },
                                    stdioCommand = stdioCommand.trim(),
                                    stdioArguments = stdioArguments.lineSequence()
                                        .map(String::trim)
                                        .filter(String::isNotBlank)
                                        .toList(),
                                    launchCommand = launchCommand.trim(),
                                    workingDirectory = workingDirectory.trim(),
                                    executionTarget = executionTarget,
                                    linuxBackend = linuxBackend,
                                )
                                val discovered = McpServerManager.discover(draft, token)
                                McpServerRepository.add(discovered, token)
                            }
                        }
                        working = false
                        result.onSuccess {
                            showAdd = false
                            name = ""
                            url = ""
                            token = ""
                            stdioCommand = ""
                            stdioArguments = ""
                            launchCommand = ""
                            workingDirectory = ""
                            executionTarget = "android"
                            linuxBackend = "proot"
                            error = null
                            Toast.makeText(
                                context,
                                resources.getString(R.string.mcp_server_added, it.tools.size),
                                Toast.LENGTH_SHORT,
                            ).show()
                            if (workshop) {
                                showPresets = false
                                onOpenServer(it.id)
                            }
                        }.onFailure {
                            error = it.message ?: resources.getString(R.string.mcp_connection_failed)
                        }
                    }
                },
            )
        }
    }
}

@Composable
private fun McpConnectionOverviewCard(servers: List<McpServerSetting>) {
    val healthy = servers.count { it.enabled && it.lastError.isNullOrBlank() && it.lastHealthyAt != null }
    val tools = servers.sumOf { it.activeTools.size }
    Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            NexoIconTile(Icons.Rounded.Hub, tone = NexoIconTone.TOOL, size = 42.dp, glyphSize = 22.dp)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("MCP 连接", style = MiuixTheme.textStyles.title3, fontWeight = FontWeight.SemiBold)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    TagChip("${servers.size} 个连接")
                    TagChip("$tools 项工具", TagChipTone.Emphasized)
                    if (servers.isNotEmpty()) TagChip("$healthy 个正常")
                }
            }
            NexoStatusPill(
                text = if (servers.isEmpty()) "未配置" else if (healthy > 0) "曾连接成功" else "待连接",
                tone = if (healthy > 0) NexoStatusTone.Positive else NexoStatusTone.Neutral,
            )
        }
    }
}

@Composable
private fun McpServerListCard(server: McpServerSetting, onClick: () -> Unit) {
    val failed = server.lastError?.isNotBlank() == true
    val status = when {
        !server.enabled -> "已停用" to NexoStatusTone.Neutral
        failed -> "需处理" to NexoStatusTone.Danger
        server.lastHealthyAt != null -> "最近检测成功" to NexoStatusTone.Positive
        else -> "待检测" to NexoStatusTone.Warning
    }
    Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onClick)
                .padding(horizontal = 16.dp, vertical = 13.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            NexoIconTile(
                icon = Icons.Rounded.Hub,
                tone = if (failed) NexoIconTone.RISK else NexoIconTone.TOOL,
            )
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = server.name,
                        modifier = Modifier.weight(1f),
                        style = MiuixTheme.textStyles.body1,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    NexoStatusPill(text = status.first, tone = status.second)
                }
                Text(
                    text = when {
                        !server.enabled -> "启用连接后可使用已开放的工具"
                        failed -> server.lastError.orEmpty().take(90)
                        server.lastHealthyAt == null -> "打开连接详情并刷新工具列表"
                        server.activeTools.isEmpty() -> "打开连接详情并启用需要的工具"
                        server.transportType == McpTransportType.STDIO -> server.stdioCommand
                        else -> server.url
                    },
                    style = MiuixTheme.textStyles.footnote1,
                    color = if (failed) MiuixTheme.colorScheme.error else MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    TagChip(if (server.transportType == McpTransportType.STDIO) "STDIO · ${mcpExecutionLabel(server.executionTarget, server.linuxBackend)}" else "HTTP")
                    TagChip("${server.activeTools.size}/${server.tools.size} 工具", TagChipTone.Emphasized)
                }
            }
            Icon(
                imageVector = Icons.Rounded.ChevronRight,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
                tint = MiuixTheme.colorScheme.onSurfaceVariantActions,
            )
        }
    }
}

private fun readBoundedMcpConfig(context: Context, uri: Uri): String {
    val input = context.contentResolver.openInputStream(uri) ?: error("无法读取所选文件")
    input.use { stream ->
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
        while (true) {
            val count = stream.read(buffer)
            if (count < 0) break
            if (output.size() + count > McpPortableCodec.MAX_BYTES) {
                error("MCP 配置文件超过 256 KiB 上限")
            }
            output.write(buffer, 0, count)
        }
        return output.toString(Charsets.UTF_8.name())
    }
}

@Composable
internal fun McpServerDetailScreen(
    serverId: String,
    onBack: () -> Unit,
    onOpenCatalog: () -> Unit,
    workshop: Boolean = false,
    startAuthorization: Boolean = false,
    onAuthorizationPresented: () -> Unit = {},
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val scope = rememberCoroutineScope()
    var refreshServersKey by remember { mutableIntStateOf(0) }
    val serversLoad = rememberMcpServersLoadState(refreshServersKey)
    val servers = (serversLoad as? McpServersLoadState.Loaded)?.servers.orEmpty()
    val server = servers.firstOrNull { it.id == serverId }
    val savedPreset = workshop && serverId.startsWith("eta-mcp-")
    var working by remember { mutableStateOf(false) }
    var pendingRiskyTool by remember { mutableStateOf<McpToolDefinition?>(null) }
    var showDelete by remember { mutableStateOf(false) }
    var showToken by remember { mutableStateOf(false) }
    var personalTokenTarget by remember(serverId) { mutableStateOf<McpServerSetting?>(null) }
    var showExecution by remember { mutableStateOf(false) }
    var showOAuth by rememberSaveable(serverId) { mutableStateOf(false) }
    var autoLaunchOAuth by rememberSaveable(serverId) { mutableStateOf(false) }
    val officialCredentialPage = server?.let(McpConnectorAuthorization::officialCredentialPage)
    val knownBrowserPreset by produceState(false, workshop, server?.url, context.applicationContext) {
        val saved = server
        value = if (workshop && saved != null) withContext(Dispatchers.IO) {
            runCatchingPreservingCancellation {
                EtaConnectorCatalog.read(context.applicationContext).any { row ->
                    val preset = row.toRemotePreset()
                    preset != null && preset.auth == McpPresetAuth.BROWSER_OAUTH && preset.matchesEndpoint(saved)
                }
            }.getOrDefault(false)
        } else false
    }
    LaunchedEffect(startAuthorization, server?.id) {
        if (startAuthorization && server != null) {
            autoLaunchOAuth = true
            showOAuth = true
            onAuthorizationPresented()
        }
    }
    var selectedExecutionTarget by remember { mutableStateOf("android") }
    var selectedLinuxBackend by remember { mutableStateOf("proot") }
    var tokenRevision by remember(serverId) { mutableStateOf<String?>(null) }
    var tokenRevisionReady by remember(serverId) { mutableStateOf(false) }
    var token by remember { mutableStateOf("") }
    var credentialName by remember(serverId) { mutableStateOf("") }
    var protectedInput by remember(serverId) { mutableStateOf("") }
    var tokenError by remember(serverId) { mutableStateOf<String?>(null) }
    var credentialStatus by remember(serverId) { mutableStateOf<McpCredentialStatus?>(null) }
    var debugTool by remember(serverId) { mutableStateOf<McpToolDefinition?>(null) }
    var debugArgs by remember(serverId) { mutableStateOf("{}") }
    var debugResult by remember(serverId) { mutableStateOf<String?>(null) }
    var debugFailed by remember(serverId) { mutableStateOf(false) }
    var debugWorking by remember { mutableStateOf(false) }
    var selectedTab by rememberSaveable(serverId) { mutableStateOf(0) }
    val connectionListState = rememberLazyListState()
    val toolsListState = rememberLazyListState()

    fun changeSetting(id: String, parameters: org.json.JSONObject) {
        if (working) return
        working = true
        scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    io.github.mangi.nexo.agent.control.NexoSettingsControlPlane.get(context).applyJson(
                        id, parameters, io.github.zhh_lgtm.nexo.application.api.SettingsActorKind.LOCAL_USER, "mcp_settings")
                }
            } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled
            } catch (_: Exception) { Toast.makeText(context, "设置未保存，请重试", Toast.LENGTH_SHORT).show()
            } finally { working = false }
        }
    }

    LaunchedEffect(server, working) {
        if (working) return@LaunchedEffect
        credentialStatus = null
        if (server != null && server.authorizationType != McpAuthorizationType.NONE) {
            credentialStatus = withContext(Dispatchers.IO) { McpServerRepository.credentialStatus(serverId) }
        }
    }

    WindowDialog(
        show = showExecution && server != null,
        title = "MCP 运行位置",
        onDismissRequest = { if (!working) showExecution = false },
    ) {
        McpExecutionBindingPicker(selectedExecutionTarget, selectedLinuxBackend, !working,
            onTarget = { selectedExecutionTarget = it }, onBackend = { selectedLinuxBackend = it })
        MiuixDialogActions(confirmText = "保存", confirmEnabled = !working,
            onCancel = { showExecution = false },
            onConfirm = {
                server?.let {
                    changeSetting("settings.mcp_server", JSONObject().put("serverId", it.id).put("enabled", it.enabled)
                        .put("executionTarget", selectedExecutionTarget).put("linuxBackend", selectedLinuxBackend))
                }
                showExecution = false
            })
    }

    MiuixScaffoldPage(
        title = server?.name ?: stringResource(R.string.route_mcp_server_detail),
        onBack = onBack,
        compactTitle = workshop,
        listState = if (selectedTab == 0) connectionListState else toolsListState,
        aboveContent = {
            if (server != null) Column {
                NexoSettingsTabs(
                    tabs = listOf(stringResource(R.string.settings_tab_connections), stringResource(R.string.settings_tab_tools)),
                    selectedTab = selectedTab,
                    onTabSelected = { selectedTab = it },
                )
                if (working || debugWorking) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        InfiniteProgressIndicator(size = 18.dp)
                        Text(if (debugWorking) "工具运行中…" else "正在更新连接…", style = MiuixTheme.textStyles.footnote1)
                    }
                }
                server.lastError?.takeIf(String::isNotBlank)?.let { message ->
                    Text(message, color = MiuixTheme.colorScheme.error, style = MiuixTheme.textStyles.footnote1,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp))
                }
            }
        },
        actions = {
            IconButton(
                enabled = server != null && !working,
                onClick = {
                    scope.launch {
                        working = true
                        try {
                            val result = withContext(Dispatchers.IO) {
                                runCatchingPreservingCancellation { McpServerManager.refresh(serverId) }
                            }
                            Toast.makeText(
                                context,
                                result.fold(
                                    onSuccess = { resources.getString(R.string.mcp_refreshed, it.tools.size) },
                                    onFailure = { it.message ?: resources.getString(R.string.mcp_refresh_failed) },
                                ),
                                Toast.LENGTH_SHORT,
                            ).show()
                        } finally { working = false }
                    }
                },
            ) {
                Icon(
                    imageVector = Icons.Rounded.Refresh,
                    contentDescription = stringResource(R.string.mcp_refresh_tools),
                )
            }
        },
    ) {
        if (server == null) {
            item(key = "missing") {
                when (serversLoad) {
                    McpServersLoadState.Loading -> Text(
                        stringResource(R.string.mcp_servers_loading),
                        modifier = Modifier.padding(16.dp),
                    )
                    McpServersLoadState.Failed -> Column(Modifier.padding(16.dp)) {
                        Text(stringResource(R.string.mcp_servers_load_failed))
                        TextButton(
                            text = stringResource(R.string.action_retry),
                            onClick = { refreshServersKey++ },
                        )
                    }
                    is McpServersLoadState.Loaded -> ListEmptyState(title = stringResource(R.string.mcp_server_missing))
                }
            }
            return@MiuixScaffoldPage
        }
        if (selectedTab == 0 && savedPreset && server.lastHealthyAt == null) item(key = "preset-setup") {
            val needsToken = server.authorizationType != McpAuthorizationType.NONE &&
                credentialStatus != McpCredentialStatus.AVAILABLE
            Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
                DetailListRow(
                    title = "预设已添加",
                    subtitle = "尚未验证连接。检测后可在「工具」里启用所需工具。",
                    icon = Icons.Rounded.Hub,
                    tone = NexoIconTone.TOOL,
                    value = if (needsToken) "先配置凭据" else null,
                )
            }
        }
        if (selectedTab == 0) item(key = "server") {
            SmallTitle(stringResource(R.string.mcp_server_settings))
            Card(
                modifier = Modifier
                    .padding(horizontal = 16.dp)
                    .padding(bottom = 12.dp),
            ) {
                SwitchPreference(
                    title = stringResource(R.string.mcp_enable_server),
                    summary = if (server.transportType == McpTransportType.STDIO) {
                        "STDIO · ${server.stdioCommand}"
                    } else {
                        "HTTP · ${server.url}"
                    },
                    checked = server.enabled,
                    onCheckedChange = { enabled ->
                        changeSetting("settings.mcp_server", org.json.JSONObject().put("serverId", serverId).put("enabled", enabled))
                    },
                )
                if (server.transportType == McpTransportType.STDIO || server.launchCommand.isNotBlank()) {
                    ArrowPreference(title = "运行位置",
                        summary = mcpExecutionLabel(server.executionTarget, server.linuxBackend),
                        onClick = {
                            if (!working) {
                                selectedExecutionTarget = server.executionTarget
                                selectedLinuxBackend = server.linuxBackend
                                showExecution = true
                            }
                        })
                }
                if (server.authorizationType != McpAuthorizationType.OAUTH &&
                    !(officialCredentialPage != null && server.authorizationType == McpAuthorizationType.HEADERS) &&
                    (server.transportType != McpTransportType.STDIO || server.authorizationType == McpAuthorizationType.STDIO_ENV)) ArrowPreference(
                    title = when (server.authorizationType) {
                        McpAuthorizationType.STDIO_ENV -> "环境变量"
                        McpAuthorizationType.HEADERS -> "专用请求头"
                        McpAuthorizationType.URL_KEY -> "URL Key"
                        else -> stringResource(R.string.mcp_update_token)
                    },
                    summary = stringResource(
                        when {
                            server.authorizationType == McpAuthorizationType.NONE -> R.string.mcp_no_authentication
                            credentialStatus == McpCredentialStatus.UNAVAILABLE -> R.string.mcp_credentials_unavailable
                            credentialStatus == McpCredentialStatus.MISSING -> R.string.mcp_credentials_missing
                            credentialStatus == McpCredentialStatus.AVAILABLE -> R.string.mcp_token_configured
                            else -> R.string.mcp_credentials_checking
                        }
                    ),
                    onClick = {
                        if (!working) {
                            tokenError = null
                            tokenRevisionReady = false
                            if (server.authorizationType == McpAuthorizationType.STDIO_ENV) {
                                val names = runCatching { EtaStdioPresets.read(context)[server.id.removePrefix("eta-mcp-")]?.environmentNames }.getOrNull()
                                protectedInput = names.orEmpty().joinToString("\n") { "$it=" }
                            }
                            val matched = EtaMcpWorkshopPresets.byId[server.id.removePrefix("eta-mcp-")]
                                ?.takeIf { it.matchesEndpoint(server) }
                            credentialName = matched?.credentialNames?.singleOrNull().orEmpty()
                            if (server.authorizationType == McpAuthorizationType.HEADERS) {
                                protectedInput = matched?.credentialNames.orEmpty().joinToString("\n") { name ->
                                    when {
                                        server.id == "eta-mcp-tencent_websearch" && name.equals("source", true) -> "$name: tx_cloud_user"
                                        server.id in setOf("eta-mcp-juhe", "eta-mcp-wps365") && name.equals("Authorization", true) -> "$name: Bearer "
                                        else -> "$name: "
                                    }
                                }
                            }
                            showToken = true
                        }
                    },
                )
                if (workshop && server.transportType == McpTransportType.HTTP &&
                    server.url.startsWith("https://", ignoreCase = true) && server.launchCommand.isBlank() &&
                    (officialCredentialPage != null || !McpAuthorizationType.isProtected(server.authorizationType))) {
                    ArrowPreference(title = if (officialCredentialPage != null) "腾讯会议授权" else "浏览器授权", summary = when (credentialStatus) {
                        McpCredentialStatus.AVAILABLE -> when {
                            officialCredentialPage != null -> "凭据已保存"
                            server.authorizationType == McpAuthorizationType.OAUTH -> "已授权 · 可重新授权"
                            else -> null
                        }
                        McpCredentialStatus.UNAVAILABLE -> "授权不可用"
                        else -> null
                    }, onClick = {
                        if (!working) {
                            autoLaunchOAuth = officialCredentialPage != null
                            showOAuth = true
                        }
                    })
                }
                ArrowPreference(
                    title = stringResource(R.string.mcp_browse_resources),
                    summary = stringResource(R.string.mcp_catalog_not_loaded),
                    onClick = onOpenCatalog,
                )
                DetailListRow(
                    title = if (workshop) "检测连接" else "连接诊断",
                    subtitle = buildString {
                        append(if (server.transportType == McpTransportType.STDIO) "STDIO" else "HTTP")
                        append(" · ").append(server.lastProtocolVersion ?: "尚未握手")
                        server.lastError?.takeIf(String::isNotBlank)?.let { append(" · ").append(it.take(120)) }
                    },
                    value = when {
                        !workshop && !server.enabled -> "已停用"
                        server.lastError != null -> "需处理"
                        server.lastHealthyAt != null -> if (workshop) "上次检测正常" else "正常"
                        else -> "未检测"
                    },
                    icon = Icons.Rounded.Hub,
                    onClick = {
                        if (!working) scope.launch {
                            working = true
                            try {
                                val checked = withContext(Dispatchers.IO) { McpServerManager.refresh(serverId) }
                                if (workshop) Toast.makeText(context,
                                    resources.getString(R.string.mcp_refreshed, checked.tools.size), Toast.LENGTH_SHORT).show()
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (failure: Exception) {
                                Toast.makeText(context, failure.message ?: resources.getString(R.string.mcp_refresh_failed), Toast.LENGTH_SHORT).show()
                            } finally { working = false }
                        }
                    },
                )
            }
        }
        if (selectedTab == 1) {
            val ambiguousNames = server.tools.groupingBy { it.name }.eachCount().filterValues { it > 1 }.keys
            item(key = "tools_heading") { SmallTitle(stringResource(R.string.mcp_tools_count, server.tools.size)) }
            if (server.tools.isEmpty()) {
                item(key = "tools_empty") { Card(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                    ListEmptyState(
                        title = stringResource(R.string.mcp_no_tools),
                        summary = stringResource(R.string.mcp_refresh_tools_hint),
                        icon = Icons.Rounded.Refresh,
                    )
                } }
            } else {
                server.tools.forEachIndexed { index, tool ->
                    item(key = "tool:${tool.name}:$index") { Card(Modifier.padding(horizontal = 16.dp, vertical = 3.dp)) {
                        Column {
                        val checked = tool.name in server.enabledToolNames
                        val ambiguous = tool.name in ambiguousNames
                        ArrowPreference(
                            title = stringResource(R.string.mcp_debug_tool),
                            summary = tool.name,
                            enabled = checked && !working && !ambiguous,
                            onClick = { debugTool = tool; debugArgs = "{}"; debugResult = null; debugFailed = false },
                        )
                        SwitchPreference(
                            title = tool.title.ifBlank { tool.name },
                            summary = if (ambiguous) "服务返回同名工具，请修正服务后刷新" else toolSummary(tool),
                            checked = checked,
                            onCheckedChange = { enabled ->
                                if (enabled && ambiguous) {
                                    Toast.makeText(context, "服务返回同名工具，请修正服务后刷新", Toast.LENGTH_LONG).show()
                                } else if (enabled && tool.readOnlyHint != true) {
                                    pendingRiskyTool = tool
                                } else {
                                    changeSetting("settings.mcp_tool", org.json.JSONObject().put("serverId", serverId)
                                        .put("toolName", tool.name).put("enabled", enabled))
                                }
                            },
                        )
                        }
                    } }
                }
            }
        }
        if (selectedTab == 0) item(key = "delete") {
            Card(
                modifier = Modifier
                    .padding(horizontal = 16.dp)
                    .padding(top = 4.dp, bottom = 12.dp),
            ) {
                BasicComponent(
                    title = stringResource(R.string.mcp_delete_server),
                    titleColor = BasicComponentDefaults.titleColor(color = MiuixTheme.colorScheme.error),
                    summary = stringResource(R.string.mcp_delete_server_summary),
                    onClick = { showDelete = true },
                )
            }
        }
    }

    pendingRiskyTool?.let { tool ->
        WindowDialog(
            show = true,
            title = stringResource(R.string.mcp_enable_risky_tool),
            summary = stringResource(R.string.mcp_enable_risky_tool_summary, tool.name, server?.name.orEmpty()),
            onDismissRequest = { pendingRiskyTool = null },
        ) {
            MiuixDialogActions(
                confirmText = stringResource(R.string.mcp_enable_tool),
                destructive = true,
                onCancel = { pendingRiskyTool = null },
                onConfirm = {
                    changeSetting("settings.mcp_tool", org.json.JSONObject().put("serverId", serverId)
                        .put("toolName", tool.name).put("enabled", true))
                    pendingRiskyTool = null
                },
            )
        }
    }

    debugTool?.let { tool ->
        WindowDialog(
            show = true,
            title = stringResource(R.string.mcp_debug_tool),
            summary = tool.name,
            onDismissRequest = { if (!debugWorking) debugTool = null },
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    NexoIconTile(Icons.Rounded.Science, tone = NexoIconTone.TOOL)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text("调用参数", style = MiuixTheme.textStyles.body2, fontWeight = FontWeight.Medium)
                        Text("JSON", style = MiuixTheme.textStyles.footnote1, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                    }
                    if (debugWorking) InfiniteProgressIndicator(size = 18.dp)
                }
                TextField(
                    value = debugArgs,
                    onValueChange = { debugArgs = it.take(64_000) },
                    label = stringResource(R.string.mcp_debug_arguments),
                    enabled = !debugWorking,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 120.dp),
                )
                debugResult?.let { result ->
                    Card(Modifier.fillMaxWidth()) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = 220.dp)
                                .verticalScroll(rememberScrollState())
                                .padding(13.dp),
                            verticalArrangement = Arrangement.spacedBy(9.dp),
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                                Icon(
                                    if (debugFailed) Icons.Rounded.ErrorOutline else Icons.Rounded.CheckCircle,
                                    contentDescription = null,
                                    modifier = Modifier.size(17.dp),
                                    tint = if (debugFailed) MiuixTheme.colorScheme.error else NexoIconTone.SYSTEM.accent,
                                )
                                Text(
                                    if (debugFailed) "调用失败" else "调用结果",
                                    style = MiuixTheme.textStyles.footnote1,
                                    fontWeight = FontWeight.Medium,
                                    color = if (debugFailed) MiuixTheme.colorScheme.error else MiuixTheme.colorScheme.onSurface,
                                )
                            }
                            Text(
                                result,
                                style = MiuixTheme.textStyles.footnote1,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            )
                        }
                    }
                }
                MiuixDialogActions(
                    confirmText = stringResource(if (debugWorking) R.string.mcp_debug_running else R.string.mcp_debug_call),
                    confirmEnabled = !debugWorking,
                    onCancel = { if (!debugWorking) debugTool = null },
                    onConfirm = {
                        val current = debugTool ?: return@MiuixDialogActions
                        val parsed = runCatching { JSONObject(debugArgs) }.getOrElse {
                            debugResult = resources.getString(R.string.mcp_debug_invalid_json)
                            debugFailed = true
                            return@MiuixDialogActions
                        }
                        scope.launch {
                            debugWorking = true
                            try {
                                val result = runCatchingPreservingCancellation {
                                    withContext(Dispatchers.IO) { McpServerManager.callTool(serverId, current.name, parsed) }
                                }
                                debugFailed = result.isFailure
                                debugResult = result.fold(
                                    onSuccess = { it.toString(2).take(8_000) },
                                    onFailure = { it.message ?: resources.getString(R.string.mcp_debug_failed) },
                                )
                            } finally { debugWorking = false }
                        }
                    },
                )
            }
        }
    }

    if (showOAuth && server != null) McpOAuthSetupDialog(
        server = server,
        automatic = knownBrowserPreset || autoLaunchOAuth,
        launchOnOpen = autoLaunchOAuth,
        onAutomaticLaunch = { autoLaunchOAuth = false },
        onEnterPersonalToken = {
            showOAuth = false
            autoLaunchOAuth = false
            tokenError = null
            tokenRevisionReady = false
            personalTokenTarget = server
            showToken = true
        },
        onDismiss = {
            showOAuth = false
            autoLaunchOAuth = false
            refreshServersKey++
        },
    )
    LaunchedEffect(showToken, serverId) {
        if (showToken) {
            tokenRevisionReady = false
            try {
                tokenRevision = withContext(Dispatchers.IO) { McpServerRepository.credentialRevision(serverId) }
                tokenRevisionReady = true
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                tokenError = "无法读取凭据状态，请重新打开"
            }
        }
    }
    val personalTokenEdit = personalTokenTarget
    val credentialMode = if (personalTokenEdit != null) McpAuthorizationType.BEARER else server?.authorizationType
    fun closeCredentials() {
        showToken = false; token = ""; credentialName = ""; protectedInput = ""; tokenError = null
        personalTokenTarget = null
    }
    WindowDialog(
        show = showToken,
        title = if (personalTokenEdit != null) "腾讯会议 MCP Token" else when (credentialMode) {
            McpAuthorizationType.STDIO_ENV -> "配置环境变量"
            McpAuthorizationType.HEADERS -> "配置专用请求头"
            McpAuthorizationType.URL_KEY -> "配置 URL Key"
            else -> stringResource(R.string.mcp_update_token)
        },
        summary = when {
            personalTokenEdit?.authorizationType == McpAuthorizationType.HEADERS -> "填写官网 MCP Token；留空保存可移除本地令牌。"
            personalTokenEdit != null -> "仅填写官网 MCP Token，不要粘贴安装指令。"
            McpAuthorizationType.isBoundCredential(credentialMode.orEmpty()) -> "凭据只保存到本机，不随配置导出。"
            else -> stringResource(R.string.mcp_update_token_summary)
        },
        onDismissRequest = { if (!working) closeCredentials() },
    ) {
        Column(Modifier.fillMaxWidth().heightIn(max = 520.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()
                .weight(1f, fill = false).verticalScroll(rememberScrollState())) {
                if (credentialMode == McpAuthorizationType.URL_KEY) TextField(
                    value = credentialName, onValueChange = { credentialName = it.take(100) }, label = "参数名称",
                    enabled = !working, singleLine = true, modifier = Modifier.fillMaxWidth(),
                )
                if (credentialMode in setOf(McpAuthorizationType.HEADERS, McpAuthorizationType.STDIO_ENV)) TextField(
                    value = protectedInput, onValueChange = { protectedInput = it.take(16_384) },
                    label = if (credentialMode == McpAuthorizationType.STDIO_ENV) "每行一个：变量名=值" else "每行一个：请求头名称: 值", enabled = !working, minLines = 3, maxLines = 8,
                    visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth(),
                ) else TextField(
                    value = token, onValueChange = { token = it.take(8192) },
                    label = when {
                        personalTokenEdit != null -> "MCP Token"
                        credentialMode == McpAuthorizationType.URL_KEY -> "API Key"
                        else -> stringResource(R.string.mcp_bearer_token)
                    },
                    singleLine = true, enabled = !working, visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password), modifier = Modifier.fillMaxWidth(),
                )
                tokenError?.let { Text(it, style = MiuixTheme.textStyles.body2, color = MiuixTheme.colorScheme.error) }
            }
            MiuixDialogActions(
                modifier = Modifier.padding(top = 16.dp), confirmText = stringResource(if (working) R.string.page_saving_d70d42 else R.string.action_save),
                cancelEnabled = !working, confirmEnabled = !working && tokenRevisionReady &&
                    (personalTokenEdit == null || personalTokenEdit.authorizationType == McpAuthorizationType.HEADERS || token.isNotBlank()),
                onCancel = { if (!working) closeCredentials() }, onConfirm = {
                    (personalTokenEdit ?: server)?.let { current ->
                        val protectedMode = personalTokenEdit == null && McpAuthorizationType.isBoundCredential(current.authorizationType)
                        val entered = token
                        val protectedValue = try {
                            when (current.authorizationType) {
                                McpAuthorizationType.URL_KEY -> if (entered.isBlank()) null else McpCredential.UrlKey(credentialName.trim(), entered.trim())
                                McpAuthorizationType.STDIO_ENV -> if (protectedInput.isBlank()) null else {
                                    val values = linkedMapOf<String, String>()
                                    protectedInput.lineSequence().filter(String::isNotBlank).forEach { line ->
                                        val equals = line.indexOf('=')
                                        require(equals > 0)
                                        val name = line.substring(0, equals).trim()
                                        require(name !in values)
                                        values[name] = line.substring(equals + 1)
                                    }
                                    McpCredential.StdioEnvironment(values.filterValues(String::isNotEmpty))
                                }
                                McpAuthorizationType.HEADERS -> if (protectedInput.isBlank()) null else {
                                    val headers = linkedMapOf<String, String>()
                                    protectedInput.lineSequence().filter(String::isNotBlank).forEach { line ->
                                        val colon = line.indexOf(':')
                                        require(colon > 0)
                                        val name = line.substring(0, colon).trim()
                                        require(headers.keys.none { it.equals(name, ignoreCase = true) })
                                        headers[name] = line.substring(colon + 1).trim()
                                    }
                                    McpCredential.Headers(headers)
                                }
                                else -> null
                            }
                        } catch (_: IllegalArgumentException) {
                            tokenError = "格式无效或有重复，请检查后重试"
                            return@MiuixDialogActions
                        }
                        scope.launch {
                            working = true; tokenError = null
                            try {
                                withContext(Dispatchers.IO) {
                                    if (personalTokenEdit != null) McpConnectorAuthorization.savePersonalToken(current, entered, tokenRevision)
                                    else if (protectedMode) McpServerRepository.updateWithCredential(current, current, protectedValue, tokenRevision)
                                    else McpServerRepository.update(current, current.copy(authorizationType =
                                        if (entered.isBlank()) McpAuthorizationType.NONE else McpAuthorizationType.BEARER),
                                        bearerToken = entered, expectedCredentialRevision = tokenRevision)
                                }
                                closeCredentials()
                                if (personalTokenEdit != null) refreshServersKey++
                            } catch (failure: CancellationException) { throw failure }
                            catch (_: Exception) { tokenError = "凭据未保存，请检查输入或重新打开后重试" }
                            finally { working = false }
                        }
                    }
                },
            )
        }
    }


    WindowDialog(
        show = showDelete,
        title = stringResource(R.string.mcp_delete_server),
        summary = stringResource(R.string.mcp_delete_confirm, server?.name.orEmpty()),
        onDismissRequest = { showDelete = false },
    ) {
        MiuixDialogActions(
            confirmText = stringResource(R.string.ui_delete_3755f5),
            destructive = true,
            onCancel = { showDelete = false },
            onConfirm = {
                scope.launch {
                    try {
                        withContext(Dispatchers.IO) { McpServerLifecycleService().delete(serverId) }
                        onBack()
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (failure: Exception) {
                        showDelete = false
                        Toast.makeText(context, failure.message ?: "MCP 服务删除失败", Toast.LENGTH_LONG).show()
                    }
                }
            },
        )
    }
}

@Composable
private fun toolSummary(tool: McpToolDefinition): String = when {
    tool.readOnlyHint == true -> tool.description.ifBlank { stringResource(R.string.mcp_read_only_tool) }
    else -> tool.description.ifBlank { stringResource(R.string.mcp_may_modify_data) }
}

private suspend inline fun <T> runCatchingPreservingCancellation(block: suspend () -> T): Result<T> = try {
    Result.success(block())
} catch (cancelled: CancellationException) {
    throw cancelled
} catch (failure: Throwable) {
    Result.failure(failure)
}


private fun mcpExecutionLabel(target: String, backend: String): String =
    if (target == "android") "Android" else "${if (target == "debian") "Debian" else "Alpine"} · ${if (backend == "proot") "PRoot" else "Root"}"

@Composable
private fun McpExecutionBindingPicker(target: String, backend: String, enabled: Boolean, onTarget: (String) -> Unit, onBackend: (String) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("运行位置", style = MiuixTheme.textStyles.body2)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("android" to "Android", "debian" to "Debian", "alpine" to "Alpine").forEach { (value, label) ->
                TextButton(text = if (target == value) "✓ $label" else label, enabled = enabled, onClick = { onTarget(value) })
            }
        }
        if (target != "android") {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(text = if (backend == "chroot") "✓ Root" else "Root", enabled = enabled, onClick = { onBackend("chroot") })
                TextButton(text = if (backend == "proot") "✓ PRoot" else "PRoot", enabled = enabled, onClick = { onBackend("proot") })
            }
            Text("使用所选 Linux 实例，工作目录填写实例内绝对路径。未安装或不可运行时会报错。", style = MiuixTheme.textStyles.footnote2)
        }
    }
}
