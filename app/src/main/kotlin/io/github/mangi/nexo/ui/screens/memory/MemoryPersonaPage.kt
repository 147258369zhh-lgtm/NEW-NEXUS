package io.github.mangi.nexo.ui.screens.memory

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.mangi.nexo.agent.memory.NexoMemoryWorkspace
import io.github.mangi.nexo.agent.memory.PersonaEmojiPolicy
import io.github.mangi.nexo.agent.memory.PersonaProfile
import io.github.mangi.nexo.agent.memory.PersonaTone
import io.github.mangi.nexo.agent.memory.PersonaVerbosity
import io.github.mangi.nexo.data.model.ModelRoleSettings
import io.github.mangi.nexo.ui.components.MiuixDialogActions
import io.github.mangi.nexo.ui.components.NexoSettingsCard
import io.github.mangi.nexo.ui.components.NexoSettingsDropdownPreference
import io.github.mangi.nexo.ui.components.NexoSettingsSliderPreference
import io.github.mangi.nexo.ui.components.NexoSettingsSmallTitle
import io.github.mangi.nexo.ui.components.NexoSettingsSwitchPreference
import io.github.mangi.nexo.ui.components.NexoTextButton
import io.github.mangi.nexo.ui.components.NexoTextField
import io.github.mangi.nexo.ui.components.NexoWindowDialog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme
import kotlin.math.roundToInt

private enum class PersonaEditField(
    val title: String,
    val label: String,
    val hint: String,
    val maxChars: Int,
    val minLines: Int,
    val maxLines: Int,
) {
    CustomStyle("自定义基础风格", "表达风格", "例如：回答简明直白，多用类比解释复杂原理", NexoMemoryWorkspace.MAX_LEGACY_PERSONA_CHARS, 3, 6),
    UserCallName("称呼设置", "对你的称呼", "留空表示不指定（例如：老板、老张、Alex）", NexoMemoryWorkspace.MAX_USER_CALL_NAME_CHARS, 1, 2),
    AssistantIdentity("助手定位", "角色与自称", "留空使用默认定位（例如：资深 Android 架构搭档）", NexoMemoryWorkspace.MAX_IDENTITY_CHARS, 1, 3),
    Structure("结构偏好", "输出结构要求", "留空不限制（例如：结论先行，善用分点与对比表格）", NexoMemoryWorkspace.MAX_STRUCTURE_CHARS, 2, 4),
    CustomNotes("补充规则与忌讳", "补充要求", "可填写长期偏好或避坑提醒，不改变权限与工具策略", NexoMemoryWorkspace.MAX_CUSTOM_NOTES_CHARS, 3, 8),
}

internal data class PromptOptimizationModelOption(
    val providerId: String,
    val modelId: String,
    val label: String,
)

