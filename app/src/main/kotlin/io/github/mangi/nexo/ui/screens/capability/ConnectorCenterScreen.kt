package io.github.mangi.nexo.ui.screens.capability

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Android
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.Mail
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.MonitorHeart
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material.icons.rounded.Webhook
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import io.github.mangi.nexo.R
import io.github.mangi.nexo.agent.connector.ConnectorConfigStore
import io.github.mangi.nexo.agent.connector.ConnectorHealth
import io.github.mangi.nexo.agent.connector.ConnectorRegistry
import io.github.mangi.nexo.agent.connector.ConnectorSettingsService
import io.github.mangi.nexo.agent.connector.EtaMailDirectory
import io.github.mangi.nexo.agent.connector.SavedConnectorConfig
import io.github.mangi.nexo.agent.connector.createSavedConnector
import io.github.mangi.nexo.ui.components.DetailListRow
import io.github.mangi.nexo.ui.components.DialogChoicePreference
import io.github.mangi.nexo.ui.components.MiuixDialogActions
import io.github.mangi.nexo.ui.components.MiuixScaffoldPage
import io.github.mangi.nexo.ui.components.NexoIconTone
import io.github.mangi.nexo.ui.components.NexoSettingsGroup
import io.github.mangi.nexo.ui.components.NexoSettingsTabs
import io.github.mangi.nexo.ui.navigation.EntryBackHandler
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme
import java.net.URI
import io.github.mangi.nexo.ui.components.NexoIconButton as IconButton
import io.github.mangi.nexo.ui.components.NexoSettingsSmallTitle as SmallTitle
import io.github.mangi.nexo.ui.components.NexoTextButton as TextButton
import io.github.mangi.nexo.ui.components.NexoTextField as TextField
import io.github.mangi.nexo.ui.components.NexoWindowDialog as WindowDialog

private const val CONNECTIONS = 0
private const val ADD_CONNECTION = 1
private const val DIAGNOSTICS = 2
private const val BASE_SERVICES = 3
private val manualProtocols = listOf(
    "websocket", "jsonrpc", "graphql", "sse", "rest", "unix_socket", "intent", "broadcast",
    "mediastore", "sqlite", "shell", "stdio",
)

