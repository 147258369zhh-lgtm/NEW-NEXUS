package io.github.mangi.nexo.ui.screens.conversations

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Description
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import io.github.mangi.nexo.application.metrics.RunMetricsActions
import io.github.mangi.nexo.application.plugin2.MiniAppCenterFacade
import io.github.mangi.nexo.data.model.ConversationSubject
import io.github.mangi.nexo.data.repository.NexoArtifactAccess
import io.github.mangi.nexo.data.repository.NexoArtifactMedia
import io.github.mangi.nexo.data.repository.SubjectFilesRepository
import io.github.mangi.nexo.data.repository.SubjectInsightFile
import io.github.mangi.nexo.ui.components.ListEmptyState
import io.github.mangi.nexo.ui.components.MiuixScaffoldPage
import io.github.mangi.nexo.ui.components.NexoCompactAction
import io.github.mangi.nexo.ui.components.NexoSegmentedTabs
import io.github.mangi.nexo.ui.components.NexoSettingsCard as Card
import io.github.mangi.nexo.ui.components.NexoSettingsSmallTitle as SmallTitle
import io.github.mangi.nexo.ui.components.NexoStatusPill
import io.github.mangi.nexo.ui.components.NexoStatusTone
import io.github.mangi.nexo.ui.metrics.UnifiedKpiSummaryCard
import io.github.mangi.nexo.ui.metrics.buildUnifiedKpiSummary
import io.github.mangi.nexo.ui.navigation.AppRoute
import io.github.mangi.nexo.ui.plugins.MiniAppLauncherTile
import io.github.mangi.nexo.ui.plugins.MiniAppQuickLaunchGrid
import io.github.mangi.nexo.ui.plugins.orderMiniAppTiles
import io.github.mangi.nexo.ui.screens.capability.DshSessionActionsEntry
import io.github.mangi.nexo.ui.screens.metrics.AgentAdaptiveTrendCard
import io.github.mangi.nexo.ui.screens.metrics.AgentMetricDistributionCard
import io.github.mangi.nexo.ui.screens.metrics.AgentMetricsHeatmap
import io.github.mangi.nexo.ui.screens.metrics.AgentRequestTimingCard
import io.github.mangi.nexo.ui.screens.metrics.AgentRunMetricsCard
import io.github.mangi.nexo.ui.screens.metrics.AgentUnifiedOverviewDeck
import io.github.mangi.nexo.ui.screens.metrics.LocalModelHardwareMetricsCard
import io.github.mangi.nexo.ui.screens.metrics.MetricDistribution
import io.github.mangi.nexo.ui.screens.metrics.adaptiveMetricTimeline
import io.github.mangi.nexo.ui.screens.metrics.metricKnownSum
import io.github.mangi.nexo.ui.screens.metrics.metricScopedModels
import io.github.mangi.nexo.ui.screens.metrics.metricSourceLabel
import io.github.mangi.nexo.ui.screens.plugin2.LocalPlugin2Navigator
import io.github.zhh_lgtm.nexo.metrics.AgentMetricStatus
import io.github.zhh_lgtm.nexo.metrics.AgentRequestTimingSummary
import io.github.zhh_lgtm.nexo.metrics.MetricModel
import io.github.zhh_lgtm.nexo.metrics.MetricOverview
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

private const val PREFS_MINIAPP_PINS = "nexo_miniapp_quick_pins"
private const val KEY_PINNED_IDS = "pinned_ids"

private fun readPinnedMiniAppIds(context: Context): Set<String> =
    context.applicationContext.getSharedPreferences(PREFS_MINIAPP_PINS, Context.MODE_PRIVATE)
        .getStringSet(KEY_PINNED_IDS, emptySet()).orEmpty().toSet()

private fun togglePinnedMiniAppId(context: Context, pluginId: String): Set<String> {
    val prefs = context.applicationContext.getSharedPreferences(PREFS_MINIAPP_PINS, Context.MODE_PRIVATE)
    val next = prefs.getStringSet(KEY_PINNED_IDS, emptySet()).orEmpty().toMutableSet()
    if (pluginId in next) next -= pluginId else next += pluginId
    prefs.edit().putStringSet(KEY_PINNED_IDS, next).apply()
    return next
}

