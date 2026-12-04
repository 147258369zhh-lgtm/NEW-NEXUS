package io.github.mangi.nexo.ui.screens.capability

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import io.github.mangi.nexo.agent.control.NexoSettingsControlPlane
import io.github.mangi.nexo.agent.packages.CapabilityPackage
import io.github.mangi.nexo.agent.packages.CapabilityPackageStore
import io.github.mangi.nexo.agent.packages.PackageApplicationService
import io.github.mangi.nexo.agent.packages.PackageImportPreview
import io.github.mangi.nexo.agent.packages.PackageUiModule
import io.github.mangi.nexo.ui.app.LocalNexoDesignTokens
import io.github.mangi.nexo.ui.components.*
import io.github.mangi.nexo.ui.navigation.EntryBackHandler
import io.github.zhh_lgtm.nexo.application.api.SettingsActorKind
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import top.yukonga.miuix.kmp.basic.*
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** Owns its scaffold; the shared Capability Center tabs belong only to the inventory route. */
@Composable
internal fun CapabilityPluginWorkshop(
    onBack: () -> Unit,
    title: String = "插件工坊",
    initialPackageId: String? = null,
    aboveContent: @Composable () -> Unit = {},
) {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    val store = remember(context) { CapabilityPackageStore(context) }
    val service = remember(context) { PackageApplicationService(context) }
    val listState = rememberLazyListState()
    val revision by CapabilityPackageStore.changes.collectAsState()
    var refresh by remember { mutableIntStateOf(0) }
    var rows by remember { mutableStateOf<List<CapabilityPackage>?>(null) }
    var readError by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var bundled by rememberSaveable { mutableStateOf(false) }
    var selectedId by rememberSaveable(initialPackageId) { mutableStateOf(initialPackageId) }
    var catalog by remember { mutableStateOf<List<Pair<String, String>>?>(null) }
    var catalogError by remember { mutableStateOf(false) }
    var preview by remember { mutableStateOf<PackageImportPreview?>(null) }
    var analysis by remember { mutableStateOf<JSONObject?>(null) }
    var module by remember { mutableStateOf<PackageUiModule?>(null) }
    var exportId by rememberSaveable { mutableStateOf<String?>(null) }
    var exportDigest by rememberSaveable { mutableStateOf<String?>(null) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { refresh++ }

    LaunchedEffect(store, revision, refresh) {
        try {
            rows = withContext(Dispatchers.IO) { store.list() }
            readError = false
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { readError = true }
    }
    LaunchedEffect(store, bundled, refresh) {
        if (!bundled) return@LaunchedEffect
        try {
            catalog = withContext(Dispatchers.IO) { store.builtinCatalog() }
            catalogError = false
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { catalogError = true }
    }
    LaunchedEffect(store) {
        try { awaitCancellation() }
        finally {
            preview?.let { staged ->
                withContext(NonCancellable + Dispatchers.IO) { runCatching { store.cancel(staged) } }
            }
        }
    }

    fun perform(action: suspend () -> Unit) {
        if (busy) return
        busy = true
        error = null
        scope.launch {
            try { action() }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) { error = failure.message?.take(180) ?: "操作未完成" }
            finally { busy = false }
        }
    }
    fun stage(action: () -> PackageImportPreview) = perform {
        var staged: PackageImportPreview? = null
        try {
            preview = withContext(Dispatchers.IO) { action().also { staged = it } }
        } catch (cancelled: CancellationException) {
            staged?.let { withContext(NonCancellable + Dispatchers.IO) { runCatching { store.cancel(it) } } }
            throw cancelled
        }
    }
    fun dismissPreview() {
        val staged = preview ?: return
        perform {
            withContext(NonCancellable + Dispatchers.IO) { store.cancel(staged) }
            preview = null
        }
    }

    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) stage { store.stage(uri) }
    }
    val analyzer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) perform { analysis = withContext(Dispatchers.IO) { service.analyzeSelected(uri) } }
    }
    val exporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        val id = exportId
        val digest = exportDigest
        exportId = null
        exportDigest = null
        if (uri != null && id != null && digest != null) perform {
            withContext(Dispatchers.IO) {
                val current = store.list().singleOrNull { it.id == id && it.digest == digest && it.kind == "workshop" }
                    ?: error("插件版本已变化，请重试导出")
                service.exportReviewed(current, uri)
            }
        }
    }
    val installed = rows.orEmpty()
    val record = installed.firstOrNull { it.id == selectedId }
    module?.let { current ->
        PackageUiScreen(current, onBack = { module = null })
        return
    }
    analysis?.let { report ->
        WorkshopAnalysis(report) { analysis = null }
        return
    }
    if (record != null) {
        key(record.id) {
            PackageDetails(
                record = record,
                busy = busy,
                service = service,
                externalError = error,
                onDismiss = { selectedId = null; error = null; if (initialPackageId != null) onBack() },
                onInspect = { perform { withContext(Dispatchers.IO) { service.inspectReviewed(record) } } },
                onSave = { enabled, tools, memory, timeout, extensions ->
                    perform {
                        withContext(Dispatchers.IO) {
                            val changes = JSONObject().put("package_id", record.id).put("digest", record.digest)
                            if (enabled != record.enabled) changes.put("enabled", enabled)
                            if (tools != record.allowedTools) changes.put("allowed_tools", JSONArray(tools.sorted()))
                            if (memory != record.memoryMb) changes.put("memory_mb", memory)
                            if (timeout != record.timeoutSeconds) changes.put("timeout_seconds", timeout)
                            if (extensions != record.enabledExtensions) changes.put("enabled_extensions", JSONArray(extensions.sorted()))
                            if (changes.length() > 2) NexoSettingsControlPlane.get(context).applyJson(
                                "settings.packages.configure", changes, SettingsActorKind.LOCAL_USER, "package_center",
                            )
                        }
                        rows = withContext(Dispatchers.IO) { store.list() }
                    }
                },
                onDelete = {
                    perform {
                        withContext(Dispatchers.IO) { service.deleteReviewed(record) }
                        selectedId = null
                    }
                },
                onRollback = {
                    perform {
                        withContext(Dispatchers.IO) { service.rollbackReviewed(record) }
                        rows = withContext(Dispatchers.IO) { store.list() }
                    }
                },
                onOpenUi = { module = it },
                onExport = {
                    exportId = record.id
                    exportDigest = record.digest
                    exporter.launch("${record.id}-${record.version}.nexo-plugin.json")
                },
                fullPage = true,
            )
        }
        return
    }
    LaunchedEffect(rows, selectedId) { if (rows != null && selectedId != null) selectedId = null }

    fun back() {
        if (busy) return
        when {
            preview != null -> dismissPreview()
            bundled -> { bundled = false; error = null }
            else -> onBack()
        }
    }
    EntryBackHandler(onBack = ::back)
    val menuEnabled = !busy && preview == null
    if (bundled) {
        MiuixScaffoldPage(title = "随附插件", onBack = ::back, compactTitle = true, staticTopBarBackdrop = true) {
            if (busy) item { WorkshopLoading() }
            if (readError || catalogError) item { WorkshopMessage("无法读取插件目录", "重试") { refresh++ } }
            error?.takeIf { preview == null }?.let { message -> item { WorkshopMessage(message) } }
            items(catalog.orEmpty(), key = { it.first }) { (asset, displayName) ->
                val isInstalled = installed.any { it.source.startsWith("builtin:") &&
                    (it.source.endsWith(":$asset") || asset == "time.js" && it.id == "time") }
                WorkshopCard {
                    DetailListRow(
                        title = displayName,
                        icon = Icons.Rounded.Extension,
                        value = if (isInstalled) "已安装" else "查看安装包",
                        enabled = isInstalled || menuEnabled && rows != null && !readError,
                        tone = NexoIconTone.TOOL,
                        onClick = if (isInstalled) null else ({ stage { store.stageBuiltin(asset) } }),
                    )
                }
            }
            if (!catalogError && !readError && catalog == null && !busy) item { WorkshopLoading() }
            if (catalog?.isEmpty() == true && !catalogError) item { WorkshopMessage("暂无随附插件") }
        }
    } else {
        MiuixScaffoldPage(
            title = title,
            onBack = ::back,
            listState = listState,
            compactTitle = true,
            staticTopBarBackdrop = true,
            aboveContent = aboveContent,
            actions = {
                WorkshopMenu(
                    menuEnabled,
                    onImport = { importer.launch(arrayOf("*/*")) },
                    onAnalyze = { analyzer.launch(arrayOf("*/*")) },
                    onBundled = { bundled = true; error = null },
                    onRefresh = { error = null; refresh++ },
                )
            },
        ) {
            if (busy || rows == null && !readError) item { WorkshopLoading() }
            if (readError) item { WorkshopMessage("无法读取已安装插件", "重试") { refresh++ } }
            item(key = "plugin2_studio_banner") {
                val nav = io.github.mangi.nexo.ui.screens.plugin2.LocalPlugin2Navigator.current
                if (nav != null) {
                    WorkshopCard {
                        DetailListRow(
                            title = "Plugin Studio 2.0",
                            icon = Icons.Rounded.Extension,
                            value = "进入新版中心",
                            tone = NexoIconTone.AUTOMATION,
                            onClick = { nav(io.github.mangi.nexo.ui.navigation.AppRoute.Plugin2Center) },
                        )
                    }
                }
            }
            error?.takeIf { preview == null }?.let { message -> item { WorkshopMessage(message) } }
            if (rows != null) {
                item { NexoSettingsSectionTitle("已安装 · ${installed.size}") }
                if (installed.isEmpty() && !readError) item { WorkshopMessage("暂无已安装插件") }
            }
            items(installed, key = { it.id }) { item ->
                WorkshopPluginRow(item, enabled = menuEnabled && !readError, onClick = { selectedId = item.id; error = null })
            }
        }
    }

    preview?.let { candidate ->
        val unchanged = candidate.previousDigest == candidate.content.digest
        WorkshopImportReview(
            candidate = candidate,
            busy = busy,
            unchanged = unchanged,
            error = error,
            onDismiss = ::dismissPreview,
            onConfirm = {
                if (!unchanged) perform {
                    withContext(Dispatchers.IO) { service.installReviewed(candidate) }
                    preview = null
                    bundled = false
                }
            },
        )
    }
}