@Composable
internal fun ConnectorCenterScreen(
    onBack: () -> Unit,
    onOpenA2A: () -> Unit,
    onOpenMcp: () -> Unit,
    onOpenRest: () -> Unit,
    workshopTabs: (@Composable () -> Unit)? = null,
    onOpenDsh: (() -> Unit)? = null,
    onChanged: () -> Unit = {},
    selectedEtaService: String? = null,
    onEtaServiceHandled: () -> Unit = {},
) {
    var service by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(selectedEtaService) {
        if (selectedEtaService != null) {
            service = selectedEtaService
            onEtaServiceHandled()
        }
    }
    EtaMailDirectory.find(service.orEmpty())?.let { preset ->
        EtaMailSetupScreen(preset, onBack = { service = null })
        return
    }
    if (service == "pan115" || service == "pan123") {
        EtaCloudDriveScreen(service == "pan115", onBack = { service = null })
        return
    }

    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    val configStore = remember(context) { ConnectorConfigStore(context) }
    val configuration = remember(context, configStore) { ConnectorSettingsService(context, configStore) }
    val embedded = workshopTabs != null
    var tab by rememberSaveable { mutableIntStateOf(CONNECTIONS) }
    val connectionsList = rememberLazyListState()
    val connectionDetailList = rememberLazyListState()
    val addList = rememberLazyListState()
    val diagnosticsList = rememberLazyListState()
    var saved by remember { mutableStateOf<List<SavedConnectorConfig>?>(null) }
    var loadFailed by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(true) }
    var reloadKey by remember { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var deleting by remember { mutableStateOf<SavedConnectorConfig?>(null) }
    var selectedId by rememberSaveable { mutableStateOf<String?>(null) }
    val selected = saved?.firstOrNull { it.id == selectedId }
    val otherConnections = saved?.filterNot { embedded && it.protocol == "dsh" }
    var healthByConfig by remember { mutableStateOf<Map<SavedConnectorConfig, ConnectorHealth>>(emptyMap()) }
    var webSocketHealth by remember { mutableStateOf<ConnectorHealth?>(null) }
    var testEndpoint by remember { mutableStateOf("") }
    var configName by remember { mutableStateOf("") }
    var configProtocol by remember { mutableStateOf("websocket") }
    var configEndpoint by remember { mutableStateOf("") }
    var configSocketPath by remember { mutableStateOf("") }
    var configToken by remember { mutableStateOf("") }

    fun showTab(next: Int) {
        tab = next
        message = null
        error = null
    }
    fun back() {
        when {
            selectedId != null -> { selectedId = null; message = null; error = null }
            tab != CONNECTIONS -> showTab(CONNECTIONS)
            else -> onBack()
        }
    }
    EntryBackHandler(enabled = tab != CONNECTIONS || selectedId != null, onBack = ::back)

    LaunchedEffect(configStore, reloadKey) {
        loading = true
        loadFailed = false
        try {
            val configs = withContext(Dispatchers.IO) { configStore.load() }
            saved = configs
            if (selectedId != null && configs.none { it.id == selectedId }) selectedId = null
            val present = configs.toSet()
            healthByConfig = healthByConfig.filterKeys { it in present }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            loadFailed = true
        } finally {
            loading = false
        }
    }

    fun perform(failureMessage: String, action: suspend () -> Unit) {
        if (busy) return
        busy = true
        error = null
        message = null
        scope.launch {
            try {
                action()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                error = failureMessage
            } finally {
                busy = false
            }
        }
    }

    fun checkSaved(connector: SavedConnectorConfig) = perform("未能测试连接，请检查配置和凭据") {
        val health = withContext(Dispatchers.IO) {
            ConnectorRegistry(context).use { registry ->
                createSavedConnector(context, connector, configStore.tokenOrThrow(connector), registry.security())
                    .use { it.probe() }
            }
        }
        healthByConfig = healthByConfig + (connector to health)
    }

    MiuixScaffoldPage(
        title = selected?.name ?: if (!embedded) "连接管理" else when (tab) {
            ADD_CONNECTION -> "添加连接"
            DIAGNOSTICS -> "连接诊断"
            BASE_SERVICES -> "基础服务"
            else -> "连接中心"
        },
        compactTitle = embedded,
        onBack = ::back,
        listState = when (tab) {
            ADD_CONNECTION -> addList
            DIAGNOSTICS -> diagnosticsList
            else -> if (selectedId == null) connectionsList else connectionDetailList
        },
        aboveContent = {
            if (!embedded) NexoSettingsTabs(listOf("我的连接", "添加", "诊断"), tab, ::showTab)
            else if (tab == CONNECTIONS && selectedId == null) workshopTabs?.invoke()
        },
        actions = {
            if (tab == CONNECTIONS && selectedId == null) {
                if (embedded) {
                    IconButton(onClick = { showTab(DIAGNOSTICS) }) {
                        Icon(Icons.Rounded.MonitorHeart, contentDescription = "连接诊断")
                    }
                    IconButton(enabled = !busy, onClick = { showTab(ADD_CONNECTION) }) {
                        Icon(Icons.Rounded.Add, contentDescription = "添加连接")
                    }
                } else IconButton(enabled = !loading && !busy, onClick = { reloadKey++ }) {
                    Icon(Icons.Rounded.Refresh, contentDescription = "刷新连接配置")
                }
            }
        },
    ) {
        if (busy || error != null || message != null) item("connection_feedback") {
            val feedback = error ?: message ?: "正在处理连接…"
            Text(
                text = feedback,
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 10.dp),
                style = MiuixTheme.textStyles.footnote1,
                color = if (error != null) MiuixTheme.colorScheme.error else MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )
        }
        when (tab) {
            CONNECTIONS -> if (embedded && selectedId != null) {
                item("connection_detail") {
                    val connector = selected
                    NexoSettingsGroup {
                        if (connector == null) {
                            DetailListRow(if (loading) "正在读取连接配置" else "连接配置暂不可用",
                                icon = Icons.Rounded.Link, onClick = { reloadKey++ })
                        } else {
                            val health = healthByConfig[connector]
                            val check = connectorCheckLabel(connector.protocol)
                            DetailListRow(protocolLabel(connector.protocol), icon = Icons.Rounded.Link,
                                value = connectionState(connector, health, check), tone = NexoIconTone.DATA)
                            if (check != null) {
                                CapabilityDivider()
                                DetailListRow(check, icon = Icons.Rounded.Refresh,
                                    enabled = !busy && connector.enabled, onClick = { checkSaved(connector) })
                            }
                            CapabilityDivider()
                            DetailListRow("删除连接", icon = Icons.Rounded.DeleteOutline, tone = NexoIconTone.RISK,
                                enabled = !busy && !loadFailed, onClick = { deleting = connector })
                        }
                    }
                }
            } else {
                if (embedded) item("connection_protocols") {
                    SmallTitle("服务与协议")
                    ConnectionOwnerRows(null, onOpenRest, onOpenA2A, adding = false, onOpenDsh = onOpenDsh)
                    NexoSettingsGroup {
                        DetailListRow("邮箱与网盘", icon = Icons.Rounded.Mail, onClick = { showTab(BASE_SERVICES) })
                    }
                }
                item("saved_intro") {
                    SmallTitle("已保存连接")
                    NexoSettingsGroup {
                        if (!embedded) DetailListRow("添加连接", "保存新连接或打开对应服务的设置", Icons.Rounded.Add,
                            onClick = { showTab(ADD_CONNECTION) })
                        when {
                            loading -> DetailListRow("正在读取连接配置", icon = Icons.Rounded.Link)
                            loadFailed -> DetailListRow("连接配置读取失败", "点按重试", Icons.Rounded.WarningAmber,
                                onClick = { reloadKey++ })
                            otherConnections?.isEmpty() == true -> DetailListRow("尚未保存其他连接",
                                if (embedded) null else "MCP、REST API 和 A2A 连接在各自页面管理", Icons.Rounded.Link)
                        }
                    }
                }
                val current = otherConnections.takeUnless { loading || loadFailed }.orEmpty()
                items(current, key = { "saved:${it.id}" }) { connector ->
                    val health = healthByConfig[connector]
                    val check = connectorCheckLabel(connector.protocol)
                    val state = connectionState(connector, health, check)
                    NexoSettingsGroup {
                        DetailListRow(connector.name, "${protocolLabel(connector.protocol)} · $state", Icons.Rounded.Link,
                            tone = if (health?.available == false && connector.enabled) NexoIconTone.RISK else NexoIconTone.DATA,
                            onClick = ({
                                connectionDetailList.requestScrollToItem(0)
                                selectedId = connector.id
                            }).takeIf { embedded })
                        if (!embedded) Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                            if (check != null) {
                                TextButton(text = check, enabled = !busy && connector.enabled, onClick = { checkSaved(connector) })
                            }
                            TextButton(text = "删除", enabled = !busy, onClick = { deleting = connector })
                        }
                    }
                }
                if (!embedded) item("manage_elsewhere") {
                    SmallTitle("在各自页面管理")
                    ConnectionOwnerRows(onOpenMcp, onOpenRest, onOpenA2A, adding = false)
                }
            }
            BASE_SERVICES -> {
                item { SmallTitle("网盘") }
                item {
                    NexoSettingsGroup {
                        DetailListRow("115 云盘", icon = Icons.Rounded.Cloud, onClick = { service = "pan115" })
                        DetailListRow("123 云盘", icon = Icons.Rounded.Cloud, onClick = { service = "pan123" })
                    }
                }
                item { SmallTitle("邮箱") }
                items(EtaMailDirectory.providers, key = { it.id }) { preset ->
                    NexoSettingsGroup {
                        DetailListRow(preset.name, icon = Icons.Rounded.Mail, onClick = { service = preset.id })
                    }
                }
            }
            ADD_CONNECTION -> {
                item("add_elsewhere") {
                    SmallTitle("添加常用服务")
                    ConnectionOwnerRows(onOpenMcp.takeUnless { embedded }, onOpenRest, onOpenA2A, adding = true, onOpenDsh = onOpenDsh)
                }
                item("manual_connection") {
                    SmallTitle("手动添加其他连接")
                    NexoSettingsGroup {
                        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            TextField(value = configName, onValueChange = { configName = it.take(80); error = null },
                                label = "连接名称", singleLine = true, enabled = !busy, modifier = Modifier.fillMaxWidth())
                            DialogChoicePreference(title = "连接协议", value = protocolLabel(configProtocol),
                                options = manualProtocols.map(::protocolLabel), selectedIndex = manualProtocols.indexOf(configProtocol),
                                enabled = !busy, onSelectedIndexChange = {
                                    val next = manualProtocols[it]
                                    if (next != configProtocol) {
                                        configProtocol = next
                                        configEndpoint = ""
                                        configSocketPath = ""
                                        configToken = ""
                                        error = null
                                    }
                                })
                            val network = configProtocol in SavedConnectorConfig.NETWORK_PROTOCOLS
                            if (network) {
                                TextField(value = configEndpoint, onValueChange = { configEndpoint = it.take(4_096); error = null },
                                    label = "连接地址", singleLine = true, enabled = !busy, modifier = Modifier.fillMaxWidth())
                                TextField(value = configToken, onValueChange = { configToken = it.take(8_192) },
                                    label = "Bearer Token（可选）", singleLine = true, enabled = !busy,
                                    visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())
                            }
                            if (configProtocol == "unix_socket") {
                                TextField(value = configSocketPath, onValueChange = { configSocketPath = it.take(4_096); error = null },
                                    label = "Unix Socket 路径", singleLine = true, enabled = !busy, modifier = Modifier.fillMaxWidth())
                            }
                            TextButton(text = "保存连接", modifier = Modifier.fillMaxWidth(), enabled = !busy && !loading &&
                                !loadFailed && saved != null && configName.isNotBlank() &&
                                (!network || configEndpoint.isNotBlank()) && (configProtocol != "unix_socket" || configSocketPath.isNotBlank()),
                                onClick = {
                                    val config = SavedConnectorConfig(id = "", name = configName, protocol = configProtocol,
                                        endpoint = configEndpoint, socketPath = configSocketPath)
                                    val token = configToken.takeIf { network && it.isNotBlank() }
                                    perform("无法保存连接，请核对地址和协议后重试") {
                                        val added = configuration.save(config, token)
                                        saved = saved.orEmpty() + added
                                        configName = ""
                                        configEndpoint = ""
                                        configSocketPath = ""
                                        configToken = ""
                                        showTab(CONNECTIONS)
                                        message = "连接已保存，尚未测试"
                                        reloadKey++
                                        onChanged()
                                    }
                                })
                            if (loadFailed) TextButton(text = "重试读取已保存连接", onClick = { reloadKey++ })
                        }
                    }
                }
            }
            DIAGNOSTICS -> {
                item("diagnostics_scope") {
                    AbilitySectionNote("结果仅代表本次检查：例如 REST 校验地址而不请求接口。检查不验证运行权限，也不会计为调用记录。")
                }
                item("android_test") {
                    SmallTitle("Android 本机")
                    NexoSettingsGroup {
                        DetailListRow("本机能力没有统一的可用性测试", "Intent、广播和媒体访问仍取决于目标应用、系统权限和具体操作。",
                            Icons.Rounded.Android, tone = NexoIconTone.TOOL)
                    }
                }
                item("websocket_test") {
                    SmallTitle("临时 WebSocket 测试")
                    NexoSettingsGroup {
                        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            TextField(value = testEndpoint, onValueChange = {
                                testEndpoint = it.take(4_096)
                                webSocketHealth = null
                                error = null
                            }, label = "WebSocket 地址", singleLine = true, modifier = Modifier.fillMaxWidth())
                            TextButton(text = "测试连接", modifier = Modifier.fillMaxWidth(),
                                enabled = !busy && testEndpoint.isNotBlank(), onClick = {
                                    val endpoint = testEndpoint.trim()
                                    webSocketHealth = null
                                    perform("无法测试，请检查 WebSocket 地址和网络") {
                                        val result = withContext(Dispatchers.IO) {
                                            ConnectorRegistry(context).use { registry ->
                                                URI(endpoint).host?.let(registry.security()::allowHost)
                                                registry.webSocket(endpoint).probe()
                                            }
                                        }
                                        if (testEndpoint.trim() == endpoint) webSocketHealth = result
                                    }
                                })
                        }
                        webSocketHealth?.let { ConnectorProbeResult(it, "WebSocket") }
                    }
                }
            }
        }
    }

    deleting?.let { connector ->
        WindowDialog(show = true, title = "删除连接？", summary = "将删除「${connector.name}」的配置及其保存的凭据。",
            onDismissRequest = { deleting = null }) {
            MiuixDialogActions(
                cancelText = stringResource(R.string.action_cancel),
                confirmText = "删除",
                destructive = true,
                confirmEnabled = !busy,
                onCancel = { deleting = null },
                onConfirm = {
                    deleting = null
                    perform("无法删除连接，请刷新后重试") {
                        configuration.remove(connector)
                        saved = saved.orEmpty().filterNot { it.id == connector.id }
                        healthByConfig = healthByConfig - connector
                        selectedId = null
                        message = "连接已删除"
                        reloadKey++
                        onChanged()
                    }
                },
            )
        }
    }
}

