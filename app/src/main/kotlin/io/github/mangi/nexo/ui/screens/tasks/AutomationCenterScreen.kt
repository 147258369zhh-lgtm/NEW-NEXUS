package io.github.mangi.nexo.ui.screens.tasks

import io.github.mangi.nexo.ui.components.NexoSettingsTabs
import io.github.mangi.nexo.R
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.mutableIntStateOf
import android.content.Intent
import io.github.mangi.nexo.application.tasks.AutomationTaskActions
import io.github.mangi.nexo.application.tasks.AutomationTaskReads
import io.github.mangi.nexo.application.tasks.AutomationSetupChecks
import io.github.zhh_lgtm.nexo.ui.automation.AutomationCardChrome
import io.github.zhh_lgtm.nexo.ui.automation.AutomationWorkflowStepEditor
import io.github.zhh_lgtm.nexo.ui.automation.StepAction
import io.github.zhh_lgtm.nexo.ui.automation.StepEditorSkill
import io.github.zhh_lgtm.nexo.ui.automation.WorkflowStepDraft
import io.github.zhh_lgtm.nexo.ui.automation.AutomationEditorBasicsState
import io.github.zhh_lgtm.nexo.ui.automation.AutomationEditorChrome
import io.github.zhh_lgtm.nexo.ui.automation.AutomationEditorHeaderState
import io.github.zhh_lgtm.nexo.ui.automation.AutomationEditorMemoryOption
import io.github.zhh_lgtm.nexo.ui.automation.AutomationEditorMemoryState
import io.github.zhh_lgtm.nexo.ui.automation.AutomationEditorPreviewState
import io.github.zhh_lgtm.nexo.ui.automation.AutomationEditorQuickScheduleState
import io.github.zhh_lgtm.nexo.ui.automation.AutomationEditorSectionCard
import io.github.zhh_lgtm.nexo.ui.automation.AutomationEditorSetupCheckState
import io.github.zhh_lgtm.nexo.ui.automation.automationEditorBasicsItems
import io.github.zhh_lgtm.nexo.ui.automation.AutomationOverviewCard
import io.github.zhh_lgtm.nexo.ui.automation.AutomationOverviewCardState
import io.github.zhh_lgtm.nexo.ui.automation.AutomationTaskCard
import io.github.zhh_lgtm.nexo.ui.automation.AutomationTaskCardState
import io.github.mangi.nexo.ui.navigation.EntryBackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.core.content.ContextCompat
import io.github.mangi.nexo.fork.tasks.*
import io.github.mangi.nexo.ui.components.*
import io.github.mangi.nexo.ui.pages.providers.TagChip
import io.github.mangi.nexo.ui.pages.providers.TagChipTone
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate
import top.yukonga.miuix.kmp.basic.*
import io.github.mangi.nexo.ui.components.NexoSettingsCard as Card
import io.github.mangi.nexo.ui.components.NexoSettingsSmallTitle as SmallTitle
import io.github.mangi.nexo.ui.components.NexoTextButton as TextButton
import io.github.mangi.nexo.ui.components.NexoIconButton as IconButton
import io.github.mangi.nexo.ui.components.NexoTextField as TextField
import io.github.mangi.nexo.ui.components.NexoSettingsArrowPreference as ArrowPreference
import io.github.mangi.nexo.ui.components.NexoSettingsSwitchPreference as SwitchPreference
import io.github.mangi.nexo.ui.components.NexoSettingsDropdownPreference as OverlayDropdownPreference
import top.yukonga.miuix.kmp.preference.*
import top.yukonga.miuix.kmp.squircle.squircleSurface
import top.yukonga.miuix.kmp.theme.MiuixTheme
import java.time.ZoneId
import java.time.Instant
import java.time.format.DateTimeFormatter
import java.util.UUID
import io.github.mangi.nexo.ui.components.NexoWindowDialog as WindowDialog

internal enum class AutomationTriggerGroup(val label: String) {
    MANUAL("手动"),
    SCHEDULE("时间"),
    CONNECTION("连接"),
    DEVICE("设备"),
    LOCATION("位置"),
    FILE("文件"),
    TASK_CHAIN("任务链"),
}

internal fun automationTriggerGroup(type: AutomationTrigger): AutomationTriggerGroup = when (type) {
    AutomationTrigger.MANUAL -> AutomationTriggerGroup.MANUAL
    AutomationTrigger.CHARGING,
    AutomationTrigger.CHARGING_STOPPED,
    AutomationTrigger.NETWORK,
    AutomationTrigger.NETWORK_CONNECTED,
    AutomationTrigger.NETWORK_DISCONNECTED,
    AutomationTrigger.WIFI_CONNECTED,
    AutomationTrigger.WIFI_DISCONNECTED,
    AutomationTrigger.MOBILE_CONNECTED,
    AutomationTrigger.MOBILE_DISCONNECTED,
    AutomationTrigger.BLUETOOTH_CONNECTED,
    AutomationTrigger.BLUETOOTH_DISCONNECTED,
    AutomationTrigger.HEADSET_CONNECTED,
    AutomationTrigger.HEADSET_DISCONNECTED,
    AutomationTrigger.AIRPLANE_MODE_ON,
    AutomationTrigger.AIRPLANE_MODE_OFF,
    -> AutomationTriggerGroup.CONNECTION
    AutomationTrigger.UNLOCKED,
    AutomationTrigger.SCREEN_ON,
    AutomationTrigger.SCREEN_OFF,
    AutomationTrigger.BATTERY_ABOVE,
    AutomationTrigger.BATTERY_BELOW,
    AutomationTrigger.APP_START,
    AutomationTrigger.APP_OPENED,
    AutomationTrigger.BOOT,
    AutomationTrigger.STATE,
    -> AutomationTriggerGroup.DEVICE
    AutomationTrigger.LOCATION_ENTER, AutomationTrigger.LOCATION_EXIT -> AutomationTriggerGroup.LOCATION
    AutomationTrigger.FILE_CREATED, AutomationTrigger.FILE_CHANGED -> AutomationTriggerGroup.FILE
    AutomationTrigger.TASK_SUCCEEDED, AutomationTrigger.TASK_FAILED, AutomationTrigger.MEMORY_UPDATED -> AutomationTriggerGroup.TASK_CHAIN
}

private fun automationTriggerIcon(type: AutomationTrigger?): androidx.compose.ui.graphics.vector.ImageVector = when (type) {
    AutomationTrigger.CHARGING, AutomationTrigger.CHARGING_STOPPED -> Icons.Rounded.BatteryChargingFull
    AutomationTrigger.NETWORK, AutomationTrigger.NETWORK_CONNECTED, AutomationTrigger.NETWORK_DISCONNECTED,
    AutomationTrigger.WIFI_CONNECTED, AutomationTrigger.WIFI_DISCONNECTED,
    AutomationTrigger.MOBILE_CONNECTED, AutomationTrigger.MOBILE_DISCONNECTED,
    -> Icons.Rounded.Wifi
    AutomationTrigger.BLUETOOTH_CONNECTED, AutomationTrigger.BLUETOOTH_DISCONNECTED -> Icons.Rounded.Bluetooth
    AutomationTrigger.HEADSET_CONNECTED, AutomationTrigger.HEADSET_DISCONNECTED -> Icons.Rounded.Headset
    AutomationTrigger.AIRPLANE_MODE_ON, AutomationTrigger.AIRPLANE_MODE_OFF -> Icons.Rounded.AirplanemodeActive
    AutomationTrigger.UNLOCKED -> Icons.Rounded.LockOpen
    AutomationTrigger.SCREEN_ON -> Icons.Rounded.LightMode
    AutomationTrigger.SCREEN_OFF -> Icons.Rounded.DarkMode
    AutomationTrigger.BATTERY_ABOVE, AutomationTrigger.BATTERY_BELOW -> Icons.Rounded.BatteryAlert
    AutomationTrigger.LOCATION_ENTER, AutomationTrigger.LOCATION_EXIT -> Icons.Rounded.LocationOn
    AutomationTrigger.APP_START, AutomationTrigger.APP_OPENED -> Icons.Rounded.Apps
    AutomationTrigger.BOOT -> Icons.Rounded.RestartAlt
    AutomationTrigger.FILE_CREATED, AutomationTrigger.FILE_CHANGED -> Icons.Rounded.Folder
    AutomationTrigger.TASK_SUCCEEDED, AutomationTrigger.TASK_FAILED, AutomationTrigger.MEMORY_UPDATED -> Icons.Rounded.AccountTree
    AutomationTrigger.STATE -> Icons.Rounded.Tune
    AutomationTrigger.MANUAL, null -> Icons.Rounded.PlayCircle
}

internal data class AutomationConversationDraft(
    val prompt: String,
    val memorySubject: String?,
    val omittedAttachments: Boolean,
)