private enum class WorkshopOrigin(val label: String, val tone: NexoIconTone) {
    CONVERSATION("对话制作", NexoIconTone.AUTOMATION),
    BUNDLED("随附", NexoIconTone.SYSTEM),
    IMPORTED("导入", NexoIconTone.MODEL),
    LOCAL("本地", NexoIconTone.DATA),
}

private fun CapabilityPackage.workshopOrigin(): WorkshopOrigin = when {
    kind == "workshop" && source == "nexo:workshop" -> WorkshopOrigin.CONVERSATION
    source.startsWith("builtin:") -> WorkshopOrigin.BUNDLED
    source == "nexo:shared-workshop" || source.startsWith("content:") || source.startsWith("file:") -> WorkshopOrigin.IMPORTED
    else -> WorkshopOrigin.LOCAL
}

@Composable
internal fun WorkshopCard(content: @Composable ColumnScope.() -> Unit) {
    NexoSettingsCard(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
        insideMargin = PaddingValues(0.dp),
        content = content,
    )
}

@Composable
private fun WorkshopPluginRow(record: CapabilityPackage, enabled: Boolean, onClick: () -> Unit) {
    val origin = record.workshopOrigin()
    val interaction = rememberNexoInteractionSource()
    val sandbox = record.kind == "sandbox"
    WorkshopCard {
        NexoInteractiveRow(
            interactionSource = interaction,
            enabled = enabled,
            modifier = Modifier.fillMaxWidth()
                .clickable(enabled = enabled, interactionSource = interaction, indication = nexoRippleIndication(), onClick = onClick)
                .padding(horizontal = 16.dp, vertical = 13.dp),
        ) {
            NexoIconTile(
                icon = if (sandbox) Icons.Rounded.Inventory2 else Icons.Rounded.Extension,
                tone = origin.tone,
                size = 34.dp,
                glyphSize = 19.dp,
            )
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    text = record.title,
                    style = MiuixTheme.textStyles.main,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    WorkshopOriginLabel(record)
                    WorkshopMetadata("v${record.version}")
                    if (sandbox) WorkshopMetadata("沙盒包")
                    WorkshopMetadata(if (record.enabled) "已启用" else "已停用", active = record.enabled)
                }
            }
            Icon(
                Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
                tint = MiuixTheme.colorScheme.onSurfaceVariantActions.copy(alpha = 0.65f),
            )
        }
    }
}