@Composable
private fun ConnectionOwnerRows(onOpenMcp: (() -> Unit)?, onOpenRest: () -> Unit, onOpenA2A: () -> Unit,
    adding: Boolean, onOpenDsh: (() -> Unit)? = null) {
    NexoSettingsGroup {
        if (onOpenMcp != null) DetailListRow(if (adding) "接入 MCP" else "MCP 服务", "工具、资源与提示词", Icons.Rounded.Hub,
            tone = NexoIconTone.TOOL, onClick = onOpenMcp)
        DetailListRow(if (adding) "导入 REST API" else if (onOpenMcp == null) "REST API / OpenAPI" else "REST API",
            subtitle = if (onOpenMcp != null) "OpenAPI 导入、凭据和操作授权" else null,
            icon = Icons.Rounded.Link, tone = NexoIconTone.DATA, onClick = onOpenRest)
        if (onOpenMcp == null) CapabilityDivider()
        DetailListRow(if (adding) "接入 A2A Agent" else "A2A Agent",
            subtitle = if (onOpenMcp != null) "配置协作 Agent 与任务" else null,
            icon = Icons.Rounded.Groups, tone = NexoIconTone.AUTOMATION, onClick = onOpenA2A)
        if (onOpenDsh != null) {
            CapabilityDivider()
            DetailListRow(if (adding) "配置 DSH 主机" else "DSH 主机", icon = Icons.Rounded.Hub,
                tone = NexoIconTone.TOOL, onClick = onOpenDsh)
        }
    }
}