@Composable
internal fun AgentTaskCenterScreen(initialTaskId: String? = null, initialDraft: AutomationConversationDraft? = null, onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val reads = remember { AutomationTaskReads.center(context) }
    val definitions by reads.definitions.collectAsState(emptyList())
    val runs by reads.recentRuns.collectAsState(emptyList())
    val latestRuns by reads.latestRuns.collectAsState(emptyList())
    val attentionRuns by reads.attentionRuns.collectAsState(emptyList())
    val attention by reads.openAttention.collectAsState(emptyList())
    val reviewRuns by reads.reviewRuns.collectAsState(emptyList())
    val schedules by reads.schedules.collectAsState(emptyList())
    val triggers by reads.triggers.collectAsState(emptyList())
    var editing by remember { mutableStateOf<AgentTaskDefinitionEntity?>(null) }
    var creating by remember { mutableStateOf(initialDraft != null) }
    var showCreateChoice by remember { mutableStateOf(false) }
    var quickCreate by remember { mutableStateOf(initialDraft != null) }
    var conversationDraft by remember { mutableStateOf(initialDraft) }
    var consumedConversationDraft by remember { mutableStateOf(false) }
    var duplicate by remember { mutableStateOf(false) }
    var selectedAttention by remember { mutableStateOf<AgentTaskAttentionEntity?>(null) }
    var attentionInput by remember { mutableStateOf("") }
    var attentionBusy by remember { mutableStateOf(false) }
    var attentionError by remember { mutableStateOf<String?>(null) }
    var history by remember { mutableStateOf<AgentTaskRunEntity?>(null) }
    var pendingInitialTask by rememberSaveable(initialTaskId) { mutableStateOf(initialTaskId) }
    var message by remember { mutableStateOf("") }
    var monitor by remember { mutableStateOf(AutomationMonitorService.enabled(context)) }
    var maxConcurrentRuns by remember { mutableStateOf(AgentTaskSchedulerSettings.maxConcurrentRuns(context)) }
    val monitorRunning by AutomationMonitorService.running.collectAsState()
    fun action(block: suspend () -> Unit) { scope.launch { try { withContext(Dispatchers.IO) { block() } } catch (e: Exception) { message = e.message ?: "操作失败" } } }
    var category by rememberSaveable { mutableIntStateOf(0) }
    val taskListState = rememberLazyListState()
    val historyListState = rememberLazyListState()
    LaunchedEffect(definitions, pendingInitialTask) {
        pendingInitialTask?.let { id ->
            definitions.firstOrNull { it.id == id }?.let { task ->
                editing = task
                pendingInitialTask = null
            }
        }
    }
    if (creating || editing != null) {
        EntryBackHandler { creating = false; editing = null; quickCreate = false; consumedConversationDraft = conversationDraft != null; conversationDraft = null }
        AutomationEditorScreen(editing, duplicate, quickCreate, conversationDraft,
            onBack = { creating = false; editing = null; duplicate = false; quickCreate = false; consumedConversationDraft = conversationDraft != null; conversationDraft = null })
        return
    }
    if (consumedConversationDraft) {
        EntryBackHandler(onBack = onBack)
        LaunchedEffect(Unit) { onBack() }
        return
    }
    history?.let { run -> EntryBackHandler { history = null }; AutomationHistoryScreen(run) { history = null }; return }
    MiuixScaffoldPage("自动任务", onBack,
        listState = if (category == 0) taskListState else historyListState,
        aboveContent = { NexoSettingsTabs(listOf(stringResource(R.string.settings_tab_tasks),
            stringResource(R.string.settings_tab_history)), category, { category = it }) },
        actions = {
            io.github.mangi.nexo.ui.components.NexoGlassIconButton(
                onClick = { showCreateChoice = true },
                size = 38.dp,
                modifier = Modifier.padding(end = 6.dp),
            ) {
                io.github.mangi.nexo.ui.components.NexoSculptedIcon(
                    icon = Icons.Rounded.Add,
                    contentDescription = "创建自动任务",
                    tint = MiuixTheme.colorScheme.onSurface,
                    size = 20.dp,
                )
            }
        }) {
        item(key = "automation_overview") {
            AutomationOverviewCard(
                state = AutomationOverviewCardState(
                    enabledCount = definitions.count { it.enabled },
                    totalCount = definitions.size,
                    recentRuns = runs.size,
                    monitor = monitor,
                    monitorRunning = monitorRunning,
                    maxConcurrentRuns = maxConcurrentRuns,
                    concurrentRunRange = 1..AgentTaskSchedulerSettings.MAX_CONCURRENT_RUNS,
                ),
                chrome = AppAutomationCardChrome,
                onMonitorChange = { value ->
                    runCatching { AutomationMonitorService.setEnabled(context, value) }
                        .onSuccess { monitor = value }
                        .onFailure { message = it.message ?: "启动监听失败" }
                },
                onMaxConcurrentRunsChange = { value ->
                    maxConcurrentRuns = AgentTaskSchedulerSettings.setMaxConcurrentRuns(context, value)
                },
            )
        }
        if (message.isNotBlank()) item { AutomationMessage(message) }
        if (category == 0 && (attention.isNotEmpty() || reviewRuns.isNotEmpty())) {
            item(key = "attention_title") { SmallTitle("需要你处理 · ${attention.size + reviewRuns.size}") }
            attention.forEach { pending -> item(key = "attention:${pending.id}") {
                val taskTitle = attentionRuns.firstOrNull { it.id == pending.runId }?.let { run ->
                    definitions.firstOrNull { it.id == run.definitionId }?.title
                }
                Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(taskTitle ?: "自动任务", style = MiuixTheme.textStyles.body2, fontWeight = FontWeight.SemiBold,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(pending.title, style = MiuixTheme.textStyles.footnote1, color = StatusWarning,
                                maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                        TextButton(text = "处理", onClick = { selectedAttention = pending; attentionInput = ""; attentionError = null })
                    }
                }
            } }
            reviewRuns.forEach { run -> item(key = "review:${run.id}") {
                Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Text(definitions.firstOrNull { it.id == run.definitionId }?.title ?: "自动任务", style = MiuixTheme.textStyles.body1)
                        Text("远端结果待核对", color = StatusWarning)
                        run.errorMessage?.let { Text(it, style = MiuixTheme.textStyles.footnote1) }
                        TextButton(text = "查看并处理", onClick = { history = run })
                    }
                }
            } }
        }
        if (category == 0) item { SmallTitle("我的任务 · ${definitions.size}", modifier = Modifier.padding(start = 4.dp, bottom = 2.dp)) }
        if (category == 0 && definitions.isEmpty()) item { ListEmptyState(title = "创建第一个自动任务", summary = "时间、事件与多步骤流程", icon = Icons.Rounded.AccountTree) }
        if (category == 0) definitions.forEach { definition -> item(key = definition.id) {
            val taskTriggers = triggers.filter { it.definitionId == definition.id && it.enabled }
            val trigger = taskTriggers.firstOrNull()
            val schedule = schedules.firstOrNull { it.definitionId == definition.id }
            val spec = runCatching { AutomationSpec.parse(definition.policyJson) }.getOrNull()
            val parsedTrigger = trigger?.type?.let { runCatching { AutomationTrigger.valueOf(it) }.getOrNull() }
            val taskIcon = if (schedule != null) Icons.Rounded.Schedule else automationTriggerIcon(parsedTrigger)
            val latestRun = latestRuns.firstOrNull { it.definitionId == definition.id }
            val needsAttention = attentionRuns.any { it.definitionId == definition.id } ||
                reviewRuns.any { it.definitionId == definition.id }
            AutomationTaskCard(
                state = AutomationTaskCardState(
                    title = definition.title,
                    enabled = definition.enabled,
                    triggerLabel = (listOfNotNull(schedule?.let { scheduleLabel(it.kind) }) + taskTriggers.map {
                        runCatching { AutomationTrigger.valueOf(it.type).label }.getOrDefault("事件")
                    }).joinToString(" ＋ ").ifBlank { "手动" },
                    stepCount = spec?.steps?.size ?: 0,
                    prompt = definition.promptTemplate,
                    detail = trigger?.detail?.takeIf(String::isNotBlank),
                    nextRunTime = schedule?.takeIf { definition.enabled && !it.paused }?.nextRunAt?.let(::automationTime),
                    latestRunSummary = latestRun?.let { "${taskStateLabel(it.state)} · ${automationTime(it.createdAt)}" },
                    needsAttention = needsAttention,
                    icon = taskIcon,
                ),
                attentionColor = StatusWarning,
                chrome = AppAutomationCardChrome,
                onOpen = { editing = definition },
                onOpenRun = { latestRun?.let { history = it } },
                onToggle = { action { AutomationTaskActions.setEnabled(context, definition.id, !definition.enabled) } },
                onRun = { action { AutomationTaskActions.runNow(context, definition.id) } },
                onDuplicate = { duplicate = true; editing = definition },
            )
        } }
        if (category == 1) item { SmallTitle("最近运行 · ${runs.size}", modifier = Modifier.padding(start = 4.dp, bottom = 2.dp)) }
        if (category == 1 && runs.isEmpty()) item {
            ListEmptyState(title = "暂无运行记录", summary = "自动任务触发或手动执行后会在此显示状态与耗时", icon = Icons.Rounded.History)
        }
        if (category == 1 && runs.isNotEmpty()) {
            val recentList = runs.take(40)
            recentList.forEachIndexed { index, run ->
                item(key = run.id) {
                    NexoPreferenceGroupItem(
                        isFirst = index == 0,
                        isLast = index == recentList.lastIndex,
                    ) {
                        DetailListRow(
                            title = definitions.firstOrNull { it.id == run.definitionId }?.title ?: "任务记录",
                            subtitle = "${taskStateLabel(run.state)} · ${automationRunTimeSummary(run)}",
                            icon = Icons.Rounded.History,
                            tone = NexoIconTone.AUTOMATION,
                            preview = run.errorMessage,
                            onClick = { history = run },
                        )
                    }
                }
            }
        }
    }
    if (showCreateChoice) {
        WindowDialog(show = true, title = "创建自动任务", onDismissRequest = { showCreateChoice = false }) {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ArrowPreference(title = "快速创建", summary = "填写任务内容和执行时间", onClick = {
                    showCreateChoice = false; duplicate = false; quickCreate = true; creating = true
                })
                ArrowPreference(title = "完整配置", summary = "事件触发、多步骤与工具设置", onClick = {
                    showCreateChoice = false; duplicate = false; quickCreate = false; creating = true
                })
                TextButton(text = stringResource(R.string.action_cancel), onClick = { showCreateChoice = false })
            }
        }
    }
    selectedAttention?.let { pending ->
        WindowDialog(show = true, title = pending.title, onDismissRequest = { if (!attentionBusy) selectedAttention = null }) {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(pending.body, style = MiuixTheme.textStyles.body2)
                attentionError?.let { Text(it, color = MiuixTheme.colorScheme.error) }
                if (pending.kind == AgentTaskAttentionKind.MISSED_RUN_DECISION) {
                    Text("补跑会进入执行队列；跳过只关闭本次提醒。", style = MiuixTheme.textStyles.footnote1)
                    MiuixDialogActions(confirmText = "现在补跑", cancelText = "跳过", confirmEnabled = !attentionBusy,
                        onCancel = {
                            if (!attentionBusy) {
                                attentionBusy = true
                                scope.launch {
                                    try {
                                        if (AutomationTaskActions.cancelRun(context, pending.runId)) selectedAttention = null else attentionError = "任务状态已变化，请返回后重试。"
                                    } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
                                    catch (_: Exception) { attentionError = "无法处理，请重试。" }
                                    finally { attentionBusy = false }
                                }
                            }
                        },
                        onConfirm = {
                            if (!attentionBusy) {
                                attentionBusy = true
                                scope.launch {
                                    try {
                                        if (AutomationTaskActions.queueMissedRun(context, pending.runId)) {
                                            selectedAttention = null
                                        } else attentionError = "任务状态已变化，请返回后重试。"
                                    } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
                                    catch (_: Exception) { attentionError = "无法处理，请重试。" }
                                    finally { attentionBusy = false }
                                }
                            }
                        })
                } else {
                    TextField(value = attentionInput, onValueChange = { attentionInput = it },
                        label = if (pending.kind == AgentTaskAttentionKind.AUTH_REQUIRED)
                            "授权完成后说明如何继续" else "补充输入",
                        minLines = 3, maxLines = 6, modifier = Modifier.fillMaxWidth())
                    MiuixDialogActions(confirmText = "继续执行", confirmEnabled = attentionInput.isNotBlank() && !attentionBusy,
                        onCancel = { selectedAttention = null }, onConfirm = {
                            if (AutomationTaskActions.resumeWaiting(context, pending.runId, attentionInput)) {
                                selectedAttention = null
                                android.widget.Toast.makeText(context, "已提交继续执行，请在运行详情查看状态。", android.widget.Toast.LENGTH_SHORT).show()
                            } else attentionError = "任务正在处理或输入为空，请稍后重试。"
                        })
                }
            }
        }
    }
}

private object AppAutomationCardChrome : AutomationCardChrome {
    @Composable
    override fun Card(modifier: Modifier, insideMargin: PaddingValues, content: @Composable ColumnScope.() -> Unit) {
        io.github.mangi.nexo.ui.components.NexoSettingsCard(modifier = modifier, insideMargin = insideMargin, content = content)
    }

    @Composable
    override fun IconTile(icon: ImageVector, emphasized: Boolean, size: Dp, glyphSize: Dp) {
        NexoIconTile(icon, tone = if (emphasized) NexoIconTone.AUTOMATION else NexoIconTone.MODEL,
            size = size, glyphSize = glyphSize)
    }

