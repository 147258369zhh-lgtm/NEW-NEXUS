package io.github.mangi.nexo.ui.screens.mcp

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.Search
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.mangi.nexo.R
import io.github.mangi.nexo.data.model.McpServerSetting
import io.github.mangi.nexo.data.model.McpTransportType
import io.github.mangi.nexo.data.model.McpAuthorizationType
import io.github.mangi.nexo.data.repository.McpCredentialStatus
import io.github.mangi.nexo.data.repository.McpServerRepository
import io.github.mangi.nexo.agent.mcp.McpConnectorAuthorization
import io.github.mangi.nexo.ui.components.ListEmptyState
import io.github.mangi.nexo.ui.components.MiuixScaffoldPage
import io.github.mangi.nexo.ui.components.NexoChoiceChip
import io.github.mangi.nexo.ui.components.NexoIconButton
import io.github.mangi.nexo.ui.components.NexoIconTile
import io.github.mangi.nexo.ui.components.NexoIconTone
import io.github.mangi.nexo.ui.components.NexoInteractiveRow
import io.github.mangi.nexo.ui.components.NexoSettingsCard
import io.github.mangi.nexo.ui.components.NexoSettingsSmallTitle
import io.github.mangi.nexo.ui.components.NexoStatusPill
import io.github.mangi.nexo.ui.components.NexoStatusTone
import io.github.mangi.nexo.ui.components.NexoTextButton
import io.github.mangi.nexo.ui.components.NexoTextField
import io.github.mangi.nexo.ui.components.NexoWindowListPopup
import io.github.mangi.nexo.ui.components.nexoGlassDropdownColors
import io.github.mangi.nexo.ui.components.nexoRippleIndication
import io.github.mangi.nexo.ui.components.rememberNexoInteractionSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.DropdownImpl
import top.yukonga.miuix.kmp.basic.DropdownItem
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.InfiniteProgressIndicator
import top.yukonga.miuix.kmp.basic.ListPopupColumn
import top.yukonga.miuix.kmp.basic.PopupPositionProvider
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

private data class CatalogDirectory(val entries: List<EtaConnectorCatalogEntry>, val fallback: Boolean = false) {
    val remoteDrafts = entries.mapNotNull { entry -> entry.toRemotePreset()?.let { entry.id to it } }.toMap()
}