/** [save] / [saveProfile] persists the persona preference and refreshes the caller's state. */
@Composable
internal fun MemoryPersonaPage(
    persona: Result<String>?,
    profile: Result<PersonaProfile>? = null,
    modelRoles: ModelRoleSettings,
    optimizationModels: List<PromptOptimizationModelOption>,
    retry: () -> Unit,
    save: suspend (String) -> Result<Boolean>,
    saveProfile: (suspend (PersonaProfile) -> Result<Boolean>)? = null,
    saveModelRoles: suspend (ModelRoleSettings) -> Result<Boolean>,
) {
    val scope = rememberCoroutineScope()
    val current = persona?.getOrNull()
    val currentProfile = profile?.getOrNull() ?: current?.let {
        val matching = NexoMemoryWorkspace.PERSONA_PRESETS.firstOrNull { p -> p.style == it }
        PersonaProfile(presetId = matching?.id ?: if (it.isBlank()) "default" else "custom", styleText = it)
    } ?: PersonaProfile()

    val presets = NexoMemoryWorkspace.PERSONA_PRESETS
    val personaOptions = remember(presets) { presets.map { it.label } + "自定义" }
    val presetIndex = presets.indexOfFirst { it.id == currentProfile.presetId }
    val isCustom = current != null && (currentProfile.presetId == "custom" || presetIndex < 0)

    var editingField by rememberSaveable { mutableStateOf<PersonaEditField?>(null) }
    var draft by rememberSaveable { mutableStateOf("") }
    var saving by remember { mutableStateOf(false) }
    var saveFailed by remember { mutableStateOf(false) }
    var savingModelRoles by remember { mutableStateOf(false) }
    var modelRoleSaveFailed by remember { mutableStateOf(false) }
    var thresholdDraft by remember(modelRoles.longMessageOptimizationThreshold) {
        mutableFloatStateOf(modelRoles.longMessageOptimizationThreshold.toFloat())
    }

    val cleanDraft = draft.trim()
    val activeField = editingField
    val tooLong = activeField != null && cleanDraft.length > activeField.maxChars
    val canSaveDialog = when (activeField) {
        null -> false
        PersonaEditField.CustomStyle -> !saving && current != null && cleanDraft.isNotEmpty() && !tooLong
        else -> !saving && current != null && !tooLong
    }

    fun openEditor(field: PersonaEditField) {
        if (saving || current == null) return
        draft = when (field) {
            PersonaEditField.CustomStyle -> if (isCustom) currentProfile.styleText else ""
            PersonaEditField.UserCallName -> currentProfile.userCallName
            PersonaEditField.AssistantIdentity -> currentProfile.assistantIdentity
            PersonaEditField.Structure -> currentProfile.structurePreference
            PersonaEditField.CustomNotes -> currentProfile.customNotes
        }
        saveFailed = false
        editingField = field
    }

    fun persistProfile(next: PersonaProfile) {
        if (saving || current == null) return
        saving = true
        saveFailed = false
        scope.launch {
            try {
                val result = if (saveProfile != null) {
                    saveProfile(next)
                } else {
                    save(NexoMemoryWorkspace.compilePersona(next))
                }
                if (result.getOrDefault(false)) editingField = null else saveFailed = true
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                saveFailed = true
            } finally {
                saving = false
            }
        }
    }

    fun persistModelRoles(next: ModelRoleSettings) {
        if (savingModelRoles) return
        savingModelRoles = true
        modelRoleSaveFailed = false
        scope.launch {
            try {
                if (!saveModelRoles(next).getOrDefault(false)) modelRoleSaveFailed = true
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                modelRoleSaveFailed = true
            } finally {
                savingModelRoles = false
            }
        }
    }

    val selectedOptimizationModelIndex = optimizationModels.indexOfFirst {
        it.modelId == modelRoles.promptOptimizationModelId &&
            it.providerId == modelRoles.promptOptimizationProviderId
    }
    val hasUnavailableOptimizationModel = modelRoles.promptOptimizationModelId != null && selectedOptimizationModelIndex < 0
    val optimizationModelLabels = listOf(
        if (hasUnavailableOptimizationModel) "所选模型不可用" else "未选择优化模型",
    ) + optimizationModels.map(PromptOptimizationModelOption::label)
    val optimizationModelIndex = if (selectedOptimizationModelIndex < 0) 0 else selectedOptimizationModelIndex + 1

    val compiledPreview = remember(currentProfile, current) {
        NexoMemoryWorkspace.compilePersona(currentProfile).ifBlank { current.orEmpty() }
    }

    Column(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        NexoSettingsSmallTitle("基础风格")
        NexoSettingsCard(Modifier.fillMaxWidth(), insideMargin = PaddingValues(0.dp)) {
            NexoSettingsDropdownPreference(
                title = "表达风格",
                items = personaOptions,
                selectedIndex = if (isCustom) personaOptions.lastIndex else presetIndex.coerceAtLeast(0),
                showValue = current != null,
                enabled = current != null && !saving,
                onSelectedIndexChange = { index ->
                    if (index == personaOptions.lastIndex) {
                        openEditor(PersonaEditField.CustomStyle)
                    } else {
                        presets.getOrNull(index)?.let { preset ->
                            persistProfile(currentProfile.copy(presetId = preset.id, styleText = preset.style))
                        }
                    }
                },
            )
            if (isCustom) {
                BasicComponent(
                    title = "编辑自定义基础风格",
                    summary = currentProfile.styleText.ifBlank { "点击填写自定义表达描述" },
                    enabled = current != null && !saving,
                    onClick = { openEditor(PersonaEditField.CustomStyle) },
                )
            }
        }

        NexoSettingsSmallTitle("称呼与定位")
        NexoSettingsCard(Modifier.fillMaxWidth(), insideMargin = PaddingValues(0.dp)) {
            BasicComponent(
                title = "对你的称呼",
                summary = currentProfile.userCallName.ifBlank { "未设置（默认不称呼特定名字）" },
                enabled = current != null && !saving,
                onClick = { openEditor(PersonaEditField.UserCallName) },
            )
            BasicComponent(
                title = "助手定位",
                summary = currentProfile.assistantIdentity.ifBlank { "默认智能助手" },
                enabled = current != null && !saving,
                onClick = { openEditor(PersonaEditField.AssistantIdentity) },
            )
        }

        NexoSettingsSmallTitle("表达维度")
        NexoSettingsCard(Modifier.fillMaxWidth(), insideMargin = PaddingValues(0.dp)) {
            NexoSettingsDropdownPreference(
                title = "回复篇幅",
                items = PersonaVerbosity.entries.map { it.label },
                selectedIndex = PersonaVerbosity.entries.indexOf(currentProfile.verbosity).coerceAtLeast(0),
                enabled = current != null && !saving,
                onSelectedIndexChange = { idx ->
                    PersonaVerbosity.entries.getOrNull(idx)?.let {
                        persistProfile(currentProfile.copy(verbosity = it))
                    }
                },
            )
            NexoSettingsDropdownPreference(
                title = "语气温度",
                items = PersonaTone.entries.map { it.label },
                selectedIndex = PersonaTone.entries.indexOf(currentProfile.tone).coerceAtLeast(0),
                enabled = current != null && !saving,
                onSelectedIndexChange = { idx ->
                    PersonaTone.entries.getOrNull(idx)?.let {
                        persistProfile(currentProfile.copy(tone = it))
                    }
                },
            )
            BasicComponent(
                title = "结构偏好",
                summary = currentProfile.structurePreference.ifBlank { "默认结构（如：结论先行、分点说明）" },
                enabled = current != null && !saving,
                onClick = { openEditor(PersonaEditField.Structure) },
            )
            NexoSettingsDropdownPreference(
                title = "Emoji 风格",
                items = PersonaEmojiPolicy.entries.map { it.label },
                selectedIndex = PersonaEmojiPolicy.entries.indexOf(currentProfile.emojiPolicy).coerceAtLeast(0),
                enabled = current != null && !saving,
                onSelectedIndexChange = { idx ->
                    PersonaEmojiPolicy.entries.getOrNull(idx)?.let {
                        persistProfile(currentProfile.copy(emojiPolicy = it))
                    }
                },
            )
            NexoSettingsSwitchPreference(
                title = "主动给出下一步建议",
                summary = "在回答结尾按需附带 1–2 条可执行的后续建议",
                checked = currentProfile.proactiveFollowUp,
                enabled = current != null && !saving,
                onCheckedChange = { checked ->
                    persistProfile(currentProfile.copy(proactiveFollowUp = checked))
                },
            )
        }

        NexoSettingsSmallTitle("补充规则与忌讳")
        NexoSettingsCard(Modifier.fillMaxWidth(), insideMargin = PaddingValues(0.dp)) {
            BasicComponent(
                title = "补充要求",
                summary = currentProfile.customNotes.ifBlank { "点击添加长期交流规则、习惯或忌讳事项" },
                enabled = current != null && !saving,
                onClick = { openEditor(PersonaEditField.CustomNotes) },
            )
        }

        if (current != null) {
            NexoSettingsCard(Modifier.fillMaxWidth(), insideMargin = PaddingValues(16.dp)) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("当前生效人格预览", style = MiuixTheme.textStyles.title4)
                        if (compiledPreview.isNotBlank()) {
                            Text(
                                "${compiledPreview.length}/${NexoMemoryWorkspace.MAX_COMPILED_PERSONA_CHARS}",
                                style = MiuixTheme.textStyles.footnote2,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            )
                        }
                    }
                    Text(
                        compiledPreview.ifBlank { "使用模型默认表达，不额外添加人格指令。" },
                        style = MiuixTheme.textStyles.body1,
                    )
                    if (compiledPreview.isNotBlank()) {
                        NexoTextButton(
                            text = "恢复默认人格",
                            modifier = Modifier.fillMaxWidth(),
                            enabled = !saving,
                            onClick = { persistProfile(PersonaProfile()) },
                        )
                    }
                }
            }
        }

        NexoSettingsSmallTitle("长消息优化")
        NexoSettingsCard(Modifier.fillMaxWidth(), insideMargin = PaddingValues(0.dp)) {
            NexoSettingsSwitchPreference(
                checked = modelRoles.longMessageOptimizationEnabled,
                onCheckedChange = { enabled ->
                    persistModelRoles(modelRoles.copy(longMessageOptimizationEnabled = enabled))
                },
                title = "自动优化长消息",
                summary = "优化失败或超时会发送原文",
                enabled = !savingModelRoles,
            )
            NexoSettingsSliderPreference(
                title = "触发长度",
                value = thresholdDraft,
                onValueChange = { thresholdDraft = it },
                summary = "按字符数判断",
                valueRange = ModelRoleSettings.MIN_LONG_MESSAGE_THRESHOLD.toFloat()..
                    ModelRoleSettings.MAX_LONG_MESSAGE_THRESHOLD.toFloat(),
                valueText = "${thresholdDraft.roundToInt()} 字符",
                onValueChangeFinished = {
                    persistModelRoles(modelRoles.copy(longMessageOptimizationThreshold = thresholdDraft.roundToInt()))
                },
                keyPoints = listOf(256f, 800f, 1_600f, 2_400f, 3_200f, 4_800f, 6_400f, 8_000f),
                showKeyPoints = true,
                enabled = modelRoles.longMessageOptimizationEnabled && !savingModelRoles,
            )
            NexoSettingsDropdownPreference(
                title = "优化模型",
                items = optimizationModelLabels,
                selectedIndex = optimizationModelIndex,
                summary = if (hasUnavailableOptimizationModel) "模型不可用时发送原文" else null,
                enabled = !savingModelRoles && optimizationModelLabels.size > 1,
                onSelectedIndexChange = { index ->
                    val option = optimizationModels.getOrNull(index - 1)
                    persistModelRoles(modelRoles.copy(
                        promptOptimizationProviderId = option?.providerId,
                        promptOptimizationModelId = option?.modelId,
                    ))
                },
            )
        }
        if (modelRoleSaveFailed) {
            Text("长消息优化设置未保存，请重试。", style = MiuixTheme.textStyles.footnote1,
                color = MiuixTheme.colorScheme.error)
        }
        if (persona == null) {
            Text("正在读取…", style = MiuixTheme.textStyles.footnote1)
        } else if (persona.isFailure) {
            Text("人格设定读取失败。", style = MiuixTheme.textStyles.footnote1, color = MiuixTheme.colorScheme.error)
            NexoTextButton("重试", onClick = retry, colors = ButtonDefaults.textButtonColorsPrimary())
        }
        if (saveFailed && editingField == null) {
            Text("人格设定未保存，请检查内容（避免敏感凭据或越权指令）后重试。", style = MiuixTheme.textStyles.footnote1, color = MiuixTheme.colorScheme.error)
        }
    }

    if (activeField != null) {
        NexoWindowDialog(
            show = true,
            title = activeField.title,
            onDismissRequest = { if (!saving) { editingField = null; saveFailed = false } },
        ) {
            Column(Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState())) {
                NexoTextField(
                    value = draft,
                    onValueChange = { draft = it; saveFailed = false },
                    label = activeField.label,
                    enabled = !saving,
                    minLines = activeField.minLines,
                    maxLines = activeField.maxLines,
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(
                    text = "${cleanDraft.length} / ${activeField.maxChars} · ${activeField.hint}",
                    modifier = Modifier.padding(top = 6.dp),
                    style = MiuixTheme.textStyles.footnote2,
                    color = if (tooLong) MiuixTheme.colorScheme.error else MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
                val error = when {
                    tooLong -> "最多 ${activeField.maxChars} 字符。"
                    saveFailed -> "内容未保存，请确认不包含敏感信息或越权指令。"
                    else -> null
                }
                if (error != null) Text(
                    error,
                    modifier = Modifier.padding(top = 6.dp),
                    style = MiuixTheme.textStyles.footnote1,
                    color = MiuixTheme.colorScheme.error,
                )
            }
            MiuixDialogActions(
                confirmText = if (saving) "正在保存…" else "保存",
                cancelText = "取消",
                confirmEnabled = canSaveDialog,
                cancelEnabled = !saving,
                onCancel = { editingField = null; saveFailed = false },
                onConfirm = {
                    if (!canSaveDialog) return@MiuixDialogActions
                    val next = when (activeField) {
                        PersonaEditField.CustomStyle -> currentProfile.copy(presetId = "custom", styleText = cleanDraft)
                        PersonaEditField.UserCallName -> currentProfile.copy(userCallName = cleanDraft)
                        PersonaEditField.AssistantIdentity -> currentProfile.copy(assistantIdentity = cleanDraft)
                        PersonaEditField.Structure -> currentProfile.copy(structurePreference = cleanDraft)
                        PersonaEditField.CustomNotes -> currentProfile.copy(customNotes = cleanDraft)
                    }
                    persistProfile(next)
                },
            )
        }
    }
}