    @Composable
    override fun StatusPill(text: String, positive: Boolean) {
        NexoStatusPill(text, tone = if (positive) NexoStatusTone.Positive else NexoStatusTone.Neutral)
    }

    @Composable
    override fun Action(text: String, icon: ImageVector, onClick: () -> Unit) {
        NexoCompactAction(text, icon = icon, onClick = onClick)
    }

    @Composable
    override fun MonitorSwitch(checked: Boolean, onCheckedChange: (Boolean) -> Unit, modifier: Modifier) {
        Switch(checked, onCheckedChange, colors = nexoGlassSwitchColors(), modifier = modifier)
    }

    @Composable
    override fun ConcurrentRunLimit(title: String, value: Int, range: IntRange, onChange: (Int) -> Unit) {
        AutomationNumber(title, value, range, onChange = onChange)
    }
}

@Composable
private fun AutomationEditorScreen(initial: AgentTaskDefinitionEntity?, duplicate: Boolean = false, quickCreate: Boolean = false,
    conversationDraft: AutomationConversationDraft? = null, onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var title by remember { mutableStateOf(initial?.title.orEmpty() + if (duplicate) " 副本" else "") }
    var prompt by remember { mutableStateOf(initial?.promptTemplate ?: conversationDraft?.prompt.orEmpty()) }
    var spec by remember { mutableStateOf(runCatching { AutomationSpec.parse(initial?.policyJson ?: "{}") }
        .getOrDefault(AutomationSpec()).let { if (initial == null) it.copy(memorySubject = conversationDraft?.memorySubject) else it }) }
    var timed by remember { mutableStateOf(initial == null && conversationDraft == null) }
    var scheduleKind by remember { mutableStateOf(AgentScheduleKind.DAILY) }
    var hour by remember { mutableIntStateOf(8) }; var minute by remember { mutableIntStateOf(0) }
    var interval by remember { mutableIntStateOf(60) }; var monthDay by remember { mutableIntStateOf(1) }
    var weekdays by remember { mutableIntStateOf(1) }
    var dayInterval by remember { mutableIntStateOf(1) }
    var dayAnchor by remember { mutableStateOf(java.time.LocalDate.now().toString()) }
    var dateMode by remember { mutableIntStateOf(0) }
    var dateFilter by remember { mutableIntStateOf(0) }
    var markedDates by remember { mutableStateOf("") }
    var excludedDates by remember { mutableStateOf("") }
    var holidayDates by remember { mutableStateOf("") }
    var makeupDates by remember { mutableStateOf("") }
    var missedPolicy by remember { mutableStateOf(MissedRunPolicy.RUN_ONCE) }
    var date by remember { mutableStateOf(java.time.LocalDate.now().plusDays(1).toString()) }
    var selectedEvents by remember { mutableStateOf(emptyMap<AutomationTrigger, AutomationTriggerEntity>()) }
    var trigger by remember { mutableStateOf(AutomationTrigger.MANUAL) }
    var locationRule by remember { mutableIntStateOf(if (spec.condition.location == null) 0 else if (spec.condition.outsideLocation) 2 else 1) }
    var areaLat by remember { mutableStateOf(spec.condition.location?.latitude?.toString().orEmpty()) }
    var areaLon by remember { mutableStateOf(spec.condition.location?.longitude?.toString().orEmpty()) }
    var areaRadius by remember { mutableIntStateOf(spec.condition.location?.radiusMeters ?: 300) }
    var triggerGroup by remember { mutableStateOf(AutomationTriggerGroup.MANUAL) }
    var source by remember { mutableStateOf("") }; var extension by remember { mutableStateOf("xlsx") }
    var dependencySourceIds by remember { mutableStateOf(emptyList<String>()) }
    var dependencyMode by remember { mutableStateOf(TaskDependencyConfig.Mode.ALL) }
    var batteryThreshold by remember { mutableIntStateOf(20) }
    var locationLatitude by remember { mutableStateOf("") }
    var locationLongitude by remember { mutableStateOf("") }
    var locationRadius by remember { mutableIntStateOf(300) }
    var cooldown by remember { mutableIntStateOf(900) }
    var installedApps by remember { mutableStateOf(emptyList<AutomationAppOption>()) }
    var usageAccess by remember { mutableStateOf(AutomationTriggers.hasUsageAccess(context)) }
    var locationGranted by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, android.Manifest.permission.ACCESS_FINE_LOCATION) == android.content.pm.PackageManager.PERMISSION_GRANTED ||
                ContextCompat.checkSelfPermission(context, android.Manifest.permission.ACCESS_COARSE_LOCATION) == android.content.pm.PackageManager.PERMISSION_GRANTED,
        )
    }
    var backgroundLocationGranted by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, android.Manifest.permission.ACCESS_BACKGROUND_LOCATION) == android.content.pm.PackageManager.PERMISSION_GRANTED)
    }
    var definitions by remember { mutableStateOf(emptyList<AgentTaskDefinitionEntity>()) }
    var editorReady by remember(initial?.id) { mutableStateOf(initial == null) }
    val memoryTargets by androidx.compose.runtime.produceState(emptyList<AutomationTaskReads.MemoryOption>(), context) {
        value = try { AutomationTaskReads.memoryOptions(context) }
        catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
        catch (_: Exception) { emptyList() }
    }
    var stepEdit by remember { mutableStateOf<WorkflowStep?>(null) }
    var message by remember { mutableStateOf("") }; var saving by remember { mutableStateOf(false) }
    var checkingSetup by remember { mutableStateOf(false) }
    var setupResult by remember { mutableStateOf<String?>(null) }
    var setupCheckVersion by remember { mutableIntStateOf(0) }
    var quickMode by rememberSaveable { mutableStateOf(quickCreate && initial == null) }
    var deleteConfirm by remember { mutableStateOf(false) }
    val actual = initial?.takeUnless { duplicate }
    fun triggerDraft() = AutomationTriggerEditorDraft.Draft(
        trigger = trigger,
        group = triggerGroup,
        source = source,
        extension = extension,
        cooldown = cooldown,
        dependencySourceIds = dependencySourceIds,
        dependencyMode = dependencyMode,
        batteryThreshold = batteryThreshold,
        locationLatitude = locationLatitude,
        locationLongitude = locationLongitude,
        locationRadius = locationRadius,
    )
    fun applyTriggerDraft(draft: AutomationTriggerEditorDraft.Draft) {
        trigger = draft.trigger
        triggerGroup = draft.group
        source = draft.source
        extension = draft.extension
        cooldown = draft.cooldown
        dependencySourceIds = draft.dependencySourceIds
        dependencyMode = draft.dependencyMode
        batteryThreshold = draft.batteryThreshold
        locationLatitude = draft.locationLatitude
        locationLongitude = draft.locationLongitude
        locationRadius = draft.locationRadius
    }
    fun readEvent(next: AutomationTrigger, event: AutomationTriggerEntity?) {
        applyTriggerDraft(AutomationTriggerEditorDraft.restore(next, event))
    }
    fun configuredEvent(): AutomationTriggerEntity {
        val eventSource = when (trigger) {
            AutomationTrigger.BATTERY_ABOVE, AutomationTrigger.BATTERY_BELOW -> batteryThreshold.toString()
            AutomationTrigger.TASK_SUCCEEDED, AutomationTrigger.TASK_FAILED ->
                TaskDependencyConfig(dependencySourceIds, dependencyMode).encode()
            AutomationTrigger.LOCATION_ENTER, AutomationTrigger.LOCATION_EXIT ->
                LocationAutomationConfig(locationLatitude.trim().toDoubleOrNull() ?: error("请输入有效纬度"),
                    locationLongitude.trim().toDoubleOrNull() ?: error("请输入有效经度"), locationRadius).encode()
            else -> source
        }
        AutomationTriggerConfig.validate(trigger, eventSource)
        if (trigger in setOf(AutomationTrigger.FILE_CREATED, AutomationTrigger.FILE_CHANGED)) require(source.isNotBlank()) { "请选择监控目录" }
        if (trigger == AutomationTrigger.APP_OPENED) require(AutomationTriggers.hasUsageAccess(context)) { "请先授予使用情况访问权限" }
        return AutomationTriggerEntity("", "", trigger.name, eventSource, extension, cooldown)
    }
    fun editEvent(next: AutomationTrigger) {
        if (next == trigger) return
        AutomationTriggerEditorDraft.switch(triggerDraft(), next, selectedEvents, ::configuredEvent)
            .onSuccess { switched ->
                selectedEvents = switched.selected
                applyTriggerDraft(switched.draft)
            }
            .onFailure { message = it.message ?: "当前事件条件填写不完整" }
    }
    LaunchedEffect(title, prompt, spec, timed, scheduleKind, hour, minute, interval, monthDay, weekdays, date, trigger, source, selectedEvents, dayInterval, dayAnchor, dateMode, dateFilter, markedDates,
        excludedDates, holidayDates, makeupDates, locationRule, areaLat, areaLon, areaRadius) {
        setupCheckVersion++
        setupResult = null
    }
    LaunchedEffect(initial?.id) {
        try {
        withContext(Dispatchers.IO) {
            val editor = AutomationTaskReads.editor(context, initial?.id, actual?.id)
            definitions = editor.definitions
            val schedule = editor.schedule
            val events = editor.events
            if (schedule != null) {
                timed = true; scheduleKind = schedule.kind; hour = schedule.localHour ?: 8; minute = schedule.localMinute ?: 0
                interval = (schedule.intervalMinutes ?: 60).toInt(); monthDay = schedule.monthDay ?: 1
                if (schedule.kind == AgentScheduleKind.ONCE) date = Instant.ofEpochMilli(schedule.startAt).atZone(ZoneId.of(schedule.timeZoneId)).toLocalDate().toString()
                weekdays = schedule.weekdaysMask ?: 1; missedPolicy = schedule.missedRunPolicy
                val calendar = schedule.toRule().calendar
                dateMode = when { calendar.explicitDates.isNotEmpty() -> 2; calendar.intervalDays != null -> 1; else -> 0 }
                dayInterval = calendar.intervalDays ?: 1
                dayAnchor = calendar.anchorDate?.toString() ?: java.time.LocalDate.now().toString()
                dateFilter = calendar.dayType.ordinal
                markedDates = calendar.explicitDates.sorted().joinToString(", ")
                excludedDates = calendar.excludedDates.sorted().joinToString(", ")
                holidayDates = calendar.holidayDates.sorted().joinToString(", ")
                makeupDates = calendar.workdayDates.sorted().joinToString(", ")
            } else if (initial != null) timed = false
            selectedEvents = events.associateBy { AutomationTrigger.valueOf(it.type) }
            events.firstOrNull()?.let { readEvent(AutomationTrigger.valueOf(it.type), it) }
        }
        editorReady = true
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            message = "无法读取任务设置，请返回重试。"
        }
    }
    val bluetoothPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (!granted) message = "未授予附近设备权限，蓝牙触发暂不可用"
    }
    val locationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { grants ->
        locationGranted = grants.values.any { it }
        if (grants.values.none { it }) message = "未授予位置权限，位置触发暂不可用"
    }
    val backgroundLocationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        backgroundLocationGranted = granted
        if (!granted) message = "未授予始终允许定位，锁屏后位置触发可能暂停"
    }
    val usageAccessLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        usageAccess = AutomationTriggers.hasUsageAccess(context)
    }
    LaunchedEffect(trigger, locationRule) {
        if (trigger == AutomationTrigger.APP_OPENED) {
            installedApps = withContext(Dispatchers.IO) { AutomationAppCatalog.launchableApps(context) }
            usageAccess = AutomationTriggers.hasUsageAccess(context)
        }
        if (trigger in setOf(AutomationTrigger.BLUETOOTH_CONNECTED, AutomationTrigger.BLUETOOTH_DISCONNECTED) &&
            ContextCompat.checkSelfPermission(context, android.Manifest.permission.BLUETOOTH_CONNECT) != android.content.pm.PackageManager.PERMISSION_GRANTED
        ) {
            bluetoothPermission.launch(android.Manifest.permission.BLUETOOTH_CONNECT)
        }
        if ((trigger in setOf(AutomationTrigger.LOCATION_ENTER, AutomationTrigger.LOCATION_EXIT) || locationRule != 0) &&
            !locationGranted
        ) {
            locationPermission.launch(arrayOf(android.Manifest.permission.ACCESS_COARSE_LOCATION, android.Manifest.permission.ACCESS_FINE_LOCATION))
        }
        backgroundLocationGranted = ContextCompat.checkSelfPermission(context, android.Manifest.permission.ACCESS_BACKGROUND_LOCATION) == android.content.pm.PackageManager.PERMISSION_GRANTED
    }
    val folderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) runCatching {
            context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            source = uri.toString()
        }.onFailure { message = "目录授权失败：${it.javaClass.simpleName}" }
    }
    val selectedStep = stepEdit
    if (selectedStep != null) {
        EntryBackHandler { stepEdit = null }
        WorkflowStepEditor(selectedStep, onBack = { stepEdit = null }, onSave = { step ->
            val index = spec.steps.indexOfFirst { it.id == step.id }
            spec = spec.copy(steps = if (index < 0) spec.steps + step else spec.steps.toMutableList().also { it[index] = step })
            stepEdit = null
        })
        return
    }
    fun parseDates(raw: String): Set<java.time.LocalDate> = raw.split(Regex("[,，;；\\s]+")).filter(String::isNotBlank)
        .mapTo(linkedSetOf()) { java.time.LocalDate.parse(it) }
    fun scheduleRule(now: Long): AgentScheduleRule {
        if (scheduleKind == AgentScheduleKind.WEEKLY) require(weekdays != 0) { "每周任务至少选择一个执行日" }
        return AgentScheduleRule(
            scheduleKind,
            startAt = if (scheduleKind == AgentScheduleKind.ONCE) java.time.LocalDate.parse(date)
                .atTime(hour, minute).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
                .also { require(it > now) { "请选择未来的执行时间" } } else now,
            intervalMinutes = if (scheduleKind == AgentScheduleKind.INTERVAL) interval.toLong()
                .also { require(it >= 15) { "间隔至少 15 分钟" } } else null,
            localHour = hour, localMinute = minute, weekdaysMask = weekdays,
            timeZoneId = ZoneId.systemDefault().id, monthDay = monthDay,
            calendar = if (scheduleKind == AgentScheduleKind.DAILY) AgentScheduleCalendar(
                intervalDays = dayInterval.takeIf { dateMode == 1 },
                anchorDate = if (dateMode == 1) java.time.LocalDate.parse(dayAnchor) else null,
                explicitDates = if (dateMode == 2) parseDates(markedDates).also { require(it.isNotEmpty()) { "至少填写一个执行日" } } else emptySet(),
                excludedDates = parseDates(excludedDates),
                dayType = AgentScheduleDayType.entries[dateFilter],
                workdayDates = if (dateFilter != 0) parseDates(makeupDates) else emptySet(),
                holidayDates = if (dateFilter != 0) parseDates(holidayDates) else emptySet(),
            ) else AgentScheduleCalendar(),
        )
    }
    fun save() {
        if (saving) return
        saving = true
        scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    val now = System.currentTimeMillis()
                    val rule = if (timed) scheduleRule(now) else null
                    val condition = spec.condition.copy(any = false,
                        location = if (locationRule == 0) null else LocationAutomationConfig(
                            areaLat.trim().toDoubleOrNull() ?: error("请输入区域纬度"),
                            areaLon.trim().toDoubleOrNull() ?: error("请输入区域经度"), areaRadius),
                        outsideLocation = locationRule == 2)
                    val chosen = AutomationTriggerEditorDraft.mergeForSave(triggerDraft(), selectedEvents, ::configuredEvent)
                    val events = if (chosen.isEmpty() && rule == null && condition != AutomationCondition())
                        listOf(AutomationTriggerEntity("", "", AutomationTrigger.STATE.name)) else chosen
                    AutomationTaskActions.save(context, actual, title, prompt, spec.copy(condition = condition), events.firstOrNull(), rule,
                        initial?.runKind ?: AgentTaskRunKind.CHAT, initial?.targetId ?: "default", missedPolicy, events.drop(1))
                }
                onBack()
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (e: Exception) { message = e.message ?: "保存失败" }
            finally { saving = false }
        }
    }
    fun checkCurrentSetup() {
        checkingSetup = true
        setupResult = null
        val checkVersion = setupCheckVersion
        val currentTitle = title
        val currentPrompt = prompt
        val currentSpec = spec
        val currentTarget = initial?.targetId ?: "default"
        val currentKind = initial?.runKind ?: AgentTaskRunKind.CHAT
        scope.launch {
            val result = try {
                withContext(Dispatchers.IO) {
                    val issues = AutomationSetupChecks.inspect(context, currentTitle, currentPrompt, currentSpec,
                        currentKind, currentTarget) { subject -> memoryTargets.any { "${it.type}:${it.id}" == subject } }
                    if (issues.isEmpty()) "基础配置已检查；实际连接、任务条件和授权以运行时为准。" else issues.joinToString("；") { issue ->
                        when (issue) {
                            AutomationSetupChecks.Issue.MissingInput -> "请填写任务名称与目标"
                            is AutomationSetupChecks.Issue.Model -> "请检查 ${issue.target} 的模型与登录配置"
                            AutomationSetupChecks.Issue.RemoteAgent -> "远端 Agent 不存在或已停用"
                            AutomationSetupChecks.Issue.Room -> "会议室不可用"
                            AutomationSetupChecks.Issue.Memory -> "记忆来源不可用，请重新选择"
                        }
                    }
                }
            } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
            catch (_: Exception) { "检查暂不可用，请稍后重试。" }
            if (checkVersion == setupCheckVersion) setupResult = result
            checkingSetup = false
        }
    }
    var editorCategory by rememberSaveable(actual?.id) { mutableIntStateOf(0) }
    val basicsScroll = rememberLazyListState()
    val triggersScroll = rememberLazyListState()
    val stepsScroll = rememberLazyListState()
    val toolsScroll = rememberLazyListState()
    MiuixScaffoldPage(if (actual == null) "创建自动任务" else "编辑自动任务", onBack,
        listState = listOf(basicsScroll, triggersScroll, stepsScroll, toolsScroll)[editorCategory],
        aboveContent = {
            Column {
                if (!quickMode) NexoSettingsTabs(listOf(stringResource(R.string.settings_tab_basics),
                    stringResource(R.string.settings_tab_triggers), stringResource(R.string.settings_tab_steps),
                    stringResource(R.string.settings_tab_tools)), editorCategory, { editorCategory = it })
                if (message.isNotBlank()) AutomationMessage(message)
            }
        }, actions = {
        IconButton(enabled = !saving && editorReady, onClick = ::save) { if (saving) InfiniteProgressIndicator(size = 20.dp) else Icon(Icons.Rounded.Check, "保存任务") }
    }, overlay = {
        WindowDialog(
            show = deleteConfirm,
            title = "删除自动任务",
            summary = "“${title.ifBlank { "未命名任务" }}”及运行记录将被删除，此操作无法撤销。",
            onDismissRequest = { deleteConfirm = false },
        ) {
            MiuixDialogActions(confirmText = "删除", destructive = true, onCancel = { deleteConfirm = false }, onConfirm = {
                scope.launch { try { withContext(Dispatchers.IO) { AutomationTaskActions.delete(context, actual!!.id) }; onBack() }
                    catch (e: Exception) { deleteConfirm = false; message = e.message ?: "删除失败" } }
            })
        }
    }) {
        if (editorCategory == 0) automationEditorBasicsItems(
            quickMode = quickMode,
            chrome = AppAutomationEditorChrome,
            header = {
                AutomationEditorHeaderState(
                    title = title.ifBlank { if (actual == null) "新的自动任务" else "自动任务" },
                    timed = timed,
                    stepCount = spec.steps.size,
                )
            },
            basics = {
                AutomationEditorBasicsState(
                    title = title,
                    prompt = prompt,
                    memory = if (initial?.runKind in setOf(AgentTaskRunKind.MEETING, AgentTaskRunKind.A2A)) null else
                        AutomationEditorMemoryState(
                            options = memoryTargets.map { subject ->
                                AutomationEditorMemoryOption(
                                    key = "${subject.type}:${subject.id}",
                                    label = "${if (subject.type == "meeting") "会议室" else "会话"} · ${subject.title}",
                                )
                            },
                            selectedKey = spec.memorySubject,
                        ),
                    fromConversation = conversationDraft != null,
                    omittedAttachments = conversationDraft?.omittedAttachments == true,
                )
            },
            quickSchedule = { AutomationEditorQuickScheduleState(timed, hour, minute) },
            preview = {
                val now = System.currentTimeMillis()
                val preview = if (timed) runCatching {
                    val rule = scheduleRule(now)
                    val times = mutableListOf<Long>()
                    var cursor = maxOf(now - 1, rule.startAt - 1)
                    repeat(3) {
                        val next = TaskScheduleCalculator.nextOccurrence(rule, cursor)
                        if (next != null) { times += next; cursor = next }
                    }
                    times
                } else null
                val whenText = when {
                    !timed && selectedEvents.isNotEmpty() -> selectedEvents.keys.joinToString(" ＋ ") { it.label }
                    !timed && (spec.condition != AutomationCondition() || locationRule != 0) -> "全部状态条件满足时触发"
                    !timed -> "手动运行"
                    preview?.isFailure == true -> "执行时间尚未设置完整"
                    selectedEvents.isNotEmpty() -> "时间 ＋ ${selectedEvents.keys.joinToString(" ＋ ") { it.label }}"
                    else -> "按${scheduleLabel(scheduleKind)}计划运行"
                }
                AutomationEditorPreviewState(whenText, title, prompt, spec.steps.size,
                    preview?.getOrNull()?.takeIf { it.isNotEmpty() }?.joinToString("、") { automationTime(it) })
            },
            setupCheck = { AutomationEditorSetupCheckState(checkingSetup, editorReady, setupResult) },
            attentionColor = StatusWarning,
            onTitleChange = { title = it },
            onPromptChange = { prompt = it },
            onMemoryChange = { spec = spec.copy(projectId = null, memorySubject = it) },
            onTimedChange = { timed = it },
            onTimeChange = { h, m -> hour = h; minute = m },
            onMoreSettings = { quickMode = false },
            onCheckSetup = ::checkCurrentSetup,
        )
        if (editorCategory == 1) item(key = "editor_trigger") {
            AutomationSectionCard("触发条件", if (timed) Icons.Rounded.Schedule else Icons.Rounded.Bolt) {
                SwitchPreference(title = "时间计划", checked = timed, onCheckedChange = { timed = it })
                if (timed) {
                    AutomationCycleSelector(
                        selected = scheduleKind,
                        onSelect = { scheduleKind = it },
                    )
                    if (scheduleKind == AgentScheduleKind.INTERVAL) {
                        AutomationNumber("间隔分钟", interval, 15..10080) { interval = it }
                    } else {
                        if (scheduleKind == AgentScheduleKind.ONCE) AutomationField(date, { date = it }, "执行日期（YYYY-MM-DD）")
                        AutomationTimeWheelPicker(
                            hour = hour,
                            minute = minute,
                            onTimeChange = { h, m -> hour = h; minute = m },
                        )
                        if (scheduleKind == AgentScheduleKind.WEEKLY) {
                            AutomationWeekdaySelector(
                                weekdays = weekdays,
                                onChange = { weekdays = it },
                            )
                        }
                        if (scheduleKind == AgentScheduleKind.MONTHLY) {
                            AutomationNumber("每月日期", monthDay, 1..31) { monthDay = it }
                        }
                    }
                    if (scheduleKind == AgentScheduleKind.DAILY) {
                        OverlayDropdownPreference(title = "日期规则", items = listOf("每天", "每隔几天", "指定多个日期"),
                            selectedIndex = dateMode, onSelectedIndexChange = { dateMode = it })
                        if (dateMode == 1) {
                            AutomationNumber("每隔几天", dayInterval, 1..3650) { dayInterval = it }
                            AutomationField(dayAnchor, { dayAnchor = it }, "起算日期（YYYY-MM-DD）")
                        }
                        if (dateMode == 2) AutomationField(markedDates, { markedDates = it }, "执行日期（逗号分隔）")
                        OverlayDropdownPreference(title = "日期筛选", items = listOf("不限", "仅工作日", "仅休息日"),
                            selectedIndex = dateFilter, onSelectedIndexChange = { dateFilter = it })
                        if (dateFilter != 0) {
                            AutomationField(holidayDates, { holidayDates = it }, "节假日（逗号分隔的日期）")
                            AutomationField(makeupDates, { makeupDates = it }, "补班日（逗号分隔的日期）")
                            Text("默认按周一至周五；法定放假和调休日期可在上方补充。",
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp), style = MiuixTheme.textStyles.footnote2)
                        }
                        AutomationField(excludedDates, { excludedDates = it }, "排除日期（逗号分隔，可留空）")
                    }
                    OverlayDropdownPreference(
                        title = "错过执行时",
                        items = listOf("跳过", "补执行一次", "询问我"),
                        selectedIndex = missedPolicy.ordinal,
                        onSelectedIndexChange = { missedPolicy = MissedRunPolicy.entries[it] },
                    )
                }
            }
        }
        if (editorCategory == 1) item(key = "editor_events") {
            AutomationSectionCard("事件触发 · 都要满足", Icons.Rounded.Bolt, trailing = "${selectedEvents.size} 项") {
                if (selectedEvents.isNotEmpty()) FlowRow(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    selectedEvents.keys.forEach { type ->
                        NexoChoiceChip(text = type.label, selected = type == trigger, onClick = { editEvent(type) })
                    }
                }
                FlowRow(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    AutomationTriggerGroup.entries.filterNot { it == AutomationTriggerGroup.SCHEDULE || it == AutomationTriggerGroup.MANUAL }.forEach { group ->
                        NexoChoiceChip(
                            text = group.label,
                            selected = triggerGroup == group,
                            onClick = {
                                AutomationTrigger.entries.firstOrNull { automationTriggerGroup(it) == group && it != AutomationTrigger.STATE }?.let(::editEvent)
                            },
                        )
                    }
                }
                val choices = AutomationTrigger.entries.filter { automationTriggerGroup(it) == triggerGroup && it != AutomationTrigger.STATE }
                OverlayDropdownPreference(
                    title = triggerGroup.label,
                    items = choices.map { it.label },
                    selectedIndex = choices.indexOf(trigger).coerceAtLeast(0),
                    onSelectedIndexChange = { index ->
                        choices.getOrNull(index)?.let(::editEvent)
                    },
                )
                if (trigger in setOf(AutomationTrigger.FILE_CREATED, AutomationTrigger.FILE_CHANGED)) {
                    DetailListRow(
                        "监控目录",
                        if (source.isBlank()) "尚未指定" else android.net.Uri.parse(source).lastPathSegment.orEmpty(),
                        Icons.Rounded.FolderOpen,
                        onClick = { folderPicker.launch(null) },
                    )
                    AutomationField(extension, { extension = it.trim().removePrefix(".").lowercase() }, "扩展名，留空匹配全部")
                }
                if (trigger in setOf(AutomationTrigger.BATTERY_ABOVE, AutomationTrigger.BATTERY_BELOW)) {
                    AutomationNumber("电量阈值 %", batteryThreshold, 1..100, 5) { batteryThreshold = it }
                }
                if (trigger in setOf(AutomationTrigger.LOCATION_ENTER, AutomationTrigger.LOCATION_EXIT)) {
                    AutomationLocationSelectorCard(
                        latitude = locationLatitude,
                        longitude = locationLongitude,
                        radiusMeters = locationRadius,
                        locationGranted = locationGranted,
                        onRequestPermission = {
                            locationPermission.launch(
                                arrayOf(
                                    android.Manifest.permission.ACCESS_COARSE_LOCATION,
                                    android.Manifest.permission.ACCESS_FINE_LOCATION,
                                ),
                            )
                        },
                        onLocationChange = { newLat, newLon, newRadius ->
                            locationLatitude = newLat
                            locationLongitude = newLon
                            locationRadius = newRadius
                        },
                        onMessage = { message = it },
                    )
                    if (locationGranted && !backgroundLocationGranted) {
                        DetailListRow(
                            "后台定位",
                            "允许始终使用位置",
                            Icons.Rounded.LocationOn,
                            onClick = { backgroundLocationPermission.launch(android.Manifest.permission.ACCESS_BACKGROUND_LOCATION) },
                        )
                    }
                }
                if (trigger in setOf(AutomationTrigger.TASK_SUCCEEDED, AutomationTrigger.TASK_FAILED)) {
                    TaskDependencyPicker(
                        definitions = definitions,
                        selectedIds = dependencySourceIds,
                        mode = dependencyMode,
                        onSelectedIdsChange = { dependencySourceIds = it },
                        onModeChange = { dependencyMode = it },
                    )
                }
                if (trigger == AutomationTrigger.APP_OPENED) {
                    val appItems = installedApps.map { "${it.label} · ${it.packageName}" }
                    OverlayDropdownPreference(
                        title = "目标应用",
                        items = if (appItems.isEmpty()) listOf("正在读取应用") else appItems,
                        selectedIndex = installedApps.indexOfFirst { it.packageName == source }.coerceAtLeast(0),
                        onSelectedIndexChange = { installedApps.getOrNull(it)?.let { app -> source = app.packageName } },
                    )
                    if (!usageAccess) {
                    DetailListRow(
                        "使用情况访问",
                        "授予后才能监听应用打开",
                        Icons.Rounded.Security,
                        onClick = {
                            val target = Intent(
                                android.provider.Settings.ACTION_USAGE_ACCESS_SETTINGS,
                                android.net.Uri.parse("package:${context.packageName}"),
                            )
                            runCatching { usageAccessLauncher.launch(target) }.onFailure {
                                usageAccessLauncher.launch(Intent(android.provider.Settings.ACTION_USAGE_ACCESS_SETTINGS))
                            }
                        },
                    )
                    }
                }
                if (trigger == AutomationTrigger.BLUETOOTH_CONNECTED || trigger == AutomationTrigger.BLUETOOTH_DISCONNECTED) {
                    AutomationField(source, { source = it.take(248) }, "设备地址或名称（留空匹配任意设备）")
                }
                if (trigger != AutomationTrigger.MANUAL) {
                    SwitchPreference(title = "选用这项事件", checked = trigger in selectedEvents, onCheckedChange = { enabled ->
                        AutomationTriggerEditorDraft.setSelected(triggerDraft(), selectedEvents, enabled, ::configuredEvent)
                            .onSuccess { selectedEvents = it; message = "" }
                            .onFailure { message = it.message ?: "请先填完这项事件" }
                    })
                    AutomationNumber("冷却秒数", cooldown, 60..86400, 60) { cooldown = it }
                    AutomationNumber("每日事件运行上限", spec.maxEventRunsPerDay, 1..200) { spec = spec.copy(maxEventRunsPerDay = it) }
                }
            }
        }
        if (editorCategory == 1) item(key = "editor_conditions") {
            AutomationSectionCard("状态触发 · 都要满足", Icons.Rounded.Tune) {
                OverlayDropdownPreference(title = "所在区域", items = listOf("不限", "区域内", "区域外"),
                    selectedIndex = locationRule, onSelectedIndexChange = { locationRule = it })
                if (locationRule != 0) {
                    AutomationLocationSelectorCard(
                        latitude = areaLat,
                        longitude = areaLon,
                        radiusMeters = areaRadius,
                        locationGranted = locationGranted,
                        onRequestPermission = {
                            locationPermission.launch(
                                arrayOf(
                                    android.Manifest.permission.ACCESS_COARSE_LOCATION,
                                    android.Manifest.permission.ACCESS_FINE_LOCATION,
                                ),
                            )
                        },
                        onLocationChange = { newLat, newLon, newRadius ->
                            areaLat = newLat
                            areaLon = newLon
                            areaRadius = newRadius
                        },
                        onMessage = { message = it },
                    )
                }
                if (!locationGranted && spec.condition.usesWifiName())
                    DetailListRow("授权 Wi-Fi 名称读取", "系统可能要求位置权限", Icons.Rounded.LocationOn,
                        onClick = { locationPermission.launch(arrayOf(android.Manifest.permission.ACCESS_COARSE_LOCATION, android.Manifest.permission.ACCESS_FINE_LOCATION)) })
                if (locationGranted && !backgroundLocationGranted && (locationRule != 0 || spec.condition.usesWifiName()))
                    DetailListRow("后台定位", "锁屏执行所需；由系统单独授权", Icons.Rounded.LocationOn,
                        onClick = { backgroundLocationPermission.launch(android.Manifest.permission.ACCESS_BACKGROUND_LOCATION) })
                AutomationField(spec.condition.wifiSsid.orEmpty(), { spec = spec.copy(condition = spec.condition.copy(wifiSsid = it.takeIf(String::isNotBlank))) },
                    "指定 Wi-Fi 名称（留空不限）", 1)
                AutomationConditionEditor(spec.condition, showGroups = false) { spec = spec.copy(condition = it) }
            }
        }
        if (editorCategory == 2) item(key = "editor_flow") {
            AutomationSectionCard("执行流程", Icons.Rounded.AccountTree, trailing = "${spec.steps.size} 步") {
                if (spec.steps.isEmpty()) {
                    Text(
                        "还没有步骤",
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 18.dp),
                        style = MiuixTheme.textStyles.footnote1,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                }
                spec.steps.forEachIndexed { index, step ->
                    AutomationWorkflowStepRow(
                        index = index,
                        step = step,
                        canMoveUp = index > 0,
                        canMoveDown = index < spec.steps.lastIndex,
                        onOpen = { stepEdit = step },
                        onMoveUp = {
                            spec = spec.copy(steps = spec.steps.toMutableList().also { java.util.Collections.swap(it, index, index - 1) })
                        },
                        onMoveDown = {
                            spec = spec.copy(steps = spec.steps.toMutableList().also { java.util.Collections.swap(it, index, index + 1) })
                        },
                        onDelete = { spec = spec.copy(steps = spec.steps.filterNot { it.id == step.id }) },
                    )
                }
                DetailListRow(
                    "添加步骤",
                    "Agent、Skill、条件、等待或通知",
                    Icons.Rounded.Add,
                    onClick = {
                        if (spec.steps.size < 20) {
                            stepEdit = WorkflowStep(UUID.randomUUID().toString(), WorkflowStepKind.AGENT, "执行任务")
                        } else {
                            message = "最多 20 步"
                        }
                    },
                )
                AutomationNumber("流程总超时（秒）", spec.timeoutSeconds, 10..540, 30) { spec = spec.copy(timeoutSeconds = it) }
            }
        }
        if (editorCategory == 3) item(key = "editor_tools") {
            AutomationSectionCard("工具范围", Icons.Rounded.Extension) {
                AutomationTaskReads.toolGroups.forEach { (name, patterns) ->
                    val policy = io.github.zhh_lgtm.nexo.toolpermissions.AgentToolPolicy(spec.allowedTools, spec.disallowedTools)
                    SwitchPreference(
                        title = name,
                        checked = patterns.all(policy::isAllowed),
                        onCheckedChange = { allowed ->
                            spec = spec.copy(disallowedTools = if (allowed) spec.disallowedTools - patterns.toSet() else (spec.disallowedTools + patterns).distinct())
                        },
                    )
                }
            }
        }
        if (editorCategory == 0) item(key = "editor_quiet_progress") {
            AutomationSectionCard("运行提示", Icons.Rounded.Schedule) {
                SwitchPreference(
                    title = "静默运行",
                    summary = "隐藏普通进度提示；系统必需的通知、任务提醒、失败和审批仍保留。",
                    checked = spec.quietProgress,
                    onCheckedChange = { spec = spec.copy(quietProgress = it) },
                )
            }
        }
        if (editorCategory == 0) item(key = "editor_actions") {
            Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) {
                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
                    TextButton(
                        text = if (saving) "正在保存" else "保存任务",
                        enabled = !saving,
                        onClick = ::save,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (actual != null) {
                        TextButton(
                            text = "删除任务",
                            enabled = !saving,
                            onClick = { deleteConfirm = true },
                            modifier = Modifier.fillMaxWidth(),
                            colors = ButtonDefaults.textButtonColors(),
                        )
                    }
                }
            }
        }
    }
}