@Composable
internal fun WorkshopDetailIdentity(record: CapabilityPackage) {
    val origin = record.workshopOrigin()
    val sandbox = record.kind == "sandbox"
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        NexoIconTile(if (sandbox) Icons.Rounded.Inventory2 else Icons.Rounded.Extension, tone = origin.tone, size = 40.dp, glyphSize = 21.dp)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(record.title, style = MiuixTheme.textStyles.title2, fontWeight = FontWeight.SemiBold)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                WorkshopOriginLabel(record)
                WorkshopMetadata("版本 ${record.version}")
                if (sandbox) WorkshopMetadata("沙盒包")
                WorkshopMetadata(if (record.enabled) "已启用" else "已停用", active = record.enabled)
            }
        }
    }
}

@Composable
private fun WorkshopOriginLabel(record: CapabilityPackage) {
    val origin = record.workshopOrigin()
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        Box(Modifier.size(6.dp).background(origin.tone.accent, CircleShape))
        WorkshopMetadata(origin.label)
    }
}

@Composable
private fun WorkshopMetadata(text: String, active: Boolean = false) {
    Text(
        text = text,
        style = MiuixTheme.textStyles.footnote1,
        fontWeight = if (active) FontWeight.Medium else FontWeight.Normal,
        color = if (active) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.onSurfaceVariantSummary,
    )
}

