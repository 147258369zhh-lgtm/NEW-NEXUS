package io.github.mangi.nexo.ui.screens.memory

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DataUsage
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import io.github.mangi.nexo.R
import io.github.mangi.nexo.ui.components.NexoSettingsTabs
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.mangi.nexo.agent.memory.*
import io.github.mangi.nexo.agent.skill.SkillEvolution
import io.github.mangi.nexo.agent.control.NexoSettingsControlPlane
import io.github.zhh_lgtm.nexo.application.api.SettingsActorKind
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import org.json.JSONObject
import io.github.mangi.nexo.ui.components.NexoCompactAction
import io.github.mangi.nexo.ui.components.NexoIconTile
import io.github.mangi.nexo.ui.components.NexoIconTone
import io.github.mangi.nexo.ui.components.NexoStatusPill
import io.github.mangi.nexo.ui.components.NexoStatusTone
import io.github.mangi.nexo.ui.components.nexoCardSurface
import top.yukonga.miuix.kmp.basic.*
import io.github.mangi.nexo.ui.components.NexoSettingsCard as Card
import io.github.mangi.nexo.ui.components.NexoSettingsSwitchPreference as SwitchPreference
import io.github.mangi.nexo.ui.components.NexoSettingsDropdownPreference as OverlayDropdownPreference
import top.yukonga.miuix.kmp.preference.*
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** Compact settings for the memory workspace; the learning screen still uses its own maintenance panel. */
@Composable
internal fun MemoryAutomationSettingsPanel(
    memoryEnabled: Boolean? = null,
    onMemoryEnabledChange: ((Boolean) -> Unit)? = null,
) {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    val codec = remember { Json { encodeDefaults = true } }
    var settings by remember(context) { mutableStateOf(MemoryAutomationSettingsStore.read(context)) }
    var diagnostics by remember(context) { mutableStateOf(MemoryAutomationSettingsStore.readDiagnostics(context)) }
    val queueSize by remember(context) {
        io.github.mangi.nexo.fork.learning.LearningDatabase.get(context).memoryDao().observeQueueSize()
    }.collectAsState(initial = 0)
    var skillEnabled by remember(context) { mutableStateOf(SkillEvolution.enabled(context)) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(context) {
        MemoryAutomationSettingsStore.observe(context).collect { settings = it }
    }
    LaunchedEffect(context) {
        MemoryAutomationSettingsStore.observeDiagnostics(context).collect { diagnostics = it }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { skillEnabled = SkillEvolution.enabled(context) }

    fun persist(errorMessage: String, write: suspend () -> Unit) {
        if (busy) return
        busy = true
        error = null
        scope.launch {
            try {
                withContext(Dispatchers.IO) { write() }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                error = errorMessage
            } finally {
                settings = MemoryAutomationSettingsStore.read(context)
                skillEnabled = SkillEvolution.enabled(context)
                busy = false
            }
        }
    }

    fun updateSettings(next: MemoryAutomationSettings) {
        persist("记忆提取设置未能应用，请重试。") {
            NexoSettingsControlPlane.get(context).applyJson(
                "settings.memory.automation",
                JSONObject().put("value", JSONObject(codec.encodeToString(next))),
                SettingsActorKind.LOCAL_USER,
                "memory_policy",
            )
        }
    }

    Column(
        Modifier.fillMaxWidth().padding(vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp), insideMargin = PaddingValues(0.dp)) {
            if (memoryEnabled != null) {
                SwitchPreference(
                    title = stringResource(R.string.ui_enable_memory_4b69b7),
                    summary = "在对话中自动检索并注入分层长期记忆与工作笔记",
                    checked = memoryEnabled,
                    enabled = onMemoryEnabledChange != null,
                    onCheckedChange = { onMemoryEnabledChange?.invoke(it) },
                )
            }
            SwitchPreference(
                title = "主动记忆提取",
                summary = "回合结束后在后台自动沉淀用户偏好、项目决策与经验",
                checked = settings.extractMemory,
                enabled = !busy,
                onCheckedChange = { enabled ->
                    if (settings.extractMemory != enabled) {
                        updateSettings(settings.copy(extractMemory = enabled))
                    }
                },
            )
            SwitchPreference(
                title = "Skill 自进化",
                summary = "从真实工具回执中提炼并升级可复用的操作技能",
                checked = skillEnabled,
                enabled = !busy,
                onCheckedChange = { enabled ->
                    persist("Skill 自进化设置未能应用，请重试。") {
                        SkillEvolution.setEnabled(context, enabled)
                    }
                },
            )
        }

        MemoryPolicyGroup(
            title = "提取类型",
            icon = Icons.Rounded.Memory,
            tone = NexoIconTone.MEMORY,
            status = if (settings.extractMemory) "自动提取" else "已暂停",
            statusTone = if (settings.extractMemory) NexoStatusTone.Positive else NexoStatusTone.Neutral,
        ) {
            SwitchPreference(
                title = "偏好与习惯",
                summary = "长期稳定的沟通风格与个人偏好",
                checked = settings.capturePreferences,
                enabled = !busy && settings.extractMemory,
                onCheckedChange = { updateSettings(settings.copy(capturePreferences = it)) },
            )
            SwitchPreference(
                title = "事实与会话决定",
                summary = "项目架构约定、关键事实与明确决定",
                checked = settings.captureDecisions,
                enabled = !busy && settings.extractMemory,
                onCheckedChange = { updateSettings(settings.copy(captureDecisions = it)) },
            )
            SwitchPreference(
                title = "从真实回执积累经验",
                summary = "排障路径、工具验证与可复用操作步骤",
                checked = settings.captureProcedures,
                enabled = !busy && settings.extractMemory,
                onCheckedChange = { updateSettings(settings.copy(captureProcedures = it)) },
            )
        }

        MemoryPolicyGroup(
            title = "空闲整理与预算",
            icon = Icons.Rounded.Schedule,
            tone = NexoIconTone.AUTOMATION,
            status = if (settings.idleEnabled) "每日 ${settings.dailyLimit} 次" else "仅手动",
            statusTone = if (settings.idleEnabled) NexoStatusTone.Positive else NexoStatusTone.Neutral,
        ) {
            SwitchPreference(
                title = "空闲时自动整理",
                summary = "设备空闲时自动归并重复记忆并清理过期便签",
                checked = settings.idleEnabled,
                enabled = !busy,
                onCheckedChange = { updateSettings(settings.copy(idleEnabled = it)) },
            )
            NumberChoice(
                "每日请求上限",
                listOf(1, 3, 6, 12, 20),
                settings.dailyLimit,
                "次",
                enabled = !busy && settings.idleEnabled,
            ) {
                updateSettings(settings.copy(dailyLimit = it))
            }
            NumberChoice("局部记忆有效期", listOf(7, 14, 30, 90, 180), settings.retentionDays, "天", enabled = !busy) {
                updateSettings(settings.copy(retentionDays = it))
            }
            Column(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                val lastRunLabel = if (diagnostics.lastRunAt > 0L) {
                    java.text.DateFormat.getTimeInstance(java.text.DateFormat.SHORT).format(java.util.Date(diagnostics.lastRunAt))
                } else "暂无"
                Text(
                    text = "状态：${diagnostics.status.ifBlank { "尚未整理" }} · 待整理 $queueSize 条",
                    style = MiuixTheme.textStyles.footnote1,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
                Text(
                    text = "今日产出 ${diagnostics.todayExtracted} 条 · 跳过 ${diagnostics.todaySkipped} · 失败 ${diagnostics.todayFailed} · 上次 $lastRunLabel",
                    style = MiuixTheme.textStyles.footnote2,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
                if (diagnostics.lastError.isNotBlank()) {
                    Text(
                        text = "最近异常：${diagnostics.lastError}",
                        style = MiuixTheme.textStyles.footnote2,
                        color = MiuixTheme.colorScheme.error,
                    )
                }
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                ) {
                    NexoCompactAction(
                        text = "立即整理与提取",
                        enabled = !busy && settings.extractMemory,
                        onClick = {
                            MemoryAutomationSettingsStore.status(context, "已触发手动整理…")
                            MemoryMaintenanceScheduler.enqueue(context, manual = true)
                        },
                    )
                }
            }
        }

        error?.let {
            Text(
                text = it,
                modifier = Modifier.padding(horizontal = 20.dp),
                style = MiuixTheme.textStyles.footnote1,
                color = MiuixTheme.colorScheme.error,
            )
        }
    }
}

internal class MemoryAutomationSettingsPanelState(
    val error: String?,
    val listState: LazyListState,
    val tabs: @Composable () -> Unit,
    val content: @Composable () -> Unit,
)

@Composable
internal fun rememberMemoryAutomationSettingsPanel(): MemoryAutomationSettingsPanelState {
    val context = LocalContext.current.applicationContext
    var settings by remember { mutableStateOf(MemoryAutomationSettingsStore.read(context)) }
    val scope = rememberCoroutineScope()
    val codec = remember { Json { encodeDefaults = true } }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var section by rememberSaveable { mutableIntStateOf(0) }
    val captureListState = rememberLazyListState()
    val scheduleListState = rememberLazyListState()
    val limitsListState = rememberLazyListState()
    LaunchedEffect(context) { MemoryAutomationSettingsStore.observe(context).collect { settings = it } }
    fun update(value: MemoryAutomationSettings) {
        if (busy) return
        busy = true
        scope.launch {
            error = null
            try {
                withContext(Dispatchers.IO) {
                    NexoSettingsControlPlane.get(context).applyJson("settings.memory.automation",
                        JSONObject().put("value", JSONObject(codec.encodeToString(value))),
                        SettingsActorKind.LOCAL_USER, "memory_policy")
                }
                settings = MemoryAutomationSettingsStore.read(context)
            } catch (cancelled: CancellationException) { throw cancelled
            } catch (_: Exception) { error = "策略未保存，请重试"
            } finally { busy = false }
        }
    }
    return MemoryAutomationSettingsPanelState(
        error = error,
        listState = when (section) { 0 -> captureListState; 1 -> scheduleListState; else -> limitsListState },
        tabs = {
        NexoSettingsTabs(
            tabs = listOf(
                stringResource(R.string.settings_tab_memory_capture),
                stringResource(R.string.settings_tab_memory_schedule),
                stringResource(R.string.settings_tab_memory_limits),
            ),
            selectedTab = section,
            onTabSelected = { section = it },
        )
        },
        content = {
    Column(Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        error?.let { Text(it, Modifier.padding(horizontal = 16.dp), style = MiuixTheme.textStyles.footnote1, color = MiuixTheme.colorScheme.error) }
        if (section == 0) MemoryPolicyGroup(
            title = "记忆提取",
            icon = Icons.Rounded.Memory,
            tone = NexoIconTone.MEMORY,
            status = if (settings.extractMemory) "自动提取" else "已停止",
            statusTone = if (settings.extractMemory) NexoStatusTone.Positive else NexoStatusTone.Neutral,
        ) {
            SwitchPreference(title = "自动提取记忆", checked = settings.extractMemory,
                onCheckedChange = { update(settings.copy(extractMemory = it)) })
            SwitchPreference(title = "偏好与习惯", checked = settings.capturePreferences,
                onCheckedChange = { update(settings.copy(capturePreferences = it)) })
            SwitchPreference(title = "事实与会话决定", checked = settings.captureDecisions,
                onCheckedChange = { update(settings.copy(captureDecisions = it)) })
            SwitchPreference(title = "从真实回执积累经验", checked = settings.captureProcedures,
                onCheckedChange = { update(settings.copy(captureProcedures = it)) })
        }
        if (section == 1) MemoryPolicyGroup(
            title = "空闲整理",
            icon = Icons.Rounded.Schedule,
            tone = NexoIconTone.AUTOMATION,
            status = if (settings.idleEnabled) "已计划" else "关闭",
            statusTone = if (settings.idleEnabled) NexoStatusTone.Positive else NexoStatusTone.Neutral,
        ) {
            SwitchPreference(title = "空闲时自动整理", checked = settings.idleEnabled,
                onCheckedChange = { update(settings.copy(idleEnabled = it)) })
            SwitchPreference(title = "仅充电时", checked = settings.chargingOnly, enabled = settings.idleEnabled,
                onCheckedChange = { update(settings.copy(chargingOnly = it)) })
            SwitchPreference(title = "仅熄屏时", checked = settings.screenOffOnly, enabled = settings.idleEnabled,
                onCheckedChange = { update(settings.copy(screenOffOnly = it)) })
            SwitchPreference(title = "仅非计费网络", checked = settings.unmeteredOnly, enabled = settings.idleEnabled,
                onCheckedChange = { update(settings.copy(unmeteredOnly = it)) })
            NumberChoice("检查间隔", listOf(15, 30, 60, 180, 360), settings.intervalMinutes, "分钟") { update(settings.copy(intervalMinutes = it)) }
            NumberChoice("任务结束后等待", listOf(1, 5, 10, 30, 60), settings.quietMinutes, "分钟") { update(settings.copy(quietMinutes = it)) }
        }
        if (section == 2) MemoryPolicyGroup(
            title = "用量与保留",
            icon = Icons.Rounded.DataUsage,
            tone = NexoIconTone.DATA,
            status = "每日 ${settings.dailyLimit} 次",
        ) {
            NumberChoice("每日请求上限", listOf(1, 3, 6, 12, 20), settings.dailyLimit, "次") { update(settings.copy(dailyLimit = it)) }
            NumberChoice("每次整理来源数", listOf(1, 2, 3, 5), settings.batchSize, "个") { update(settings.copy(batchSize = it)) }
            NumberChoice("局部记忆有效期", listOf(7, 14, 30, 90, 180), settings.retentionDays, "天") { update(settings.copy(retentionDays = it)) }
        }
    }
    })
}

@Composable
private fun MemoryPolicyGroup(
    title: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    tone: NexoIconTone,
    status: String,
    statusTone: NexoStatusTone = NexoStatusTone.Neutral,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    Card(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        colors = CardDefaults.defaultColors(colors.surfaceContainer, colors.onSurface),
    ) {
        Column {
            Row(
                Modifier.fillMaxWidth().padding(start = 14.dp, end = 14.dp, top = 13.dp, bottom = 11.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                NexoIconTile(icon, tone = tone, size = 34.dp, glyphSize = 18.dp, enabled = statusTone != NexoStatusTone.Neutral || status != "关闭")
                Text(title, Modifier.weight(1f), style = MiuixTheme.textStyles.body1, fontWeight = FontWeight.SemiBold)
                NexoStatusPill(status, tone = statusTone)
            }
            HorizontalDivider(color = colors.dividerLine.copy(alpha = .55f))
            Column(Modifier.fillMaxWidth().padding(vertical = 4.dp), content = content)
        }
    }
}

@Composable
private fun NumberChoice(
    title: String,
    choices: List<Int>,
    value: Int,
    unit: String,
    enabled: Boolean = true,
    onChange: (Int) -> Unit,
) {
    val values = (choices + value).distinct().sorted()
    OverlayDropdownPreference(
        title = title,
        items = values.map { "$it $unit" },
        selectedIndex = values.indexOf(value),
        enabled = enabled,
        onSelectedIndexChange = { values.getOrNull(it)?.let(onChange) },
    )
}