private object AppAutomationEditorChrome : AutomationEditorChrome {
    @Composable
    override fun Card(modifier: Modifier, content: @Composable ColumnScope.() -> Unit) {
        io.github.mangi.nexo.ui.components.NexoSettingsCard(modifier = modifier, content = content)
    }

    @Composable
    override fun IconTile(icon: ImageVector) = NexoIconTile(icon, tone = NexoIconTone.AUTOMATION)

    @Composable
    override fun HeaderIconTile(icon: ImageVector, size: Dp, glyphSize: Dp) =
        NexoIconTile(icon, tone = NexoIconTone.AUTOMATION, size = size, glyphSize = glyphSize)

    @Composable
    override fun StatusPill(text: String) = NexoStatusPill(text)

    @Composable
    override fun Field(value: String, onChange: (String) -> Unit, label: String, lines: Int) =
        AutomationField(value, onChange, label, lines)

    @Composable
    override fun Dropdown(title: String, items: List<String>, selectedIndex: Int, onSelect: (Int) -> Unit) =
        OverlayDropdownPreference(title = title, items = items, selectedIndex = selectedIndex, onSelectedIndexChange = onSelect)

    @Composable
    override fun ScheduleSwitch(title: String, summary: String, checked: Boolean, onChange: (Boolean) -> Unit) =
        SwitchPreference(title = title, summary = summary, checked = checked, onCheckedChange = onChange)