@Composable
internal fun ConversationInsightsScreen(
    conversationId: String,
    meetingRoomId: String,
    onBack: () -> Unit,
    onDshCommand: (String, String) -> Boolean = { _, _ -> false },
    onRunClick: (String) -> Unit = {},
    onArtifactClick: (String) -> Unit = {},
) {
    val uiContext = LocalContext.current
    val context = uiContext.applicationContext
    val scope = rememberCoroutineScope()
    val plugin2Nav = LocalPlugin2Navigator.current
    val miniAppFacade = remember(context) { MiniAppCenterFacade.get(context) }
    val pluginRevision by miniAppFacade.revisionFlow().collectAsState()
    var pinnedIds by remember(context) { mutableStateOf(readPinnedMiniAppIds(context)) }

    val type = if (meetingRoomId.isNotBlank()) "meeting" else "conversation"
    val subjectId = if (meetingRoomId.isNotBlank()) meetingRoomId else conversationId
    // Exact 3-tab order requested: Tab 0 运行概览 (default) | Tab 1 工作台 | Tab 2 会话文件
    var tab by rememberSaveable(subjectId, type) { mutableIntStateOf(0) }
    var trendTokenMode by rememberSaveable(subjectId, type) { mutableStateOf(true) }
    var refresh by remember(subjectId, type) { mutableIntStateOf(0) }
    var loading by remember(subjectId, type) { mutableStateOf(true) }
    var fileLoading by remember(subjectId, type) { mutableStateOf(false) }
    var runs by remember(subjectId, type) { mutableStateOf(emptyList<MetricOverview>()) }
    var requestTimings by remember(subjectId, type) { mutableStateOf(emptyList<AgentRequestTimingSummary>()) }
    var localSamples by remember(subjectId, type) { mutableStateOf(emptyList<io.github.mangi.nexo.agent.runtime.LocalModelMetricSample>()) }
    var files by remember(subjectId, type) { mutableStateOf(emptyList<SubjectInsightFile>()) }
    var error by remember(subjectId, type) { mutableStateOf<String?>(null) }
    var busy by remember(subjectId, type) { mutableStateOf(false) }
    var selectedWindow by remember(subjectId, type) { mutableStateOf<Pair<Long, Long>?>(null) }
    var exportTarget by remember { mutableStateOf<SubjectInsightFile?>(null) }
    var importTarget by remember { mutableStateOf<Pair<String, String>?>(null) }
    val access = remember(context) { NexoArtifactAccess(context) }

    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val target = exportTarget
        exportTarget = null
        val uri = result.data?.data
        if (result.resultCode == android.app.Activity.RESULT_OK && uri != null && target != null) scope.launch {
            busy = true
            try {
                access.exportTo(target.artifact.id, uri)
                error = null
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                error = "导出失败：${failure.localizedMessage ?: "无法写入文件"}"
            } finally {
                busy = false
            }
        }
    }
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        val owner = importTarget
        importTarget = null
        if (uris.isNotEmpty() && owner != null) scope.launch {
            busy = true
            try {
                SubjectFilesRepository.importDocuments(context, owner.first, owner.second, uris)
                error = null
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                error = failure.localizedMessage ?: "导入失败"
            } finally {
                busy = false
                refresh++
            }
        }
    }

    LaunchedEffect(subjectId, type, refresh) {
        if (subjectId.isBlank()) {
            loading = false
            return@LaunchedEffect
        }
        try {
            RunMetricsActions.queries(context).subjectOverview(type, subjectId).collectLatest { all ->
                runs = all.filter {
                    if (type == "meeting") it.run.roomId == subjectId
                    else it.run.conversationId == subjectId && it.run.roomId.isBlank()
                }
                loading = false
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            loading = false
            error = "读取失败：${failure.localizedMessage ?: "请重试"}"
        }
    }
    LaunchedEffect(subjectId, type, refresh) {
        if (subjectId.isBlank()) return@LaunchedEffect
        try {
            RunMetricsActions.queries(context).subjectRequestTimingSummaries(type, subjectId).collectLatest {
                requestTimings = it
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            error = "请求耗时读取失败：${failure.localizedMessage ?: "请重试"}"
        }
    }
    val runIdsKey = remember(runs) { runs.map { it.run.recordId } }
    LaunchedEffect(runIdsKey, refresh) {
        if (runIdsKey.isEmpty()) {
            localSamples = emptyList()
            return@LaunchedEffect
        }
        try {
            RunMetricsActions.localModelSamplesForRuns(context, runIdsKey).collectLatest { localSamples = it }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // Keep subject insights resilient if local metrics table is empty.
        }
    }
    LaunchedEffect(subjectId, type, refresh) {
        if (subjectId.isBlank()) return@LaunchedEffect
        fileLoading = true
        try {
            SubjectFilesRepository.observeFiles(context, type, subjectId).collectLatest {
                files = it
                fileLoading = false
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            error = "文件读取失败：${failure.localizedMessage ?: "请重试"}"
        } finally {
            fileLoading = false
        }
    }

    val records = runs.map { it.run }
    val activeRun = records.firstOrNull { it.status == AgentMetricStatus.RUNNING }
    val visibleRecords = records.filter { record ->
        selectedWindow?.let { record.startedAt >= it.first && record.startedAt < it.second } ?: true
    }
    val models = runs.flatMap(::metricScopedModels)
    val metricsByRun = models.groupBy(MetricModel::recordId).mapValues { (_, values) -> values.map { it.metrics } }
    val usages = records.flatMap { metricsByRun[it.recordId].orEmpty().ifEmpty { listOf(it.metrics) } }
    val kpiSummary = remember(records, usages) { buildUnifiedKpiSummary(records, usages) }
    val timeline = adaptiveMetricTimeline(records, metricsByRun)
    val inputs = files.filter { it.input }
    val outputs = files.filterNot { it.input }

    val pluginRecords = remember(pluginRevision, miniAppFacade) {
        miniAppFacade.listAllRecords().filter { it.manifest.primaryEntryPage() != null }
    }
    val safeMode = remember(pluginRevision, miniAppFacade) { miniAppFacade.isSafeMode() }
    val launcherTiles = remember(pluginRecords, pinnedIds, safeMode) {
        val mapped = pluginRecords.map { rec ->
            MiniAppLauncherTile(
                id = rec.id,
                name = rec.manifest.name.resolve(),
                subtitle = rec.manifest.appType,
                badge = rec.manifest.name.resolve().take(1).ifBlank { "M" },
                pinned = rec.id in pinnedIds,
                operational = rec.isOperational(safeMode),
                accentKey = rec.id,
            )
        }
        orderMiniAppTiles(mapped, pinnedIds)
    }
    val pluginRecordById = remember(pluginRecords) { pluginRecords.associateBy { it.id } }

    fun export(file: SubjectInsightFile) {
        exportTarget = file
        exportLauncher.launch(Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            this.type = NexoArtifactMedia.mimeType(file.artifact.mediaType, file.artifact.label, file.artifact.path)
            putExtra(Intent.EXTRA_TITLE, file.artifact.label)
        })
    }

    fun share(file: SubjectInsightFile) {
        scope.launch {
            busy = true
            try {
                val (uri, mime) = access.shareUri(file.artifact.id)
                val intent = Intent(Intent.ACTION_SEND).apply {
                    this.type = mime
                    putExtra(Intent.EXTRA_STREAM, uri)
                    clipData = ClipData.newRawUri(file.artifact.label, uri)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                uiContext.startActivity(Intent.createChooser(intent, "分享文件"))
                error = null
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                error = "分享失败：${failure.localizedMessage ?: "无法打开分享"}"
            } finally {
                busy = false
            }
        }
    }

    fun batchShare(selected: List<SubjectInsightFile>) {
        if (selected.isEmpty()) return
        if (selected.size == 1) {
            share(selected.first())
            return
        }
        scope.launch {
            busy = true
            try {
                val uris = ArrayList<Uri>(selected.size)
                selected.forEach { uris.add(access.shareUri(it.artifact.id).first) }
                val intent = Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                    this.type = "*/*"
                    putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                uiContext.startActivity(Intent.createChooser(intent, "批量分享 ${selected.size} 个文件"))
                error = null
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                error = "批量分享失败：${failure.localizedMessage ?: "无法打开分享"}"
            } finally {
                busy = false
            }
        }
    }

    MiuixScaffoldPage(
        title = if (type == "meeting") "会议室详情" else "会话工作台",
        onBack = onBack,
        staticTopBarBackdrop = true,
        aboveContent = {
            NexoSegmentedTabs(
                tabs = listOf("运行概览", "工作台", "会话文件"),
                selectedTabIndex = tab.coerceIn(0, 2),
                onTabSelected = { tab = it },
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
        },
    ) {
        if (loading && tab == 0) item("conversation_insight_loading") {
            Text(
                "正在汇总当前会话…",
                Modifier.padding(horizontal = 24.dp, vertical = 18.dp),
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )
        }
        error?.let { message ->
            item("conversation_insight_error") {
                Column(Modifier.padding(horizontal = 24.dp, vertical = 8.dp)) {
                    Text(message, color = MiuixTheme.colorScheme.error, style = MiuixTheme.textStyles.footnote1)
                    NexoCompactAction("重试", onClick = { error = null; refresh++ })
                }
            }
        }

        // Tab 0 (default): 运行概览 — Unified Stats + Monitoring
        if (!loading && tab == 0) {
            if (activeRun != null) item("live_run_banner") {
                Card(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                    Row(
                        Modifier.fillMaxWidth().padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text("正在运行 · ${activeRun.operation}", style = MiuixTheme.textStyles.body2, fontWeight = FontWeight.SemiBold)
                            Text("已执行 ${activeRun.metrics.rounds} 轮 · ${activeRun.metrics.toolCalls} 次工具调用",
                                style = MiuixTheme.textStyles.footnote2, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                        }
                        NexoStatusPill("运行中", tone = NexoStatusTone.Positive)
                    }
                }
            }

            item("unified_kpi_summary") {
                SmallTitle(if (type == "meeting") "会议室运行概览" else "会话运行概览")
                UnifiedKpiSummaryCard(
                    summary = kpiSummary,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                )
            }

            item("conversation_unified_deck") {
                AgentUnifiedOverviewDeck(
                    records = records,
                    models = models,
                    metrics = usages,
                    approvalMetrics = records.map { it.metrics } + runs.flatMap { it.children.map { child -> child.metrics } },
                    costAvailable = true,
                )
            }

            if (localSamples.isNotEmpty()) item("conversation_local_model_metrics") {
                LocalModelHardwareMetricsCard(
                    samples = localSamples,
                    liveRuntime = null,
                    title = "本地大模型硬件与速度明细",
                    showSampleList = true,
                )
            }

            item("conversation_request_timing") {
                val ids = records.map { it.recordId }.toSet()
                AgentRequestTimingCard(requestTimings.filter { it.recordId in ids })
            }

            item("conversation_switchable_trend") {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    NexoSegmentedTabs(
                        tabs = listOf("Token 趋势", "运行频次"),
                        selectedTabIndex = if (trendTokenMode) 0 else 1,
                        onTabSelected = { trendTokenMode = (it == 0) },
                    )
                }
                AgentAdaptiveTrendCard(
                    timeline = timeline,
                    tokenMode = trendTokenMode,
                    onSelectWindow = { start, end -> selectedWindow = start to end },
                )
                AgentMetricsHeatmap(timeline, tokenMode = trendTokenMode) { start, end ->
                    selectedWindow = start to end
                }
            }

            item("conversation_distributions") {
                SmallTitle("使用分布")
                Column(
                    Modifier.padding(horizontal = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    AgentMetricDistributionCard(
                        "模型 Token 分布",
                        models.groupBy { Triple(it.providerId, it.modelId, it.name) }.map { (key, values) ->
                            MetricDistribution(
                                key.third.ifBlank { key.second },
                                metricKnownSum(values.map { it.metrics }) { it.reportedTotalTokens() },
                                "${values.sumOf { it.metrics.requestAttempts }} 请求 · ${key.first}",
                                incomplete = values.any { it.metrics.reportedTotalTokens() == null || !it.metrics.usageComplete },
                            )
                        },
                    )
                    AgentMetricDistributionCard(
                        "来源 Token 分布",
                        records.groupBy { it.source }.map { (source, grouped) ->
                            val samples = grouped.flatMap { metricsByRun[it.recordId].orEmpty().ifEmpty { listOf(it.metrics) } }
                            MetricDistribution(
                                metricSourceLabel(source),
                                metricKnownSum(samples) { it.reportedTotalTokens() },
                                "${grouped.size} 次运行 · ${samples.sumOf { it.requestAttempts }} 请求",
                                incomplete = samples.any { it.reportedTotalTokens() == null || !it.usageComplete },
                            )
                        },
                    )
                }
            }

            item("conversation_runs") {
                SmallTitle("运行记录 · ${visibleRecords.size}")
                if (selectedWindow != null) {
                    NexoCompactAction(
                        "显示全部记录",
                        onClick = { selectedWindow = null },
                        modifier = Modifier.padding(horizontal = 16.dp),
                    )
                }
            }
            if (visibleRecords.isEmpty()) item("conversation_runs_empty") {
                InsightFileEmpty("暂无运行记录", "当前会话的运行统计会在执行后自动更新")
            }
            visibleRecords.forEach { record ->
                item("conversation_run_${record.recordId}") {
                    AgentRunMetricsCard(
                        record = record,
                        models = models.filter { it.recordId == record.recordId },
                        providerName = "",
                        costLabel = "",
                        onClick = { onRunClick(record.recordId) },
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                    )
                }
            }
        }

        // Tab 1: 工作台 — Live Strip + Mini App Quick Launch Grid + Session Actions + Snapshot
        if (tab == 1) {
            if (activeRun != null) item("workbench_active_run") {
                Card(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                    Row(
                        Modifier.fillMaxWidth().padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        top.yukonga.miuix.kmp.basic.Icon(Icons.Rounded.Bolt, contentDescription = null, tint = MiuixTheme.colorScheme.primary)
                        Column(Modifier.weight(1f)) {
                            Text("当前任务运行中", style = MiuixTheme.textStyles.body2, fontWeight = FontWeight.SemiBold)
                            Text("点击跳转到运行概览查看实时轮次与工具状态", style = MiuixTheme.textStyles.footnote2, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                        }
                        NexoCompactAction("查看", selected = true, onClick = { tab = 0 })
                    }
                }
            }

            item("workbench_miniapp_launcher") {
                SmallTitle("Mini App 快捷启动")
                MiniAppQuickLaunchGrid(
                    tiles = launcherTiles,
                    modifier = Modifier.padding(horizontal = 16.dp),
                    onLaunch = { tile ->
                        val rec = pluginRecordById[tile.id] ?: return@MiniAppQuickLaunchGrid
                        val entry = rec.manifest.primaryEntryPage() ?: return@MiniAppQuickLaunchGrid
                        plugin2Nav?.invoke(AppRoute.Plugin2Page(rec.id, entry, rec.manifest.name.resolve()))
                    },
                    onTogglePin = { tile ->
                        pinnedIds = togglePinnedMiniAppId(context, tile.id)
                    },
                    onOpenPluginCenter = {
                        plugin2Nav?.invoke(AppRoute.Plugin2Center)
                    },
                )
            }

            item("workbench_session_actions") {
                SmallTitle("会话快捷指令与工具")
                DshSessionActionsEntry(
                    subject = if (type == "meeting") ConversationSubject.meeting(subjectId)
                    else ConversationSubject.chat(subjectId.takeIf(String::isNotBlank)),
                    onCommand = onDshCommand,
                )
            }

            item("workbench_snapshot") {
                SmallTitle("会话摘要")
                Card(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                    Row(
                        Modifier.fillMaxWidth().padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text("运行 ${records.size} 次 · 文件 ${files.size} 个", style = MiuixTheme.textStyles.body2, fontWeight = FontWeight.Medium)
                            Text("导入 ${inputs.size} · 生成 ${outputs.size} · 成功率 ${kpiSummary.successRatePercent?.let { "%.0f%%".format(it) } ?: "—"}",
                                style = MiuixTheme.textStyles.footnote2, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                        }
                        NexoCompactAction("概览", onClick = { tab = 0 })
                        NexoCompactAction("文件", onClick = { tab = 2 })
                    }
                }
            }
        }

        // Tab 2: 会话文件 — Clean Flat Miuix File Workbench
        if (tab == 2) {
            item("conversation_files_summary") {
                NexoSubjectFilePanel(
                    ownerKey = "$type:$subjectId",
                    inputs = inputs,
                    outputs = outputs,
                    busy = busy,
                    loading = fileLoading,
                    importEnabled = subjectId.isNotBlank(),
                    onImport = {
                        if (!busy && subjectId.isNotBlank()) {
                            importTarget = type to subjectId
                            importLauncher.launch(arrayOf("*/*"))
                        }
                    },
                    onRefresh = { if (!busy && !fileLoading) refresh++ },
                    onPreview = { onArtifactClick(it.artifact.id) },
                    onExport = { export(it) },
                    onShare = { share(it) },
                    onBatchShare = { batchShare(it) },
                )
            }
        }
    }
}

@Composable
private fun InsightFileEmpty(title: String, summary: String) {
    Card(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
        ListEmptyState(title = title, summary = summary, icon = Icons.Rounded.Description)
    }
}
