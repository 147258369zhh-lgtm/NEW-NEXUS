package io.github.mangi.nexo.ui.screens.memory

import io.github.zhh_lgtm.nexo.memory.MemoryAutomationPolicy
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.runtime.*
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import io.github.mangi.nexo.R
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.mangi.nexo.agent.memory.*
import io.github.zhh_lgtm.nexo.memory.AgentMemoryScope
import io.github.zhh_lgtm.nexo.memory.AgentMemoryScopeType
import io.github.mangi.nexo.ui.components.*
import io.github.mangi.nexo.ui.model.AgentMemoryAction
import io.github.mangi.nexo.ui.model.AgentMemoryUiState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.*
import io.github.mangi.nexo.ui.components.NexoSettingsCard as Card
import io.github.mangi.nexo.ui.components.NexoSettingsSmallTitle as SmallTitle
import io.github.mangi.nexo.ui.components.NexoTextButton as TextButton
import io.github.mangi.nexo.ui.components.NexoIconButton as IconButton
import io.github.mangi.nexo.ui.components.NexoTextField as TextField
import io.github.mangi.nexo.ui.components.NexoSettingsDropdownPreference as OverlayDropdownPreference
import io.github.mangi.nexo.ui.components.NexoSettingsSwitchPreference as SwitchPreference
import io.github.mangi.nexo.ui.components.NexoSettingsArrowPreference as ArrowPreference
import top.yukonga.miuix.kmp.squircle.squircleSurface
import top.yukonga.miuix.kmp.theme.MiuixTheme
import io.github.mangi.nexo.ui.components.NexoWindowDialog as WindowDialog
import java.text.DateFormat
import java.util.Date