@Composable
internal fun McpWorkshopPresetCatalog(
    serversLoad: McpServersLoadState,
    addingPreset: String?,
    transferRunning: Boolean,
    onBack: () -> Unit,
    onPreset: (McpWorkshopPreset) -> Unit,
    onManual: (EtaConnectorCatalogEntry?) -> Unit,
    onLocalSetup: (EtaConnectorCatalogEntry) -> Unit,
    onNonMcpPreset: (String) -> Unit,
    onImport: () -> Unit,
    onExport: () -> Unit,
    onRetry: () -> Unit,
) {
    val context = LocalContext.current.applicationContext
    val directory by produceState<CatalogDirectory?>(null, context) {
        value = withContext(Dispatchers.IO) {
            try {
                CatalogDirectory(EtaConnectorCatalog.read(context))
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                CatalogDirectory(EtaConnectorCatalog.fallback(), fallback = true)
            }
        }
    }
    var query by rememberSaveable { mutableStateOf("") }
    var category by rememberSaveable { mutableStateOf<EtaConnectorCategory?>(null) }
    var remoteOnly by rememberSaveable { mutableStateOf(false) }
    var domesticOnly by rememberSaveable { mutableStateOf(false) }
    val result = remember(directory, query, category, remoteOnly, domesticOnly) {
        directory?.let { EtaConnectorCatalog.browse(it.entries, query, category, it.remoteDrafts, remoteOnly, domesticOnly) }.orEmpty()
    }
    val groups = remember(result) { result.groupBy { it.category } }
    val categoryOptions = remember(directory) {
        val present = directory?.entries?.mapTo(mutableSetOf()) { it.category }.orEmpty()
        EtaConnectorCategory.entries.filter { it in present }
    }
    val servers = (serversLoad as? McpServersLoadState.Loaded)?.servers.orEmpty()
    val busy = addingPreset != null || transferRunning
    MiuixScaffoldPage(
        title = "添加连接",
        onBack = onBack,
        compactTitle = true,
        actions = {
            McpAddOptionsMenu(
                enabled = !busy,
                canExport = servers.isNotEmpty(),
                onManual = { onManual(null) },
                onImport = onImport,
                onExport = onExport,
            )
        },
    ) {
        item(key = "preset-search") {
            NexoTextField(
                value = query,
                onValueChange = { query = it.take(120) },
                label = "搜索服务",
                useLabelAsPlaceholder = true,
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, modifier = Modifier.size(20.dp)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            )
        }
        if (directory != null) {
            item(key = "preset-categories") {
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 3.dp),
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                ) {
                    NexoChoiceChip("全部", category == null, { category = null })
                    categoryOptions.forEach { option ->
                        NexoChoiceChip(option.label, category == option, { category = option })
                    }
                }
            }
            item(key = "preset-filter") {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("${result.size} 项", style = MiuixTheme.textStyles.body2,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                    Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                        NexoChoiceChip("国内服务", domesticOnly, { domesticOnly = !domesticOnly })
                        NexoChoiceChip("有远程预设", remoteOnly, { remoteOnly = !remoteOnly })
                    }
                }
            }
        }
        when (serversLoad) {
            McpServersLoadState.Loading -> item(key = "loading") {
                Text(stringResource(R.string.mcp_servers_loading), modifier = Modifier.padding(16.dp))
            }
            McpServersLoadState.Failed -> item(key = "error") {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(stringResource(R.string.mcp_servers_load_failed), Modifier.weight(1f), color = MiuixTheme.colorScheme.error)
                    NexoTextButton(text = stringResource(R.string.action_retry), enabled = !busy, onClick = onRetry)
                }
            }
            is McpServersLoadState.Loaded -> Unit
        }
        if (transferRunning || directory == null) item(key = "catalog-progress") {
            Row(
                Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                InfiniteProgressIndicator(size = 18.dp)
                Text(if (transferRunning) "正在处理 MCP 配置…" else "正在读取连接目录…", style = MiuixTheme.textStyles.body2)
            }
        }
        if (directory?.fallback == true) item(key = "catalog-fallback") {
            Text("完整目录无法读取，已显示内置预设", Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                style = MiuixTheme.textStyles.body2)
        }
        if (directory != null && groups.isEmpty()) item(key = "empty-presets") {
            NexoSettingsCard(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
                ListEmptyState(title = "没有匹配的服务", icon = Icons.Rounded.Search)
            }
        }
        categoryOptions.forEach { group ->
            val entries = groups[group].orEmpty()
            if (entries.isEmpty()) return@forEach
            item(key = "preset-group:${group.name}") { NexoSettingsSmallTitle(group.label) }
            items(entries, key = { "preset:${it.id}" }) { entry ->
                val preset = directory?.remoteDrafts?.get(entry.id)
                val installed = remember(entry.id, entry.auth, preset, servers) {
                    if (entry.auth == EtaConnectorAuth.COMMAND) {
                        servers.firstOrNull { it.id == "eta-mcp-${entry.id}" && it.transportType == McpTransportType.STDIO }
                    } else preset?.installedIn(servers)
                }
                val status = when {
                    entry.isNonMcp -> "连接中心" to NexoStatusTone.Neutral
                    preset != null -> preset.auth.label to if (preset.auth == McpPresetAuth.PUBLIC) NexoStatusTone.Neutral else NexoStatusTone.Warning
                    entry.auth == EtaConnectorAuth.COMMAND -> "本地配置" to NexoStatusTone.Neutral
                    else -> "手动配置" to NexoStatusTone.Neutral
                }
                McpWorkshopRow(
                    title = entry.name,
                    summary = entry.summary,
                    status = status,
                    installed = installed != null,
                    leading = { EtaCatalogGlyph(entry) },
                    enabled = !busy && (preset == null || serversLoad is McpServersLoadState.Loaded),
                    working = addingPreset == entry.id,
                    onClick = {
                        when {
                            entry.isNonMcp -> onNonMcpPreset(entry.id)
                            entry.auth == EtaConnectorAuth.COMMAND -> onLocalSetup(entry)
                            preset != null -> onPreset(preset)
                            else -> onManual(entry.takeUnless { it.auth == EtaConnectorAuth.CUSTOM })
                        }
                    },
                )
            }
        }
    }
}

@Composable
private fun EtaCatalogGlyph(entry: EtaConnectorCatalogEntry) {
    val tint = remember(entry.tint) { Color(0xFF000000L or entry.tint.drop(1).toLong(16)) }
    val foreground = if (tint.luminance() > 0.179f) Color.Black else Color.White
    Box(
        modifier = Modifier.size(40.dp).background(tint, RoundedCornerShape(11.dp)),
        contentAlignment = Alignment.Center,
    ) {
        Text(entry.mark, color = foreground, fontWeight = FontWeight.SemiBold, maxLines = 1,
            fontSize = if (entry.mark.length > 2) 11.sp else 16.sp)
    }
}

@Composable
private fun McpAddOptionsMenu(
    enabled: Boolean,
    canExport: Boolean,
    onManual: () -> Unit,
    onImport: () -> Unit,
    onExport: () -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    val entries = listOf(
        DropdownItem(text = "手动添加", onClick = onManual),
        DropdownItem(text = "导入配置", onClick = onImport),
        DropdownItem(text = "导出配置", enabled = canExport, onClick = onExport),
    )
    Box(Modifier.padding(end = 6.dp)) {
        NexoIconButton(onClick = { expanded = true }, enabled = enabled, holdDownState = expanded,
            minWidth = 44.dp, minHeight = 44.dp) {
            Icon(Icons.Rounded.MoreHoriz, "手动添加与配置迁移", modifier = Modifier.size(22.dp))
        }
        val dropdownColors = nexoGlassDropdownColors()
        NexoWindowListPopup(
            show = expanded,
            alignment = PopupPositionProvider.Align.End,
            enableWindowDim = false,
            onDismissRequest = { expanded = false },
        ) {
            ListPopupColumn {
                entries.forEachIndexed { index, entry ->
                    DropdownImpl(
                        item = entry,
                        optionSize = entries.size,
                        isSelected = false,
                        index = index,
                        dropdownColors = dropdownColors,
                        enabled = enabled && entry.enabled,
                        onSelectedIndexChange = {
                            expanded = false
                            entry.onClick?.invoke()
                        },
                    )
                }
            }
        }
    }
}