private fun connectionState(connector: SavedConnectorConfig, health: ConnectorHealth?, check: String?) = when {
    !connector.enabled -> "已停用"
    check == null -> "无单独检查"
    health == null -> "本次未检查"
    health.available -> "${check}通过"
    else -> "${check}未通过"
}

@Composable
private fun ConnectorProbeResult(health: ConnectorHealth, label: String) {
    DetailListRow(
        title = "$label${if (health.available) "测试通过" else "测试未通过"}",
        subtitle = if (health.available) "已建立测试连接；未运行工具" else "请核对地址、网络及服务是否允许连接",
        icon = if (health.available) Icons.Rounded.Webhook else Icons.Rounded.WarningAmber,
        tone = if (health.available) NexoIconTone.DATA else NexoIconTone.RISK,
    )
}

private fun connectorCheckLabel(protocol: String): String? = when (protocol) {
    "rest" -> "地址校验"
    "sqlite" -> "数据库文件检查"
    "websocket", "jsonrpc", "graphql", "sse", "unix_socket", "dsh" -> "连接测试"
    // These transports return a constant health result, not an availability check.
    else -> null
}

private fun protocolLabel(protocol: String): String = when (protocol) {
    "dsh" -> "DSH"
    "websocket" -> "WebSocket"
    "jsonrpc" -> "JSON-RPC"
    "graphql" -> "GraphQL"
    "sse" -> "SSE"
    "rest" -> "REST"
    "unix_socket" -> "Unix Socket"
    "intent" -> "Android Intent"
    "broadcast" -> "Android Broadcast"
    "mediastore" -> "MediaStore"
    "sqlite" -> "SQLite"
    "shell" -> "Shell"
    "stdio" -> "STDIO"
    else -> protocol
}