    @Composable
    override fun TimeWheel(hour: Int, minute: Int, onChange: (Int, Int) -> Unit) =
        AutomationTimeWheelPicker(hour = hour, minute = minute, onTimeChange = onChange)

    @Composable
    override fun Action(title: String, summary: String, enabled: Boolean, onClick: () -> Unit) =
        ArrowPreference(title = title, summary = summary, enabled = enabled, onClick = onClick)
}

@Composable
private fun AutomationSectionCard(
    title: String,
    icon: ImageVector,
    trailing: String? = null,
    content: @Composable ColumnScope.() -> Unit,
) = AutomationEditorSectionCard(title, icon, AppAutomationEditorChrome, trailing, content)

@Composable
private fun AutomationWorkflowStepRow(
    index: Int,
    step: WorkflowStep,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    onOpen: () -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onDelete: () -> Unit,
) {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 3.dp)
            .nexoGlassSurface(cornerRadius = 14.dp, shadowElevation = 1.5.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().clickable(onClick = onOpen).padding(horizontal = 16.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                modifier = Modifier.size(28.dp).squircleSurface(MiuixTheme.colorScheme.primary.copy(alpha = .10f), 9.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    "${index + 1}",
                    style = MiuixTheme.textStyles.footnote1,
                    fontWeight = FontWeight.SemiBold,
                    color = MiuixTheme.colorScheme.primary,
                )
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    step.title.ifBlank { step.kind.label },
                    style = MiuixTheme.textStyles.body2,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    "${step.kind.label} · ${step.repeats} 次 · ${step.failure.label}",
                    style = MiuixTheme.textStyles.footnote1,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Icon(Icons.Rounded.ChevronRight, contentDescription = "编辑步骤", tint = MiuixTheme.colorScheme.onSurfaceVariantSummary, modifier = Modifier.size(18.dp))
        }
        HorizontalDivider(color = MiuixTheme.colorScheme.dividerLine.copy(alpha = .45f))
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.End,
        ) {
            AutomationCompactIconButton(Icons.Rounded.ArrowUpward, "上移步骤", canMoveUp, onMoveUp)
            AutomationCompactIconButton(Icons.Rounded.ArrowDownward, "下移步骤", canMoveDown, onMoveDown)
            AutomationCompactIconButton(Icons.Rounded.DeleteOutline, "删除步骤", true, onDelete, danger = true)
        }
    }
}