@Composable
internal fun McpWorkshopServerRow(server: McpServerSetting, entry: EtaConnectorCatalogEntry?, onClick: () -> Unit) {
    val preset = remember(server) { EtaMcpWorkshopPresets.all.firstOrNull { it.matchesEndpoint(server) } }
    val requiresCredential = server.transportType == McpTransportType.HTTP &&
        (server.authorizationType != McpAuthorizationType.NONE || McpConnectorAuthorization.officialCredentialPage(server) != null)
    val credential by produceState<McpCredentialStatus?>(null, server, requiresCredential) {
        value = if (!requiresCredential || !server.enabled) null else withContext(Dispatchers.IO) {
            runCatching { McpServerRepository.credentialStatus(server.id) }.getOrDefault(McpCredentialStatus.UNAVAILABLE)
        }
    }
    val status = when {
        !server.enabled -> "未启用" to NexoStatusTone.Neutral
        requiresCredential && credential == McpCredentialStatus.MISSING -> "待授权" to NexoStatusTone.Warning
        credential == McpCredentialStatus.UNAVAILABLE -> "凭据不可用" to NexoStatusTone.Danger
        !server.lastError.isNullOrBlank() -> "需处理" to NexoStatusTone.Danger
        server.lastHealthyAt != null && server.tools.isEmpty() -> "无工具" to NexoStatusTone.Neutral
        server.lastHealthyAt != null && server.activeTools.isEmpty() -> "未启用工具" to NexoStatusTone.Neutral
        server.lastHealthyAt != null -> "上次检测正常" to NexoStatusTone.Positive
        else -> "待检测" to NexoStatusTone.Warning
    }
    val transport = if (server.transportType == McpTransportType.STDIO) "STDIO" else "HTTP"
    McpWorkshopRow(
        title = server.name,
        summary = "$transport · 已启用 ${server.activeTools.size} / ${server.tools.size} 个工具",
        status = status,
        trailingStatus = true,
        leading = {
            if (entry != null) EtaCatalogGlyph(entry)
            else NexoIconTile(preset?.group?.icon ?: Icons.Rounded.Hub, tone = preset?.group?.tone ?: NexoIconTone.TOOL,
                size = 40.dp, glyphSize = 21.dp)
        },
        onClick = onClick,
    )
}

@Composable
private fun McpWorkshopRow(
    title: String,
    summary: String,
    status: Pair<String, NexoStatusTone>,
    leading: @Composable () -> Unit,
    installed: Boolean = false,
    enabled: Boolean = true,
    working: Boolean = false,
    trailingStatus: Boolean = false,
    onClick: () -> Unit,
) {
    NexoSettingsCard(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
        insideMargin = PaddingValues(0.dp),
    ) {
        val interaction = rememberNexoInteractionSource()
        NexoInteractiveRow(
            interactionSource = interaction,
            enabled = enabled,
            modifier = Modifier.fillMaxWidth()
                .clickable(interactionSource = interaction, indication = nexoRippleIndication(), enabled = enabled, onClick = onClick)
                .padding(horizontal = 14.dp, vertical = 11.dp),
        ) {
            leading()
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(title, style = MiuixTheme.textStyles.body1, fontWeight = FontWeight.SemiBold,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(summary, style = MiuixTheme.textStyles.footnote1, color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (installed) NexoStatusPill(text = "已添加", tone = NexoStatusTone.Neutral)
                    if (!trailingStatus) NexoStatusPill(text = status.first, tone = status.second)
                }
            }
            if (trailingStatus) NexoStatusPill(text = status.first, tone = status.second)
            if (working) InfiniteProgressIndicator(size = 18.dp)
            else Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null, modifier = Modifier.size(19.dp),
                tint = MiuixTheme.colorScheme.onSurfaceVariantActions)
        }
    }
}

private val McpPresetGroup.icon: ImageVector get() = when (this) {
    McpPresetGroup.OFFICE -> Icons.Rounded.Description
    McpPresetGroup.SEARCH -> Icons.Rounded.Search
    McpPresetGroup.DEVELOPER -> Icons.Rounded.Code
    McpPresetGroup.DATA -> Icons.Rounded.BarChart
}

private val McpPresetGroup.tone: NexoIconTone get() = when (this) {
    McpPresetGroup.OFFICE -> NexoIconTone.SYSTEM
    McpPresetGroup.SEARCH -> NexoIconTone.MODEL
    McpPresetGroup.DEVELOPER -> NexoIconTone.AUTOMATION
    McpPresetGroup.DATA -> NexoIconTone.TOOL
}