@Composable
private fun WorkshopMenu(
    enabled: Boolean,
    onImport: () -> Unit,
    onAnalyze: () -> Unit,
    onBundled: () -> Unit,
    onRefresh: () -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    val colors = nexoGlassDropdownColors()
    val entries = listOf(
        DropdownItem(text = "导入插件包", onClick = onImport),
        DropdownItem(text = "随附插件", onClick = onBundled),
        DropdownItem(text = "分析外部插件", onClick = onAnalyze),
        DropdownItem(text = "刷新列表", onClick = onRefresh),
    )
    Box(Modifier.padding(end = 6.dp)) {
        val icon: @Composable () -> Unit = { Icon(Icons.Rounded.MoreHoriz, contentDescription = "插件管理", modifier = Modifier.size(22.dp)) }
        if (LocalNexoDesignTokens.current.skin.isGlass) {
            NexoGlassIconButton(onClick = { expanded = true }, enabled = enabled, selected = expanded, size = 44.dp) { icon() }
        } else {
            NexoIconButton(onClick = { expanded = true }, enabled = enabled, holdDownState = expanded, minWidth = 44.dp, minHeight = 44.dp) { icon() }
        }
        NexoWindowListPopup(
            show = expanded,
            alignment = PopupPositionProvider.Align.End,
            enableWindowDim = false,
            onDismissRequest = { expanded = false },
        ) {
            ListPopupColumn {
                entries.forEachIndexed { index, item ->
                    DropdownImpl(item = item, optionSize = entries.size, index = index, isSelected = false,
                        dropdownColors = colors, enabled = enabled && item.enabled, onSelectedIndexChange = {
                            expanded = false
                            item.onClick?.invoke()
                        })
                }
            }
        }
    }
}

@Composable
private fun WorkshopLoading() {
    Box(Modifier.fillMaxWidth().padding(18.dp), contentAlignment = Alignment.Center) {
        InfiniteProgressIndicator(size = 22.dp)
    }
}

@Composable
private fun WorkshopMessage(text: String, action: String? = null, onAction: () -> Unit = {}) {
    Column(Modifier.fillMaxWidth().padding(24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(text, style = MiuixTheme.textStyles.body1, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
        if (action != null) NexoTextButton(action, onClick = onAction)
    }
}

@Composable
private fun WorkshopImportReview(
    candidate: PackageImportPreview,
    busy: Boolean,
    unchanged: Boolean,
    error: String?,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    val record = candidate.content
    NexoWindowDialog(
        show = true,
        title = when { unchanged -> "已安装此版本"; candidate.replacing -> "更新插件包"; else -> "安装插件包" },
        onDismissRequest = { if (!busy) onDismiss() },
    ) {
        Column(Modifier.heightIn(max = 460.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(record.title, style = MiuixTheme.textStyles.title2)
                WorkshopMetadata("${record.version} · ${record.tools.size} 项工具")
                record.description.takeIf(String::isNotBlank)?.let { Text(it.take(600), style = MiuixTheme.textStyles.body2) }
                if (!unchanged) {
                    Text("安装后默认停用。", style = MiuixTheme.textStyles.body2)
                    if (record.workshopHostTools.isNotEmpty()) {
                        Text("所需宿主工具：${record.workshopHostTools.sorted().joinToString("、")}", style = MiuixTheme.textStyles.body2)
                    }
                    if (record.issues.isNotEmpty()) Text("部分宿主接口待适配", color = MiuixTheme.colorScheme.error)
                    record.tools.take(12).forEach { WorkshopMetadata(it.name) }
                }
                error?.let { Text(it, color = MiuixTheme.colorScheme.error) }
            }
            if (busy) InfiniteProgressIndicator(size = 18.dp)
            if (unchanged) NexoTextButton("完成", onClick = onDismiss, enabled = !busy)
            else MiuixDialogActions(
                confirmText = if (candidate.replacing) "更新" else "安装",
                confirmEnabled = !busy,
                cancelEnabled = !busy,
                onCancel = onDismiss,
                onConfirm = onConfirm,
            )
        }
    }
}

@Composable
private fun WorkshopAnalysis(report: JSONObject, onBack: () -> Unit) {
    EntryBackHandler(onBack = onBack)
    MiuixScaffoldPage("外部插件分析", onBack = onBack, compactTitle = true) {
        item {
            WorkshopCard {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("识别宿主：${report.optString("host")}", style = MiuixTheme.textStyles.title2)
                    Text(report.optString("summary"), style = MiuixTheme.textStyles.body1)
                    if (report.optBoolean("partial")) WorkshopMetadata("仅分析了部分条目")
                }
            }
        }
        listOf("signals" to "识别结果", "suggestions" to "建议").forEach { (key, title) ->
            val data = report.optJSONArray(key) ?: return@forEach
            if (data.length() > 0) item(key = key) {
                NexoSettingsSectionTitle(title)
                WorkshopCard {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        for (index in 0 until data.length()) Text(data.optString(index), style = MiuixTheme.textStyles.body2)
                    }
                }
            }
        }
    }
}