@Composable
private fun AutomationCompactIconButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    description: String,
    enabled: Boolean,
    onClick: () -> Unit,
    danger: Boolean = false,
) {
    val tint = when {
        !enabled -> MiuixTheme.colorScheme.disabledOnSecondaryVariant
        danger -> MiuixTheme.colorScheme.error
        else -> MiuixTheme.colorScheme.onSurfaceVariantSummary
    }
    NexoGlassIconButton(
        onClick = onClick,
        enabled = enabled,
        size = 36.dp,
        cornerRadius = 11.dp,
        elevated = false,
        accent = if (danger) MiuixTheme.colorScheme.error else MiuixTheme.colorScheme.primary,
        modifier = Modifier.padding(horizontal = 2.dp),
    ) {
        NexoSculptedIcon(icon = icon, contentDescription = description, tint = tint, size = 18.dp)
    }
}

internal fun WorkflowStep.toEditorDraft() = WorkflowStepDraft(
    kind = StepAction.valueOf(kind.name), title = title, prompt = prompt, target = target, skillId = skillId,
    waitSeconds = waitSeconds, conditions = conditions, skipOnFalse = skipOnFalse, repeats = repeats,
    retries = retries, timeoutSeconds = timeoutSeconds, failureIndex = failure.ordinal, loopIndex = loopMode.ordinal,
)

internal fun WorkflowStep.withEditorDraft(draft: WorkflowStepDraft<AutomationCondition>) = copy(
    kind = WorkflowStepKind.valueOf(draft.kind.name), title = draft.title, prompt = draft.prompt,
    target = draft.target, skillId = draft.skillId, waitSeconds = draft.waitSeconds, conditions = draft.conditions,
    skipOnFalse = draft.skipOnFalse, repeats = draft.repeats, retries = draft.retries, timeoutSeconds = draft.timeoutSeconds,
    failure = WorkflowFailure.entries[draft.failureIndex], loopMode = WorkflowLoopMode.entries[draft.loopIndex],
)

private val stepKindLabels = WorkflowStepKind.entries.associate { StepAction.valueOf(it.name) to it.label }
private val stepLoopLabels = WorkflowLoopMode.entries.map { it.label }
private val stepFailureLabels = WorkflowFailure.entries.map { it.label }

@Composable
private fun WorkflowStepEditor(initial: WorkflowStep, onBack: () -> Unit, onSave: (WorkflowStep) -> Unit) {
    val context = LocalContext.current
    var skills by remember { mutableStateOf(emptyList<StepEditorSkill>()) }
    LaunchedEffect(Unit) {
        skills = withContext(Dispatchers.IO) { AutomationTaskReads.enabledSkills(context).map { StepEditorSkill(it.id, it.name) } }
    }
    AutomationWorkflowStepEditor(
        initial = remember(initial) { initial.toEditorDraft() }, skills = skills,
        kindLabels = stepKindLabels, loopLabels = stepLoopLabels, fixedLoopIndex = WorkflowLoopMode.COUNT.ordinal,
        failureLabels = stepFailureLabels, chrome = AppAutomationEditorChrome,
        validate = { draft -> initial.withEditorDraft(draft).also { AutomationSpec(listOf(it)).validate() } },
        onSave = onSave,
        page = { onCommit, content ->
            MiuixScaffoldPage("编辑步骤", onBack, actions = {
                IconButton(onClick = onCommit) { Icon(Icons.Rounded.Check, "保存步骤") }
            }, content = content)
        },
        number = { label, value, range, delta, change -> AutomationNumber(label, value, range, delta, change) },
        condition = { value, change -> AutomationConditionEditor(value, onChange = change) },
        notice = { AutomationMessage(it) },
    )
}