@Composable
internal fun AgentMemoryScreen(
    state: AgentMemoryUiState,
    onAction: (AgentMemoryAction) -> Unit,
    initialScope: String? = null,
    onOpenCharacterMemory: (String) -> Unit = {},
) {
    var tab by rememberSaveable(inputs = arrayOf("memory-tabs-v2")) { mutableIntStateOf(0) }
    val stateHolder = rememberSaveableStateHolder()
    var savedLibraryIndex by rememberSaveable { mutableIntStateOf(0) }
    var savedLibraryOffset by rememberSaveable { mutableIntStateOf(0) }
    var libraryStateGeneration by rememberSaveable { mutableIntStateOf(0) }
    var restoreLibraryPending by rememberSaveable { mutableStateOf(false) }
    fun selectTab(next: Int) { tab = next }
    val useCompactTitle = LocalDensity.current.fontScale <= 1.2f
    val context = LocalContext.current.applicationContext
    val coroutine = rememberCoroutineScope()
    val repository = remember(context) { MemoryReviewRepository.open(context) }
    val entries by remember(repository) { repository.observeEntries() }.collectAsState(initial = emptyList())
    val jobs by remember(repository) { repository.observeJobs() }.collectAsState(initial = emptyList())
    val queuedSources by remember(repository) { repository.observeQueueSize() }.collectAsState(initial = 0)
    val maintenanceStatus by remember { MemoryAutomationSettingsStore.observeStatus(context) }
        .collectAsState(initial = MemoryAutomationSettingsStore.status(context))
    var filter by rememberSaveable { mutableIntStateOf(1) }
    var scopeFilter by rememberSaveable { mutableStateOf("all") }
    var layerFilter by rememberSaveable { mutableStateOf("all") }
    var names by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var inspected by remember { mutableStateOf<MemoryEntry?>(null) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var query by rememberSaveable { mutableStateOf("") }
    var showFilters by remember { mutableStateOf(false) }
    var showJobs by rememberSaveable { mutableStateOf(false) }
    var showGuide by remember { mutableStateOf(false) }
    var forgetRequested by remember { mutableStateOf(false) }
    data class Hits(val query: String, val scope: String, val layer: String, val filter: Int, val results: List<MemoryEntry>?, val failed: Boolean)
    val hits by produceState<Hits?>(null, query, scopeFilter, layerFilter, filter, entries, tab) {
        if (query.isBlank() || tab != 0) { value = null; return@produceState }
        value = Hits(query, scopeFilter, layerFilter, filter, null, false)
        delay(180)
        val response = try { withContext(Dispatchers.IO) { repository.searchLibrary(query, scopeFilter, layerFilter, filter) } }
        catch (e: CancellationException) { throw e }
        catch (_: Exception) { null }
        value = Hits(query, scopeFilter, layerFilter, filter, response, response == null)
    }
    LaunchedEffect(initialScope) {
        if (initialScope != null) { scopeFilter = initialScope; filter = 1; tab = 0 }
    }
    val maintenancePanel = rememberMemoryAutomationSettingsPanel()
    val libraryListState = remember(libraryStateGeneration) {
        LazyListState(savedLibraryIndex, savedLibraryOffset)
    }
    LaunchedEffect(libraryStateGeneration) {
        if (restoreLibraryPending && savedLibraryIndex > 0) {
            snapshotFlow { libraryListState.layoutInfo.totalItemsCount }.first { it > savedLibraryIndex }
            libraryListState.scrollToItem(savedLibraryIndex, savedLibraryOffset)
            restoreLibraryPending = false
        }
    }
    fun selectLibraryTab(next: Int) {
        if (tab == 0 && next != 0) {
            savedLibraryIndex = libraryListState.firstVisibleItemIndex
            savedLibraryOffset = libraryListState.firstVisibleItemScrollOffset
            libraryStateGeneration++
            restoreLibraryPending = true
        }
        tab = next
    }
    LaunchedEffect(state.scopeNames) {
        names = withContext(Dispatchers.IO) {
            if (state.scopeNames.isNotEmpty()) state.scopeNames else runCatching {
                io.github.mangi.nexo.data.repository.MemoryManagementCatalog.load(context).names
            }.getOrDefault(emptyMap())
        }
    }
    LaunchedEffect(entries) {
        val id = inspected?.id ?: return@LaunchedEffect
        inspected = entries.firstOrNull { it.id == id } ?: repository.entry(id)?.takeUnless { it.status == "forgotten" }
    }
    fun mutate(action: String) {
        val entry = inspected ?: return
        if (busy) return
        busy = true
        coroutine.launch {
            try {
                message = withContext(Dispatchers.IO) { repository.decide(entry.id, entry.updatedAt, action, entry.conflictIds) }
                if (message == null) inspected = null
            } catch (e: Exception) { message = "操作未完成，请重试" }
            finally { busy = false }
        }
    }

    if (tab == 1) {
        stateHolder.SaveableStateProvider("memory-document") {
            MemoryDocumentScreen(
                state = state,
                onAction = onAction,
                onOpenCharacterMemory = onOpenCharacterMemory,
                onOpenLibrary = { selectTab(0) },
                documentScrollState = rememberScrollState(),
                moduleTabs = { MemoryModuleTabBar(selectedTab = tab, onTabSelected = ::selectTab) },
            )
        }
        return
    }
    MiuixScaffoldPage(title = "记忆", onBack = { onAction(AgentMemoryAction.NavigateBack) },
        compactTitle = useCompactTitle, listState = if (tab == 2) maintenancePanel.listState else libraryListState, actions = {
        if (tab == 0) IconButton(onClick = { showGuide = true }) { Icon(Icons.Rounded.Info, contentDescription = "记忆用法") }
        IconButton(onClick = {
            MemoryMaintenanceScheduler.enqueue(context, manual = true)
            if (tab == 0) { showJobs = true; coroutine.launch { libraryListState.animateScrollToItem(1) } }
            message = "已安排整理，请查看写入动态"
        }) { Icon(Icons.Rounded.Refresh, contentDescription = "立即整理") }
    }, aboveContent = {
        Column {
            MemoryModuleTabBar(selectedTab = tab, onTabSelected = ::selectLibraryTab)
            if (tab == 2) maintenancePanel.tabs()
            if (tab != 2) maintenancePanel.error?.let { error ->
                ArrowPreference(
                    title = stringResource(R.string.settings_tab_memory_policy),
                    summary = error,
                    onClick = { selectLibraryTab(2) },
                )
            }
        }
    }, overlay = {
        WindowDialog(show = showGuide, title = "让 Nexo 记住", onDismissRequest = { showGuide = false }) {
            Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                BasicComponent(title = "记住：版式 = 使用深蓝色标题", summary = "默认仅在当前会话或会议室生效。加上「全局记住」才跨会话。")
                BasicComponent(title = "确认结论 / 确认决议", summary = "明确确认上一条回复或主持人结论，保存到当前范围。")
                BasicComponent(title = "更正记忆：版式 = 使用浅灰色标题", summary = "用相同主题替代旧值。只改当前范围。")
                BasicComponent(title = "忘记：版式", summary = "停止召回同主题记忆并从记忆索引移除，不删除原聊天记录。")
                BasicComponent(title = "事实写入记忆，方法生成 Skill", summary = "记忆保留事实和决定；可复用的方法在能力中心查看，不会自动成为指令或扩大权限。")
            }
            TextButton("知道了", onClick = { showGuide = false }, modifier = Modifier.fillMaxWidth())
        }
        WindowDialog(show = forgetRequested, title = "忘记此主题？", summary = "将移除这个范围内同主题的记忆和可召回内容；原会话不会被删除。", onDismissRequest = { if (!busy) forgetRequested = false }) {
            MiuixDialogActions(confirmText = "忘记", cancelText = "取消", destructive = true,
                confirmEnabled = !busy, cancelEnabled = !busy, onCancel = { forgetRequested = false }, onConfirm = {
                    val item = inspected ?: return@MiuixDialogActions
                    if (busy) return@MiuixDialogActions
                    busy = true
                    coroutine.launch {
                        try {
                            val count = withContext(Dispatchers.IO) { repository.forget(MemoryAutomationPolicy.parseScope(item.scope), item.topic) }
                            forgetRequested = false; inspected = null; message = "已忘记 $count 条记忆"
                        } catch (e: CancellationException) { throw e }
                        catch (_: Exception) { forgetRequested = false; message = "忘记未完成，请重试" }
                        finally { busy = false }
                    }
                })
        }
        WindowDialog(show = showFilters, title = "筛选记忆", onDismissRequest = { showFilters = false }) {
            val keys = listOf("all") + (listOf("global") + names.keys.filter { it.startsWith("conversation:") || it.startsWith("meeting:") || it.startsWith("task:") } +
                entries.map { it.scope } + listOfNotNull(initialScope)).distinct().filterNot { it.startsWith("project:") }
            val layers = listOf("all", "core", "long_term", "task", "working", "other")
            Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                val statusLabels = listOf("待确认记忆", "已生效", "冲突", "已归档 / 已拒绝", "已过期")
                DialogChoicePreference("状态", statusLabels[filter], statusLabels, filter) { filter = it }
                val scopeLabels = keys.map { if (it == "all") "全部作用域" else memoryScopeName(it, names) }
                val scopeIndex = keys.indexOf(scopeFilter).coerceAtLeast(0)
                DialogChoicePreference("作用域", scopeLabels[scopeIndex], scopeLabels, scopeIndex) { scopeFilter = keys[it] }
                val layerLabels = layers.map { if (it == "all") "全部分类" else memoryLayerName(it) }
                val layerIndex = layers.indexOf(layerFilter).coerceAtLeast(0)
                DialogChoicePreference("记忆层级", layerLabels[layerIndex], layerLabels, layerIndex) { layerFilter = layers[it] }
            }
            MiuixDialogActions(confirmText = "完成", cancelText = "重置", onCancel = { filter = 0; scopeFilter = "all"; layerFilter = "all" }, onConfirm = { showFilters = false })
        }
        inspected?.let { entry ->
            WindowDialog(show = true, title = entry.topic, onDismissRequest = { if (!busy) inspected = null }) {
                var draft by remember(entry.id, entry.updatedAt) { mutableStateOf(entry.content) }
                var editing by remember(entry.id) { mutableStateOf(false) }
                Column(Modifier.fillMaxWidth().heightIn(max = 560.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(memoryScopeName(entry.scope, names) + " · " + memoryLayerName(entry.layer) + " · " + memoryStatus(entry), style = MiuixTheme.textStyles.footnote1,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                    if (editing) TextField(value = draft, onValueChange = { draft = it.take(1200) }, label = "记忆内容", modifier = Modifier.fillMaxWidth())
                    else Text(entry.content, style = MiuixTheme.textStyles.body2)
                    val conflicts = repository.conflictEntries(entry, entries)
                    if (conflicts.isNotEmpty()) {
                        Text("已有内容", style = MiuixTheme.textStyles.footnote1, fontWeight = FontWeight.Medium, color = MiuixTheme.colorScheme.error)
                        conflicts.forEach { existing ->
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(existing.content, style = MiuixTheme.textStyles.body2)
                                Text("来源：${existing.source} · ${memoryDate(existing.updatedAt)}",
                                    style = MiuixTheme.textStyles.footnote2, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                            }
                        }
                    }
                    Text("来源：${entry.source}\n提取：${memoryDate(entry.createdAt)}" + (entry.expiresAt?.let { "\n到期：${memoryDate(it)}" } ?: ""),
                        style = MiuixTheme.textStyles.footnote2, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                    if (entry.supersedes.isNotBlank()) {
                        Text("此条已替代 ${entry.supersedes.split(',').count { it.isNotBlank() }} 条旧记忆；旧来源仍保留在“已归档 / 已拒绝”中。",
                            style = MiuixTheme.textStyles.footnote2, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                    }
                    if (entry.evidence.isNotBlank()) {
                        Text("原话证据", style = MiuixTheme.textStyles.footnote1, fontWeight = FontWeight.Medium)
                        Text(entry.evidence, style = MiuixTheme.textStyles.body2)
                    }
                    if (entry.status in memoryReviewStatuses) {
                        if (editing) TextButton("保存修改", enabled = !busy, modifier = Modifier.fillMaxWidth(), onClick = {
                            busy = true
                            coroutine.launch {
                                try { message = withContext(Dispatchers.IO) { repository.edit(entry.id, draft) }; editing = false }
                                catch (_: Exception) { message = "保存失败，请重试" }
                                finally { busy = false }
                            }
                        }) else TextButton("修改内容", enabled = !busy, onClick = { editing = true }, modifier = Modifier.fillMaxWidth())
                        if (entry.status == "conflict" || entry.conflictIds.isNotBlank() || conflicts.isNotEmpty()) {
                            TextButton("采用此条，替代冲突项", enabled = !busy && !editing, onClick = { mutate("replace") }, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.textButtonColorsPrimary())
                            TextButton("两条均保留", enabled = !busy && !editing, onClick = { mutate("keep_both") }, modifier = Modifier.fillMaxWidth())
                        } else TextButton("确认并启用", enabled = !busy && !editing, onClick = { mutate("confirm") }, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.textButtonColorsPrimary())
                        TextButton("拒绝此条", enabled = !busy, onClick = { mutate("reject") }, modifier = Modifier.fillMaxWidth())
                    } else if (entry.status == "active") TextButton("归档，停止使用", enabled = !busy, onClick = { mutate("archive") }, modifier = Modifier.fillMaxWidth())
                    TextButton("忘记此主题", enabled = !busy, onClick = { forgetRequested = true }, modifier = Modifier.fillMaxWidth())
                    TextButton("关闭", enabled = !busy, onClick = { inspected = null }, modifier = Modifier.fillMaxWidth())
                    message?.let { Text(it, color = MiuixTheme.colorScheme.error, style = MiuixTheme.textStyles.footnote1) }
                }
            }
        }
        if (inspected == null && state.notice != null) WindowDialog(show = true, title = "记忆", summary = state.notice,
            onDismissRequest = { onAction(AgentMemoryAction.DismissNotice) }) {
            TextButton("知道了", onClick = { onAction(AgentMemoryAction.DismissNotice) }, modifier = Modifier.fillMaxWidth())
        }
    }) {
        if (tab == 2) {
            item("memory_master_settings") {
                SmallTitle("记忆使用")
                MemorySettingsGroup(state = state, onAction = onAction)
            }
            item("automation_settings") { maintenancePanel.content() }
        } else {
            val now = System.currentTimeMillis()
            val activeCount = entries.count { it.status == "active" && (it.expiresAt == null || it.expiresAt > now) }
            val pendingCount = entries.count {
                it.status in memoryReviewStatuses &&
                    (it.expiresAt == null || it.expiresAt > now)
            }
            val conflictCount = entries.count {
                (it.status == "conflict" || it.conflictIds.isNotBlank()) &&
                    it.status in memoryReviewStatuses &&
                    (it.expiresAt == null || it.expiresAt > now)
            }
            item("memory_overview_title") { SmallTitle("记忆概况") }
            item("memory_overview") {
                KnowledgeMetricsCard(
                    activeCount = activeCount,
                    pendingCount = pendingCount,
                    conflictCount = conflictCount,
                    activeLabel = "生效记忆",
                    pendingLabel = "待确认记忆",
                    conflictLabel = "冲突",
                )
            }
            item("memory_jobs") {
                SmallTitle("写入动态")
                Card(Modifier.padding(horizontal = 16.dp, vertical = 2.dp)) {
                    DetailListRow(
                        title = maintenanceStatus,
                        subtitle = "$queuedSources 个来源排队或正在整理",
                        icon = Icons.Rounded.AutoMode,
                        value = if (showJobs) "收起" else "查看记录",
                        onClick = { showJobs = !showJobs },
                    )
                    if (showJobs) {
                        if (jobs.isEmpty()) {
                            ListEmptyState(
                                title = "暂无整理记录",
                                summary = "明确说「记住」可即时写入；后台整理、待确认和失败也会在这里留下记录。",
                                icon = Icons.Rounded.History,
                            )
                        } else {
                            jobs.take(8).forEach { job ->
                                BasicComponent(
                                    title = when (job.status) {
                                        "queued" -> "等待整理"
                                        "running" -> "正在整理"
                                        "done" -> "已处理"
                                        "skipped" -> "未入队"
                                        "failed" -> "整理失败"
                                        else -> "已过期"
                                    },
                                    summary = "${memoryScopeName(job.source.substringBefore('/'), names)} · ${memoryDate(job.updatedAt)}\n${job.detail.ifBlank { "已收录来源，等待整理" }}",
                                )
                            }
                        }
                    }
                }
            }
            item("memory_quick_state") {
                if (filter == 0 || filter == 1 || filter == 2) {
                    NexoSegmentedTabs(listOf("已生效", "待确认", "冲突"), if (filter == 1) 0 else if (filter == 0) 1 else 2,
                        { filter = listOf(1, 0, 2)[it] }, Modifier.padding(horizontal = 16.dp, vertical = 6.dp))
                }
            }
            item("memory_search") {
                SmallTitle("查找记忆")
                TextField(
                    value = query,
                    onValueChange = { query = it.take(100) },
                    label = "搜索本机记忆的主题或内容",
                    singleLine = true,
                    modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 8.dp).fillMaxWidth(),
                )
            }
            item("memory_filters") {
                ArrowPreference(title = listOf("待确认记忆", "已生效", "冲突", "已归档 / 已拒绝", "已过期")[filter],
                    summary = listOf(if (scopeFilter == "all") "全部作用域" else memoryScopeName(scopeFilter, names), if (layerFilter == "all") "全部分类" else memoryLayerName(layerFilter)).joinToString(" · "),
                    startAction = { PreferenceIcon(Icons.Rounded.Tune, NexoIconTone.TOOL) }, onClick = { showFilters = true })
            }
            val matchingSearch = hits?.takeIf { it.query == query && it.scope == scopeFilter && it.layer == layerFilter && it.filter == filter }
            val shown = if (query.isNotBlank()) matchingSearch?.results.orEmpty() else entries.filter { entry ->
                val expired = entry.expiresAt != null && entry.expiresAt <= now
                (scopeFilter == "all" || entry.scope == scopeFilter) &&
                    (layerFilter == "all" || entry.layer == layerFilter) &&
                    when (filter) {
                        0 -> entry.status in memoryReviewStatuses && !expired
                        1 -> entry.status == "active" && !expired
                        2 -> (entry.status == "conflict" || entry.conflictIds.isNotBlank()) &&
                            entry.status in memoryReviewStatuses && !expired
                        3 -> entry.status in setOf("archived", "rejected", "superseded")
                        else -> expired
                    }
            }
            if (shown.isEmpty()) item("memory_empty") {
                Card(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                    ListEmptyState(
                        title = when {
                            query.isNotBlank() && matchingSearch?.failed == true -> "本机索引暂不可用"
                            query.isNotBlank() && matchingSearch?.results == null -> "正在查找…"
                            filter == 0 && query.isBlank() -> "暂无待确认记忆"
                            else -> "没有符合条件的记忆"
                        },
                        summary = if (filter == 0 && query.isBlank()) "自动整理产生的候选在这里确认；明确要求保存的记忆直接在「已生效」查看。" else "可切换范围、状态或尝试更具体的关键词。",
                        icon = Icons.Rounded.PsychologyAlt,
                    )
                }
            }
            shown.forEach { entry -> item("memory:${entry.id}") {
                Card(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                    DetailListRow(title = entry.topic, subtitle = "${memoryScopeName(entry.scope, names)} · ${memoryLayerName(entry.layer)} · ${memoryStatus(entry)}", preview = entry.content,
                        icon = if (entry.status == "conflict" || entry.conflictIds.isNotBlank()) Icons.Rounded.CompareArrows else when (entry.layer) { "core" -> Icons.Rounded.BookmarkBorder; "project" -> Icons.Rounded.FolderOpen; "task" -> Icons.Rounded.TaskAlt; else -> Icons.Rounded.Notes },
                        tone = if (entry.status == "conflict" || entry.conflictIds.isNotBlank()) NexoIconTone.RISK else NexoIconTone.MEMORY,
                        onClick = { message = null; inspected = entry })
                }
            } }
            if (message != null && inspected == null) item("memory_message") {
                Card(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                    Text(
                        message.orEmpty(),
                        style = MiuixTheme.textStyles.footnote1,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        modifier = Modifier.padding(16.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun MemoryModuleTabBar(selectedTab: Int, onTabSelected: (Int) -> Unit) {
    NexoSettingsTabs(
        tabs = listOf(
            stringResource(R.string.settings_tab_memory_library),
            stringResource(R.string.settings_tab_memory_document),
            stringResource(R.string.settings_tab_memory_policy),
        ),
        selectedTab = selectedTab,
        onTabSelected = onTabSelected,
    )
}

internal fun memoryDate(value: Long): String = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(value))
internal fun memoryLayerName(layer: String): String = when (layer) {
    "core" -> "核心"; "long_term" -> "长期"; "project" -> "旧归档"; "task" -> "任务"; "working" -> "临时"; else -> "其他"
}
internal fun memoryStatus(entry: MemoryEntry): String = if (entry.expiresAt != null && entry.expiresAt <= System.currentTimeMillis()) "已过期" else if (
    entry.conflictIds.isNotBlank() && entry.status in memoryReviewStatuses
) "管家已通过 · 存在冲突" else when (entry.status) {
    "active" -> "已生效"
    "butler_approved" -> "管家已通过，待人工批准"
    "conflict" -> "待复核冲突"
    "pending" -> "待软件管家审核"
    "rejected" -> "未通过，已拒绝"
    "superseded" -> "已被替代"
    else -> "已归档"
}
internal fun memoryScopeName(key: String, names: Map<String, String> = emptyMap()): String {
    val type = when (key.substringBefore(':')) { "global" -> "全局"; "project" -> "旧归档"; "conversation" -> "会话"; "meeting" -> "会议"; "task" -> "任务"; "character" -> "角色"; else -> "局部" }
    return if (key == "global") "全局记忆" else "$type · ${names[key]?.take(24) ?: key.substringAfter(':').takeLast(8)}"
}