@Composable
internal fun AutomationConditionEditor(value: AutomationCondition, showGroups: Boolean = true, onChange: (AutomationCondition) -> Unit) {
    val options = listOf(null, true, false)
    OverlayDropdownPreference(title = "充电状态", items = listOf("不限", "正在充电", "未充电"), selectedIndex = options.indexOf(value.charging), onSelectedIndexChange = { onChange(value.copy(charging = options[it])) })
    OverlayDropdownPreference(title = "网络状态", items = listOf("不限", "网络可用", "网络不可用"), selectedIndex = options.indexOf(value.network), onSelectedIndexChange = { onChange(value.copy(network = options[it])) })
    OverlayDropdownPreference(title = "锁屏状态", items = listOf("不限", "已解锁", "已锁定"), selectedIndex = options.indexOf(value.unlocked), onSelectedIndexChange = { onChange(value.copy(unlocked = options[it])) })
    OverlayDropdownPreference(title = "耳机状态", items = listOf("不限", "已连接", "未连接"), selectedIndex = options.indexOf(value.headset), onSelectedIndexChange = { onChange(value.copy(headset = options[it])) })
    OverlayDropdownPreference(title = "飞行模式", items = listOf("不限", "已开启", "已关闭"), selectedIndex = options.indexOf(value.airplaneMode), onSelectedIndexChange = { onChange(value.copy(airplaneMode = options[it])) })
    AutomationNumber("最低电量 %", value.minimumBattery, 0..100, 5) { onChange(value.copy(minimumBattery = it)) }
    AutomationNumber("最高电量 %（0 为不限）", value.maximumBattery, 0..100, 5) { onChange(value.copy(maximumBattery = it)) }
    if (!showGroups && value.groups.isEmpty()) return
    if (showGroups) SwitchPreference(title = "任一条件满足", checked = value.any, onCheckedChange = { onChange(value.copy(any = it)) })
    if (value.groups.isNotEmpty()) {
        Text(
            "组合子条件按「${if (value.any) "任一" else "全部"}满足」连接",
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
            style = MiuixTheme.textStyles.footnote1,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        )
        value.groups.forEachIndexed { index, child ->
            AutomationGroupedConditionEditor(
                index = index,
                value = child,
                depth = 1,
                onChange = { updated ->
                    onChange(value.copy(groups = value.groups.toMutableList().also { it[index] = updated }))
                },
                onDelete = { onChange(value.copy(groups = value.groups.filterIndexed { childIndex, _ -> childIndex != index })) },
            )
        }
    }
    if (showGroups) Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 5.dp),
        horizontalArrangement = Arrangement.End,
    ) {
        TextButton(
            text = "添加组合子条件",
            enabled = value.groups.size < 15,
            onClick = { onChange(value.copy(groups = value.groups + AutomationCondition(any = !value.any))) },
        )
    }
}

@Composable
private fun AutomationGroupedConditionEditor(
    index: Int,
    value: AutomationCondition,
    depth: Int,
    onChange: (AutomationCondition) -> Unit,
    onDelete: () -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp)
            .squircleSurface(MiuixTheme.colorScheme.surfaceContainerHigh, 12.dp)
            .padding(vertical = 6.dp),
    ) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("子条件 ${index + 1} · 第 ${depth + 1} 层", modifier = Modifier.weight(1f), style = MiuixTheme.textStyles.body2, fontWeight = FontWeight.Medium)
            AutomationCompactIconButton(Icons.Rounded.DeleteOutline, "删除子条件", true, onDelete, danger = true)
        }
        AutomationConditionNode(value, depth) { onChange(it) }
    }
}

@Composable
private fun AutomationConditionNode(value: AutomationCondition, depth: Int, onChange: (AutomationCondition) -> Unit) {
    val options = listOf(null, true, false)
    OverlayDropdownPreference(title = "充电状态", items = listOf("不限", "正在充电", "未充电"), selectedIndex = options.indexOf(value.charging), onSelectedIndexChange = { onChange(value.copy(charging = options[it])) })
    OverlayDropdownPreference(title = "网络状态", items = listOf("不限", "网络可用", "网络不可用"), selectedIndex = options.indexOf(value.network), onSelectedIndexChange = { onChange(value.copy(network = options[it])) })
    OverlayDropdownPreference(title = "锁屏状态", items = listOf("不限", "已解锁", "已锁定"), selectedIndex = options.indexOf(value.unlocked), onSelectedIndexChange = { onChange(value.copy(unlocked = options[it])) })
    OverlayDropdownPreference(title = "耳机状态", items = listOf("不限", "已连接", "未连接"), selectedIndex = options.indexOf(value.headset), onSelectedIndexChange = { onChange(value.copy(headset = options[it])) })
    OverlayDropdownPreference(title = "飞行模式", items = listOf("不限", "已开启", "已关闭"), selectedIndex = options.indexOf(value.airplaneMode), onSelectedIndexChange = { onChange(value.copy(airplaneMode = options[it])) })
    AutomationNumber("最低电量 %", value.minimumBattery, 0..100, 5) { onChange(value.copy(minimumBattery = it)) }
    AutomationNumber("最高电量 %（0 为不限）", value.maximumBattery, 0..100, 5) { onChange(value.copy(maximumBattery = it)) }
    SwitchPreference(title = "组内任一条件满足", checked = value.any, onCheckedChange = { onChange(value.copy(any = it)) })
    value.groups.forEachIndexed { index, child ->
        AutomationGroupedConditionEditor(
            index = index,
            value = child,
            depth = depth + 1,
            onChange = { updated -> onChange(value.copy(groups = value.groups.toMutableList().also { it[index] = updated })) },
            onDelete = { onChange(value.copy(groups = value.groups.filterIndexed { childIndex, _ -> childIndex != index })) },
        )
    }
    if (depth < 3) Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 5.dp),
        horizontalArrangement = Arrangement.End,
    ) {
        TextButton(
            text = "添加子条件",
            enabled = value.groups.size < 15,
            onClick = { onChange(value.copy(groups = value.groups + AutomationCondition(any = !value.any))) },
        )
    }
}

@Composable
private fun TaskDependencyPicker(
    definitions: List<AgentTaskDefinitionEntity>,
    selectedIds: List<String>,
    mode: TaskDependencyConfig.Mode,
    onSelectedIdsChange: (List<String>) -> Unit,
    onModeChange: (TaskDependencyConfig.Mode) -> Unit,
) {
    Text(
        "来源任务（已选 ${selectedIds.size}/${definitions.size.coerceAtLeast(1)}）",
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 5.dp),
        style = MiuixTheme.textStyles.footnote1,
        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
    )
    if (definitions.isEmpty()) {
        Text(
            "暂无可依赖的任务",
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
            style = MiuixTheme.textStyles.body2,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        )
    } else definitions.forEach { task ->
        val selected = task.id in selectedIds
        DetailListRow(
            title = task.title,
            subtitle = if (selected) "完成后参与触发" else "未选择",
            icon = if (selected) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
            tone = if (selected) NexoIconTone.SYSTEM else NexoIconTone.MODEL,
            onClick = {
                onSelectedIdsChange(
                    if (selected) selectedIds - task.id
                    else (selectedIds + task.id).take(20),
                )
            },
        )
    }
    OverlayDropdownPreference(
        title = "触发方式",
        items = listOf("所选任务全部完成后触发", "任一任务完成后触发"),
        selectedIndex = mode.ordinal,
        onSelectedIndexChange = { index -> onModeChange(TaskDependencyConfig.Mode.entries[index]) },
    )
}

@Composable
internal fun AutomationNumber(title: String, value: Int, range: IntRange, step: Int = 1, onChange: (Int) -> Unit) {
    AutomationAdvancedNumber(title = title, value = value, range = range, step = step, onChange = onChange)
}
@Composable internal fun AutomationField(value: String, onChange: (String) -> Unit, label: String, lines: Int = 1) {
    TextField(value, onChange, label = label, minLines = lines, maxLines = if (lines == 1) 2 else 8, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp))
}
@Composable private fun AutomationMessage(message: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp)
            .squircleSurface(MiuixTheme.colorScheme.error.copy(alpha = .09f), 12.dp)
            .padding(horizontal = 13.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(9.dp),
    ) {
        Icon(Icons.Rounded.ErrorOutline, contentDescription = null, tint = MiuixTheme.colorScheme.error, modifier = Modifier.size(19.dp))
        Text(message, modifier = Modifier.weight(1f), style = MiuixTheme.textStyles.footnote1, color = MiuixTheme.colorScheme.error)
    }
}
internal fun scheduleLabel(kind: AgentScheduleKind): String = when (kind) { AgentScheduleKind.ONCE -> "一次"; AgentScheduleKind.INTERVAL -> "间隔"; AgentScheduleKind.DAILY -> "每天"; AgentScheduleKind.WEEKLY -> "每周"; AgentScheduleKind.MONTHLY -> "每月" }
private fun taskStateLabel(state: AgentTaskState) = when (state) {
    AgentTaskState.SUCCEEDED -> "已完成"
    AgentTaskState.FAILED -> "失败"
    AgentTaskState.CANCELED -> "已取消"
    AgentTaskState.RUNNING -> "运行中"
    AgentTaskState.WAITING_AUTH -> "等待授权"
    AgentTaskState.WAITING_INPUT -> "等待输入"
    AgentTaskState.WAITING_REMOTE -> "等待远端任务"
    AgentTaskState.A2A_REVIEW -> "远端结果待核对"
    AgentTaskState.REVIEW_DECIDED -> "已记录核对决定"
    AgentTaskState.QUEUED, AgentTaskState.LEASED -> "排队中"
}

internal fun automationRunTimeSummary(run: AgentTaskRunEntity, now: Long = System.currentTimeMillis()): String =
    when {
        run.state in setOf(AgentTaskState.QUEUED, AgentTaskState.LEASED) && run.scheduledFor > now ->
            "计划 ${automationTime(run.scheduledFor)}"
        run.state == AgentTaskState.WAITING_REMOTE && run.scheduledFor > now ->
            "检查 ${automationTime(run.scheduledFor)}"
        run.state in setOf(AgentTaskState.QUEUED, AgentTaskState.LEASED) ->
            "等待执行 · ${automationTime(run.createdAt)}"
        else -> "${automationTime(run.createdAt)}开始"
    }

private fun automationTime(time: Long) = Instant.ofEpochMilli(time).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("MM-dd HH:mm"))

private data class AutomationHistoryEvent(
    val event: AgentTaskEventEntity,
    val title: String,
    val code: String,
    val stepId: String,
    val success: Boolean,
)

private data class AutomationHistoryProjection(
    val events: List<AutomationHistoryEvent> = emptyList(),
    val recordedStepTitles: Map<String, String> = emptyMap(),
    val fallbackOutput: String? = null,
)

private suspend fun projectAutomationHistory(events: List<AgentTaskEventEntity>): AutomationHistoryProjection {
    val titles = mutableMapOf<String, String>()
    val visible = ArrayList<AutomationHistoryEvent>(minOf(events.size, 200))
    var fallbackOutput: String? = null
    val firstVisible = (events.size - 200).coerceAtLeast(0)
    events.forEachIndexed { index, event ->
        if (index % 64 == 0) currentCoroutineContext().ensureActive()
        val data = runCatching { org.json.JSONObject(event.payloadJson) }.getOrNull()
        val step = data?.optString("step").orEmpty()
        val title = data?.optString("title").orEmpty()
        if (step.isNotBlank() && title.isNotBlank()) titles[step] = title
        if (index >= firstVisible) {
            visible.add(AutomationHistoryEvent(event, title, data?.optString("code").orEmpty(), step, data?.optBoolean("success") == true))
            if (event.eventType == "SUCCEEDED") fallbackOutput = data?.optString("output")?.takeIf(String::isNotBlank)
        }
    }
    return AutomationHistoryProjection(visible, titles, fallbackOutput)
}

private fun observeArtifactIndex(context: android.content.Context) = callbackFlow {
    val observer = object : android.os.FileObserver(
        context.applicationContext.filesDir,
        CLOSE_WRITE or MOVED_TO or CREATE or DELETE,
    ) {
        override fun onEvent(event: Int, path: String?) {
            if (path == "workspace-artifacts.json") trySend(Unit)
        }
    }
    observer.startWatching()
    trySend(Unit)
    awaitClose { observer.stopWatching() }
}.conflate()

@Composable private fun AutomationHistoryScreen(run: AgentTaskRunEntity, onBack: () -> Unit) {
    val context = LocalContext.current; val scope = rememberCoroutineScope()
    val reads = remember(run.id) { AutomationTaskReads.history(context, run.id) }
    val current by reads.run.collectAsState(run)
    val history by produceState(AutomationHistoryProjection(), reads, run.id) {
        reads.events.conflate().collect { events ->
            value = withContext(Dispatchers.Default) { projectAutomationHistory(events) }
        }
    }
    var showOutput by rememberSaveable(run.id) { mutableStateOf(false) }
    var showSteps by rememberSaveable(run.id) { mutableStateOf(false) }
    var showDetails by rememberSaveable(run.id) { mutableStateOf(false) }
    var showFiles by rememberSaveable(run.id) { mutableStateOf(false) }
    var actionError by remember(run.id) { mutableStateOf<String?>(null) }
    var artifactRefresh by remember(run.id) { mutableIntStateOf(0) }
    val artifactResult by produceState<Result<List<io.github.zhh_lgtm.nexo.application.api.ArtifactRecord>>?>(
        null, current?.localRunId, current?.resultRef, current?.state?.terminal, artifactRefresh,
    ) {
        value = null
        val runIds = setOfNotNull(current?.localRunId, current?.resultRef)
        observeArtifactIndex(context).collect {
            value = try {
                Result.success(withContext(Dispatchers.IO) {
                    io.github.mangi.nexo.data.repository.NexoArtifactLedger(context).forTaskRun(run.id, runIds)
                })
            } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
            catch (failure: Exception) { Result.failure(failure) }
        }
    }
    val artifacts = artifactResult?.getOrNull().orEmpty()
    var outputRefresh by remember(run.id) { mutableIntStateOf(0) }
    val savedOutputResult by produceState<Result<String?>?>(null, current?.resultRef, current?.state, outputRefresh) {
        value = null
        value = try {
            Result.success(withContext(Dispatchers.IO) {
                AutomationTaskReads.savedOutput(context, run.id)
            })
        } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
        catch (failure: Exception) { Result.failure(failure) }
    }
    val savedOutput = savedOutputResult?.getOrNull()
    val events = history.events
    val output = savedOutput?.takeIf(String::isNotBlank) ?: history.fallbackOutput
    val stepEvents = events.filter { it.event.eventType in setOf("STEP_STARTED", "STEP_FINISHED", "STEP_WAIT_SCHEDULED", "STEP_UNCONFIRMED") }
    if (showFiles) {
        NexoArtifactBrowser(records = artifacts, title = "本次文件", onDismiss = { showFiles = false })
    }
    MiuixScaffoldPage("运行详情", onBack, actions = {
        if (current?.state?.terminal == false) IconButton(onClick = { scope.launch {
            AutomationTaskActions.cancelRun(context, run.id)
        } }) { Icon(Icons.Rounded.Stop, "停止任务") }
    }) {
        item(key = "run_summary") {
            val state = current ?: run
            Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
                Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text("执行结果 · ${taskStateLabel(state.state)}", style = MiuixTheme.textStyles.body1, fontWeight = FontWeight.SemiBold)
                    Text(automationTime(state.createdAt), style = MiuixTheme.textStyles.footnote2,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                }
            }
        }
        current?.errorMessage?.let { item { AutomationMessage(it) } }
        actionError?.let { item { AutomationMessage(it) } }
        if (output != null) item(key = "output") {
            Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(if (showOutput) output else output.take(600), style = MiuixTheme.textStyles.body2,
                        maxLines = if (showOutput) Int.MAX_VALUE else 4, overflow = TextOverflow.Ellipsis)
                    TextButton(text = if (showOutput) "收起结果" else "查看完整结果", onClick = { showOutput = !showOutput })
                    if (savedOutput.isNullOrBlank() && output.length >= 12_000) {
                        Text("这里只保留了结果摘要，完整结果可能不可用。", style = MiuixTheme.textStyles.footnote1,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                    }
                }
            }
        }
        if (savedOutputResult?.isFailure == true) item(key = "output_error") {
            ArrowPreference(title = "无法读取完整结果", summary = "点击重试", onClick = { outputRefresh++ })
        }
        if (output == null && savedOutputResult?.isSuccess == true && (current?.state ?: run.state) == AgentTaskState.SUCCEEDED) item(key = "no_output") {
            Text("本次运行没有可显示的文字结果。", modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                style = MiuixTheme.textStyles.footnote1, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
        }
        if (current?.state == AgentTaskState.A2A_REVIEW && current?.a2aReviewDecision == null) item(key = "review_actions") {
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("请先核对远端任务。重新发起只记录你的决定，不会自动发送新任务。", style = MiuixTheme.textStyles.footnote1)
                listOf("CHECKED" to "已核对", "RESTART_REQUESTED" to "记录重新发起", "CANCELED" to "取消任务").forEach { (decision, label) ->
                    TextButton(text = label, onClick = { scope.launch {
                        try {
                            if (!AutomationTaskActions.recordA2AReviewDecision(context, run.id, decision)) actionError = "任务状态已变化，请返回后重试。"
                        } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
                        catch (_: Exception) { actionError = "无法保存决定，请重试。" }
                    } })
                }
            }
        }
        if (artifactResult?.isFailure == true) item(key = "artifact_error") {
            ArrowPreference(title = "无法读取本次文件", summary = "点击重试", onClick = { artifactRefresh++ })
        }
        if (artifacts.isNotEmpty()) {
            item { SmallTitle("本次文件") }
            artifacts.forEach { artifact -> item(key = "artifact:${artifact.id}") {
                DetailListRow(artifact.label, if (artifact.status == io.github.zhh_lgtm.nexo.application.api.ArtifactStatus.VERIFIED) "打开文件" else "文件暂不可用",
                    Icons.Rounded.InsertDriveFile, onClick = { showFiles = true })
            } }
        }
        if (stepEvents.isNotEmpty()) {
            item(key = "step_toggle") {
                ArrowPreference(title = if (showSteps) "收起执行步骤" else "查看执行步骤 · ${stepEvents.size}",
                    onClick = { showSteps = !showSteps })
            }
            if (showSteps) stepEvents.forEach { row -> item(key = "step:${row.event.id}") {
                val event = row.event
                val label = when (event.eventType) {
                    "STEP_STARTED" -> "开始"
                    "STEP_WAIT_SCHEDULED" -> "等待中"
                    "STEP_UNCONFIRMED" -> "结果待核对"
                    else -> if (row.success) "完成" else "未完成"
                }
                val title = row.title.takeIf(String::isNotBlank)
                    ?: history.recordedStepTitles[row.stepId]
                    ?: "步骤（历史名称未记录）"
                Text("${automationTime(event.createdAt)} · $title · $label", modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                    style = MiuixTheme.textStyles.footnote1)
            } }
        }
        item(key = "event_toggle") {
            ArrowPreference(title = if (showDetails) "收起运行记录" else "查看运行记录", onClick = { showDetails = !showDetails })
        }
        if (showDetails) events.forEach { row -> item(key = "event:${row.event.id}") {
            val event = row.event
            val label = when (event.eventType) {
                "STEP_STARTED" -> "步骤开始"
                "STEP_FINISHED" -> "步骤结束"
                "STEP_WAIT_SCHEDULED" -> "等待已排期"
                "STEP_UNCONFIRMED" -> "步骤结果待核对"
                "BRANCH" -> "条件分支"
                "LOOP_FINISHED" -> "循环结束"
                "STEP_RETRY" -> "安全重试"
                "TRIGGER" -> "事件触发"
                "WAITING_CONDITIONS" -> "等待设备条件"
                "CLAIMED" -> "取得任务"
                "REMOTE_POLL_CLAIMED" -> "核对远端任务"
                "STARTED" -> "开始执行"
                "CANCELED" -> "已取消"
                "RETRY_QUEUED" -> "重试已排队"
                "SCHEDULE_PAUSED_AFTER_RETRIES" -> "重试耗尽，任务已暂停"
                "LEASE_EXPIRED_REQUEUED" -> "执行租约过期，重新排队"
                "LEASE_EXPIRED_FAILED" -> "执行结果未确认，已停止"
                "WORKFLOW_RESUMED_AFTER_LEASE_EXPIRY" -> "从持久断点恢复"
                "WORKFLOW_STEP_UNCONFIRMED" -> "未确认步骤已阻止重放"
                "WORKFLOW_DEFINITION_CHANGED" -> "任务定义已变化，旧断点已停止"
                "A2A_WAITING_REMOTE" -> "等待远端任务"
                "A2A_REMOTE_RESUMED_AFTER_LEASE_EXPIRY" -> "继续核对原远端任务"
                "A2A_WAIT_EXPIRED" -> "远端等待到期，待核对"
                "RUN_TIMEOUT" -> "运行超时"
                "SUCCEEDED" -> "任务完成"
                "FAILED" -> "任务失败"
                else -> automationEventFallbackLabel(event.eventType)
            }
            AutomationMessage("${automationTime(event.createdAt)} · $label\n${row.title} ${row.code}")
        } }
    }
}

internal fun automationEventFallbackLabel(eventType: String): String = when (eventType) {
    "STEP_STARTED" -> "步骤开始"
    "STEP_FINISHED", "STEP_UNCONFIRMED" -> "步骤结束，结果待核对"
    "STEP_WAIT_SCHEDULED" -> "等待已排期"
    "BRANCH" -> "条件分支"
    "LOOP_FINISHED" -> "循环结束"
    "STEP_RETRY" -> "安全重试"
    "WAITING_CONDITIONS" -> "等待设备条件"
    "CLAIMED", "REMOTE_POLL_CLAIMED" -> "取得任务"
    "STARTED" -> "开始执行"
    "WORKFLOW_RESUMED_AFTER_LEASE_EXPIRY" -> "从持久断点恢复"
    "WORKFLOW_STEP_UNCONFIRMED" -> "未确认步骤已阻止重放"
    "WORKFLOW_DEFINITION_CHANGED" -> "任务定义已变化，旧断点已停止"
    "LEASE_EXPIRED_FAILED" -> "执行结果未确认，已停止"
    "LEASE_EXPIRED_REQUEUED" -> "执行租约过期，重新排队"
    "A2A_WAIT_EXPIRED" -> "远端等待到期，待核对"
    "RUN_TIMEOUT" -> "运行超时"
    "SUCCEEDED" -> "任务完成"
    "FAILED" -> "任务失败"
    else -> eventType.takeIf(String::isNotBlank) ?: "任务状态更新"
}
